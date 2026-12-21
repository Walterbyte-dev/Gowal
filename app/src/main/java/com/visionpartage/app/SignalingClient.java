package com.visionpartage.app;

import androidx.annotation.NonNull;

import org.json.JSONObject;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

final class SignalingClient implements SignalTransport {
    interface Listener {
        void onMessage(JSONObject message);
        void onError(String message);
        void onClosed();
    }

    private final OkHttpClient client = new OkHttpClient();
    private final Listener listener;
    private WebSocket socket;

    SignalingClient(Listener listener) {
        this.listener = listener;
    }

    void connect(String url, String room) {
        Request request = new Request.Builder().url(url).build();
        socket = client.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(@NonNull WebSocket webSocket, @NonNull Response response) {
                send(new JSONObjectBuilder("join")
                    .put("room", room)
                    .put("role", "host")
                    .build());
            }

            @Override
            public void onMessage(@NonNull WebSocket webSocket, @NonNull String text) {
                try {
                    listener.onMessage(new JSONObject(text));
                } catch (Exception exception) {
                    listener.onError("Message de signalisation invalide");
                }
            }

            @Override
            public void onFailure(@NonNull WebSocket webSocket, @NonNull Throwable throwable,
                                  Response response) {
                listener.onError(throwable.getMessage());
            }

            @Override
            public void onClosed(@NonNull WebSocket webSocket, int code, @NonNull String reason) {
                listener.onClosed();
            }
        });
    }

    @Override
    public void send(JSONObject message) {
        if (socket != null) socket.send(message.toString());
    }

    @Override
    public void close() {
        if (socket != null) socket.close(1000, "Sharing stopped");
    }

    private static final class JSONObjectBuilder {
        private final JSONObject object = new JSONObject();

        JSONObjectBuilder(String type) {
            try {
                object.put("type", type);
            } catch (Exception ignored) {
            }
        }

        JSONObjectBuilder put(String key, Object value) {
            try {
                object.put(key, value);
            } catch (Exception ignored) {
            }
            return this;
        }

        JSONObject build() {
            return object;
        }
    }
}
