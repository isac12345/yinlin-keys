package android.graphics;

/**
 * Stub JVM untuk tes: android.jar hanya berisi metode yang melempar RuntimeException.
 * Hanya parseColor yang dipakai Native.palette().
 */
public final class Color {
    private Color() {}

    public static int parseColor(String s) {
        if (s == null || s.isEmpty() || s.charAt(0) != '#') throw new IllegalArgumentException("Unknown color: " + s);
        int len = s.length();
        try {
            if (len == 4) {
                int r = hex(s.charAt(1)), g = hex(s.charAt(2)), b = hex(s.charAt(3));
                return 0xFF000000 | ((r * 17) << 16) | ((g * 17) << 8) | (b * 17);
            }
            if (len == 5) {
                int a = hex(s.charAt(1)), r = hex(s.charAt(2)), g = hex(s.charAt(3)), b = hex(s.charAt(4));
                return ((a * 17) << 24) | ((r * 17) << 16) | ((g * 17) << 8) | (b * 17);
            }
            if (len == 7) return 0xFF000000 | Integer.parseInt(s.substring(1), 16);
            if (len == 9) return (int) Long.parseLong(s.substring(1), 16);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Unknown color: " + s, e);
        }
        throw new IllegalArgumentException("Unknown color: " + s);
    }

    private static int hex(char c) {
        int v = Character.digit(c, 16);
        if (v < 0) throw new IllegalArgumentException("Unknown color");
        return v;
    }
}
