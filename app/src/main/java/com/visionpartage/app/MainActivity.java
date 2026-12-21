
package com.visionpartage.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.view.View;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;

import java.security.SecureRandom;

public class MainActivity extends ComponentActivity {
    private static final String PREFS = "visionpartage";
    private EditText serverUrl;
    private EditText roomCode;
    private TextView status;
    private CheckBox allowRemoteControl;
    private boolean sharing = false;
    private boolean pendingLocalMode;
    private WifiManager.LocalOnlyHotspotReservation hotspotReservation;
    private WifiManager.LocalOnlyHotspotCallback hotspotCallback;
    private Button startStopButton;
    private Button startLocalButton;
    private Button accessibilitySettingsButton;
    private Button generateButton;
    private Button receiveLocalButton;
    private EditText profileName;
    private ImageView profilePhoto;
    private TextView profileStatus;
    private String selectedAvatar;

    private final ActivityResultLauncher<String> photoPicker =
        registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri == null) return;
            try {
                selectedAvatar = UserProfile.encodeAvatar(this, uri);
                Bitmap avatar = UserProfile.decodeAvatar(selectedAvatar);
                if (avatar != null) profilePhoto.setImageBitmap(avatar);
                profileStatus.setText("Photo choisie. Enregistre ton profil pour continuer.");
            } catch (Exception exception) {
                Toast.makeText(this, "Photo invalide ou inaccessible.", Toast.LENGTH_LONG).show();
            }
        });

    private final ActivityResultLauncher<Intent> capturePermission =
        registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) {
                status.setText("Capture refusée");
                closeHotspot();
                return;
            }
            if (!pendingLocalMode) saveSettings();
            Intent service = new Intent(this, ScreenShareService.class);
            service.setAction(ScreenShareService.ACTION_START);
            service.putExtra(ScreenShareService.EXTRA_RESULT_CODE, result.getResultCode());
            service.putExtra(ScreenShareService.EXTRA_DATA, result.getData());
            service.putExtra(ScreenShareService.EXTRA_SERVER, serverUrl.getText().toString().trim());
            service.putExtra(ScreenShareService.EXTRA_ROOM, roomCode.getText().toString().trim());
            service.putExtra(ScreenShareService.EXTRA_ALLOW_CONTROL, allowRemoteControl.isChecked());
            service.putExtra(ScreenShareService.EXTRA_LOCAL_MODE, pendingLocalMode);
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
        allowRemoteControl = findViewById(R.id.allow_remote_control);
        profileName = findViewById(R.id.profile_name);
        profilePhoto = findViewById(R.id.profile_photo);
        profileStatus = findViewById(R.id.profile_status);
        ((TextView) findViewById(R.id.control_pin_notice)).setText(
            getString(R.string.control_pin_notice, ControlAuth.requiredPassword(this)));
        startStopButton = findViewById(R.id.start_stop);
        generateButton = findViewById(R.id.generate_room);
        accessibilitySettingsButton = findViewById(R.id.accessibility_settings);
        Button startLocal = findViewById(R.id.start_local);
        startLocalButton = startLocal;
        receiveLocalButton = findViewById(R.id.receive_local);

        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String savedServer = prefs.getString("server", BuildConfig.DEFAULT_SIGNALING_URL);
        serverUrl.setText(savedServer);
        roomCode.setText(prefs.getString("room", createRoomCode()));

        profileName.setText(UserProfile.name(this));
        selectedAvatar = UserProfile.avatar(this);
        Bitmap avatar = UserProfile.decodeAvatar(selectedAvatar);
        if (avatar != null) profilePhoto.setImageBitmap(avatar);
        profileStatus.setText(UserProfile.isReady(this)
            ? "Profil enregistré uniquement sur cet appareil."
            : "Crée ton profil avec un nom et une photo avant de te connecter.");
        findViewById(R.id.choose_photo).setOnClickListener(view -> photoPicker.launch("image/*"));
        findViewById(R.id.save_profile).setOnClickListener(view -> saveProfile());
        findViewById(R.id.tab_home).setOnClickListener(view -> showPage(R.id.page_home));
        findViewById(R.id.tab_manual).setOnClickListener(view -> showPage(R.id.page_manual));
        findViewById(R.id.tab_about).setOnClickListener(view -> showPage(R.id.page_about));

        generateButton.setOnClickListener(view -> roomCode.setText(createRoomCode()));
        accessibilitySettingsButton.setOnClickListener(view ->
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        startLocal.setOnClickListener(view -> requestLocalHotspot());
        receiveLocalButton.setOnClickListener(view -> {
            if (requireProfile()) startActivity(new Intent(this, LocalViewerActivity.class));
        });
        startStopButton.setOnClickListener(view -> {
            if (sharing) stopSharing();
            else requestScreenCapture();
        });
    }

    private void requestScreenCapture() {
        pendingLocalMode = false;
        if (!requireProfile()) return;
        String server = serverUrl.getText().toString().trim();
        String room = roomCode.getText().toString().trim();
        if (!server.matches("(?i)^wss://.+")) {
            Toast.makeText(this, "L'adresse du serveur doit commencer par wss://", Toast.LENGTH_LONG).show();
            return;
        }
        if (!room.matches("[A-Za-z0-9_-]{4,64}")) {
            Toast.makeText(this, "Code de salle invalide", Toast.LENGTH_LONG).show();
            return;
        }
        if (allowRemoteControl.isChecked() && !isRemoteControlEnabled()) {
            status.setText("Active le service d'accessibilité Gowal avant de continuer.");
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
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

    private void requestLocalHotspot() {
        if (!requireProfile()) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Toast.makeText(this, "Le partage Wi-Fi local nécessite Android 8 ou plus récent.",
                Toast.LENGTH_LONG).show();
            return;
        }
        if (allowRemoteControl.isChecked() && !isRemoteControlEnabled()) {
            status.setText("Active d'abord le service d'accessibilité Gowal.");
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.NEARBY_WIFI_DEVICES}, 101);
            status.setText("Autorise les appareils à proximité, puis relance le partage Wi-Fi.");
            return;
        }
        if (Build.VERSION.SDK_INT < 33 &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 102);
            status.setText("Autorise la localisation requise par Android pour créer le réseau Wi-Fi.");
            return;
        }

        WifiManager wifiManager = (WifiManager) getApplicationContext()
            .getSystemService(Context.WIFI_SERVICE);
        pendingLocalMode = true;
        status.setText("Création du réseau Wi-Fi local…");
        hotspotCallback = new WifiManager.LocalOnlyHotspotCallback() {
            @Override
            public void onStarted(WifiManager.LocalOnlyHotspotReservation reservation) {
                hotspotReservation = reservation;
                WifiConfiguration config = reservation.getWifiConfiguration();
                if (config == null) {
                    status.setText("Android n'a pas fourni les informations du réseau.");
                    closeHotspot();
                    return;
                }
                String ssid = config.SSID.replace("\"", "");
                String password = config.preSharedKey == null
                    ? "" : config.preSharedKey.replace("\"", "");
                showWifiQrDialog(ssid, password);
            }

            @Override
            public void onFailed(int reason) {
                status.setText("Impossible de créer le réseau Wi-Fi local (code " + reason + ").");
                hotspotCallback = null;
                pendingLocalMode = false;
            }
        };
        try {
            wifiManager.startLocalOnlyHotspot(hotspotCallback, new Handler(Looper.getMainLooper()));
        } catch (SecurityException exception) {
            status.setText("Permission Wi-Fi refusée : " + exception.getMessage());
            pendingLocalMode = false;
        } catch (IllegalStateException exception) {
            status.setText("Le point d'accès Wi-Fi est déjà utilisé par le téléphone.");
            pendingLocalMode = false;
        }
    }

    private void requestCaptureForLocalMode() {
        MediaProjectionManager manager =
            (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        capturePermission.launch(manager.createScreenCaptureIntent());
    }

    private void stopSharing() {
        Intent service = new Intent(this, ScreenShareService.class);
        service.setAction(ScreenShareService.ACTION_STOP);
        startService(service);
        closeHotspot();
        sharing = false;
        updateButton();
        status.setText("Partage arrêté");
    }

    private void updateButton() {
        startStopButton.setText(sharing ? "Arrêter le partage" : "Partager via Render");
        serverUrl.setEnabled(!sharing);
        roomCode.setEnabled(!sharing);
        allowRemoteControl.setEnabled(!sharing);
        accessibilitySettingsButton.setEnabled(!sharing);
        generateButton.setEnabled(!sharing);
        startLocalButton.setEnabled(!sharing);
        receiveLocalButton.setEnabled(!sharing);
    }

    private void saveProfile() {
        String name = profileName.getText().toString().trim();
        if (name.isEmpty() || selectedAvatar == null || selectedAvatar.isEmpty()) {
            profileStatus.setText("Ajoute un nom et choisis une photo avant d’enregistrer.");
            return;
        }
        getSharedPreferences(UserProfile.PREFS, Context.MODE_PRIVATE).edit()
            .putString(UserProfile.NAME_KEY, name)
            .putString(UserProfile.AVATAR_KEY, selectedAvatar)
            .apply();
        profileStatus.setText("Profil enregistré uniquement sur cet appareil.");
        Toast.makeText(this, "Profil Gowal enregistré.", Toast.LENGTH_SHORT).show();
    }

    private boolean requireProfile() {
        String currentName = profileName.getText().toString().trim();
        String savedAvatar = UserProfile.avatar(this);
        if (!UserProfile.isReady(this) ||
            !currentName.equals(UserProfile.name(this)) ||
            selectedAvatar == null || !selectedAvatar.equals(savedAvatar)) {
            profileStatus.setText("Enregistre d’abord ton nom et ta photo de profil.");
            showPage(R.id.page_home);
            return false;
        }
        return true;
    }

    private void showPage(int pageId) {
        findViewById(R.id.page_home).setVisibility(
            pageId == R.id.page_home ? View.VISIBLE : View.GONE);
        findViewById(R.id.page_manual).setVisibility(
            pageId == R.id.page_manual ? View.VISIBLE : View.GONE);
        findViewById(R.id.page_about).setVisibility(
            pageId == R.id.page_about ? View.VISIBLE : View.GONE);
        findViewById(R.id.tab_home).setAlpha(pageId == R.id.page_home ? 1f : 0.65f);
        findViewById(R.id.tab_manual).setAlpha(pageId == R.id.page_manual ? 1f : 0.65f);
        findViewById(R.id.tab_about).setAlpha(pageId == R.id.page_about ? 1f : 0.65f);
    }

    private void showWifiQrDialog(String ssid, String password) {
        String type = password.isEmpty() ? "nopass" : "WPA";
        String qrContents = "WIFI:T:" + type + ";S:" + escapeWifiValue(ssid) +
            ";P:" + escapeWifiValue(password) + ";;";
        try {
            BitMatrix matrix = new MultiFormatWriter().encode(
                qrContents, BarcodeFormat.QR_CODE, 640, 640);
            Bitmap bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888);
            for (int x = 0; x < 640; x++) {
                for (int y = 0; y < 640; y++) {
                    bitmap.setPixel(x, y, matrix.get(x, y) ? 0xFF101828 : 0xFFFFFFFF);
                }
            }
            LinearLayout content = new LinearLayout(this);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(24, 8, 24, 0);
            TextView details = new TextView(this);
            details.setText("Scanne le QR avec l’appareil photo, ou connecte-toi manuellement.\n\n"
                + "Réseau : " + ssid + "\nMot de passe : " +
                (password.isEmpty() ? "aucun" : password) +
                "\nSalle : " + roomCode.getText());
            content.addView(details);
            ImageView qrImage = new ImageView(this);
            qrImage.setImageBitmap(bitmap);
            int imageSize = (int) (240 * getResources().getDisplayMetrics().density);
            LinearLayout.LayoutParams imageParams =
                new LinearLayout.LayoutParams(imageSize, imageSize);
            imageParams.gravity = android.view.Gravity.CENTER_HORIZONTAL;
            imageParams.topMargin = (int) (12 * getResources().getDisplayMetrics().density);
            content.addView(qrImage, imageParams);
            new AlertDialog.Builder(this)
                .setTitle("Réseau Wi-Fi local Gowal")
                .setView(content)
                .setPositiveButton("Continuer", (dialog, which) -> requestCaptureForLocalMode())
                .setNegativeButton("Annuler", (dialog, which) -> closeHotspot())
                .setOnCancelListener(dialog -> closeHotspot())
                .show();
        } catch (com.google.zxing.WriterException exception) {
            status.setText("Impossible de générer le QR Wi-Fi.");
            closeHotspot();
        }
    }

    private String escapeWifiValue(String value) {
        return value.replace("\\", "\\\\")
            .replace(";", "\\;")
            .replace(",", "\\,")
            .replace(":", "\\:");
    }

    private void saveSettings() {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("server", serverUrl.getText().toString().trim())
            .putString("room", roomCode.getText().toString().trim())
            .apply();
    }

    private boolean isRemoteControlEnabled() {
        String enabledServices = Settings.Secure.getString(
            getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        ComponentName service = new ComponentName(this, RemoteControlAccessibilityService.class);
        return enabledServices != null && enabledServices.contains(service.flattenToString());
    }

    private void startForegroundServiceCompat(Intent intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    private void closeHotspot() {
        if (hotspotReservation != null) {
            hotspotReservation.close();
            hotspotReservation = null;
        }
        hotspotCallback = null;
        pendingLocalMode = false;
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
