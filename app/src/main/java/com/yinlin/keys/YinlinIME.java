package com.yinlin.keys;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.Configuration;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import java.io.File;

/** IME tipis: memasang CoreKeyboardView dan meneruskan siklus hidup ke CoreKeyboardController. */
public class YinlinIME extends InputMethodService {

    private Prefs P;
    private CoreKeyboardView kv;
    private CoreKeyboardController ctl;
    private ClipPanel clips;
    private VoiceFx voice;
    private ClipboardManager clipboard;

    private final ClipboardManager.OnPrimaryClipChangedListener clipListener =
            new ClipboardManager.OnPrimaryClipChangedListener() {
                @Override public void onPrimaryClipChanged() {
                    remember();
                }
            };

    @Override public void onCreate() {
        super.onCreate();
        P = new Prefs(this);
        Store.init(this);
        voice = new VoiceFx(this);
        clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) clipboard.addPrimaryClipChangedListener(clipListener);
    }

    @Override public View onCreateInputView() {
        kv = new CoreKeyboardView(this);
        ctl = new CoreKeyboardController(kv, new CoreKeyboardController.Host() {
            @Override public InputConnection inputConnection() {
                return getCurrentInputConnection();
            }
        }, new CoreAndroidEnv(this, new Runnable() {
            @Override public void run() {
                showClips();
            }
        }));
        kv.setListener(ctl);
        kv.setOnPanelOpen(new Runnable() {
            @Override public void run() {
                voice.play(VoiceFx.PANEL);
            }
        });
        FrameLayout root = new FrameLayout(this);
        root.addView(kv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        clips = new ClipPanel(this, new ClipPanel.Host() {
            @Override public void insert(String text) {
                hideClips();
                ctl.insertText(text);
            }

            @Override public void changed() {
                Store.saveClips(YinlinIME.this);
            }

            @Override public void close() {
                hideClips();
            }
        });
        clips.setVisibility(View.GONE);
        root.addView(clips, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        applyPrefs();
        return root;
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (ctl == null) return;
        hideClips();
        applyPrefs();
        ctl.onStartInput(info, restarting);
        if (!restarting) {
            // Short rise into place; the system animation scale applies.
            kv.setTranslationY(getResources().getDisplayMetrics().density * 28);
            kv.setAlpha(0.4f);
            kv.animate().translationY(0f).alpha(1f).setDuration(200).setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    @Override public void onFinishInput() {
        super.onFinishInput();
        hideClips();
        if (ctl != null) ctl.onFinishInput();
    }

    @Override public void onUpdateSelection(int os, int oe, int ns, int ne, int cs, int ce) {
        super.onUpdateSelection(os, oe, ns, ne, cs, ce);
        if (ctl != null && ns >= 0 && ne >= 0) ctl.onUpdateSelection(ns, ne);
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        hideClips();
        if (ctl != null) ctl.onConfigurationChanged();
    }

    @Override public void onDestroy() {
        if (clipboard != null) clipboard.removePrimaryClipChangedListener(clipListener);
        if (ctl != null) ctl.onFinishInput();
        if (voice != null) voice.release();
        super.onDestroy();
    }

    private void applyPrefs() {
        if (ctl == null || kv == null) return;
        P.applyTo(ctl, kv, R.drawable.yinlin_bg, R.drawable.bg_aksi, R.drawable.bg_potret,
                new File(getFilesDir(), "bg.jpg").getPath());
        kv.setEmojiTypeface(P.twemoji() ? Store.emojiFont(this) : null, Store.emojiMissing(this));
    }

    /** Keeps a copied text in the history, unless the field is private or the source marked it sensitive. */
    private void remember() {
        if (clipboard == null || (ctl != null && !ctl.mayRemember())) return;
        try {
            ClipData data = clipboard.getPrimaryClip();
            if (data == null || data.getItemCount() == 0) return;
            ClipDescription d = data.getDescription();
            if (Build.VERSION.SDK_INT >= 24 && d != null && d.getExtras() != null
                    && d.getExtras().getBoolean("android.content.extra.IS_SENSITIVE", false)) {
                return;
            }
            CharSequence text = data.getItemAt(0).coerceToText(this);
            if (text == null || text.length() == 0) return;
            String s = text.toString();
            if (P.clipHistory()) {
                Native.clipAdd(s, System.currentTimeMillis());
                Store.saveClips(this);
            }
            if (ctl != null) ctl.onClipboardChanged(s);
        } catch (RuntimeException ignored) {
            // Some ROMs refuse clipboard access while the keyboard is in the background.
        }
    }

    private void showClips() {
        if (clips == null || kv == null) return;
        Native.clipOp(Native.CLIP_EXPIRE, 0, System.currentTimeMillis());
        ViewGroup.LayoutParams lp = clips.getLayoutParams();
        lp.height = kv.getHeight();
        clips.setLayoutParams(lp);
        clips.show(P.theme());
        clips.setAlpha(0f);
        clips.setVisibility(View.VISIBLE);
        clips.animate().alpha(1f).setDuration(150).start();
        voice.play(VoiceFx.PANEL);
    }

    private void hideClips() {
        if (clips != null) clips.setVisibility(View.GONE);
    }
}
