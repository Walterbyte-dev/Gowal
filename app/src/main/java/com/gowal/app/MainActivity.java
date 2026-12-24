
package com.gowal.app;

import android.Manifest;
import android.app.Activity;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.widget.LinearLayout;
import android.view.Gravity;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;
import java.security.SecureRandom;

import org.json.JSONObject;

public class MainActivity extends ComponentActivity {
    private static final String PREFS = "gowal";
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
    private EditText controllerPassword;
    private Button pilotRenderButton;
    private ImageView profileAvatar;
    private ImageView controllerAvatar;
    private TextView controllerProfileName;
    private android.widget.LinearLayout controllerProfile;
    private String profileAvatarBase64 = "";
    private BroadcastReceiver sessionReceiver;
    private final OkHttpClient httpClient = new OkHttpClient();

    private final ActivityResultLauncher<androidx.activity.result.PickVisualMediaRequest> profilePicker =
        registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
            uri -> {
                if (uri != null) {
                    profileAvatarBase64 = resizeAndEncodeProfile(uri);
                    if (!profileAvatarBase64.isEmpty()) {
                        byte[] image = Base64.getDecoder().decode(profileAvatarBase64);
                        profileAvatar.setImageBitmap(
                            BitmapFactory.decodeByteArray(image, 0, image.length));
                    }
                    saveProfile();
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
            else saveProfile();
            Intent service = new Intent(this, ScreenShareService.class);
            service.setAction(ScreenShareService.ACTION_START);
            service.putExtra(ScreenShareService.EXTRA_RESULT_CODE, result.getResultCode());
            service.putExtra(ScreenShareService.EXTRA_DATA, result.getData());
            service.putExtra(ScreenShareService.EXTRA_SERVER, serverUrl.getText().toString().trim());
            service.putExtra(ScreenShareService.EXTRA_ROOM, roomCode.getText().toString().trim());
            service.putExtra(ScreenShareService.EXTRA_ALLOW_CONTROL, allowRemoteControl.isChecked());
            service.putExtra(ScreenShareService.EXTRA_LOCAL_MODE, pendingLocalMode);
            service.putExtra(ScreenShareService.EXTRA_PROFILE_NAME, profileName.getText().toString().trim());
            service.putExtra(ScreenShareService.EXTRA_PROFILE_AVATAR, profileAvatarBase64);
            startForegroundServiceCompat(service);
            sharing = true;
            updateButton();
            status.setText("Partage démarré — code " + roomCode.getText());
        });

    private final ActivityResultLauncher<String> notificationPermission =
        registerForActivityResult(new ActivityResultContracts.RequestPermission(),
            granted -> launchScreenCapture());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        serverUrl = findViewById(R.id.server_url);
        roomCode = findViewById(R.id.room_code);
        status = findViewById(R.id.status);
        allowRemoteControl = findViewById(R.id.allow_remote_control);
        startStopButton = findViewById(R.id.start_stop);
        generateButton = findViewById(R.id.generate_room);
        accessibilitySettingsButton = findViewById(R.id.accessibility_settings);
        Button startLocal = findViewById(R.id.start_local);
        startLocalButton = startLocal;
        receiveLocalButton = findViewById(R.id.receive_local);
        findViewById(R.id.tab_home).setOnClickListener(view -> showPage(R.id.page_home));
        findViewById(R.id.tab_share).setOnClickListener(view -> showPage(R.id.page_share));
        findViewById(R.id.tab_profile).setOnClickListener(view -> showPage(R.id.page_profile));
        findViewById(R.id.tab_manual).setOnClickListener(view -> showPage(R.id.page_manual));
        findViewById(R.id.tab_about).setOnClickListener(view -> showPage(R.id.page_about));
        findViewById(R.id.home_open_share).setOnClickListener(
            view -> showPage(R.id.page_share));
        findViewById(R.id.home_open_profile).setOnClickListener(
            view -> showPage(R.id.page_profile));
        findViewById(R.id.save_profile).setOnClickListener(view -> {
            saveProfile();
            TextView profileStatus = findViewById(R.id.profile_status);
            profileStatus.setText("Profil enregistré uniquement sur cet appareil.");
            Toast.makeText(this, "Profil Gowal enregistré.", Toast.LENGTH_SHORT).show();
        });
        profileName = findViewById(R.id.profile_name);
        controllerPassword = findViewById(R.id.controller_password);
        pilotRenderButton = findViewById(R.id.pilot_render);
        profileAvatar = findViewById(R.id.profile_avatar);
        controllerAvatar = findViewById(R.id.controller_avatar);
        controllerProfileName = findViewById(R.id.controller_profile_name);
        controllerProfile = findViewById(R.id.controller_profile);
        findViewById(R.id.select_profile).setOnClickListener(view -> profilePicker.launch(
            new androidx.activity.result.PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                .build()));

        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String savedServer = prefs.getString("server", BuildConfig.DEFAULT_SIGNALING_URL);
        serverUrl.setText(savedServer);
        roomCode.setText(prefs.getString("room", createRoomCode()));
        profileName.setText(prefs.getString("profile_name", "Utilisateur Gowal"));
        profileName.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                saveProfile();
            }
        });
        profileAvatarBase64 = prefs.getString("profile_avatar", "");
        if (!profileAvatarBase64.isEmpty()) {
            try {
                byte[] data = Base64.getDecoder().decode(profileAvatarBase64);
                Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
                if (bitmap != null) profileAvatar.setImageBitmap(bitmap);
            } catch (IllegalArgumentException ignored) {
                profileAvatarBase64 = "";
            }
        }
        controllerPassword.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                pilotRenderButton.setEnabled(!sharing && s.length() > 0);
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
        pilotRenderButton.setOnClickListener(view -> openRenderViewer());
        sessionReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent.getAction();
                if ("com.gowal.app.CONTROLLER_PROFILE".equals(action)) {
                    String name = intent.getStringExtra("name");
                    String avatar = intent.getStringExtra("avatar");
                    String displayName = name == null || name.trim().isEmpty()
                        ? "Contrôleur Gowal" : name;
                    controllerProfile.setVisibility(android.view.View.VISIBLE);
                    controllerProfileName.setText(displayName);
                    if (avatar != null && !avatar.isEmpty()) {
                        try {
                            byte[] data = Base64.getDecoder().decode(avatar);
                            controllerAvatar.setImageBitmap(
                                BitmapFactory.decodeByteArray(data, 0, data.length));
                        } catch (Exception ignored) {}
                    }
                    status.setText("Contrôleur connecté : " + displayName);
                } else if ("com.gowal.app.DISCONNECT_REFUSED".equals(action)) {
                    status.setText("Déconnexion refusée — le partage continue.");
                } else if ("com.gowal.app.DISCONNECT_ACCEPTED".equals(action)) {
                    sharing = false;
                    closeHotspot();
                    controllerProfile.setVisibility(android.view.View.GONE);
                    updateButton();
                    status.setText("Partage arrêté");
                } else if ("com.gowal.app.SIGNALING_ERROR".equals(action)) {
                    status.setText("Signalisation interrompue : " +
                        intent.getStringExtra("message"));
                } else if ("com.gowal.app.SHARING_STOPPED".equals(action)) {
                    sharing = false;
                    closeHotspot();
                    controllerProfile.setVisibility(android.view.View.GONE);
                    updateButton();
                    if (!status.getText().toString().startsWith("Signalisation interrompue")) {
                        status.setText("Partage arrêté");
                    }
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction("com.gowal.app.CONTROLLER_PROFILE");
        filter.addAction("com.gowal.app.DISCONNECT_REFUSED");
        filter.addAction("com.gowal.app.DISCONNECT_ACCEPTED");
        filter.addAction("com.gowal.app.SIGNALING_ERROR");
        filter.addAction("com.gowal.app.SHARING_STOPPED");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(sessionReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(sessionReceiver, filter);
        }

        generateButton.setOnClickListener(view -> roomCode.setText(createRoomCode()));
        accessibilitySettingsButton.setOnClickListener(view ->
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        startLocal.setOnClickListener(view -> requestLocalHotspot());
        receiveLocalButton.setOnClickListener(view -> {
            saveProfile();
            startActivity(new Intent(this, LocalViewerActivity.class));
        });
        startStopButton.setOnClickListener(view -> {
            if (sharing) stopSharing();
            else requestScreenCapture();
        });
        sharing = ScreenShareService.isRunning();
        showPage(R.id.page_home);
        updateButton();
        if (sharing) status.setText("Partage en cours — code " + roomCode.getText());
    }

    private void requestScreenCapture() {
        pendingLocalMode = false;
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
        requestCaptureWithNotificationPermission();
    }

    private void requestLocalHotspot() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Toast.makeText(this, "Le partage Wi-Fi local nécessite Android 8 ou plus récent.",
                Toast.LENGTH_LONG).show();
            return;
        }
        String room = roomCode.getText().toString().trim();
        if (!room.matches("[A-Za-z0-9_-]{4,64}")) {
            Toast.makeText(this, "Code de salle invalide", Toast.LENGTH_LONG).show();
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
        requestCaptureWithNotificationPermission();
    }

    private void requestCaptureWithNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
            return;
        }
        launchScreenCapture();
    }

    private void launchScreenCapture() {
        MediaProjectionManager manager =
            (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        capturePermission.launch(manager.createScreenCaptureIntent());
    }

    private void stopSharing() {
        Intent service = new Intent(this, ScreenShareService.class);
        service.setAction(ScreenShareService.ACTION_STOP);
        startService(service);
        status.setText("Demande de déconnexion envoyée au contrôleur…");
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
        controllerPassword.setEnabled(!sharing);
        pilotRenderButton.setEnabled(!sharing && controllerPassword.length() > 0);
    }

    private void saveSettings() {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("server", serverUrl.getText().toString().trim())
            .putString("room", roomCode.getText().toString().trim())
            .apply();
        saveProfile();
    }

    private void saveProfile() {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("profile_name", profileName.getText().toString().trim())
            .putString("profile_avatar", profileAvatarBase64)
            .apply();
    }

    private String resizeAndEncodeProfile(Uri uri) {
        Bitmap bitmap = null;
        try (InputStream boundsInput = getContentResolver().openInputStream(uri)) {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(boundsInput, null, bounds);
            int sample = 1;
            while (Math.max(bounds.outWidth / sample, bounds.outHeight / sample) > 512) {
                sample *= 2;
            }
            try (InputStream imageInput = getContentResolver().openInputStream(uri)) {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = sample;
                bitmap = BitmapFactory.decodeStream(imageInput, null, options);
            }
            if (bitmap == null) return "";

            int size = 256;
            float scale = Math.min(1f, Math.min((float) size / bitmap.getWidth(),
                (float) size / bitmap.getHeight()));
            Bitmap resized = Bitmap.createScaledBitmap(bitmap,
                Math.max(1, Math.round(bitmap.getWidth() * scale)),
                Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
            if (resized != bitmap) {
                bitmap.recycle();
                bitmap = resized;
            }

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.JPEG, 80, output);
            while (output.size() > 24 * 1024 && bitmap.getWidth() > 64) {
                int nextWidth = Math.max(64, bitmap.getWidth() * 3 / 4);
                int nextHeight = Math.max(1, bitmap.getHeight() * 3 / 4);
                Bitmap smaller = Bitmap.createScaledBitmap(bitmap, nextWidth, nextHeight, true);
                bitmap.recycle();
                bitmap = smaller;
                output.reset();
                bitmap.compress(Bitmap.CompressFormat.JPEG, 70, output);
            }
            return output.size() <= 24 * 1024
                ? Base64.getEncoder().encodeToString(output.toByteArray()) : "";
        } catch (Exception exception) {
            Toast.makeText(this, "Impossible de charger la photo", Toast.LENGTH_LONG).show();
            return "";
        } finally {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
    }

    private void openRenderViewer() {
        String password = controllerPassword.getText().toString();
        if (password.isEmpty()) return;
        String server = serverUrl.getText().toString().trim();
        String room = roomCode.getText().toString().trim();
        if (!room.matches("[A-Za-z0-9_-]{4,64}")) {
            Toast.makeText(this, "Code de salle invalide", Toast.LENGTH_LONG).show();
            return;
        }
        if (!server.matches("(?i)^wss://.+/ws/?$")) {
            Toast.makeText(this, "Adresse Render invalide : utilisez wss://domaine/ws",
                Toast.LENGTH_LONG).show();
            return;
        }
        saveProfile();
        String viewerUrl = "https://" + server.substring("wss://".length()).replaceFirst("/ws/?$", "");
        String authUrl = Uri.parse(viewerUrl).buildUpon()
            .path("/auth/controller").build().toString();
        controllerPassword.setEnabled(false);
        pilotRenderButton.setEnabled(false);
        status.setText("Vérification du code auprès de Render…");
        try {
            String json = new JSONObject()
                .put("password", password)
                .put("room", room)
                .toString();
            RequestBody body = RequestBody.create(
                MediaType.get("application/json; charset=utf-8"), json);
            Request request = new Request.Builder().url(authUrl).post(body).build();
            httpClient.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(Call call, IOException exception) {
                    runOnUiThread(() -> authFailed(
                        "Render ne peut pas vérifier le code. Vérifiez la connexion."));
                }

                @Override
                public void onResponse(Call call, Response response) throws IOException {
                    try (Response result = response) {
                        String responseBody = result.body() == null
                            ? "" : result.body().string();
                        if (!result.isSuccessful()) {
                            String error = result.code() == 401
                                ? "Code contrôleur incorrect."
                                : result.code() == 429
                                    ? "Trop de tentatives. Réessayez plus tard."
                                    : "Authentification Render indisponible (HTTP " +
                                        result.code() + ").";
                            runOnUiThread(() -> authFailed(error));
                            return;
                        }
                        String ticket = new JSONObject(responseBody).getString("ticket");
                        runOnUiThread(() -> launchRenderViewer(
                            viewerUrl, room, ticket, profileName.getText().toString().trim(),
                            profileAvatarBase64));
                    } catch (Exception exception) {
                        runOnUiThread(() -> authFailed(
                            "Réponse d’authentification Render invalide."));
                    }
                }
            });
        } catch (Exception exception) {
            authFailed("Impossible de préparer la vérification Render.");
        }
    }

    private void authFailed(String message) {
        if (isFinishing() || isDestroyed()) return;
        controllerPassword.setText("");
        controllerPassword.setEnabled(true);
        pilotRenderButton.setEnabled(false);
        status.setText(message);
    }

    private void launchRenderViewer(String viewerUrl, String room, String ticket,
                                    String name, String avatar) {
        if (isFinishing() || isDestroyed()) return;
        controllerPassword.setText("");
        controllerPassword.setEnabled(true);
        pilotRenderButton.setEnabled(false);
        Intent intent = new Intent(this, RenderViewerActivity.class);
        intent.putExtra(RenderViewerActivity.EXTRA_VIEWER_URL, viewerUrl);
        intent.putExtra(RenderViewerActivity.EXTRA_TICKET, ticket);
        intent.putExtra(RenderViewerActivity.EXTRA_ROOM, room);
        intent.putExtra(RenderViewerActivity.EXTRA_PROFILE_NAME, name);
        intent.putExtra(RenderViewerActivity.EXTRA_PROFILE_AVATAR, avatar);
        startActivity(intent);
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

    private void showPage(int pageId) {
        int[] pages = {
            R.id.page_home, R.id.page_share, R.id.page_profile,
            R.id.page_manual, R.id.page_about
        };
        int[] tabs = {
            R.id.tab_home, R.id.tab_share, R.id.tab_profile,
            R.id.tab_manual, R.id.tab_about
        };
        for (int i = 0; i < pages.length; i++) {
            boolean selected = pages[i] == pageId;
            findViewById(pages[i]).setVisibility(
                selected ? android.view.View.VISIBLE : android.view.View.GONE);
            findViewById(tabs[i]).setSelected(selected);
        }
    }

    private void showWifiQrDialog(String ssid, String password) {
        String type = password.isEmpty() ? "nopass" : "WPA";
        String contents = "WIFI:T:" + type + ";S:" + escapeWifiValue(ssid) +
            ";P:" + escapeWifiValue(password) + ";;";
        try {
            BitMatrix matrix = new MultiFormatWriter().encode(
                contents, BarcodeFormat.QR_CODE, 640, 640);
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
            details.setText("Scanne ce QR Wi-Fi avec le téléphone contrôleur, ou connecte-toi manuellement.\n\n"
                + "Réseau : " + ssid + "\nMot de passe : " +
                (password.isEmpty() ? "aucun" : password) +
                "\nCode de salle : " + roomCode.getText());
            content.addView(details);

            ImageView qrImage = new ImageView(this);
            qrImage.setImageBitmap(bitmap);
            qrImage.setContentDescription("Code QR de connexion au réseau Wi-Fi Gowal");
            qrImage.setBackgroundResource(R.drawable.gowal_qr_bg);
            qrImage.setPadding(8, 8, 8, 8);
            qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int imageSize = (int) (240 * getResources().getDisplayMetrics().density);
            LinearLayout.LayoutParams imageParams =
                new LinearLayout.LayoutParams(imageSize, imageSize);
            imageParams.gravity = Gravity.CENTER_HORIZONTAL;
            imageParams.topMargin = (int) (12 * getResources().getDisplayMetrics().density);
            content.addView(qrImage, imageParams);

            new AlertDialog.Builder(this)
                .setTitle("Connexion Wi-Fi Gowal")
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

    private String createRoomCode() {
        char[] alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
        SecureRandom random = new SecureRandom();
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            code.append(alphabet[random.nextInt(alphabet.length)]);
        }
        return code.toString();
    }

    @Override
    protected void onDestroy() {
        if (sessionReceiver != null) unregisterReceiver(sessionReceiver);
        super.onDestroy();
    }
}
