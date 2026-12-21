package com.visionpartage.app;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.net.wifi.WifiManager;
import android.text.format.Formatter;
import android.app.AlertDialog;

import androidx.annotation.Nullable;
import androidx.activity.ComponentActivity;

import org.json.JSONObject;
import org.webrtc.DataChannel;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RtpReceiver;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceViewRenderer;
import org.webrtc.VideoTrack;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class LocalViewerActivity extends ComponentActivity {
    private EditText roomCode;
    private EditText hostAddress;
    private TextView status;
    private TextView hostProfile;
    private ImageView hostAvatar;
    private SurfaceViewRenderer video;
    private LinearLayout controls;
    private Button requestControlButton;
    private EditText textInput;
    private LocalSignalingClient signaling;
    private PeerConnectionFactory factory;
    private PeerConnection peer;
    private DataChannel controlChannel;
    private EglBase eglBase;
    private final List<IceCandidate> pendingCandidates = new ArrayList<>();
    private float downX;
    private float downY;
    private long downAt;
    private String controlPassword;
    private boolean controlAuthenticated;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildLayout();
        hostAddress.setText(getGatewayAddress());
        findViewById(1003).setOnClickListener(view ->
            startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)));
        findViewById(1004).setOnClickListener(view -> connect());
        requestControlButton.setOnClickListener(view -> askControlCode());
    }

    private void buildLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(20, 20, 20, 20);
        root.setBackgroundColor(Color.rgb(12, 18, 35));

        TextView title = new TextView(this);
        title.setText("Recevoir en Wi-Fi local");
        title.setTextColor(Color.WHITE);
        title.setTextSize(24);
        root.addView(title);

        TextView help = new TextView(this);
        help.setText("Connecte-toi au réseau Wi-Fi local créé par l’autre téléphone, puis rejoins sa salle.");
        help.setTextColor(Color.LTGRAY);
        help.setPadding(0, 12, 0, 12);
        root.addView(help);

        LinearLayout profileRow = new LinearLayout(this);
        profileRow.setOrientation(LinearLayout.HORIZONTAL);
        profileRow.setGravity(Gravity.CENTER_VERTICAL);
        hostAvatar = new ImageView(this);
        hostAvatar.setVisibility(View.GONE);
        profileRow.addView(hostAvatar, new LinearLayout.LayoutParams(48, 48));
        hostProfile = new TextView(this);
        hostProfile.setTextColor(Color.WHITE);
        hostProfile.setPadding(12, 0, 0, 12);
        profileRow.addView(hostProfile);
        root.addView(profileRow);

        hostAddress = new EditText(this);
        hostAddress.setId(1001);
        hostAddress.setHint("Adresse locale du téléphone hôte");
        hostAddress.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
            android.text.InputType.TYPE_TEXT_VARIATION_URI);
        root.addView(hostAddress);

        roomCode = new EditText(this);
        roomCode.setHint("Code de salle affiché sur l'hôte");
        roomCode.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
            android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        root.addView(roomCode);

        Button wifiSettings = new Button(this);
        wifiSettings.setId(1003);
        wifiSettings.setText("Ouvrir les réglages Wi-Fi");
        root.addView(wifiSettings);

        Button connect = new Button(this);
        connect.setId(1004);
        connect.setText("Se connecter");
        root.addView(connect);

        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setText("Rejoins d'abord le réseau Wi-Fi de l'hôte.");
        status.setPadding(0, 12, 0, 12);
        root.addView(status);

        requestControlButton = new Button(this);
        requestControlButton.setId(1005);
        requestControlButton.setText("Saisir le code pour piloter");
        requestControlButton.setVisibility(View.GONE);
        root.addView(requestControlButton);

        video = new SurfaceViewRenderer(this);
        video.setVisibility(View.GONE);
        root.addView(video, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setVisibility(View.GONE);
        textInput = new EditText(this);
        textInput.setHint("Texte à saisir");
        controls.addView(textInput, new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Button sendText = new Button(this);
        sendText.setText("Envoyer");
        sendText.setOnClickListener(view -> sendText());
        controls.addView(sendText);
        root.addView(controls);

        video.setOnTouchListener(this::handleTouch);
        setContentView(root);
    }

    private String getGatewayAddress() {
        WifiManager wifi = (WifiManager) getApplicationContext()
            .getSystemService(Context.WIFI_SERVICE);
        if (wifi == null || wifi.getDhcpInfo() == null || wifi.getDhcpInfo().gateway == 0) {
            return "";
        }
        return Formatter.formatIpAddress(wifi.getDhcpInfo().gateway);
    }

    private void askControlCode() {
        EditText code = new EditText(this);
        code.setHint("Code de pilotage");
        code.setInputType(android.text.InputType.TYPE_CLASS_NUMBER |
            android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        new AlertDialog.Builder(this)
            .setTitle("Autorisation de pilotage")
            .setMessage("Entre le code fourni par l’hôte pour demander le pilotage.")
            .setView(code)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Continuer", (dialog, which) -> {
                controlPassword = code.getText().toString();
                sendControlAuthentication();
            })
            .show();
    }

    private void connect() {
        String room = roomCode.getText().toString().trim();
        String host = hostAddress.getText().toString().trim();
        if (!room.matches("[A-Za-z0-9_-]{4,64}") ||
            !host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
            status.setText("Vérifie le code de salle et l'adresse IP locale.");
            return;
        }
        status.setText("Connexion au téléphone hôte…");
        createPeerConnection();
        signaling = new LocalSignalingClient(host, room, UserProfile.toJson(this),
            new LocalSignalingClient.Listener() {
            @Override
            public void onMessage(JSONObject message) {
                runOnUiThread(() -> handleSignal(message));
            }

            @Override
            public void onError(String error) {
                runOnUiThread(() -> status.setText("Connexion locale impossible : " + error));
            }

            @Override
            public void onClosed() {
                runOnUiThread(() -> status.setText("Connexion fermée."));
            }
            });
        signaling.connect();
    }

    private void createPeerConnection() {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions());
        eglBase = EglBase.create();
        video.init(eglBase.getEglBaseContext(), null);
        video.setEnableHardwareScaler(true);
        video.setMirror(false);
        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(new DefaultVideoEncoderFactory(
                eglBase.getEglBaseContext(), true, true))
            .setVideoDecoderFactory(new DefaultVideoDecoderFactory(eglBase.getEglBaseContext()))
            .createPeerConnectionFactory();
        PeerConnection.RTCConfiguration config =
            new PeerConnection.RTCConfiguration(Collections.emptyList());
        config.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
        peer = factory.createPeerConnection(config, new PeerConnection.Observer() {
            @Override public void onSignalingChange(PeerConnection.SignalingState state) {}
            @Override public void onIceConnectionChange(PeerConnection.IceConnectionState state) {
                runOnUiThread(() -> status.setText("WebRTC : " + state.name()));
            }
            @Override public void onIceConnectionReceivingChange(boolean receiving) {}
            @Override public void onIceGatheringChange(PeerConnection.IceGatheringState state) {}
            @Override public void onIceCandidate(IceCandidate candidate) {
                try {
                    signaling.send(new JSONObject()
                        .put("type", "ice")
                        .put("candidate", candidate.sdp)
                        .put("sdpMid", candidate.sdpMid)
                        .put("sdpMLineIndex", candidate.sdpMLineIndex));
                } catch (Exception ignored) {}
            }
            @Override public void onIceCandidatesRemoved(IceCandidate[] candidates) {}
            @Override public void onAddStream(org.webrtc.MediaStream stream) {}
            @Override public void onRemoveStream(org.webrtc.MediaStream stream) {}
            @Override public void onDataChannel(DataChannel channel) {
                if (!"remote-control".equals(channel.label())) return;
                controlChannel = channel;
                channel.registerObserver(new DataChannel.Observer() {
                    @Override public void onBufferedAmountChange(long amount) {}
                    @Override public void onStateChange() {
                        if (channel.state() == DataChannel.State.OPEN) {
                            runOnUiThread(() -> {
                                requestControlButton.setVisibility(View.VISIBLE);
                                status.setText("Écran reçu. Le pilotage est facultatif.");
                            });
                        }
                        else runOnUiThread(() -> {
                            controlAuthenticated = false;
                            controls.setVisibility(View.GONE);
                            requestControlButton.setVisibility(View.GONE);
                        });
                    }
                    @Override public void onMessage(DataChannel.Buffer buffer) {
                        if (buffer.binary) return;
                        byte[] bytes = new byte[buffer.data.remaining()];
                        buffer.data.get(bytes);
                        try {
                            JSONObject message = new JSONObject(
                                new String(bytes, StandardCharsets.UTF_8));
                            if ("auth_result".equals(message.optString("type"))) {
                                runOnUiThread(() -> {
                                    controlAuthenticated = message.optBoolean("authenticated");
                                    controls.setVisibility(controlAuthenticated ? View.VISIBLE : View.GONE);
                                    requestControlButton.setVisibility(
                                        controlAuthenticated ? View.GONE : View.VISIBLE);
                                    status.setText(controlAuthenticated
                                        ? "Pilotage autorisé par le code."
                                        : "Code refusé. Vérifie-le puis réessaie.");
                                });
                            }
                        } catch (Exception ignored) {}
                    }
                });
            }
            @Override public void onRenegotiationNeeded() {}
            @Override public void onAddTrack(RtpReceiver receiver, org.webrtc.MediaStream[] streams) {
                if (receiver.track() instanceof VideoTrack) {
                    VideoTrack track = (VideoTrack) receiver.track();
                    runOnUiThread(() -> {
                        track.addSink(video);
                        video.setVisibility(View.VISIBLE);
                    });
                }
            }
        });
    }

    private void handleSignal(JSONObject message) {
        String type = message.optString("type");
        if ("joined".equals(type)) {
            status.setText("Connecté. En attente de la vidéo…");
        } else if ("profile".equals(type)) {
            JSONObject profile = message.optJSONObject("profile");
            if (profile != null) {
                String name = profile.optString("name", "Hôte Gowal");
                hostProfile.setText("Partage de : " + name);
                android.graphics.Bitmap avatar = UserProfile.decodeAvatar(
                    profile.optString("avatar", ""));
                if (avatar != null) {
                    hostAvatar.setImageBitmap(avatar);
                    hostAvatar.setVisibility(View.VISIBLE);
                }
            }
        } else if ("offer".equals(type)) {
            peer.setRemoteDescription(new EmptySdpObserver() {
                @Override public void onSetSuccess() {
                    while (!pendingCandidates.isEmpty()) {
                        peer.addIceCandidate(pendingCandidates.remove(0));
                    }
                    peer.createAnswer(new SdpObserver() {
                        @Override public void onCreateSuccess(SessionDescription answer) {
                            peer.setLocalDescription(new EmptySdpObserver(), answer);
                            try {
                                signaling.send(new JSONObject()
                                    .put("type", "answer")
                                    .put("sdp", answer.description));
                            } catch (Exception ignored) {}
                        }
                        @Override public void onSetSuccess() {}
                        @Override public void onCreateFailure(String error) {}
                        @Override public void onSetFailure(String error) {}
                    }, new org.webrtc.MediaConstraints());
                }
            }, new SessionDescription(SessionDescription.Type.OFFER, message.optString("sdp")));
        } else if ("ice".equals(type)) {
            IceCandidate candidate = new IceCandidate(
                message.optString("sdpMid", "0"),
                message.optInt("sdpMLineIndex", 0),
                message.optString("candidate"));
            if (peer.getRemoteDescription() == null) pendingCandidates.add(candidate);
            else peer.addIceCandidate(candidate);
        } else if ("error".equals(type)) {
            status.setText(message.optString("message", "Erreur de connexion."));
        }
    }

    private boolean handleTouch(View view, MotionEvent event) {
        if (!controlAuthenticated || controlChannel == null ||
            controlChannel.state() != DataChannel.State.OPEN) return false;
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            downX = event.getX() / view.getWidth();
            downY = event.getY() / view.getHeight();
            downAt = System.currentTimeMillis();
            return true;
        }
        if (event.getAction() == MotionEvent.ACTION_UP) {
            float endX = Math.min(0.9999f, Math.max(0, event.getX() / view.getWidth()));
            float endY = Math.min(0.9999f, Math.max(0, event.getY() / view.getHeight()));
            float startX = Math.min(0.9999f, Math.max(0, downX));
            float startY = Math.min(0.9999f, Math.max(0, downY));
            boolean moved = Math.hypot(endX - startX, endY - startY) > 0.015;
            try {
                JSONObject command = moved
                    ? new JSONObject().put("type", "swipe").put("x", startX).put("y", startY)
                        .put("endX", endX).put("endY", endY)
                        .put("duration", Math.max(100, Math.min(1000,
                            System.currentTimeMillis() - downAt)))
                    : new JSONObject().put("type", "tap").put("x", endX).put("y", endY);
                controlChannel.send(new DataChannel.Buffer(
                    ByteBuffer.wrap(command.toString().getBytes(StandardCharsets.UTF_8)), false));
            } catch (Exception ignored) {}
            return true;
        }
        return event.getAction() == MotionEvent.ACTION_MOVE;
    }

    private void sendText() {
        if (!controlAuthenticated || controlChannel == null ||
            controlChannel.state() != DataChannel.State.OPEN) return;
        String value = textInput.getText().toString();
        if (value.isEmpty() || value.length() > 500) return;
        try {
            JSONObject command = new JSONObject().put("type", "text").put("value", value);
            controlChannel.send(new DataChannel.Buffer(
                ByteBuffer.wrap(command.toString().getBytes(StandardCharsets.UTF_8)), false));
            textInput.setText("");
        } catch (Exception ignored) {}
    }

    private void sendControlAuthentication() {
        try {
            JSONObject auth = new JSONObject()
                .put("type", "auth")
                .put("password", controlPassword == null ? "" : controlPassword);
            controlChannel.send(new DataChannel.Buffer(
                ByteBuffer.wrap(auth.toString().getBytes(StandardCharsets.UTF_8)), false));
            runOnUiThread(() -> status.setText("Validation du code auprès de l’hôte…"));
        } catch (Exception ignored) {}
    }

    @Override
    protected void onDestroy() {
        if (signaling != null) signaling.close();
        if (controlChannel != null) {
            controlChannel.unregisterObserver();
            controlChannel.dispose();
        }
        if (peer != null) peer.close();
        if (factory != null) factory.dispose();
        if (video != null) video.release();
        if (eglBase != null) eglBase.release();
        super.onDestroy();
    }

    private static class EmptySdpObserver implements SdpObserver {
        @Override public void onCreateSuccess(SessionDescription description) {}
        @Override public void onSetSuccess() {}
        @Override public void onCreateFailure(String error) {}
        @Override public void onSetFailure(String error) {}
    }
}
