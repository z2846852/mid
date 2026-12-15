package com.z2846852.notelight;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;

import static com.z2846852.notelight.StageInk.alpha;

/**
 * Live waterfall, read from the key upward: the newest sample is at the keybed.
 * Position is never predicted. A held note stays connected until release.
 */
final class PianoRoll {
    final PianoLayout board = new PianoLayout();
    private final StageInk ink;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Shader[] prism = new Shader[109];
    private final float[] lit = new float[109];
    private final String[] octaves = {"C1","C2","C3","C4","C5","C6","C7","C8"};
    private Shader white, black, fade;
    private float w, h, kw, px;

    PianoRoll(StageInk ink) {
        this.ink = ink;
        for (int k = 21; k <= 108; k++) {
            int col = ink.color[k];
            prism[k] = new LinearGradient(-1,0,1,0,
                    new int[]{col,ink.pearl[k],col,StageInk.mix(col,0xFF030A12,.5f),col,ink.pearl[k]},
                    new float[]{0,.09f,.24f,.68f,.94f,1}, Shader.TileMode.CLAMP);
        }
        p.setTextAlign(Paint.Align.CENTER);
    }

    void resize(int width, int height) {
        board.resize(width, height);
        kw = board.keyWidth;
        w = width;
        h = height;
        px = Math.max(.65f, Math.min(w / 1500, h / 780));
        white = new LinearGradient(0,board.top,0,board.bottom,
                new int[]{0xFF23363A,0xFF495858,0xFF687371,0xFF445354},
                new float[]{0,.64f,.965f,1},Shader.TileMode.CLAMP);
        black = new LinearGradient(0, board.top,0,board.blackBottom,
                new int[]{0xFF03080A,0xFF080F14,0xFF243037,0xFF050A0C},
                new float[]{0,.83f,.90f,1},Shader.TileMode.CLAMP);
        fade = new LinearGradient(0,0,0,board.top * .38f,
                new int[]{0xFF000000,0x55000000,0},new float[]{0,.45f,1},Shader.TileMode.CLAMP);
    }

    void draw(Canvas c, NoteTimeline events, long now, boolean projecting) {
        java.util.Arrays.fill(lit, 0);
        p.setColor(0xFF0B1518);
        for (int k = 24; k <= 108; k += 12) {
            if (k == 60) p.setColor(0xFF122022);
            float x = board.x(k);
            c.drawRect(x - px * .48f,0,x + px * .48f,board.top,p);
            p.setColor(0xFF0B1518);
        }
        for (int i = 0; i < events.size(); i++) {
            NoteTimeline.Stroke s = events.get(i);
            lit[s.key] = Math.max(lit[s.key], s.glow(now));
            drawTrail(c, s, now);
        }
        p.setAlpha(255);
        p.setShader(fade);
        c.drawRect(0,0,w,board.top * .38f,p);
        p.setShader(null);
        drawKeys(c, projecting);
        for (int i = 0; i < events.size(); i++) {
            NoteTimeline.Stroke s = events.get(i);
            float glow = s.glow(now);
            if (glow <= 0) continue;
            float hit = Math.max(0, 1 - (now - s.start) / 245f);
            float x = board.x(s.key), y = board.top;
            ink.glow(c, s.key, x, y, kw * (3 + 7.4f * hit), kw * (.35f + .5f * hit), glow * (1 + .19f * hit));
            ink.glow(c, s.key, x, y, kw * (1 + 1.35f * hit), kw * (1.6f + 2.4f * hit), glow * (1 + .16f * hit));
            p.setColor(alpha(ink.pearl[s.key], Math.min(1, glow * 1.5f)));
            c.drawCircle(x, y, kw * (.074f + .094f * hit), p);
        }
    }

    private void drawTrail(Canvas c, NoteTimeline.Stroke s, long now) {
        float travel = board.top / NoteTimeline.HISTORY_MS;
        float y0 = Math.max(0, board.top - (now - s.start) * travel - kw * .27f);
        float y1 = board.top - (s.held() ? 0 : (now - s.end) * travel);
        if (y1 <= y0) return;
        float level = s.peak;
        float radius = kw * (PianoLayout.black(s.key) ? .205f : .31f) * (.68f + .32f * level);
        float x = board.x(s.key), middle = (y0 + y1) * .5f;
        ink.glow(c, s.key, x, middle, radius * 4, (y1-y0) * .91f + kw, .22f * level);
        c.save();
        c.translate(x, 0);
        c.scale(radius, 1);
        p.setShader(prism[s.key]);
        p.setAlpha((int) (255 * (.38f + .62f * level)));
        c.drawRoundRect(-1, y0, 1, y1, .55f, radius * .55f, p);
        p.setShader(null);
        p.setColor(alpha(ink.pearl[s.key], .37f + .55f * level));
        c.drawRoundRect(-.78f, y0, .78f, Math.min(y1,y0 + 1.65f * px), .32f, px, p);
        c.restore();
    }

    private void drawKeys(Canvas c, boolean projecting) {
        float y = board.top;
        for (int pass = 0; pass < 2; pass++) {
            boolean dark = pass == 1;
            float half = dark ? .31f * kw : .5f * kw - .52f * px;
            float end = dark ? board.blackBottom : board.bottom;
            for (int k = 21; k <= 108; k++) {
                if (PianoLayout.black(k) != dark) continue;
                float x = board.x(k);
                p.setShader(dark ? black : white);
                p.setAlpha(255);
                c.drawRoundRect(x-half, y, x+half, end, .07f*kw, .07f*kw, p);
                p.setShader(null);
                if (lit[k] > 0) {
                    p.setColor(alpha(ink.color[k], Math.min(1,lit[k]*1.3f)));
                    c.drawRoundRect(x-half, y, x+half, end, .07f*kw, .07f*kw, p);
                    p.setColor(alpha(ink.pearl[k],lit[k]));
                    c.drawRect(x-half*.84f, end-2*px, x+half*.84f, end, p);
                }
                if (!dark && k % 12 == 0 && !projecting) {
                    p.setTextSize(.49f * kw);
                    p.setColor(k == 60 ? 0xFFF9FFF9 : 0xFF081516);
                    c.drawText(octaves[k / 12 - 2], x, board.bottom - .27f*kw, p);
                }
            }
        }
        p.setColor(0xFF7D9896);
        c.drawRect(board.left, y-px, w-board.left, y, p);
    }
}
