package com.z2846852.notelight;

import java.util.Arrays;

/**
 * Pure-Java real-time audio analysis (no Android dependency).
 * SOLO: YIN monophonic fundamental estimation.
 * POLY: experimental FFT harmonic salience; NOT a piano-transcription ML model.
 *
 * Results are visual cues, not a guarantee of exactly which physical piano keys were struck.
 */
public final class PitchAnalyzer {
    public static final int SAMPLE_RATE = 22050;
    public static final int FFT_SIZE = 4096;
    private static final int YIN_SIZE = 2048;
    private static final double TWO_PI = 2.0 * Math.PI;
    private static final String[] NAMES = {"C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B"};
    public enum Mode { SOLO, POLY }

    public static final class Result {
        public final int[] notes;
        public final float[] strengths;
        public final double frequency;
        public final double confidence;
        public final double rms;
        Result(int[] n, float[] s, double f, double c, double r) {
            notes = n; strengths = s; frequency = f; confidence = c; rms = r;
        }
    }

    private final double[] real = new double[FFT_SIZE];
    private final double[] imag = new double[FFT_SIZE];
    private final double[] magnitude = new double[FFT_SIZE / 2];
    private final double[] yinDifference = new double[400];
    private final double[] scores = new double[109];
    private final double[] fundamentals = new double[109];

    public static double midiToHz(int midi) { return 440.0 * Math.pow(2.0, (midi - 69.0) / 12.0); }
    public static int hzToMidi(double hz) { return (int) Math.round(69.0 + 12.0 * Math.log(hz / 440.0) / Math.log(2.0)); }
    public static String noteName(int midi) { return NAMES[Math.floorMod(midi, 12)] + (Math.floorDiv(midi, 12) - 1); }

    /** Input newest 4096 mono PCM samples, ordered oldest-to-newest and normalized to [-1,+1]. */
    public Result analyze(float[] samples, Mode mode) {
        if (samples.length != FFT_SIZE) throw new IllegalArgumentException("Expected 4096 samples");
        double rms = 0;
        for (int i = 0; i < FFT_SIZE; i++) rms += samples[i] * samples[i];
        rms = Math.sqrt(rms / FFT_SIZE);
        if (rms < 0.008) return new Result(new int[0], new float[0], 0, 0, rms);
        if (mode == Mode.SOLO) return mono(samples, rms);
        return poly(samples, rms);
    }

    private Result mono(float[] samples, double rms) {
        int offset = FFT_SIZE - YIN_SIZE;
        int minTau = SAMPLE_RATE / 1150;
        int maxTau = Math.min(350, SAMPLE_RATE / 65);
        double cumulative = 0;
        Arrays.fill(yinDifference, 0);
        for (int tau = minTau; tau <= maxTau; tau++) {
            double d = 0;
            for (int j = 0; j < 1024; j++) {
                double delta = samples[offset + j] - samples[offset + j + tau];
                d += delta * delta;
            }
            yinDifference[tau] = d;
        }
        // CMNDF: sum every lag from 1, so ensure the initial lags exist as well.
        for (int tau = 1; tau < minTau; tau++) {
            double d = 0;
            for (int j = 0; j < 1024; j++) {
                double delta = samples[offset + j] - samples[offset + j + tau];
                d += delta * delta;
            }
            yinDifference[tau] = d;
        }
        for (int tau = 1; tau <= maxTau; tau++) {
            cumulative += yinDifference[tau];
            double normalized = cumulative > 1e-12 ? yinDifference[tau] * tau / cumulative : 1;
            yinDifference[tau] = normalized;
        }
        int bestTau = -1;
        double bestQuality = -1;
        for (int tau = minTau; tau <= maxTau; tau++) {
            double normalized = yinDifference[tau];
            double quality = 1.0 - normalized;
            if (normalized < 0.16) {
                while (tau + 1 <= maxTau && yinDifference[tau + 1] < yinDifference[tau]) tau++;
                bestTau = tau;
                bestQuality = 1.0 - yinDifference[tau];
                break;
            }
            if (quality > bestQuality) { bestQuality = quality; bestTau = tau; }
        }
        if (bestTau < 1 || bestQuality < 0.65) return new Result(new int[0], new float[0], 0, bestQuality, rms);
        double refined = bestTau;
        if (bestTau > 1 && bestTau < maxTau) {
            double a = yinDifference[bestTau - 1], b = yinDifference[bestTau], c = yinDifference[bestTau + 1];
            double denominator = a + c - 2 * b;
            if (Math.abs(denominator) > 1e-9) refined += Math.max(-0.5, Math.min(0.5, 0.5 * (a - c) / denominator));
        }
        double hz = SAMPLE_RATE / refined;
        int midi = hzToMidi(hz);
        if (midi < 21 || midi > 108) return new Result(new int[0], new float[0], hz, bestQuality, rms);
        return new Result(new int[]{midi}, new float[]{(float) Math.min(1.0, bestQuality)}, hz, bestQuality, rms);
    }

    private Result poly(float[] samples, double rms) {
        for (int i = 0; i < FFT_SIZE; i++) {
            // Hann reduces leakage and false positives.
            real[i] = samples[i] * (0.5 - 0.5 * Math.cos(TWO_PI * i / (FFT_SIZE - 1)));
            imag[i] = 0;
        }
        fftInPlace(real, imag);
        for (int k = 0; k < magnitude.length; k++) magnitude[k] = Math.hypot(real[k], imag[k]);

        double top = 0;
        for (int k = 5; k < magnitude.length; k++) if (magnitude[k] > top) top = magnitude[k];
        if (top < 0.01) return new Result(new int[0], new float[0], 0, 0, rms);
        Arrays.fill(scores, 0);
        Arrays.fill(fundamentals, 0);

        for (int midi = 21; midi <= 108; midi++) {
            double fundamental = midiToHz(midi);
            if (fundamental < 55 || fundamental > 2500) continue; // V1 excludes unreliable very-low notes.
            double f = peak(fundamental);
            fundamentals[midi] = f;
            double s = 1.3 * f;
            for (int h = 2; h <= 6 && h * fundamental < SAMPLE_RATE / 2.0; h++) {
                s += peak(h * fundamental) * (0.42 / Math.sqrt(h));
            }
            scores[midi] = s;
        }
        // Select a few plausible independent notes; attenuate octave/harmonic ghosts.
        // This is a heuristic, not exact polyphonic transcription.
        int[] chosen = new int[5];
        float[] levels = new float[5];
        int count = 0;
        double threshold = Math.max(top * 0.25, 1e-4);
        for (int pass = 0; pass < chosen.length; pass++) {
            int best = -1;
            double value = threshold;
            for (int midi = 21; midi <= 108; midi++) {
                if (scores[midi] <= value || fundamentals[midi] < top * 0.095) continue;
                boolean close = false;
                for (int j = 0; j < count; j++) if (chosen[j] == midi) { close = true; break; }
                if (!close) { best = midi; value = scores[midi]; }
            }
            if (best < 0) break;
            chosen[count] = best;
            levels[count] = (float) Math.min(1.0, Math.sqrt(value / (top * 1.9)));
            count++;
            double f = midiToHz(best);
            for (int midi = 21; midi <= 108; midi++) {
                if (midi == best) { scores[midi] = 0; continue; }
                // In this small-window FFT, a neighboring semitone may be leakage/partial overlap.
                // Trade-off: dissonant adjacent-note clusters are less reliably separated.
                if (Math.abs(midi - best) == 1) scores[midi] *= 0.10;
                double ratio = midiToHz(midi) / f;
                int harmonic = (int) Math.round(ratio);
                if (harmonic >= 2 && harmonic <= 8 && Math.abs(ratio - harmonic) < 0.025) {
                    // At octave/harmonic multiples, spectral peaks may be shared.
                    scores[midi] *= 0.24;
                }
            }
        }
        if (count == 0) return new Result(new int[0], new float[0], 0, 0, rms);
        return new Result(Arrays.copyOf(chosen, count), Arrays.copyOf(levels, count), midiToHz(chosen[0]), levels[0], rms);
    }

    private double peak(double hz) {
        double bin = hz * FFT_SIZE / SAMPLE_RATE;
        int b = (int) Math.round(bin);
        if (b < 2 || b >= magnitude.length - 2) return 0;
        // The center +/- one bins covers slight detuning and FFT-bin placement.
        return Math.max(magnitude[b], Math.max(magnitude[b - 1], magnitude[b + 1]));
    }

    private static void fftInPlace(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            while ((j & bit) != 0) { j ^= bit; bit >>= 1; }
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double angle = -TWO_PI / len;
            double wrStep = Math.cos(angle), wiStep = Math.sin(angle);
            for (int i = 0; i < n; i += len) {
                double wr = 1, wi = 0;
                for (int j = 0; j < len / 2; j++) {
                    int a = i + j, b = a + len / 2;
                    double tr = wr * re[b] - wi * im[b];
                    double ti = wr * im[b] + wi * re[b];
                    re[b] = re[a] - tr; im[b] = im[a] - ti;
                    re[a] += tr; im[a] += ti;
                    double nextWr = wr * wrStep - wi * wiStep;
                    wi = wr * wiStep + wi * wrStep;
                    wr = nextWr;
                }
            }
        }
    }
}
