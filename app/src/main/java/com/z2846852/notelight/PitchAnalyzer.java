package com.z2846852.notelight;

import java.util.Arrays;

/**
 * Offline, streaming pitch estimator. SOLO measures periodicity (YIN-style
 * normalized differences); POLY estimates a small set of piano fundamentals
 * by explaining recent spectral peaks. Neither path synthesizes missing events.
 */
public final class PitchAnalyzer {
    public static final int SAMPLE_RATE = 22050;
    public static final int FFT_SIZE = 8192;
    public static final int HOP_SIZE = 512;
    private static final int FAST_SIZE = 2048, PEAKS = 48;
    private static final int FIRST = 21, LAST = 108, MAX_NOTES = 6;
    private static final double GATE = .0015; // -56.5 dBFS; DC excluded
    private static final double TWO_PI = 2 * Math.PI;
    private static final double SEMITONES = 12 / Math.log(2);
    private static final String[] NAMES = {"C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B"};

    public enum Mode { SOLO, POLY, MELODY, ENSEMBLE }

    /** One coherent snapshot. A disappeared key is released. A new ID is an
     * attack, even if its key is the same as in the preceding snapshot. */
    public static final class Result {
        public final Mode mode;
        public final int[] notes;      // stable MIDI keys, strongest first
        public final float[] strengths; // signal level, NOT probability
        public final float[] pitches;  // measured, continuous MIDI (e.g. 69.23)
        public final long[] onsetIds;
        public final double frequency; // measured lead Hz, zero on release
        public final double confidence; // lead tonal evidence 0..1
        public final double rms;        // latest hop, not the whole bass window

        Result(Mode mode, int[] notes, float[] strengths, float[] pitches, long[] onsetIds,
               double frequency, double confidence, double rms) {
            this.mode = mode;
            this.notes = notes;
            this.strengths = strengths;
            this.pitches = pitches;
            this.onsetIds = onsetIds;
            this.frequency = frequency;
            this.confidence = confidence;
            this.rms = rms;
        }
    }

    public static double midiToHz(int midi) { return hz(midi); }

    public static int hzToMidi(double hz) {
        if (hz <= 0 || !Double.isFinite(hz)) throw new IllegalArgumentException("Invalid frequency");
        return (int) Math.round(midi(hz));
    }

    private static double hz(double midi) { return 440 * Math.pow(2, (midi - 69) / 12); }
    private static double midi(double hz) { return 69 + SEMITONES * Math.log(hz / 440); }
    private static double clamp(double x) { return Math.max(0, Math.min(1, x)); }

    public static String noteName(int midi) {
        return NAMES[Math.floorMod(midi, 12)] + (Math.floorDiv(midi, 12) - 1);
    }

    private final Voice voice = new Voice();
    private final Piano piano = new Piano();
    private final Track[] keys = new Track[LAST + 1];
    private final int[] ranking = new int[8];
    private Mode lastMode;
    private long serial;
    private int available, attackWindow, lead = -1;
    private double lastRms;

    public PitchAnalyzer() {
        for (int n = FIRST; n <= LAST; n++) keys[n] = new Track();
    }

    public void reset() {
        for (int n = FIRST; n <= LAST; n++) keys[n].clear();
        piano.upper.reset();
        lastMode = null;
        lastRms = 0;
        available = attackWindow = 0;
        lead = -1;
    }

    /** Each call advances HOP_SIZE samples. Supply the most recent FFT_SIZE
     * mono samples, oldest first; zero-pad on startup, don't wait for 8192. */
    public Result analyze(float[] samples, Mode mode) {
        if (samples == null || samples.length != FFT_SIZE || mode == null)
            throw new IllegalArgumentException("Expected " + FFT_SIZE + " samples and a mode");
        if (mode != lastMode) reset();
        lastMode = mode;
        double rms = acRms(samples, FFT_SIZE);
        if (!Double.isFinite(rms) || rms < GATE) {
            if (available != 0) reset();
            return empty(mode, Double.isFinite(rms) ? rms : 0);
        }
        if (available == 0) {
            // Also accept callers with an already filled analysis window.
            available = HOP_SIZE;
            while (available < FFT_SIZE && acRms(samples, FFT_SIZE - available) >= GATE)
                available += HOP_SIZE;
        } else {
            // A large re-attack makes the old/new window discontinuous. Start
            // the piano FFT at that edge instead of briefly losing the key.
            available = mode != Mode.SOLO && rms > lastRms * 4 ? HOP_SIZE
                    : Math.min(FFT_SIZE, available + HOP_SIZE);
        }
        for (int n = FIRST; n <= LAST; n++) keys[n].level = 0;
        if (mode == Mode.SOLO) voice.detect(samples, rms);
        else piano.detect(samples);
        if (rms > lastRms * 1.55) attackWindow = 3;
        else if (attackWindow > 0) attackWindow--;
        Result result = track(mode, rms);
        lastRms = rms;
        return result;
    }

    private static double acRms(float[] samples, int end) {
        double mean = 0, total = 0;
        for (int i = end - HOP_SIZE; i < end; i++) {
            double x = samples[i];
            mean += x;
            total += x * x;
        }
        mean /= HOP_SIZE;
        return Math.sqrt(Math.max(0, total / HOP_SIZE - mean * mean));
    }

    private static final int[] NO_KEYS = new int[0];
    private static final long[] NO_ATTACKS = new long[0];
    private static final float[] NO_LEVELS = new float[0];

    private static Result empty(Mode mode, double rms) {
        return new Result(mode, NO_KEYS, NO_LEVELS, NO_LEVELS, NO_ATTACKS, 0, 0, rms);
    }

    /** Exactly one input hop per call; the same path is exercised by JVM
     * tests and AudioRecord. Handles both native and fallback sample rates. */
    public static final class PcmStream {
        private final PitchAnalyzer analyzer = new PitchAnalyzer();
        private final float[] window = new float[FFT_SIZE];
        private final boolean downsample;
        private final float[] history = new float[15];
        private Mode previous;

        public PcmStream(int rate) {
            if (rate != SAMPLE_RATE && rate != 2 * SAMPLE_RATE)
                throw new IllegalArgumentException("Unsupported sample rate");
            downsample = rate == 2 * SAMPLE_RATE;
        }

        public Result accept(short[] pcm, Mode mode) {
            if (pcm.length != HOP_SIZE * (downsample ? 2 : 1))
                throw new IllegalArgumentException("Expected exactly one hop");
            if (mode != previous) {
                Arrays.fill(window, 0);
                Arrays.fill(history, 0);
                previous = mode;
            }
            int tail = FFT_SIZE - HOP_SIZE;
            System.arraycopy(window, HOP_SIZE, window, 0, tail);
            for (int i = 0; i < HOP_SIZE; i++)
                window[tail + i] = downsample ? pair(pcm[2 * i], pcm[2 * i + 1]) : pcm[i] / 32768f;
            return analyzer.analyze(window, mode);
        }

        // 15-tap Hamming-windowed half-band FIR. Filter across hop boundaries
        // before discarding alternate samples to avoid folding high frequencies.
        private float pair(short a, short b) {
            float[] x = history;
            System.arraycopy(x, 2, x, 0, 13);
            x[13] = a;
            x[14] = b;
            return (.50187292f * x[7] + .30494752f * (x[6] + x[8])
                    - .06841178f * (x[4] + x[10]) + .01617925f * (x[2] + x[12])
                    - .00365145f * (x[0] + x[14])) / 32768f;
        }
    }

    private static final class Track {
        double level, pitch, evidence;
        double previous, filtered, strength;
        int votes, missed, age;
        long id;

        void clear() {
            id = 0;
            votes = missed = age = 0;
            previous = strength = 0;
        }

        void hear(double measured, double amplitude, double confidence) {
            level = amplitude;
            pitch = measured;
            evidence = confidence;
        }
    }

    private Result track(Mode mode, double rms) {
        int count = 0;
        int limit = mode == Mode.SOLO ? 1 : mode == Mode.ENSEMBLE ? 8 : MAX_NOTES;
        for (int n = FIRST; n <= LAST; n++) {
            Track t = keys[n];
            if (t.level > 0) {
                // Confirm new keys over two hops. Short non-tonal attacks and
                // single-frame octave errors shouldn't light the stage.
                t.missed = 0;
                if (t.id == 0 && ++t.votes < (enhanced() && n < 60 ? 3 : 2)) continue;
                boolean attack = t.id == 0 || (t.age >= 4 && t.level > t.previous * 1.85
                        && (attackWindow > 0 || enhanced() && piano.upper.strike[n]) && t.level > .004);
                if (attack) {
                    t.id = ++serial;
                    t.age = 0;
                }
                t.age++;
                t.previous = t.level;
                t.filtered = attack ? t.pitch : t.filtered + .78 * (t.pitch - t.filtered);
                double power = clamp((61 + 20 * Math.log10(t.level)) / 53);
                t.strength = attack ? power : t.strength + (power - t.strength)
                        * (power > t.strength ? .8 : .52);
            } else {
                if (t.id == 0 || ++t.missed >= 2) {
                    t.clear();
                    continue;
                }
                t.strength *= .55;
                t.evidence *= .55;
            }
            int insert = count;
            while (insert > 0 && keys[ranking[insert - 1]].strength < t.strength) insert--;
            // A sustained, louder chord must not exhaust the last melody slot.
            if (insert >= limit && mode == Mode.MELODY && n >= 60 && t.missed == 0
                    && (t.age < 5 || n == lead)) insert = limit - 1;
            if (insert >= limit) continue;
            if (count < limit) count++;
            for (int j = count - 1; j > insert; j--) ranking[j] = ranking[j - 1];
            ranking[insert] = n;
        }
        if (mode == Mode.MELODY && count > 0) {
            // Prefer a recently attacked high key, not an older high pedal tail.
            int newest = Integer.MAX_VALUE, best = 0;
            for (int i = 0; i < count; i++) {
                Track k = keys[ranking[i]];
                if (k.missed == 0 && ranking[i] >= 60) newest = Math.min(newest, k.age);
            }
            for (int i = 0; i < count; i++) {
                Track k = keys[ranking[i]];
                if (k.missed == 0 && (newest == Integer.MAX_VALUE || k.age <= newest + 3)
                        && (keys[ranking[best]].missed != 0 || ranking[i] > ranking[best]
                        || newest != Integer.MAX_VALUE && keys[ranking[best]].age > newest + 3)) best = i;
            }
            int key = ranking[best];
            System.arraycopy(ranking, 0, ranking, 1, best);
            ranking[0] = key;
        }
        lead = count == 0 ? -1 : ranking[0];
        if (count == 0) return empty(mode, rms);
        int[] notes = Arrays.copyOf(ranking, count);
        long[] ids = new long[count];
        float[] levels = new float[count], pitches = new float[count];
        for (int i = 0; i < count; i++) {
            Track t = keys[notes[i]];
            ids[i] = t.id;
            levels[i] = (float) t.strength;
            pitches[i] = (float) t.filtered;
        }
        return new Result(mode, notes, levels, pitches, ids, hz(keys[lead].filtered),
                keys[lead].evidence, rms);
    }

    private final class Voice {
        // A fixed recent comparison interval makes the dip depths comparable
        // across lags. Include A0 and C8, not just typical singer registers.
        private final double[] difference = new double[842];
        private final double[] normalized = new double[842];

        void detect(float[] x, double rms) {
            int width = Math.min(HOP_SIZE, available * 2 / 3);
            int max = Math.min(difference.length - 1, available - width);
            double sum = 0;
            for (int lag = 1; lag <= max; lag++) {
                double error = 0;
                for (int j = FFT_SIZE - width; j < FFT_SIZE; j++) {
                    double d = x[j] - x[j - lag];
                    error += d * d;
                }
                difference[lag] = error;
                sum += error;
                normalized[lag] = sum <= 1e-15 ? 1 : error * lag / sum;
            }
            int best = -1;
            double depth = .24;
            for (int k = 5; k < max; k++) {
                double d = normalized[k];
                double left = normalized[k - 1], right = normalized[k + 1];
                if (d > left || d >= right) continue;
                // Compare the estimated dip, not the nearest integer lag:
                // a high voice at a half-sample period can look more periodic
                // one octave below simply because that lag is an integer.
                d = Math.max(0, d - (left - right) * (left - right) / (8 * (left + right - 2 * d)));
                if (d >= depth) continue;
                // Prefer the first convincing period, but allow a much deeper
                // multiple to correct a dominant second/third harmonic.
                if (best > 0) {
                    int multiple = (int) Math.round((double) k / best);
                    if (best < 20 || multiple < 2 || multiple > 4 || Math.abs(k - multiple * best) > 3
                            || d > depth * .5 || depth - d < .045) continue;
                }
                best = k;
                depth = d;
                if (d < .045) break;
            }
            if (best < 0) return;
            double a = difference[best - 1], b = difference[best], c = difference[best + 1];
            double delta = (a - c) / (2 * Math.max(1e-15, a + c - 2 * b));
            double pitch = midi(SAMPLE_RATE / (best + Math.max(-.5, Math.min(.5, delta))));
            int note = (int) Math.round(pitch);
            // Hysteresis is applied to the key, never to the actual pitch.
            if (lead >= FIRST && Math.abs(pitch - lead) < .65) note = lead;
            if (note >= FIRST && note <= LAST) keys[note].hear(pitch, rms, 1 - depth);
        }
    }

    /** Windowed peaks with log-parabolic interpolation. Buffers are reused
     * across all analysis hops. The short window is authoritative for time. */
    private static final class Spectrum {
        final int size;
        final double[] re, im, hann, mag;
        final double[] frequency = new double[PEAKS], amplitude = new double[PEAKS];
        int count;
        double frameRms;
        final double[] top = new double[8];

        Spectrum(int size) {
            this.size = size;
            re = new double[size];
            im = new double[size];
            mag = new double[size / 2 + 1];
            hann = new double[size];
            for (int i = 0; i < size; i++) hann[i] = .5 - .5 * Math.cos(TWO_PI * i / size);
        }

        void analyze(float[] samples, int length) {
            int start = FFT_SIZE - length;
            double mean = 0;
            for (int i = start; i < FFT_SIZE; i++) mean += samples[i];
            mean /= length;
            for (int i = 0; i < length; i++)
                re[i] = (samples[start + i] - mean) * hann[i * size / length];
            Arrays.fill(re, length, size, 0);
            Arrays.fill(im, 0);
            fftInPlace(re, im);
            double strongest = 0;
            double power = 0;
            for (int k = 0; k < mag.length; k++) {
                mag[k] = 4.0 / length * Math.sqrt(re[k] * re[k] + im[k] * im[k]);
                if (k > 0) {
                    strongest = Math.max(strongest, mag[k]);
                    power += mag[k] * mag[k];
                }
            }
            count = 0;
            frameRms = Math.sqrt(power * length / (3 * size));
            if (!Double.isFinite(frameRms) || frameRms <= 0 || strongest < frameRms * .24) return;
            Arrays.fill(top, 0);
            double floor = Math.max(strongest * .05, frameRms * .065);
            for (int k = 1; k < mag.length - 1; k++) {
                if (mag[k] < floor || mag[k] < mag[k - 1] || mag[k] <= mag[k + 1]) continue;
                double a = Math.log(mag[k - 1] + 1e-15), b = Math.log(mag[k]), c = Math.log(mag[k + 1] + 1e-15);
                double delta = .5 * (a - c) / (a + c - 2 * b);
                double f = (k + delta) * SAMPLE_RATE / size;
                if (f < 25 || f > 10000) continue;
                double amp = Math.exp(b - .25 * (a - c) * delta);
                if (amp > top[0]) {
                    int t = 0;
                    while (t < top.length - 1 && amp > top[t + 1]) {
                        top[t] = top[t + 1];
                        t++;
                    }
                    top[t] = amp;
                }
                int pos = count;
                if (pos == frequency.length) {
                    pos = 0;
                    for (int j = 1; j < count; j++)
                        if (amplitude[j] < amplitude[pos]) pos = j;
                    if (amplitude[pos] >= amp) continue;
                } else count++;
                frequency[pos] = f;
                amplitude[pos] = amp;
            }
            // Reject wide-band transients and coloured room noise: distinct
            // peaks must explain a substantial share of the window energy.
            double tonal = 0;
            for (double a : top) tonal += a * a;
            if (tonal * size < power * length * .38) count = 0;
        }
    }

    private boolean enhanced() {
        return lastMode == Mode.MELODY || lastMode == Mode.ENSEMBLE;
    }

    private final class Piano {
        private final UpperVoice upper = new UpperVoice();
        private static final int PARTIALS = 10;
        private final Spectrum fast = new Spectrum(FAST_SIZE);
        private final Spectrum bass = new Spectrum(FFT_SIZE);
        private final double[] harmonics = new double[PARTIALS + 1];
        private final double[] weights = new double[PARTIALS + 1];
        private final double[] amp = new double[2 * PEAKS], pitch = new double[2 * PEAKS];
        private final boolean[] refined = new boolean[PEAKS];
        private final double[] original = new double[LAST + 1];
        private final int[][] match = new int[LAST + 1][PARTIALS + 1];
        private int count;

        Piano() {
            for (int h = 1; h <= PARTIALS; h++) {
                harmonics[h] = SEMITONES * Math.log(h);
                weights[h] = 1 / Math.sqrt(h);
            }
        }

        void detect(float[] samples) {
            if (available < 2 * HOP_SIZE) return;
            fast.analyze(samples, Math.min(available, FAST_SIZE));
            double rms = fast.frameRms;
            if (fast.count == 0) return;
            if (enhanced()) upper.observe(fast);
            count = 0;
            Arrays.fill(refined, false);
            // Sharpen only bass peaks backed by the latest short spectrum.
            // An old bass note in the 372 ms window cannot light a key alone.
            if (available > FAST_SIZE) {
                bass.analyze(samples, available);
                for (int j = 0; j < bass.count; j++) {
                    double f = bass.frequency[j];
                    if (f > 205) continue;
                    boolean backed = false;
                    for (int i = 0; i < fast.count; i++) {
                        if (Math.abs(f - fast.frequency[i]) > 10.5) continue;
                        double a = Math.min(bass.amplitude[j], fast.amplitude[i]);
                        if (a < fast.amplitude[i] * .15) continue;
                        if (Math.abs(f - fast.frequency[i]) < 4)
                            a = Math.max(a, fast.amplitude[i] * .85);
                        backed = refined[i] = true;
                        peak(f, a);
                        break;
                    }
                    // Two close bass keys may merge in the short FFT. Keep a
                    // resolved peak only while energy remains at its own bin.
                    if (!backed) {
                        int bin = (int) Math.round(f * FAST_SIZE / SAMPLE_RATE);
                        double a = Math.min(bass.amplitude[j], fast.mag[bin]);
                        if (a > rms * .18) peak(f, a);
                    }
                }
            }
            for (int i = 0; i < fast.count; i++)
                if (!refined[i]) peak(fast.frequency[i], fast.amplitude[i]);
            for (int note = FIRST; note <= LAST; note++) Arrays.fill(match[note], -1);
            for (int i = 0; i < count; i++) {
                for (int h = 1; h <= PARTIALS; h++) {
                    int note = (int) Math.round(pitch[i] - harmonics[h]);
                    if (note < FIRST) break;
                    if (note > LAST) continue;
                    int j = match[note][h];
                    if (j < 0 || amp[j] < amp[i]) match[note][h] = i;
                }
            }
            double minScore = rms * .17;
            int passes = lastMode == Mode.ENSEMBLE ? 8 : MAX_NOTES;
            for (int pass = 0; pass < passes; pass++) {
                int best = -1;
                double bestScore = minScore;
                for (int n = FIRST; n <= LAST; n++) {
                    if (keys[n].level > 0) continue;
                    double score = score(n, match[n], rms);
                    if (pass == 0) original[n] = score;
                    else if (original[n] > 0 && partial(match[n], 2) > .24 * rms
                            && partial(match[n], 4) > .09 * rms) {
                        // Two notes may share a partial. If two other partials
                        // still support this key, retain some of its original
                        // evidence instead of blindly choosing its octave.
                        score = Math.max(score, original[n] * .72);
                    }
                    if (score > bestScore) { bestScore = score; best = n; }
                }
                if (best < 0) break;
                if (pass == 0) minScore = Math.max(minScore,
                        bestScore * (lastMode == Mode.ENSEMBLE ? .112 : .142));
                select(best, rms);
            }
            if (enhanced()) upper.merge(rms);
        }

        private void peak(double hz, double amplitude) {
            amp[count] = amplitude;
            pitch[count++] = midi(hz);
        }

        private double partial(int[] slots, int h) {
            return slots[h] < 0 ? 0 : amp[slots[h]];
        }

        private double score(int note, int[] slots, double rms) {
            double fundamental = partial(slots, 1);
            double second = partial(slots, 2), third = partial(slots, 3);
            double fourth = partial(slots, 4), fifth = partial(slots, 5);
            double peak = Math.max(Math.max(second, third), fourth);
            boolean missing = fundamental < peak * .16 || fundamental < .095 * rms;
            if (missing) {
                // A 2:3:5 chord can alias to an unplayed bass. Reject it before
                // consuming those peaks, not afterwards when evidence is gone.
                if (enhanced() && note < 60 && upper.amp[note] < .055 * rms
                        && upper.amp[note+12] > .14 * rms && upper.amp[note+19] > .14 * rms
                        && upper.amp[note+28] > .10 * rms) return 0;
                // Do not infer a fictitious bass solely from a chord's 4:5:6.
                double odd = Math.max(fifth, partial(slots, 7));
                boolean consecutive = second > .17 * rms && third > .12 * second
                        && third < .94 * second && (fifth > .1 * second
                        || (third < .79 * second && partial(slots, 7) > .21 * second));
                boolean sustained = keys[note].id > 0 && second > .17 * rms
                        && odd > .08 * second && (third > .13 * second || fundamental > .06 * second);
                // The lowest strings can lose BOTH the first two partials
                // to microphone filtering. Require four consecutive others.
                boolean deep = note < 40 && third > 1.1 * second && peak > .24 * rms && third > peak * .22
                        && fourth > peak * .22 && fifth > peak * .14 && partial(slots, 6) > peak * .11;
                if (!consecutive && !deep && !sustained) return 0;
                // Adjacent hands often play 2:3:5:8 (e.g. C3 G3 E4 C5).
                // If the upper keys are as strong as the low pair, do not
                // collapse their simultaneous attacks into a phantom C2.
                if (!deep && Math.max(fifth, partial(slots, 8)) > .74 * second) return 0;
                // The fifth partial could be an overtone of a major third.
                for (int i = 0; i < count; i++) {
                    if (fifth > 0 && amp[i] > .32 * fifth && Math.abs(pitch[i] + 12 - pitch[slots[5]]) < .37)
                        return 0;
                }
            } else if (fundamental < .16 * rms && Math.max(second, third) < .17 * rms) return 0;
            double total = 0;
            int support = 0;
            for (int h = 1; h <= PARTIALS; h++) {
                double a = partial(slots, h);
                if (a > 0) {
                    total += weights[h] * a;
                    if (a >= .1 * rms) support++;
                }
            }
            if (support < 2 && fundamental < .006 && note < 55 && fundamental < .83 * rms) return 0;
            if (keys[note].id > 0) total *= 1.1;
            if (!missing && fundamental < .5 * peak && support >= 3) total *= 1.22;
            return total * (1 + .055 * Math.min(4, support)) * (missing ? 1.35 : 1);
        }

        private void select(int note, double rms) {
            int[] slots = match[note];
            double fundamental = partial(slots, 1), second = partial(slots, 2);
            double strongest = 0;
            for (int h = 1; h <= PARTIALS; h++)
                strongest = Math.max(strongest, partial(slots, h));
            // A played octave often has its own second and third partials
            // while the lower string's odd partials remain relatively small.
            boolean octave = fundamental > .60 * rms && fundamental > .45 * second && second > .8 * fundamental
                    && partial(slots, 3) < .25 * fundamental
                    && partial(slots, 4) > .15 * second && partial(slots, 6) > .085 * second;
            double weight = 0, measured = 0, power = 0;
            int support = 0;
            for (int h = 1; h <= PARTIALS; h++) {
                int k = slots[h];
                if (k < 0 || amp[k] == 0) continue;
                // A bright, independently played upper key can coincide with
                // a weak expected overtone. Keep that peak for another pass.
                if (octave && h % 2 == 0) continue;
                // Likewise preserve a twelfth with its own harmonic series.
                if (h == 3 && fundamental > .85 * second && amp[k] > .68 * fundamental
                        && partial(slots, 6) > .13 * amp[k] && partial(slots, 9) > .08 * amp[k])
                    continue;
                if (h >= 3 && fundamental > 1.15 * second && fundamental > .65 * strongest
                        && amp[k] > fundamental * 1.42 * weights[h])
                    continue;
                double w = amp[k] / h;
                weight += w;
                measured += w * (pitch[k] - harmonics[h]);
                power += amp[k] * amp[k] * .5;
                if (amp[k] > .1 * rms) support++;
                amp[k] = 0;
            }
            if (weight > 0) {
                // The many high partials of a wound bass string stretch apart.
                // Do not relight weak upper partials as phantom treble keys.
                if (note < 49 && support >= 4 && power > .52 * rms * rms) {
                    double cutoff = measured / weight + harmonics[PARTIALS] - .5;
                    for (int i = 0; i < count; i++) {
                        if (pitch[i] > cutoff && amp[i] < strongest * .48) amp[i] = 0;
                    }
                }
                double level = Math.min(rms, Math.sqrt(power));
                if (level < .001) return;
                keys[note].hear(measured / weight, level,
                        clamp(.35 + .52 * level / rms + .08 * Math.min(3, support)));
            }
        }
    }

    /**
     * Parallel evidence from the unmodified short spectrum. The greedy bass
     * pass can erase an independent treble onset when two keys share a partial.
     * Compare against the local history of each partial, not just mix loudness.
     */
    private final class UpperVoice {
        private final double[][] history = new double[5][LAST + 1];
        private final double[] amp = new double[LAST + 1], pitch = new double[LAST + 1];
        private final boolean[] strike = new boolean[LAST + 1];
        private final int[] hang = new int[LAST + 1];
        private final double[] tail = new double[LAST + 1];
        private int cursor, frames, settling;

        void reset() {
            frames = cursor = settling = 0;
            Arrays.fill(hang, 0);
            Arrays.fill(tail, 0);
            Arrays.fill(strike, false);
            for (double[] old : history) Arrays.fill(old, 0);
        }

        void observe(Spectrum spec) {
            frames++;
            Arrays.fill(amp, 0);
            Arrays.fill(strike, false);
            double[] m = spec.mag;
            for (int b = 4; b < m.length - 1; b++) {
                if (m[b] < .018 * spec.frameRms || m[b] <= m[b-1] || m[b] < m[b+1]) continue;
                double a = Math.log(m[b-1] + 1e-15), c = Math.log(m[b+1] + 1e-15);
                double center = Math.log(m[b]);
                double d = .5 * (a - c) / (a + c - 2 * center);
                double p = midi((b + d) * SAMPLE_RATE / FAST_SIZE);
                int n = (int) Math.round(p);
                if (n < FIRST || n > LAST || Math.abs(p - n) > .42) continue;
                if (m[b] > amp[n]) {
                    amp[n] = Math.exp(center - .25 * (a - c) * d);
                    pitch[n] = p;
                }
            }
        }

        void merge(double rms) {
            double[] past = history[cursor];
            if (frames == 1 || rms > lastRms * 2.0) settling = 3;
            else if (settling > 0) settling--;
            for (int n = FIRST; n < 60; n++) {
                Track k = keys[n];
                tail[n] = Math.max(.93 * tail[n], amp[n]);
                if (k.id != 0 && k.level == 0 && amp[n] > .115 * rms && k.previous > .001
                        && amp[n + 12] + amp[n + 19] > .14 * rms)
                    k.hear(pitch[n], Math.min(k.previous,amp[n]), .55);
            }
            for (int n = 60; n <= LAST; n++) {
                Track k = keys[n];
                double f = amp[n];
                if (hang[n] > 0) hang[n]--;
                if (f < .045 * rms || f < .001) {
                    k.level = 0;
                    continue;
                }
                double h2 = n + 12 <= LAST ? amp[n + 12] : 0;
                double h3 = n + 19 <= LAST ? amp[n + 19] : 0;

                double parent = 0, risingParent = 0;
                for (int low = FIRST; low <= n-11; low++) {
                    if (tail[low] < .12 * rms && amp[low] < .12 * rms && keys[low].level < .14 * rms) continue;
                    double harmonic = Math.pow(2, (pitch[n] - low) / 12.0);
                    int h = (int) Math.round(harmonic);
                    if (h < 2 || h > 22 || Math.abs(harmonic-h) > h * .028) continue;
                    double present = Math.max(keys[low].level,amp[low]) / Math.sqrt(h);
                    parent = Math.max(parent, Math.max(present, tail[low] / Math.sqrt(h)));
                    if (amp[low] > 1.5 * past[low] + .04 * rms)
                        risingParent = Math.max(risingParent, present);
                }
                double g1 = f - past[n];
                double g2 = n+12 <= LAST ? h2 - past[n+12] : 0;
                double g3 = n+19 <= LAST ? h3 - past[n+19] : 0;
                boolean independent = frames > 5 && g1 > .08 * rms
                        && g1 > .5 * past[n] && f > 1.64 * risingParent
                        && (g2 > .065 * rms && g3 > .036 * rms ||
                            parent == 0 && f > .42 * rms && g1 > .4 * rms);
                boolean family = h2 > .16 * f && h3 > .10 * f;
                boolean separated = parent < .025 * rms || f > 2.15 * parent;
                boolean full = h2 > .11 * rms && h3 > .085 * rms && family && f > .32 * rms;
                boolean accepted = (full && (separated || f > 1.20 * parent && h3 > .185 * f))
                        || (separated && f > .64 * rms && k.level > 0)
                        || independent && (family || f > .45 * rms && separated);
                if (frames <= 3 && f < .72 * rms && !full) accepted = false;
                if (lastMode == Mode.ENSEMBLE && family && f > .16 * rms
                        && (separated || f > .84 * parent && g2 > .065 * rms && g3 > .045 * rms))
                    accepted = true;
                // A strong octave needs support beyond a shared second partial.
                if (n >= 72 && amp[n-12] > 1.65 * f && h3 < .14 * f) accepted = false;
                if (k.id == 0 && frames > 6 && !independent && !separated && f < 1.35 * past[n])
                    accepted = false;
                if (k.id == 0 && !independent && f < 1.12 * parent && h3 < .23 * rms)
                    accepted = false;
                if (settling > 0 && f < .73 * rms && (f < .60 * rms || !family)) {
                    accepted = false;
                    hang[n] = 0;
                }
                if (n < 72 && parent > .055 * rms && !separated &&
                        (h3 < .23 * rms || f < 1.32 * parent) &&
                        !(independent && f > .47 * rms && g2 + g3 > .27 * rms)) accepted = false;
                // A small, independent, clean treble peak need not have audible
                // overtones. Do not use this exception for a known bass partial.
                if (separated && parent == 0 && n >= 72 && f > .17 * rms &&
                        frames > 3 && k.level > 0 && (h2 + h3 < f * .1 || family))
                    accepted = true;
                if (independent) strike[n] = true;
                if (accepted) hang[n] = 3;
                if (!accepted && hang[n] <= 0 && !(k.id != 0 && f > .20 * rms && family && f > 1.12 * parent)) {
                    k.level = 0;
                    continue;
                }
                k.hear(pitch[n], Math.min(rms, Math.max(k.level, f * .75)),
                        clamp(.42 + .42 * f / rms + (independent ? .1 : 0)));
            }
            System.arraycopy(amp, 0, past, 0, amp.length);
            cursor = (cursor + 1) % history.length;
        }
    }

    private static void fftInPlace(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >>> 1;
            while ((j & bit) != 0) { j ^= bit; bit >>>= 1; }
            j ^= bit;
            if (i < j) {
                double tmp = re[i]; re[i] = re[j]; re[j] = tmp;
                tmp = im[i]; im[i] = im[j]; im[j] = tmp;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double angle = -TWO_PI / len;
            double stepRe = Math.cos(angle), stepIm = Math.sin(angle);
            for (int start = 0; start < n; start += len) {
                double wr = 1, wi = 0;
                for (int j = 0; j < len / 2; j++) {
                    int a = start + j, b = a + len / 2;
                    double tr = wr * re[b] - wi * im[b];
                    double ti = wr * im[b] + wi * re[b];
                    re[b] = re[a] - tr; im[b] = im[a] - ti;
                    re[a] += tr; im[a] += ti;
                    double nextWr = wr * stepRe - wi * stepIm;
                    wi = wr * stepIm + wi * stepRe;
                    wr = nextWr;
                }
            }
        }
    }
}
