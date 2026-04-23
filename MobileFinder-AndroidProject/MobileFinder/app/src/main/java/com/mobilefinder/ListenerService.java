package com.mobilefinder;

import android.app.*;
import android.content.*;
import android.media.*;
import android.os.*;
import android.speech.*;
import android.util.Log;
import androidx.core.app.NotificationCompat;
import java.util.ArrayList;

public class ListenerService extends Service {

    public static final String ACTION_START  = "START";
    public static final String ACTION_STOP   = "STOP";
    public static final String ACTION_UPDATE = "UPDATE";

    private static final String CHANNEL_ID = "MobileFinderChannel";
    private static final String TAG = "ListenerService";

    private SharedPreferences prefs;
    private AudioRecord audioRecord;
    private Thread listenThread;
    private volatile boolean running = false;

    private SpeechRecognizer speechRecognizer;
    private boolean recognizerRunning = false;

    // Clap detection state
    private long lastClapTime = 0;
    private int clapCount = 0;

    private Handler mainHandler;

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("MobileFinderPrefs", MODE_PRIVATE);
        mainHandler = new Handler(Looper.getMainLooper());
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) { startForegroundWithNotification(); return START_STICKY; }

        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopListening();
            prefs.edit().putBoolean("service_running", false).apply();
            stopForeground(true);
            stopSelf();
        } else if (ACTION_START.equals(action)) {
            startForegroundWithNotification();
            startListening();
            prefs.edit().putBoolean("service_running", true).apply();
        } else if (ACTION_UPDATE.equals(action)) {
            // Settings updated — restart listeners
            stopListening();
            startListening();
        }
        return START_STICKY;
    }

    private void startForegroundWithNotification() {
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Mobile Finder Active")
            .setContentText("Listening for claps and voice commands...")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE))
            .addAction(android.R.drawable.ic_delete, "Stop",
                PendingIntent.getService(this, 0,
                    new Intent(this, ListenerService.class).setAction(ACTION_STOP),
                    PendingIntent.FLAG_IMMUTABLE))
            .build();
        startForeground(1, notification);
    }

    private void startListening() {
        if (running) return;
        running = true;

        boolean clapEnabled  = prefs.getBoolean("clap_enabled", true);
        boolean voiceEnabled = prefs.getBoolean("voice_enabled", true);

        if (clapEnabled) startClapDetection();
        if (voiceEnabled) mainHandler.post(this::startVoiceRecognition);
    }

    private void stopListening() {
        running = false;
        if (listenThread != null) { listenThread.interrupt(); listenThread = null; }
        if (audioRecord != null) {
            try { audioRecord.stop(); audioRecord.release(); } catch (Exception ignored) {}
            audioRecord = null;
        }
        mainHandler.post(this::stopVoiceRecognition);
    }

    // ─── Clap Detection ──────────────────────────────────────────────────────

    private void startClapDetection() {
        int sampleRate  = 44100;
        int bufferSize  = AudioRecord.getMinBufferSize(sampleRate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);

        try {
            audioRecord = new AudioRecord(MediaRecorder.AudioSource.MIC,
                sampleRate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, bufferSize * 4);
            audioRecord.startRecording();
        } catch (SecurityException e) {
            Log.e(TAG, "Mic permission missing", e);
            return;
        }

        final short[] buffer = new short[bufferSize];

        listenThread = new Thread(() -> {
            while (running && !Thread.interrupted()) {
                int read = audioRecord.read(buffer, 0, buffer.length);
                if (read <= 0) continue;

                // Calculate RMS amplitude
                long sum = 0;
                for (int i = 0; i < read; i++) sum += (long) buffer[i] * buffer[i];
                double rms = Math.sqrt((double) sum / read);

                int sensitivity = prefs.getInt("sensitivity", 50);
                // Map sensitivity 0-100 to threshold 8000-2000 (higher sensitivity = lower threshold)
                double threshold = 8000 - (sensitivity * 60);

                if (rms > threshold) {
                    long now = System.currentTimeMillis();
                    if (now - lastClapTime > 100 && now - lastClapTime < 900) {
                        clapCount++;
                        if (clapCount >= 2) {
                            clapCount = 0;
                            triggerAlarm("Double clap detected 👏");
                        }
                    } else if (now - lastClapTime >= 900) {
                        clapCount = 1;
                    }
                    lastClapTime = now;
                }
            }
        });
        listenThread.setPriority(Thread.MAX_PRIORITY);
        listenThread.start();
    }

    // ─── Voice Recognition ───────────────────────────────────────────────────

    private void startVoiceRecognition() {
        if (recognizerRunning || !SpeechRecognizer.isRecognitionAvailable(this)) return;
        recognizerRunning = true;
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);

        speechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onResults(Bundle results) {
                ArrayList<String> matches =
                    results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null) {
                    for (String text : matches) {
                        String lower = text.toLowerCase();
                        if (lower.contains("mobile") || lower.contains("phone")
                                || lower.contains("ring") || lower.contains("find my")) {
                            triggerAlarm("Voice: \"" + text + "\" 🗣️");
                            return;
                        }
                    }
                }
                // Restart listening
                if (running && prefs.getBoolean("voice_enabled", true)) {
                    recognizerRunning = false;
                    mainHandler.postDelayed(() -> startVoiceRecognition(), 500);
                }
            }
            @Override public void onError(int error) {
                recognizerRunning = false;
                if (running && prefs.getBoolean("voice_enabled", true)) {
                    mainHandler.postDelayed(() -> startVoiceRecognition(), 1000);
                }
            }
            @Override public void onEndOfSpeech() {
                // results will come via onResults
            }
            @Override public void onReadyForSpeech(Bundle p) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float r) {}
            @Override public void onBufferReceived(byte[] b) {}
            @Override public void onPartialResults(Bundle b) {
                ArrayList<String> partial =
                    b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (partial != null) {
                    for (String text : partial) {
                        String lower = text.toLowerCase();
                        if (lower.contains("mobile") || lower.contains("phone")
                                || lower.contains("ring")) {
                            triggerAlarm("Voice: \"" + text + "\" 🗣️");
                            return;
                        }
                    }
                }
            }
            @Override public void onEvent(int t, Bundle b) {}
        });

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-GB");
        intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        speechRecognizer.startListening(intent);
    }

    private void stopVoiceRecognition() {
        recognizerRunning = false;
        if (speechRecognizer != null) {
            try { speechRecognizer.destroy(); } catch (Exception ignored) {}
            speechRecognizer = null;
        }
    }

    // ─── Trigger Alarm ───────────────────────────────────────────────────────

    private void triggerAlarm(String reason) {
        Log.d(TAG, "Alarm triggered: " + reason);
        mainHandler.post(() -> {
            Intent i = new Intent(this, AlarmActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            i.putExtra("reason", reason);
            startActivity(i);
        });
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "Mobile Finder", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Background listening service");
            getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        stopListening();
        prefs.edit().putBoolean("service_running", false).apply();
        super.onDestroy();
    }
}
