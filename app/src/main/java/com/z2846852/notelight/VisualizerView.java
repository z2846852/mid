package com.z2846852.notelight;

import android.content.Context;
import android.graphics.Canvas;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/** A single immersive surface. No timer animates an empty microphone. */
final class VisualizerView extends View {
    private static final int[][][] DEMOS = {
            {{48},{55},{60},{64},{67},{72},{76},{72},{50},{57},{62},{65},{69},{74},{77},{74}},
            {{48,55,60,64,72},{52,59,64,67,76},{45,57,60,64,79},{41,57,60,65,77},{43,55,59,62,74}},
            {{72},{74},{76},{79},{76},{74},{72},{67},{69},{72},{71},{67},{60},{64},{67},{72}}
    };
    private static final int[] INTERVALS = {255,745,380};

    private final NoteTimeline notes = new NoteTimeline();
    private final PianoRoll piano;
    private final Resonance rings;
    private final StageControls controls;
    private final int[] keys = new int[8];
    private final float[] pitches = new float[8], levels = new float[8];
    private final long[] ids = new long[8];
    private int pattern = -1, count;
    private boolean projecting, circular, playing, touching;
    private long demoStart, demoBeat, lastLive = -1;

    VisualizerView(Context context, StageControls controls) {
        super(context);
        StageInk ink = new StageInk();
        this.controls = controls;
        piano = new PianoRoll(ink);
        rings = new Resonance(ink);
        setContentDescription("轻触画面切换投影");
        setKeepScreenOn(true);
    }

    void setRunning(boolean enabled) {
        playing = enabled;
        clear();
    }

    void setScene(boolean rings) {
        circular = rings;
        if (touching) clear();
        invalidate();
    }

    void setProjecting(boolean enabled) {
        projecting = enabled;
        if (!enabled) controls.idle();
        if (touching) clear();
        invalidate();
    }

    void setDemo(int index) {
        pattern = index;
        clear();
    }

    void clear() {
        notes.clear();
        piano.lead = -1;
        lastLive = -1;
        count = 0;
        touching = false;
        demoStart = SystemClock.uptimeMillis();
        demoBeat = -1;
        controls.idle();
        invalidate();
    }

    void onNotes(PitchAnalyzer.Result s, long time) {
        if (!playing || pattern >= 0 || touching) return;
        boolean visible = notes.size() > 0 || s.notes.length > 0;
        piano.lead = s.mode == PitchAnalyzer.Mode.MELODY && s.notes.length > 0 ? s.notes[0] : -1;
        notes.accept(time, s.notes, s.pitches, s.strengths, s.onsetIds, s.notes.length);
        lastLive = s.notes.length == 0 ? -1 : time;
        if (!projecting) controls.live(s, time);
        if (visible) invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        super.onSizeChanged(w, h, oldWidth, oldHeight);
        if (w > 0 && h > 0) piano.resize(w, h);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        c.drawColor(0xFF060B1C);
        if (!playing || getWidth() == 0 || getHeight() == 0) return;
        long now = SystemClock.uptimeMillis();
        if (pattern >= 0) playPhrase(now);
        if (touching || pattern >= 0) {
            piano.lead = -1;
            for (int i = 0; i < count; i++) piano.lead = Math.max(piano.lead, keys[i]);
            notes.accept(now, keys, pitches, levels, ids, count);
        }
        notes.advance(now);
        if (lastLive >= 0 && now - lastLive >= NoteTimeline.STALE_MS) {
            lastLive = -1;
            controls.idle();
        }
        if (circular) {
            int reserved = projecting ? 0 : Math.min(getHeight()/3, controls.getHeight());
            c.save();
            c.translate(0,reserved);
            rings.draw(c, getWidth(), getHeight() - reserved, notes, now, projecting);
            c.restore();
        } else {
            piano.header = projecting ? 0 : controls.getHeight();
            piano.draw(c, notes, now, projecting);
        }
        if (touching || pattern >= 0 || notes.size() > 0) postInvalidateOnAnimation();
    }

    private void playPhrase(long now) {
        int interval = INTERVALS[pattern];
        long elapsed = now - demoStart;
        long beat = elapsed / interval;
        if (beat != demoBeat) {
            demoBeat = beat;
            int[][] phrase = DEMOS[pattern];
            int[] chord = phrase[(int) (beat % phrase.length)];
            count = chord.length;
            for (int i = 0; i < count; i++) {
                keys[i] = chord[i];
                pitches[i] = keys[i];
                ids[i] = beat;
                levels[i] = (beat % 4 == 0 ? .96f : .79f) - i * .07f;
            }
            if (!projecting) controls.preview(keys, count, true);
        } else if (elapsed % interval > interval * .8f && count > 0) {
            count = 0;
            controls.idle();
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN && !projecting && !circular && pattern < 0
                && piano.board.hit(e.getX(),e.getY()) >= 0) touching = true;
        if (!touching) return super.onTouchEvent(e);
        lastLive = -1;
        count = 0;
        if (action != MotionEvent.ACTION_CANCEL && action != MotionEvent.ACTION_UP) {
            for (int i = 0; i < e.getPointerCount() && count < keys.length; i++) {
                if (action == MotionEvent.ACTION_POINTER_UP && i == e.getActionIndex()) continue;
                int key = piano.board.hit(e.getX(i),e.getY(i));
                if (key < 0) continue;
                boolean duplicate = false;
                for (int j = 0; j < count; j++) if (keys[j] == key) duplicate = true;
                if (duplicate) continue;
                keys[count] = key;
                pitches[count] = key;
                levels[count] = .9f;
                ids[count++] = -1;
            }
        } else {
            touching = false;
        }
        notes.accept(SystemClock.uptimeMillis(), keys, pitches, levels, ids, count);
        if (count > 0) controls.preview(keys,count,false);
        else controls.idle();
        invalidate();
        return true;
    }
}
