package com.yinlin.keys;

/** Peristiwa dari KeyboardView ke controller. Semua dipanggil di thread UI. */
public interface KeyboardListener {
    int TOOL_UNDO = 0;
    int TOOL_REDO = 1;
    int TOOL_SELECT_ALL = 2;

    /** action: "c:x", "t:teks", "shift", "bksp", "enter", "space", "sym", "abc", "emoji". */
    void onKey(String action);

    void onSuggestion(String word);

    /** Geseran kursor dari tombol spasi, dalam karakter (kiri negatif). */
    void onSpaceSwipe(int steps);

    void onTool(int tool);
}
