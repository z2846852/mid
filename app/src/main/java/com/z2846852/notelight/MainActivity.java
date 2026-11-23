package com.z2846852.notelight;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.view.WindowManager;

/** Landscape, immersive, fully offline. Tap controls or piano keys to explore. */
public final class MainActivity extends Activity {
    private static final int REQUEST_RECORD = 1842;
    private VisualizerView visualizer;
    private ShaderStageView shaderStage;
    private AudioInput audio;
    private UpdatePanel updates;
    private boolean demo = false;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUi();
        FrameLayout stage = new FrameLayout(this);
        shaderStage = new ShaderStageView(this);
        visualizer = new VisualizerView(this);
        visualizer.setShaderStage(shaderStage);
        stage.addView(shaderStage, new FrameLayout.LayoutParams(-1, -1));
        stage.addView(visualizer, new FrameLayout.LayoutParams(-1, -1));
        setContentView(stage);
        shaderStage.showScene(visualizer.getScene());
        updates = new UpdatePanel(this);
        audio = new AudioInput(new AudioInput.Listener() {
            @Override public void onAnalysis(PitchAnalyzer.Result result) {
                runOnUiThread(() -> { if (!demo) visualizer.onNotes(result); });
            }
            @Override public void onError(String message) {
                runOnUiThread(() -> { visualizer.showMessage(message); setDemo(true); });
            }
        });
        visualizer.setActions(new VisualizerView.Actions() {
            @Override public void toggleDemo() { setDemo(!demo); }
            @Override public void toggleMode() {
                PitchAnalyzer.Mode mode = visualizer.nextAnalysisMode();
                audio.setMode(mode);
            }
            @Override public void toggleScene() { visualizer.nextScene(); }
            @Override public void openUpdate() { updates.show(); }
        });
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN |
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void setDemo(boolean enabled) {
        demo = enabled;
        visualizer.setDemo(enabled);
        audio.stop();
        if (!enabled) startMicrophoneIfAllowed();
    }

    private void startMicrophoneIfAllowed() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            audio.start();
        } else if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_RECORD);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        hideSystemUi();
        if (!demo) startMicrophoneIfAllowed();
        shaderStage.onResume();
        if (updates != null) updates.resumePendingInstall();
    }
    @Override protected void onPause() { audio.stop(); shaderStage.onPause(); super.onPause(); }
    @Override protected void onDestroy() { audio.stop(); super.onDestroy(); }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_RECORD) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) audio.start();
            else { visualizer.showMessage("麦克风权限未开放，已切换演示模式"); setDemo(true); }
        }
    }
}
