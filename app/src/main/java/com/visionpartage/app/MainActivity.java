
package com.visionpartage.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import java.security.SecureRandom;

public class MainActivity extends ComponentActivity {
    private static final String PREFS = "visionpartage";
    private EditText serverUrl;
    private EditText roomCode;
    private TextView status;
    private boolean sharing = false;

    private final ActivityResultLauncher<Intent> capturePermission =
        registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) {
                status.setText("Capture refusée");
                return;
            }
            saveSettings();
            Intent service = new Intent(this, ScreenShareService.class);
            service.setAction(ScreenShareService.ACTION_START);
            service.putExtra(ScreenShareService.EXTRA_RESULT_CODE, result.getResultCode());
            service.putExtra(ScreenShareService.EXTRA_DATA, result.getData());
            service.putExtra(ScreenShareService.EXTRA_SERVER, serverUrl.getText().toString().trim());
            service.putExtra(ScreenShareService.EXTRA_ROOM, roomCode.getText().toString().trim());
            startForegroundServiceCompat(service);
            sharing = true;
            updateButton();
            status.setText("Partage démarré — code " + roomCode.getText());
        });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        serverUrl = findViewById(R.id.server_url);
        roomCode = findViewById(R.id.room_code);
        status = findViewById(R.id.status);
        Button startStop = findViewById(R.id.start_stop);
        Button generate = findViewById(R.id.generate_room);

        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String savedServer = prefs.getString("server", BuildConfig.DEFAULT_SIGNALING_URL);
        serverUrl.setText(savedServer);
        roomCode.setText(prefs.getString("room", createRoomCode()));

        generate.setOnClickListener(view -> roomCode.setText(createRoomCode()));
        startStop.setOnClickListener(view -> {
            if (sharing) stopSharing();
            else requestScreenCapture();
        });
    }

    private void requestScreenCapture() {
        String server = serverUrl.getText().toString().trim();
        String room = roomCode.getText().toString().trim();
        if (!server.matches("(?i)^wss?://.+")) {
            Toast.makeText(this, "Adresse WebSocket invalide", Toast.LENGTH_LONG).show();
            return;
        }
        if (!room.matches("[A-Za-z0-9_-]{4,64}")) {
            Toast.makeText(this, "Code de salle invalide", Toast.LENGTH_LONG).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100);
        }

        MediaProjectionManager manager =
            (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        capturePermission.launch(manager.createScreenCaptureIntent());
    }

    private void stopSharing() {
        Intent service = new Intent(this, ScreenShareService.class);
        service.setAction(ScreenShareService.ACTION_STOP);
        startService(service);
        sharing = false;
        updateButton();
        status.setText("Partage arrêté");
    }

    private void updateButton() {
        Button startStop = findViewById(R.id.start_stop);
        startStop.setText(sharing ? "Arrêter le partage" : "Commencer le partage");
    }

    private void saveSettings() {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("server", serverUrl.getText().toString().trim())
            .putString("room", roomCode.getText().toString().trim())
            .apply();
    }

    private void startForegroundServiceCompat(Intent intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    private String createRoomCode() {
        char[] alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
        SecureRandom random = new SecureRandom();
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            code.append(alphabet[random.nextInt(alphabet.length)]);
        }
        return code.toString();
    }
}
