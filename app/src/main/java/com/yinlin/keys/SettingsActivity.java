package com.yinlin.keys;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

public class SettingsActivity extends Activity {

    private static final int BG = 0xFF0E0819, CARD = 0xFF1B1230, LINE = 0xFF33254F, TXT = 0xFFF6EFFF,
            SUB = 0xFFB4A3D4, ACC = 0xFFB061FF, GOLD = 0xFFE8C15A;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int PICK_PHOTO = 1;
    private static final int PHOTO_MAX = 1440;

    private interface Cb {
        void on(int v);
    }

    private Prefs P;
    private CoreKeyboardView kv;
    private CoreKeyboardController ctl;
    private EditText et;
    private VoiceFx voice;
    private float dens;
    private static final String[] TABS = {"Home", "Look", "Layout", "Typing", "More"};
    /** Height of the head in the square portrait, as a fraction from the top. */
    private static final float BANNER_FOCUS = 0.36f;

    private final ScrollView[] pages = new ScrollView[TABS.length];
    private final TextView[] tabViews = new TextView[TABS.length];
    private int tab;
    private LinearLayout root;
    private LinearLayout tryHolder;
    private FrameLayout dock;
    private LinearLayout shortcutList;
    private TextView stepEnable, stepPick;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        P = new Prefs(this);
        Store.init(this);
        voice = new VoiceFx(this);
        dens = getResources().getDisplayMetrics().density;
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        build();
        select(b == null ? 0 : b.getInt("tab", 0), false);
        if (b == null) {
            enter(pages[0]);
            voice.play();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshSteps();
        reloadPreview();
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        // The keyboard picker is a dialog: no onResume when it closes.
        if (focus) refreshSteps();
    }

    @Override
    protected void onDestroy() {
        if (ctl != null) ctl.onFinishInput();
        voice.release();
        super.onDestroy();
    }

    private int dp(int v) {
        return Math.round(v * dens);
    }

    private TextView txt(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private LinearLayout.LayoutParams lp(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.topMargin = dp(top);
        return p;
    }

    private GradientDrawable shape(int color, int radius, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(radius));
        g.setColor(color);
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    /** Cards of a page rise in one after another; follows the system animation scale. */
    private void enter(ScrollView page) {
        ViewGroup list = (ViewGroup) page.getChildAt(0);
        for (int i = 0; i < list.getChildCount(); i++) {
            View v = list.getChildAt(i);
            v.setAlpha(0f);
            v.setTranslationY(dp(24));
            v.animate().alpha(1f).translationY(0f).setStartDelay(Math.min(i, 6) * 50L).setDuration(260)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
        }
    }

    private void pressable(View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View t, android.view.MotionEvent e) {
                int a = e.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_DOWN) {
                    t.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80).start();
                } else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) {
                    t.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                }
                return false;
            }
        });
    }

    private TextView btn(String s, boolean primary, final Runnable action) {
        TextView b = txt(s, 15, primary ? 0xFF241436 : TXT);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(50));
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable g = primary
                ? new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{GOLD, 0xFFF6DC93})
                : shape(0xFF2A1C49, 14, LINE);
        g.setCornerRadius(dp(14));
        b.setBackground(g);
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                voice.play();
                action.run();
            }
        });
        pressable(b);
        return b;
    }

    private LinearLayout card(String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(16));
        c.setBackground(shape(CARD, 20, LINE));
        c.setElevation(dp(3));
        TextView t = txt(title, 12, GOLD);
        t.setAllCaps(true);
        t.setLetterSpacing(0.14f);
        c.addView(t);
        root.addView(c, lp(14));
        return c;
    }

    private void label(LinearLayout p, String s) {
        p.addView(txt(s, 13, SUB), lp(12));
    }

    private void chips(LinearLayout parent, final String[] labels, int sel, int perRow, final Cb cb) {
        final TextView[] tv = new TextView[labels.length];
        LinearLayout row = null;
        for (int i = 0; i < labels.length; i++) {
            if (i % perRow == 0) {
                row = new LinearLayout(this);
                parent.addView(row, lp(8));
            }
            TextView t = txt(labels[i], 14, SUB);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(dp(48));
            t.setPadding(dp(4), dp(8), dp(4), dp(8));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, 1f);
            p.rightMargin = i % perRow == perRow - 1 || i == labels.length - 1 ? 0 : dp(8);
            row.addView(t, p);
            final int idx = i;
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int k = 0; k < tv.length; k++) chip(tv[k], k == idx);
                    voice.play();
                    cb.on(idx);
                }
            });
            pressable(t);
            tv[i] = t;
        }
        for (int k = 0; k < tv.length; k++) chip(tv[k], k == sel);
    }

    private void chip(TextView t, boolean on) {
        t.setBackground(shape(on ? 0x38B061FF : 0xFF241A3D, 14, on ? ACC : LINE));
        t.setTextColor(on ? 0xFFFFFFFF : SUB);
        t.setSelected(on);
    }

    private void slider(LinearLayout p, final String label, final int min, int max, int val, final String unit,
            final String key) {
        final TextView t = txt(label + ": " + val + unit, 14, TXT);
        p.addView(t, lp(12));
        SeekBar s = new SeekBar(this);
        s.setMax(max - min);
        s.setProgress(val - min);
        s.setContentDescription(label);
        s.setProgressTintList(ColorStateList.valueOf(ACC));
        s.setThumbTintList(ColorStateList.valueOf(GOLD));
        s.setPadding(dp(14), dp(10), dp(14), dp(10));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int pr, boolean user) {
                t.setText(label + ": " + (pr + min) + unit);
                // Live preview while dragging.
                if (user) setI(key, pr + min);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                setI(key, sb.getProgress() + min);
                voice.play();
            }
        });
        p.addView(s, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void sw(LinearLayout p, String label, String sub, boolean on, final String key) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextColor(TXT);
        s.setTextSize(15);
        s.setChecked(on);
        s.setMinHeight(dp(48));
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[]{GOLD, 0xFF8D7FB0}));
        s.setTrackTintList(new ColorStateList(states, new int[]{ACC, 0xFF3A2D5C}));
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean checked) {
                P.sp.edit().putBoolean(key, checked).apply();
                voice.play();
                reloadPreview();
            }
        });
        p.addView(s, lp(4));
        if (sub != null) p.addView(txt(sub, 12, SUB));
    }

    private void setI(String k, int v) {
        P.sp.edit().putInt(k, v).apply();
        reloadPreview();
    }

    private void reloadPreview() {
        if (ctl == null || kv == null) return;
        P.applyTo(ctl, kv, R.drawable.yinlin_bg, R.drawable.bg_aksi, R.drawable.bg_potret, photo().getPath());
        kv.setEmojiTypeface(P.twemoji() ? Store.emojiFont(this) : null, Store.emojiMissing(this));
        kv.invalidate();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ---------- setup steps ----------

    private boolean enabled() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm == null) return false;
        for (InputMethodInfo i : imm.getEnabledInputMethodList()) {
            if (getPackageName().equals(i.getPackageName())) return true;
        }
        return false;
    }

    private boolean selected() {
        String id = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return id != null && id.startsWith(getPackageName() + "/");
    }

    private void refreshSteps() {
        if (stepEnable == null) return;
        stepEnable.setText(enabled() ? "\u2713  Keyboard enabled" : "1. Enable the keyboard");
        stepPick.setText(selected() ? "\u2713  Yinlin Keys selected" : "2. Choose Yinlin Keys as keyboard");
    }

    // ---------- background photo ----------

    private File photo() {
        return new File(getFilesDir(), "bg.jpg");
    }

    private void pickPhoto() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(i, PICK_PHOTO);
        } catch (RuntimeException e) {
            toast("No gallery app found");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_PHOTO || result != RESULT_OK || data == null || data.getData() == null) return;
        if (savePhoto(data.getData())) {
            P.sp.edit().putInt("bgm", 3).apply();
            recreate();
        } else {
            toast("Could not read that image");
        }
    }

    /** A downscaled private copy, so no storage permission is needed and the keyboard stays light. */
    private boolean savePhoto(Uri uri) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, o);
            }
            int k = 1;
            while (Math.max(o.outWidth, o.outHeight) / (k * 2) >= PHOTO_MAX) k *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = k;
            Bitmap b;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                b = BitmapFactory.decodeStream(in, null, o);
            }
            if (b == null) return false;
            File tmp = new File(getFilesDir(), "bg.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                b.compress(Bitmap.CompressFormat.JPEG, 88, out);
            }
            b.recycle();
            return tmp.renameTo(photo());
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    // ---------- text shortcuts ----------

    private void refreshShortcuts() {
        shortcutList.removeAllViews();
        for (String line : Native.shortcutExport().split("\n")) {
            final String[] f = line.split("\t", 2);
            if (f.length != 2) continue;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(txt(f[0] + "  \u2192  " + f[1], 14, TXT), new LinearLayout.LayoutParams(0, WRAP, 1f));
            TextView del = txt("\u2715", 16, SUB);
            del.setGravity(Gravity.CENTER);
            del.setContentDescription("Delete shortcut " + f[0]);
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Native.shortcutRemove(f[0]);
                    Store.saveShortcuts(SettingsActivity.this);
                    refreshShortcuts();
                }
            });
            row.addView(del, new LinearLayout.LayoutParams(dp(48), dp(48)));
            shortcutList.addView(row, lp(4));
        }
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        return e;
    }

    private void addShortcut() {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText from = field("Shortcut, e.g. otw");
        final EditText to = field("Expands to, e.g. on the way");
        box.addView(from);
        box.addView(to);
        new AlertDialog.Builder(this).setTitle("New shortcut").setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (Native.shortcutSet(from.getText().toString(), to.getText().toString())) {
                            Store.saveShortcuts(SettingsActivity.this);
                            refreshShortcuts();
                        } else {
                            toast("Letters only, up to 20");
                        }
                    }
                }).show();
    }

    // ---------- screen ----------

    private void header() {
        final FrameLayout hero = new FrameLayout(this);
        hero.setBackground(shape(CARD, 24, 0));
        hero.setClipToOutline(true);
        hero.setElevation(dp(6));
        final ImageView art = new ImageView(this);
        art.setImageResource(R.drawable.bg_potret);
        art.setScaleType(ImageView.ScaleType.MATRIX);
        // Centre crop that keeps the head in view instead of the middle of the picture.
        art.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                Drawable d = art.getDrawable();
                if (d == null || r <= l || b <= t) return;
                float w = r - l, h = b - t, iw = d.getIntrinsicWidth(), ih = d.getIntrinsicHeight();
                float k = Math.max(w / iw, h / ih);
                Matrix m = new Matrix();
                m.setScale(k, k);
                m.postTranslate((w - iw * k) / 2f, Math.max(h - ih * k, Math.min(0f, h / 2f - ih * k * BANNER_FOCUS)));
                art.setImageMatrix(m);
            }
        });
        hero.addView(art, new FrameLayout.LayoutParams(MATCH, MATCH));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x000E0819, 0x200E0819, 0xE60E0819}));
        hero.addView(shade, new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        tt.setPadding(dp(18), 0, dp(18), dp(14));
        TextView name = txt("Yinlin Keys", 28, TXT);
        name.setLetterSpacing(0.04f);
        tt.addView(name);
        tt.addView(txt("Light keyboard, fully offline", 13, TXT));
        hero.addView(tt, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM));
        hero.setContentDescription("Yinlin");
        hero.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                voice.play();
            }
        });
        pressable(hero);
        root.addView(hero, new LinearLayout.LayoutParams(MATCH, dp(220)));
    }

    private void preview() {
        LinearLayout c = card("Try it");
        et = new EditText(this);
        et.setHint("Type with the keyboard below...");
        et.setHintTextColor(SUB);
        et.setTextColor(TXT);
        et.setTextSize(16);
        et.setGravity(Gravity.TOP);
        et.setMinLines(2);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setShowSoftInputOnFocus(false);
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        et.setBackground(shape(0xFF120B24, 14, LINE));
        c.addView(et, lp(10));
        tryHolder = new LinearLayout(this);
        tryHolder.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams p = lp(10);
        p.leftMargin = -dp(12);
        p.rightMargin = -dp(12);
        c.addView(tryHolder, p);

        kv = new CoreKeyboardView(this);
        final BaseInputConnection conn = new BaseInputConnection(et, true) {
            @Override public Editable getEditable() { return et.getText(); }
            @Override public boolean performContextMenuAction(int id) {
                if (id == android.R.id.selectAll) { et.selectAll(); return true; }
                return false;
            }
        };
        ctl = new CoreKeyboardController(kv, new CoreKeyboardController.Host() {
            @Override public InputConnection inputConnection() { return conn; }
        }, new CoreAndroidEnv(this, new Runnable() {
            @Override public void run() { toast("Clipboard history opens while typing in other apps"); }
        }));
        kv.setListener(ctl);
        kv.setOnPanelOpen(new Runnable() {
            @Override public void run() { voice.play(); }
        });
        // A swipe on the preview keyboard must not scroll the page.
        kv.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, android.view.MotionEvent e) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
                return false;
            }
        });
        EditorInfo info = new EditorInfo();
        info.inputType = et.getInputType();
        info.imeOptions = et.getImeOptions();
        ctl.onStartInput(info, false);
    }

    /** The one preview keyboard sits in the Home card, or pinned under the Look and Layout pages. */
    private void placeKeyboard(int index) {
        ViewGroup target = index == 0 ? tryHolder : (index == 1 || index == 2) ? dock : null;
        ViewGroup parent = (ViewGroup) kv.getParent();
        if (parent != target) {
            if (parent != null) parent.removeView(kv);
            if (target != null) target.addView(kv, new ViewGroup.LayoutParams(MATCH, WRAP));
        }
        dock.setVisibility(target == dock ? View.VISIBLE : View.GONE);
    }

    private void select(int index, boolean animate) {
        tab = Math.max(0, Math.min(TABS.length - 1, index));
        for (int i = 0; i < TABS.length; i++) {
            boolean on = i == tab;
            pages[i].setVisibility(on ? View.VISIBLE : View.GONE);
            tabViews[i].setTextColor(on ? 0xFF241436 : SUB);
            tabViews[i].setBackground(on ? shape(GOLD, 16, 0) : null);
            tabViews[i].setSelected(on);
        }
        placeKeyboard(tab);
        if (animate) enter(pages[tab]);
    }

    /** Starts a new page; cards created afterwards go into it. */
    private void page(FrameLayout area, int index, String title) {
        ScrollView sv = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(14), dp(14), dp(24));
        root.setClipChildren(false);
        sv.addView(root, new ViewGroup.LayoutParams(MATCH, WRAP));
        if (title != null) {
            TextView t = txt(title, 24, TXT);
            t.setPadding(dp(4), dp(4), 0, 0);
            root.addView(t);
        }
        area.addView(sv, new FrameLayout.LayoutParams(MATCH, MATCH));
        pages[index] = sv;
    }

    private void build() {
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF1A0F33, BG, BG}));
        FrameLayout area = new FrameLayout(this);
        screen.addView(area, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        dock = new FrameLayout(this);
        screen.addView(dock, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout bar = new LinearLayout(this);
        bar.setPadding(dp(8), dp(6), dp(8), dp(8));
        bar.setBackgroundColor(CARD);
        for (int i = 0; i < TABS.length; i++) {
            TextView t = txt(TABS[i], 13, SUB);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            final int index = i;
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    voice.play();
                    if (index != tab) select(index, true);
                }
            });
            pressable(t);
            tabViews[i] = t;
            bar.addView(t, new LinearLayout.LayoutParams(0, dp(46), 1f));
        }
        screen.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));
        setContentView(screen);

        page(area, 0, null);
        header();
        LinearLayout steps = card("Get started");
        stepEnable = btn("", true, new Runnable() {
            @Override
            public void run() {
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
            }
        });
        steps.addView(stepEnable, lp(10));
        stepPick = btn("", false, new Runnable() {
            @Override
            public void run() {
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showInputMethodPicker();
            }
        });
        steps.addView(stepPick, lp(8));
        preview();

        page(area, 1, "Look");
        LinearLayout theme = card("Color theme");
        chips(theme, Prefs.THEME_NAMES, P.theme(), 4, new Cb() {
            @Override
            public void on(int v) {
                P.setTheme(v);
                reloadPreview();
            }
        });
        LinearLayout back = card("Background");
        chips(back, new String[]{"Theme", "Action", "Portrait", "Photo", "Plain"}, P.bg(), 3, new Cb() {
            @Override
            public void on(int v) {
                setI("bgm", v);
                if (v == 3 && !photo().isFile()) pickPhoto();
            }
        });
        back.addView(btn("Choose a photo", false, new Runnable() {
            @Override
            public void run() {
                pickPhoto();
            }
        }), lp(10));
        slider(back, "Background dimming", 0, 80, P.dim(), "%", "dim");
        slider(back, "Key opacity", 30, 100, P.keyOpacity(), "%", "ko");
        LinearLayout emoji = card("Emoji");
        sw(emoji, "Twemoji style", "In the keyboard panel. Other apps keep the phone's emoji.", P.twemoji(), "twemoji");

        page(area, 2, "Layout");
        LinearLayout keys = card("Keys");
        label(keys, "Key height");
        chips(keys, new String[]{"Small", "Normal", "Tall"}, P.size(), 3, new Cb() {
            @Override
            public void on(int v) {
                setI("size", v);
            }
        });
        slider(keys, "Corner radius", 0, 26, P.radius(), " dp", "rad");
        slider(keys, "Key gap", 0, 10, P.gap(), " dp", "gap");
        slider(keys, "Bottom padding", 0, 40, P.bottom(), " dp", "bot");
        LinearLayout extra = card("Options");
        sw(extra, "Number row", null, P.nums(), "numrow");
        sw(extra, "Key hints", null, P.hint(), "hint");
        sw(extra, "Bold letters", null, P.bold(), "bold");
        label(extra, "One-handed mode");
        chips(extra, new String[]{"Off", "Left", "Right"}, P.one(), 3, new Cb() {
            @Override
            public void on(int v) {
                setI("one", v);
            }
        });

        page(area, 3, "Typing");
        LinearLayout smart = card("Smart typing");
        sw(smart, "Swipe typing", "Slide from letter to letter.", P.swipe(), "swipe");
        sw(smart, "Word suggestions", null, P.sug(), "sug");
        sw(smart, "Next-word suggestions", null, P.nextWord(), "next");
        sw(smart, "Autocorrect", "Press Backspace once to undo.", P.autocorrect(), "fix");
        sw(smart, "Auto-capitalize", null, P.cap(), "cap");
        sw(smart, "Double space for a period", null, P.dot(), "dot");
        LinearLayout press = card("Long press");
        sw(press, "Character popup", null, P.popup(), "popup");
        slider(press, "Delay", 200, 700, P.longMs(), " ms", "lp");

        page(area, 4, "More");
        LinearLayout clip = card("Clipboard");
        sw(clip, "Clipboard history", "Stored on this phone only. Password fields are not recorded.",
                P.clipHistory(), "cliphist");
        sw(clip, "Quick paste button", "Shown above the keys after you copy.", P.paste(), "paste");
        clip.addView(btn("Clear clipboard history", false, new Runnable() {
            @Override
            public void run() {
                Native.clipOp(Native.CLIP_CLEAR, 0, System.currentTimeMillis());
                Store.saveClips(SettingsActivity.this);
                toast("Clipboard history cleared");
            }
        }), lp(8));
        LinearLayout shortcuts = card("Text shortcuts");
        label(shortcuts, "Type the shortcut, then space.");
        shortcutList = new LinearLayout(this);
        shortcutList.setOrientation(LinearLayout.VERTICAL);
        shortcuts.addView(shortcutList);
        refreshShortcuts();
        shortcuts.addView(btn("Add shortcut", false, new Runnable() {
            @Override
            public void run() {
                addShortcut();
            }
        }), lp(8));
        LinearLayout feel = card("Sound and vibration");
        sw(feel, "Key click sound", null, P.sound(), "sound");
        sw(feel, "Yinlin voice", "Plays when you touch app and panel buttons, not while typing.", P.voice(), "voice");
        sw(feel, "Vibration", null, P.haptic(), "haptic");
        if (Build.VERSION.SDK_INT < 29) {
            // Android 10+ uses the built-in click effect, which has no duration.
            slider(feel, "Vibration length", 4, 40, P.vibMs(), " ms", "vi");
        }
        LinearLayout data = card("Data");
        data.addView(btn("Forget learned words", false, new Runnable() {
            @Override
            public void run() {
                if (ctl != null) ctl.forgetLearnedData();
                toast("Learned words removed");
            }
        }), lp(10));
        data.addView(btn("Reset all settings", false, new Runnable() {
            @Override
            public void run() {
                if (ctl != null) ctl.forgetLearnedData();
                P.sp.edit().clear().apply();
                photo().delete();
                recreate();
            }
        }), lp(8));
        LinearLayout about = card("About");
        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
            // Own package: cannot happen.
        }
        about.addView(txt("Yinlin Keys " + version + ". No internet permission, no ads.", 14, TXT), lp(10));
        about.addView(txt("Yinlin and Wuthering Waves belong to Kuro Games. Character art and voice lines are used "
                + "for a non-commercial fan theme; voice lines come from the Wuthering Waves Wiki. This app is not "
                + "affiliated with Kuro Games.\n\nEmoji: Twemoji, (c) Twitter and contributors (CC BY 4.0; font "
                + "OFL 1.1).\nWord list: wordfreq by Robyn Speer (CC BY-SA 4.0). Emoji data: Unicode.", 12, SUB),
                lp(8));
        about.addView(txt("Tips: double-tap shift for caps lock, slide on space to move the cursor, the ... button "
                + "opens text tools and clipboard history, hold a key for more characters.", 12, SUB), lp(10));
    }
}
