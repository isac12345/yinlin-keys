package com.yinlin.keys;

/** Peristiwa dari CoreKeyboardView ke controller. Semua dipanggil di thread UI. */
public interface CoreKeyboardListener {
    int TOOL_UNDO = 0;
    int TOOL_REDO = 1;
    int TOOL_SELECT_ALL = 2;
    int TOOL_COPY = 3;
    int TOOL_CUT = 4;
    int TOOL_PASTE = 5;
    int TOOL_COUNT = 6;

    /** action: "c:x", "t:teks", "shift", "bksp", "enter", "space", "sym", "abc", "emoji", "esearch". */
    void onKey(String action);

    /** Saran kata; pada mode emoji, berisi emoji yang dipilih. */
    void onSuggestion(String word);

    /** Emoji dari grid panel; disisipkan apa adanya (tanpa spasi). */
    void onEmoji(String emoji);

    /** Geseran kursor dari tombol spasi, dalam karakter (kiri negatif). */
    void onSpaceSwipe(int steps);

    void onTool(int tool);
}
