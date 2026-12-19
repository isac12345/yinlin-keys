package com.yinlin.keys;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {

    private static final int BG = 0xFF120B22, CARD = 0xFF1E1535, TXT = 0xFFF4ECFF, SUB = 0xFFB9A9D6, ACC = 0xFFB061FF;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private interface Cb {
        void on(int v);
    }

    private static final class Chips {
        final TextView[] v;
        Chips(TextView[] v) {
            this.v = v;
        }
    }

    private Prefs P;
    private CoreKeyboardView kv;
    private CoreKeyboardController ctl;
    private EditText et;
    private float dens;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        P = new Prefs(this);
        dens = getResources().getDisplayMetrics().density;
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reloadPreview();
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

    private void head(LinearLayout p, String s) {
        TextView t = txt(s, 13, ACC);
        t.setAllCaps(true);
        t.setLetterSpacing(0.08f);
        p.addView(t, lp(22));
    }

    private void style(TextView t, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(10));
        g.setColor(on ? 0x33B061FF : CARD);
        g.setStroke(dp(on ? 2 : 1), on ? ACC : 0xFF3A2D5C);
        t.setBackground(g);
        t.setTextColor(on ? 0xFFFFFFFF : SUB);
    }

    private void select(Chips c, int sel) {
        for (int i = 0; i < c.v.length; i++) style(c.v[i], i == sel);
    }

    private Chips chips(LinearLayout parent, String[] labels, int sel, int perRow, final Cb cb) {
        final TextView[] tv = new TextView[labels.length];
        final Chips ch = new Chips(tv);
        LinearLayout row = null;
        for (int i = 0; i < labels.length; i++) {
            if (i % perRow == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                parent.addView(row, lp(6));
            }
            TextView t = txt(labels[i], 14, SUB);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(6), dp(10), dp(6), dp(10));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, 1f);
            p.rightMargin = dp(6);
            row.addView(t, p);
            final int idx = i;
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    select(ch, idx);
                    cb.on(idx);
                }
            });
            tv[i] = t;
        }
        select(ch, sel);
        return ch;
    }

    private void slider(LinearLayout p, final String label, final int min, int max, int val, final String unit, final Cb cb) {
        final TextView t = txt(label + ": " + val + unit, 14, TXT);
        p.addView(t, lp(12));
        SeekBar s = new SeekBar(this);
        s.setMax(max - min);
        s.setProgress(val - min);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int pr, boolean user) {
                t.setText(label + ": " + (pr + min) + unit);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                cb.on(sb.getProgress() + min);
            }
        });
        p.addView(s, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void sw(LinearLayout p, String label, boolean on, final Cb cb) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextColor(TXT);
        s.setTextSize(15);
        s.setChecked(on);
        s.setPadding(0, dp(8), 0, dp(8));
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean checked) {
                cb.on(checked ? 1 : 0);
            }
        });
        p.addView(s, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void setI(String k, int v) {
        P.sp.edit().putInt(k, v).apply();
        reloadPreview();
    }

    private void setB(String k, boolean v) {
        P.sp.edit().putBoolean(k, v).apply();
        reloadPreview();
    }

    private void reloadPreview() {
        if (ctl == null || kv == null) return;
        P.applyTo(ctl, kv, R.drawable.yinlin_bg);
        kv.invalidate();
    }

    private Button btn(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(0xFFFFFFFF);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(0xFF4A2F86);
        b.setBackground(g);
        b.setOnClickListener(l);
        return b;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void build() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(40));
        sv.addView(root, new ViewGroup.LayoutParams(MATCH, WRAP));
        setContentView(sv);

        // header
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        top.addView(icon, new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        tt.setPadding(dp(12), 0, 0, 0);
        tt.addView(txt("Yinlin Keys", 22, TXT));
        tt.addView(txt("Keyboard super ringan", 13, SUB));
        top.addView(tt);
        root.addView(top);

        // langkah awal
        head(root, "Langkah awal");
        root.addView(btn("1. Aktifkan keyboard", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
            }
        }), lp(8));
        root.addView(btn("2. Pilih Yinlin Keys sebagai keyboard", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showInputMethodPicker();
            }
        }), lp(6));

        // preview
        head(root, "Coba ketik di sini");
        et = new EditText(this);
        et.setHint("Ketik pakai preview di bawah...");
        et.setHintTextColor(SUB);
        et.setTextColor(TXT);
        et.setTextSize(16);
        et.setGravity(Gravity.TOP);
        et.setMinLines(3);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setShowSoftInputOnFocus(false);
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable eg = new GradientDrawable();
        eg.setCornerRadius(dp(12));
        eg.setColor(CARD);
        et.setBackground(eg);
        root.addView(et, lp(8));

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
        }, new CoreAndroidEnv(this));
        kv.setListener(ctl);
        EditorInfo info = new EditorInfo();
        info.inputType = et.getInputType();
        info.imeOptions = et.getImeOptions();
        ctl.onStartInput(info, false);
        root.addView(kv, new LinearLayout.LayoutParams(MATCH, WRAP));

        // tema
        head(root, "Tema warna");
        chips(root, Prefs.THEME_NAMES, P.theme(), 4, new Cb() {
            @Override
            public void on(int v) {
                P.setTheme(v);
                reloadPreview();
            }
        });

        // fitur cepat
        head(root, "Fitur cepat");
        sw(root, "Saran kata", P.sug(), new Cb() {
            @Override
            public void on(int v) {
                setB("sug", v == 1);
            }
        });
        sw(root, "Huruf besar otomatis", P.cap(), new Cb() {
            @Override
            public void on(int v) {
                setB("cap", v == 1);
            }
        });
        sw(root, "Dua spasi jadi titik", P.dot(), new Cb() {
            @Override
            public void on(int v) {
                setB("dot", v == 1);
            }
        });
        sw(root, "Popup tekan lama", P.popup(), new Cb() {
            @Override
            public void on(int v) {
                setB("popup", v == 1);
            }
        });
        sw(root, "Petunjuk di tombol", P.hint(), new Cb() {
            @Override
            public void on(int v) {
                setB("hint", v == 1);
            }
        });
        sw(root, "Getar", P.haptic(), new Cb() {
            @Override
            public void on(int v) {
                setB("haptic", v == 1);
            }
        });
        if (Build.VERSION.SDK_INT < 29) {
            // Android 10+ memakai efek klik bawaan yang tidak memakai durasi.
            slider(root, "Lama getar", 4, 40, P.vibMs(), " ms", new Cb() {
                @Override
                public void on(int v) {
                    setI("vi", v);
                }
            });
        }
        sw(root, "Suara klik", P.sound(), new Cb() {
            @Override
            public void on(int v) {
                setB("sound", v == 1);
            }
        });

        // satu tangan
        head(root, "Mode satu tangan");
        chips(root, new String[]{"Mati", "Kiri", "Kanan"}, P.one(), 3, new Cb() {
            @Override
            public void on(int v) {
                setI("one", v);
            }
        });

        root.addView(btn("Hapus kata yang dipelajari", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ctl != null) ctl.forgetLearnedData();
                toast("Kata yang dipelajari sudah dihapus");
            }
        }), lp(10));
        root.addView(btn("Reset semua pengaturan", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ctl != null) ctl.forgetLearnedData();
                P.sp.edit().clear().apply();
                recreate();
            }
        }), lp(20));
        TextView note = txt("Tips: ketuk shift dua kali untuk caps lock, geser di spasi untuk memindah kursor, tombol ... membuka alat teks, tahan tombol untuk karakter lain (mis. tahan titik untuk .com), tombol emoji ada di baris bawah.", 12, SUB);
        root.addView(note, lp(14));
    }
}
