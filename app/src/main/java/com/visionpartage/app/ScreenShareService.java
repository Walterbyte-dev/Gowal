package com.visionpartage.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjection;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;

import org.json.JSONObject;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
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

public class ScreenShareService extends Service {
    public static final String ACTION_START = "com.visionpartage.action.START";
    public static final String ACTION_STOP = "com.visionpartage.action.STOP";
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_DATA = "data";
    public static final String EXTRA_SERVER = "server";
    public static final String EXTRA_ROOM = "room";

    private static final String CHANNEL_ID = "visionpartage_share";
    private static final int NOTIFICATION_ID = 741;

    private SignalingClient signaling;
    private PeerConnectionFactory peerConnectionFactory;
    private PeerConnection peerConnection;
    private EglBase eglBase;
    private ScreenCapturerAndroid capturer;
    private SurfaceTextureHelper surfaceTextureHelper;
    private VideoSource videoSource;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification());

        if (intent == null) return START_NOT_STICKY;
        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent data = intent.getParcelableExtra(EXTRA_DATA);
        String server = intent.getStringExtra(EXTRA_SERVER);
        String room = intent.getStringExtra(EXTRA_ROOM);
        if (resultCode == 0 || data == null || server == null || room == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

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
            "VisionPartageCapture", eglBase.getEglBaseContext());
        capturer = new ScreenCapturerAndroid(data, new MediaProjection.Callback() {
            @Override
            public void onStop() {
                stopSelf();
            }
        });
        videoSource = peerConnectionFactory.createVideoSource(true);
        capturer.initialize(surfaceTextureHelper, this, videoSource.getCapturerObserver());
        capturer.startCapture(1280, 720, 15);

        VideoTrack videoTrack = peerConnectionFactory.createVideoTrack("screen", videoSource);
        videoTrack.setEnabled(true);

        PeerConnection.IceServer stun = PeerConnection.IceServer.builder(
            "stun:stun.l.google.com:19302").createIceServer();
        PeerConnection.RTCConfiguration configuration =
            new PeerConnection.RTCConfiguration(Collections.singletonList(stun));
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
                        signaling.send(ice);
                    } catch (Exception ignored) {}
                }
            });

        if (peerConnection == null) {
            stopSelf();
            return;
        }
        peerConnection.addTrack(videoTrack, Collections.singletonList("screen"));

        signaling = new SignalingClient(new SignalingClient.Listener() {
            @Override
            public void onMessage(JSONObject message) {
                handleMessage(message);
            }

            @Override
            public void onError(String message) {}

            @Override
            public void onClosed() {}
        });
        signaling.connect(server, room);
    }

    private void handleMessage(JSONObject message) {
        try {
            String type = message.optString("type");
            if ("peer_joined".equals(type)) {
                createOffer();
            } else if ("offer".equals(type)) {
                peerConnection.setRemoteDescription(
                    new EmptySdpObserver(),
                    new SessionDescription(
                        SessionDescription.Type.OFFER,
                        message.getString("sdp")));
                createAnswer();
            } else if ("answer".equals(type)) {
                peerConnection.setRemoteDescription(
                    new EmptySdpObserver(),
                    new SessionDescription(
                        SessionDescription.Type.ANSWER,
                        message.getString("sdp")));
            } else if ("ice".equals(type)) {
                peerConnection.addIceCandidate(new IceCandidate(
                    message.optString("sdpMid", "0"),
                    message.optInt("sdpMLineIndex", 0),
                    message.getString("candidate")));
            }
        } catch (Exception ignored) {}
    }

    private void createOffer() {
        MediaConstraints constraints = new MediaConstraints();
        peerConnection.createOffer(new SdpObserver() {
            @Override public void onCreateSuccess(SessionDescription description) {
                peerConnection.setLocalDescription(new EmptySdpObserver(), description);
                try {
                    signaling.send(new JSONObject()
                        .put("type", "offer")
                        .put("sdp", description.description));
                } catch (Exception ignored) {}
            }
            @Override public void onSetSuccess() {}
            @Override public void onCreateFailure(String error) {}
            @Override public void onSetFailure(String error) {}
        }, constraints);
    }

    private void createAnswer() {
        peerConnection.createAnswer(new SdpObserver() {
            @Override public void onCreateSuccess(SessionDescription description) {
                peerConnection.setLocalDescription(new EmptySdpObserver(), description);
                try {
                    signaling.send(new JSONObject()
                        .put("type", "answer")
                        .put("sdp", description.description));
                } catch (Exception ignored) {}
            }
            @Override public void onSetSuccess() {}
            @Override public void onCreateFailure(String error) {}
            @Override public void onSetFailure(String error) {}
        }, new MediaConstraints());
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
        if (signaling != null) signaling.close();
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
            .setContentTitle("VisionPartage")
            .setContentText("Votre écran est partagé")
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,
                "Arrêter", stopPending)
            .setOngoing(true)
            .build();
    }
}
