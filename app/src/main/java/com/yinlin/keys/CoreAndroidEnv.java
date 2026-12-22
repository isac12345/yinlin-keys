package com.yinlin.keys;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/** Implementasi Env berbasis Android. Kata hasil belajar disimpan di penyimpanan privat aplikasi. */
public final class CoreAndroidEnv implements CoreKeyboardController.Env {
    private static final String PREFS = "yinlin_keys";
    private static final String KEY_LEARNED = "learned";
    private static final String KEY_EMOJI = "emoji_recent";

    private final Context ctx;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable openClipboard;

    public CoreAndroidEnv(Context ctx) { this(ctx, null); }

    public CoreAndroidEnv(Context ctx, Runnable openClipboard) {
        this.ctx = ctx.getApplicationContext();
        this.openClipboard = openClipboard;
    }

    @Override public void openClipboard() {
        if (openClipboard != null) openClipboard.run();
    }

    @Override public String loadLearned() {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LEARNED, "");
    }

    @Override public void saveLearned(String data) {
        SharedPreferences.Editor e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        if (data == null || data.isEmpty()) e.remove(KEY_LEARNED); else e.putString(KEY_LEARNED, data);
        e.apply();
    }

    @Override public String loadEmojiRecent() {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_EMOJI, "");
    }

    @Override public void saveEmojiRecent(String data) {
        SharedPreferences.Editor e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        if (data == null || data.isEmpty()) e.remove(KEY_EMOJI); else e.putString(KEY_EMOJI, data);
        e.apply();
    }

    @Override public boolean isLandscape() {
        return ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    @Override public long nowMs() { return android.os.SystemClock.elapsedRealtime(); }

    @Override public void postDelayed(Runnable r, long delayMs) { handler.postDelayed(r, delayMs); }

    @Override public void removeCallbacks(Runnable r) { handler.removeCallbacks(r); }

    @Override public String readClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData c = cm == null ? null : cm.getPrimaryClip();
            if (c == null || c.getItemCount() == 0) return "";
            CharSequence t = c.getItemAt(0).coerceToText(ctx);
            return t == null ? "" : t.toString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override public void writeClipboard(String text) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("", text));
        } catch (RuntimeException ignored) {}
    }

    @Override public void clearClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return;
            if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip();
            else cm.setPrimaryClip(ClipData.newPlainText("", ""));
        } catch (RuntimeException ignored) {}
    }
}
