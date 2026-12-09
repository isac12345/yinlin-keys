package com.yinlin.keys;

import android.view.inputmethod.InputConnection;
import java.lang.reflect.Proxy;
import java.util.*;

public class SelfTest {
    static int pass = 0, fail = 0;
    static void check(String name, Object got, Object want) {
        if (Objects.equals(got, want)) { pass++; }
        else { fail++; System.out.println("FAIL " + name + ": got=" + got + " want=" + want); }
    }

    // ---- editor palsu ----
    static class Ed {
        StringBuilder t = new StringBuilder();
        int s = 0, e = 0;
        List<int[]> updates = new ArrayList<>();
        int lastAction = -1;
        boolean stickyCaps; // aplikasi yang selalu melapor caps walau sudah di tengah kata
        void note() { updates.add(new int[] {s, e}); }
        InputConnection ic = (InputConnection) Proxy.newProxyInstance(
            InputConnection.class.getClassLoader(), new Class<?>[] {InputConnection.class},
            (proxy, m, a) -> {
                switch (m.getName()) {
                    case "beginBatchEdit": case "endBatchEdit": return true;
                    case "commitText": {
                        String x = a[0].toString();
                        t.replace(s, e, x); s = s + x.length(); e = s; note(); return true; }
                    case "deleteSurroundingText": {
                        int b = (Integer) a[0], af = (Integer) a[1];
                        int from = Math.max(0, s - b), to = Math.min(t.length(), s + af);
                        t.delete(from, to); s = from; e = s; note(); return true; }
                    case "getTextBeforeCursor": return t.substring(Math.max(0, s - (Integer) a[0]), s);
                    case "getTextAfterCursor": return t.substring(e, Math.min(t.length(), e + (Integer) a[0]));
                    case "getSelectedText": return e > s ? t.substring(s, e) : null;
                    case "setSelection": s = (Integer) a[0]; e = (Integer) a[1]; note(); return true;
                    case "performEditorAction": lastAction = (Integer) a[0]; return true;
                    case "performContextMenuAction": s = 0; e = t.length(); note(); return true;
                    case "getCursorCapsMode": {
                        if (stickyCaps) return 0x4000;
                        String b = t.substring(0, s);
                        return (b.isEmpty() || b.endsWith(". ")) ? 0x4000 : 0; }
                }
                return null;
            });
        void flush(CoreKeyboardController c) { for (int[] u : updates) c.onUpdateSelection(u[0], u[1]); updates.clear(); }
    }

    static class FakeUi implements CoreKeyboardController.Ui {
        Native.LayoutSpec layout; int[] palette; boolean priv; int shift = -1; List<String> sugg = new ArrayList<>(); boolean tools;
        public void setLayout(Native.LayoutSpec s) { layout = s; }
        public void setPalette(int[] p) { palette = p; }
        int theme = -1;
        public void setTheme(int t) { theme = t; }
        public void setPrivate(boolean p) { priv = p; }
        public void setShiftState(int s) { shift = s; }
        public void setSuggestions(List<String> w) { sugg = new ArrayList<>(w); }
        public void setToolsEnabled(boolean e) { tools = e; }
        String enterLabel; boolean emojiOn; String emojiQuery = ""; List<String> emojiResults = new ArrayList<>();
        public void setEnterLabel(String l) { enterLabel = l; }
        public void setEmojiMode(boolean on, String q, List<String> r) { emojiOn = on; emojiQuery = q; emojiResults = new ArrayList<>(r); }
    }

    static class FakeEnv implements CoreKeyboardController.Env {
        String learned = ""; boolean landscape; long now = 1000; String clip = ""; List<Runnable> posted = new ArrayList<>();
        public String loadLearned() { return learned; }
        public void saveLearned(String d) { learned = d; }
        public boolean isLandscape() { return landscape; }
        public long nowMs() { return now; }
        public void postDelayed(Runnable r, long ms) { posted.add(r); }
        public void removeCallbacks(Runnable r) { posted.remove(r); }
        public String readClipboard() { return clip; }
        public void writeClipboard(String t) { clip = t; }
        public void clearClipboard() { clip = ""; }
    }

    static class Rig {
        Ed ed = new Ed(); FakeUi ui = new FakeUi(); FakeEnv env = new FakeEnv(); 
        CoreKeyboardController c = new CoreKeyboardController(ui,
            new CoreKeyboardController.Host() {
                public InputConnection inputConnection() { return ed.ic; }
            }, env);
        void start(int inputType, int ime) { ed = new Ed(); c.onStartInput(inputType, ime, 0, 0); }
        void type(String s) { for (char ch : s.toCharArray()) c.onKey("c:" + ch); }
        String text() { return ed.t.toString(); }
    }

    static final int TEXT = 0x4001; // text + cap sentences
    static final int PASSWORD = 0x81, PIN = 0x12;

    public static void main(String[] args) {
        Native.resetField();

        // 1. mengetik, saran, auto-caps
        Rig r = new Rig();
        r.start(TEXT, 0);
        check("autocaps at start", r.ui.shift, 1);
        check("layout uppercase at start", r.ui.layout.rows.get(0).get(0).label, "Q");
        r.type("Hai ");
        check("typed text", r.text(), "Hai ");
        check("shift off after first letter", r.ui.shift, 0);
        r.type("mak");
        check("suggest makan", r.ui.sugg.contains("makan"), true);
        check("tools shown", r.ui.tools, true);

        // 1b. auto-caps: satu ketukan shift mematikan, bukan langsung mengunci
        r = new Rig(); r.start(TEXT, 0);
        check("auto shift on at start", r.ui.shift, 1);
        r.c.onKey("shift");
        check("shift tap cancels auto caps", r.ui.shift, 0);
        r.c.onKey("c:a"); r.ed.flush(r.c);
        check("lowercase after cancel", r.text(), "a");
        r.c.onKey("shift");
        check("shift once manual", r.ui.shift, 1);

        // 1c. aplikasi yang selalu melapor caps tidak membuat huruf besar nyangkut
        r = new Rig(); r.start(TEXT, 0);
        r.ed.stickyCaps = true;
        r.type("Hai");
        check("sticky caps: shift off after first letter", r.ui.shift, 0);
        check("sticky caps: layout lowercase", r.ui.layout.rows.get(0).get(0).label, "q");

        // 2. update seleksi tertunda saat mengetik cepat tidak menghapus riwayat
        r = new Rig(); r.start(0x1, 0);
        r.type("abc");
        r.ed.flush(r.c);
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO);
        check("undo word after rapid typing", r.text(), "");
        r.c.onTool(CoreKeyboardListener.TOOL_REDO);
        check("redo word", r.text(), "abc");

        // 2b. update seleksi duplikat setelah undo tidak boleh menghapus redo
        r = new Rig(); r.start(0x1, 0);
        r.type("abc"); r.ed.flush(r.c);
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO);
        r.ed.flush(r.c);
        r.ed.note(); r.ed.flush(r.c); // aplikasi kadang mengirim update yang sama dua kali
        r.c.onTool(CoreKeyboardListener.TOOL_REDO);
        check("redo survives duplicate update", r.text(), "abc");

        // 2c. aplikasi tanpa seleksi awal (Termux): hapus tetap jalan walau controller di posisi 0
        r = new Rig(); r.start(0x1, 0);
        r.ed.t.append("ab"); r.ed.s = r.ed.e = 2; r.ed.updates.clear();
        r.c.onKey("bksp"); r.ed.flush(r.c);
        check("backspace works without initial selection", r.text(), "a");
        r.c.onKey("bksp"); r.ed.flush(r.c);
        check("backspace keeps working at zero", r.text(), "");

        // 3. kursor digeser dari luar -> riwayat dihapus
        r = new Rig(); r.start(0x1, 0);
        r.type("abc");
        r.ed.flush(r.c);
        r.ed.s = 0; r.ed.e = 0; r.ed.note(); r.ed.flush(r.c); // ketuk di luar IME
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO);
        check("history cleared on external move", r.text(), "abc");

        // 4. emoji: backspace, undo, redo
        r = new Rig(); r.start(0x1, 0);
        r.c.onKey("c:\uD83D\uDE00"); r.ed.flush(r.c);
        r.c.onKey("bksp"); r.ed.flush(r.c);
        check("backspace removes whole emoji", r.text(), "");
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO);
        check("undo restores emoji", r.text(), "\uD83D\uDE00");
        r.c.onTool(CoreKeyboardListener.TOOL_REDO);
        check("redo deletes emoji again", r.text(), "");

        // 5. geser spasi per code point
        r = new Rig(); r.start(0x1, 0);
        r.ed.t.append("a\uD83D\uDE00b"); r.ed.s = r.ed.e = 4;
        r.c.onStartInput(0x1, 0, 4, 4);
        r.c.onSpaceSwipe(-1); check("swipe -1", r.ed.s, 3);
        r.c.onSpaceSwipe(-1); check("swipe -1 over emoji", r.ed.s, 1);
        r.c.onSpaceSwipe(1); check("swipe +1 over emoji", r.ed.s, 3);
        r.c.onSpaceSwipe(-10); check("swipe clamps left", r.ed.s, 0);
        r.c.onSpaceSwipe(10); check("swipe clamps right", r.ed.s, 4);

        // 6. password: tanpa saran, tanpa undo, tanpa belajar
        r = new Rig(); r.start(PASSWORD, 0);
        check("password private ui", r.ui.priv, true);
        check("password tools off", r.ui.tools, false);
        r.type("rahasiabanget"); r.c.onKey("space");
        check("password text typed", r.text(), "rahasiabanget ");
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO);
        check("password undo does nothing", r.text(), "rahasiabanget ");
        check("password no suggestions", r.ui.sugg.isEmpty(), true);
        check("password not learned", Native.suggest(0x1, "rahasiaban", 3).isEmpty(), true);

        // 7. PIN -> numpad
        r = new Rig(); r.start(PIN, 0);
        check("pin numpad", r.ui.layout.kind, "Numpad");
        check("pin private", r.ui.priv, true);

        // 8. mengganti seleksi lalu undo dua kali
        r = new Rig(); r.start(0x1, 0);
        r.type("abc"); r.ed.flush(r.c);
        r.ed.s = 0; r.ed.e = 3; r.ed.note(); r.ed.flush(r.c);
        r.c.onStartInput(0x1, 0, 0, 3); // simulasikan seleksi awal
        r.ed.s = 0; r.ed.e = 3;
        r.c.onKey("c:x"); r.ed.flush(r.c);
        check("selection replaced", r.text(), "x");
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO);
        check("undo insert x", r.text(), "");
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO);
        check("undo restores selected text", r.text(), "abc");

        // 9. memilih saran
        r = new Rig(); r.start(0x1, 0);
        r.type("mak"); r.ed.flush(r.c);
        r.c.onSuggestion("makan"); r.ed.flush(r.c);
        check("suggestion committed", r.text(), "makan ");
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO);
        check("undo suggestion", r.text(), "");
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO);
        check("undo restores typed prefix", r.text(), "mak");

        // 9b. editor hanya mengirim update akhir (batch digabung)
        r = new Rig(); r.start(0x1, 0);
        r.type("mak"); r.ed.flush(r.c);
        r.c.onSuggestion("makan");
        int[] last = r.ed.updates.get(r.ed.updates.size() - 1); r.ed.updates.clear(); r.c.onUpdateSelection(last[0], last[1]);
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO); r.c.onTool(CoreKeyboardListener.TOOL_UNDO);
        check("undo works with coalesced updates", r.text(), "mak");

        // 10. enter
        r = new Rig(); r.start(0x1, 4); // IME_ACTION_SEND
        r.type("hi"); r.c.onKey("enter");
        check("enter performs action", r.ed.lastAction, 4);
        check("enter no newline", r.text(), "hi");
        r = new Rig(); r.start(0x1, 0x40000000 | 4);
        r.type("hi"); r.c.onKey("enter");
        check("no-enter-action gives newline", r.text(), "hi\n");

        // 11. clipboard TTL
        r = new Rig(); r.start(0x1, 0);
        r.c.onKeyboardCopied("tidak dicatat");
        check("auto clear off by default", r.env.posted.size(), 0);
        r.c.setAutoClearClipboard(true);
        r.env.clip = "rahasia"; r.c.onKeyboardCopied("rahasia");
        check("check scheduled", r.env.posted.size(), 1);
        r.env.now = 20000; run(r.env);
        check("not cleared before ttl", r.env.clip, "rahasia");
        r.env.now = 32000; run(r.env);
        check("cleared after ttl", r.env.clip, "");
        r.env.clip = "dari keyboard"; r.c.onKeyboardCopied("dari keyboard");
        r.env.clip = "salinan dari app lain"; r.env.now = 99000; run(r.env);
        check("foreign clip untouched", r.env.clip, "salinan dari app lain");

        // 12. siklus shift
        r = new Rig(); r.start(0x1, 0);
        r.c.onKey("shift"); check("shift once", r.ui.shift, 1);
        r.c.onKey("shift"); check("shift lock", r.ui.shift, 2);
        r.c.onKey("c:A"); check("lock stays", r.ui.shift, 2);
        r.c.onKey("shift"); check("shift off", r.ui.shift, 0);

        // 13. kata belajar disimpan, dipulihkan, dihapus
        r = new Rig(); r.start(0x1, 0);
        r.type("yinlinkeren"); r.c.onKey("space"); r.type("yinlinkeren"); r.c.onKey("space");
        r.c.onFinishInput();
        check("saved learned", r.env.learned.contains("yinlinkeren"), true);
        Native.forgetLearned();
        check("forgotten", Native.suggest(0x1, "yinlink", 2).isEmpty(), true);
        Rig r2 = new Rig(); r2.env.learned = r.env.learned;
        r2 = new Rig2(r.env.learned).rig;
        check("restored learned", Native.suggest(0x1, "yinlink", 2).contains("yinlinkeren"), true);
        r2.c.forgetLearnedData();
        check("forget clears prefs", r2.env.learned, "");

        // 14. geometri
        Native.LayoutSpec spec = Native.layout(0x1, false, false, false, 0);
        CoreKeyGeometry g = CoreKeyGeometry.compute(spec, 1080f, 3f);
        boolean inside = true;
        for (CoreKeyGeometry.Cell c : g.cells) inside &= c.l >= 0 && c.r <= 1080f && c.t >= g.stripHeight && c.b <= g.totalHeight;
        check("cells inside", inside, true);
        int total = 0; for (List<Native.Key> row : spec.rows) total += row.size();
        check("cell count", g.cells.size(), total);
        CoreKeyGeometry.Cell q = g.cells.get(0);
        check("hit center", g.hit((q.l + q.r) / 2, (q.t + q.b) / 2), q);
        check("hit in gap goes to neighbour", g.hit(q.r + 3f, (q.t + q.b) / 2) != null, true);
        check("hit strip none", g.hit(100f, 10f), null);
        List<CoreKeyGeometry.Item> sug = g.stripItems(CoreKeyGeometry.MODE_SUGGEST, 3, true);
        check("suggest: 3 chips + toggle", sug.size(), 4);
        List<CoreKeyGeometry.Item> tl = g.stripItems(CoreKeyGeometry.MODE_TOOLS, 0, true);
        check("tools: 6 tools + toggle", tl.size(), 7);
        List<CoreKeyGeometry.Item> em = g.stripItems(CoreKeyGeometry.MODE_EMOJI, 6, true);
        int chips = 0; for (CoreKeyGeometry.Item it : em) if (it.type == CoreKeyGeometry.CHIP) chips++;
        check("emoji: has query box", em.get(0).type, CoreKeyGeometry.QUERY);
        check("emoji: at least 4 chips fit", chips >= 4 && chips <= 6, true);
        check("private strip empty", g.stripItems(CoreKeyGeometry.MODE_PRIVATE, 3, true).size(), 0);
        for (List<CoreKeyGeometry.Item> li : Arrays.asList(sug, tl, em)) {
            boolean overlap = false, outside = false;
            for (int a = 0; a < li.size(); a++) {
                CoreKeyGeometry.Item x = li.get(a);
                outside |= x.l < g.contentLeft || x.r > g.contentLeft + g.contentWidth;
                for (int b = a + 1; b < li.size(); b++) {
                    CoreKeyGeometry.Item y = li.get(b);
                    if (x.l < y.r - 0.01f && y.l < x.r - 0.01f) overlap = true;
                }
            }
            check("strip no overlap", overlap, false);
            check("strip inside content", outside, false);
        }
        check("no toggle when not allowed", g.stripItems(CoreKeyGeometry.MODE_SUGGEST, 3, false).size(), 3);
        CoreKeyGeometry narrow = CoreKeyGeometry.compute(spec, 600f, 3f); // 200dp
        check("narrow: no toggle", narrow.stripItems(CoreKeyGeometry.MODE_SUGGEST, 2, true).size(), 2);
        check("narrow: tools mode falls back to chips", narrow.stripItems(CoreKeyGeometry.MODE_TOOLS, 2, true).size(), 2);
        Native.LayoutSpec right = Native.layout(0x1, false, false, false, 2);
        CoreKeyGeometry gr = CoreKeyGeometry.compute(right, 1080f, 3f);
        boolean allRight = true;
        for (CoreKeyGeometry.Cell c : gr.cells) allRight &= c.l >= 1080f * 0.22f;
        check("one-hand right aligned", allRight, true);
        check("one-hand cell width shrinks", gr.contentWidth < 1080f, true);

        // 15. salin / potong / tempel (via clipboard, tercatat untuk undo)
        r = new Rig(); r.start(0x1, 0);
        r.type("hello"); r.ed.flush(r.c);
        r.c.onTool(CoreKeyboardListener.TOOL_SELECT_ALL); r.ed.flush(r.c);
        check("select all range", r.ed.s + "-" + r.ed.e, "0-5");
        r.c.onTool(CoreKeyboardListener.TOOL_COPY); r.ed.flush(r.c);
        check("copy puts text in clipboard", r.env.clip, "hello");
        check("copy keeps text", r.text(), "hello");
        r.env.clip = ""; r.c.onTool(CoreKeyboardListener.TOOL_CUT); r.ed.flush(r.c);
        check("cut removes text", r.text(), "");
        check("cut fills clipboard", r.env.clip, "hello");
        r.c.onTool(CoreKeyboardListener.TOOL_PASTE); r.ed.flush(r.c);
        check("paste inserts clipboard", r.text(), "hello");
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO); check("undo paste", r.text(), "");
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO); check("undo cut", r.text(), "hello");
        r = new Rig(); r.start(0x1, 0);
        r.c.onTool(CoreKeyboardListener.TOOL_COPY);
        check("copy without selection does nothing", r.env.clip, "");

        // 16. Pilih semua tidak menghapus riwayat undo
        r = new Rig(); r.start(0x1, 0);
        r.type("abc"); r.ed.flush(r.c);
        r.c.onTool(CoreKeyboardListener.TOOL_SELECT_ALL); r.ed.flush(r.c);
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO);
        check("undo still works after select all", r.text(), "");

        // 17. label Enter
        r = new Rig();
        r.start(0x1, 3); check("enter label Cari", r.ui.enterLabel, "Cari");
        r.start(0x1, 4); check("enter label Kirim", r.ui.enterLabel, "Kirim");
        r.start(0x1, 2); check("enter label Buka", r.ui.enterLabel, "Buka");
        r.start(0x1, 6); check("enter label Selesai", r.ui.enterLabel, "Selesai");
        r.start(0x1, 0); check("enter label default", r.ui.enterLabel, null);
        r.start(0x1, 0x40000000 | 4); check("enter label none with NO_ENTER_ACTION", r.ui.enterLabel, null);

        // 18. panel emoji
        r = new Rig(); r.start(0x1, 0);
        r.c.onKey("emoji");
        check("emoji on", r.ui.emojiOn, true);
        check("popular emoji shown", r.ui.emojiResults.size(), 6);
        check("first popular", r.ui.emojiResults.get(0), "\uD83D\uDE00");
        r.type("nangis");
        check("query typed to box not editor", r.ui.emojiQuery + "|" + r.text(), "nangis|");
        check("indonesian search finds crying", r.ui.emojiResults.get(0), "\uD83D\uDE2D");
        r.c.onSuggestion("\uD83D\uDE2D"); r.ed.flush(r.c);
        check("emoji inserted without space", r.text(), "\uD83D\uDE2D");
        check("emoji mode stays open", r.ui.emojiOn, true);
        r.c.onTool(CoreKeyboardListener.TOOL_UNDO); check("undo emoji", r.text(), "");
        for (int k = 0; k < 6; k++) r.c.onKey("bksp");
        check("backspace edits query", r.ui.emojiQuery, "");
        check("still on with empty query", r.ui.emojiOn, true);
        r.c.onKey("bksp");
        check("backspace on empty query exits", r.ui.emojiOn, false);
        r.c.onKey("emoji"); r.c.onKey("emoji");
        check("emoji key toggles off", r.ui.emojiOn, false);
        r.c.onKey("emoji"); r.c.onKey("enter");
        check("enter exits emoji mode", r.ui.emojiOn, false);
        r.type("ok");
        check("typing resumes in editor", r.text(), "ok");
        r = new Rig(); r.start(PASSWORD, 0);
        r.c.onKey("emoji");
        check("no emoji mode in private fields", r.ui.emojiOn, false);

        Native.resetField();
        System.out.println("pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run(FakeEnv env) {
        List<Runnable> copy = new ArrayList<>(env.posted);
        env.posted.clear();
        for (Runnable x : copy) x.run();
    }

    /** Controller baru dengan data belajar tersimpan (mensimulasikan restart proses). */
    static class Rig2 {
        final Rig rig = new Rig();
        Rig2(String learned) {
            rig.env.learned = learned;
            Native.importLearned(learned);
        }
    }
}
