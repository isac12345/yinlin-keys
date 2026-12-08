package com.yinlin.keys;

import android.view.inputmethod.InputConnection;

/** Menggeser kursor per code point agar emoji (pasangan surrogat) tidak terbelah. */
final class CoreCursorMover {
    private CoreCursorMover() {}

    /**
     * @param selStart awal seleksi (UTF-16), @param selEnd akhir seleksi
     * @param steps langkah dalam code point; kiri negatif
     * @return posisi kursor baru (UTF-16); kursor sudah dipindah lewat setSelection
     */
    static int move(InputConnection ic, int selStart, int selEnd, int steps) {
        if (ic == null || steps == 0) return steps == 0 ? selStart : selStart;
        int pos;
        if (steps < 0) {
            int want = -steps;
            CharSequence before = ic.getTextBeforeCursor(want * 2, 0);
            if (before == null || before.length() == 0) return selStart;
            int have = Character.codePointCount(before, 0, before.length());
            int n = Math.min(want, have);
            int idx = Character.offsetByCodePoints(before, before.length(), -n);
            pos = selStart - (before.length() - idx);
        } else {
            CharSequence after = ic.getTextAfterCursor(steps * 2, 0);
            if (after == null || after.length() == 0) return selEnd;
            int have = Character.codePointCount(after, 0, after.length());
            int n = Math.min(steps, have);
            int idx = Character.offsetByCodePoints(after, 0, n);
            pos = selEnd + idx;
        }
        ic.setSelection(pos, pos);
        return pos;
    }
}
