package com.yinlin.keys;

import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Perekat antara CoreKeyboardView, Native (Rust), dan InputConnection.
 * Dependensi Android dipisah lewat Ui/Host/Env sehingga logikanya bisa dites di JVM.
 */
public final class CoreKeyboardController implements CoreKeyboardListener {

    public interface Ui {
        void setLayout(Native.LayoutSpec spec);
        void setPalette(int[] palette);
        void setTheme(int theme);
        void setPrivate(boolean isPrivate);
        void setShiftState(int state); // 0 mati, 1 sekali, 2 kunci
        void setSuggestions(List<String> words);
        void setToolsEnabled(boolean enabled);
        /** Label tombol Enter (mis. "Kirim"); null = lambang bawaan. */
        void setEnterLabel(String label);
        /**
         * Keadaan emoji: EMOJI_OFF, EMOJI_PANEL (grid per kategori, layout halaman emoji) atau
         * EMOJI_SEARCH (strip menampilkan kotak kueri dan hasil). recents hanya diisi untuk panel.
         */
        void setEmoji(int state, String query, List<String> results, List<String> recents);
    }

    public interface Host {
        /** Biasanya InputMethodService.getCurrentInputConnection(). */
        InputConnection inputConnection();
    }

    public interface Env {
        String loadLearned();
        void saveLearned(String data);
        boolean isLandscape();
        long nowMs();
        void postDelayed(Runnable r, long delayMs);
        void removeCallbacks(Runnable r);
        String readClipboard();
        void writeClipboard(String text);
        void clearClipboard();
        String loadEmojiRecent();
        void saveEmojiRecent(String data);
        /** Show the clipboard history panel. */
        default void openClipboard() {}
    }

    /** Marks a suggestion that pastes the last copied text instead of typing a word. */
    static final char CLIP_MARK = '\u0001';
    private static final long PASTE_CHIP_MS = 60_000;

    public static final int EMOJI_OFF = 0;
    public static final int EMOJI_PANEL = 1;
    public static final int EMOJI_SEARCH = 2;

    static final long CLIP_CHECK_MS = 5000;
    static final int CLIP_MAX_CHECKS = 60;
    /** Dua ketukan spasi dalam jangka ini menjadi ". ". */
    static final long DOUBLE_SPACE_MS = 500;
    /** Berapa karakter sebelum kursor yang dibaca untuk aturan ketik pintar. */
    private static final int CONTEXT_CHARS = 64;
    private static final int QUERY_MAX = 32;
    private static final int MAX_PENDING_SEL = 16;

    private final Ui ui;
    private final Host host;
    private final Env env;

    private int inputType;
    private int imeOptions;
    private int policy = Native.P_PRIVATE;
    private int page = Native.PAGE_ALPHA; // PAGE_ALPHA atau PAGE_SYMBOLS; panel emoji dilapis emojiState
    private int shiftState;
    private int oneHand;
    private int theme;
    private int selStart, selEnd;
    private final ArrayDeque<Long> expectedSel = new ArrayDeque<>();
    private boolean autoShift; // shift otomatis dari aplikasi (awal kalimat), bukan dari tombol
    private int clipChecksLeft;
    private boolean autoClearClipboard; // default mati: salinan biasa tidak boleh hilang sendiri
    private boolean acceptNextUpdate;   // setelah Pilih semua: update seleksi berikutnya bukan perubahan teks
    private int emojiState = EMOJI_OFF;
    private boolean suggestionsEnabled = true;
    private boolean autoCapitalize = true;
    private boolean doubleSpacePeriod = true;
    private boolean suppressAuto;      // pengguna membatalkan huruf besar otomatis; jangan dinyalakan lagi sampai teks berubah
    private long lastSpaceMs = -1;     // waktu ketukan spasi terakhir untuk "dua spasi jadi titik"
    private long lastLayoutKey = -1;   // layout terakhir yang dikirim ke Ui; cegah rebuild ganda
    private final StringBuilder emojiQuery = new StringBuilder();
    private boolean autoCorrect;
    private boolean nextWord;
    private boolean pasteChip;
    // Text to restore if backspace comes right after an autocorrect or shortcut: what was typed, what replaced it.
    private String revertFrom, revertTo;
    private int revertPos = -1;
    private String swiped;            // last swiped word, so a suggestion can replace it
    private String pasteText;
    private long pasteAt;

    private final Runnable clipCheck = new Runnable() {
        @Override public void run() { checkClipboard(); }
    };

    public CoreKeyboardController(Ui ui, Host host, Env env) {
        this.ui = ui;
        this.host = host;
        this.env = env;
        Native.importLearned(env.loadLearned());
        Native.importEmojiRecent(env.loadEmojiRecent());
        ui.setTheme(theme);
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
        this.page = Native.PAGE_ALPHA;
        this.shiftState = 0;
        this.autoShift = false;
        this.suppressAuto = false;
        this.lastSpaceMs = -1;
        this.lastLayoutKey = -1;
        this.selStart = Math.max(0, initSelStart);
        this.selEnd = Math.max(this.selStart, initSelEnd);
        this.expectedSel.clear();
        this.acceptNextUpdate = false;
        this.emojiState = EMOJI_OFF;
        this.emojiQuery.setLength(0);
        forgetPending();
        Native.resetField();
        ui.setEmoji(EMOJI_OFF, "", Collections.<String>emptyList(), Collections.<String>emptyList());
        ui.setEnterLabel(enterLabel());
        ui.setPrivate(isPrivate());
        ui.setToolsEnabled(!isPrivate());
        applyAutoCaps();
        rebuild();
        refreshSuggestions();
    }

    public void onFinishInput() {
        emojiState = EMOJI_OFF;
        emojiQuery.setLength(0);
        Native.resetField();
        env.saveLearned(Native.exportLearned());
        env.saveEmojiRecent(Native.exportEmojiRecent());
    }

    /** Dari InputMethodService.onUpdateSelection. */
    public void onUpdateSelection(int newSelStart, int newSelEnd) {
        if (newSelStart < 0 || newSelEnd < 0) return; // Android memakai -1 saat seleksi tidak diketahui
        long key = pack(newSelStart, newSelEnd);
        boolean own = expectedSel.contains(key);
        if (own) {
            // Buang semua harapan sampai (dan termasuk) yang cocok; sisanya menunggu update berikutnya.
            while (!expectedSel.isEmpty() && expectedSel.pollFirst() != key) { /* lanjut */ }
        }
        if (!own && acceptNextUpdate) {
            acceptNextUpdate = false; // Pilih semua: teks tidak berubah, riwayat tetap
            expectedSel.clear();
            selStart = newSelStart;
            selEnd = newSelEnd;
            own = true;
        }
        if (!own) {
            // Update duplikat dengan posisi yang sama bukan perubahan dari luar; redo harus tetap hidup.
            if (newSelStart == selStart && newSelEnd == selEnd) {
                applyAutoCaps();
                refreshSuggestions();
                return;
            }
            // Seleksi berubah di luar IME (ketuk, aplikasi mengubah teks): riwayat tak lagi valid.
            expectedSel.clear();
            forgetPending();
            Native.resetField();
            selStart = newSelStart;
            selEnd = newSelEnd;
            suppressAuto = false;
            lastSpaceMs = -1;
        }
        applyAutoCaps();
        refreshSuggestions();
    }

    public void onConfigurationChanged() { rebuild(); }

    public void setOneHand(int mode) { oneHand = mode; rebuild(); }

    public void setTheme(int index) { theme = index; ui.setTheme(index); ui.setPalette(Native.palette(index)); }

    /** Hapus otomatis clipboard 30 detik setelah keyboard menyalin (hanya jika isi tidak berubah). Default mati. */
    public void setAutoClearClipboard(boolean on) { autoClearClipboard = on; }

    /** Huruf besar otomatis (awal kalimat) dari pengaturan. */
    public void setAutoCapitalize(boolean on) {
        autoCapitalize = on;
        applyAutoCaps();
    }

    /** "Dua spasi jadi titik" dari pengaturan. */
    public void setDoubleSpacePeriod(boolean on) {
        doubleSpacePeriod = on;
        lastSpaceMs = -1;
    }

    /** Tombol "Saran kata" di pengaturan. */
    public void setSuggestionsEnabled(boolean on) {
        suggestionsEnabled = on;
        refreshSuggestions();
    }

    public void setAutoCorrect(boolean on) { autoCorrect = on; }

    public void setNextWord(boolean on) {
        nextWord = on;
        refreshSuggestions();
    }

    public void setPasteChip(boolean on) { pasteChip = on; }

    /** The clipboard changed; offers a paste chip for a short while. */
    public void onClipboardChanged(String text) {
        pasteText = text;
        pasteAt = env.nowMs();
        refreshSuggestions();
    }

    /** True where typed or copied text may be kept (not a password or other private field). */
    public boolean mayRemember() { return !isPrivate(); }

    /** Insert text chosen in the clipboard panel. */
    public void insertText(String text) {
        InputConnection ic = host.inputConnection();
        if (ic == null || text == null) return;
        forgetPending();
        typeText(ic, text, false);
    }

    private void forgetPending() {
        revertFrom = null;
        revertTo = null;
        revertPos = -1;
        swiped = null;
    }

    /** Untuk tombol "Hapus data belajar" di pengaturan. */
    public void forgetLearnedData() {
        Native.forgetLearned();
        env.saveLearned("");
    }

    private boolean isPrivate() { return (policy & Native.P_PRIVATE) != 0; }

    private static long pack(int a, int b) { return ((long) a << 32) | (b & 0xFFFFFFFFL); }

    private void expectSelection() {
        acceptNextUpdate = false;
        if (expectedSel.size() >= MAX_PENDING_SEL) expectedSel.pollFirst();
        expectedSel.addLast(pack(selStart, selEnd));
    }

    // ---------- CoreKeyboardListener ----------

    @Override
    public void onKey(String action) {
        if (action == null) return;
        InputConnection ic = host.inputConnection();
        if (emojiState == EMOJI_SEARCH && handleSearchKey(action)) return;
        if (emojiState == EMOJI_PANEL && handlePanelKey(action)) return;
        if (!action.equals("space")) lastSpaceMs = -1;
        if (action.equals("bksp") && revert(ic)) return;
        if (!action.equals("shift") && !action.equals("sym") && !action.equals("abc")) forgetPending();
        if (action.startsWith("c:")) {
            typeText(ic, action.substring(2), true);
        } else if (action.startsWith("t:")) {
            typeText(ic, action.substring(2), false);
        } else if (action.equals("space")) {
            typeSpace(ic);
        } else if (action.equals("bksp")) {
            backspace(ic);
        } else if (action.equals("enter")) {
            enter(ic);
        } else if (action.equals("shift")) {
            // Saat huruf besar otomatis menyala, satu ketukan mematikannya (bukan mengunci),
            // dan tidak dinyalakan lagi sampai teks atau kursor berubah.
            if (autoShift) {
                autoShift = false;
                suppressAuto = true;
            } else {
                shiftState = (shiftState + 1) % 3;
            }
            ui.setShiftState(displayShift());
            rebuild();
        } else if (action.equals("sym")) {
            page = Native.PAGE_SYMBOLS;
            rebuild();
        } else if (action.equals("abc")) {
            page = Native.PAGE_ALPHA;
            rebuild();
        } else if (action.equals("emoji")) {
            if (!isPrivate()) enterPanel();
        }
    }

    @Override
    public void onSuggestion(String word) {
        InputConnection ic = host.inputConnection();
        if (ic == null || word == null || word.isEmpty()) return;
        lastSpaceMs = -1;
        if (emojiState == EMOJI_SEARCH) {
            pickEmoji(word);
            return;
        }
        if (word.charAt(0) == CLIP_MARK) {
            String clip = pasteText;
            pasteText = null;
            if (clip != null) insertText(clip);
            return;
        }
        String current = currentWord(ic);
        // Right after a swipe the alternatives replace the swiped word and its space.
        if (current.isEmpty() && swiped != null) {
            CharSequence b = ic.getTextBeforeCursor(swiped.length() + 1, 0);
            if (b != null && b.toString().equals(swiped + " ")) current = swiped + " ";
        }
        forgetPending();
        String prev = previousWord(ic, current.length());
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
        if (!prev.isEmpty()) Native.learnPair(inputType, prev, word);
        afterEdit();
    }

    @Override
    public void onSwipeWord(String keys, float keyWidth, String path) {
        InputConnection ic = host.inputConnection();
        if (ic == null || emojiState != EMOJI_OFF || page != Native.PAGE_ALPHA) return;
        List<String> words = Native.gesture(inputType, keys, keyWidth, path);
        if (words.isEmpty()) return;
        forgetPending();
        lastSpaceMs = -1;
        boolean upper = displayShift() != 0;
        boolean lock = shiftState == 2;
        for (int i = 0; i < words.size(); i++) {
            String w = words.get(i);
            if (lock) words.set(i, w.toUpperCase());
            else if (upper) words.set(i, Character.toUpperCase(w.charAt(0)) + w.substring(1));
        }
        CharSequence b = ic.getTextBeforeCursor(1, 0);
        boolean needSpace = b != null && b.length() == 1 && !Character.isWhitespace(b.charAt(0));
        String word = words.get(0);
        String prev = previousWord(ic, 0);
        if (needSpace) commit(ic, " ");
        commit(ic, word + " ");
        autoShift = false;
        if (shiftState == 1) shiftState = 0;
        Native.learn(inputType, word);
        if (!prev.isEmpty()) Native.learnPair(inputType, prev, word);
        rebuild();
        afterEdit();
        swiped = word;
        if (suggestionsEnabled && words.size() > 1) ui.setSuggestions(words.subList(1, words.size()));
    }

    @Override
    public void onEmoji(String emoji) {
        pickEmoji(emoji);
    }

    @Override
    public void onSpaceSwipe(int steps) {
        InputConnection ic = host.inputConnection();
        if (ic == null) return;
        lastSpaceMs = -1;
        int pos = CoreCursorMover.move(ic, selStart, selEnd, steps);
        selStart = pos;
        selEnd = pos;
        expectSelection();
        refreshSuggestions();
    }

    @Override
    public void onTool(int tool) {
        InputConnection ic = host.inputConnection();
        if (ic == null || isPrivate()) return;
        lastSpaceMs = -1;
        forgetPending();
        if (tool == TOOL_CLIPS) {
            env.openClipboard();
            return;
        }
        if (tool == TOOL_UNDO) {
            applyEdit(ic, Native.undo());
        } else if (tool == TOOL_REDO) {
            applyEdit(ic, Native.redo());
        } else if (tool == TOOL_SELECT_ALL) {
            acceptNextUpdate = true;
            ic.performContextMenuAction(android.R.id.selectAll);
        } else if (tool == TOOL_COPY) {
            copySelection(ic);
        } else if (tool == TOOL_CUT) {
            if (copySelection(ic)) backspace(ic);
        } else if (tool == TOOL_PASTE) {
            String clip = env.readClipboard();
            if (clip != null && !clip.isEmpty()) {
                typeText(ic, clip, false);
            }
        }
    }

    /** Menyalin teks terpilih ke clipboard. False jika tidak ada seleksi. */
    private boolean copySelection(InputConnection ic) {
        if (selEnd <= selStart) return false;
        CharSequence sel = ic.getSelectedText(0);
        if (sel == null || sel.length() == 0) return false;
        String text = sel.toString();
        env.writeClipboard(text);
        onKeyboardCopied(text);
        return true;
    }

    // ---------- emoji ----------

    /** Panel grid per kategori (layout halaman emoji). */
    private void enterPanel() {
        emojiState = EMOJI_PANEL;
        emojiQuery.setLength(0);
        ui.setEmoji(EMOJI_PANEL, "", Collections.<String>emptyList(), Native.emojiRecent());
        rebuild();
    }

    /** Pencarian: layout huruf biasa, strip menjadi kotak kueri dan hasil. */
    private void enterSearch() {
        emojiState = EMOJI_SEARCH;
        emojiQuery.setLength(0);
        rebuild();
        updateSearch();
    }

    private void exitEmoji() {
        emojiState = EMOJI_OFF;
        emojiQuery.setLength(0);
        env.saveEmojiRecent(Native.exportEmojiRecent());
        ui.setEmoji(EMOJI_OFF, "", Collections.<String>emptyList(), Collections.<String>emptyList());
        rebuild();
        refreshSuggestions();
    }

    private void updateSearch() {
        ui.setEmoji(EMOJI_SEARCH, emojiQuery.toString(),
                Native.emoji(emojiQuery.toString(), CoreKeyGeometry.MAX_EMOJI), Collections.<String>emptyList());
    }

    /** True jika tombol sudah ditangani panel emoji; spasi dan hapus tetap mengedit editor. */
    private boolean handlePanelKey(String action) {
        if (action.equals("abc") || action.equals("emoji")) {
            exitEmoji();
            return true;
        }
        if (action.equals("esearch")) {
            enterSearch();
            return true;
        }
        return !(action.equals("space") || action.equals("bksp"));
    }

    /** True jika tombol sudah ditangani mode cari (diarahkan ke kotak kueri). */
    private boolean handleSearchKey(String action) {
        if (action.startsWith("c:")) {
            String ch = action.substring(2);
            if (!ch.isEmpty() && (Character.isLetterOrDigit(ch.charAt(0)) || ch.equals("-"))) {
                if (emojiQuery.length() < QUERY_MAX) emojiQuery.append(ch.toLowerCase());
                updateSearch();
            }
            return true;
        }
        if (action.equals("space")) {
            if (emojiQuery.length() > 0 && emojiQuery.charAt(emojiQuery.length() - 1) != ' '
                    && emojiQuery.length() < QUERY_MAX) {
                emojiQuery.append(' ');
            }
            updateSearch();
            return true;
        }
        if (action.equals("bksp")) {
            if (emojiQuery.length() == 0) {
                enterPanel(); // kueri kosong: kembali ke panel
            } else {
                emojiQuery.setLength(emojiQuery.length() - 1);
                updateSearch();
            }
            return true;
        }
        if (action.equals("enter")) {
            exitEmoji();
            return true;
        }
        if (action.equals("emoji")) {
            enterPanel();
            return true;
        }
        if (action.equals("shift")) return false;
        return true; // sym, abc, ".com" dsb. tidak masuk kueri maupun editor
    }

    /** Menyisipkan emoji (tanpa spasi tambahan) dan mencatatnya ke riwayat. */
    private void pickEmoji(String emoji) {
        InputConnection ic = host.inputConnection();
        if (ic == null || emoji == null || emoji.isEmpty() || isPrivate()) return;
        lastSpaceMs = -1;
        commit(ic, emoji);
        Native.emojiUse(emoji);
        afterEdit();
    }

    private String enterLabel() {
        if ((imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return null;
        switch (imeOptions & EditorInfo.IME_MASK_ACTION) {
            case EditorInfo.IME_ACTION_GO: return "Buka";
            case EditorInfo.IME_ACTION_SEARCH: return "Cari";
            case EditorInfo.IME_ACTION_SEND: return "Kirim";
            case EditorInfo.IME_ACTION_NEXT: return "Lanjut";
            case EditorInfo.IME_ACTION_DONE: return "Selesai";
            case EditorInfo.IME_ACTION_PREVIOUS: return "Kembali";
            default: return null;
        }
    }

    // ---------- operasi teks ----------

    private void typeText(InputConnection ic, String text, boolean fromCharKey) {
        if (ic == null || text.isEmpty()) return;
        boolean wordChar = fromCharKey && text.length() > 0
                && (Character.isLetter(text.charAt(0)) || text.charAt(0) == '\'');
        if (!wordChar) {
            finishWord(ic, fromCharKey || text.equals(" ") || text.equals("\n"));
        }
        int beforeShift = displayShift();
        commit(ic, text);
        if (revertFrom != null) revertPos = selStart;
        autoShift = false;
        if (shiftState == 1) shiftState = 0;
        // Layout masih huruf besar dari auto-caps; tanpa rebuild, sisa kata ikut besar.
        if (displayShift() != beforeShift) rebuild();
        afterEdit();
    }

    /**
     * The word before the cursor is complete: expand a shortcut or correct a typo (only when a key ended it,
     * not a paste), then learn it.
     */
    private void finishWord(InputConnection ic, boolean typed) {
        String w = currentWord(ic);
        if (w.isEmpty()) return;
        String out = w;
        if (typed && selEnd == selStart && !isPrivate()) {
            String x = Native.expand(w);
            if (x.isEmpty() && autoCorrect) x = Native.correct(inputType, w);
            if (!x.isEmpty() && !x.equals(w)) {
                replaceBefore(ic, w, x);
                revertFrom = w;
                revertTo = x;
                out = x;
            }
        }
        String prev = previousWord(ic, out.length());
        Native.learn(inputType, out);
        if (!prev.isEmpty()) Native.learnPair(inputType, prev, out);
    }

    private void replaceBefore(InputConnection ic, String old, String now) {
        ic.beginBatchEdit();
        ic.deleteSurroundingText(old.length(), 0);
        record(false, selStart - old.length(), old);
        selStart -= old.length();
        selEnd = selStart;
        expectSelection();
        ic.commitText(now, 1);
        record(true, selStart, now);
        selStart += now.length();
        selEnd = selStart;
        ic.endBatchEdit();
        expectSelection();
    }

    /** Backspace right after a replacement brings back what was typed. */
    private boolean revert(InputConnection ic) {
        if (ic == null || revertFrom == null || selEnd != selStart || selStart != revertPos) {
            return false;
        }
        String from = revertFrom, to = revertTo;
        forgetPending();
        CharSequence b = ic.getTextBeforeCursor(to.length() + 1, 0);
        if (b == null || b.length() != to.length() + 1 || !b.toString().startsWith(to)) return false;
        String sep = b.toString().substring(to.length());
        replaceBefore(ic, to + sep, from + sep);
        Native.learn(inputType, from);
        Native.learn(inputType, from); // the user insisted: stop correcting it
        afterEdit();
        return true;
    }

    /** The word before the word of length `skip` that ends at the cursor. */
    private String previousWord(InputConnection ic, int skip) {
        CharSequence b = ic.getTextBeforeCursor(skip + 40, 0);
        if (b == null || b.length() <= skip) return "";
        int i = b.length() - skip;
        while (i > 0 && b.charAt(i - 1) == ' ') i--;
        int end = i;
        while (i > 0 && (Character.isLetter(b.charAt(i - 1)) || b.charAt(i - 1) == '\'')) i--;
        return b.subSequence(i, end).toString();
    }

    /** Spasi; dua ketukan cepat setelah kata menjadi ". " bila ketik pintar aktif. */
    private void typeSpace(InputConnection ic) {
        if (ic == null) return;
        long now = env.nowMs();
        if (doubleSpacePeriod && (policy & Native.P_SMART) != 0 && selEnd == selStart
                && lastSpaceMs >= 0 && now - lastSpaceMs <= DOUBLE_SPACE_MS) {
            CharSequence b = ic.getTextBeforeCursor(CONTEXT_CHARS, 0);
            if (b != null && Native.doubleSpace(b.toString())) {
                lastSpaceMs = -1;
                spaceToPeriod(ic);
                return;
            }
        }
        typeText(ic, " ", false);
        lastSpaceMs = now;
    }

    /** Mengganti spasi terakhir dengan ". " sebagai dua edit yang bisa di-undo. */
    private void spaceToPeriod(InputConnection ic) {
        ic.beginBatchEdit();
        ic.deleteSurroundingText(1, 0);
        record(false, selStart - 1, " ");
        selStart -= 1;
        selEnd = selStart;
        expectSelection(); // editor boleh mengirim update antara setelah penghapusan
        ic.commitText(". ", 1);
        record(true, selStart, ". ");
        selStart += 2;
        selEnd = selStart;
        ic.endBatchEdit();
        expectSelection();
        if (shiftState == 1) shiftState = 0;
        rebuild();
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
            // Termux dan sejenisnya tidak melaporkan seleksi awal (0) dan mengosongkan teks
            // sebelum kursor, padahal terminal masih punya isi. Tetap kirim hapus satu karakter.
            ic.deleteSurroundingText(1, 0);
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
        suppressAuto = false; // teks berubah: keputusan pengguna soal huruf besar otomatis sudah usang
        applyAutoCaps();
        refreshSuggestions();
    }

    /**
     * Huruf besar otomatis: awal kalimat menurut aplikasi (caps mode) atau aturan ketik pintar.
     * Tidak menyala di tengah kata, setelah tanda hubung antar huruf, atau setelah emoji;
     * tidak menimpa caps lock; dan tidak kembali menyala setelah pengguna membatalkannya.
     */
    private void applyAutoCaps() {
        InputConnection ic = host.inputConnection();
        boolean capPolicy = (policy & Native.P_AUTOCAP) != 0;
        boolean smart = (policy & Native.P_SMART) != 0;
        boolean want = false;
        if (ic != null && autoCapitalize && (capPolicy || smart) && shiftState != 2 && !suppressAuto) {
            CharSequence before = ic.getTextBeforeCursor(CONTEXT_CHARS, 0);
            if (!insideWord(before)) {
                if (capPolicy && ic.getCursorCapsMode(inputType) != 0) {
                    want = true;
                } else if (smart) {
                    want = Native.sentenceStart(before == null ? "" : before.toString());
                }
            }
        }
        if (want != autoShift) {
            autoShift = want;
            rebuild();
            return;
        }
        ui.setShiftState(displayShift());
    }

    /**
     * True bila karakter tepat sebelum kursor menandakan kita masih di dalam kata:
     * huruf, angka, apostrof, garis bawah, emoji (pasangan surrogate, tanda variasi, ZWJ, simbol),
     * atau tanda hubung yang didahului huruf/angka.
     */
    static boolean insideWord(CharSequence b) {
        if (b == null || b.length() == 0) return false;
        int n = b.length();
        char c = b.charAt(n - 1);
        if (Character.isLetterOrDigit(c) || c == '\'' || c == '_' || c == '\u200D' || Character.isSurrogate(c)) {
            return true;
        }
        if (c == '-') return n >= 2 && Character.isLetterOrDigit(b.charAt(n - 2));
        int t = Character.getType(c);
        return t == Character.OTHER_SYMBOL || t == Character.NON_SPACING_MARK || t == Character.ENCLOSING_MARK;
    }

    /** 0 mati, 1 sekali/otomatis, 2 kunci. */
    private int displayShift() {
        return shiftState != 0 ? shiftState : (autoShift ? 1 : 0);
    }

    private int effectivePage() {
        return emojiState == EMOJI_PANEL ? Native.PAGE_EMOJI : page;
    }

    /** Kirim layout ke Ui hanya bila state-nya berubah; satu ketukan tidak boleh membangun dua kali. */
    private void rebuild() {
        int pg = effectivePage();
        boolean sh = pg == Native.PAGE_ALPHA && displayShift() != 0;
        boolean land = env.isLandscape();
        long key = ((long) inputType << 8) | ((long) pg << 4) | (sh ? 8L : 0L) | (land ? 4L : 0L) | (oneHand & 3);
        if (key != lastLayoutKey) {
            lastLayoutKey = key;
            ui.setLayout(Native.layout(inputType, pg, sh, land, oneHand));
        }
        ui.setShiftState(displayShift());
    }

    private void refreshSuggestions() {
        InputConnection ic = host.inputConnection();
        if (ic == null || !suggestionsEnabled || (policy & Native.P_SUGGEST) == 0) {
            ui.setSuggestions(Collections.<String>emptyList());
            return;
        }
        String w = currentWord(ic);
        List<String> out = new ArrayList<>();
        if (!w.isEmpty()) {
            out.addAll(Native.suggest(inputType, w, 3));
        } else {
            if (pasteChip && pasteText != null && !pasteText.isEmpty() && env.nowMs() - pasteAt < PASTE_CHIP_MS) {
                String p = pasteText.replace('\n', ' ');
                out.add(CLIP_MARK + (p.length() > 24 ? p.substring(0, 24) : p));
            }
            if (nextWord) {
                CharSequence b = ic.getTextBeforeCursor(1, 0);
                if (b != null && b.length() == 1 && b.charAt(0) == ' ') {
                    out.addAll(Native.nextWords(inputType, previousWord(ic, 0), 3 - out.size()));
                }
            }
        }
        ui.setSuggestions(out);
    }

    private String currentWord(InputConnection ic) {
        CharSequence b = ic.getTextBeforeCursor(40, 0);
        if (b == null) return "";
        int i = b.length();
        while (i > 0 && (Character.isLetter(b.charAt(i - 1)) || b.charAt(i - 1) == '\'')) i--;
        return b.subSequence(i, b.length()).toString();
    }

    // ---------- clipboard ----------

    /** Dipanggil saat keyboard menyalin teks. Jika auto-hapus aktif: hanya hash disimpan, dibersihkan setelah 30 detik. */
    public void onKeyboardCopied(String text) {
        if (text == null || !autoClearClipboard) return;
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
    int emojiStateForTest() { return emojiState; }
    boolean autoShiftForTest() { return autoShift; }
}
