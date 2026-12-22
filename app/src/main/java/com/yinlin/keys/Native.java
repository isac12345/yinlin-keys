package com.yinlin.keys;

import android.graphics.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * Jembatan ke libyinlin_core.so. Semua pemanggilan aman: bila library gagal dimuat
 * atau native mengembalikan null, hasilnya fallback (kolom dianggap privat, layout QWERTY dasar).
 */
public final class Native {
    private Native() {}

    // Bitflag kebijakan
    public static final int P_PRIVATE = 1;
    public static final int P_SUGGEST = 2;
    public static final int P_LEARN = 4;
    public static final int P_CLIPBOARD = 8;
    public static final int P_AUTOCAP = 16;
    /** Ketik pintar (titik otomatis, huruf besar awal kalimat): hanya kolom teks biasa. */
    public static final int P_SMART = 32;

    /** Halaman layout; sama dengan crate::PAGE_* di Rust. */
    public static final int PAGE_ALPHA = 0;
    public static final int PAGE_SYMBOLS = 1;
    public static final int PAGE_EMOJI = 2;
    /** Jumlah tab emoji: Populer + 9 kategori. */
    public static final int EMOJI_TABS = 10;

    private static final boolean LOADED;
    static {
        boolean ok;
        try {
            System.loadLibrary("yinlin_core");
            ok = true;
        } catch (UnsatisfiedLinkError | SecurityException e) {
            ok = false;
        }
        LOADED = ok;
    }

    public static boolean isAvailable() { return LOADED; }

    private static native int nativePolicy(int inputType);
    private static native String nativeLayout(int inputType, int page, boolean shift, boolean landscape, int oneHand);
    private static native String nativeSuggest(int inputType, String prefix, int max);
    private static native void nativeLearn(int inputType, String word);
    private static native String nativeExportLearned();
    private static native void nativeImportLearned(String data);
    private static native void nativeForgetLearned();
    private static native String nativeEmoji(String query, int max);
    private static native String nativeEmojiCategory(int idx);
    private static native void nativeEmojiUse(String emoji);
    private static native String nativeEmojiRecent();
    private static native void nativeEmojiRecentImport(String data);
    private static native boolean nativeSentenceStart(String before);
    private static native boolean nativeDoubleSpace(String before);
    private static native String nativePaletteExt(int theme);
    private static native void nativeMotionEnabled(boolean on);
    private static native void nativeMotionPress(int slot, long now);
    private static native void nativeMotionRelease(int slot, long now);
    private static native void nativeMotionPopup(boolean open, long now);
    private static native void nativeMotionSuggest(long now);
    private static native void nativeMotionEmoji(boolean open, long now);
    private static native void nativeMotionTheme(long now);
    private static native void nativeMotionFling(float velocity, long now);
    private static native void nativeMotionFlingStop();
    private static native boolean nativeMotionFrame(long now, float[] out);
    private static native int nativeMotionFrameLen();
    private static native String nativePalette(int theme);
    private static native void nativeRecordEdit(int inputType, int kind, int pos, String text);
    private static native String nativeUndo();
    private static native String nativeRedo();
    private static native void nativeResetField();
    private static native void nativeSwipeBegin(float stepPx);
    private static native int nativeSwipeFeed(float dx);
    private static native void nativeClipNote(long nowMs, String text);
    private static native boolean nativeClipShouldClear(long nowMs, String current);
    private static native void nativeClipDone();
    private static native int nativeMigrateTheme(int legacyBg);
    private static native void nativeSetLayoutOptions(boolean numberRow, int keySize);
    private static native void nativeLoadWords(String tsv);
    private static native void nativeLearnPair(int inputType, String prev, String word);
    private static native String nativeNextWords(int inputType, String prev, int max);
    private static native String nativeCorrect(int inputType, String word);
    private static native String nativeExpand(String word);
    private static native boolean nativeShortcutSet(String trigger, String expansion);
    private static native void nativeShortcutRemove(String trigger);
    private static native String nativeShortcutExport();
    private static native void nativeShortcutImport(String data);
    private static native String nativeGesture(int inputType, String keys, float keyWidth, String path);
    private static native void nativeClipAdd(String text, long nowMs);
    private static native void nativeClipOp(int op, int index, long nowMs);
    private static native String nativeClipExport();
    private static native void nativeClipImport(String data);

    /** Gagal aman: jika native tidak ada, kolom dianggap privat (tanpa saran/clipboard). */
    public static int policy(int inputType) {
        if (!LOADED) return P_PRIVATE;
        try { return nativePolicy(inputType); } catch (Throwable t) { return P_PRIVATE; }
    }

    public static List<String> suggest(int inputType, String prefix, int max) {
        return lines(LOADED ? safe(() -> nativeSuggest(inputType, prefix, max)) : null);
    }

    public static void learn(int inputType, String word) {
        if (!LOADED) return;
        try { nativeLearn(inputType, word); } catch (Throwable ignored) {}
    }

    /** Simpan hasilnya ke SharedPreferences saat keyboard ditutup. */
    public static String exportLearned() {
        String s = LOADED ? safe(Native::nativeExportLearned) : null;
        return s == null ? "" : s;
    }

    /** Panggil sekali saat IME dibuat, dengan data yang tersimpan. */
    public static void importLearned(String data) {
        if (!LOADED || data == null) return;
        try { nativeImportLearned(data); } catch (Throwable ignored) {}
    }

    /** Untuk tombol "Hapus data belajar"; hapus juga salinan di SharedPreferences. */
    public static void forgetLearned() {
        if (!LOADED) return;
        try { nativeForgetLearned(); } catch (Throwable ignored) {}
    }

    public static List<String> emoji(String query, int max) {
        return lines(LOADED ? safe(() -> nativeEmoji(query, max)) : null);
    }

    /** Urutan: background, key, keySpecial, text, accent. Fallback: tema terang tetap. */
    public static int[] palette(int theme) {
        String s = LOADED ? safe(() -> nativePalette(theme)) : null;
        try {
            if (s != null) {
                String[] p = s.split(",");
                if (p.length == 5) {
                    int[] c = new int[5];
                    for (int i = 0; i < 5; i++) c[i] = Color.parseColor(p[i]);
                    return c;
                }
            }
        } catch (IllegalArgumentException ignored) {}
        return new int[] {0xFFF2F3F5, 0xFFFFFFFF, 0xFFDADDE2, 0xFF1B1D21, 0xFF1A56C8};
    }

    /** Lima warna turunan: key_pressed, special_pressed, on_accent, accent_pressed, hint. */
    public static int[] paletteExt(int theme) {
        String s = LOADED ? safe(() -> nativePaletteExt(theme)) : null;
        try {
            if (s != null) {
                String[] p = s.split(",");
                if (p.length == 5) {
                    int[] c = new int[5];
                    for (int i = 0; i < 5; i++) c[i] = Color.parseColor(p[i]);
                    return c;
                }
            }
        } catch (IllegalArgumentException ignored) {}
        return new int[] {0x331B1D21, 0x331B1D21, 0xFFFFFFFF, 0xFF1546A8, 0xD81B1D21};
    }

    private static final int LAYOUT_CACHE_MAX = 64;
    private static final HashMap<Long, LayoutSpec> LAYOUTS = new HashMap<>();

    /**
     * Layout dari Rust; jika gagal/rusak, layout QWERTY dasar. Tidak pernah null.
     * Hasil di-cache per kombinasi state (Rust juga punya cache sendiri untuk teks kabelnya).
     * Objek LayoutSpec tidak boleh diubah oleh pemanggil.
     */
    public static synchronized LayoutSpec layout(int inputType, int page, boolean shift, boolean landscape, int oneHand) {
        if (page != PAGE_ALPHA) shift = false;
        long key = ((long) inputType << 32) | ((long) (page & 3) << 6) | (shift ? 32L : 0L)
                | (landscape ? 16L : 0L) | (oneHand & 3);
        LayoutSpec hit = LAYOUTS.get(key);
        if (hit != null) return hit;
        LayoutSpec spec = null;
        if (LOADED) {
            final boolean sh = shift;
            String w = safe(() -> nativeLayout(inputType, page, sh, landscape, oneHand));
            spec = parseLayout(w);
        }
        boolean fallback = spec == null;
        if (fallback) spec = fallbackLayout(shift, landscape);
        if (!fallback) {
            if (LAYOUTS.size() >= LAYOUT_CACHE_MAX) LAYOUTS.clear();
            LAYOUTS.put(key, spec);
        }
        return spec;
    }

    /** Hitungan cache layout, untuk tes. */
    public static synchronized int layoutCacheSize() { return LAYOUTS.size(); }

    // ---------- emoji ----------

    private static final String[][] EMOJI_CATS = new String[EMOJI_TABS][];

    /** Isi satu tab emoji (0 = Populer bawaan Rust, tanpa riwayat). Di-cache; jangan diubah. */
    public static synchronized String[] emojiCategory(int idx) {
        if (idx < 0 || idx >= EMOJI_TABS) return new String[0];
        if (EMOJI_CATS[idx] == null) {
            List<String> l = lines(LOADED ? safe(() -> nativeEmojiCategory(idx)) : null);
            EMOJI_CATS[idx] = l.toArray(new String[0]);
        }
        return EMOJI_CATS[idx];
    }

    /** Catat emoji yang baru disisipkan (maks. 24 terakhir disimpan di Rust). */
    public static void emojiUse(String emoji) {
        if (!LOADED || emoji == null) return;
        try { nativeEmojiUse(emoji); } catch (Throwable ignored) {}
    }

    /** Riwayat emoji, terbaru dulu. */
    public static List<String> emojiRecent() {
        return lines(LOADED ? safe(Native::nativeEmojiRecent) : null);
    }

    public static String exportEmojiRecent() {
        String s = LOADED ? safe(Native::nativeEmojiRecent) : null;
        return s == null ? "" : s;
    }

    public static void importEmojiRecent(String data) {
        if (!LOADED || data == null) return;
        try { nativeEmojiRecentImport(data); } catch (Throwable ignored) {}
    }

    // ---------- ketik pintar ----------

    /** True bila huruf berikutnya membuka kalimat; before = teks sebelum kursor. */
    public static boolean sentenceStart(String before) {
        if (!LOADED || before == null) return false;
        try { return nativeSentenceStart(before); } catch (Throwable t) { return false; }
    }

    /** True bila ketukan spasi kedua harus menjadi ". "; before = teks sebelum kursor (berakhir spasi). */
    public static boolean doubleSpace(String before) {
        if (!LOADED || before == null) return false;
        try { return nativeDoubleSpace(before); } catch (Throwable t) { return false; }
    }

    // ---------- animasi (state dan kurva di Rust, Java hanya menggambar) ----------

    /** Indeks array frame; sama dengan motion.rs. */
    public static final int G_ACTIVE = 0, G_POPUP_SCALE = 1, G_POPUP_ALPHA = 2, G_SUGGEST_ALPHA = 3,
            G_EMOJI = 4, G_THEME = 5, G_FLING_DY = 6, G_FLING_LIVE = 7;
    public static final int GLOBAL = 8, PER_SLOT = 6, SLOTS = 8;
    public static final int S_SCALE = 0, S_RIPPLE_R = 1, S_RIPPLE_A = 2, S_BOLT_A = 3, S_BOLT_ANGLE = 4, S_LIVE = 5;

    /** Panjang array frame yang harus disiapkan pemanggil (sekali). */
    public static int motionFrameLen() {
        int n = GLOBAL + SLOTS * PER_SLOT;
        if (!LOADED) return n;
        try {
            int r = nativeMotionFrameLen();
            return r > n ? r : n;
        } catch (Throwable t) { return n; }
    }

    public static void motionEnabled(boolean on) {
        if (!LOADED) return;
        try { nativeMotionEnabled(on); } catch (Throwable ignored) {}
    }

    public static void motionPress(int slot, long now) {
        if (!LOADED) return;
        try { nativeMotionPress(slot, now); } catch (Throwable ignored) {}
    }

    public static void motionRelease(int slot, long now) {
        if (!LOADED) return;
        try { nativeMotionRelease(slot, now); } catch (Throwable ignored) {}
    }

    public static void motionPopup(boolean open, long now) {
        if (!LOADED) return;
        try { nativeMotionPopup(open, now); } catch (Throwable ignored) {}
    }

    public static void motionSuggest(long now) {
        if (!LOADED) return;
        try { nativeMotionSuggest(now); } catch (Throwable ignored) {}
    }

    public static void motionEmoji(boolean open, long now) {
        if (!LOADED) return;
        try { nativeMotionEmoji(open, now); } catch (Throwable ignored) {}
    }

    public static void motionTheme(long now) {
        if (!LOADED) return;
        try { nativeMotionTheme(now); } catch (Throwable ignored) {}
    }

    /** velocity px/detik, positif = isi naik. */
    public static void motionFling(float velocity, long now) {
        if (!LOADED) return;
        try { nativeMotionFling(velocity, now); } catch (Throwable ignored) {}
    }

    public static void motionFlingStop() {
        if (!LOADED) return;
        try { nativeMotionFlingStop(); } catch (Throwable ignored) {}
    }

    /**
     * Mengisi out untuk waktu now. True bila masih ada animasi (minta frame berikutnya).
     * Tanpa native, out diisi nilai diam dan hasilnya false. Tidak membuat objek.
     */
    public static boolean motionFrame(long now, float[] out) {
        if (LOADED) {
            try { return nativeMotionFrame(now, out); } catch (Throwable ignored) { /* jatuh ke nilai diam */ }
        }
        restFrame(out);
        return false;
    }

    /** Nilai diam: tanpa animasi berjalan. */
    public static void restFrame(float[] out) {
        java.util.Arrays.fill(out, 0f);
        out[G_SUGGEST_ALPHA] = 1f;
        out[G_THEME] = 1f;
        out[G_POPUP_SCALE] = 1f;
    }

    // ---------- Tahap A: undo/redo, geser spasi, clipboard, migrasi tema ----------

    /** Satu operasi teks yang HARUS diterapkan ke editor (pos = UTF-16 code unit). */
    public static final class Edit {
        public final boolean insert;
        public final int pos;
        public final String text;
        public Edit(boolean insert, int pos, String text) {
            this.insert = insert; this.pos = pos; this.text = text;
        }
    }

    /** Catat edit yang baru dilakukan IME. Diabaikan di kolom privat. */
    public static void recordEdit(int inputType, boolean insert, int pos, String text) {
        if (!LOADED || text == null) return;
        try { nativeRecordEdit(inputType, insert ? 0 : 1, pos, text); } catch (Throwable ignored) {}
    }

    /** Edit pembatal yang harus diterapkan (hapus/sisip lewat InputConnection); null jika tidak ada. */
    public static Edit undo() { return parseEdit(LOADED ? safe(Native::nativeUndo) : null); }

    public static Edit redo() { return parseEdit(LOADED ? safe(Native::nativeRedo) : null); }

    /** Panggil di onStartInput: kosongkan riwayat undo dan sisa geseran. */
    public static void resetField() {
        if (!LOADED) return;
        try { nativeResetField(); } catch (Throwable ignored) {}
    }

    /** Awal geseran di tombol spasi; stepPx = jarak px per satu karakter (mis. 12dp). */
    public static void swipeBegin(float stepPx) {
        if (!LOADED) return;
        try { nativeSwipeBegin(stepPx); } catch (Throwable ignored) {}
    }

    /** Selisih px horizontal sejak event terakhir; hasil = geser kursor (kiri negatif). */
    public static int swipeFeed(float dx) {
        if (!LOADED) return 0;
        try { return nativeSwipeFeed(dx); } catch (Throwable t) { return 0; }
    }

    /** Panggil saat keyboard menyalin teks ke clipboard. Hanya hash yang disimpan. */
    public static void clipNote(long nowMs, String text) {
        if (!LOADED || text == null) return;
        try { nativeClipNote(nowMs, text); } catch (Throwable ignored) {}
    }

    /** True jika clipboard (isi saat ini) masih teks dari keyboard dan sudah lewat 30 detik. */
    public static boolean clipShouldClear(long nowMs, String current) {
        if (!LOADED || current == null) return false;
        try { return nativeClipShouldClear(nowMs, current); } catch (Throwable t) { return false; }
    }

    public static void clipDone() {
        if (!LOADED) return;
        try { nativeClipDone(); } catch (Throwable ignored) {}
    }

    /** Warna latar tema lama (ARGB) -> indeks tema baru: 0 Terang, 1 Gelap, 2 AMOLED. */
    public static int migrateTheme(int legacyBackgroundArgb) {
        if (!LOADED) return 0;
        try { return nativeMigrateTheme(legacyBackgroundArgb); } catch (Throwable t) { return 0; }
    }

    private static Edit parseEdit(String w) {
        if (w == null || w.isEmpty()) return null;
        try {
            String[] f = w.split("\t", 3);
            if (f.length != 3) return null;
            return new Edit("I".equals(f[0]), Integer.parseInt(f[1]), f[2]);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---------- v3: layout options, words, swipe typing, clipboard history, shortcuts ----------

    public static final int CLIP_EXPIRE = 0, CLIP_PIN = 1, CLIP_REMOVE = 2, CLIP_CLEAR = 3;

    private static boolean optNumberRow;
    private static int optKeySize = 1;

    /** Number row and key height (0 small, 1 normal, 2 tall). */
    public static synchronized void setLayoutOptions(boolean numberRow, int keySize) {
        if (numberRow == optNumberRow && keySize == optKeySize) return;
        optNumberRow = numberRow;
        optKeySize = keySize;
        LAYOUTS.clear();
        if (!LOADED) return;
        try { nativeSetLayoutOptions(numberRow, keySize); } catch (Throwable ignored) {}
    }

    /** Add the large word list (word TAB score per line). */
    public static void loadWords(String tsv) {
        if (!LOADED || tsv == null) return;
        try { nativeLoadWords(tsv); } catch (Throwable ignored) {}
    }

    public static void learnPair(int inputType, String prev, String word) {
        if (!LOADED) return;
        try { nativeLearnPair(inputType, prev, word); } catch (Throwable ignored) {}
    }

    public static List<String> nextWords(int inputType, String prev, int max) {
        return lines(LOADED ? safe(() -> nativeNextWords(inputType, prev, max)) : null);
    }

    /** The corrected word, or "" when the word should be left alone. */
    public static String correct(int inputType, String word) {
        String s = LOADED ? safe(() -> nativeCorrect(inputType, word)) : null;
        return s == null ? "" : s;
    }

    /** The expansion of a text shortcut, or "". */
    public static String expand(String word) {
        String s = LOADED ? safe(() -> nativeExpand(word)) : null;
        return s == null ? "" : s;
    }

    public static boolean shortcutSet(String trigger, String expansion) {
        if (!LOADED) return false;
        try { return nativeShortcutSet(trigger, expansion); } catch (Throwable t) { return false; }
    }

    public static void shortcutRemove(String trigger) {
        if (!LOADED) return;
        try { nativeShortcutRemove(trigger); } catch (Throwable ignored) {}
    }

    public static String shortcutExport() {
        String s = LOADED ? safe(Native::nativeShortcutExport) : null;
        return s == null ? "" : s;
    }

    public static void shortcutImport(String data) {
        if (!LOADED || data == null) return;
        try { nativeShortcutImport(data); } catch (Throwable ignored) {}
    }

    /** Swipe typing: keys = "a,x,y;...", path = "x,y;...". Best words first. */
    public static List<String> gesture(int inputType, String keys, float keyWidth, String path) {
        return lines(LOADED ? safe(() -> nativeGesture(inputType, keys, keyWidth, path)) : null);
    }

    public static void clipAdd(String text, long nowMs) {
        if (!LOADED || text == null) return;
        try { nativeClipAdd(text, nowMs); } catch (Throwable ignored) {}
    }

    public static void clipOp(int op, int index, long nowMs) {
        if (!LOADED) return;
        try { nativeClipOp(op, index, nowMs); } catch (Throwable ignored) {}
    }

    public static String clipExport() {
        String s = LOADED ? safe(Native::nativeClipExport) : null;
        return s == null ? "" : s;
    }

    public static void clipImport(String data) {
        if (!LOADED || data == null) return;
        try { nativeClipImport(data); } catch (Throwable ignored) {}
    }

    // ---------- util ----------
    private interface Call { String run(); }

    private static String safe(Call c) {
        try { return c.run(); } catch (Throwable t) { return null; }
    }

    private static List<String> lines(String s) {
        List<String> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        for (String l : s.split("\n")) if (!l.isEmpty()) out.add(l);
        return out;
    }

    // ---------- model + parser ----------
    public static final String[] NO_ALTS = new String[0];

    public static final class Key {
        public final String label, action;
        public final int weight;
        /** Pilihan tekan-lama; kosong bila tidak ada. */
        public final String[] alts;
        public Key(String label, String action, int weight) {
            this(label, action, weight, NO_ALTS);
        }
        public Key(String label, String action, int weight, String[] alts) {
            this.label = label; this.action = action; this.weight = weight; this.alts = alts;
        }
        /** Aksi untuk satu pilihan tekan-lama: satu karakter lewat tombol karakter, selebihnya teks. */
        public static String altAction(String alt) {
            boolean single = alt.length() > 0 && alt.codePointCount(0, alt.length()) == 1;
            return (single ? "c:" : "t:") + alt;
        }
    }

    public static final class LayoutSpec {
        public final String kind;
        public final int keyHeightDp, widthPct;
        public final boolean alignRight;
        public final List<List<Key>> rows;
        public LayoutSpec(String kind, int keyHeightDp, int widthPct, boolean alignRight, List<List<Key>> rows) {
            this.kind = kind; this.keyHeightDp = keyHeightDp; this.widthPct = widthPct;
            this.alignRight = alignRight; this.rows = rows;
        }
    }

    /** Mengurai format kabel; mengembalikan null jika formatnya rusak. */
    public static LayoutSpec parseLayout(String wire) {
        if (wire == null || wire.isEmpty()) return null;
        try {
            String[] lines = wire.split("\n");
            String[] h = lines[0].split("\t");
            if (h.length != 4) return null;
            List<List<Key>> rows = new ArrayList<>();
            for (int i = 1; i < lines.length; i++) {
                if (lines[i].isEmpty()) continue;
                List<Key> row = new ArrayList<>();
                for (String k : lines[i].split("\u001e")) {
                    String[] f = k.split("\u001f", -1);
                    if (f.length != 3 && f.length != 4) return null;
                    String[] alts = NO_ALTS;
                    if (f.length == 4 && !f[3].isEmpty()) alts = f[3].split("\u001d", -1);
                    row.add(new Key(f[0], f[1], Integer.parseInt(f[2]), alts));
                }
                rows.add(row);
            }
            if (rows.isEmpty()) return null;
            return new LayoutSpec(h[0], Integer.parseInt(h[1]), Integer.parseInt(h[2]), "1".equals(h[3]), rows);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static List<Key> letters(String s, boolean shift) {
        List<Key> r = new ArrayList<>();
        for (char c : s.toCharArray()) {
            String l = String.valueOf(shift ? Character.toUpperCase(c) : c);
            r.add(new Key(l, "c:" + l, 10));
        }
        return r;
    }

    private static LayoutSpec fallbackLayout(boolean shift, boolean landscape) {
        List<List<Key>> rows = new ArrayList<>();
        rows.add(letters("qwertyuiop", shift));
        rows.add(letters("asdfghjkl", shift));
        List<Key> r3 = new ArrayList<>();
        r3.add(new Key("\u21E7", "shift", 15));
        r3.addAll(letters("zxcvbnm", shift));
        r3.add(new Key("\u232B", "bksp", 15));
        rows.add(r3);
        List<Key> r4 = new ArrayList<>();
        r4.add(new Key(",", "c:,", 10));
        r4.add(new Key("\u2423", "space", 40));
        r4.add(new Key(".", "c:.", 10));
        r4.add(new Key("\u23CE", "enter", 15));
        rows.add(r4);
        return new LayoutSpec("Alpha", landscape ? 40 : 52, 100, false, rows);
    }
}
