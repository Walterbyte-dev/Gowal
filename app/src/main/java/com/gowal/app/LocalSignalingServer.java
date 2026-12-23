package com.gowal.app;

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
    private volatile ServerSocket serverSocket;
    private volatile Socket socket;
    private volatile BufferedWriter writer;

    LocalSignalingServer(String room, Listener listener) {
        this.room = room;
        this.listener = listener;
    }

    void start() {
        Thread thread = new Thread(() -> {
            try (ServerSocket server = new ServerSocket(PORT)) {
                serverSocket = server;
                while (!closed) {
                    Socket client = server.accept();
                    if (closed) {
                        client.close();
                        break;
                    }
                    client.setSoTimeout(5000);
                    BufferedReader reader = new BufferedReader(new InputStreamReader(
                        client.getInputStream(), StandardCharsets.UTF_8));
                    BufferedWriter clientWriter = new BufferedWriter(new OutputStreamWriter(
                        client.getOutputStream(), StandardCharsets.UTF_8));

                    JSONObject join;
                    try {
                        String firstLine = reader.readLine();
                        join = firstLine == null ? new JSONObject() : new JSONObject(firstLine);
                    } catch (Exception exception) {
                        write(clientWriter, new JSONObject()
                            .put("type", "error").put("message", "Invalid join request"));
                        client.close();
                        continue;
                    }
                    if (!"join".equals(join.optString("type")) ||
                        !"viewer".equals(join.optString("role")) ||
                        !room.equals(join.optString("room"))) {
                        write(clientWriter, new JSONObject()
                            .put("type", "error").put("message", "Invalid room"));
                        client.close();
                        continue;
                    }

                    client.setSoTimeout(0);
                    socket = client;
                    writer = clientWriter;
                    send(new JSONObject().put("type", "joined").put("room", room));
                    listener.onMessage(new JSONObject().put("type", "peer_joined"));
                    String line;
                    while (!closed && (line = reader.readLine()) != null) {
                        listener.onMessage(new JSONObject(line));
                    }
                    break;
                }
            } catch (Exception exception) {
                if (!closed) listener.onError(exception.getMessage());
            } finally {
                close();
                listener.onClosed();
            }
        }, "GowalLocalSignalServer");
        thread.start();
    }

    @Override
    public synchronized void send(JSONObject message) {
        try {
            if (writer == null || closed) return;
            write(writer, message);
        } catch (Exception exception) {
            listener.onError(exception.getMessage());
        }
    }

    private void write(BufferedWriter target, JSONObject message) throws Exception {
        target.write(message.toString());
        target.newLine();
        target.flush();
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
