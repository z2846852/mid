package com.z2846852.notelight;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Locale;
import java.util.Random;

/** Full-screen performance canvas: 88-key anchor + light ribbons + particles. */
public final class VisualizerView extends View {
    public interface Actions { void toggleDemo(); void toggleMode(); void toggleScene(); }
    private Actions actions;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Random random = new Random(61);
    private final float[] levels = new float[88];
    private final long[] lastSeen = new long[88];
    private final long[] lastTriggered = new long[88];
    private final ArrayList<Ribbon> ribbons = new ArrayList<>();
    private final ArrayList<Spark> sparks = new ArrayList<>();
    private final float[] starX = new float[85], starY = new float[85], starSize = new float[85];
    private PitchAnalyzer.Mode analysisMode = PitchAnalyzer.Mode.POLY;
    private boolean demo;
    private int scene = 0;
    private long lastFrame = 0;
    private String message = "点击底部琴键也可以触发视觉效果";
    private long messageUntil = Long.MAX_VALUE;
    private String detected = "等待声音…";
    private double latestHz;
    private int[] active = new int[0];
    private float[] activeLevels = new float[0];
    private float scale = 1f;
    private final RectF rect = new RectF();

    private static final class Ribbon {
        int midi, color;
        float energy, sway;
        long born;
    }
    private static final class Spark {
        float x, y, vx, vy, life, radius;
        int color;
    }

    public VisualizerView(Context context) {
        super(context);
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
        for (int i = 0; i < starX.length; i++) {
            starX[i] = random.nextFloat();
            starY[i] = random.nextFloat() * 0.8f;
            starSize[i] = 0.4f + 1.7f * random.nextFloat();
        }
    }
    public void setActions(Actions actions) { this.actions = actions; }
    public void setDemo(boolean enabled) { demo = enabled; invalidate(); }
    public PitchAnalyzer.Mode nextAnalysisMode() {
        analysisMode = analysisMode == PitchAnalyzer.Mode.SOLO ? PitchAnalyzer.Mode.POLY : PitchAnalyzer.Mode.SOLO;
        resetNotes();
        return analysisMode;
    }
    public void nextScene() { scene = (scene + 1) % 3; invalidate(); }
    public void showMessage(String text) {
        message = text;
        messageUntil = SystemClock.uptimeMillis() + 4800;
        invalidate();
    }
    private void resetNotes() {
        for (int i = 0; i < 88; i++) { levels[i] = 0; lastSeen[i] = 0; }
        active = new int[0];
        detected = "等待声音…";
    }

    public void onNotes(PitchAnalyzer.Result result) {
        long now = SystemClock.uptimeMillis();
        active = result.notes;
        activeLevels = result.strengths;
        latestHz = result.frequency;
        if (active.length == 0) detected = result.rms < 0.008 ? "等待声音…" : "分析中…";
        else {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < active.length; i++) {
                if (i > 0) b.append("  ·  ");
                b.append(PitchAnalyzer.noteName(active[i]));
            }
            detected = b.toString();
        }
        for (int i = 0; i < active.length; i++) {
            int midi = active[i], idx = midi - 21;
            if (idx < 0 || idx >= 88) continue;
            float energy = Math.min(1f, Math.max(0.28f, activeLevels[i]));
            levels[idx] = Math.max(levels[idx], energy);
            lastSeen[idx] = now;
            if (now - lastTriggered[idx] > 240) {
                lastTriggered[idx] = now;
                emit(midi, energy, now);
            }
        }
        invalidate();
    }

    private void emit(int midi, float energy, long now) {
        Ribbon ribbon = new Ribbon();
        ribbon.born = now;
        ribbon.midi = midi;
        ribbon.energy = energy;
        ribbon.sway = random.nextFloat() * 2f - 1f;
        ribbon.color = noteColor(midi);
        ribbons.add(ribbon);
        if (ribbons.size() > 110) ribbons.remove(0);

        float x = pianoX(midi);
        int count = 6 + Math.round(energy * 9);
        for (int i = 0; i < count; i++) {
            Spark s = new Spark();
            s.x = x;
            s.y = 0.83f;
            s.vx = (random.nextFloat() - 0.5f) * (0.09f + 0.08f * energy);
            s.vy = -0.07f - random.nextFloat() * 0.19f;
            s.radius = 1f + random.nextFloat() * 2.7f;
            s.life = 0.65f + random.nextFloat() * 1.2f;
            s.color = ribbon.color;
            sparks.add(s);
        }
        while (sparks.size() > 450) sparks.remove(0);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        scale = w / 1000f;
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 1f / 60f : Math.min(0.050f, (now - lastFrame) / 1000f);
        lastFrame = now;
        background(c, w, h, now);
        drawSilk(c, w, h, now);
        drawConstellations(c, w, h, now);
        drawSparks(c, w, h, dt);
        drawPiano(c, w, h, now, dt);
        drawHud(c, w, h, now);
        postInvalidateOnAnimation();
    }

    private void background(Canvas c, int w, int h, long now) {
        c.drawColor(Color.rgb(5, 7, 21));
        float drift = (float) Math.sin(now / 5500.0) * 0.03f * w;
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(w * 0.47f + drift, h * 0.72f, w * 0.55f,
                new int[]{0x482F276C, 0x18192C53, 0x00050715}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(new RadialGradient(w * 0.75f, h * 0.38f, w * 0.32f,
                new int[]{0x242C7680, 0x00101226}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        for (int i = 0; i < starX.length; i++) {
            float pulse = (float) Math.sin(now / 1300.0 + i * 2.3);
            p.setColor(0xFFE1E8FF); p.setAlpha((int) (12 + 23 * (pulse + 1)));
            c.drawCircle(starX[i] * w, starY[i] * h, starSize[i] * scale * 0.55f, p);
        }
    }

    private void drawSilk(Canvas c, int w, int h, long now) {
        Iterator<Ribbon> it = ribbons.iterator();
        while (it.hasNext()) {
            Ribbon r = it.next();
            float age = (now - r.born) / 1000f;
            if (age > 4.4f) { it.remove(); continue; }
            float t = age / 4.4f;
            float x = pianoX(r.midi) * w;
            float y = h * 0.83f;
            float peak = h * (0.64f - 0.53f * Math.min(1f, age / 2.1f));
            float sweep = (float) Math.sin(age * 1.35 + r.midi * 0.37) * w * 0.055f + r.sway * w * 0.05f * t;
            path.reset();
            path.moveTo(x, y);
            path.cubicTo(x + sweep * 0.2f, h * 0.65f, x - sweep * 0.45f,
                    h * 0.44f, x + sweep, peak);
            float fade = (float) Math.pow(1f - t, 1.25f) * r.energy;
            if (scene == 2) fade *= 0.65f;
            stroke(c, path, r.color, fade, 17 * scale, 0.11f);
            stroke(c, path, r.color, fade, 6 * scale, 0.34f);
            stroke(c, path, 0xFFE8F7FF, fade, 1.3f * scale, 0.76f);
            if (scene == 1 && age < 2.6f) {
                // Nebula variant: a soft luminous bloom near the emerging tip.
                p.setStyle(Paint.Style.FILL);
                p.setShader(new RadialGradient(x + sweep, peak, 33 * scale,
                        new int[]{withAlpha(r.color, (int) (85 * fade)), 0x00000000},
                        null, Shader.TileMode.CLAMP));
                c.drawCircle(x + sweep, peak, 33 * scale, p);
                p.setShader(null);
            }
        }
    }

    private void drawConstellations(Canvas c, int w, int h, long now) {
        if (scene == 0) return;
        int n = Math.min(active.length, 5);
        if (n < 2) return;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                float x1 = pianoX(active[i]) * w, x2 = pianoX(active[j]) * w;
                float y1 = h * (0.44f + 0.05f * (float) Math.sin(now / 710.0 + i));
                float y2 = h * (0.44f + 0.05f * (float) Math.sin(now / 750.0 + j));
                int col = noteColor(active[i]);
                p.setColor(withAlpha(col, 55)); p.setStrokeWidth(1.8f * scale);
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(x1, y1, x2, y2, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(withAlpha(0xFFE2EDFF, 170));
                c.drawCircle(x1, y1, 2.8f * scale, p);
            }
        }
    }

    private void drawSparks(Canvas c, int w, int h, float dt) {
        p.setStyle(Paint.Style.FILL);
        Iterator<Spark> it = sparks.iterator();
        while (it.hasNext()) {
            Spark s = it.next();
            s.life -= dt;
            if (s.life <= 0) { it.remove(); continue; }
            s.x += s.vx * dt;
            s.y += s.vy * dt;
            s.vx *= (1f - 0.28f * dt);
            s.vy -= dt * 0.004f;
            int alpha = (int) (Math.min(1f, s.life) * 195);
            p.setColor(withAlpha(s.color, alpha));
            c.drawCircle(s.x * w, s.y * h, s.radius * scale, p);
        }
    }

    private void drawPiano(Canvas c, int w, int h, long now, float dt) {
        float left = w * 0.045f, right = w * 0.955f;
        float y = h * 0.845f, bottom = h * 0.96f;
        float keyW = (right - left) / 52f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xB0080A19);
        rect.set(left - 7f * scale, y - 14f * scale, right + 7f * scale, bottom + 8f * scale);
        c.drawRoundRect(rect, 7f * scale, 7f * scale, p);
        p.setShader(new LinearGradient(0, y, 0, bottom,
                new int[]{0xFF1B2139, 0xFF0E1023}, null, Shader.TileMode.CLAMP));
        p.setStyle(Paint.Style.FILL);
        for (int wi = 0; wi < 52; wi++) {
            float x = left + wi * keyW;
            rect.set(x + .5f * scale, y, x + keyW - .5f * scale, bottom);
            c.drawRoundRect(rect, 2f * scale, 2f * scale, p);
        }
        p.setShader(null);
        // Black keys are layered on top, as on a real piano.
        int whiteSeen = 0;
        for (int midi = 21; midi <= 108; midi++) {
            boolean black = isBlack(midi);
            if (!black) { whiteSeen++; continue; }
            float x = left + whiteSeen * keyW;
            p.setColor(0xFF060913);
            rect.set(x - keyW * 0.32f, y, x + keyW * 0.32f, y + (bottom - y) * 0.65f);
            c.drawRoundRect(rect, 2f * scale, 2f * scale, p);
        }
        // Notes are visually anchored in the keyboard; no false full-width spectrum bars.
        for (int idx = 0; idx < 88; idx++) {
            if (now - lastSeen[idx] > 100) levels[idx] *= (float) Math.pow(0.90, dt * 60);
            float value = levels[idx];
            if (value < 0.025f) { levels[idx] = 0; continue; }
            int midi = idx + 21;
            float x = pianoX(midi) * w;
            int col = noteColor(midi);
            p.setColor(withAlpha(col, (int) (65 + 140 * value)));
            p.setShader(new RadialGradient(x, y, 18f * scale * (1f + value),
                    new int[]{withAlpha(col, (int)(120 * value)), 0x00000000}, null, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, 18f * scale * (1f + value), p);
            p.setShader(null);
            p.setColor(withAlpha(col, (int) (85 + 130 * value)));
            float keyWidth = isBlack(midi) ? keyW * 0.5f : keyW * 0.83f;
            c.drawRoundRect(x - keyWidth / 2f, y, x + keyWidth / 2f,
                    isBlack(midi) ? y + (bottom - y) * 0.6f : bottom,
                    2f * scale, 2f * scale, p);
        }
        p.setColor(0x559CCAFF);
        c.drawRect(left, y - 1f * scale, right, y + 1f * scale, p);
        p.setColor(0xAA8D96B3);
        p.setTextSize(9f * scale);
        p.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        for (int midi : new int[]{24, 36, 48, 60, 72, 84, 96, 108}) {
            c.drawText(PitchAnalyzer.noteName(midi), pianoX(midi) * w - 9f * scale,
                    bottom + 16f * scale, p);
        }
    }

    private void drawHud(Canvas c, int w, int h, long now) {
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setTypeface(android.graphics.Typeface.create("sans-serif-light", 0));
        p.setColor(0xFFE1E8FF); p.setTextSize(23f * scale);
        c.drawText("NOTE / LIGHT", w * .046f, h * .107f, p);
        p.setTextSize(10.5f * scale); p.setColor(0xFF7B91B8);
        c.drawText("88-KEY AUDIO REACTIVE CANVAS", w * .047f, h * .158f, p);
        p.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        p.setTextSize(17f * scale); p.setColor(0xFFDCE9FF);
        c.drawText(detected, w * .047f, h * .265f, p);
        p.setTextSize(11f * scale); p.setColor(0xFF7F93BC);
        String hz = latestHz > 0 && active.length > 0
                ? String.format(Locale.US, "%.1f Hz", latestHz) : "";
        c.drawText(hz, w * .047f, h * .310f, p);
        drawPill(c, w * .615f, h * .048f, w * .111f, h * .091f, demo ? "DEMO" : "MIC LIVE", demo);
        drawPill(c, w * .740f, h * .048f, w * .104f, h * .091f,
                analysisMode == PitchAnalyzer.Mode.SOLO ? "SOLO" : "CHORD*", false);
        drawPill(c, w * .858f, h * .048f, w * .096f, h * .091f,
                scene == 0 ? "TRAIL" : scene == 1 ? "NEBULA" : "LINK", false);
        p.setTextSize(9.5f * scale); p.setColor(0xFF6E7F9F);
        String foot = analysisMode == PitchAnalyzer.Mode.POLY
                ? "* CHORD MODE: experimental spectral multi-note detection"
                : "SOLO MODE: YIN fundamental tracking";
        c.drawText(foot, w * .046f, h * .806f, p);
        if (now < messageUntil) {
            p.setTextSize(10f * scale); p.setColor(0xFF91B7D5);
            c.drawText(message, w * .046f, h * .745f, p);
        }
    }

    private void drawPill(Canvas c, float x, float y, float width, float height, String text, boolean selected) {
        p.setColor(selected ? 0xAA234B67 : 0x9C171D32);
        p.setStyle(Paint.Style.FILL);
        rect.set(x, y, x + width, y + height);
        c.drawRoundRect(rect, height * .47f, height * .47f, p);
        p.setColor(selected ? 0xFF87EDF7 : 0xFFC7D4F1);
        p.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        p.setTextSize(10.3f * scale);
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText(text, x + width / 2f, y + height * .64f, p);
        p.setTextAlign(Paint.Align.LEFT);
    }

    private void stroke(Canvas c, Path path, int color, float intensity, float width, float alphaFactor) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(width);
        p.setColor(withAlpha(color, (int) (Math.min(1f, intensity * alphaFactor) * 255)));
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    private static int withAlpha(int c, int a) {
        return (Math.max(0, Math.min(255, a)) << 24) | (c & 0xFFFFFF);
    }
    private static int noteColor(int midi) {
        float t = Math.max(0, Math.min(1, (midi - 36f) / 60f));
        int low = 0xFF43D8E8, high = 0xFFBE80FF;
        int r = (int) (Color.red(low) * (1 - t) + Color.red(high) * t);
        int g = (int) (Color.green(low) * (1 - t) + Color.green(high) * t);
        int b = (int) (Color.blue(low) * (1 - t) + Color.blue(high) * t);
        return Color.rgb(r, g, b);
    }
    private static boolean isBlack(int midi) {
        int p = Math.floorMod(midi, 12);
        return p == 1 || p == 3 || p == 6 || p == 8 || p == 10;
    }
    /** Return unit horizontal position in [0,1] mapped to a physical 52-white-key layout. */
    private static float pianoX(int midi) {
        int whites = 0;
        for (int m = 21; m < midi; m++) if (!isBlack(m)) whites++;
        float unit = isBlack(midi) ? whites : whites + 0.5f;
        return 0.045f + unit / 52f * 0.91f;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() != MotionEvent.ACTION_DOWN) return true;
        float x = event.getX() / Math.max(1f, getWidth());
        float y = event.getY() / Math.max(1f, getHeight());
        if (y < .18f && x > .605f && actions != null) {
            if (x < .733f) actions.toggleDemo();
            else if (x < .854f) actions.toggleMode();
            else actions.toggleScene();
            return true;
        }
        if (y >= .82f) {
            int best = 60;
            float distance = Float.MAX_VALUE;
            for (int midi = 21; midi <= 108; midi++) {
                float d = Math.abs(pianoX(midi) - x);
                if (d < distance) { best = midi; distance = d; }
            }
            // Manual note triggering is a visual test tool; microphone stays active.
            onNotes(new PitchAnalyzer.Result(new int[]{best}, new float[]{0.92f},
                    PitchAnalyzer.midiToHz(best), 1.0, .1));
            return true;
        }
        return true;
    }
}
