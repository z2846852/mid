package com.z2846852.notelight;

import java.util.Arrays;

/**
 * Real-time, offline piano pitch detection.
 *
 * The long FFT resolves bass harmonics, while a short FFT catches brief high notes.
 * Iterative spectral masking prevents one piano note's harmonics from lighting many keys.
 * This is a conservative acoustic estimate, not exact polyphonic MIDI transcription.
 */
public final class PitchAnalyzer {
    public static final int SAMPLE_RATE = 22050;
    public static final int FFT_SIZE = 8192;
    public static final int HOP_SIZE = 1024;
    private static final int FAST_SIZE = 2048;
    private static final int FIRST_MIDI = 21;
    private static final int LAST_MIDI = 108;
    private static final int MAX_NOTES = 6;
    private static final double TWO_PI = 2.0 * Math.PI;
    private static final double[] HARMONIC_WEIGHTS = {1.0, 0.65, 0.50, 0.38, 0.29, 0.25, 0.20, 0.17};
    private static final String[] NAMES = {"C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B"};

    public enum Mode { SOLO, POLY }

    public static final class Result {
        public final int[] notes;
        public final float[] strengths;
        public final double frequency;
        public final double confidence;
        public final double rms;

        Result(int[] notes, float[] strengths, double frequency, double confidence, double rms) {
            this.notes = notes;
            this.strengths = strengths;
            this.frequency = frequency;
            this.confidence = confidence;
            this.rms = rms;
        }
    }

    private final double[] longReal = new double[FFT_SIZE];
    private final double[] longImag = new double[FFT_SIZE];
    private final double[] fastReal = new double[FAST_SIZE];
    private final double[] fastImag = new double[FAST_SIZE];
    private final double[] longResidual = new double[FFT_SIZE / 2 + 1];
    private final double[] fastResidual = new double[FAST_SIZE / 2 + 1];
    private final double[] longPrefix = new double[FFT_SIZE / 2 + 2];
    private final double[] fastPrefix = new double[FAST_SIZE / 2 + 2];
    private final double[] longMagnitudes = new double[FFT_SIZE / 2 + 1];
    private final double[] fastMagnitudes = new double[FAST_SIZE / 2 + 1];
    private final double[] scores = new double[LAST_MIDI + 1];
    private final double[] rawLevels = new double[LAST_MIDI + 1];
    private final float[] tracked = new float[LAST_MIDI + 1];
    private final boolean[] chosen = new boolean[LAST_MIDI + 1];

    public static double midiToHz(int midi) {
        return 440.0 * Math.pow(2.0, (midi - 69.0) / 12.0);
    }

    public static int hzToMidi(double hz) {
        if (hz <= 0 || !Double.isFinite(hz)) throw new IllegalArgumentException("Invalid frequency");
        return (int) Math.round(69.0 + 12.0 * Math.log(hz / 440.0) / Math.log(2.0));
    }

    public static String noteName(int midi) {
        return NAMES[Math.floorMod(midi, 12)] + (Math.floorDiv(midi, 12) - 1);
    }

    /** Clear temporal notes when switching the microphone or analysis mode. */
    public void reset() { Arrays.fill(tracked, 0f); }

    /**
     * Analyze the latest 8192 mono PCM samples, oldest to newest.
     * A separate 2048-sample view avoids smearing fast treble runs.
     */
    public Result analyze(float[] samples, Mode mode) {
        if (samples == null || samples.length != FFT_SIZE)
            throw new IllegalArgumentException("Expected " + FFT_SIZE + " samples");
        double power = 0;
        for (float sample : samples) power += sample * sample;
        double rms = Math.sqrt(power / FFT_SIZE);
        if (rms < 0.003) {
            for (int midi = FIRST_MIDI; midi <= LAST_MIDI; midi++) tracked[midi] *= 0.46f;
            return trackedResult(mode, rms);
        }

        spectrum(samples, 0, FFT_SIZE, longReal, longImag,
                longMagnitudes, longPrefix, longResidual);
        spectrum(samples, FFT_SIZE - FAST_SIZE, FAST_SIZE, fastReal, fastImag,
                fastMagnitudes, fastPrefix, fastResidual);
        Arrays.fill(rawLevels, 0.0);
        Arrays.fill(chosen, false);

        double firstScore = 0;
        int limit = mode == Mode.SOLO ? 1 : MAX_NOTES;
        for (int pass = 0; pass < limit; pass++) {
            int bestMidi = -1;
            double bestScore = 0;
            for (int midi = FIRST_MIDI; midi <= LAST_MIDI; midi++) {
                if (chosen[midi]) continue;
                double value = harmonicScore(longResidual, FFT_SIZE, midi);
                if (midi >= 72) {
                    value = Math.max(value, 1.4 * harmonicScore(fastResidual, FAST_SIZE, midi));
                }
                scores[midi] = value;
                if (value > bestScore) { bestScore = value; bestMidi = midi; }
            }
            if (bestMidi < 0 || bestScore < Math.max(5.0, firstScore * (pass >= 4 ? 0.23 : 0.19)))
                break;
            if (pass == 0) firstScore = bestScore;
            chosen[bestMidi] = true;
            rawLevels[bestMidi] = Math.min(1.0, Math.sqrt(bestScore / firstScore));
            // Remove spectral partials already explained by a selected piano note.
            // This deliberately favors a few reliable notes over octave ghosts.
            maskHarmonics(longResidual, FFT_SIZE, bestMidi);
            maskHarmonics(fastResidual, FAST_SIZE, bestMidi);
        }

        for (int midi = FIRST_MIDI; midi <= LAST_MIDI; midi++) {
            tracked[midi] = Math.min(1f, tracked[midi] * 0.72f
                    + (float) (0.42 * rawLevels[midi]));
        }
        return trackedResult(mode, rms);
    }

    private Result trackedResult(Mode mode, double rms) {
        int limit = mode == Mode.SOLO ? 1 : MAX_NOTES;
        int[] notes = new int[limit];
        float[] strengths = new float[limit];
        int count = 0;
        for (int pass = 0; pass < limit; pass++) {
            int best = -1;
            float highest = 0.24f;
            for (int midi = FIRST_MIDI; midi <= LAST_MIDI; midi++) {
                if (tracked[midi] <= highest) continue;
                boolean found = false;
                for (int i = 0; i < count; i++) {
                    if (notes[i] == midi) { found = true; break; }
                }
                if (!found) { best = midi; highest = tracked[midi]; }
            }
            if (best < 0) break;
            notes[count] = best;
            strengths[count] = highest;
            count++;
        }
        return count == 0
                ? new Result(new int[0], new float[0], 0, 0, rms)
                : new Result(Arrays.copyOf(notes, count), Arrays.copyOf(strengths, count),
                        midiToHz(notes[0]), strengths[0], rms);
    }

    /**
     * Suppress the broad spectral envelope to retain distinct tonal peaks.
     * A local noise floor lets relatively quiet upper notes survive beside loud bass.
     */
    private void spectrum(float[] samples, int offset, int size,
                          double[] real, double[] imag, double[] magnitudes,
                          double[] prefix, double[] residual) {
        double mean = 0;
        for (int i = 0; i < size; i++) mean += samples[offset + i];
        mean /= size;
        for (int i = 0; i < size; i++) {
            double hann = 0.5 - 0.5 * Math.cos(TWO_PI * i / (size - 1));
            real[i] = (samples[offset + i] - mean) * hann;
            imag[i] = 0;
        }
        fftInPlace(real, imag);
        int n = size / 2;
        prefix[0] = 0;
        for (int k = 0; k <= n; k++) {
            magnitudes[k] = Math.hypot(real[k], imag[k]);
            prefix[k + 1] = prefix[k] + magnitudes[k];
        }
        int radius = size == FFT_SIZE ? 15 : 7;
        for (int k = 0; k <= n; k++) {
            int lo = Math.max(1, k - radius);
            int hi = Math.min(n, k + radius);
            double average = (prefix[hi + 1] - prefix[lo]) / Math.max(1, hi - lo + 1);
            residual[k] = Math.max(0, magnitudes[k] - 1.35 * average)
                    / Math.sqrt(average + 0.4);
        }
        residual[0] = 0;
        residual[n] = 0;
    }

    private static double harmonicScore(double[] residual, int fftSize, int midi) {
        double f = midiToHz(midi);
        double max = 0, odd = 0, early = 0, fundamental = 0, third = 0, fifth = 0, total = 0;
        int count = 0;
        for (int h = 1; h <= HARMONIC_WEIGHTS.length; h++) {
            if (f * h >= SAMPLE_RATE * 0.46) break;
            double value = spectralPeak(residual, fftSize, f * h);
            max = Math.max(max, value);
            if (h <= 3) early = Math.max(early, value);
            if ((h & 1) == 1) odd = Math.max(odd, value);
            if (h == 1) fundamental = value;
            if (h == 3) third = value;
            if (h == 5) fifth = value;
            total += HARMONIC_WEIGHTS[h - 1] * value;
        }
        if (max < 1.5) return 0;
        for (int h = 1; h <= HARMONIC_WEIGHTS.length; h++) {
            if (f * h >= SAMPLE_RATE * 0.46) break;
            if (spectralPeak(residual, fftSize, f * h) > Math.max(1.5, max * 0.17)) count++;
        }
        if (midi < 49 && odd < Math.max(2.0, max * 0.18)) return 0;
        // A chord can accidentally align with harmonics 4, 5, 6 of a nonexistent bass.
        // Require evidence from one of the first three partials for lower candidates.
        if (midi < 60 && early < Math.max(3.0, max * 0.18)) return 0;
        if (count < 2) {
            // A nearly pure sine is valid when the actual fundamental is strong.
            // Do not accept a lone overtone as a lower fictitious note.
            if (fundamental < Math.max(8.5, max * 0.74)) return 0;
            total *= 0.76;
        }
        if (fundamental < Math.max(2.0, max * 0.20)
                && fifth < Math.max(2.0, max * 0.15)) total *= 0.28;
        if (midi < 36 && third > Math.max(3.0, max * 0.17)
                && fifth > Math.max(2.5, max * 0.10)) total *= 1.4;
        return total * (0.75 + 0.10 * Math.min(count, 4));
    }

    private static double spectralPeak(double[] residual, int fftSize, double frequency) {
        double bin = frequency * fftSize / SAMPLE_RATE;
        if (bin < 1.5 || bin >= residual.length - 2) return 0;
        int center = (int) Math.round(bin);
        int radius = Math.max(1, (int) Math.ceil(frequency * 0.006 * fftSize / SAMPLE_RATE));
        double sigma = Math.max(0.7, frequency * 0.004 * fftSize / SAMPLE_RATE);
        double value = 0;
        for (int k = Math.max(1, center - radius);
             k <= Math.min(residual.length - 2, center + radius); k++) {
            double offset = (k - bin) / sigma;
            value = Math.max(value, residual[k] * Math.exp(-0.5 * offset * offset));
        }
        return value;
    }

    private static void maskHarmonics(double[] residual, int fftSize, int midi) {
        double fundamental = midiToHz(midi);
        for (int h = 1; h <= HARMONIC_WEIGHTS.length; h++) {
            double f = fundamental * h;
            if (f >= SAMPLE_RATE * 0.46) break;
            int bin = (int) Math.round(f * fftSize / SAMPLE_RATE);
            int radius = Math.max(1, (int) Math.ceil(f * 0.006 * fftSize / SAMPLE_RATE));
            for (int k = Math.max(1, bin - radius);
                 k <= Math.min(residual.length - 2, bin + radius); k++) {
                residual[k] *= 0.08;
            }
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
