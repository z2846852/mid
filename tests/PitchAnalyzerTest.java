import com.z2846852.notelight.PitchAnalyzer;
import java.util.Arrays;

public class PitchAnalyzerTest {
    private static float[] sine(double... hz) {
        float[] s = new float[PitchAnalyzer.FFT_SIZE];
        for (int i = 0; i < s.length; i++) {
            double v = 0;
            for (double f : hz) v += Math.sin(2 * Math.PI * f * i / PitchAnalyzer.SAMPLE_RATE) / hz.length;
            s[i] = (float) (v * 0.58);
        }
        return s;
    }
    private static void testSingle(double hz, int expectedMidi) {
        PitchAnalyzer a = new PitchAnalyzer();
        PitchAnalyzer.Result r = a.analyze(sine(hz), PitchAnalyzer.Mode.SOLO);
        if (r.notes.length < 1 || Math.abs(r.notes[0] - expectedMidi) > 0) {
            throw new AssertionError("YIN " + hz + " expected=" + expectedMidi + " got=" + Arrays.toString(r.notes) + " hz=" + r.frequency);
        }
        System.out.println("OK solo " + hz + " Hz -> " + Arrays.toString(r.notes) + " (" + r.frequency + "Hz)");
    }
    public static void main(String[] args) {
        testSingle(440, 69);
        testSingle(261.625565, 60);
        testSingle(659.255, 76);
        PitchAnalyzer a = new PitchAnalyzer();
        PitchAnalyzer.Result poly = a.analyze(sine(261.625565, 329.627557, 391.995436), PitchAnalyzer.Mode.POLY);
        System.out.println("POLY C major " + Arrays.toString(poly.notes) + " " + Arrays.toString(poly.strengths));
        int[] sorted = poly.notes.clone();
        Arrays.sort(sorted);
        if (!Arrays.equals(sorted, new int[]{60, 64, 67})) {
            throw new AssertionError("Poly triad demo returned incorrect notes: " + Arrays.toString(sorted));
        }
        PitchAnalyzer.Result silence = a.analyze(new float[PitchAnalyzer.FFT_SIZE], PitchAnalyzer.Mode.POLY);
        if (silence.notes.length != 0) throw new AssertionError("Silence should not generate pitch events");
        System.out.println("NOTE NAMES: " + PitchAnalyzer.noteName(60) + " and " + PitchAnalyzer.noteName(108));
    }
}
