package com.yinlin.keys;

import android.graphics.Color;
import java.util.ArrayList;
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
    private static native String nativeLayout(int inputType, boolean symbols, boolean shift, boolean landscape, int oneHand);
    private static native String nativeSuggest(int inputType, String prefix, int max);
    private static native void nativeLearn(int inputType, String word);
    private static native String nativeExportLearned();
    private static native void nativeImportLearned(String data);
    private static native void nativeForgetLearned();
    private static native String nativeEmoji(String query, int max);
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

    /** Layout dari Rust; jika gagal/rusak, layout QWERTY dasar. Tidak pernah null. */
    public static LayoutSpec layout(int inputType, boolean symbols, boolean shift, boolean landscape, int oneHand) {
        if (LOADED) {
            String w = safe(() -> nativeLayout(inputType, symbols, shift, landscape, oneHand));
            LayoutSpec spec = parseLayout(w);
            if (spec != null) return spec;
        }
        return fallbackLayout(shift, landscape);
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
    public static final class Key {
        public final String label, action;
        public final int weight;
        public Key(String label, String action, int weight) {
            this.label = label; this.action = action; this.weight = weight;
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
                    String[] f = k.split("\u001f");
                    if (f.length != 3) return null;
                    row.add(new Key(f[0], f[1], Integer.parseInt(f[2])));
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
