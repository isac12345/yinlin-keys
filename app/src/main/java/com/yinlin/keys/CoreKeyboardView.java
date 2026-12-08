package com.yinlin.keys;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * View keyboard digambar manual (Canvas): warna rata, tanpa gradasi, tanpa dependensi tambahan.
 * Strip atas punya empat mode: privat (perisai), saran kata, panel alat (undo/redo/pilih semua/salin/potong/tempel),
 * dan pencarian emoji.
 */
public class CoreKeyboardView extends View implements CoreKeyboardController.Ui {

    private static final long REPEAT_DELAY_MS = 400;
    private static final long REPEAT_INTERVAL_MS = 50;
    private static final String[] TOOL_LABELS = {"Undo", "Redo", "Semua", "Salin", "Potong", "Tempel"};

    private Native.LayoutSpec layout;
    private int[] palette = Native.palette(0);
    private boolean privateMode;
    private boolean toolsEnabled = true;
    private boolean hapticEnabled = true;
    private boolean soundEnabled = true;
    private int vibrationMs = 20;
    private AudioManager audio;
    private Vibrator vib;
    private ToneGenerator tone;
    private boolean toolsOpen;
    private int shiftState;
    private String enterLabel;
    private List<String> suggestions = Collections.emptyList();
    private boolean emojiMode;
    private String emojiQuery = "";
    private List<String> emojiResults = Collections.emptyList();
    private CoreKeyboardListener listener;
    private boolean yinlin;
    private Bitmap wallpaper;
    private Bitmap art;
    private int artRes;

    private CoreKeyGeometry geom = CoreKeyGeometry.compute(null, 0, 1f);
    private float density = 1f;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SparseArray<Press> presses = new SparseArray<>();

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Path path = new Path();

    private static final class Press {
        CoreKeyGeometry.Cell cell;
        CoreKeyGeometry.Item item;
        float startX, lastX;
        boolean swiping;
        Runnable repeat;
    }

    public CoreKeyboardView(Context c) { super(c); init(); }
    public CoreKeyboardView(Context c, AttributeSet a) { super(c, a); init(); }

    private void init() {
        density = getResources().getDisplayMetrics().density;
        text.setTextAlign(Paint.Align.CENTER);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        audio = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
        vib = (Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
    }

    public void setListener(CoreKeyboardListener l) { listener = l; }

    public void setHapticEnabled(boolean on) { hapticEnabled = on; }

    public void setSoundEnabled(boolean on) { soundEnabled = on; }

    /** Lama getar per tombol, 4-40 ms. */
    public void setVibrationMs(int ms) { vibrationMs = Math.max(4, Math.min(40, ms)); }

    /** Gambar latar tema Yinlin dari res aplikasi; 0 = tanpa gambar. Modul tidak memakai R app. */
    public void setWallpaperRes(int resId) {
        if (resId == artRes) return;
        artRes = resId;
        if (art != null) { art.recycle(); art = null; }
        if (resId != 0) {
            try { art = BitmapFactory.decodeResource(getResources(), resId); }
            catch (Throwable ignored) { }
        }
        if (wallpaper != null) { wallpaper.recycle(); wallpaper = null; }
        invalidate();
    }

    // ---------- CoreKeyboardController.Ui ----------

    @Override public void setLayout(Native.LayoutSpec spec) {
        boolean heightChanged = layout == null || spec == null || layout.keyHeightDp != spec.keyHeightDp
                || layout.rows.size() != spec.rows.size();
        layout = spec;
        geom = CoreKeyGeometry.compute(layout, getWidth(), density);
        if (heightChanged) requestLayout();
        invalidate();
    }

    @Override public void setPalette(int[] p) {
        if (p != null && p.length == 5) { palette = p; invalidate(); }
    }

    @Override public void setTheme(int t) {
        boolean on = t == 3;
        if (on != yinlin) {
            yinlin = on;
            if (wallpaper != null) { wallpaper.recycle(); wallpaper = null; }
        }
        invalidate();
    }

    @Override public void setPrivate(boolean p) {
        privateMode = p;
        if (p) toolsOpen = false;
        invalidate();
    }

    @Override public void setShiftState(int s) { shiftState = s; invalidate(); }

    @Override public void setSuggestions(List<String> w) {
        suggestions = w == null ? Collections.<String>emptyList() : w;
        if (!suggestions.isEmpty()) toolsOpen = false; // saran muncul: tutup panel alat
        invalidate();
    }

    @Override public void setToolsEnabled(boolean e) {
        toolsEnabled = e;
        if (!e) toolsOpen = false;
        invalidate();
    }

    @Override public void setEnterLabel(String label) { enterLabel = label; invalidate(); }

    @Override public void setEmojiMode(boolean on, String query, List<String> results) {
        emojiMode = on;
        emojiQuery = query == null ? "" : query;
        emojiResults = results == null ? Collections.<String>emptyList() : results;
        if (on) toolsOpen = false;
        invalidate();
    }

    // ---------- ukuran ----------

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        geom = CoreKeyGeometry.compute(layout, w, density);
        setMeasuredDimension(w, (int) Math.ceil(geom.totalHeight));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        geom = CoreKeyGeometry.compute(layout, w, density);
    }

    // ---------- warna ----------

    private static double lum(int argb) {
        return 0.2126 * chan((argb >> 16) & 0xFF) + 0.7152 * chan((argb >> 8) & 0xFF) + 0.0722 * chan(argb & 0xFF);
    }

    private static double chan(int c) {
        double v = c / 255.0;
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /** Hitam atau putih, mana yang lebih kontras terhadap latar. */
    private static int onColor(int bg) {
        double l = lum(bg);
        return (1.05 / (l + 0.05)) >= ((l + 0.05) / 0.05) ? 0xFFFFFFFF : 0xFF000000;
    }

    private static int withAlpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    private float dp(float v) { return v * density; }

    // ---------- gambar ----------

    @Override protected void onDraw(Canvas c) {
        if (yinlin) {
            ensureWallpaper();
            if (wallpaper != null) c.drawBitmap(wallpaper, 0, 0, null);
        } else {
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(palette[0]);
            c.drawRect(0, 0, getWidth(), getHeight(), fill);
        }
        drawStrip(c);
        for (CoreKeyGeometry.Cell cell : geom.cells) drawKey(c, cell);
    }

    private void ensureWallpaper() {
        int w = getWidth(), h = getHeight();
        if (wallpaper != null && wallpaper.getWidth() == w && wallpaper.getHeight() == h) return;
        if (w > 0 && h > 0) buildWallpaper(w, h);
    }

    /** Latar tema Yinlin: ungu malam, benang boneka, dan kilat. Digambar sekali per ukuran. */
    private void buildWallpaper(int w, int h) {
        if (wallpaper != null) wallpaper.recycle();
        wallpaper = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(wallpaper);
        if (art != null) {
            drawArt(c, w, h);
            return;
        }
        float cx = w / 2f;

        fill.setStyle(Paint.Style.FILL);
        fill.setShader(new LinearGradient(0, 0, 0, h, 0xFF1E0C33, 0xFF07030D, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, fill);

        fill.setShader(new RadialGradient(w * 0.78f, h * 0.20f, w * 0.58f,
                new int[]{0x44A855FF, 0x00A855FF}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, fill);

        // Bulan samar di balik kilat.
        fill.setShader(new RadialGradient(w * 0.80f, h * 0.18f, w * 0.20f,
                new int[]{0x2EE8C15A, 0x00E8C15A}, null, Shader.TileMode.CLAMP));
        c.drawCircle(w * 0.80f, h * 0.18f, w * 0.20f, fill);
        fill.setShader(null);

        // Palang boneka dan benang yang turun ke papan tombol.
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(dp(1.2f));
        stroke.setColor(0x66E8C15A);
        float barY = h * 0.10f, barW = w * 0.10f;
        c.drawLine(cx - barW, barY - barW, cx + barW, barY + barW, stroke);
        c.drawLine(cx - barW, barY + barW, cx + barW, barY - barW, stroke);

        stroke.setStrokeWidth(dp(0.9f));
        for (int i = 0; i < 6; i++) {
            float sx = cx + (i - 2.5f) * barW * 0.55f;
            float ex = w * (0.10f + i * 0.16f);
            float ey = h * (0.80f + (i % 3) * 0.04f);
            path.reset();
            path.moveTo(sx, barY);
            path.quadTo((sx + ex) / 2f + dp(12), h * 0.46f, ex, ey);
            stroke.setColor(0x30D9C6FF);
            c.drawPath(path, stroke);
            fill.setColor(0x88E8C15A);
            c.drawCircle(ex, ey, dp(1.6f), fill);
        }

        // Kilat ungu di sisi kanan.
        float[] bolt = {0.88f, 0.02f, 0.79f, 0.22f, 0.86f, 0.24f, 0.74f, 0.48f, 0.81f, 0.50f, 0.70f, 0.72f};
        path.reset();
        path.moveTo(w * bolt[0], h * bolt[1]);
        for (int i = 2; i < bolt.length; i += 2) path.lineTo(w * bolt[i], h * bolt[i + 1]);
        stroke.setColor(0x33B37CFF);
        stroke.setStrokeWidth(dp(5));
        c.drawPath(path, stroke);
        stroke.setColor(0xB3E3CCFF);
        stroke.setStrokeWidth(dp(1.4f));
        c.drawPath(path, stroke);

        // Butir cahaya kecil, posisi tetap supaya tidak berkedip.
        for (int i = 0; i < 26; i++) {
            float x = ((i * 73 + 17) % 101) / 101f * w;
            float y = ((i * 37 + 11) % 97) / 97f * h;
            fill.setStyle(Paint.Style.FILL);
            fill.setColor((i % 4 == 0) ? 0x33E8C15A : 0x2ED9C6FF);
            c.drawCircle(x, y, dp(i % 3 == 0 ? 1.4f : 0.8f), fill);
        }

        // Bagian bawah lebih gelap agar huruf tombol tetap terbaca.
        fill.setShader(new LinearGradient(0, h * 0.55f, 0, h,
                0x0007030D, 0xCC07030D, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.55f, w, h, fill);
        fill.setShader(null);
    }

    /** Gambar Yinlin dipotong selebar papan, fokus di wajah dan badan atas. */
    private void drawArt(Canvas c, int w, int h) {
        int iw = art.getWidth(), ih = art.getHeight();
        float scale = Math.max(w / (float) iw, h / (float) ih);
        int sw = Math.min(iw, Math.round(w / scale));
        int sh = Math.min(ih, Math.round(h / scale));
        int sx = (iw - sw) / 2;
        int sy = Math.round(ih * 0.28f - sh / 2f);
        sy = Math.max(0, Math.min(ih - sh, sy));
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        c.drawBitmap(art, new Rect(sx, sy, sx + sw, sy + sh), new Rect(0, 0, w, h), fill);
        // Lapisan gelap supaya huruf tombol tetap terbaca di atas gambar.
        fill.setColor(0x780A0512);
        c.drawRect(0, 0, w, h, fill);
        fill.setShader(new LinearGradient(0, h * 0.42f, 0, h,
                0x200A0512, 0xB80A0512, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.42f, w, h, fill);
        fill.setShader(null);
    }

    private boolean isPressed(CoreKeyGeometry.Cell cell) {
        for (int i = 0; i < presses.size(); i++) if (presses.valueAt(i).cell == cell) return true;
        return false;
    }

    private boolean isPressed(CoreKeyGeometry.Item item) {
        for (int i = 0; i < presses.size(); i++) {
            CoreKeyGeometry.Item p = presses.valueAt(i).item;
            if (p != null && p.type == item.type && p.index == item.index) return true;
        }
        return false;
    }

    private void drawCentered(Canvas c, String s, float cx, float cy) {
        Paint.FontMetrics fm = text.getFontMetrics();
        c.drawText(s, cx, cy - (fm.ascent + fm.descent) / 2f, text);
    }

    private void drawKey(Canvas c, CoreKeyGeometry.Cell cell) {
        Native.Key k = cell.key;
        boolean isChar = k.action.startsWith("c:") || k.action.equals("space");
        boolean enter = k.action.equals("enter");
        boolean shift = k.action.equals("shift");
        boolean emojiKey = k.action.equals("emoji");
        int bg = isChar ? palette[1] : palette[2];
        if (enter || (shift && shiftState == 2) || (emojiKey && emojiMode)) bg = palette[4];
        int fg = (bg == palette[4]) ? onColor(bg) : palette[3];
        // Tombol sedikit tembus pandang supaya latar Yinlin tetap terlihat di sela tombol.
        if (yinlin && bg != palette[4]) bg = withAlpha(bg, 0xB0);
        rf.set(cell.l, cell.t, cell.r, cell.b);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(bg);
        c.drawRoundRect(rf, dp(6), dp(6), fill);
        if (isPressed(cell)) {
            fill.setColor(withAlpha(fg, 0x33));
            c.drawRoundRect(rf, dp(6), dp(6), fill);
        }
        if (shift && shiftState == 1) {
            stroke.setStrokeWidth(dp(2));
            stroke.setColor(palette[4]);
            c.drawRoundRect(rf, dp(6), dp(6), stroke);
        }
        String label = k.label;
        float size = label.length() > 1 ? 16f : 22f;
        if (k.action.equals("space")) { label = "ID \u00B7 EN"; size = 12f; }
        if (enter && enterLabel != null) { label = enterLabel; size = 14f; }
        text.setTextSize(dp(size));
        text.setColor(k.action.equals("space") ? withAlpha(fg, 0x99) : fg);
        if (enter && enterLabel != null) shrinkToFit(label, rf.width() - dp(6), dp(10));
        drawCentered(c, label, rf.centerX(), rf.centerY());
    }

    /** Kecilkan ukuran teks (tidak di bawah minPx) agar muat di lebar maxW. */
    private void shrinkToFit(String s, float maxW, float minPx) {
        float size = text.getTextSize();
        while (size > minPx && text.measureText(s) > maxW) {
            size -= dp(0.5f);
            text.setTextSize(size);
        }
    }

    private int stripMode() {
        if (privateMode) return CoreKeyGeometry.MODE_PRIVATE;
        if (emojiMode) return CoreKeyGeometry.MODE_EMOJI;
        if (toolsOpen && toolsEnabled) return CoreKeyGeometry.MODE_TOOLS;
        return CoreKeyGeometry.MODE_SUGGEST;
    }

    private List<CoreKeyGeometry.Item> stripItems() {
        int mode = stripMode();
        int count = mode == CoreKeyGeometry.MODE_EMOJI ? emojiResults.size() : suggestions.size();
        return geom.stripItems(mode, count, toolsEnabled);
    }

    private void drawStrip(Canvas c) {
        if (privateMode) {
            float cx = geom.contentLeft + dp(22), cy = geom.stripHeight / 2f;
            drawShield(c, cx, cy, dp(9));
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(palette[3]);
            text.setTextSize(dp(14));
            Paint.FontMetrics fm = text.getFontMetrics();
            c.drawText("Mode privat", cx + dp(18), cy - (fm.ascent + fm.descent) / 2f - dp(6), text);
            text.setTextSize(dp(11));
            text.setColor(withAlpha(palette[3], 0xAA));
            fm = text.getFontMetrics();
            c.drawText("tanpa saran \u00B7 tanpa riwayat \u00B7 tanpa clipboard", cx + dp(18),
                    cy - (fm.ascent + fm.descent) / 2f + dp(9), text);
            text.setTextAlign(Paint.Align.CENTER);
            return;
        }
        for (CoreKeyGeometry.Item it : stripItems()) {
            rf.set(it.l, it.t, it.r, it.b);
            boolean down = isPressed(it);
            if (it.type == CoreKeyGeometry.CHIP) {
                fill.setColor(down ? palette[2] : palette[1]);
                c.drawRoundRect(rf, dp(6), dp(6), fill);
                text.setColor(palette[3]);
                if (emojiMode) {
                    text.setTextSize(dp(22));
                    drawCentered(c, emojiResults.get(it.index), rf.centerX(), rf.centerY());
                } else {
                    text.setTextSize(dp(16));
                    drawCentered(c, ellipsize(suggestions.get(it.index), rf.width() - dp(8)), rf.centerX(), rf.centerY());
                }
            } else if (it.type == CoreKeyGeometry.TOOL) {
                fill.setColor(down ? palette[2] : palette[1]);
                c.drawRoundRect(rf, dp(6), dp(6), fill);
                text.setColor(palette[3]);
                text.setTextSize(dp(12));
                shrinkToFit(TOOL_LABELS[it.index], rf.width() - dp(4), dp(8));
                drawCentered(c, TOOL_LABELS[it.index], rf.centerX(), rf.centerY());
            } else if (it.type == CoreKeyGeometry.TOGGLE) {
                drawToggle(c, it, down);
            } else {
                drawQuery(c, it);
            }
        }
    }

    private void drawQuery(Canvas c, CoreKeyGeometry.Item it) {
        fill.setColor(palette[1]);
        c.drawRoundRect(rf, dp(6), dp(6), fill);
        float cx = rf.left + dp(14), cy = rf.centerY(), r = dp(5);
        stroke.setStrokeWidth(dp(2));
        stroke.setColor(palette[3]);
        c.drawCircle(cx, cy - dp(1), r, stroke);
        c.drawLine(cx + r * 0.7f, cy - dp(1) + r * 0.7f, cx + r * 1.8f, cy + r * 1.5f, stroke);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(dp(14));
        boolean empty = emojiQuery.isEmpty();
        text.setColor(empty ? withAlpha(palette[3], 0x88) : palette[3]);
        String s = empty ? "cari emoji" : emojiQuery;
        float maxW = rf.right - (cx + dp(14)) - dp(4);
        while (s.length() > 1 && text.measureText(s) > maxW) s = s.substring(empty ? 0 : 1, empty ? s.length() - 1 : s.length());
        Paint.FontMetrics fm = text.getFontMetrics();
        c.drawText(s, cx + dp(14), rf.centerY() - (fm.ascent + fm.descent) / 2f, text);
        text.setTextAlign(Paint.Align.CENTER);
    }

    private void drawToggle(Canvas c, CoreKeyGeometry.Item it, boolean down) {
        if (down) {
            fill.setColor(palette[2]);
            c.drawRoundRect(rf, dp(6), dp(6), fill);
        }
        float cx = rf.centerX(), cy = rf.centerY();
        if (toolsOpen) {
            stroke.setStrokeWidth(dp(2));
            stroke.setColor(palette[3]);
            float s = dp(6);
            c.drawLine(cx - s, cy - s, cx + s, cy + s, stroke);
            c.drawLine(cx - s, cy + s, cx + s, cy - s, stroke);
        } else {
            fill.setColor(palette[3]);
            for (int i = -1; i <= 1; i++) c.drawCircle(cx + i * dp(7), cy, dp(2), fill);
        }
    }

    private String ellipsize(String s, float maxW) {
        if (text.measureText(s) <= maxW) return s;
        int n = s.length();
        while (n > 1 && text.measureText(s, 0, n) + text.measureText("\u2026") > maxW) n--;
        return s.substring(0, n) + "\u2026";
    }

    private void drawShield(Canvas c, float cx, float cy, float s) {
        path.reset();
        path.moveTo(cx, cy - s);
        path.lineTo(cx + s * 0.85f, cy - s * 0.6f);
        path.lineTo(cx + s * 0.85f, cy + s * 0.1f);
        path.quadTo(cx + s * 0.85f, cy + s * 0.75f, cx, cy + s);
        path.quadTo(cx - s * 0.85f, cy + s * 0.75f, cx - s * 0.85f, cy + s * 0.1f);
        path.lineTo(cx - s * 0.85f, cy - s * 0.6f);
        path.close();
        fill.setColor(palette[4]);
        c.drawPath(path, fill);
    }

    // ---------- sentuhan ----------

    @Override public boolean onTouchEvent(MotionEvent ev) {
        int a = ev.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
            int i = ev.getActionIndex();
            down(ev.getPointerId(i), ev.getX(i), ev.getY(i));
        } else if (a == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < ev.getPointerCount(); i++) move(ev.getPointerId(i), ev.getX(i));
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP) {
            int i = ev.getActionIndex();
            up(ev.getPointerId(i), ev.getX(i), ev.getY(i));
        } else if (a == MotionEvent.ACTION_CANCEL) {
            cancelAll();
        }
        return true;
    }

    private void haptic() {
        if (hapticEnabled && vib != null && vib.hasVibrator()) {
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    // Efek bawaan pabrik: lebih padat daripada getaran datar.
                    vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK));
                } else if (Build.VERSION.SDK_INT >= 26) {
                    vib.vibrate(VibrationEffect.createOneShot(vibrationMs, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    vib.vibrate(vibrationMs);
                }
            } catch (Throwable ignored) {
            }
        }
        if (!soundEnabled || audio == null) return;
        try {
            // HP yang mematikan "suara sentuhan" membuat playSoundEffect bisu, jadi pakai beep sendiri.
            int sys = Settings.System.getInt(getContext().getContentResolver(),
                    Settings.System.SOUND_EFFECTS_ENABLED, 1);
            if (sys == 1) {
                audio.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD);
            } else {
                if (tone == null) tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 60);
                tone.startTone(ToneGenerator.TONE_PROP_BEEP, 40);
            }
        } catch (Throwable ignored) {
        }
    }

    private void down(int id, float x, float y) {
        Press p = new Press();
        p.startX = x;
        p.lastX = x;
        if (y < geom.stripHeight) {
            for (CoreKeyGeometry.Item it : stripItems()) {
                if (it.type != CoreKeyGeometry.QUERY && it.contains(x, y)) { p.item = it; break; }
            }
            if (p.item == null) return;
            haptic();
        } else {
            p.cell = geom.hit(x, y);
            if (p.cell == null) return;
            haptic();
            String act = p.cell.key.action;
            if (!act.equals("space")) {
                fire(act);
                // Di mode emoji, bksp mengedit kueri; tahan tombol tidak boleh menghapus teks editor.
                if (act.equals("bksp") && !emojiMode) startRepeat(p);
            }
        }
        presses.put(id, p);
        invalidate();
    }

    private void fire(String action) {
        if (listener != null) listener.onKey(action);
    }

    private void startRepeat(final Press p) {
        p.repeat = new Runnable() {
            @Override public void run() {
                fire("bksp");
                handler.postDelayed(this, REPEAT_INTERVAL_MS);
            }
        };
        handler.postDelayed(p.repeat, REPEAT_DELAY_MS);
    }

    private void move(int id, float x) {
        Press p = presses.get(id);
        if (p == null || p.cell == null || !p.cell.key.action.equals("space")) return;
        if (!p.swiping && Math.abs(x - p.startX) > dp(16)) {
            p.swiping = true;
            p.lastX = x;
            Native.swipeBegin(dp(12));
            return;
        }
        if (p.swiping) {
            int n = Native.swipeFeed(x - p.lastX);
            p.lastX = x;
            if (n != 0 && listener != null && !emojiMode) listener.onSpaceSwipe(n);
        }
    }

    private void up(int id, float x, float y) {
        Press p = presses.get(id);
        if (p == null) return;
        presses.remove(id);
        if (p.repeat != null) handler.removeCallbacks(p.repeat);
        if (p.cell != null && p.cell.key.action.equals("space") && !p.swiping) {
            fire("space");
        } else if (p.item != null && p.item.contains(x, y)) {
            if (p.item.type == CoreKeyGeometry.TOGGLE) {
                toolsOpen = !toolsOpen;
            } else if (listener != null) {
                if (p.item.type == CoreKeyGeometry.CHIP) {
                    List<String> src = emojiMode ? emojiResults : suggestions;
                    if (p.item.index < src.size()) listener.onSuggestion(src.get(p.item.index));
                } else if (p.item.type == CoreKeyGeometry.TOOL) {
                    listener.onTool(p.item.index);
                }
            }
        }
        invalidate();
    }

    private void cancelAll() {
        for (int i = 0; i < presses.size(); i++) {
            Press p = presses.valueAt(i);
            if (p.repeat != null) handler.removeCallbacks(p.repeat);
        }
        presses.clear();
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        cancelAll();
        if (tone != null) {
            tone.release();
            tone = null;
        }
        super.onDetachedFromWindow();
    }
}
