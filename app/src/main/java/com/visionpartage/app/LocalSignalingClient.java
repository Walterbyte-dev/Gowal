package com.visionpartage.app;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

final class LocalSignalingClient implements SignalTransport {
    interface Listener {
        void onMessage(JSONObject message);
        void onError(String error);
        void onClosed();
    }

    private final String host;
    private final String room;
    private final JSONObject profile;
    private final Listener listener;
    private volatile boolean closed;
    private Socket socket;
    private BufferedWriter writer;

    LocalSignalingClient(String host, String room, JSONObject profile, Listener listener) {
        this.host = host;
        this.room = room;
        this.profile = profile;
        this.listener = listener;
    }

    void connect() {
        Thread thread = new Thread(() -> {
            try {
                socket = new Socket(host, LocalSignalingServer.PORT);
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.UTF_8));
                writer = new BufferedWriter(new OutputStreamWriter(
                    socket.getOutputStream(), StandardCharsets.UTF_8));

                send(new JSONObject()
                    .put("type", "join")
                    .put("role", "viewer")
                    .put("room", room)
                    .put("profile", profile));
                String line;
                while (!closed && (line = reader.readLine()) != null) {
                    listener.onMessage(new JSONObject(line));
                }
            } catch (Exception exception) {
                if (!closed) listener.onError(exception.getMessage());
            } finally {
                close();
                listener.onClosed();
            }
        }, "VisionPartageLocalSignalClient");
        thread.start();
    }

    @Override
    public synchronized void send(JSONObject message) {
        try {
            if (writer == null || closed) return;
            writer.write(message.toString());
            writer.newLine();
            writer.flush();
        } catch (Exception exception) {
            listener.onError(exception.getMessage());
        }
    }

    @Override
    public void close() {
        closed = true;
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {}
    }
}
