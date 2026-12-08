package com.yinlin.keys;

import java.util.ArrayList;
import java.util.List;

/** Perhitungan posisi tombol dan strip tanpa dependensi Android (bisa dites di JVM). */
final class KeyGeometry {
    static final float PAD_DP = 4f;
    static final float GAP_DP = 4f;
    static final float STRIP_DP = 44f;
    static final float TOOL_DP = 40f;
    static final float TOOLS_MIN_WIDTH_DP = 240f;

    static final class Cell {
        final Native.Key key;
        final float l, t, r, b;
        Cell(Native.Key key, float l, float t, float r, float b) {
            this.key = key; this.l = l; this.t = t; this.r = r; this.b = b;
        }
    }

    static final int CHIP = 0;
    static final int TOOL = 1;

    static final class Item {
        final int type, index;
        final float l, t, r, b;
        Item(int type, int index, float l, float t, float r, float b) {
            this.type = type; this.index = index; this.l = l; this.t = t; this.r = r; this.b = b;
        }
        boolean contains(float x, float y) { return x >= l && x <= r && y >= t && y <= b; }
    }

    final List<Cell> cells = new ArrayList<>();
    float widthPx, contentLeft, contentWidth, stripHeight, totalHeight, density;

    static KeyGeometry compute(Native.LayoutSpec spec, float widthPx, float density) {
        KeyGeometry g = new KeyGeometry();
        g.density = density;
        g.widthPx = widthPx;
        float pad = PAD_DP * density, gap = GAP_DP * density;
        g.stripHeight = STRIP_DP * density;
        int pct = spec == null ? 100 : Math.max(50, Math.min(100, spec.widthPct));
        g.contentWidth = widthPx * pct / 100f;
        g.contentLeft = (spec != null && spec.alignRight) ? widthPx - g.contentWidth : 0f;
        if (spec == null) {
            g.totalHeight = g.stripHeight;
            return g;
        }
        float keyH = spec.keyHeightDp * density;
        float y = g.stripHeight + gap;
        for (List<Native.Key> row : spec.rows) {
            int sum = 0;
            for (Native.Key k : row) sum += Math.max(1, k.weight);
            float avail = g.contentWidth - 2 * pad - gap * (row.size() - 1);
            float x = g.contentLeft + pad;
            for (Native.Key k : row) {
                float w = avail * Math.max(1, k.weight) / sum;
                g.cells.add(new Cell(k, x, y, x + w, y + keyH));
                x += w + gap;
            }
            y += keyH + gap;
        }
        g.totalHeight = y;
        return g;
    }

    /** Tombol di titik (x,y); celah antar tombol dianggap milik tombol terdekat. */
    Cell hit(float x, float y) {
        float slop = GAP_DP * density / 2f;
        Cell best = null;
        float bestD = Float.MAX_VALUE;
        for (Cell c : cells) {
            if (x >= c.l - slop && x <= c.r + slop && y >= c.t - slop && y <= c.b + slop) {
                float dx = Math.max(0, Math.max(c.l - x, x - c.r));
                float dy = Math.max(0, Math.max(c.t - y, y - c.b));
                float d = dx * dx + dy * dy;
                if (d < bestD) { bestD = d; best = c; }
            }
        }
        return best;
    }

    boolean toolsFit() {
        return contentWidth >= TOOLS_MIN_WIDTH_DP * density;
    }

    /** Item strip: chip saran (maks. 3) dan, jika muat dan diizinkan, tiga tombol alat di kanan. */
    List<Item> stripItems(int suggestionCount, boolean showTools) {
        List<Item> items = new ArrayList<>();
        float pad = PAD_DP * density, gap = GAP_DP * density;
        float left = contentLeft + pad, right = contentLeft + contentWidth - pad;
        float top = gap, bottom = stripHeight - gap / 2f;
        if (showTools && toolsFit()) {
            float tw = TOOL_DP * density;
            for (int i = 2; i >= 0; i--) {
                items.add(new Item(TOOL, i, right - tw, top, right, bottom));
                right -= tw;
            }
        }
        int n = Math.min(3, suggestionCount);
        if (n > 0 && right > left) {
            float w = (right - left - gap * (n - 1)) / n;
            for (int i = 0; i < n; i++) {
                float l = left + i * (w + gap);
                items.add(new Item(CHIP, i, l, top, l + w, bottom));
            }
        }
        return items;
    }
}
