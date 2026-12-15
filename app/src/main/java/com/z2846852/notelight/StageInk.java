package com.z2846852.notelight;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/** Shared register colours. Lower keys are ice-blue, higher notes amber. */
final class StageInk {
    private static final int[] KEYS = {21, 45, 60, 68, 82, 108};
    private static final int[] COLOURS = {
            0xFF9068FF, 0xFF438DFF, 0xFF19F8E1, 0xFFA1FFE1, 0xFFFFC260, 0xFFFF5C9B
    };
    final int[] color = new int[109];
    final int[] pearl = new int[109];
    private final Shader[] glows = new Shader[109];
    final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);

    StageInk() {
        for (int k = 21; k <= 108; k++) {
            int i = 1;
            while (k > KEYS[i]) i++;
            color[k] = mix(COLOURS[i-1], COLOURS[i], (float) (k - KEYS[i-1]) / (KEYS[i] - KEYS[i-1]));
            pearl[k] = mix(color[k], 0xFFFFFFFF, .77f);
            glows[k] = new RadialGradient(0, 0, 1,
                    new int[]{color[k], alpha(color[k], .38f), alpha(color[k], .08f), alpha(color[k], 0)},
                    new float[]{0,.22f,.58f,1}, Shader.TileMode.CLAMP);
        }
    }

    static int mix(int a, int b, float t) {
        int r = (int) ((a >> 16 & 255) * (1-t) + (b >> 16 & 255) * t);
        int g = (int) ((a >> 8 & 255) * (1-t) + (b >> 8 & 255) * t);
        int bl = (int) ((a & 255) * (1-t) + (b & 255) * t);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    static int alpha(int color, float alpha) {
        return color & 0xFFFFFF | (int) (255 * Math.max(0, Math.min(1, alpha))) << 24;
    }

    void glow(Canvas c, int key, float x, float y, float rx, float ry, float strength) {
        if (strength < .008f) return;
        c.save();
        c.translate(x, y);
        c.scale(rx, ry);
        ink.setShader(glows[key]);
        ink.setAlpha(Math.min(255, Math.round(255 * strength)));
        c.drawCircle(0, 0, 1, ink);
        ink.setShader(null);
        c.restore();
    }
}
