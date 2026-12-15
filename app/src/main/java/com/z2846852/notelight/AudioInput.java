package com.z2846852.notelight;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Process;

/** PCM stays on the capture thread; only timestamp-independent note snapshots
 * are delivered to the UI. Each session exclusively owns its AudioRecord. */
public final class AudioInput {
    public interface Listener {
        void onAnalysis(PitchAnalyzer.Result result);
        void onError(String message);
    }

    private final Listener listener;
    private volatile AudioRecord active;
    private volatile PitchAnalyzer.Mode mode = PitchAnalyzer.Mode.POLY;

    public AudioInput(Listener listener) { this.listener = listener; }
    public void setMode(PitchAnalyzer.Mode mode) { this.mode = mode; }

    public synchronized void start() {
        if (active != null) return;
        // Prefer unprocessed PCM. 44100 Hz is Android's guaranteed fallback;
        // downsample before analysis rather than silently doubling every pitch.
        for (int ratio : new int[]{1, 2}) {
            int rate = PitchAnalyzer.SAMPLE_RATE * ratio;
            int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) continue;
            for (int source : new int[]{MediaRecorder.AudioSource.UNPROCESSED,
                    MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC}) {
                AudioRecord recorder = open(source, rate,
                        Math.max(min * 2, 8 * PitchAnalyzer.HOP_SIZE * ratio));
                if (recorder == null) continue;
                active = recorder;
                new Thread(() -> loop(recorder, ratio), "NoteLight-AudioDSP").start();
                return;
            }
        }
        listener.onError("无法开启麦克风，请检查权限或是否被其他应用占用");
    }

    private static AudioRecord open(int source, int rate, int bytes) {
        AudioRecord recorder = null;
        try {
            recorder = new AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, bytes);
            if (recorder.getState() == AudioRecord.STATE_INITIALIZED) {
                recorder.startRecording();
                if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING)
                    return recorder;
            }
        } catch (RuntimeException ignored) { /* Try the next source or rate. */ }
        if (recorder != null) recorder.release();
        return null;
    }

    private void loop(AudioRecord recorder, int ratio) {
        String failure = null;
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
            PitchAnalyzer.PcmStream stream = new PitchAnalyzer.PcmStream(PitchAnalyzer.SAMPLE_RATE * ratio);
            short[] pcm = new short[PitchAnalyzer.HOP_SIZE * ratio];
            int used = 0, emptyReads = 0;
            while (active == recorder) {
                int n = recorder.read(pcm, used, pcm.length - used, AudioRecord.READ_BLOCKING);
                if (n == 0 && ++emptyReads < 4) continue;
                if (n <= 0) {
                    failure = "麦克风读取失败：" + n;
                    break;
                }
                emptyReads = 0;
                used += n;
                if (used < pcm.length) continue;
                used = 0;
                // First hop goes straight into a zero-padded window. Waiting
                // for all 8192 samples cost 372 ms even on a warm microphone.
                PitchAnalyzer.Result result = stream.accept(pcm, mode);
                if (active == recorder && mode == result.mode) listener.onAnalysis(result);
            }
        } catch (RuntimeException e) {
            failure = "麦克风异常：" + e.getClass().getSimpleName();
        } finally {
            synchronized (this) {
                // A rapid pause/resume may already have started a new session.
                // Never stop that session or report the old session's error.
                boolean current = active == recorder;
                if (current) active = null;
                try { recorder.stop(); } catch (IllegalStateException ignored) { }
                recorder.release();
                if (current && failure != null) listener.onError(failure);
            }
        }
    }

    public synchronized void stop() {
        AudioRecord recorder = active;
        active = null;
        if (recorder != null) {
            // Unblock read(); its owner releases the recorder in finally.
            try { recorder.stop(); } catch (IllegalStateException ignored) { }
        }
    }
}
