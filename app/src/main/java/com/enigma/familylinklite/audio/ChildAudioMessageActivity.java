package com.enigma.familylinklite.audio;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.enigma.familylinklite.storage.ChatStore;
import com.enigma.familylinklite.ui.UiFactory;
import java.io.File;
import java.util.Locale;

public class ChildAudioMessageActivity extends Activity {
    private MediaRecorder recorder;
    private MediaPlayer player;
    private File audioFile;
    private Handler timerHandler = new Handler(Looper.getMainLooper());
    private int recordSeconds = 0;
    private boolean isRecording = false;
    private boolean isPlaying = false;

    private TextView statusBadge;
    private TextView timerText;
    private TextView micIcon;
    private Button mainActionBtn;
    private LinearLayout reviewButtons;
    private Button playBtn;
    private Button sendBtn;
    private Button redoBtn;

    private Runnable timerRunnable = new Runnable() {
        @Override
        public void run() {
            if (isRecording) {
                recordSeconds++;
                updateTimerDisplay(recordSeconds);
                if (recordSeconds >= 60) {
                    stopRecording();
                    Toast.makeText(ChildAudioMessageActivity.this, "Maximum duration reached (1 minute)", Toast.LENGTH_SHORT).show();
                    return;
                }
                timerHandler.postDelayed(this, 1000);
            }
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 44);
        }

        buildUI();
    }

    private void buildUI() {
        LinearLayout root = UiFactory.attachFixedRoot(this);
        root.setOrientation(LinearLayout.VERTICAL);

        // Top bar
        UiFactory.addTopBar(this, root, getSharedPreferences("p", 0), null, v -> finish(), "Voice Note");

        // Main content card
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(UiFactory.dp(this, 20), UiFactory.dp(this, 24), UiFactory.dp(this, 20), UiFactory.dp(this, 24));
        
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(UiFactory.panel(this));
        cardBg.setCornerRadius(UiFactory.dp(this, 20));
        cardBg.setStroke(UiFactory.dp(this, 1), UiFactory.border(this));
        card.setBackground(cardBg);

        // Header
        TextView title = UiFactory.text(this, "Voice Note to Parent", 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        card.addView(title);

        statusBadge = UiFactory.mutedText(this, "Tap record and speak into the microphone", 13);
        statusBadge.setGravity(Gravity.CENTER);
        statusBadge.setPadding(0, UiFactory.dp(this, 4), 0, UiFactory.dp(this, 20));
        card.addView(statusBadge);

        // Mic Visual container
        LinearLayout micCircle = new LinearLayout(this);
        micCircle.setOrientation(LinearLayout.VERTICAL);
        micCircle.setGravity(Gravity.CENTER);
        
        GradientDrawable micBg = new GradientDrawable();
        micBg.setShape(GradientDrawable.OVAL);
        micBg.setColor(Color.rgb(239, 246, 255));
        micBg.setStroke(UiFactory.dp(this, 2), Color.rgb(59, 130, 246));
        micCircle.setBackground(micBg);

        micIcon = new TextView(this);
        micIcon.setText("🎙️");
        micIcon.setTextSize(40);
        micIcon.setGravity(Gravity.CENTER);
        micCircle.addView(micIcon);

        card.addView(micCircle, new LinearLayout.LayoutParams(UiFactory.dp(this, 100), UiFactory.dp(this, 100)));

        // Timer Display
        timerText = new TextView(this);
        timerText.setText("00:00");
        timerText.setTextSize(28);
        timerText.setTypeface(Typeface.DEFAULT_BOLD);
        timerText.setTextColor(Color.rgb(15, 23, 42));
        timerText.setGravity(Gravity.CENTER);
        timerText.setPadding(0, UiFactory.dp(this, 14), 0, UiFactory.dp(this, 18));
        card.addView(timerText);

        // Primary Record / Stop Button
        mainActionBtn = UiFactory.primaryButton(this, "🎙️ Start Recording");
        mainActionBtn.setTextSize(15);
        mainActionBtn.setPadding(UiFactory.dp(this, 20), 0, UiFactory.dp(this, 20), 0);
        mainActionBtn.setOnClickListener(v -> {
            if (isRecording) {
                stopRecording();
            } else {
                startRecording();
            }
        });
        card.addView(mainActionBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(this, 48)));

        // Review Action Buttons (Play / Send / Redo)
        reviewButtons = new LinearLayout(this);
        reviewButtons.setOrientation(LinearLayout.VERTICAL);
        reviewButtons.setVisibility(View.GONE);
        reviewButtons.setPadding(0, UiFactory.dp(this, 10), 0, 0);

        LinearLayout playSendRow = new LinearLayout(this);
        playSendRow.setOrientation(LinearLayout.HORIZONTAL);

        playBtn = UiFactory.button(this, "▶️ Play");
        playBtn.setTextSize(13);
        playBtn.setOnClickListener(v -> togglePlayback());
        playSendRow.addView(playBtn, new LinearLayout.LayoutParams(0, UiFactory.dp(this, 44), 1));

        redoBtn = UiFactory.button(this, "🔄 Retake");
        redoBtn.setTextSize(13);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, UiFactory.dp(this, 44), 1);
        rlp.setMargins(UiFactory.dp(this, 8), 0, 0, 0);
        redoBtn.setOnClickListener(v -> resetRecorder());
        playSendRow.addView(redoBtn, rlp);

        reviewButtons.addView(playSendRow);

        sendBtn = UiFactory.primaryButton(this, "📤 Send Voice Note");
        sendBtn.setTextSize(14);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(this, 48));
        slp.topMargin = UiFactory.dp(this, 10);
        sendBtn.setOnClickListener(v -> sendVoiceNote());
        reviewButtons.addView(sendBtn, slp);

        card.addView(reviewButtons, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = UiFactory.dp(this, 16);
        root.addView(card, clp);
    }

    private void startRecording() {
        try {
            audioFile = new File(getCacheDir(), "child_voice_note.m4a");
            if (audioFile.exists()) audioFile.delete();

            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setOutputFile(audioFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();

            isRecording = true;
            recordSeconds = 0;
            updateTimerDisplay(0);

            statusBadge.setText("🔴 Recording voice note... Speak clearly");
            statusBadge.setTextColor(Color.rgb(220, 38, 38));
            mainActionBtn.setText("⏹️ Stop Recording");
            reviewButtons.setVisibility(View.GONE);

            timerHandler.postDelayed(timerRunnable, 1000);
        } catch (Exception e) {
            Toast.makeText(this, "Recording failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            statusBadge.setText("Microphone error: " + e.getMessage());
        }
    }

    private void stopRecording() {
        if (!isRecording) return;
        try {
            isRecording = false;
            timerHandler.removeCallbacks(timerRunnable);

            if (recorder != null) {
                recorder.stop();
                recorder.release();
                recorder = null;
            }

            if (recordSeconds < 1) {
                Toast.makeText(this, "Voice note too short", Toast.LENGTH_SHORT).show();
                resetRecorder();
                return;
            }

            statusBadge.setText("✓ Voice note recorded (" + recordSeconds + "s)");
            statusBadge.setTextColor(Color.rgb(22, 163, 74));
            mainActionBtn.setVisibility(View.GONE);
            reviewButtons.setVisibility(View.VISIBLE);
        } catch (Exception e) {
            Toast.makeText(this, "Error saving audio: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            resetRecorder();
        }
    }

    private void togglePlayback() {
        if (isPlaying) {
            stopPlayback();
        } else {
            startPlayback();
        }
    }

    private void startPlayback() {
        if (audioFile == null || !audioFile.exists()) return;
        try {
            player = new MediaPlayer();
            player.setDataSource(audioFile.getAbsolutePath());
            player.prepare();
            player.setOnCompletionListener(mp -> stopPlayback());
            player.start();

            isPlaying = true;
            playBtn.setText("⏸️ Pause");
            statusBadge.setText("▶️ Playing voice note preview...");
        } catch (Exception e) {
            Toast.makeText(this, "Playback error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopPlayback() {
        if (player != null) {
            try { player.stop(); player.release(); } catch (Exception ignored) {}
            player = null;
        }
        isPlaying = false;
        if (playBtn != null) playBtn.setText("▶️ Play");
        if (statusBadge != null) statusBadge.setText("✓ Voice note recorded (" + recordSeconds + "s)");
    }

    private void resetRecorder() {
        stopPlayback();
        isRecording = false;
        recordSeconds = 0;
        updateTimerDisplay(0);
        statusBadge.setText("Tap record and speak into the microphone");
        statusBadge.setTextColor(UiFactory.mutedTextColor(this));
        mainActionBtn.setVisibility(View.VISIBLE);
        mainActionBtn.setText("🎙️ Start Recording");
        reviewButtons.setVisibility(View.GONE);
    }

    private void sendVoiceNote() {
        if (audioFile == null || !audioFile.exists()) {
            Toast.makeText(this, "Record an audio note first", Toast.LENGTH_SHORT).show();
            return;
        }
        stopPlayback();

        String duration = recordSeconds + "s";
        String stamp = new java.text.SimpleDateFormat("HH:mm", Locale.US).format(new java.util.Date());
        getSharedPreferences("p", 0).edit()
                .putString("lastChildAudioMessage", stamp)
                .putInt("lastChildAudioDuration", recordSeconds)
                .apply();

        ChatStore.append(this, "child", "🎙️ Voice note (" + duration + ")", "delivered");
        Toast.makeText(this, "Voice note sent to parent!", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void updateTimerDisplay(int totalSecs) {
        int m = totalSecs / 60;
        int s = totalSecs % 60;
        timerText.setText(String.format(Locale.US, "%02d:%02d", m, s));
    }

    @Override
    protected void onDestroy() {
        timerHandler.removeCallbacks(timerRunnable);
        try { if (recorder != null) { recorder.release(); recorder = null; } } catch (Exception ignored) {}
        try { if (player != null) { player.release(); player = null; } } catch (Exception ignored) {}
        super.onDestroy();
    }
}
