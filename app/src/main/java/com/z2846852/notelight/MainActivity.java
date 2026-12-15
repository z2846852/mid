package com.z2846852.notelight;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.Toast;

/** No microphone failure may silently change the performance to a synthetic one. */
public final class MainActivity extends Activity implements StageControls.Actions {
    private static final int REQUEST_RECORD = 1842;
    private StageControls controls;
    private VisualizerView visualizer;
    private UpdatePanel updates;
    private AudioInput audio;
    private PitchAnalyzer.Mode mode = PitchAnalyzer.Mode.POLY;
    private boolean resumed, projection, circular, permissionPending, permissionAsked;
    private int demo = -1, generation;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        controls = new StageControls(this, this);
        visualizer = new VisualizerView(this, controls);
        visualizer.setOnClickListener(v -> project());
        FrameLayout stage = new FrameLayout(this);
        stage.addView(visualizer, new FrameLayout.LayoutParams(-1,-1));
        stage.addView(controls, new FrameLayout.LayoutParams(-1,-2));
        stage.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                android.view.DisplayCutout cutout = insets.getDisplayCutout();
                controls.setPadding(dp(10)+cutout.getSafeInsetLeft(),dp(3)+cutout.getSafeInsetTop(),
                        dp(6)+cutout.getSafeInsetRight(),dp(3));
            } else controls.setPadding(dp(10),dp(3),dp(6),dp(3));
            return insets;
        });
        setContentView(stage);
        hideSystemUi();
        updates = new UpdatePanel(this);
        android.content.SharedPreferences prefs = getSharedPreferences("stage", MODE_PRIVATE);
        // Existing installs keep their last microphone path. Experiments are opt-in.
        String saved = prefs.getString("detector", prefs.getBoolean("voice",false) ? "SOLO" : "POLY");
        try { selectMode(PitchAnalyzer.Mode.valueOf(saved)); }
        catch (IllegalArgumentException ignored) { selectMode(PitchAnalyzer.Mode.POLY); }
        selectScene(prefs.getBoolean("rings",false));
    }

    private int dp(int n) { return Math.round(getResources().getDisplayMetrics().density * n); }

    private void hideSystemUi() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN |
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) hideSystemUi();
    }

    @Override public void selectMode(PitchAnalyzer.Mode value) {
        if (mode == value) return;
        mode = value;
        controls.setMode(mode);
        visualizer.clear();
        if (audio != null) audio.setMode(mode);
        getSharedPreferences("stage", MODE_PRIVATE).edit().putString("detector", mode.name())
                .putBoolean("voice", mode == PitchAnalyzer.Mode.SOLO).apply();
    }

    @Override public void selectScene(boolean rings) {
        if (circular == rings) return;
        circular = rings;
        visualizer.setScene(rings);
        controls.setScene(rings);
        getSharedPreferences("stage", MODE_PRIVATE).edit().putBoolean("rings", rings).apply();
    }

    @Override public void project() {
        if (!projection && demo < 0 && audio == null) {
            Toast.makeText(this, "先开启麦克风，或从 ••• 选择演示", Toast.LENGTH_SHORT).show();
            return;
        }
        projection = !projection;
        controls.setVisibility(projection ? View.GONE : View.VISIBLE);
        visualizer.setProjecting(projection);
        hideSystemUi();
    }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (code == KeyEvent.KEYCODE_SPACE || (projection && (code == KeyEvent.KEYCODE_DPAD_CENTER
                || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_ESCAPE))) {
            if (event.getRepeatCount() == 0) project();
            return true;
        }
        if (projection && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            selectScene(code == KeyEvent.KEYCODE_DPAD_LEFT);
            return true;
        }
        return super.onKeyDown(code,event);
    }

    @Override public void onBackPressed() {
        if (projection) project();
        else super.onBackPressed();
    }

    @Override public void selectDemo(int index) {
        stopAudio();
        demo = index;
        controls.setDemo(index);
        visualizer.setDemo(index);
        if (index < 0) startAudio();
    }

    @Override public void update() { updates.show(); }

    @Override public void retry() {
        if (permissionAsked && !granted() && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        } else {
            permissionAsked = false;
            startAudio();
        }
    }

    private boolean granted() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void startAudio() {
        if (audio != null || !resumed || demo >= 0 || permissionPending) return;
        if (!granted()) {
            if (permissionAsked) {
                fault("麦克风未授权", shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
                        ? "点此重新授权" : "点此打开应用设置");
            } else {
                permissionPending = permissionAsked = true;
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_RECORD);
            }
            return;
        }
        controls.fault("", "");
        int run = ++generation;
        audio = new AudioInput(new AudioInput.Listener() {
            @Override public void onAnalysis(PitchAnalyzer.Result result) {
                long received = SystemClock.uptimeMillis();
                runOnUiThread(() -> {
                    if (generation == run && result.mode == mode && SystemClock.uptimeMillis() - received < NoteTimeline.STALE_MS)
                        visualizer.onNotes(result, received);
                });
            }
            @Override public void onError(String message) {
                runOnUiThread(() -> {
                    if (generation != run) return;
                    stopAudio();
                    fault("麦克风不可用","点此重试");
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                });
            }
        });
        audio.setMode(mode);
        audio.start();
    }

    private void stopAudio() {
        generation++;
        if (audio != null) audio.stop();
        audio = null;
    }

    private void fault(String title, String action) {
        if (projection) project();
        visualizer.clear();
        controls.fault(title,action);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        hideSystemUi();
        visualizer.setRunning(true);
        startAudio();
        updates.resumePendingInstall();
    }

    @Override protected void onPause() {
        resumed = false;
        stopAudio();
        visualizer.setRunning(false);
        super.onPause();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code,permissions,grants);
        if (code == REQUEST_RECORD) {
            permissionPending = false;
            startAudio();
        }
    }
}
