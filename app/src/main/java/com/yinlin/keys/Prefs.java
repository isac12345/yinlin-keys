package com.yinlin.keys;

import android.content.Context;
import android.content.SharedPreferences;

/** Pengaturan tersimpan (SharedPreferences), dibaca ringan tanpa library. */
final class Prefs {
    static final String[] THEME_NAMES = {"Terang", "Gelap", "AMOLED", "Yinlin"};
    // kbg, key, key2, text, accent, accentText
    static final int[][] THEMES = {
        {0xFFF2F3F5, 0xFFFFFFFF, 0xFFDADDE2, 0xFF1B1D21, 0xFF1A56C8, 0xFFFFFFFF},
        {0xFF1C1E22, 0xFF2B2E34, 0xFF3A3E46, 0xFFEDEEF0, 0xFF5B9BFF, 0xFF10202A},
        {0xFF000000, 0xFF121315, 0xFF1E2024, 0xFFF2F2F2, 0xFF4C9AFF, 0xFF10202A},
        {0xFF120A1E, 0xFF241436, 0xFF35204D, 0xFFF1E7FF, 0xFFE8C15A, 0xFF241436}
    };
    // Warna latar 8 tema lama, urut indeks penyimpanan "theme".
    private static final int[] LEGACY_BG = {
        0xFF1A1030, 0xFFD5DBE2, 0xFF1A2027, 0xFF0D3846,
        0xFF1F2E24, 0xFF000000, 0xFFF3D9E1, 0xFFE6DCC8
    };

    final SharedPreferences sp;

    Prefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("yk", Context.MODE_PRIVATE);
    }

    private static int cl(int v, int a, int b) {
        return v < a ? a : (v > b ? b : v);
    }

    int theme() {
        if (!sp.contains("theme")) {
            sp.edit().putInt("theme", 0).putBoolean("theme_v2", true).apply();
            return 0;
        }
        int t = sp.getInt("theme", 0);
        if (!sp.getBoolean("theme_v2", false)) {
            int old = (t >= 0 && t < LEGACY_BG.length) ? LEGACY_BG[t] : LEGACY_BG[0];
            t = Native.migrateTheme(old);
            sp.edit().putInt("theme", t).putBoolean("theme_v2", true).apply();
        }
        return cl(t, 0, THEMES.length - 1);
    }

    void setTheme(int t) {
        sp.edit().putInt("theme", t).putBoolean("theme_v2", true).apply();
    }
    /** Background: 0 theme default, 1 action art, 2 portrait art, 3 gallery photo, 4 plain. */
    int bg() { return cl(sp.getInt("bgm", 0), 0, 4); }
    /** Darkening over the background picture, percent. */
    int dim() { return cl(sp.getInt("dim", 45), 0, 80); }
    /** Key opacity over a background picture, percent. */
    int keyOpacity() { return cl(sp.getInt("ko", 72), 30, 100); }
    int size() { return cl(sp.getInt("size", 1), 0, 2); }
    int radius() { return cl(sp.getInt("rad", 10), 0, 26); }
    int gap() { return cl(sp.getInt("gap", 4), 0, 10); }
    int bottom() { return cl(sp.getInt("bot", 0), 0, 40); }
    /** 0 mati, 1 kiri, 2 kanan */
    int one() { return cl(sp.getInt("one", 0), 0, 2); }
    int longMs() { return cl(sp.getInt("lp", 380), 200, 700); }
    int vibMs() { return cl(sp.getInt("vi", 20), 4, 40); }

    boolean nums() { return sp.getBoolean("numrow", false); }
    boolean haptic() { return sp.getBoolean("haptic", true); }
    boolean sound() { return sp.getBoolean("sound", true); }
    boolean popup() { return sp.getBoolean("popup", true); }
    boolean sug() { return sp.getBoolean("sug", true); }
    boolean paste() { return sp.getBoolean("paste", true); }
    boolean cap() { return sp.getBoolean("cap", true); }
    /** Dua ketukan spasi jadi ". " (hanya kolom teks biasa). */
    boolean dot() { return sp.getBoolean("dot", true); }
    boolean hint() { return sp.getBoolean("hint", true); }
    boolean swipe() { return sp.getBoolean("swipe", true); }
    boolean autocorrect() { return sp.getBoolean("fix", true); }
    boolean nextWord() { return sp.getBoolean("next", true); }
    boolean clipHistory() { return sp.getBoolean("cliphist", true); }
    boolean voice() { return sp.getBoolean("voice", true); }
    boolean twemoji() { return sp.getBoolean("twemoji", true); }
    boolean bold() { return sp.getBoolean("bold", false); }

    /** Terapkan semua pengaturan ke controller dan view (dipakai IME dan pratinjau pengaturan). */
    void applyTo(CoreKeyboardController ctl, CoreKeyboardView kv, int yinlinRes, int actionRes, int portraitRes,
            String photoPath) {
        int t = theme();
        int mode = bg();
        ctl.setTheme(t);
        Native.setLayoutOptions(nums(), size());
        kv.setStyle(radius(), gap(), bottom(), bold(), keyOpacity(), dim());
        int res = mode == 1 ? actionRes : mode == 2 ? portraitRes : (mode == 0 && t == 3) ? yinlinRes : 0;
        kv.setBackgroundArt(res, mode == 3 ? photoPath : null, mode != 4);
        kv.setSwipeEnabled(swipe());
        ctl.setAutoCorrect(autocorrect());
        ctl.setNextWord(nextWord());
        ctl.setPasteChip(paste());
        ctl.setOneHand(one());
        ctl.setSuggestionsEnabled(sug());
        ctl.setAutoCapitalize(cap());
        ctl.setDoubleSpacePeriod(dot());
        ctl.onConfigurationChanged();
        kv.setHapticEnabled(haptic());
        kv.setSoundEnabled(sound());
        kv.setVibrationMs(vibMs());
        kv.setHintsEnabled(hint());
        kv.setPopupEnabled(popup());
        kv.setLongPressMs(longMs());
        kv.refreshMotionSetting();
    }
}
