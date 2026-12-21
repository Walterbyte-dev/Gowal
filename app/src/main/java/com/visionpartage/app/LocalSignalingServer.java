package com.visionpartage.app;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

final class LocalSignalingServer implements SignalTransport {
    interface Listener {
        void onMessage(JSONObject message);
        void onError(String error);
        void onClosed();
    }

    static final int PORT = 8765;
    private final String room;
    private final Listener listener;
    private volatile boolean closed;
    private ServerSocket serverSocket;
    private Socket socket;
    private BufferedWriter writer;

    LocalSignalingServer(String room, Listener listener) {
        this.room = room;
        this.listener = listener;
    }

    void start() {
        Thread thread = new Thread(() -> {
            try (ServerSocket server = new ServerSocket(PORT)) {
                serverSocket = server;
                Socket client = server.accept();
                if (closed) {
                    client.close();
                    return;
                }
                socket = client;
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                    client.getInputStream(), StandardCharsets.UTF_8));
                writer = new BufferedWriter(new OutputStreamWriter(
                    client.getOutputStream(), StandardCharsets.UTF_8));

                String firstLine = reader.readLine();
                JSONObject join = firstLine == null ? new JSONObject() : new JSONObject(firstLine);
                if (!"join".equals(join.optString("type")) ||
                    !"viewer".equals(join.optString("role")) ||
                    !room.equals(join.optString("room"))) {
                    send(new JSONObject().put("type", "error").put("message", "Invalid room"));
                    return;
                }

                send(new JSONObject().put("type", "joined").put("room", room));
                JSONObject profile = join.optJSONObject("profile");
                if (profile != null) {
                    profile = new JSONObject()
                        .put("name", profile.optString("name").trim().substring(
                            0, Math.min(40, profile.optString("name").trim().length())))
                        .put("avatar", profile.optString("avatar").length() <= 33_000
                            ? profile.optString("avatar") : "");
                }
                JSONObject peerJoined = new JSONObject().put("type", "peer_joined");
                if (profile != null) peerJoined.put("profile", profile);
                listener.onMessage(peerJoined);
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
        }, "VisionPartageLocalSignalServer");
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
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception ignored) {}
    }
}
