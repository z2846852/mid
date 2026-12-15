import com.z2846852.notelight.PitchAnalyzer;
import java.util.Arrays;

/** Deterministic JVM regression tests; also executed before APK assembly in CI. */
public class PitchAnalyzerTest {
    private static final double TWO_PI = 2 * Math.PI;

    private static float[] tone(boolean piano, int... midi) {
        float[] pcm = new float[PitchAnalyzer.FFT_SIZE];
        for (int note : midi) {
            double fundamental = PitchAnalyzer.midiToHz(note);
            int harmonics = piano ? 6 : 1;
            for (int h = 1; h <= harmonics; h++) {
                if (fundamental * h >= PitchAnalyzer.SAMPLE_RATE * .46) break;
                for (int i = 0; i < pcm.length; i++) {
                    pcm[i] += (float) (0.48 / midi.length / Math.pow(h, 1.15)
                            * Math.sin(TWO_PI * fundamental * h * i / PitchAnalyzer.SAMPLE_RATE));
                }
            }
        }
        return pcm;
    }

    private static float[] missingFundamental(int midi) {
        float[] pcm = new float[PitchAnalyzer.FFT_SIZE];
        double fundamental = PitchAnalyzer.midiToHz(midi);
        for (int h = 2; h <= 6; h++) {
            for (int i = 0; i < pcm.length; i++) {
                pcm[i] += (float) (0.48 / Math.pow(h, 1.15)
                        * Math.sin(TWO_PI * fundamental * h * i / PitchAnalyzer.SAMPLE_RATE));
            }
        }
        return pcm;
    }

    private static PitchAnalyzer.Result analyze(float[] pcm, PitchAnalyzer.Mode mode) {
        PitchAnalyzer analyzer = new PitchAnalyzer();
        PitchAnalyzer.Result result = null;
        for (int i = 0; i < 4; i++) result = analyzer.analyze(pcm, mode);
        return result;
    }

    private static void expectNotes(String name, PitchAnalyzer.Result result, int... expected) {
        int[] sorted = result.notes.clone();
        Arrays.sort(sorted);
        int[] target = expected.clone();
        Arrays.sort(target);
        if (!Arrays.equals(sorted, target)) {
            throw new AssertionError(name + " expected " + Arrays.toString(target)
                    + " but got " + Arrays.toString(sorted));
        }
        System.out.println("PASS " + name + " -> " + Arrays.toString(sorted));
    }

    private static void expectContains(String name, PitchAnalyzer.Result result, int... expected) {
        for (int note : expected) {
            boolean found = false;
            for (int detected : result.notes) if (detected == note) found = true;
            if (!found) throw new AssertionError(name + " missing " + PitchAnalyzer.noteName(note)
                    + ": " + Arrays.toString(result.notes));
        }
        System.out.println("PASS " + name + " -> " + Arrays.toString(result.notes));
    }

    private static final int RATE = PitchAnalyzer.SAMPLE_RATE;
    private static final int HOP = PitchAnalyzer.HOP_SIZE;

    private static void check(boolean pass, String message) {
        if (!pass) throw new AssertionError(message);
    }

    private static short pcm(double signal) {
        return (short) Math.round(Math.max(-1, Math.min(1, signal)) * 32767);
    }

    private static void verifySnapshot(PitchAnalyzer.Result r) {
        int count = r.notes.length;
        check(count == r.pitches.length && count == r.strengths.length
                && count == r.onsetIds.length, "mismatched event arrays");
        check(count <= (r.mode == PitchAnalyzer.Mode.SOLO ? 1 : r.mode == PitchAnalyzer.Mode.ENSEMBLE ? 8 : 6), "too many active notes");
        check(r.confidence >= 0 && r.confidence <= 1, "invalid confidence");
        if (count == 0) check(r.frequency == 0 && r.confidence == 0, "stale lead");
        for (int i = 0; i < count; i++) {
            check(r.notes[i] >= 21 && r.notes[i] <= 108, "outside piano");
            check(r.strengths[i] > 0 && r.strengths[i] <= 1, "invalid signal strength");
            check(r.onsetIds[i] > 0 && Math.abs(r.notes[i] - r.pitches[i]) < .8,
                    "invalid measured pitch or id");
            for (int j = 0; j < i; j++)
                check(r.notes[i] != r.notes[j] && r.onsetIds[i] != r.onsetIds[j], "duplicate note");
        }
    }

    // Use the real short[] microphone path, not a stationary FFT window.
    private static void voice(int rate) {
        PitchAnalyzer.PcmStream stream = new PitchAnalyzer.PcmStream(rate);
        short[] chunk = new short[HOP * rate / RATE];
        java.util.Random noise = new java.util.Random(395);
        double phase = 0, low = 100, high = 0;
        long onset = -1;
        for (int block = 0; block < 50; block++) {
            double f = 0;
            for (int i = 0; i < chunk.length; i++) {
                double t = (double) (block * chunk.length + i) / rate;
                f = 222.6 * Math.pow(2, .22 * Math.sin(TWO_PI * 5.1 * t) / 12);
                phase += TWO_PI * f / rate;
                // Dominant second harmonic, a weak fundamental and vibrato.
                chunk[i] = pcm(.014 * Math.sin(phase) + .14 * Math.sin(2 * phase)
                        + .088 * Math.sin(3 * phase) + .035 * Math.sin(5 * phase)
                        + .005 * noise.nextGaussian());
            }
            PitchAnalyzer.Result r = stream.accept(chunk, PitchAnalyzer.Mode.SOLO);
            verifySnapshot(r);
            if (block < 3) continue;
            check(r.notes.length == 1 && r.notes[0] == 57, "voice octave or vibrato key jitter");
            if (onset == -1) onset = r.onsetIds[0];
            check(onset == r.onsetIds[0], "sustained vowel retriggered");
            check(Math.abs(1200 * Math.log(r.frequency / f) / Math.log(2)) < 25, "stale Hz");
            low = Math.min(low, r.pitches[0]);
            high = Math.max(high, r.pitches[0]);
        }
        check(high - low > .3, "measured vibrato lost to MIDI rounding");
        Arrays.fill(chunk, (short) 200); // only a DC offset, no sound
        for (int i = 0; i < 2; i++) {
            PitchAnalyzer.Result r = stream.accept(chunk, PitchAnalyzer.Mode.SOLO);
            verifySnapshot(r);
            if (i == 1) check(r.notes.length == 0, "voice did not release promptly");
        }
        System.out.println("PASS voice, vibrato, weak fundamental, release @ " + rate + " Hz");
    }

    private static void melody(PitchAnalyzer.Mode mode) {
        int[] sequence = {60, 64, 67, 72, 71, 70, 69, 67, 65, 64, 62, 60};
        PitchAnalyzer.PcmStream stream = new PitchAnalyzer.PcmStream(RATE);
        short[] chunk = new short[HOP];
        int correct = 0, total = 0;
        for (int note : sequence) {
            double f = PitchAnalyzer.midiToHz(note);
            for (int block = 0; block < 8; block++) { // 186 ms, no intervening silence
                for (int i = 0; i < HOP; i++) {
                    double t = (double) (i + block * HOP) / RATE;
                    double x = TWO_PI * t * f;
                    double env = mode == PitchAnalyzer.Mode.SOLO ? .1 : .22 * Math.exp(-5 * t);
                    chunk[i] = pcm(env * (Math.sin(x) + .42 * Math.sin(2 * x)
                            + .21 * Math.sin(3.001 * x) + .13 * Math.sin(4.004 * x)));
                }
                PitchAnalyzer.Result r = stream.accept(chunk, mode);
                verifySnapshot(r);
                if (block >= 3) { // 93 ms into the note
                    if (r.notes.length == 1 && r.notes[0] == note) correct++;
                    total++;
                }
            }
        }
        check(correct >= total * .95, "fast melody " + mode + " " + correct + "/" + total);
        System.out.println("PASS moving " + mode + " melody: " + correct + "/" + total);
    }

    private static void lifecycle(PitchAnalyzer.Mode mode) {
        PitchAnalyzer.PcmStream stream = new PitchAnalyzer.PcmStream(RATE);
        short[] chunk = new short[HOP];
        long first = 0, second = 0;
        float quiet = 0;
        int attacks = 0, start = -1;
        for (int block = 0; block < 32; block++) {
            for (int i = 0; i < HOP; i++) {
                double t = (double) (block * HOP + i) / RATE;
                double a = block < 14 ? .014 : .25;
                chunk[i] = pcm(a * Math.sin(TWO_PI * 445 * t));
            }
            PitchAnalyzer.Result r = stream.accept(chunk, mode);
            verifySnapshot(r);
            if (r.notes.length == 0) {
                check(first == 0, "dropped held note");
                continue;
            }
            check(r.notes.length == 1 && r.notes[0] == 69, "wrong held key");
            check(Math.abs(r.frequency - 445) < 2, "reported equal-tempered instead of measured Hz");
            if (r.onsetIds[0] != second) {
                second = r.onsetIds[0];
                attacks++;
            }
            if (first == 0) { first = second; start = block + 1; }
            if (block == 10) quiet = r.strengths[0];
            if (block == 25)
                check(r.strengths[0] > quiet + .28 && second != first, "repeated attack/volume lost");
        }
        check(attacks == 2 && start <= 4, "start or re-attack count: " + start + "/" + attacks);
        Arrays.fill(chunk, (short) 0);
        PitchAnalyzer.Result release = stream.accept(chunk, mode);
        verifySnapshot(release);
        check(release.notes.length == 0, "long FFT tail relit a key");
        System.out.println("PASS " + mode + " attack in " + start + " hops, same-key reattack and release");
    }

    private static void noiseAndSwitch() {
        java.util.Random rng = new java.util.Random(84);
        short[] chunk = new short[HOP];
        PitchAnalyzer.PcmStream stream = new PitchAnalyzer.PcmStream(RATE);
        for (PitchAnalyzer.Mode mode : PitchAnalyzer.Mode.values()) {
            for (int block = 0; block < 120; block++) {
                for (int i = 0; i < HOP; i++) chunk[i] = pcm(.018 * rng.nextGaussian());
                if (block % 20 == 0) chunk[35] = 25000;
                PitchAnalyzer.Result r = stream.accept(chunk, mode);
                check(r.notes.length == 0, "white noise/clicks lit a key");
            }
        }
        for (int block = 0; block < 8; block++) {
            for (int i = 0; i < HOP; i++)
                chunk[i] = pcm(.16 * Math.sin(TWO_PI * 220 * (i + block * HOP) / RATE));
            stream.accept(chunk, PitchAnalyzer.Mode.POLY);
        }
        check(stream.accept(chunk, PitchAnalyzer.Mode.SOLO).notes.length == 0, "stale mode state");
        System.out.println("PASS noise, impulses and mode isolation");
    }

    private static void acoustic() {
        // Stretched, decaying partials of an attenuated bass string. Neither
        // the fundamental nor its octave reaches this simulated microphone.
        PitchAnalyzer.PcmStream stream = new PitchAnalyzer.PcmStream(RATE);
        short[] chunk = new short[HOP];
        int[] harmonics = {3, 4, 5, 6, 7, 11, 13, 15};
        int correct = 0;
        for (int block = 0; block < 26; block++) {
            for (int i = 0; i < HOP; i++) {
                double t = (double) (block * HOP + i) / RATE;
                double x = 0;
                for (int h : harmonics) {
                    double partial = 32.4 * h * Math.sqrt(1 + .00025 * h * h);
                    x += .34 / h * Math.exp(-1.6 * t) * Math.sin(TWO_PI * t * partial + .13 * h);
                }
                chunk[i] = pcm(x);
            }
            PitchAnalyzer.Result r = stream.accept(chunk, PitchAnalyzer.Mode.POLY);
            if (block >= 6 && r.notes.length == 1 && r.notes[0] == 24) correct++;
        }
        check(correct >= 18, "bass overtones split into phantom notes: " + correct + "/20");
        System.out.println("PASS attenuated bass string without first two partials: " + correct + "/20");

        // A minor and a major triad can resemble the upper partials of a
        // fictitious lower key. Guard against both perfect-ratio aliases.
        for (int root = 48; root <= 72; root += 6) {
            for (int third : new int[]{3, 4}) {
                int[] expected = {root, root + third, root + 7};
                PitchAnalyzer.Result r = analyze(tone(true, expected), PitchAnalyzer.Mode.POLY);
                int[] detected = r.notes.clone();
                Arrays.sort(detected);
                check(Arrays.equals(expected, detected), "triad: " + Arrays.toString(expected)
                        + " -> " + Arrays.toString(detected));
            }
        }
        System.out.println("PASS 10 major/minor triads without subharmonic aliases");
    }

    private static void overlaps() {
        // The four real keys line up with harmonics 2, 3, 5 and 8 of C2.
        // The low C must not be invented, nor should C5 disappear into C3.
        int[] chord = {48, 55, 64, 72};
        PitchAnalyzer.PcmStream stream = new PitchAnalyzer.PcmStream(RATE);
        short[] chunk = new short[HOP];
        int correct = 0;
        for (int block = 0; block < 28; block++) {
            for (int i = 0; i < chunk.length; i++) {
                double sum = 0;
                for (int j = 0; j < chord.length; j++) {
                    double t = (block * HOP + i) / (double) RATE - j * .022;
                    if (t < 0) continue;
                    double x = TWO_PI * PitchAnalyzer.midiToHz(chord[j]) * t;
                    sum += .15 * Math.exp(-2.7 * t) * (Math.sin(x) + Math.exp(-2 * t)
                            * (.35 * Math.sin(2 * x + .17) + .19 * Math.sin(3 * x)));
                }
                chunk[i] = pcm(sum);
            }
            PitchAnalyzer.Result r = stream.accept(chunk, PitchAnalyzer.Mode.POLY);
            for (int n : r.notes) check(n != 36, "invented subharmonic C2");
            int[] notes = r.notes.clone();
            Arrays.sort(notes);
            if (block >= 8 && Arrays.equals(notes, chord)) correct++;
        }
        check(correct >= 16, "overlapping octave chord: " + correct + "/20");
        System.out.println("PASS octave chord without fabricated C2: " + correct + "/20");

        // A lower key's second and third harmonics coincide with real keys.
        // Require both independent upper attacks in a moving two-hand phrase.
        stream = new PitchAnalyzer.PcmStream(RATE);
        boolean octave = false, twelfth = false;
        for (int block = 0; block < 25; block++) {
            for (int i = 0; i < chunk.length; i++) {
                double t = (block * HOP + i) / (double) RATE;
                double x = TWO_PI * PitchAnalyzer.midiToHz(48) * t;
                double signal = .21 * Math.exp(-2.7 * t) * (Math.sin(x)
                        + Math.exp(-2 * t) * (.35 * Math.sin(2 * x) + .19 * Math.sin(3 * x)));
                double u = t < .28 ? t : t - .28;
                double y = TWO_PI * PitchAnalyzer.midiToHz(t < .28 ? 60 : 67) * u;
                signal += .18 * Math.exp(-2.7 * u) * (Math.sin(y)
                        + Math.exp(-2 * u) * (.35 * Math.sin(2 * y) + .19 * Math.sin(3 * y)));
                chunk[i] = pcm(signal);
            }
            PitchAnalyzer.Result r = stream.accept(chunk, PitchAnalyzer.Mode.POLY);
            int[] heard = r.notes.clone();
            Arrays.sort(heard);
            if (block < 12) octave |= Arrays.equals(heard, new int[]{48, 60});
            if (block >= 15) twelfth |= Arrays.equals(heard, new int[]{48, 67});
        }
        check(octave && twelfth, "independent upper attacks were masked");
        System.out.println("PASS independently played octave and twelfth");
    }

    private static double key(int midi, double time) {
        double x = TWO_PI * PitchAnalyzer.midiToHz(midi) * time;
        return Math.sin(x) + .37*Math.sin(2*x) + .20*Math.sin(3*x) + .11*Math.sin(4*x);
    }

    private static void weakUpper(PitchAnalyzer.Mode mode) {
        PitchAnalyzer.PcmStream stream = new PitchAnalyzer.PcmStream(RATE);
        int[] sequence = {0, 74, 76, 77, 79, 81, 81, 0};
        short[] samples = new short[HOP];
        for (int j = 0; j < sequence.length; j++) {
            int target = sequence[j], heard = 0, lead = 0;
            for (int block = 0; block < 12; block++) {
                for (int i = 0; i < HOP; i++) {
                    double t = (double)(block * HOP + i) / RATE;
                    double held = t + (double)j * 12 * HOP / RATE;
                    double v = .135 * (key(48, held) + key(52, held) + key(55, held));
                    if (target != 0 && block < 10) v += .062 * Math.exp(-2*t) * key(target, t);
                    samples[i] = (short)Math.round(32767 * v);
                }
                int[] notes = stream.accept(samples, mode).notes;
                if (block < 4 || block > 9) continue;
                for (int note : notes) {
                    check(target != 0 || note <= 55, mode + " phantom treble " + note);
                    if (note == target) heard++;
                }
                if (notes.length > 0 && notes[0] == target) lead++;
            }
            check(target == 0 || heard >= 4, mode + " lost treble " + target);
            if (mode == PitchAnalyzer.Mode.MELODY && target != 0)
                check(lead >= 4, "bass displaced melody " + target);
        }
    }

    public static void main(String[] args) {
        weakUpper(PitchAnalyzer.Mode.MELODY);
        weakUpper(PitchAnalyzer.Mode.ENSEMBLE);
        // Full A0-C8 piano range, including previously excluded frequencies < 55 Hz.
        for (int midi : new int[]{21, 24, 33, 36, 48, 60, 69, 76, 84, 96, 108}) {
            expectNotes("sine " + PitchAnalyzer.noteName(midi),
                    analyze(tone(false, midi), PitchAnalyzer.Mode.SOLO), midi);
        }
        expectNotes("C major sine chord",
                analyze(tone(false, 60, 64, 67), PitchAnalyzer.Mode.POLY), 60, 64, 67);
        expectNotes("C major piano chord",
                analyze(tone(true, 60, 64, 67), PitchAnalyzer.Mode.POLY), 60, 64, 67);
        expectNotes("adjacent semitones",
                analyze(tone(true, 48, 49), PitchAnalyzer.Mode.POLY), 48, 49);
        expectNotes("bass A1 missing fundamental",
                analyze(missingFundamental(33), PitchAnalyzer.Mode.POLY), 33);
        expectNotes("bass C2 missing fundamental",
                analyze(missingFundamental(36), PitchAnalyzer.Mode.POLY), 36);
        expectContains("bass + treble piano",
                analyze(tone(true, 33, 60, 84), PitchAnalyzer.Mode.POLY), 33, 60, 84);
        expectContains("left hand + melody",
                analyze(tone(true, 40, 43, 47, 72, 76), PitchAnalyzer.Mode.POLY),
                40, 43, 47, 72, 76);

        // A brief high note at the end of the long window should still be detected.
        float[] brief = new float[PitchAnalyzer.FFT_SIZE];
        double frequency = PitchAnalyzer.midiToHz(96);
        for (int i = brief.length - 2048; i < brief.length; i++) {
            brief[i] = (float) (0.36 * Math.sin(TWO_PI * frequency * i / PitchAnalyzer.SAMPLE_RATE));
        }
        expectContains("short-window treble", analyze(brief, PitchAnalyzer.Mode.POLY), 96);
        expectNotes("silence", analyze(new float[PitchAnalyzer.FFT_SIZE], PitchAnalyzer.Mode.POLY));
        if (!"A0".equals(PitchAnalyzer.noteName(21))
                || !"C8".equals(PitchAnalyzer.noteName(108)))
            throw new AssertionError("Piano key labels incorrect");
        voice(RATE);
        voice(2 * RATE);
        for (PitchAnalyzer.Mode mode : PitchAnalyzer.Mode.values()) {
            melody(mode);
            lifecycle(mode);
        }
        noiseAndSwitch();
        acoustic();
        overlaps();
    }
}
