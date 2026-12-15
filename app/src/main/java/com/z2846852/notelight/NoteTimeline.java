package com.z2846852.notelight;

/**
 * One event per acoustic attack, independent of UI frame rate. An attack
 * survives a scene change but never a change of audio source or analysis mode.
 * All times are monotonic milliseconds on the UI thread.
 */
final class NoteTimeline {
    static final int FIRST = 21, LAST = 108, COUNT = LAST - FIRST + 1;
    static final int HISTORY_MS = 3200;
    static final int STALE_MS = 180;

    static final class Stroke {
        int key;
        long id, start, end, frame;
        float pitch, level, peak;

        boolean held() { return end < 0; }

        float glow(long now) {
            if (held()) return level;
            float remaining = Math.max(0, 1 - (now - end) / 260f);
            return level * remaining * remaining;
        }
    }

    // A little over 60 attacks/sec for a full waterfall. Never evict a held key.
    private final Stroke[] strokes = new Stroke[208];
    private final Stroke[] active = new Stroke[COUNT];
    private int size;
    private long frame, last = -1;

    NoteTimeline() {
        for (int i = 0; i < strokes.length; i++) strokes[i] = new Stroke();
    }

    int size() { return size; }
    Stroke get(int i) { return strokes[i]; }
    Stroke active(int key) { return active[key - FIRST]; }

    void clear() {
        java.util.Arrays.fill(active, null);
        size = 0;
        last = -1;
    }

    /** Consume a snapshot, not a stream of repeated note-on messages. */
    void accept(long now, int[] keys, float[] pitches, float[] levels, long[] ids, int length) {
        if (now < last) return;
        advance(now);
        last = now;
        frame++;
        for (int i = 0; i < length; i++) {
            int key = keys[i];
            if (key < FIRST || key > LAST || !(levels[i] > 0) || !Float.isFinite(pitches[i])) continue;
            float level = Math.min(1, levels[i]);
            Stroke s = active[key - FIRST];
            if (s == null || s.id != ids[i]) {
                if (s != null) release(s, now);
                if (size == strokes.length) {
                    int oldest = 0;
                    while (strokes[oldest].held()) oldest++;
                    recycle(oldest);
                }
                s = strokes[size++];
                active[key - FIRST] = s;
                s.key = key;
                s.id = ids[i];
                s.start = now;
                s.end = -1;
                s.pitch = pitches[i];
                s.level = s.peak = level;
            } else {
                s.pitch += .5f * (pitches[i] - s.pitch);
                s.level += (level > s.level ? .7f : .35f) * (level - s.level);
                s.peak = Math.max(s.peak, level);
            }
            s.frame = frame;
        }
        for (Stroke s : active) if (s != null && s.frame != frame) release(s, now);
    }

    /** A disconnected microphone cannot leave a stuck beam indefinitely. */
    void advance(long now) {
        if (last >= 0 && now - last >= STALE_MS) {
            for (Stroke s : active) if (s != null) release(s, last + STALE_MS);
        }
        for (int i = size - 1; i >= 0; i--) {
            Stroke s = strokes[i];
            if (!s.held() && now - s.end >= HISTORY_MS) recycle(i);
        }
    }

    private void release(Stroke s, long now) {
        active[s.key - FIRST] = null;
        s.end = now;
    }

    private void recycle(int i) {
        Stroke spare = strokes[i];
        size--;
        System.arraycopy(strokes, i + 1, strokes, i, size - i);
        strokes[size] = spare;
    }
}
