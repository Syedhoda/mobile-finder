package com.mobilefinder;

import android.content.SharedPreferences;
import android.media.*;
import android.os.*;
import android.view.WindowManager;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import android.content.Intent;
import android.os.Bundle;

public class AlarmActivity extends AppCompatActivity {

    private AudioTrack audioTrack;
    private Vibrator vibrator;
    private volatile boolean alarmRunning = false;
    private Thread alarmThread;
    private WakeLock wakeLock;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Show over lock screen and turn screen on
        getWindow().addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON   |
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON   |
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        );

        setContentView(R.layout.activity_alarm);

        String reason = getIntent().getStringExtra("reason");
        if (reason == null) reason = "Triggered";
        ((TextView) findViewById(R.id.tvReason)).setText(reason);

        findViewById(R.id.btnStopAlarm).setOnClickListener(v -> stopAlarm());

        // Acquire wake lock
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(
            PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "MobileFinder:alarm");
        wakeLock.acquire(60_000); // max 60 seconds

        startAlarm();
    }

    private void startAlarm() {
        alarmRunning = true;

        SharedPreferences prefs = getSharedPreferences("MobileFinderPrefs", MODE_PRIVATE);
        int volumePct = prefs.getInt("volume", 80);
        float vol = volumePct / 100f;

        // Force audio stream to max even in silent mode
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        am.setStreamVolume(AudioManager.STREAM_ALARM,
            am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);

        // Vibration pattern: short-short-long repeating
        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        long[] pattern = {0, 200, 100, 200, 100, 600, 300};
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0));
        } else {
            vibrator.vibrate(pattern, 0);
        }

        // Generate alarm tone using AudioTrack (bypasses silent mode on STREAM_ALARM)
        alarmThread = new Thread(() -> {
            int sampleRate = 44100;
            int bufSize = AudioTrack.getMinBufferSize(sampleRate,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);

            audioTrack = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
                .setAudioFormat(new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build())
                .setBufferSizeInBytes(bufSize * 4)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();

            audioTrack.setVolume(vol);
            audioTrack.play();

            // Note frequencies for alert pattern
            int[] freqs = {880, 1100, 880, 1100, 660, 880, 1320, 880};
            int noteLen = (int)(sampleRate * 0.18f); // 180ms per note
            int gapLen  = (int)(sampleRate * 0.05f); // 50ms gap
            short[] silence = new short[gapLen];

            while (alarmRunning && !Thread.interrupted()) {
                for (int freq : freqs) {
                    if (!alarmRunning) break;
                    short[] note = generateTone(freq, noteLen, sampleRate, vol);
                    audioTrack.write(note, 0, note.length);
                    audioTrack.write(silence, 0, silence.length);
                }
                // Pause between patterns
                short[] pause = new short[(int)(sampleRate * 0.3f)];
                audioTrack.write(pause, 0, pause.length);
            }
        });
        alarmThread.start();
    }

    private short[] generateTone(int freq, int samples, int sampleRate, float amplitude) {
        short[] buf = new short[samples];
        for (int i = 0; i < samples; i++) {
            double angle = 2.0 * Math.PI * freq * i / sampleRate;
            // Square-ish wave (mix of harmonics for piercing tone)
            double val = Math.sin(angle) + 0.4 * Math.sin(3 * angle) + 0.2 * Math.sin(5 * angle);
            // Envelope: fade in 10ms, fade out 20ms
            double env = 1.0;
            int fadeIn  = sampleRate / 100;
            int fadeOut = sampleRate / 50;
            if (i < fadeIn)            env = (double) i / fadeIn;
            if (i > samples - fadeOut) env = (double)(samples - i) / fadeOut;
            buf[i] = (short)(val * env * amplitude * Short.MAX_VALUE * 0.6);
        }
        return buf;
    }

    private void stopAlarm() {
        alarmRunning = false;
        if (alarmThread != null) { alarmThread.interrupt(); alarmThread = null; }
        if (audioTrack != null) {
            try { audioTrack.stop(); audioTrack.release(); } catch (Exception ignored) {}
            audioTrack = null;
        }
        if (vibrator != null) { vibrator.cancel(); }
        if (wakeLock != null && wakeLock.isHeld()) { wakeLock.release(); }
        finish();
    }

    @Override
    protected void onDestroy() {
        stopAlarm();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        stopAlarm();
    }
}
