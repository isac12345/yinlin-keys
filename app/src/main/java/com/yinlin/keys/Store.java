package com.yinlin.keys;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.HashSet;
import java.util.Set;

/** Data that lives in the app: the large word list, text shortcuts, clipboard history and the emoji font. */
final class Store {
    private static final String PREFS = "yinlin_keys";
    private static boolean loaded;
    private static Typeface emoji;
    private static boolean emojiTried;

    private Store() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Once per process. The word list is read on its own thread so the keyboard opens at once. */
    static synchronized void init(Context c) {
        if (loaded) return;
        loaded = true;
        Native.shortcutImport(sp(c).getString("shortcuts", ""));
        Native.clipImport(sp(c).getString("clips", ""));
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                try (InputStream in = app.getAssets().open("words.tsv")) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream(512 * 1024);
                    byte[] buf = new byte[16 * 1024];
                    for (int n = in.read(buf); n > 0; n = in.read(buf)) out.write(buf, 0, n);
                    Native.loadWords(out.toString("UTF-8"));
                } catch (IOException ignored) {
                    // Suggestions then come from the small built in list.
                }
            }
        }, "yk-words").start();
    }

    static void saveShortcuts(Context c) {
        sp(c).edit().putString("shortcuts", Native.shortcutExport()).apply();
    }

    static void saveClips(Context c) {
        sp(c).edit().putString("clips", Native.clipExport()).apply();
    }

    private static Set<String> missing;

    /** Emoji newer than the bundled font. */
    static synchronized Set<String> emojiMissing(Context c) {
        if (missing == null) {
            missing = new HashSet<>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    c.getApplicationContext().getAssets().open("twemoji_missing.txt"), "UTF-8"))) {
                for (String l = r.readLine(); l != null; l = r.readLine()) missing.add(l);
            } catch (IOException ignored) {
                // Nothing hidden.
            }
        }
        return missing;
    }

    /** The bundled emoji font (Twemoji), or null on Android 7 and older, which cannot draw it. */
    static synchronized Typeface emojiFont(Context c) {
        if (!emojiTried) {
            emojiTried = true;
            if (Build.VERSION.SDK_INT >= 26) {
                try {
                    emoji = Typeface.createFromAsset(c.getApplicationContext().getAssets(), "twemoji.ttf");
                } catch (RuntimeException ignored) {
                    emoji = null;
                }
            }
        }
        return emoji;
    }
}
