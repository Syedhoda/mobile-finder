package com.mobilefinder;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private static final int PERMISSION_REQUEST_CODE = 100;
    private Switch switchEnable;
    private Switch switchClap;
    private Switch switchVoice;
    private SeekBar seekSensitivity;
    private SeekBar seekVolume;
    private TextView tvSensitivity, tvVolume, tvStatus;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences("MobileFinderPrefs", MODE_PRIVATE);
        initViews();
        requestAllPermissions();
    }

    private void initViews() {
        switchEnable      = findViewById(R.id.switchEnable);
        switchClap        = findViewById(R.id.switchClap);
        switchVoice       = findViewById(R.id.switchVoice);
        seekSensitivity   = findViewById(R.id.seekSensitivity);
        seekVolume        = findViewById(R.id.seekVolume);
        tvSensitivity     = findViewById(R.id.tvSensitivity);
        tvVolume          = findViewById(R.id.tvVolume);
        tvStatus          = findViewById(R.id.tvStatus);

        // Restore saved settings
        switchClap.setChecked(prefs.getBoolean("clap_enabled", true));
        switchVoice.setChecked(prefs.getBoolean("voice_enabled", true));
        seekSensitivity.setProgress(prefs.getInt("sensitivity", 50));
        seekVolume.setProgress(prefs.getInt("volume", 80));
        updateLabels();

        switchEnable.setOnCheckedChangeListener((btn, checked) -> {
            if (checked) startService();
            else stopService();
        });

        switchClap.setOnCheckedChangeListener((btn, checked) -> {
            prefs.edit().putBoolean("clap_enabled", checked).apply();
            sendUpdateToService();
        });

        switchVoice.setOnCheckedChangeListener((btn, checked) -> {
            prefs.edit().putBoolean("voice_enabled", checked).apply();
            sendUpdateToService();
        });

        seekSensitivity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                prefs.edit().putInt("sensitivity", p).apply();
                tvSensitivity.setText(p + "%");
                sendUpdateToService();
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });

        seekVolume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                prefs.edit().putInt("volume", p).apply();
                tvVolume.setText(p + "%");
                sendUpdateToService();
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });

        // Test alarm button
        findViewById(R.id.btnTest).setOnClickListener(v -> {
            Intent i = new Intent(this, AlarmActivity.class);
            i.putExtra("reason", "Test alarm");
            startActivity(i);
        });
    }

    private void updateLabels() {
        tvSensitivity.setText(seekSensitivity.getProgress() + "%");
        tvVolume.setText(seekVolume.getProgress() + "%");
    }

    private void requestAllPermissions() {
        List<String> needed = new ArrayList<>();

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS);
            }
        }

        if (!needed.isEmpty()) {
            new AlertDialog.Builder(this)
                .setTitle("Permissions Required")
                .setMessage("Mobile Finder needs microphone access to listen for claps/voice, and notification permission to run in the background — even when your phone is silent.")
                .setPositiveButton("Grant Permissions", (d, w) ->
                    ActivityCompat.requestPermissions(this,
                        needed.toArray(new String[0]), PERMISSION_REQUEST_CODE))
                .setNegativeButton("Cancel", null)
                .setCancelable(false)
                .show();
        } else {
            onPermissionsGranted();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE) {
            boolean allGranted = true;
            for (int r : grantResults) {
                if (r != PackageManager.PERMISSION_GRANTED) { allGranted = false; break; }
            }
            if (allGranted) {
                onPermissionsGranted();
            } else {
                new AlertDialog.Builder(this)
                    .setTitle("Permission Denied")
                    .setMessage("Without microphone permission the app cannot detect claps or voice. Please enable it in Settings.")
                    .setPositiveButton("Open Settings", (d, w) -> {
                        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                        i.setData(Uri.parse("package:" + getPackageName()));
                        startActivity(i);
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            }
        }
    }

    private void onPermissionsGranted() {
        tvStatus.setText("All permissions granted");
        switchEnable.setEnabled(true);
        // Auto-start service
        switchEnable.setChecked(true);
        startService();
    }

    private void startService() {
        tvStatus.setText("Listening in background...");
        Intent intent = new Intent(this, ListenerService.class);
        intent.setAction(ListenerService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    private void stopService() {
        tvStatus.setText("Service stopped");
        Intent intent = new Intent(this, ListenerService.class);
        intent.setAction(ListenerService.ACTION_STOP);
        startService(intent);
    }

    private void sendUpdateToService() {
        Intent intent = new Intent(this, ListenerService.class);
        intent.setAction(ListenerService.ACTION_UPDATE);
        startService(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean running = prefs.getBoolean("service_running", false);
        switchEnable.setChecked(running);
        tvStatus.setText(running ? "Listening in background..." : "Service stopped");
    }
}
