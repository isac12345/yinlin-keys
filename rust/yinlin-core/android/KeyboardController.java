package com.yinlin.keys;

import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Perekat antara KeyboardView, Native (Rust), dan InputConnection.
 * Dependensi Android dipisah lewat Ui/Host/Env sehingga logikanya bisa dites di JVM.
 */
public final class KeyboardController implements KeyboardListener {

    public interface Ui {
        void setLayout(Native.LayoutSpec spec);
        void setPalette(int[] palette);
        void setPrivate(boolean isPrivate);
        void setShiftState(int state); // 0 mati, 1 sekali, 2 kunci
        void setSuggestions(List<String> words);
        void setToolsEnabled(boolean enabled);
    }

    public interface Host {
        /** Biasanya InputMethodService.getCurrentInputConnection(). */
        InputConnection inputConnection();
        /** Dipanggil saat tombol emoji ditekan (panel emoji belum disediakan modul ini). */
        void onEmojiRequested();
    }

    public interface Env {
        String loadLearned();
        void saveLearned(String data);
        boolean isLandscape();
        long nowMs();
        void postDelayed(Runnable r, long delayMs);
        void removeCallbacks(Runnable r);
        String readClipboard();
        void clearClipboard();
    }

    static final long CLIP_CHECK_MS = 5000;
    static final int CLIP_MAX_CHECKS = 60;
    private static final int MAX_PENDING_SEL = 16;

    private final Ui ui;
    private final Host host;
    private final Env env;

    private int inputType;
    private int imeOptions;
    private int policy = Native.P_PRIVATE;
    private boolean symbols;
    private int shiftState;
    private int oneHand;
    private int theme;
    private int selStart, selEnd;
    private final ArrayDeque<Long> expectedSel = new ArrayDeque<>();
    private int clipChecksLeft;

    private final Runnable clipCheck = new Runnable() {
        @Override public void run() { checkClipboard(); }
    };

    public KeyboardController(Ui ui, Host host, Env env) {
        this.ui = ui;
        this.host = host;
        this.env = env;
        Native.importLearned(env.loadLearned());
        ui.setPalette(Native.palette(theme));
    }

    // ---------- siklus hidup ----------

    public void onStartInput(EditorInfo info, boolean restarting) {
        onStartInput(info.inputType, info.imeOptions, info.initialSelStart, info.initialSelEnd);
    }

    /** Versi primitif (dipakai tes). */
    public void onStartInput(int inputType, int imeOptions, int initSelStart, int initSelEnd) {
        this.inputType = inputType;
        this.imeOptions = imeOptions;
        this.policy = Native.policy(inputType);
        this.symbols = false;
        this.shiftState = 0;
        this.selStart = Math.max(0, initSelStart);
        this.selEnd = Math.max(this.selStart, initSelEnd);
        this.expectedSel.clear();
        Native.resetField();
        ui.setPrivate(isPrivate());
        ui.setToolsEnabled(!isPrivate());
        applyAutoCaps();
        rebuild();
        refreshSuggestions();
    }

    public void onFinishInput() {
        Native.resetField();
        env.saveLearned(Native.exportLearned());
    }

    /** Dari InputMethodService.onUpdateSelection. */
    public void onUpdateSelection(int newSelStart, int newSelEnd) {
        long key = pack(newSelStart, newSelEnd);
        boolean own = expectedSel.contains(key);
        if (own) {
            // Buang semua harapan sampai (dan termasuk) yang cocok; sisanya menunggu update berikutnya.
            while (!expectedSel.isEmpty() && expectedSel.pollFirst() != key) { /* lanjut */ }
        }
        if (!own) {
            // Seleksi berubah di luar IME (ketuk, aplikasi mengubah teks): riwayat tak lagi valid.
            expectedSel.clear();
            Native.resetField();
            selStart = newSelStart;
            selEnd = newSelEnd;
        }
        applyAutoCaps();
        refreshSuggestions();
    }

    public void onConfigurationChanged() { rebuild(); }

    public void setOneHand(int mode) { oneHand = mode; rebuild(); }

    public void setTheme(int index) { theme = index; ui.setPalette(Native.palette(index)); }

    /** Untuk tombol "Hapus data belajar" di pengaturan. */
    public void forgetLearnedData() {
        Native.forgetLearned();
        env.saveLearned("");
    }

    private boolean isPrivate() { return (policy & Native.P_PRIVATE) != 0; }

    private static long pack(int a, int b) { return ((long) a << 32) | (b & 0xFFFFFFFFL); }

    private void expectSelection() {
        if (expectedSel.size() >= MAX_PENDING_SEL) expectedSel.pollFirst();
        expectedSel.addLast(pack(selStart, selEnd));
    }

    // ---------- KeyboardListener ----------

    @Override
    public void onKey(String action) {
        if (action == null) return;
        InputConnection ic = host.inputConnection();
        if (action.startsWith("c:")) {
            typeText(ic, action.substring(2), true);
        } else if (action.startsWith("t:")) {
            typeText(ic, action.substring(2), false);
        } else if (action.equals("space")) {
            typeText(ic, " ", false);
        } else if (action.equals("bksp")) {
            backspace(ic);
        } else if (action.equals("enter")) {
            enter(ic);
        } else if (action.equals("shift")) {
            shiftState = (shiftState + 1) % 3;
            ui.setShiftState(shiftState);
            rebuild();
        } else if (action.equals("sym")) {
            symbols = true;
            rebuild();
        } else if (action.equals("abc")) {
            symbols = false;
            rebuild();
        } else if (action.equals("emoji")) {
            host.onEmojiRequested();
        }
    }

    @Override
    public void onSuggestion(String word) {
        InputConnection ic = host.inputConnection();
        if (ic == null || word == null || word.isEmpty()) return;
        String current = currentWord(ic);
        ic.beginBatchEdit();
        if (!current.isEmpty()) {
            ic.deleteSurroundingText(current.length(), 0);
            record(false, selStart - current.length(), current);
            selStart -= current.length();
            selEnd = selStart;
            expectSelection(); // editor boleh mengirim update antara setelah penghapusan
        }
        String out = word + " ";
        ic.commitText(out, 1);
        record(true, selStart, out);
        selStart += out.length();
        selEnd = selStart;
        ic.endBatchEdit();
        expectSelection();
        Native.learn(inputType, word);
        afterEdit();
    }

    @Override
    public void onSpaceSwipe(int steps) {
        InputConnection ic = host.inputConnection();
        if (ic == null) return;
        int pos = CursorMover.move(ic, selStart, selEnd, steps);
        selStart = pos;
        selEnd = pos;
        expectSelection();
        refreshSuggestions();
    }

    @Override
    public void onTool(int tool) {
        InputConnection ic = host.inputConnection();
        if (ic == null || isPrivate()) return;
        if (tool == TOOL_UNDO) {
            applyEdit(ic, Native.undo());
        } else if (tool == TOOL_REDO) {
            applyEdit(ic, Native.redo());
        } else if (tool == TOOL_SELECT_ALL) {
            ic.performContextMenuAction(android.R.id.selectAll);
        }
    }

    // ---------- operasi teks ----------

    private void typeText(InputConnection ic, String text, boolean fromCharKey) {
        if (ic == null || text.isEmpty()) return;
        boolean wordChar = fromCharKey && text.length() > 0
                && (Character.isLetter(text.charAt(0)) || text.charAt(0) == '\'');
        if (!wordChar) {
            String w = currentWord(ic);
            if (!w.isEmpty()) Native.learn(inputType, w);
        }
        commit(ic, text);
        if (shiftState == 1) shiftState = 0;
        afterEdit();
    }

    private void commit(InputConnection ic, String text) {
        ic.beginBatchEdit();
        if (selEnd > selStart) {
            CharSequence sel = ic.getSelectedText(0);
            if (sel != null) record(false, selStart, sel.toString());
            else Native.resetField();
            selEnd = selStart;
        }
        ic.commitText(text, 1);
        record(true, selStart, text);
        selStart += text.length();
        selEnd = selStart;
        ic.endBatchEdit();
        expectSelection();
    }

    private void backspace(InputConnection ic) {
        if (ic == null) return;
        if (selEnd > selStart) {
            CharSequence sel = ic.getSelectedText(0);
            if (sel != null) record(false, selStart, sel.toString());
            else Native.resetField();
            ic.commitText("", 1);
            selEnd = selStart;
        } else if (selStart > 0) {
            CharSequence b = ic.getTextBeforeCursor(2, 0);
            int n = 1;
            if (b != null && b.length() >= 2
                    && Character.isLowSurrogate(b.charAt(b.length() - 1))
                    && Character.isHighSurrogate(b.charAt(b.length() - 2))) {
                n = 2;
            }
            String removed = (b == null || b.length() < n) ? "" : b.subSequence(b.length() - n, b.length()).toString();
            ic.deleteSurroundingText(n, 0);
            if (!removed.isEmpty()) record(false, selStart - n, removed);
            else Native.resetField();
            selStart -= n;
            selEnd = selStart;
        } else {
            return;
        }
        expectSelection();
        afterEdit();
    }

    private void enter(InputConnection ic) {
        if (ic == null) return;
        int action = imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean noEnterAction = (imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        if (!noEnterAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action);
        } else {
            typeText(ic, "\n", false);
        }
    }

    private void applyEdit(InputConnection ic, Native.Edit e) {
        if (e == null) return;
        ic.beginBatchEdit();
        if (e.insert) {
            ic.setSelection(e.pos, e.pos);
            ic.commitText(e.text, 1);
            selStart = e.pos + e.text.length();
        } else {
            ic.setSelection(e.pos, e.pos + e.text.length());
            ic.commitText("", 1);
            selStart = e.pos;
        }
        selEnd = selStart;
        ic.endBatchEdit();
        // setSelection dan commitText masing-masing bisa memicu update; terima keduanya.
        if (e.insert) expectedSel.addLast(pack(e.pos, e.pos)); else expectedSel.addLast(pack(e.pos, e.pos + e.text.length()));
        expectSelection();
        refreshSuggestions();
    }

    private void record(boolean insert, int pos, String text) {
        if (isPrivate()) return;
        Native.recordEdit(inputType, insert, pos, text);
    }

    private void afterEdit() {
        applyAutoCaps();
        refreshSuggestions();
    }

    private void applyAutoCaps() {
        InputConnection ic = host.inputConnection();
        if (ic != null && (policy & Native.P_AUTOCAP) != 0 && shiftState != 2) {
            int caps = ic.getCursorCapsMode(inputType);
            int want = caps != 0 ? 1 : 0;
            if (want != shiftState) {
                shiftState = want;
                ui.setShiftState(shiftState);
                rebuild();
                return;
            }
        }
        ui.setShiftState(shiftState);
    }

    private void rebuild() {
        ui.setLayout(Native.layout(inputType, symbols, shiftState != 0, env.isLandscape(), oneHand));
        ui.setShiftState(shiftState);
    }

    private void refreshSuggestions() {
        InputConnection ic = host.inputConnection();
        if (ic == null || (policy & Native.P_SUGGEST) == 0) {
            ui.setSuggestions(Collections.<String>emptyList());
            return;
        }
        String w = currentWord(ic);
        ui.setSuggestions(w.isEmpty() ? Collections.<String>emptyList() : Native.suggest(inputType, w, 3));
    }

    private String currentWord(InputConnection ic) {
        CharSequence b = ic.getTextBeforeCursor(40, 0);
        if (b == null) return "";
        int i = b.length();
        while (i > 0 && (Character.isLetter(b.charAt(i - 1)) || b.charAt(i - 1) == '\'')) i--;
        return b.subSequence(i, b.length()).toString();
    }

    // ---------- clipboard ----------

    /** Panggil saat keyboard sendiri menyalin teks. Hanya hash disimpan; pembersihan setelah 30 detik. */
    public void onKeyboardCopied(String text) {
        if (text == null) return;
        Native.clipNote(env.nowMs(), text);
        clipChecksLeft = CLIP_MAX_CHECKS;
        env.removeCallbacks(clipCheck);
        env.postDelayed(clipCheck, CLIP_CHECK_MS);
    }

    private void checkClipboard() {
        String cur = env.readClipboard();
        if (cur != null && Native.clipShouldClear(env.nowMs(), cur)) {
            env.clearClipboard();
            Native.clipDone();
            return;
        }
        if (--clipChecksLeft > 0) env.postDelayed(clipCheck, CLIP_CHECK_MS);
    }

    // ---------- util tes ----------
    int shiftStateForTest() { return shiftState; }
    int selStartForTest() { return selStart; }
}
