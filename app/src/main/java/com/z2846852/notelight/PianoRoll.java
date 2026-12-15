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
    int lead = -1, header;
    private final String[] labels = new String[109];
    private final float[][] veil = new float[24][96*4];
    private Shader white, black, fade, sky;
    private float w, h, kw, px;

    PianoRoll(StageInk ink) {
        this.ink = ink;
        for (int k = 21; k <= 108; k++) {
            labels[k] = PitchAnalyzer.noteName(k);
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
        sky = new LinearGradient(0,0,0,h,
                new int[]{0xFF060B1C,0xFF0A1330,0xFF101A3C,0xFF050C20},
                new float[]{0,.48f,.80f,1},Shader.TileMode.CLAMP);
        for (int band = 0; band < veil.length; band++) {
            float[] curve = veil[band];
            float a = band / 23f;
            float previous = 0;
            for (int step = 0; step <= 96; step++) {
                float t = step / 96f;
                float v = (float)(.60 + .15*Math.sin(6.3*t + 1.1*a) +
                        .046*Math.sin(14*t - 1.9*a) + (.16-a*.33)*Math.cos(4*t-1.1));
                float y = v * board.top;
                if (step > 0) {
                    int j = (step-1)*4;
                    curve[j] = w*(step-1)/96;
                    curve[j+1] = previous;
                    curve[j+2] = w*t;
                    curve[j+3] = y;
                }
                previous = y;
            }
        }
        white = new LinearGradient(0,board.top,0,board.bottom,
                new int[]{0xFF617695,0xFFC5DAE8,0xFFF2F7FF,0xFF8FAEC3},
                new float[]{0,.64f,.965f,1},Shader.TileMode.CLAMP);
        black = new LinearGradient(0, board.top,0,board.blackBottom,
                new int[]{0xFF03080A,0xFF080F14,0xFF243037,0xFF050A0C},
                new float[]{0,.83f,.90f,1},Shader.TileMode.CLAMP);
        fade = new LinearGradient(0,0,0,board.top * .38f,
                new int[]{0xFF060B1C,0x55060B1C,0},new float[]{0,.45f,1},Shader.TileMode.CLAMP);
    }

    void draw(Canvas c, NoteTimeline events, long now, boolean projecting) {
        java.util.Arrays.fill(lit, 0);
        field(c);
        c.save();
        c.clipRect(0,header,w,board.top);
        for (int i = 0; i < events.size(); i++) {
            NoteTimeline.Stroke s = events.get(i);
            lit[s.key] = Math.max(lit[s.key], s.glow(now));
            drawTrail(c, s, now);
            sparks(c,s,now);
        }
        p.setAlpha(255);
        p.setShader(fade);
        c.drawRect(0,0,w,board.top * .38f,p);
        p.setShader(null);
        c.restore();
        drawKeys(c, projecting);
        if (!projecting) ribbon(c,events,now);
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

    // The field is static at rest. Only real attacks emit sparks or draw a bridge.
    private void field(Canvas c) {
        p.setShader(sky);
        p.setAlpha(255);
        c.drawRect(0,0,w,h,p);
        p.setShader(null);
        ink.glow(c,40,w*.18f,board.top*.72f,w*.43f,h*.84f,.22f);
        ink.glow(c,94,w*.90f,board.top*.47f,w*.46f,h*.77f,.16f);
        ink.glow(c,59,w*.51f,board.top,w*.55f,h*.45f,.10f);
        for (int i = 0; i < 132; i++) {
            float x = ((i*577+11)%997)/997f*w;
            float y = ((i*137+59)%991)/991f*board.top;
            float r = (.46f + .24f*(i%5))*px;
            p.setColor(alpha(0xFFBDDDFF, .18f + (i%6)*.06f));
            c.drawCircle(x,y,r,p);
            if (i%19 == 0) {
                c.drawRect(x-.4f*px,y-r*3,x+.4f*px,y+r*3,p);
                c.drawRect(x-r*2,y-.4f*px,x+r*2,y+.4f*px,p);
            }
        }
        p.setStrokeWidth(px);
        for (int band = 0; band < 24; band++) {
            p.setColor(alpha(band < 12 ? 0xFF5DA9FA : 0xFF997CFF, .046f + .044f*(band%4)/3));
            c.drawLines(veil[band],p);
        }
        for (int key = 24; key <= 108; key += 12) {
            float x = board.x(key);
            p.setColor(key == 60 ? 0x3645EEDB : 0x1275B1F4);
            c.drawRect(x - px*.52f,0,x + px*.52f,board.top,p);
        }
    }

    private void sparks(Canvas c, NoteTimeline.Stroke s, long now) {
        float t = (now - s.start) / 870f;
        if (t < 0 || t >= 1) return;
        float x = board.x(s.key);
        for (int i = 0; i < 16; i++) {
            int seed = Math.floorMod(i * 47 + s.key * 13, 79);
            float d = seed / 79f;
            float u = t * (1 + (i % 4) * .18f);
            if (u >= 1) continue;
            float vx = (d-.5f) * kw*7;
            float vy = (.15f + ((i * 31) % 47) / 154f) * board.top * (.5f+.5f*s.peak);
            float xx = x + vx*u, yy = board.top - vy*u*(1-.48f*u);
            p.setColor(alpha((i&1) == 0 ? ink.pearl[s.key] : ink.color[s.key], (1-u)*(1-u)*s.peak));
            p.setStrokeWidth(px * (1.1f + 1.8f * d));
            c.drawLine(xx,yy,xx-.025f*vx,yy+vy*.026f*(1-u),p);
        }
    }

    private void ribbon(Canvas c, NoteTimeline events, long now) {
        int count = 0;
        for (int k = 21; k <= 108; k++) if (events.active(k) != null) count++;
        if (count == 0) return;
        float size = Math.min(h*.052f, w*.031f);
        float stride = Math.min(size*2.9f, w*.78f/count);
        float y = header + size*.97f;
        float x = w*.5f - stride * (count-1)*.5f;
        for (int k = 21; k <= 108; k++) {
            NoteTimeline.Stroke s = events.active(k);
            if (s == null) continue;
            float pulse = Math.max(0, 1-(now-s.start)/250f);
            boolean high = k == lead;
            float half = stride*.45f, r = size*.25f;
            ink.glow(c,k,x,y,stride,1.5f*size,.25f + .46f*pulse);
            p.setColor(alpha(ink.color[k],high ? 1 : .82f));
            c.drawRoundRect(x-half,y-size*.64f,x+half,y+size*.64f,r,r,p);
            if (!high) {
                p.setColor(0xFF101D36);
                c.drawRoundRect(x-half+px*1.6f,y-size*.64f+px*1.6f,
                        x+half-px*1.6f,y+size*.64f-px*1.6f,r,r,p);
            }
            p.setColor(high ? 0xFF060E1C : ink.pearl[k]);
            p.setTextSize(Math.min(size*.78f,stride*.36f));
            c.drawText(labels[k],x,y+.35f*p.getTextSize(),p);
            x += stride;
        }
    }

    private void drawTrail(Canvas c, NoteTimeline.Stroke s, long now) {
        float travel = board.top / NoteTimeline.HISTORY_MS;
        float y0 = Math.max(0, board.top - (now - s.start) * travel - kw * .27f);
        float y1 = board.top - (s.held() ? 0 : (now - s.end) * travel);
        if (y1 <= y0) return;
        float level = s.peak;
        float radius = kw * (PianoLayout.black(s.key) ? .265f : .40f) * (.80f + .20f * level);
        if (s.key == lead && s.held()) radius *= 1.12f;
        float x = board.x(s.key), middle = (y0 + y1) * .5f;
        ink.glow(c, s.key, x, middle, radius * 7, (y1-y0) * .91f + kw, .45f * level);
        p.setColor(alpha(ink.color[s.key],.35f*level));
        c.drawRoundRect(x-radius-2*px,y0,x+radius+2*px,y1,radius,radius,p);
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
                    p.setTextSize(.64f * kw);
                    p.setColor(0xFF081529);
                    c.drawText(octaves[k / 12 - 2], x, board.bottom - .27f*kw, p);
                }
            }
        }
        p.setColor(0xFF7D9896);
        c.drawRect(board.left, y-px, w-board.left, y, p);
    }
}
