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
    /** Panel emoji: ukuran sel, dan tinggi total sama dengan keyboard empat baris. */
    static final float EMOJI_CELL_DP = 48f;
    static final float EMOJI_ROW_DP = 50f;
    static final int EMOJI_MIN_COLS = 5;
    static final int EMOJI_REF_ROWS = 4;
    /** Popup tekan-lama: lebar minimal satu pilihan. */
    static final float POPUP_ITEM_DP = 40f;
    static final float POPUP_MIN_H_DP = 44f;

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
    float widthPx, contentLeft, contentWidth, stripHeight, totalHeight, density, gapPx;
    /** Panel emoji (hanya layout "Emoji"): area grid dan ukuran sel. */
    boolean emojiPanel;
    float panelL, panelT, panelR, panelB, emojiCell, emojiCellH;
    int emojiCols = EMOJI_MIN_COLS;

    static CoreKeyGeometry compute(Native.LayoutSpec spec, float widthPx, float density) {
        return compute(spec, widthPx, density, GAP_DP, 0f);
    }

    static CoreKeyGeometry compute(Native.LayoutSpec spec, float widthPx, float density, float gapDp, float bottomDp) {
        CoreKeyGeometry g = new CoreKeyGeometry();
        g.density = density;
        g.widthPx = widthPx;
        float pad = PAD_DP * density, gap = gapDp * density;
        g.gapPx = gap;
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
        if ("Emoji".equals(spec.kind)) {
            // Baris bawah tetap di tempat baris bawah keyboard biasa; grid mengisi ruang di atasnya.
            g.emojiPanel = true;
            g.panelT = y;
            y += Math.max(0, EMOJI_REF_ROWS - spec.rows.size()) * (keyH + gap);
            g.panelB = y - gap;
            g.panelL = g.contentLeft + pad;
            g.panelR = g.contentLeft + g.contentWidth - pad;
            g.emojiCols = Math.max(EMOJI_MIN_COLS, (int) Math.floor((g.panelR - g.panelL) / (EMOJI_CELL_DP * density)));
            g.emojiCell = (g.panelR - g.panelL) / g.emojiCols;
            // Whole rows only, so no row is cut in half at rest.
            float area = g.panelB - g.panelT;
            g.emojiCellH = area / Math.max(1, Math.round(area / (EMOJI_ROW_DP * density)));
        }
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
        g.totalHeight = y + bottomDp * density;
        return g;
    }

    /** Tombol di titik (x,y); celah antar tombol dianggap milik tombol terdekat. */
    Cell hit(float x, float y) {
        float slop = Math.max(GAP_DP * density, gapPx) / 2f;
        Cell best = null;
        float bestD = Float.MAX_VALUE;
        for (int i = 0, n = cells.size(); i < n; i++) {
            Cell c = cells.get(i);
            if (x >= c.l - slop && x <= c.r + slop && y >= c.t - slop && y <= c.b + slop) {
                float dx = Math.max(0, Math.max(c.l - x, x - c.r));
                float dy = Math.max(0, Math.max(c.t - y, y - c.b));
                float d = dx * dx + dy * dy;
                if (d < bestD) { bestD = d; best = c; }
            }
        }
        return best;
    }

    // ---------- popup tekan-lama ----------

    /**
     * Kotak popup di atas tombol. out: [0]=kiri [1]=atas [2]=kanan [3]=bawah [4]=lebar satu pilihan.
     * Pilihan pertama berada tepat di atas tombol bila muat; kotak selalu di dalam view
     * dan tidak turun menutupi tombolnya sendiri.
     */
    void popupBox(Cell c, int n, float minItemW, float[] out) {
        float pad = PAD_DP * density, gap = GAP_DP * density;
        float itemW = Math.max(c.r - c.l, Math.max(minItemW, POPUP_ITEM_DP * density));
        float room = Math.max(1f, widthPx - 2 * pad);
        if (n * itemW > room) itemW = room / Math.max(1, n);
        float total = n * itemW;
        float l = (c.l + c.r) / 2f - itemW / 2f;
        if (l + total > widthPx - pad) l = widthPx - pad - total;
        if (l < pad) l = pad;
        float h = Math.max(c.b - c.t, POPUP_MIN_H_DP * density);
        float t = c.t - gap - h;
        if (t < 0f) {
            t = 0f;
            h = Math.max(0f, c.t - gap);
        }
        out[0] = l;
        out[1] = t;
        out[2] = l + total;
        out[3] = t + h;
        out[4] = itemW;
    }

    /** Pilihan popup di bawah jari (dijepit ke ujung kiri/kanan). */
    static int popupIndexAt(float x, float left, float itemW, int n) {
        if (n <= 0 || itemW <= 0f) return 0;
        int i = (int) Math.floor((x - left) / itemW);
        return i < 0 ? 0 : (i >= n ? n - 1 : i);
    }

    // ---------- panel emoji ----------

    /** Tab di strip atas (0 sampai tabs-1) pada titik (x,y); -1 bila di luar. */
    int tabAt(float x, float y, int tabs) {
        if (y < 0f || y > stripHeight || x < contentLeft || x >= contentLeft + contentWidth || tabs <= 0) return -1;
        int i = (int) ((x - contentLeft) / (contentWidth / tabs));
        return i >= tabs ? tabs - 1 : i;
    }

    int emojiRows(int count) {
        return emojiCols <= 0 ? 0 : (count + emojiCols - 1) / emojiCols;
    }

    /** Batas geser grid (piksel) untuk count emoji. */
    float emojiMaxScroll(int count) {
        return Math.max(0f, emojiRows(count) * emojiCellH - (panelB - panelT));
    }

    /** Indeks emoji di titik (x,y) pada grid yang tergeser scroll px; -1 bila kosong/di luar. */
    int emojiAt(float x, float y, float scroll, int count) {
        if (!emojiPanel || x < panelL || x >= panelR || y < panelT || y >= panelB || emojiCell <= 0f) return -1;
        int col = (int) ((x - panelL) / emojiCell);
        int row = (int) Math.floor((y - panelT + scroll) / emojiCellH);
        if (row < 0 || col >= emojiCols) return -1;
        int i = row * emojiCols + col;
        return i < count ? i : -1;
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
