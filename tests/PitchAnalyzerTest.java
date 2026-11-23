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

    public static void main(String[] args) {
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
    }
}
