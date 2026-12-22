package com.yinlin.keys;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Clipboard history over the keyboard: tap to insert, pin to keep, or delete. Ordinary views, so TalkBack works. */
final class ClipPanel extends LinearLayout {
    interface Host {
        void insert(String text);
        void changed();
        void close();
    }

    private final Host host;
    private final LinearLayout list;
    private final float dens;
    private int[] palette = Native.palette(0);

    ClipPanel(Context c, Host host) {
        super(c);
        this.host = host;
        dens = c.getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        setClickable(true);
        ScrollView scroll = new ScrollView(c);
        list = new LinearLayout(c);
        list.setOrientation(VERTICAL);
        list.setPadding(dp(8), dp(4), dp(8), dp(8));
        scroll.addView(list);
        addView(scroll, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private int dp(int v) {
        return Math.round(v * dens);
    }

    private GradientDrawable box(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(color);
        return g;
    }

    private TextView button(String s, String describe, OnClickListener l) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(13);
        t.setTextColor(palette[3]);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(48));
        t.setMinHeight(dp(48));
        t.setPadding(dp(8), 0, dp(8), 0);
        t.setContentDescription(describe);
        t.setOnClickListener(l);
        return t;
    }

    void show(int theme) {
        palette = Native.palette(theme);
        setBackgroundColor(palette[0]);
        refresh();
    }

    private void refresh() {
        list.removeAllViews();
        LinearLayout head = new LinearLayout(getContext());
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(getContext());
        title.setText("Riwayat salin");
        title.setTextSize(15);
        title.setTextColor(palette[4]);
        title.setPadding(dp(6), 0, 0, 0);
        head.addView(title, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(button("Kosongkan", "Kosongkan riwayat", new OnClickListener() {
            @Override public void onClick(View v) {
                op(Native.CLIP_CLEAR, 0);
            }
        }));
        head.addView(button("Tutup", "Tutup riwayat salin", new OnClickListener() {
            @Override public void onClick(View v) {
                host.close();
            }
        }));
        list.addView(head);

        String[] rows = Native.clipExport().split("\n");
        int shown = 0;
        for (int i = 0; i < rows.length; i++) {
            String[] f = rows[i].split("\t", 3);
            if (f.length != 3) continue;
            addRow(i, "1".equals(f[0]), unescape(f[2]));
            shown++;
        }
        if (shown == 0) {
            TextView empty = new TextView(getContext());
            empty.setText("Belum ada. Teks yang kamu salin muncul di sini selama satu jam; yang disematkan tetap ada.");
            empty.setTextSize(13);
            empty.setTextColor(palette[3]);
            empty.setPadding(dp(8), dp(16), dp(8), dp(16));
            list.addView(empty);
        }
    }

    private void addRow(final int index, boolean pinned, final String text) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(box(palette[1]));
        TextView t = new TextView(getContext());
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(palette[3]);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(dp(12), dp(10), dp(8), dp(10));
        t.setMinHeight(dp(48));
        t.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                host.insert(text);
            }
        });
        row.addView(t, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(button(pinned ? "\u2605" : "\u2606", pinned ? "Lepas sematan" : "Sematkan", new OnClickListener() {
            @Override public void onClick(View v) {
                op(Native.CLIP_PIN, index);
            }
        }));
        row.addView(button("\u2715", "Hapus dari riwayat", new OnClickListener() {
            @Override public void onClick(View v) {
                op(Native.CLIP_REMOVE, index);
            }
        }));
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        list.addView(row, lp);
    }

    private void op(int what, int index) {
        Native.clipOp(what, index, System.currentTimeMillis());
        host.changed();
        refresh();
    }

    private static String unescape(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                out.append(c);
                continue;
            }
            char n = s.charAt(++i);
            out.append(n == 'n' ? '\n' : n == 'r' ? '\r' : n == 't' ? '\t' : n);
        }
        return out.toString();
    }
}
