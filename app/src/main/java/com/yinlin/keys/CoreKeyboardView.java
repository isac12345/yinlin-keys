package com.yinlin.keys;

import android.content.Context;
import android.content.res.Resources;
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
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * View keyboard digambar manual (Canvas), tanpa dependensi tambahan.
 *
 * Strip atas punya empat mode: privat (perisai), saran kata, panel alat dan pencarian emoji.
 * Panel emoji (layout halaman emoji) menggantikan strip dengan tab kategori dan mengisi ruang
 * di atas baris bawah dengan grid yang bisa digulir.
 *
 * Animasi: semua kurva dan state ada di Rust (motion.rs, lewat Native.motionFrame). View ini hanya
 * mengisi satu array float per frame dan menggambar dari angka itu: skala, alpha, warna.
 * Tanpa blur dan tanpa partikel. onDraw tidak membuat objek.
 */
public class CoreKeyboardView extends View implements CoreKeyboardController.Ui {

    private static final long REPEAT_DELAY_MS = 400;
    private static final long REPEAT_INTERVAL_MS = 50;
    private static final String[] TOOL_LABELS = {"Undo", "Redo", "All", "Copy", "Cut", "Paste", "Clips"};
    private static final int MAX_TRAIL = 256;
    private static final String SPACE_LABEL = "ID \u00B7 EN";
    /** Ikon tab emoji: Populer, Wajah, Orang, Hewan/Alam, Makanan, Aktivitas, Perjalanan, Benda, Simbol, Bendera. */
    private static final String[] TAB_GLYPH = {
        "\uD83D\uDD52", "\uD83D\uDE00", "\uD83D\uDC4B", "\uD83D\uDC3B", "\uD83C\uDF54",
        "\u26BD\uFE0F", "\uD83D\uDE97", "\uD83D\uDCA1", "\u2764\uFE0F", "\uD83C\uDFC1"
    };

    /** Ungu listrik khas Yinlin untuk percikan dan benang. */
    private static final int SPARK = 0xFFB061FF;
    private static final int SPARK_CORE = 0xFFE3CCFF;
    private static final int WALL_OVERLAY = 0x0A0512;
    private static final int STRIP_SCRIM_ALPHA = 0xB0;

    private Native.LayoutSpec layout;
    private int[] palette = Native.palette(0);
    private int[] ext = Native.paletteExt(0);
    private final int[] prevPalette = new int[5];
    private final int[] prevExt = new int[5];
    private final int[] shown = new int[5];
    private final int[] shownExt = new int[5];
    private int themeIndex;
    private boolean pendingFade;
    private boolean drawnOnce;

    private boolean privateMode;
    private boolean toolsEnabled = true;
    private boolean hapticEnabled = true;
    private boolean soundEnabled = true;
    private boolean hintsEnabled = true;
    private boolean popupEnabled = true;
    private long longPressMs = 380;
    private int vibrationMs = 20;
    private AudioManager audio;
    private Vibrator vib;
    private ToneGenerator tone;
    private boolean toolsOpen;
    private int shiftState;
    private String enterLabel;
    private List<String> suggestions = Collections.emptyList();
    private int emojiState = CoreKeyboardController.EMOJI_OFF;
    private String emojiQuery = "";
    private List<String> emojiResults = Collections.emptyList();
    private CoreKeyboardListener listener;
    private boolean artOn;
    private String artPath;
    private int keyAlpha = 0xB7;
    private int dimAlpha = 115;
    private float radiusDp = 10f, gapDp = 4f, bottomDp = 0f;
    private boolean boldKeys;
    private boolean swipeEnabled = true;
    private final float[] trailX = new float[MAX_TRAIL], trailY = new float[MAX_TRAIL];
    private int trailLen;
    private final Path trail = new Path();
    private Typeface emojiFace;
    private Set<String> hidden = Collections.emptySet();
    private KeyboardAccess access;
    private Runnable panelOpened;

    // ---------- panel emoji ----------
    private final String[][] tabItems = new String[Native.EMOJI_TABS][];
    private int tab;
    private float scrollY;

    private CoreKeyGeometry geom = CoreKeyGeometry.compute(null, 0, 1f);
    private float density = 1f;
    private int touchSlop = 8;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SparseArray<Press> presses = new SparseArray<>();

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics fm = new Paint.FontMetrics();
    private final RectF rf = new RectF();
    private final Path path = new Path();
    private final Path bolt = new Path();
    private final Rect srcRect = new Rect();
    private final Rect dstRect = new Rect();

    // ---------- strip yang di-cache (dihitung ulang hanya saat state berubah) ----------
    private List<CoreKeyGeometry.Item> stripCache = Collections.emptyList();
    private String[] chipText = new String[0];
    private String queryShown = "";
    private boolean stripDirty = true;

    // ---------- animasi ----------
    private final float[] frame = new float[Native.motionFrameLen()];
    private boolean motionOn = true;
    private boolean animating = true;
    private final CoreKeyGeometry.Cell[] slotCell = new CoreKeyGeometry.Cell[Native.SLOTS];
    private final CoreKeyGeometry.Item[] slotItem = new CoreKeyGeometry.Item[Native.SLOTS];
    private final int[] slotEmoji = new int[Native.SLOTS];
    private final float[] slotX = new float[Native.SLOTS];
    private final float[] slotY = new float[Native.SLOTS];
    private float wallFrom, wallTo;

    // ---------- popup tekan-lama ----------
    private CoreKeyGeometry.Cell popupCell;
    private String[] popupAlts;
    private int popupSel;
    private boolean popupOpen;
    private final float[] popupBox = new float[5];

    // ---------- latar Yinlin ----------
    private int artRes;
    private Bitmap wall;
    private boolean wallBuilding;
    private boolean wallFailed;
    private int wallToken;
    private static Bitmap wallCache;
    private static String cacheKey = "";

    private static final class Press {
        int id, slot = -1;
        CoreKeyGeometry.Cell cell;
        CoreKeyGeometry.Item item;
        float startX, startY, lastX, lastY;
        boolean swiping;
        boolean waitingTap;   // tombol dengan pilihan tekan-lama: aksi jalan saat jari diangkat
        boolean popup;
        Runnable repeat;
        Runnable longPress;
        // panel emoji
        boolean grid;
        int tab = -1;
        int emojiIdx = -1;
        boolean dragging, tabSwipe;
        boolean gesture;      // swipe typing in progress
        VelocityTracker vt;
    }

    public CoreKeyboardView(Context c) { super(c); init(); }
    public CoreKeyboardView(Context c, AttributeSet a) { super(c, a); init(); }

    private void init() {
        density = getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        text.setTextAlign(Paint.Align.CENTER);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        audio = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
        vib = (Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
        System.arraycopy(palette, 0, shown, 0, 5);
        System.arraycopy(ext, 0, shownExt, 0, 5);
        for (int i = 0; i < Native.SLOTS; i++) slotEmoji[i] = -1;
        // Kilat satuan, membentang -1..1 di sumbu x; dipakai dengan skala dan rotasi dari Rust.
        bolt.moveTo(-1f, 0f);
        bolt.lineTo(-0.35f, -0.22f);
        bolt.lineTo(-0.08f, 0.14f);
        bolt.lineTo(0.38f, -0.12f);
        bolt.lineTo(1f, 0f);
        refreshMotionSetting();
        access = new KeyboardAccess(this);
    }

    /** Key shape and look from the settings. */
    public void setStyle(int radius, int gap, int bottom, boolean bold, int opacityPct, int dimPct) {
        boolean relayout = gap != gapDp || bottom != bottomDp;
        radiusDp = radius;
        gapDp = gap;
        bottomDp = bottom;
        boldKeys = bold;
        keyAlpha = Math.max(30, Math.min(100, opacityPct)) * 255 / 100;
        int dim = Math.max(0, Math.min(80, dimPct)) * 255 / 100;
        if (dim != dimAlpha) {
            dimAlpha = dim;
            dropWall();
        }
        if (relayout) {
            geom = makeGeometry(getWidth());
            stripDirty = true;
            ensureStrip();
            requestLayout();
        }
        invalidate();
    }

    public void setSwipeEnabled(boolean on) { swipeEnabled = on; }

    /** Called when the emoji panel opens (used for the voice cue). */
    public void setOnPanelOpen(Runnable r) { panelOpened = r; }

    /** Emoji font; null = the system font. */
    public void setEmojiTypeface(Typeface face) {
        setEmojiTypeface(face, Collections.<String>emptySet());
    }

    /** As above; {@code missing} are emoji the font cannot draw, left out of the panel. */
    public void setEmojiTypeface(Typeface face, Set<String> missing) {
        emojiFace = face;
        hidden = face == null ? Collections.<String>emptySet() : missing;
        invalidate();
    }

    private CoreKeyGeometry makeGeometry(float w) {
        return CoreKeyGeometry.compute(layout, w, density, gapDp, bottomDp);
    }

    public void setListener(CoreKeyboardListener l) { listener = l; }

    public void setHapticEnabled(boolean on) { hapticEnabled = on; }

    public void setSoundEnabled(boolean on) { soundEnabled = on; }

    /** Lama getar per tombol, 4-40 ms. */
    public void setVibrationMs(int ms) { vibrationMs = Math.max(4, Math.min(40, ms)); }

    /** Tampilkan petunjuk karakter tekan-lama di sudut tombol. */
    public void setHintsEnabled(boolean on) {
        if (hintsEnabled != on) { hintsEnabled = on; invalidate(); }
    }

    /** Popup tekan-lama; mati = tombol selalu mengetik karakter utamanya. */
    public void setPopupEnabled(boolean on) { popupEnabled = on; }

    /** Waktu tahan sebelum popup muncul, 200-700 ms. */
    public void setLongPressMs(int ms) { longPressMs = Math.max(200, Math.min(700, ms)); }

    /**
     * Animasi mengikuti pengaturan sistem: bila "skala durasi animasi" 0 (animasi dimatikan),
     * semua besaran langsung ke nilai akhir dan tidak ada frame animasi yang diminta.
     */
    public void refreshMotionSetting() {
        boolean on = true;
        try {
            on = Settings.Global.getFloat(getContext().getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f;
        } catch (Throwable ignored) {
        }
        if (on != motionOn || !drawnOnce) {
            motionOn = on;
            Native.motionEnabled(on);
            kick();
        }
    }

    /**
     * Background picture: a drawable of the app (res), or a photo file (path). Neither, or enabled=false,
     * means a plain background. The module does not use the app's R class.
     */
    public void setBackgroundArt(int resId, String path, boolean enabled) {
        if (path != null && !new File(path).isFile()) path = null;
        boolean on = enabled && (resId != 0 || path != null);
        boolean changed = resId != artRes || (path == null ? artPath != null : !path.equals(artPath)) || on != artOn;
        artRes = resId;
        artPath = path;
        artOn = on;
        // The photo can be replaced under the same name.
        if (changed || path != null) dropWall();
        invalidate();
    }

    private void dropWall() {
        wallFailed = false;
        wallToken++;
        wallBuilding = false;
        wall = null;
        retargetWall();
    }

    // ---------- CoreKeyboardController.Ui ----------

    @Override public void setLayout(Native.LayoutSpec spec) {
        boolean heightChanged = layout == null || spec == null || layout.keyHeightDp != spec.keyHeightDp
                || layout.rows.size() != spec.rows.size();
        layout = spec;
        geom = makeGeometry(getWidth());
        clearSlots();
        closePopupNow();
        stripDirty = true;
        if (heightChanged) requestLayout();
        ensureStrip();
        invalidate();
    }

    @Override public void setPalette(int[] p) {
        if (p == null || p.length != 5) return;
        palette = p;
        if (pendingFade) {
            pendingFade = false;
            startFade();
        }
        invalidate();
    }

    @Override public void setTheme(int t) {
        if (t != themeIndex && drawnOnce) pendingFade = true;
        themeIndex = t;
        ext = Native.paletteExt(t);
        invalidate();
    }

    @Override public void setPrivate(boolean p) {
        privateMode = p;
        if (p) toolsOpen = false;
        stripDirty = true;
        ensureStrip();
        invalidate();
    }

    @Override public void setShiftState(int s) {
        if (shiftState == s) return;
        shiftState = s;
        invalidate();
    }

    @Override public void setSuggestions(List<String> w) {
        List<String> n = w == null ? Collections.<String>emptyList() : w;
        if (n.equals(suggestions)) return;
        suggestions = n;
        if (!suggestions.isEmpty()) {
            toolsOpen = false; // saran muncul: tutup panel alat
            Native.motionSuggest(SystemClock.uptimeMillis());
            kick();
        }
        stripDirty = true;
        ensureStrip();
        invalidate();
    }

    @Override public void setToolsEnabled(boolean e) {
        toolsEnabled = e;
        if (!e) toolsOpen = false;
        stripDirty = true;
        ensureStrip();
        invalidate();
    }

    @Override public void setEnterLabel(String label) { enterLabel = label; invalidate(); }

    @Override public void setEmoji(int state, String query, List<String> results, List<String> recents) {
        boolean wasPanel = emojiState == CoreKeyboardController.EMOJI_PANEL;
        emojiState = state;
        emojiQuery = query == null ? "" : query;
        emojiResults = results == null ? Collections.<String>emptyList() : results;
        if (state != CoreKeyboardController.EMOJI_OFF) toolsOpen = false;
        if (state == CoreKeyboardController.EMOJI_PANEL) {
            if (!wasPanel) {
                tab = 0;
                scrollY = 0f;
                Native.motionFlingStop();
            }
            if (recents != null) buildTabs(recents);
        }
        if (state == CoreKeyboardController.EMOJI_PANEL && !wasPanel) {
            Native.motionEmoji(true, SystemClock.uptimeMillis());
            kick();
            if (panelOpened != null) panelOpened.run();
        } else if (state != CoreKeyboardController.EMOJI_PANEL && wasPanel) {
            Native.motionEmoji(false, SystemClock.uptimeMillis());
            kick();
        }
        stripDirty = true;
        ensureStrip();
        invalidate();
    }

    private void buildTabs(List<String> recents) {
        // Populer = riwayat dulu (maks. 24), lalu emoji populer bawaan tanpa duplikat.
        LinkedHashSet<String> set = new LinkedHashSet<>(recents);
        Collections.addAll(set, Native.emojiCategory(0));
        set.removeAll(hidden);
        tabItems[0] = set.toArray(new String[0]);
        for (int i = 1; i < Native.EMOJI_TABS; i++) {
            LinkedHashSet<String> cat = new LinkedHashSet<>(Arrays.asList(Native.emojiCategory(i)));
            cat.removeAll(hidden);
            tabItems[i] = cat.toArray(new String[0]);
        }
    }

    private String[] curItems() {
        String[] a = tabItems[tab];
        return a == null ? Native.NO_ALTS : a;
    }

    // ---------- ukuran ----------

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        geom = makeGeometry(w);
        setMeasuredDimension(w, (int) Math.ceil(geom.totalHeight));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        geom = makeGeometry(w);
        stripDirty = true;
        ensureStrip();
        retargetWall();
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
    static int onColor(int bg) {
        double l = lum(bg);
        return (1.05 / (l + 0.05)) >= ((l + 0.05) / 0.05) ? 0xFFFFFFFF : 0xFF000000;
    }

    private static int withAlpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    /** Kalikan alpha warna dengan f (0..1). */
    private static int scaleAlpha(int color, float f) {
        int a = (int) ((color >>> 24) * (f < 0f ? 0f : (f > 1f ? 1f : f)) + 0.5f);
        return (a << 24) | (color & 0x00FFFFFF);
    }

    private static int lerpColor(int a, int b, float t) {
        if (t <= 0f) return a;
        if (t >= 1f) return b;
        int ia = (int) (t * 256f);
        int ib = 256 - ia;
        int ra = (((a >>> 24) * ib + (b >>> 24) * ia) >> 8) & 0xFF;
        int rr = ((((a >> 16) & 0xFF) * ib + ((b >> 16) & 0xFF) * ia) >> 8) & 0xFF;
        int rg = ((((a >> 8) & 0xFF) * ib + ((b >> 8) & 0xFF) * ia) >> 8) & 0xFF;
        int rb = (((a & 0xFF) * ib + (b & 0xFF) * ia) >> 8) & 0xFF;
        return (ra << 24) | (rr << 16) | (rg << 8) | rb;
    }

    private float dp(float v) { return v * density; }

    // ---------- animasi: peristiwa ----------

    /** Minta frame berikutnya; Rust menentukan kapan animasi selesai. */
    private void kick() {
        animating = true;
        postInvalidateOnAnimation();
    }

    private void startFade() {
        // Warna yang sedang tampil jadi titik awal crossfade; Rust mengatur kurvanya.
        System.arraycopy(shown, 0, prevPalette, 0, 5);
        System.arraycopy(shownExt, 0, prevExt, 0, 5);
        Native.motionTheme(SystemClock.uptimeMillis());
        kick();
    }

    /** Latar Yinlin muncul/hilang lewat crossfade yang sama dengan tema. */
    private void retargetWall() {
        float target = (artOn && wall != null) ? 1f : 0f;
        if (target != wallTo) {
            wallFrom = currentWallAlpha();
            wallTo = target;
            if (drawnOnce) startFade();
        }
    }

    private float currentWallAlpha() {
        float m = frame[Native.G_THEME];
        return wallFrom + (wallTo - wallFrom) * m;
    }

    private void clearSlots() {
        for (int i = 0; i < Native.SLOTS; i++) {
            slotCell[i] = null;
            slotItem[i] = null;
            slotEmoji[i] = -1;
        }
    }

    private void pressVisual(Press p, float x, float y) {
        int s = p.slot;
        if (s < 0) return;
        slotX[s] = x;
        slotY[s] = y;
        slotCell[s] = p.cell;
        slotItem[s] = p.item;
        slotEmoji[s] = p.grid ? p.emojiIdx : -1;
        Native.motionPress(s, SystemClock.uptimeMillis());
        kick();
    }

    private void releaseVisual(Press p) {
        if (p.slot < 0) return;
        Native.motionRelease(p.slot, SystemClock.uptimeMillis());
        kick();
    }

    // ---------- gambar ----------

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        boolean fresh = false;
        boolean active = false;
        if (animating) {
            active = Native.motionFrame(now, frame);
            animating = active;
            fresh = true;
        }
        float mix = frame[Native.G_THEME];
        for (int i = 0; i < 5; i++) {
            shown[i] = lerpColor(prevPalette[i], palette[i], mix);
            shownExt[i] = lerpColor(prevExt[i], ext[i], mix);
        }
        if (!drawnOnce) {
            // Frame pertama: tanpa crossfade dari nol.
            System.arraycopy(palette, 0, shown, 0, 5);
            System.arraycopy(ext, 0, shownExt, 0, 5);
            System.arraycopy(palette, 0, prevPalette, 0, 5);
            System.arraycopy(ext, 0, prevExt, 0, 5);
            drawnOnce = true;
            if (artOn && wall == null) { wallFrom = 0f; wallTo = 0f; }
        }
        if (fresh && frame[Native.G_FLING_DY] != 0f && emojiState == CoreKeyboardController.EMOJI_PANEL) {
            applyFling(frame[Native.G_FLING_DY]);
        }

        drawBackground(c);
        if (emojiState == CoreKeyboardController.EMOJI_PANEL && geom.emojiPanel) {
            drawPanel(c);
        } else {
            drawStrip(c);
        }
        for (int i = 0, n = geom.cells.size(); i < n; i++) drawKey(c, geom.cells.get(i));
        drawSparks(c);
        drawTrail(c);
        drawPopup(c);

        if (active) postInvalidateOnAnimation();
    }

    private void drawBackground(Canvas c) {
        float wa = (wallFrom + (wallTo - wallFrom) * frame[Native.G_THEME]);
        boolean haveWall = wall != null && !wall.isRecycled();
        if (artOn && !haveWall) ensureWallpaper();
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(shown[0]);
        c.drawRect(0, 0, getWidth(), getHeight(), fill);
        if (haveWall && wa > 0.003f) {
            fill.setColor(0xFFFFFFFF);
            fill.setAlpha((int) (255f * (wa > 1f ? 1f : wa)));
            if (wall.getWidth() == getWidth() && wall.getHeight() == getHeight()) {
                c.drawBitmap(wall, 0, 0, fill);
            } else {
                srcRect.set(0, 0, wall.getWidth(), wall.getHeight());
                dstRect.set(0, 0, getWidth(), getHeight());
                c.drawBitmap(wall, srcRect, dstRect, fill);
            }
            fill.setAlpha(255);
        }
    }

    private boolean wallVisible() {
        return artOn || wallTo > 0f || (wallFrom > 0f && frame[Native.G_THEME] < 1f);
    }

    private float keyScale(CoreKeyGeometry.Cell cell) {
        for (int s = 0; s < Native.SLOTS; s++) {
            if (slotCell[s] == cell && frame[Native.GLOBAL + s * Native.PER_SLOT + Native.S_LIVE] > 0f) {
                return frame[Native.GLOBAL + s * Native.PER_SLOT + Native.S_SCALE];
            }
        }
        return 1f;
    }

    private float itemScale(CoreKeyGeometry.Item item) {
        for (int s = 0; s < Native.SLOTS; s++) {
            if (slotItem[s] == item && frame[Native.GLOBAL + s * Native.PER_SLOT + Native.S_LIVE] > 0f) {
                return frame[Native.GLOBAL + s * Native.PER_SLOT + Native.S_SCALE];
            }
        }
        return 1f;
    }

    private float emojiScale(int idx) {
        for (int s = 0; s < Native.SLOTS; s++) {
            if (slotEmoji[s] == idx && frame[Native.GLOBAL + s * Native.PER_SLOT + Native.S_LIVE] > 0f) {
                return frame[Native.GLOBAL + s * Native.PER_SLOT + Native.S_SCALE];
            }
        }
        return 1f;
    }

    /** Seberapa dalam tombol ditekan, 0..1, dari skala (1 = lepas, PRESS_SCALE = tertekan penuh). */
    private static float pressDepth(float scale) {
        float d = (1f - scale) / 0.06f;
        return d < 0f ? 0f : (d > 1f ? 1f : d);
    }

    private void drawCentered(Canvas c, String s, float cx, float cy) {
        text.getFontMetrics(fm);
        c.drawText(s, cx, cy - (fm.ascent + fm.descent) / 2f, text);
    }

    private void drawKey(Canvas c, CoreKeyGeometry.Cell cell) {
        Native.Key k = cell.key;
        String act = k.action;
        boolean isChar = act.startsWith("c:") || act.equals("space");
        boolean enter = act.equals("enter");
        boolean shift = act.equals("shift");
        boolean emojiKey = act.equals("emoji");
        boolean accent = enter || (shift && shiftState == 2) || (emojiKey && emojiState != CoreKeyboardController.EMOJI_OFF);
        float scale = keyScale(cell);
        float depth = pressDepth(scale);

        int base, pressed, fg;
        if (accent) {
            base = shown[4];
            pressed = shownExt[3];
            fg = shownExt[2];
        } else {
            base = isChar ? shown[1] : shown[2];
            pressed = isChar ? shownExt[0] : shownExt[1];
            fg = shown[3];
        }
        int bg = lerpColor(base, pressed, depth);
        // Tombol sedikit tembus pandang supaya latar Yinlin tetap terlihat di sela tombol.
        if (!accent && wallVisible()) bg = withAlpha(bg, keyAlpha);

        c.save();
        if (scale != 1f) c.scale(scale, scale, (cell.l + cell.r) / 2f, (cell.t + cell.b) / 2f);
        rf.set(cell.l, cell.t, cell.r, cell.b);
        fill.setStyle(Paint.Style.FILL);
        float r = dp(radiusDp);
        // Soft drop shadow, then the key, then a thin light edge on top: depth without blur or shaders.
        rf.offset(0f, dp(1.6f));
        fill.setColor(0x38000000);
        c.drawRoundRect(rf, r, r, fill);
        rf.offset(0f, -dp(1.6f));
        fill.setColor(bg);
        c.drawRoundRect(rf, r, r, fill);
        stroke.setStrokeWidth(dp(0.8f));
        stroke.setColor(accent ? 0x55FFFFFF : 0x1FFFFFFF);
        float in = Math.min(r, (cell.r - cell.l) / 2f);
        c.drawLine(rf.left + in * 0.8f, rf.top + dp(0.6f), rf.right - in * 0.8f, rf.top + dp(0.6f), stroke);
        if (depth > 0f) {
            fill.setColor(scaleAlpha(shown[4], depth * 0.28f));
            c.drawRoundRect(rf, r, r, fill);
        }
        if (shift && shiftState == 1) {
            stroke.setStrokeWidth(dp(2));
            stroke.setColor(shown[4]);
            c.drawRoundRect(rf, r, r, stroke);
        }
        String label = k.label;
        float size = label.length() > 1 ? 16f : 22f;
        int color = fg;
        if (act.equals("space")) { label = SPACE_LABEL; size = 12f; color = shownExt[4]; }
        if (enter && enterLabel != null) { label = enterLabel; size = 14f; }
        if (act.equals("esearch")) size = 14f;
        text.setTextSize(dp(size));
        text.setColor(color);
        if ((enter && enterLabel != null) || act.equals("esearch")) shrinkToFit(label, rf.width() - dp(6), dp(10));
        boolean emojiGlyph = emojiKey && emojiFace != null;
        if (emojiGlyph) text.setTypeface(emojiFace);
        else if (boldKeys) text.setTypeface(Typeface.DEFAULT_BOLD);
        drawCentered(c, label, rf.centerX(), rf.centerY());
        text.setTypeface(Typeface.DEFAULT);
        if (hintsEnabled && k.alts.length > 0 && !accent) {
            String h = k.alts[0];
            if (h.length() == 1 || (h.length() == 2 && Character.isSurrogate(h.charAt(0)))) {
                text.setTextSize(dp(10));
                text.setColor(shownExt[4]);
                text.setTextAlign(Paint.Align.RIGHT);
                text.getFontMetrics(fm);
                c.drawText(h, rf.right - dp(4), rf.top + dp(3) - fm.ascent, text);
                text.setTextAlign(Paint.Align.CENTER);
            }
        }
        c.restore();
    }

    /** Kecilkan ukuran teks (tidak di bawah minPx) agar muat di lebar maxW. */
    private void shrinkToFit(String s, float maxW, float minPx) {
        float size = text.getTextSize();
        while (size > minPx && text.measureText(s) > maxW) {
            size -= dp(0.5f);
            text.setTextSize(size);
        }
    }

    // ---------- strip ----------

    private int stripMode() {
        if (privateMode) return CoreKeyGeometry.MODE_PRIVATE;
        if (emojiState == CoreKeyboardController.EMOJI_SEARCH) return CoreKeyGeometry.MODE_EMOJI;
        if (toolsOpen && toolsEnabled) return CoreKeyGeometry.MODE_TOOLS;
        return CoreKeyGeometry.MODE_SUGGEST;
    }

    /** Hitung ulang item strip, teks chip yang dipotong, dan kueri; hanya saat state berubah. */
    private void ensureStrip() {
        if (!stripDirty) return;
        stripDirty = false;
        if (emojiState == CoreKeyboardController.EMOJI_PANEL) {
            stripCache = Collections.emptyList();
            chipText = new String[0];
            return;
        }
        int mode = stripMode();
        boolean emoji = mode == CoreKeyGeometry.MODE_EMOJI;
        int count = emoji ? emojiResults.size() : suggestions.size();
        stripCache = geom.stripItems(mode, count, toolsEnabled);
        String[] texts = new String[stripCache.size()];
        text.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < texts.length; i++) {
            CoreKeyGeometry.Item it = stripCache.get(i);
            if (it.type != CoreKeyGeometry.CHIP) continue;
            if (emoji) {
                texts[i] = emojiResults.get(it.index);
            } else {
                text.setTextSize(dp(16));
                texts[i] = ellipsize(chipLabel(suggestions.get(it.index)), (it.r - it.l) - dp(8));
            }
        }
        chipText = texts;
        if (emoji) {
            String q = "";
            for (int i = 0; i < stripCache.size(); i++) {
                CoreKeyGeometry.Item it = stripCache.get(i);
                if (it.type == CoreKeyGeometry.QUERY) q = fitQuery(it.r - (it.l + dp(14)) - dp(14) - dp(4));
            }
            queryShown = q;
        }
    }

    private String fitQuery(float maxW) {
        text.setTextSize(dp(14));
        String s = emojiQuery.isEmpty() ? "search emoji" : emojiQuery;
        boolean empty = emojiQuery.isEmpty();
        while (s.length() > 1 && text.measureText(s) > maxW) {
            s = empty ? s.substring(0, s.length() - 1) : s.substring(1);
        }
        return s;
    }

    private String ellipsize(String s, float maxW) {
        if (text.measureText(s) <= maxW) return s;
        int n = s.length();
        while (n > 1 && text.measureText(s, 0, n) + text.measureText("\u2026") > maxW) n--;
        return s.substring(0, n) + "\u2026";
    }

    private void drawStrip(Canvas c) {
        if (stripDirty) ensureStrip();
        if (privateMode) {
            float cx = geom.contentLeft + dp(22), cy = geom.stripHeight / 2f;
            drawShield(c, cx, cy, dp(9));
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(shown[3]);
            text.setTextSize(dp(14));
            text.getFontMetrics(fm);
            c.drawText("Private mode", cx + dp(18), cy - (fm.ascent + fm.descent) / 2f - dp(6), text);
            text.setTextSize(dp(11));
            text.setColor(shownExt[4]);
            text.getFontMetrics(fm);
            c.drawText("no suggestions \u00B7 no history \u00B7 no clipboard", cx + dp(18),
                    cy - (fm.ascent + fm.descent) / 2f + dp(9), text);
            text.setTextAlign(Paint.Align.CENTER);
            return;
        }
        boolean emoji = emojiState == CoreKeyboardController.EMOJI_SEARCH;
        float sa = frame[Native.G_SUGGEST_ALPHA];
        for (int i = 0, n = stripCache.size(); i < n; i++) {
            CoreKeyGeometry.Item it = stripCache.get(i);
            float sc = itemScale(it);
            float depth = pressDepth(sc);
            float a = (it.type == CoreKeyGeometry.CHIP && !emoji) ? sa : 1f;
            c.save();
            if (sc != 1f) c.scale(sc, sc, (it.l + it.r) / 2f, (it.t + it.b) / 2f);
            rf.set(it.l, it.t, it.r, it.b);
            fill.setStyle(Paint.Style.FILL);
            if (it.type == CoreKeyGeometry.CHIP) {
                fill.setColor(scaleAlpha(lerpColor(shown[1], shownExt[0], depth), a));
                c.drawRoundRect(rf, dp(6), dp(6), fill);
                text.setColor(scaleAlpha(shown[3], a));
                text.setTextSize(dp(emoji ? 22 : 16));
                if (emoji && emojiFace != null) text.setTypeface(emojiFace);
                drawCentered(c, chipText[i], rf.centerX(), rf.centerY());
                text.setTypeface(Typeface.DEFAULT);
            } else if (it.type == CoreKeyGeometry.TOOL) {
                fill.setColor(lerpColor(shown[1], shownExt[0], depth));
                c.drawRoundRect(rf, dp(6), dp(6), fill);
                text.setColor(shown[3]);
                text.setTextSize(dp(12));
                shrinkToFit(TOOL_LABELS[it.index], rf.width() - dp(4), dp(8));
                drawCentered(c, TOOL_LABELS[it.index], rf.centerX(), rf.centerY());
            } else if (it.type == CoreKeyGeometry.TOGGLE) {
                drawToggle(c, depth);
            } else {
                drawQuery(c, it);
            }
            c.restore();
        }
    }

    private void drawQuery(Canvas c, CoreKeyGeometry.Item it) {
        fill.setColor(shown[1]);
        c.drawRoundRect(rf, dp(6), dp(6), fill);
        float cx = rf.left + dp(14), cy = rf.centerY(), r = dp(5);
        stroke.setStrokeWidth(dp(2));
        stroke.setColor(shown[3]);
        c.drawCircle(cx, cy - dp(1), r, stroke);
        c.drawLine(cx + r * 0.7f, cy - dp(1) + r * 0.7f, cx + r * 1.8f, cy + r * 1.5f, stroke);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(dp(14));
        text.setColor(emojiQuery.isEmpty() ? shownExt[4] : shown[3]);
        text.getFontMetrics(fm);
        c.drawText(queryShown, cx + dp(14), rf.centerY() - (fm.ascent + fm.descent) / 2f, text);
        text.setTextAlign(Paint.Align.CENTER);
    }

    private void drawToggle(Canvas c, float depth) {
        if (depth > 0f) {
            fill.setColor(lerpColor(shown[0], shownExt[0], depth));
            c.drawRoundRect(rf, dp(6), dp(6), fill);
        }
        float cx = rf.centerX(), cy = rf.centerY();
        if (toolsOpen) {
            stroke.setStrokeWidth(dp(2));
            stroke.setColor(shown[3]);
            float s = dp(6);
            c.drawLine(cx - s, cy - s, cx + s, cy + s, stroke);
            c.drawLine(cx - s, cy + s, cx + s, cy - s, stroke);
        } else {
            fill.setColor(shown[3]);
            for (int i = -1; i <= 1; i++) c.drawCircle(cx + i * dp(7), cy, dp(2), fill);
        }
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
        fill.setColor(shown[4]);
        c.drawPath(path, fill);
    }

    // ---------- panel emoji ----------

    private void drawPanel(Canvas c) {
        float e = frame[Native.G_EMOJI];
        if (e <= 0.001f) return;
        float dy = (1f - e) * dp(28); // naik dari bawah; hanya transform dan alpha
        c.save();
        c.clipRect(geom.contentLeft, 0f, geom.contentLeft + geom.contentWidth, geom.panelB);
        c.translate(0f, dy);

        // Tab kategori di area strip.
        float tw = geom.contentWidth / Native.EMOJI_TABS;
        text.setTextSize(dp(20));
        if (emojiFace != null) text.setTypeface(emojiFace);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(scaleAlpha(shown[4], e * 0.20f));
        rf.set(geom.contentLeft + tab * tw + dp(2), dp(5), geom.contentLeft + (tab + 1) * tw - dp(2),
                geom.stripHeight - dp(5));
        c.drawRoundRect(rf, dp(12), dp(12), fill);
        for (int i = 0; i < Native.EMOJI_TABS; i++) {
            float cx = geom.contentLeft + (i + 0.5f) * tw;
            float cy = geom.stripHeight / 2f;
            text.setColor(scaleAlpha(0xFFFFFFFF, e * (i == tab ? 1f : 0.55f)));
            drawCentered(c, TAB_GLYPH[i], cx, cy);
        }
        float ux = geom.contentLeft + (tab + 0.5f) * tw;
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(scaleAlpha(shown[4], e));
        rf.set(ux - tw * 0.28f, geom.stripHeight - dp(3), ux + tw * 0.28f, geom.stripHeight - dp(1));
        c.drawRoundRect(rf, dp(1), dp(1), fill);
        // Benang tipis di bawah tab: sentuhan Yinlin yang murah.
        stroke.setStrokeWidth(dp(0.8f));
        stroke.setColor(scaleAlpha(SPARK, e * 0.35f));
        c.drawLine(geom.panelL, geom.stripHeight, geom.panelR, geom.stripHeight, stroke);

        // Grid emoji, hanya baris yang terlihat.
        String[] items = curItems();
        float cs = geom.emojiCell;
        float ch = geom.emojiCellH;
        int cols = geom.emojiCols;
        if (items.length > 0 && cs > 0f && ch > 0f) {
            c.save();
            c.clipRect(geom.panelL, geom.panelT, geom.panelR, geom.panelB);
            int first = Math.max(0, (int) Math.floor(scrollY / ch));
            int last = Math.min(geom.emojiRows(items.length) - 1,
                    (int) Math.floor((scrollY + (geom.panelB - geom.panelT)) / ch));
            text.setTextSize(Math.min(cs, ch) * 0.64f);
            text.setColor(scaleAlpha(0xFFFFFFFF, e));
            if (emojiFace != null) text.setTypeface(emojiFace);
            for (int r = first; r <= last; r++) {
                for (int col = 0; col < cols; col++) {
                    int idx = r * cols + col;
                    if (idx >= items.length) break;
                    float cx = geom.panelL + (col + 0.5f) * cs;
                    float cy = geom.panelT + (r + 0.5f) * ch - scrollY;
                    float sc = emojiScale(idx);
                    if (sc != 1f) {
                        c.save();
                        c.scale(sc, sc, cx, cy);
                        drawCentered(c, items[idx], cx, cy);
                        c.restore();
                    } else {
                        drawCentered(c, items[idx], cx, cy);
                    }
                }
            }
            // Penunjuk geser tipis di sisi kanan.
            float max = geom.emojiMaxScroll(items.length);
            if (max > 0f) {
                float h = geom.panelB - geom.panelT;
                float bar = Math.max(dp(18), h * h / (h + max));
                float top = geom.panelT + (h - bar) * (scrollY / max);
                fill.setColor(scaleAlpha(SPARK, e * 0.45f));
                rf.set(geom.panelR - dp(2.5f), top, geom.panelR - dp(0.5f), top + bar);
                c.drawRoundRect(rf, dp(1), dp(1), fill);
            }
            c.restore();
        }
        c.restore();
        text.setTypeface(Typeface.DEFAULT);
    }

    private static String chipLabel(String s) {
        return !s.isEmpty() && s.charAt(0) == CoreKeyboardController.CLIP_MARK ? "Paste: " + s.substring(1) : s;
    }

    private static boolean isLetterKey(CoreKeyGeometry.Cell cell) {
        String a = cell.key.action;
        return a.length() == 3 && a.startsWith("c:") && Character.isLetter(a.charAt(2));
    }

    // ---------- swipe typing ----------

    private void addTrail(float x, float y) {
        if (trailLen == MAX_TRAIL) {
            // Keep the shape: drop every second point.
            for (int i = 0; i < MAX_TRAIL / 2; i++) {
                trailX[i] = trailX[i * 2];
                trailY[i] = trailY[i * 2];
            }
            trailLen = MAX_TRAIL / 2;
        }
        trailX[trailLen] = x;
        trailY[trailLen] = y;
        trailLen++;
    }

    private void drawTrail(Canvas c) {
        if (trailLen < 2) return;
        trail.rewind();
        int from = Math.max(0, trailLen - 40);
        trail.moveTo(trailX[from], trailY[from]);
        for (int i = from + 1; i < trailLen; i++) trail.lineTo(trailX[i], trailY[i]);
        stroke.setStrokeWidth(dp(9));
        stroke.setColor(scaleAlpha(shown[4], 0.28f));
        c.drawPath(trail, stroke);
        stroke.setStrokeWidth(dp(3));
        stroke.setColor(shown[4]);
        c.drawPath(trail, stroke);
    }

    private void finishSwipe() {
        StringBuilder keys = new StringBuilder();
        float width = 0f;
        for (CoreKeyGeometry.Cell cell : geom.cells) {
            if (!isLetterKey(cell)) continue;
            if (width == 0f) width = cell.r - cell.l;
            keys.append(cell.key.action.charAt(2)).append(',').append((int) ((cell.l + cell.r) / 2f)).append(',')
                    .append((int) ((cell.t + cell.b) / 2f)).append(';');
        }
        StringBuilder path = new StringBuilder();
        for (int i = 0; i < trailLen; i++) {
            path.append((int) trailX[i]).append(',').append((int) trailY[i]).append(';');
        }
        trailLen = 0;
        if (listener != null) listener.onSwipeWord(keys.toString(), width, path.toString());
    }

    // ---------- accessibility (see KeyboardAccess) ----------

    @Override public android.view.accessibility.AccessibilityNodeProvider getAccessibilityNodeProvider() {
        return access.provider();
    }

    @Override public boolean dispatchHoverEvent(MotionEvent event) {
        return access.hover(event) || super.dispatchHoverEvent(event);
    }

    CoreKeyGeometry geometry() { return geom; }

    /** Strip items currently shown, with what a screen reader should say for each. */
    List<CoreKeyGeometry.Item> stripShown() {
        ensureStrip();
        return stripCache;
    }

    String describeStrip(CoreKeyGeometry.Item it) {
        if (it.type == CoreKeyGeometry.TOGGLE) return toolsOpen ? "Close tools" : "Text tools";
        if (it.type == CoreKeyGeometry.TOOL) return TOOL_LABELS[it.index];
        List<String> src = emojiState == CoreKeyboardController.EMOJI_SEARCH ? emojiResults : suggestions;
        if (it.type == CoreKeyGeometry.CHIP && it.index < src.size()) return chipLabel(src.get(it.index));
        return "Search emoji";
    }

    String describeKey(CoreKeyGeometry.Cell cell) {
        String a = cell.key.action;
        if (a.equals("space")) return "Space";
        if (a.equals("bksp")) return "Delete";
        if (a.equals("shift")) return shiftState == 2 ? "Caps lock on" : (shiftState == 1 ? "Shift on" : "Shift");
        if (a.equals("enter")) return enterLabel != null ? enterLabel : "Enter";
        if (a.equals("sym")) return "Symbols";
        if (a.equals("abc")) return "Letters";
        if (a.equals("emoji")) return "Emoji";
        if (a.equals("esearch")) return "Search emoji";
        String l = cell.key.label;
        if (l.equals(".")) return "Period";
        if (l.equals(",")) return "Comma";
        return l;
    }

    /** Visible emoji of the open panel as {index, left, top, right, bottom}. */
    List<int[]> emojiShown() {
        List<int[]> out = new ArrayList<>();
        if (emojiState != CoreKeyboardController.EMOJI_PANEL || !geom.emojiPanel) return out;
        String[] items = curItems();
        float cs = geom.emojiCell;
        for (int i = 0; i < items.length; i++) {
            float l = geom.panelL + (i % geom.emojiCols) * cs, t = geom.panelT + (i / geom.emojiCols) * geom.emojiCellH - scrollY;
            if (t + geom.emojiCellH > geom.panelT && t < geom.panelB) {
                out.add(new int[]{i, (int) l, (int) t, (int) (l + cs), (int) (t + geom.emojiCellH)});
            }
        }
        return out;
    }

    String emojiAtIndex(int i) {
        String[] items = curItems();
        return i >= 0 && i < items.length ? items[i] : "";
    }

    boolean emojiPanelOpen() { return emojiState == CoreKeyboardController.EMOJI_PANEL; }

    int currentTab() { return tab; }

    void accessTab(int t) { setTab(t); }

    void accessKey(CoreKeyGeometry.Cell cell) {
        haptic();
        fire(cell.key.action);
    }

    void accessEmoji(int i) {
        String e = emojiAtIndex(i);
        if (!e.isEmpty() && listener != null) listener.onEmoji(e);
    }

    void accessStrip(CoreKeyGeometry.Item it) {
        if (it.type == CoreKeyGeometry.TOGGLE) {
            toolsOpen = !toolsOpen;
            stripDirty = true;
            ensureStrip();
        } else if (listener != null && it.type == CoreKeyGeometry.TOOL) {
            listener.onTool(it.index);
        } else if (listener != null && it.type == CoreKeyGeometry.CHIP) {
            List<String> src = emojiState == CoreKeyboardController.EMOJI_SEARCH ? emojiResults : suggestions;
            if (it.index < src.size()) listener.onSuggestion(src.get(it.index));
        }
        invalidate();
    }

    private void applyFling(float dy) {
        float max = geom.emojiMaxScroll(curItems().length);
        float ns = scrollY + dy;
        if (ns <= 0f || ns >= max) {
            ns = ns <= 0f ? 0f : max;
            Native.motionFlingStop();
        }
        scrollY = ns;
    }

    private void setTab(int t) {
        if (t < 0 || t >= Native.EMOJI_TABS || t == tab) return;
        tab = t;
        scrollY = 0f;
        Native.motionFlingStop();
        invalidate();
    }

    // ---------- percikan dan popup ----------

    /** Riak dan kilat tipis dari titik sentuh. Angkanya dari Rust; di sini hanya digambar. */
    private void drawSparks(Canvas c) {
        for (int s = 0; s < Native.SLOTS; s++) {
            int b = Native.GLOBAL + s * Native.PER_SLOT;
            if (frame[b + Native.S_LIVE] <= 0f) continue;
            float ra = frame[b + Native.S_RIPPLE_A];
            if (ra > 0.01f) {
                stroke.setStrokeWidth(dp(1.2f));
                stroke.setColor(scaleAlpha(SPARK, ra * 0.8f));
                c.drawCircle(slotX[s], slotY[s], frame[b + Native.S_RIPPLE_R] * dp(34), stroke);
            }
            float ba = frame[b + Native.S_BOLT_A];
            if (ba > 0.01f) {
                float len = dp(15);
                c.save();
                c.translate(slotX[s], slotY[s]);
                c.rotate((float) Math.toDegrees(frame[b + Native.S_BOLT_ANGLE]));
                c.scale(len, len);
                stroke.setStrokeWidth(dp(2.6f) / len);
                stroke.setColor(scaleAlpha(SPARK, ba * 0.55f));
                c.drawPath(bolt, stroke);
                stroke.setStrokeWidth(dp(1f) / len);
                stroke.setColor(scaleAlpha(SPARK_CORE, ba));
                c.drawPath(bolt, stroke);
                c.restore();
            }
        }
    }

    private void drawPopup(Canvas c) {
        float a = frame[Native.G_POPUP_ALPHA];
        if (a <= 0.01f || popupCell == null || popupAlts == null) return;
        float l = popupBox[0], t = popupBox[1], r = popupBox[2], b = popupBox[3], iw = popupBox[4];
        c.save();
        c.scale(frame[Native.G_POPUP_SCALE], frame[Native.G_POPUP_SCALE], (l + r) / 2f, b);
        // Benang boneka dari tombol ke pilihan yang dipilih.
        float selX = l + (popupSel + 0.5f) * iw;
        stroke.setStrokeWidth(dp(1f));
        stroke.setColor(scaleAlpha(SPARK, a * 0.85f));
        c.drawLine(selX, b, (popupCell.l + popupCell.r) / 2f, popupCell.t, stroke);

        rf.set(l, t, r, b);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(scaleAlpha(shown[1], a));
        c.drawRoundRect(rf, dp(8), dp(8), fill);
        stroke.setStrokeWidth(dp(1f));
        stroke.setColor(scaleAlpha(SPARK, a * 0.7f));
        c.drawRoundRect(rf, dp(8), dp(8), stroke);
        for (int i = 0; i < popupAlts.length; i++) {
            float il = l + i * iw;
            boolean sel = i == popupSel;
            if (sel) {
                rf.set(il + dp(2), t + dp(2), il + iw - dp(2), b - dp(2));
                fill.setColor(scaleAlpha(shown[4], a));
                c.drawRoundRect(rf, dp(6), dp(6), fill);
            }
            text.setTextSize(dp(popupAlts[i].length() > 2 ? 16 : 22));
            text.setColor(scaleAlpha(sel ? shownExt[2] : shown[3], a));
            if (emojiFace != null && popupAlts[i].length() > 0 && Character.isSurrogate(popupAlts[i].charAt(0))) {
                text.setTypeface(emojiFace);
            }
            drawCentered(c, popupAlts[i], il + iw / 2f, (t + b) / 2f);
            text.setTypeface(Typeface.DEFAULT);
        }
        c.restore();
    }

    private void openPopup(Press p) {
        if (p.popup || p.cell == null) return;
        String[] alts = p.cell.key.alts;
        if (alts.length == 0) return;
        p.popup = true;
        p.waitingTap = false;
        popupCell = p.cell;
        popupAlts = alts;
        float minW = 0f;
        text.setTextSize(dp(16));
        for (int i = 0; i < alts.length; i++) {
            if (alts[i].length() > 2) minW = Math.max(minW, text.measureText(alts[i]) + dp(16));
        }
        geom.popupBox(popupCell, alts.length, minW, popupBox);
        popupSel = CoreKeyGeometry.popupIndexAt(p.lastX, popupBox[0], popupBox[4], alts.length);
        popupOpen = true;
        Native.motionPopup(true, SystemClock.uptimeMillis());
        tick();
        kick();
    }

    private void closePopup() {
        if (!popupOpen) return;
        popupOpen = false;
        Native.motionPopup(false, SystemClock.uptimeMillis());
        kick();
    }

    /** Tutup tanpa animasi (layout berganti, view lepas). */
    private void closePopupNow() {
        if (popupOpen) {
            popupOpen = false;
            Native.motionPopup(false, SystemClock.uptimeMillis());
        }
        popupCell = null;
        popupAlts = null;
    }

    // ---------- latar Yinlin ----------

    private void ensureWallpaper() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || wallBuilding || wallFailed) return;
        int strip = Math.round(geom.stripHeight);
        if (wall != null && !wall.isRecycled() && wall.getWidth() == w && wall.getHeight() == h) return;
        long stamp = artPath == null ? 0 : new File(artPath).lastModified();
        String key = artRes + "|" + artPath + "|" + stamp + "|" + w + "x" + h + "|" + strip + "|" + dimAlpha;
        Bitmap cached = wallCache;
        if (cached != null && !cached.isRecycled() && cacheKey.equals(key)) {
            wall = cached;
            retargetWall();
            return;
        }
        wallBuilding = true;
        final int token = ++wallToken;
        new Thread(new WallJob(this, getResources(), artRes, artPath, dimAlpha, key, w, h, strip, density, token),
                "yk-wall").start();
    }

    private void onWallBuilt(Bitmap b, String key, int token) {
        if (token != wallToken) return;
        wallBuilding = false;
        if (b == null) {
            wallFailed = true;
            return;
        }
        // Not recycled: another view (the preview) may still be drawing the old one.
        wallCache = b;
        cacheKey = key;
        wall = b;
        retargetWall();
        invalidate();
    }

    /** Membuat latar di thread terpisah: dekode dengan inSampleSize, potong, gelapkan, scrim strip. */
    private static final class WallJob implements Runnable {
        private final CoreKeyboardView view;
        private final Resources res;
        private final int resId, dim, w, h, strip, token;
        private final float density;
        private final String path, key;

        WallJob(CoreKeyboardView view, Resources res, int resId, String path, int dim, String key, int w, int h,
                int strip, float density, int token) {
            this.view = view; this.res = res; this.resId = resId; this.path = path; this.dim = dim; this.key = key;
            this.w = w; this.h = h; this.strip = strip; this.density = density; this.token = token;
        }

        @Override public void run() {
            Bitmap out = null;
            try {
                out = build();
            } catch (Throwable ignored) {
            }
            final Bitmap result = out;
            view.handler.post(new Runnable() {
                @Override public void run() { view.onWallBuilt(result, key, token); }
            });
        }

        private Bitmap build() {
            Bitmap art = decodeArt();
            Bitmap out;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            if (art != null) {
                out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
                Canvas c = new Canvas(out);
                drawArt(c, art, p);
                art.recycle();
            } else {
                out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                drawProcedural(new Canvas(out), p);
            }
            // Scrim strip dipanggang di sini: huruf di strip tetap terbaca di atas gambar apa pun.
            Canvas c = new Canvas(out);
            int scrim = (STRIP_SCRIM_ALPHA << 24) | WALL_OVERLAY;
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(scrim);
            c.drawRect(0, 0, w, strip, p);
            float fade = 16f * density;
            p.setShader(new LinearGradient(0, strip, 0, strip + fade, scrim, WALL_OVERLAY, Shader.TileMode.CLAMP));
            c.drawRect(0, strip, w, strip + fade, p);
            p.setShader(null);
            return out;
        }

        /** Dekode hanya sebesar yang dibutuhkan: inSampleSize pangkat dua terbesar yang masih >= ukuran target. */
        private Bitmap decodeArt() {
            if (resId == 0 && path == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            if (path != null) BitmapFactory.decodeFile(path, o);
            else BitmapFactory.decodeResource(res, resId, o);
            int iw = o.outWidth, ih = o.outHeight;
            if (iw <= 0 || ih <= 0) return null;
            int k = 1;
            while (iw / (k * 2) >= w && ih / (k * 2) >= h) k *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = k;
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            return path != null ? BitmapFactory.decodeFile(path, o) : BitmapFactory.decodeResource(res, resId, o);
        }

        /** Gambar Yinlin dipotong selebar papan, fokus di wajah dan badan atas. */
        private void drawArt(Canvas c, Bitmap art, Paint p) {
            int iw = art.getWidth(), ih = art.getHeight();
            float scale = Math.max(w / (float) iw, h / (float) ih);
            int sw = Math.min(iw, Math.round(w / scale));
            int sh = Math.min(ih, Math.round(h / scale));
            int sx = (iw - sw) / 2;
            int sy = Math.round(ih * 0.28f - sh / 2f);
            sy = Math.max(0, Math.min(ih - sh, sy));
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            c.drawBitmap(art, new Rect(sx, sy, sx + sw, sy + sh), new Rect(0, 0, w, h), p);
            // Lapisan gelap supaya huruf tombol tetap terbaca di atas gambar.
            p.setColor((dim << 24) | WALL_OVERLAY);
            c.drawRect(0, 0, w, h, p);
            p.setShader(new LinearGradient(0, h * 0.42f, 0, h,
                    0x200A0512, 0xB80A0512, Shader.TileMode.CLAMP));
            c.drawRect(0, h * 0.42f, w, h, p);
            p.setShader(null);
        }

        /** Latar tanpa gambar: ungu malam, benang boneka, dan kilat. */
        private void drawProcedural(Canvas c, Paint fill) {
            Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            Path path = new Path();
            float cx = w / 2f;

            fill.setStyle(Paint.Style.FILL);
            fill.setShader(new LinearGradient(0, 0, 0, h, 0xFF1E0C33, 0xFF07030D, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, fill);

            fill.setShader(new RadialGradient(w * 0.78f, h * 0.20f, w * 0.58f,
                    new int[]{0x44A855FF, 0x00A855FF}, null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, fill);

            fill.setShader(new RadialGradient(w * 0.80f, h * 0.18f, w * 0.20f,
                    new int[]{0x2EE8C15A, 0x00E8C15A}, null, Shader.TileMode.CLAMP));
            c.drawCircle(w * 0.80f, h * 0.18f, w * 0.20f, fill);
            fill.setShader(null);

            stroke.setStrokeWidth(density * 1.2f);
            stroke.setColor(0x66E8C15A);
            float barY = h * 0.10f, barW = w * 0.10f;
            c.drawLine(cx - barW, barY - barW, cx + barW, barY + barW, stroke);
            c.drawLine(cx - barW, barY + barW, cx + barW, barY - barW, stroke);

            stroke.setStrokeWidth(density * 0.9f);
            for (int i = 0; i < 6; i++) {
                float sx = cx + (i - 2.5f) * barW * 0.55f;
                float ex = w * (0.10f + i * 0.16f);
                float ey = h * (0.80f + (i % 3) * 0.04f);
                path.reset();
                path.moveTo(sx, barY);
                path.quadTo((sx + ex) / 2f + density * 12, h * 0.46f, ex, ey);
                stroke.setColor(0x30D9C6FF);
                c.drawPath(path, stroke);
                fill.setColor(0x88E8C15A);
                c.drawCircle(ex, ey, density * 1.6f, fill);
            }

            float[] b = {0.88f, 0.02f, 0.79f, 0.22f, 0.86f, 0.24f, 0.74f, 0.48f, 0.81f, 0.50f, 0.70f, 0.72f};
            path.reset();
            path.moveTo(w * b[0], h * b[1]);
            for (int i = 2; i < b.length; i += 2) path.lineTo(w * b[i], h * b[i + 1]);
            stroke.setColor(0x33B37CFF);
            stroke.setStrokeWidth(density * 5);
            c.drawPath(path, stroke);
            stroke.setColor(0xB3E3CCFF);
            stroke.setStrokeWidth(density * 1.4f);
            c.drawPath(path, stroke);

            for (int i = 0; i < 26; i++) {
                float x = ((i * 73 + 17) % 101) / 101f * w;
                float y = ((i * 37 + 11) % 97) / 97f * h;
                fill.setColor((i % 4 == 0) ? 0x33E8C15A : 0x2ED9C6FF);
                c.drawCircle(x, y, density * (i % 3 == 0 ? 1.4f : 0.8f), fill);
            }

            fill.setShader(new LinearGradient(0, h * 0.55f, 0, h,
                    0x0007030D, 0xCC07030D, Shader.TileMode.CLAMP));
            c.drawRect(0, h * 0.55f, w, h, fill);
            fill.setShader(null);
        }
    }

    // ---------- sentuhan ----------

    @Override public boolean onTouchEvent(MotionEvent ev) {
        int a = ev.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
            down(ev, ev.getActionIndex());
        } else if (a == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < ev.getPointerCount(); i++) move(ev, i);
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP) {
            up(ev, ev.getActionIndex());
        } else if (a == MotionEvent.ACTION_CANCEL) {
            cancelAll();
        }
        return true;
    }

    /** Getar singkat penanda popup terbuka. */
    private void tick() {
        if (!hapticEnabled || vib == null || !vib.hasVibrator()) return;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                vib.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vib.vibrate(12);
            }
        } catch (Throwable ignored) {
        }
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

    private void fire(String action) {
        if (listener != null) listener.onKey(action);
    }

    /** Tombol dengan pilihan tekan-lama yang belum jalan harus jalan dulu, supaya urutan ketikan terjaga. */
    private void flushPendingTaps() {
        for (int i = 0; i < presses.size(); i++) {
            Press q = presses.valueAt(i);
            if (q.waitingTap && !q.popup && q.cell != null) {
                q.waitingTap = false;
                if (q.longPress != null) handler.removeCallbacks(q.longPress);
                fire(q.cell.key.action);
            }
        }
    }

    private void down(MotionEvent ev, int i) {
        int id = ev.getPointerId(i);
        float x = ev.getX(i), y = ev.getY(i);
        Press old = presses.get(id);
        if (old != null) endPress(old);
        flushPendingTaps();
        final Press p = new Press();
        p.id = id;
        p.slot = Math.min(id, Native.SLOTS - 1);
        p.startX = x; p.startY = y; p.lastX = x; p.lastY = y;
        if (ensurePanelHit(p, ev, x, y)) {
            presses.put(id, p);
            return;
        }
        if (y < geom.stripHeight) {
            if (stripDirty) ensureStrip();
            for (int k = 0, n = stripCache.size(); k < n; k++) {
                CoreKeyGeometry.Item it = stripCache.get(k);
                if (it.type != CoreKeyGeometry.QUERY && it.contains(x, y)) { p.item = it; break; }
            }
            if (p.item == null) return;
            haptic();
        } else {
            p.cell = geom.hit(x, y);
            if (p.cell == null) return;
            haptic();
            String act = p.cell.key.action;
            boolean hold = popupEnabled && p.cell.key.alts.length > 0;
            // With swipe typing a letter is typed when the finger lifts, so a swipe can start on it.
            if (hold || (swipeEnabled && isLetterKey(p.cell) && emojiState == CoreKeyboardController.EMOJI_OFF)) {
                // Ketuk singkat = karakter utama (saat jari diangkat); tahan = popup pilihan.
                p.waitingTap = true;
                if (hold) {
                    p.longPress = new Runnable() {
                        @Override public void run() { openPopup(p); }
                    };
                    handler.postDelayed(p.longPress, longPressMs);
                }
            } else if (!act.equals("space")) {
                fire(act);
                // Di mode cari, bksp mengedit kueri; tahan tombol tidak boleh menghapus teks editor.
                if (act.equals("bksp") && emojiState != CoreKeyboardController.EMOJI_SEARCH) startRepeat(p);
            }
        }
        presses.put(id, p);
        pressVisual(p, x, y);
        invalidate();
    }

    /** Sentuhan di tab atau grid panel emoji. True bila sentuhan ini milik panel. */
    private boolean ensurePanelHit(Press p, MotionEvent ev, float x, float y) {
        if (emojiState != CoreKeyboardController.EMOJI_PANEL || !geom.emojiPanel || y >= geom.panelB) return false;
        if (y < geom.stripHeight) {
            p.tab = geom.tabAt(x, y, Native.EMOJI_TABS);
            if (p.tab >= 0) haptic();
            return true;
        }
        p.grid = true;
        Native.motionFlingStop();
        p.vt = VelocityTracker.obtain();
        p.vt.addMovement(ev);
        p.emojiIdx = geom.emojiAt(x, y, scrollY, curItems().length);
        if (p.emojiIdx >= 0) pressVisual(p, x, y);
        return true;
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

    private void move(MotionEvent ev, int i) {
        Press p = presses.get(ev.getPointerId(i));
        if (p == null) return;
        float x = ev.getX(i), y = ev.getY(i);
        if (p.grid) {
            moveGrid(p, ev, x, y);
            return;
        }
        if (p.popup) {
            int sel = CoreKeyGeometry.popupIndexAt(x, popupBox[0], popupBox[4], popupAlts.length);
            if (sel != popupSel) {
                popupSel = sel;
                invalidate();
            }
            p.lastX = x;
            return;
        }
        if (p.cell == null) return;
        if (swipeEnabled && !p.gesture && p.waitingTap && presses.size() == 1 && !privateMode
                && emojiState == CoreKeyboardController.EMOJI_OFF && isLetterKey(p.cell)) {
            float keyW = p.cell.r - p.cell.l;
            float dx = x - p.startX, dy = y - p.startY;
            CoreKeyGeometry.Cell over = geom.hit(x, y);
            if (dx * dx + dy * dy > keyW * keyW && over != null && over != p.cell && isLetterKey(over)) {
                p.gesture = true;
                p.waitingTap = false;
                if (p.longPress != null) handler.removeCallbacks(p.longPress);
                releaseVisual(p);
                trailLen = 0;
                addTrail(p.startX, p.startY);
            }
        }
        if (p.gesture) {
            for (int h = 0; h < ev.getHistorySize(); h++) addTrail(ev.getHistoricalX(i, h), ev.getHistoricalY(i, h));
            addTrail(x, y);
            invalidate();
            return;
        }
        if (p.waitingTap && (Math.abs(x - p.startX) > dp(24) || Math.abs(y - p.startY) > dp(24))) {
            // Jari menjauh dari tombol: batal popup; tetap mengetik karakter utama saat diangkat.
            if (p.longPress != null) handler.removeCallbacks(p.longPress);
        }
        float prevX = p.lastX;
        p.lastX = x;
        if (!p.cell.key.action.equals("space")) return;
        if (!p.swiping && Math.abs(x - p.startX) > dp(16)) {
            p.swiping = true;
            Native.swipeBegin(dp(12));
            return;
        }
        if (p.swiping) {
            int n = Native.swipeFeed(x - prevX);
            if (n != 0 && listener != null && emojiState != CoreKeyboardController.EMOJI_SEARCH) listener.onSpaceSwipe(n);
        }
    }

    private void moveGrid(Press p, MotionEvent ev, float x, float y) {
        if (p.vt != null) p.vt.addMovement(ev);
        float dx = x - p.startX, dy = y - p.startY;
        if (!p.dragging && !p.tabSwipe) {
            if (Math.abs(dy) > touchSlop && Math.abs(dy) >= Math.abs(dx)) {
                p.dragging = true;
                releaseVisual(p); // sudah bukan ketukan
            } else if (Math.abs(dx) > touchSlop * 2 && Math.abs(dx) > Math.abs(dy)) {
                p.tabSwipe = true;
                releaseVisual(p);
            }
        }
        if (p.dragging) {
            float max = geom.emojiMaxScroll(curItems().length);
            float ns = scrollY - (y - p.lastY);
            scrollY = ns < 0f ? 0f : (ns > max ? max : ns);
            invalidate();
        }
        p.lastY = y;
    }

    private void up(MotionEvent ev, int i) {
        int id = ev.getPointerId(i);
        Press p = presses.get(id);
        if (p == null) return;
        float x = ev.getX(i), y = ev.getY(i);
        presses.remove(id);
        if (p.grid || p.tab >= 0) {
            upPanel(p, ev, x, y);
            return;
        }
        endTimers(p);
        releaseVisual(p);
        if (p.gesture) {
            addTrail(x, y);
            finishSwipe();
        } else if (p.popup) {
            if (popupAlts != null && popupSel >= 0 && popupSel < popupAlts.length) {
                fire(Native.Key.altAction(popupAlts[popupSel]));
            }
            closePopup();
        } else if (p.cell != null && p.cell.key.action.equals("space")) {
            if (!p.swiping) fire("space");
        } else if (p.cell != null && p.waitingTap) {
            fire(p.cell.key.action);
        } else if (p.item != null && p.item.contains(x, y)) {
            if (p.item.type == CoreKeyGeometry.TOGGLE) {
                toolsOpen = !toolsOpen;
                stripDirty = true;
                ensureStrip();
            } else if (listener != null) {
                if (p.item.type == CoreKeyGeometry.CHIP) {
                    List<String> src = emojiState == CoreKeyboardController.EMOJI_SEARCH ? emojiResults : suggestions;
                    if (p.item.index < src.size()) listener.onSuggestion(src.get(p.item.index));
                } else if (p.item.type == CoreKeyGeometry.TOOL) {
                    listener.onTool(p.item.index);
                }
            }
        }
        invalidate();
    }

    private void upPanel(Press p, MotionEvent ev, float x, float y) {
        if (p.vt != null) {
            p.vt.addMovement(ev);
            if (p.dragging) {
                p.vt.computeCurrentVelocity(1000);
                // Jari ke atas (vy negatif) menggerakkan isi ke atas; Rust: positif = isi naik.
                Native.motionFling(-p.vt.getYVelocity(p.id), SystemClock.uptimeMillis());
                kick();
            }
            p.vt.recycle();
            p.vt = null;
        }
        if (p.tab >= 0) {
            if (geom.tabAt(x, y, Native.EMOJI_TABS) == p.tab) setTab(p.tab);
        } else if (p.tabSwipe) {
            float dx = x - p.startX;
            if (Math.abs(dx) > dp(48)) setTab(tab + (dx < 0 ? 1 : -1));
        } else if (!p.dragging) {
            releaseVisual(p);
            String[] items = curItems();
            if (p.emojiIdx >= 0 && p.emojiIdx < items.length && listener != null
                    && geom.emojiAt(x, y, scrollY, items.length) == p.emojiIdx) {
                haptic();
                listener.onEmoji(items[p.emojiIdx]);
            }
        }
        invalidate();
    }

    private void endTimers(Press p) {
        if (p.repeat != null) handler.removeCallbacks(p.repeat);
        if (p.longPress != null) handler.removeCallbacks(p.longPress);
    }

    private void endPress(Press p) {
        endTimers(p);
        if (p.vt != null) { p.vt.recycle(); p.vt = null; }
        releaseVisual(p);
        if (p.popup) closePopup();
        presses.remove(p.id);
    }

    private void cancelAll() {
        for (int i = 0; i < presses.size(); i++) {
            Press p = presses.valueAt(i);
            endTimers(p);
            if (p.vt != null) { p.vt.recycle(); p.vt = null; }
            releaseVisual(p);
        }
        presses.clear();
        trailLen = 0;
        closePopup();
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refreshMotionSetting();
        kick();
    }

    @Override protected void onDetachedFromWindow() {
        cancelAll();
        wallToken++;
        wallBuilding = false;
        if (tone != null) {
            tone.release();
            tone = null;
        }
        super.onDetachedFromWindow();
    }
}
