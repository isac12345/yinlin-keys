package com.yinlin.keys;

import java.util.ArrayList;
import java.util.List;

/** Perhitungan posisi tombol dan strip tanpa dependensi Android (bisa dites di JVM). */
final class CoreKeyGeometry {
    static final float PAD_DP = 4f;
    static final float GAP_DP = 4f;
    static final float STRIP_DP = 44f;
    static final float TOGGLE_DP = 40f;
    static final float EMOJI_DP = 40f;
    static final float QUERY_MAX_DP = 120f;
    static final float TOOLS_MIN_WIDTH_DP = 260f;
    static final int MAX_CHIPS = 3;
    static final int MAX_EMOJI = 6;

    /** Mode strip. */
    static final int MODE_PRIVATE = 0;
    static final int MODE_SUGGEST = 1;
    static final int MODE_TOOLS = 2;
    static final int MODE_EMOJI = 3;

    /** Jenis item strip. */
    static final int CHIP = 0;
    static final int TOOL = 1;
    static final int TOGGLE = 2;
    static final int QUERY = 3;

    static final class Cell {
        final Native.Key key;
        final float l, t, r, b;
        Cell(Native.Key key, float l, float t, float r, float b) {
            this.key = key; this.l = l; this.t = t; this.r = r; this.b = b;
        }
    }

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

    static CoreKeyGeometry compute(Native.LayoutSpec spec, float widthPx, float density) {
        CoreKeyGeometry g = new CoreKeyGeometry();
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

    /**
     * Item strip menurut mode.
     * SUGGEST: maks. 3 chip + tombol toggle alat (jika muat dan canToggle).
     * TOOLS: 6 alat sama lebar + toggle tutup. EMOJI: kotak kueri + maks. 6 emoji. PRIVATE: kosong.
     * @param count jumlah chip saran / hasil emoji yang tersedia
     */
    List<Item> stripItems(int mode, int count, boolean canToggle) {
        List<Item> items = new ArrayList<>();
        if (mode == MODE_PRIVATE) return items;
        float pad = PAD_DP * density, gap = GAP_DP * density;
        float left = contentLeft + pad, right = contentLeft + contentWidth - pad;
        float top = gap, bottom = stripHeight - gap / 2f;
        if ((mode == MODE_SUGGEST || mode == MODE_TOOLS) && canToggle && toolsFit()) {
            float tw = TOGGLE_DP * density;
            items.add(new Item(TOGGLE, 0, right - tw, top, right, bottom));
            right -= tw + gap;
        } else if (mode == MODE_TOOLS) {
            mode = MODE_SUGGEST; // tidak muat: tidak ada panel alat
        }
        if (mode == MODE_TOOLS) {
            float w = (right - left - gap * (CoreKeyboardListener.TOOL_COUNT - 1)) / CoreKeyboardListener.TOOL_COUNT;
            for (int i = 0; i < CoreKeyboardListener.TOOL_COUNT; i++) {
                float l = left + i * (w + gap);
                items.add(new Item(TOOL, i, l, top, l + w, bottom));
            }
        } else if (mode == MODE_EMOJI) {
            float qw = Math.min(QUERY_MAX_DP * density, (right - left) * 0.4f);
            items.add(new Item(QUERY, 0, left, top, left + qw, bottom));
            float x = left + qw + gap;
            float ew = EMOJI_DP * density;
            int n = (int) Math.min(Math.min(count, MAX_EMOJI), Math.max(0, Math.floor((right - x + gap) / (ew + gap))));
            for (int i = 0; i < n; i++) {
                items.add(new Item(CHIP, i, x, top, x + ew, bottom));
                x += ew + gap;
            }
        } else {
            int n = Math.min(MAX_CHIPS, count);
            if (n > 0 && right > left) {
                float w = (right - left - gap * (n - 1)) / n;
                for (int i = 0; i < n; i++) {
                    float l = left + i * (w + gap);
                    items.add(new Item(CHIP, i, l, top, l + w, bottom));
                }
            }
        }
        return items;
    }
}
