package com.gowal.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjection;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import androidx.annotation.Nullable;

import org.json.JSONObject;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.DataChannel;
import org.webrtc.EglBase;
import org.webrtc.MediaConstraints;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.ScreenCapturerAndroid;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;
import org.webrtc.IceCandidate;
import org.webrtc.SdpObserver;

import java.util.Collections;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class ScreenShareService extends Service {
    private static volatile boolean running;
    public static final String ACTION_START = "com.gowal.action.START";
    public static final String ACTION_STOP = "com.gowal.action.STOP";
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_DATA = "data";
    public static final String EXTRA_SERVER = "server";
    public static final String EXTRA_ROOM = "room";
    public static final String EXTRA_ALLOW_CONTROL = "allow_control";
    public static final String EXTRA_LOCAL_MODE = "local_mode";
    public static final String EXTRA_PROFILE_NAME = "profile_name";
    public static final String EXTRA_PROFILE_AVATAR = "profile_avatar";

    private static final String CHANNEL_ID = "gowal_share";
    private static final int NOTIFICATION_ID = 741;

    private SignalTransport signaling;
    private PeerConnectionFactory peerConnectionFactory;
    private PeerConnection peerConnection;
    private EglBase eglBase;
    private ScreenCapturerAndroid capturer;
    private SurfaceTextureHelper surfaceTextureHelper;
    private VideoSource videoSource;
    private DataChannel remoteControlChannel;
    private boolean allowRemoteControl;
    private boolean localMode;
    private boolean remoteDescriptionSet;
    private boolean disconnectRequestPending;
    private String profileName = "Hôte Gowal";
    private String profileAvatar = "";
    private final List<IceCandidate> pendingIceCandidates = new ArrayList<>();

    static boolean isRunning() {
        return running;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            if (signaling == null) {
                sendBroadcast(new Intent("com.gowal.app.DISCONNECT_ACCEPTED")
                    .setPackage(getPackageName()));
                stopSelf();
                return START_NOT_STICKY;
            }
            if (signaling != null && !disconnectRequestPending) {
                disconnectRequestPending = true;
                try {
                    signaling.send(new JSONObject().put("type", "disconnect_request"));
                } catch (Exception ignored) {}
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (disconnectRequestPending) {
                        sendBroadcast(new Intent("com.gowal.app.DISCONNECT_ACCEPTED")
                            .setPackage(getPackageName()));
                        stopSelf();
                    }
                }, 15000);
            }
            return START_NOT_STICKY;
        }

        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification());

        if (intent == null) return START_NOT_STICKY;
        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent data = intent.getParcelableExtra(EXTRA_DATA);
        String server = intent.getStringExtra(EXTRA_SERVER);
        String room = intent.getStringExtra(EXTRA_ROOM);
        allowRemoteControl = intent.getBooleanExtra(EXTRA_ALLOW_CONTROL, false);
        localMode = intent.getBooleanExtra(EXTRA_LOCAL_MODE, false);
        profileName = intent.getStringExtra(EXTRA_PROFILE_NAME);
        profileAvatar = intent.getStringExtra(EXTRA_PROFILE_AVATAR);
        if (profileName == null || profileName.trim().isEmpty()) profileName = "Hôte Gowal";
        if (profileAvatar == null) profileAvatar = "";
        if (resultCode == 0 || data == null || server == null || room == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        running = true;
        startSharing(resultCode, data, server, room);
        return START_NOT_STICKY;
    }

    private void startSharing(int resultCode, Intent data, String server, String room) {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions());

        eglBase = EglBase.create();
        peerConnectionFactory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(new DefaultVideoEncoderFactory(
                eglBase.getEglBaseContext(), true, true))
            .setVideoDecoderFactory(new DefaultVideoDecoderFactory(eglBase.getEglBaseContext()))
            .createPeerConnectionFactory();

        surfaceTextureHelper = SurfaceTextureHelper.create(
            "GowalCapture", eglBase.getEglBaseContext());
        capturer = new ScreenCapturerAndroid(data, new MediaProjection.Callback() {
            @Override
            public void onStop() {
                stopSelf();
            }
        });
        videoSource = peerConnectionFactory.createVideoSource(true);
        capturer.initialize(surfaceTextureHelper, this, videoSource.getCapturerObserver());
        WindowManager windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics displayMetrics = new DisplayMetrics();
        windowManager.getDefaultDisplay().getRealMetrics(displayMetrics);
        capturer.startCapture(displayMetrics.widthPixels, displayMetrics.heightPixels, 15);

        VideoTrack videoTrack = peerConnectionFactory.createVideoTrack("screen", videoSource);
        videoTrack.setEnabled(true);

        PeerConnection.RTCConfiguration configuration =
            new PeerConnection.RTCConfiguration(localMode
                ? Collections.emptyList()
                : Collections.singletonList(PeerConnection.IceServer.builder(
                    "stun:stun.l.google.com:19302").createIceServer()));
        configuration.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;

        peerConnection = peerConnectionFactory.createPeerConnection(
            configuration,
        new EmptyPeerObserver() {
            @Override public void onIceCandidate(IceCandidate candidate) {
                try {
                    JSONObject ice = new JSONObject()
                        .put("type", "ice")
                        .put("candidate", candidate.sdp)
                        .put("sdpMid", candidate.sdpMid)
                        .put("sdpMLineIndex", candidate.sdpMLineIndex);
                    if (signaling != null) signaling.send(ice);
                } catch (Exception ignored) {}
            }
        });

        if (peerConnection == null) {
            stopSelf();
            return;
        }
        if (allowRemoteControl) {
            remoteControlChannel = peerConnection.createDataChannel(
                "remote-control", new DataChannel.Init());
            if (remoteControlChannel == null) {
                stopSelf();
                return;
            }
            remoteControlChannel.registerObserver(new DataChannel.Observer() {
                @Override public void onBufferedAmountChange(long previousAmount) {}
                @Override public void onStateChange() {}
                @Override public void onMessage(DataChannel.Buffer buffer) {
                    if (buffer.binary || buffer.data.remaining() > 4096) return;
                    byte[] bytes = new byte[buffer.data.remaining()];
                    buffer.data.get(bytes);
                    try {
                        JSONObject command = new JSONObject(
                            new String(bytes, StandardCharsets.UTF_8));
                        if (isAllowedControlCommand(command)) {
                            RemoteControlAccessibilityService.performRemoteAction(command);
                        }
                    } catch (Exception ignored) {}
                }
            });
        }
        peerConnection.addTrack(videoTrack, Collections.singletonList("screen"));

        if (localMode) {
            LocalSignalingServer localServer = new LocalSignalingServer(room,
                new LocalSignalingServer.Listener() {
                    @Override public void onMessage(JSONObject message) {
                        handleMessage(message);
                    }
                    @Override public void onError(String message) {
                        signalFailure(message);
                    }
                    @Override public void onClosed() {
                        stopSelf();
                    }
                });
            signaling = localServer;
            localServer.start();
        } else {
            SignalingClient remoteClient = new SignalingClient(new SignalingClient.Listener() {
                @Override public void onMessage(JSONObject message) {
                    handleMessage(message);
                }
                @Override public void onError(String message) {
                    signalFailure(message);
                }
                @Override public void onClosed() {
                    stopSelf();
                }
            });
            signaling = remoteClient;
            remoteClient.connect(server, room);
        }

    }

    private void signalFailure(String message) {
        Intent failure = new Intent("com.gowal.app.SIGNALING_ERROR")
            .setPackage(getPackageName())
            .putExtra("message", message == null ? "Connexion de signalisation interrompue." : message);
        sendBroadcast(failure);
        stopSelf();
    }

    private void handleMessage(JSONObject message) {
        try {
            String type = message.optString("type");
            if ("peer_joined".equals(type)) {
                JSONObject profile = new JSONObject()
                    .put("name", profileName)
                    .put("avatar", profileAvatar);
                signaling.send(new JSONObject()
                    .put("type", "profile")
                    .put("profile", profile));
                createOffer();
            } else if ("profile".equals(type)) {
                JSONObject profile = message.optJSONObject("profile");
                if (profile != null) {
                    Intent update = new Intent("com.gowal.app.CONTROLLER_PROFILE")
                        .setPackage(getPackageName());
                    update.putExtra("name", profile.optString("name", "Contrôleur Gowal"));
                    update.putExtra("avatar", profile.optString("avatar", ""));
                    sendBroadcast(update);
                }
            } else if ("disconnect_response".equals(type)) {
                if (message.optBoolean("accepted", false)) {
                    sendBroadcast(new Intent("com.gowal.app.DISCONNECT_ACCEPTED")
                        .setPackage(getPackageName()));
                    stopSelf();
                } else {
                    disconnectRequestPending = false;
                    Intent refused = new Intent("com.gowal.app.DISCONNECT_REFUSED")
                        .setPackage(getPackageName());
                    sendBroadcast(refused);
                }
            } else if ("peer_left".equals(type)) {
                stopSelf();
            } else if ("offer".equals(type)) {
                setRemoteDescription(SessionDescription.Type.OFFER, message.getString("sdp"));
            } else if ("answer".equals(type)) {
                setRemoteDescription(SessionDescription.Type.ANSWER, message.getString("sdp"));
            } else if ("ice".equals(type)) {
                IceCandidate candidate = new IceCandidate(
                    message.optString("sdpMid", "0"),
                    message.optInt("sdpMLineIndex", 0),
                    message.getString("candidate"));
                if (remoteDescriptionSet) peerConnection.addIceCandidate(candidate);
                else pendingIceCandidates.add(candidate);
            }
        } catch (Exception ignored) {}
    }

    private void setRemoteDescription(SessionDescription.Type type, String sdp) {
        peerConnection.setRemoteDescription(new EmptySdpObserver() {
            @Override
            public void onSetSuccess() {
                remoteDescriptionSet = true;
                while (!pendingIceCandidates.isEmpty()) {
                    peerConnection.addIceCandidate(pendingIceCandidates.remove(0));
                }
                if (type == SessionDescription.Type.OFFER) createAnswer();
            }
            @Override
            public void onSetFailure(String error) {
                signalFailure("Description WebRTC distante refusée : " + error);
            }
        }, new SessionDescription(type, sdp));
    }

    private boolean isAllowedControlCommand(JSONObject command) {
        if (!allowRemoteControl) return false;
        String type = command.optString("type");
        if ("text".equals(type)) {
            String value = command.optString("value");
            return !value.isEmpty() && value.length() <= 500;
        }
        if (!"tap".equals(type) && !"swipe".equals(type)) return false;
        double x = command.optDouble("x", -1);
        double y = command.optDouble("y", -1);
        double endX = command.optDouble("endX", x);
        double endY = command.optDouble("endY", y);
        return isUnitCoordinate(x) && isUnitCoordinate(y)
            && isUnitCoordinate(endX) && isUnitCoordinate(endY);
    }

    private boolean isUnitCoordinate(double value) {
        return value >= 0 && value <= 1;
    }

    private void createOffer() {
        MediaConstraints constraints = new MediaConstraints();
        peerConnection.createOffer(new SdpObserver() {
            @Override public void onCreateSuccess(SessionDescription description) {
                peerConnection.setLocalDescription(new EmptySdpObserver() {
                    @Override public void onSetSuccess() {
                        sendDescription("offer", description);
                    }
                    @Override public void onSetFailure(String error) {
                        signalFailure("Impossible de préparer l'offre WebRTC : " + error);
                    }
                }, description);
            }
            @Override public void onSetSuccess() {}
            @Override public void onCreateFailure(String error) {
                signalFailure("Impossible de créer l'offre WebRTC : " + error);
            }
            @Override public void onSetFailure(String error) {
                signalFailure("Impossible de définir l'offre WebRTC : " + error);
            }
        }, constraints);
    }

    private void createAnswer() {
        peerConnection.createAnswer(new SdpObserver() {
            @Override public void onCreateSuccess(SessionDescription description) {
                peerConnection.setLocalDescription(new EmptySdpObserver() {
                    @Override public void onSetSuccess() {
                        sendDescription("answer", description);
                    }
                    @Override public void onSetFailure(String error) {
                        signalFailure("Impossible de préparer la réponse WebRTC : " + error);
                    }
                }, description);
            }
            @Override public void onSetSuccess() {}
            @Override public void onCreateFailure(String error) {
                signalFailure("Impossible de créer la réponse WebRTC : " + error);
            }
            @Override public void onSetFailure(String error) {
                signalFailure("Impossible de définir la réponse WebRTC : " + error);
            }
        }, new MediaConstraints());
    }

    private void sendDescription(String type, SessionDescription description) {
        try {
            signaling.send(new JSONObject()
                .put("type", type)
                .put("sdp", description.description));
        } catch (Exception exception) {
            signalFailure("Impossible d'envoyer la négociation WebRTC.");
        }
    }

    private static class EmptySdpObserver implements SdpObserver {
        @Override public void onCreateSuccess(SessionDescription description) {}
        @Override public void onSetSuccess() {}
        @Override public void onCreateFailure(String error) {}
        @Override public void onSetFailure(String error) {}
    }

    private static class EmptyPeerObserver implements PeerConnection.Observer {
        @Override public void onSignalingChange(PeerConnection.SignalingState state) {}
        @Override public void onIceConnectionChange(PeerConnection.IceConnectionState state) {}
        @Override public void onIceConnectionReceivingChange(boolean receiving) {}
        @Override public void onIceGatheringChange(PeerConnection.IceGatheringState state) {}
        @Override public void onIceCandidate(IceCandidate candidate) {}
        @Override public void onIceCandidatesRemoved(IceCandidate[] candidates) {}
        @Override public void onAddStream(org.webrtc.MediaStream stream) {}
        @Override public void onRemoveStream(org.webrtc.MediaStream stream) {}
        @Override public void onDataChannel(org.webrtc.DataChannel channel) {}
        @Override public void onRenegotiationNeeded() {}
        @Override public void onAddTrack(org.webrtc.RtpReceiver receiver,
                                         org.webrtc.MediaStream[] streams) {}
    }

    @Override
    public void onDestroy() {
        running = false;
        sendBroadcast(new Intent("com.gowal.app.SHARING_STOPPED")
            .setPackage(getPackageName()));
        if (signaling != null) signaling.close();
        if (remoteControlChannel != null) {
            remoteControlChannel.unregisterObserver();
            remoteControlChannel.dispose();
        }
        if (capturer != null) capturer.stopCapture();
        if (capturer != null) capturer.dispose();
        if (videoSource != null) videoSource.dispose();
        if (peerConnection != null) peerConnection.close();
        if (peerConnectionFactory != null) peerConnectionFactory.dispose();
        if (surfaceTextureHelper != null) surfaceTextureHelper.dispose();
        if (eglBase != null) eglBase.release();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Partage d'écran",
                NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("La capture d'écran est active.");
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        Intent stop = new Intent(this, ScreenShareService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
            this,
            0,
            stop,
            PendingIntent.FLAG_UPDATE_CURRENT |
                (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));

        Notification.Builder builder =
            Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder
            .setContentTitle("Gowal")
            .setContentText("Votre écran est partagé")
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,
                "Arrêter", stopPending)
            .setOngoing(true)
            .build();
    }
}
