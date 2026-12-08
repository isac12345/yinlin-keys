package com.yinlin.keys;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** View keyboard digambar manual (Canvas): warna rata, tanpa gradasi, tanpa dependensi tambahan. */
public class KeyboardView extends View implements KeyboardController.Ui {

    private static final long REPEAT_DELAY_MS = 400;
    private static final long REPEAT_INTERVAL_MS = 50;

    private Native.LayoutSpec layout;
    private int[] palette = Native.palette(0);
    private boolean privateMode;
    private boolean toolsEnabled = true;
    private int shiftState;
    private List<String> suggestions = Collections.emptyList();
    private KeyboardListener listener;

    private KeyGeometry geom = KeyGeometry.compute(null, 0, 1f);
    private float density = 1f;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SparseArray<Press> presses = new SparseArray<>();

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Path path = new Path();

    private static final class Press {
        KeyGeometry.Cell cell;
        KeyGeometry.Item item;
        float startX, lastX;
        boolean swiping;
        Runnable repeat;
    }

    public KeyboardView(Context c) { super(c); init(); }
    public KeyboardView(Context c, AttributeSet a) { super(c, a); init(); }

    private void init() {
        density = getResources().getDisplayMetrics().density;
        text.setTextAlign(Paint.Align.CENTER);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        setHapticFeedbackEnabled(true);
    }

    public void setListener(KeyboardListener l) { listener = l; }

    // ---------- KeyboardController.Ui ----------

    @Override public void setLayout(Native.LayoutSpec spec) {
        boolean heightChanged = layout == null || spec == null || layout.keyHeightDp != spec.keyHeightDp
                || layout.rows.size() != spec.rows.size();
        layout = spec;
        geom = KeyGeometry.compute(layout, getWidth(), density);
        if (heightChanged) requestLayout();
        invalidate();
    }

    @Override public void setPalette(int[] p) {
        if (p != null && p.length == 5) { palette = p; invalidate(); }
    }

    @Override public void setPrivate(boolean p) { privateMode = p; invalidate(); }

    @Override public void setShiftState(int s) { shiftState = s; invalidate(); }

    @Override public void setSuggestions(List<String> w) {
        suggestions = w == null ? Collections.<String>emptyList() : w;
        invalidate();
    }

    @Override public void setToolsEnabled(boolean e) { toolsEnabled = e; invalidate(); }

    // ---------- ukuran ----------

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        geom = KeyGeometry.compute(layout, w, density);
        setMeasuredDimension(w, (int) Math.ceil(geom.totalHeight));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        geom = KeyGeometry.compute(layout, w, density);
    }

    // ---------- gambar ----------

    private static double lum(int argb) {
        double r = chan((argb >> 16) & 0xFF), g = chan((argb >> 8) & 0xFF), b = chan(argb & 0xFF);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double chan(int c) {
        double v = c / 255.0;
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /** Hitam atau putih, mana yang lebih kontras terhadap latar. */
    private static int onColor(int bg) {
        double l = lum(bg);
        double cw = 1.05 / (l + 0.05), cb = (l + 0.05) / 0.05;
        return cw >= cb ? 0xFFFFFFFF : 0xFF000000;
    }

    private float dp(float v) { return v * density; }

    @Override protected void onDraw(Canvas c) {
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(palette[0]);
        c.drawRect(0, 0, getWidth(), getHeight(), fill);
        drawStrip(c);
        for (KeyGeometry.Cell cell : geom.cells) drawKey(c, cell);
    }

    private boolean isPressed(KeyGeometry.Cell cell) {
        for (int i = 0; i < presses.size(); i++) if (presses.valueAt(i).cell == cell) return true;
        return false;
    }

    private boolean isPressed(KeyGeometry.Item item) {
        for (int i = 0; i < presses.size(); i++) if (presses.valueAt(i).item == item) return true;
        return false;
    }

    private void drawKey(Canvas c, KeyGeometry.Cell cell) {
        Native.Key k = cell.key;
        boolean isChar = k.action.startsWith("c:") || k.action.equals("space");
        boolean enter = k.action.equals("enter");
        boolean shift = k.action.equals("shift");
        int bg = isChar ? palette[1] : palette[2];
        if (enter || (shift && shiftState == 2)) bg = palette[4];
        int fg = (bg == palette[4]) ? onColor(bg) : palette[3];
        rf.set(cell.l, cell.t, cell.r, cell.b);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(bg);
        c.drawRoundRect(rf, dp(6), dp(6), fill);
        if (isPressed(cell)) {
            fill.setColor((fg & 0x00FFFFFF) | 0x33000000);
            c.drawRoundRect(rf, dp(6), dp(6), fill);
        }
        if (shift && shiftState == 1) {
            stroke.setStrokeWidth(dp(2));
            stroke.setColor(palette[4]);
            stroke.setPathEffect(null);
            c.drawRoundRect(rf, dp(6), dp(6), stroke);
        }
        String label = k.action.equals("space") ? "ID \u00B7 EN" : k.label;
        float size = k.action.equals("space") ? 12f : (label.length() > 1 ? 16f : 22f);
        text.setTextSize(dp(size));
        text.setColor(k.action.equals("space") ? withAlpha(fg, 0x99) : fg);
        Paint.FontMetrics fm = text.getFontMetrics();
        c.drawText(label, rf.centerX(), rf.centerY() - (fm.ascent + fm.descent) / 2f, text);
    }

    private static int withAlpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    private void drawStrip(Canvas c) {
        if (privateMode) {
            float cx = geom.contentLeft + dp(22), cy = geom.stripHeight / 2f;
            drawShield(c, cx, cy, dp(9));
            text.setColor(palette[3]);
            text.setTextAlign(Paint.Align.LEFT);
            Paint.FontMetrics fm = text.getFontMetrics();
            text.setTextSize(dp(14));
            c.drawText("Mode privat", cx + dp(18), cy - (fm.ascent + fm.descent) / 2f - dp(6), text);
            text.setTextSize(dp(11));
            text.setColor(withAlpha(palette[3], 0xAA));
            fm = text.getFontMetrics();
            c.drawText("tanpa saran \u00B7 tanpa riwayat \u00B7 tanpa clipboard", cx + dp(18),
                    cy - (fm.ascent + fm.descent) / 2f + dp(9), text);
            text.setTextAlign(Paint.Align.CENTER);
            return;
        }
        for (KeyGeometry.Item it : stripItems()) {
            rf.set(it.l, it.t, it.r, it.b);
            if (it.type == KeyGeometry.CHIP) {
                fill.setColor(isPressed(it) ? palette[2] : palette[1]);
                c.drawRoundRect(rf, dp(6), dp(6), fill);
                text.setColor(palette[3]);
                text.setTextSize(dp(16));
                Paint.FontMetrics fm = text.getFontMetrics();
                String w = ellipsize(suggestions.get(it.index), rf.width() - dp(8));
                c.drawText(w, rf.centerX(), rf.centerY() - (fm.ascent + fm.descent) / 2f, text);
            } else {
                drawTool(c, it);
            }
        }
    }

    private List<KeyGeometry.Item> stripItems() {
        return privateMode ? new ArrayList<KeyGeometry.Item>()
                : geom.stripItems(suggestions.size(), toolsEnabled);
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

    private void drawTool(Canvas c, KeyGeometry.Item it) {
        float cx = (it.l + it.r) / 2f, cy = (it.t + it.b) / 2f, s = dp(8);
        if (isPressed(it)) {
            fill.setColor(palette[2]);
            c.drawRoundRect(rf, dp(6), dp(6), fill);
        }
        stroke.setStrokeWidth(dp(2));
        stroke.setColor(palette[3]);
        stroke.setPathEffect(null);
        if (it.index == KeyboardListener.TOOL_SELECT_ALL) {
            stroke.setPathEffect(new DashPathEffect(new float[] {dp(3), dp(2)}, 0));
            rf.set(cx - s, cy - s, cx + s, cy + s);
            c.drawRoundRect(rf, dp(2), dp(2), stroke);
            stroke.setPathEffect(null);
            return;
        }
        float dir = it.index == KeyboardListener.TOOL_UNDO ? 1f : -1f; // redo = cermin
        path.reset();
        path.moveTo(cx + dir * s, cy + s * 0.6f);
        path.quadTo(cx + dir * s, cy - s * 0.7f, cx - dir * s * 0.2f, cy - s * 0.7f);
        path.lineTo(cx - dir * s, cy - s * 0.7f);
        path.moveTo(cx - dir * s * 0.45f, cy - s * 1.25f);
        path.lineTo(cx - dir * s, cy - s * 0.7f);
        path.lineTo(cx - dir * s * 0.45f, cy - s * 0.15f);
        c.drawPath(path, stroke);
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
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void down(int id, float x, float y) {
        Press p = new Press();
        p.startX = x;
        p.lastX = x;
        if (y < geom.stripHeight) {
            for (KeyGeometry.Item it : stripItems()) if (it.contains(x, y)) { p.item = it; break; }
            if (p.item == null) return;
            haptic();
        } else {
            p.cell = geom.hit(x, y);
            if (p.cell == null) return;
            haptic();
            String act = p.cell.key.action;
            if (!act.equals("space")) {
                fire(act);
                if (act.equals("bksp")) startRepeat(p);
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
            if (n != 0 && listener != null) listener.onSpaceSwipe(n);
        }
    }

    private void up(int id, float x, float y) {
        Press p = presses.get(id);
        if (p == null) return;
        presses.remove(id);
        if (p.repeat != null) handler.removeCallbacks(p.repeat);
        if (p.cell != null && p.cell.key.action.equals("space") && !p.swiping) {
            fire("space");
        } else if (p.item != null && listener != null && p.item.contains(x, y)) {
            if (p.item.type == KeyGeometry.CHIP) {
                if (p.item.index < suggestions.size()) listener.onSuggestion(suggestions.get(p.item.index));
            } else {
                listener.onTool(p.item.index);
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
        super.onDetachedFromWindow();
    }
}
