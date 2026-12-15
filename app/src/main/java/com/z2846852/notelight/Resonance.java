package com.z2846852.notelight;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;

import static com.z2846852.notelight.StageInk.alpha;

/**
 * Each attack sends a wave out; simultaneous chord tones share one crest.
 * The continuous pitch sets the angle of
 * its brightest edge (C at twelve o'clock). Register sets size, real level
 * opens the folds. A sustained note does not manufacture further attacks.
 */
final class Resonance {
    private static final int N = 155;
    private static final int RIPPLE_MS = 2040;
    private final float[] x = new float[N], y = new float[N];
    private final float[] shape = new float[N], wave = new float[N], fold = new float[N];
    private final Shader[] light = new Shader[109], halo = new Shader[109];
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] segments = new float[4*N];
    private final StageInk ink;
    private float unit, px;

    Resonance(StageInk ink) {
        this.ink = ink;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND);
        for (int i = 0; i < N; i++) {
            double a = 2 * Math.PI * i / N;
            x[i] = (float) Math.cos(a);
            y[i] = (float) Math.sin(a);
            shape[i] = (float) (.6*Math.cos(2*a) + .37*Math.sin(3*a) - .25*Math.sin(5*a));
            wave[i] = (float) (.7*Math.sin(2*a) - .31*Math.cos(5*a) + .18*Math.sin(7*a));
            fold[i] = (float) (.55*Math.sin(4*a) + .45*Math.cos(3*a) - .3*Math.sin(6*a));
        }
        for (int k = 21; k <= 108; k++) {
            int col = ink.color[k], pearl = ink.pearl[k];
            light[k] = new SweepGradient(0,0,
                    new int[]{pearl,col,alpha(col,.24f),col,alpha(col,.34f),pearl,
                            alpha(col,.48f),alpha(col,.17f),col,pearl,alpha(col,.31f),col,pearl},
                    new float[]{0,.059f,.162f,.268f,.312f,.392f,.47f,.57f,.68f,.713f,.805f,.94f,1});
            halo[k] = new RadialGradient(0,0,1,
                    new int[]{alpha(col,0),alpha(col,.17f),col,alpha(col,.21f),alpha(col,0)},
                    new float[]{.2f,.44f,.598f,.73f,1}, Shader.TileMode.CLAMP);
        }
    }

    void draw(Canvas c, int w, int h, NoteTimeline notes, long now, boolean projecting) {
        unit = Math.min(w,h);
        px = Math.max(.6f, unit / 850);
        c.save();
        c.translate(w * .5f, h * .5f);
        if (!projecting) {
            line.setShader(null);
            line.setStrokeWidth(px);
            line.setColor(0xFF1D2B2C);
            c.drawCircle(0,0,unit * .365f,line);
            for (int i = 0; i < 12; i++) {
                line.setColor(i % 3 == 0 ? 0xFF6E827F : 0xFF364C4C);
                c.drawLine(0,-unit * .365f,0,-unit * (i % 3 == 0 ? .38f : .373f),line);
                c.rotate(30);
            }
        }
        // Pitch-class compass and orbital dust remain stationary in silence.
        line.setShader(null);
        for (int i = 0; i < 120; i++) {
            float r = unit * (.42f + .0012f * (i % 5));
            line.setStrokeWidth(px * (i % 10 == 0 ? 2 : .9f));
            line.setColor(i % 10 == 0 ? 0xFF82EEFF : 0x6A52769C);
            c.drawLine(0,-r,0,-r-unit*(i % 10 == 0 ? .024f : .007f),line);
            c.rotate(3);
        }
        for (int i=0; i<N; i++) {
            float f = unit * (.48f + ((i*73)%99) * .0067f);
            line.setColor(alpha(0xFFC3DCFF,.10f + .07f*(i%6)));
            c.drawCircle(f*x[i], f*y[i], px*(.55f + .22f*(i%4)),line);
        }
        int active = 0;
        float maxGlow = 0, energy = 0, weightedPitch = 0;
        for (int i = 0; i < notes.size(); i++) {
            NoteTimeline.Stroke s = notes.get(i);
            float level = s.glow(now);
            if (level < .01f) continue;
            active++;
            maxGlow = Math.max(maxGlow, level);
            energy += level * level;
            weightedPitch += s.key * level * level;
        }
        // One shared light field avoids a full-surface overdraw per chord tone.
        if (active > 0) {
            float mean = weightedPitch / energy;
            float size = root(mean) / .6f;
            c.save();
            c.scale(size, size);
            ink.ink.setShader(halo[Math.round(mean)]);
            ink.ink.setAlpha((int) (maxGlow * (active > 1 ? 125 : 97)));
            c.drawCircle(0,0,1,ink.ink);
            ink.ink.setShader(null);
            c.restore();
        }
        // Bound tessellation under dense pedal/reverb passages.
        int budget = Math.max(0, notes.size() - 18);
        long last = -1;
        for (int i = budget; i < notes.size(); i++) {
            NoteTimeline.Stroke s = notes.get(i);
            float t = (now - s.start) / (float) RIPPLE_MS;
            if (t >= .94f || s.start == last) continue;
            last = s.start;
            c.save();
            c.rotate(s.pitch * 30 - 90);
            float r = root(s.pitch) + unit * t * (.91f - .20f*t);
            float intensity = (1-t)*(1-t)*(.22f + .78f*s.peak);
            line.setShader(light[s.key]);
            line.setAlpha((int)(255 * intensity*.155f));
            line.setStrokeWidth(px*8);
            c.drawCircle(0,0,r,line);
            line.setAlpha((int)(255 * intensity));
            line.setStrokeWidth(px*1.45f);
            c.drawCircle(0,0,r,line);
            if (t < .62f) {
                line.setAlpha((int)(255 * intensity * (.45f - .72f*t)));
                line.setStrokeWidth(px*.86f);
                c.drawCircle(0,0,r - unit*.009f,line);
            }
            c.restore();
        }
        for (int i = 0; i < notes.size(); i++) {
            NoteTimeline.Stroke s = notes.get(i);
            float level = s.glow(now);
            if (level < .01f) continue;
            c.save();
            c.rotate(s.pitch * 30 - 90);
            float attack = Math.max(0, 1 - (now - s.start) / 330f);
            float r = root(s.pitch) * (1 + .10f * attack * level);
            line.setShader(light[s.key]);
            float gain = .15f + .85f * level;
            // Subsets of the same contours: another note need not redraw a
            // held note with an unrelated shape or double the geometry.
            int layers = active == 1 ? 33 : active == 2 ? 17 : active <= 4 ? 9 : 5;
            float gainAlpha = (.28f + .72f * s.level) * (level / s.level);
            for (int j = 0; j < layers; j++) {
                float u = j / (layers - 1f);
                float a = (float) Math.sin(2 * Math.PI * u);
                float b = (float) Math.cos(2 * Math.PI * u);
                float radius = r * (1 + (.38f*u-.19f) * gain);
                float strength = .24f + .47f * Math.abs(a);
                trace(c, radius, (.105f + .087f * b) * gain, .185f * a * gain,
                        (.135f*b + .05f*attack) * gain, 0, gainAlpha*strength);
            }
            trace(c, r, .13f * gain, 0, .035f*gain, 5, gainAlpha*.23f);
            trace(c, r, .13f * gain, 0, .035f*gain, 1.8f, gainAlpha);
            float marker = r * (1 + (.13f*shape[0] + .035f*fold[0]) * gain);
            ink.glow(c, s.key, marker,0,unit*.12f,unit*.105f,gainAlpha);
            line.setShader(null);
            line.setColor(alpha(ink.pearl[s.key],gainAlpha));
            line.setStrokeWidth(px*2.1f);
            c.drawCircle(marker,0,px*(1.3f+attack*3),line);
            c.restore();
        }
        c.restore();
    }

    private float root(float pitch) {
        return unit * (.139f + .166f * (pitch-21) / 87);
    }

    /** Fourier contours; the only motion is measured energy, pitch and attack age. */
    private void trace(Canvas c, float r, float a, float b, float d, float weight, float opacity) {
        if (opacity < .008f) return;
        int pos = 0;
        for (int i = 0; i < N; i++) {
            float radius = r * (1 + a*shape[i] + b*wave[i] + d*fold[i]);
            float u = x[i] * radius, v = y[i] * radius;
            if (i > 0) {
                segments[pos++] = u;
                segments[pos++] = v;
            }
            segments[pos++] = u;
            segments[pos++] = v;
        }
        segments[pos] = segments[0];
        segments[pos+1] = segments[1];
        line.setAlpha((int)(255 * opacity));
        line.setStrokeWidth(weight == 0 && unit > 1150 ? unit / 1100 : weight * px);
        c.drawLines(segments, line);
    }
}
