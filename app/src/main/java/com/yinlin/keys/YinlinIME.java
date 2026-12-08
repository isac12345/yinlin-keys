package com.yinlin.keys;

import android.content.res.Configuration;
import android.inputmethodservice.InputMethodService;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

/** IME tipis: memasang CoreKeyboardView dan meneruskan siklus hidup ke CoreKeyboardController. */
public class YinlinIME extends InputMethodService {

    private Prefs P;
    private CoreKeyboardView kv;
    private CoreKeyboardController ctl;

    @Override public void onCreate() {
        super.onCreate();
        P = new Prefs(this);
    }

    @Override public View onCreateInputView() {
        kv = new CoreKeyboardView(this);
        ctl = new CoreKeyboardController(kv, new CoreKeyboardController.Host() {
            @Override public InputConnection inputConnection() {
                return getCurrentInputConnection();
            }
        }, new CoreAndroidEnv(this));
        kv.setListener(ctl);
        applyPrefs();
        return kv;
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (ctl == null) return;
        applyPrefs();
        ctl.onStartInput(info, restarting);
    }

    @Override public void onFinishInput() {
        super.onFinishInput();
        if (ctl != null) ctl.onFinishInput();
    }

    @Override public void onUpdateSelection(int os, int oe, int ns, int ne, int cs, int ce) {
        super.onUpdateSelection(os, oe, ns, ne, cs, ce);
        if (ctl != null && ns >= 0 && ne >= 0) ctl.onUpdateSelection(ns, ne);
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (ctl != null) ctl.onConfigurationChanged();
    }

    @Override public void onDestroy() {
        if (ctl != null) ctl.onFinishInput();
        super.onDestroy();
    }

    private void applyPrefs() {
        if (ctl == null || kv == null) return;
        ctl.setTheme(P.theme());
        kv.setWallpaperRes(P.theme() == 3 ? R.drawable.yinlin_bg : 0);
        ctl.setOneHand(P.one());
        ctl.setSuggestionsEnabled(P.sug());
        kv.setHapticEnabled(P.haptic());
        kv.setSoundEnabled(P.sound());
        kv.setVibrationMs(P.vibMs());
    }
}
