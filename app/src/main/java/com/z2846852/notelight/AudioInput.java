package com.z2846852.notelight;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Process;

/** Owns the capture thread; the listener receives analysis on that thread. */
public final class AudioInput {
    public interface Listener {
        void onAnalysis(PitchAnalyzer.Result result);
        void onError(String message);
    }

    private volatile boolean running;
    private volatile PitchAnalyzer.Mode mode = PitchAnalyzer.Mode.POLY;
    private Thread thread;
    private AudioRecord record;
    private final PitchAnalyzer analyzer = new PitchAnalyzer();
    private final Listener listener;

    public AudioInput(Listener listener) { this.listener = listener; }
    public void setMode(PitchAnalyzer.Mode mode) { this.mode = mode; }

    public synchronized void start() {
        if (running) return;
        int minSize = AudioRecord.getMinBufferSize(PitchAnalyzer.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minSize <= 0) {
            listener.onError("设备不支持 22050 Hz 麦克风输入");
            return;
        }
        int buffer = Math.max(minSize * 2, PitchAnalyzer.FFT_SIZE * 2);
        // UNPROCESSED is preferred for music. Some devices do not support it, so
        // retry without speech-oriented AGC/NS first, and MIC as a last resort.
        int[] sources = {MediaRecorder.AudioSource.UNPROCESSED,
                MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC};
        for (int source : sources) {
            AudioRecord candidate = null;
            try {
                candidate = new AudioRecord(source, PitchAnalyzer.SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, buffer);
                if (candidate.getState() != AudioRecord.STATE_INITIALIZED)
                    throw new IllegalStateException("初始化失败");
                candidate.startRecording();
                record = candidate;
                break;
            } catch (Exception ignored) {
                if (candidate != null) {
                    try { candidate.release(); } catch (Exception ignored2) { }
                }
            }
        }
        if (record == null) {
            listener.onError("无法开启麦克风，请检查权限或是否被其他应用占用");
            return;
        }
        analyzer.reset();
        running = true;
        thread = new Thread(this::loop, "NoteLight-AudioDSP");
        thread.start();
    }

    private void loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        short[] temp = new short[PitchAnalyzer.HOP_SIZE];
        float[] ring = new float[PitchAnalyzer.FFT_SIZE];
        float[] ordered = new float[PitchAnalyzer.FFT_SIZE];
        int writePos = 0, valid = 0, sinceLast = 0;
        PitchAnalyzer.Mode previousMode = mode;
        while (running) {
            AudioRecord local = record;
            if (local == null) break;
            int length;
            try {
                length = local.read(temp, 0, temp.length, AudioRecord.READ_BLOCKING);
            } catch (Exception e) {
                if (running) listener.onError("录音异常：" + e.getMessage());
                break;
            }
            if (length < 0) {
                if (running) listener.onError("录音读取失败：" + length);
                break;
            }
            if (length == 0) continue;
            for (int i = 0; i < length; i++) {
                ring[writePos] = temp[i] / 32768f;
                writePos = (writePos + 1) % ring.length;
            }
            valid = Math.min(ring.length, valid + length);
            sinceLast += length;
            if (valid == ring.length && sinceLast >= PitchAnalyzer.HOP_SIZE) {
                sinceLast = 0;
                for (int i = 0; i < ring.length; i++)
                    ordered[i] = ring[(writePos + i) % ring.length];
                PitchAnalyzer.Mode currentMode = mode;
                if (currentMode != previousMode) {
                    analyzer.reset();
                    previousMode = currentMode;
                }
                listener.onAnalysis(analyzer.analyze(ordered, currentMode));
            }
        }
        synchronized (this) {
            if (record != null) {
                try { record.stop(); } catch (Exception ignored) { }
                record.release();
                record = null;
            }
            running = false;
        }
    }

    public void stop() {
        Thread toJoin;
        synchronized (this) {
            running = false;
            if (record != null) {
                try { record.stop(); } catch (Exception ignored) { }
            }
            toJoin = thread;
        }
        if (toJoin != null && toJoin != Thread.currentThread()) {
            try { toJoin.join(350); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
