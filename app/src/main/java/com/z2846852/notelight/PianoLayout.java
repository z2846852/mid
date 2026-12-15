package com.z2846852.notelight;

/** Physical 52-white/36-black keyboard; touch, lights and trails share this transform. */
final class PianoLayout {
    private static final float[] UNITS = new float[109];
    private static final int[] WHITES = new int[52];

    static {
        int white = 0;
        for (int key = 21; key <= 108; key++) {
            if (black(key)) UNITS[key] = white;
            else {
                UNITS[key] = white + .5f;
                WHITES[white++] = key;
            }
        }
    }

    float left, keyWidth, top, bottom, blackBottom;

    void resize(int w, int h) {
        left = w * .025f;
        keyWidth = (w - 2 * left) / 52;
        bottom = h - Math.min(.028f * h, .9f * keyWidth);
        top = bottom - Math.min(h * .138f, 5.8f * keyWidth);
        blackBottom = top + .61f * (bottom - top);
    }

    static boolean black(int key) {
        int n = key % 12;
        return n == 1 || n == 3 || n == 6 || n == 8 || n == 10;
    }

    float x(int key) { return left + UNITS[key] * keyWidth; }

    int hit(float x, float y) {
        if (keyWidth <= 0) return -1;
        float unit = (x - left) / keyWidth;
        if (unit < 0 || unit >= 52 || y < top || y > bottom) return -1;
        int white = WHITES[(int) unit];
        if (y < blackBottom) {
            int near = white + (unit < UNITS[white] ? -1 : 1);
            if (near >= 21 && near <= 108 && black(near) && Math.abs(UNITS[near] - unit) <= .31f)
                return near;
        }
        return white;
    }
}
