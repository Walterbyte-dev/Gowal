import express from "express";
import { createServer } from "node:http";
import { WebSocketServer, WebSocket } from "ws";

const app = express();
const server = createServer(app);
const wss = new WebSocketServer({ server, path: "/ws" });
const rooms = new Map();

app.use(express.static("public"));
app.get("/health", (_request, response) => response.json({ ok: true }));

function roomFor(roomId) {
  if (!rooms.has(roomId)) rooms.set(roomId, new Map());
  return rooms.get(roomId);
}

function send(socket, payload) {
  if (socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify(payload));
  }
}

wss.on("connection", (socket) => {
  socket.meta = null;

  socket.on("message", (raw) => {
    let message;
    try {
      message = JSON.parse(raw.toString());
    } catch {
      send(socket, { type: "error", message: "Invalid JSON" });
      return;
    }

    if (message.type === "join") {
      const roomId = String(message.room || "").trim();
      const role = message.role === "host" ? "host" : "viewer";
      if (!roomId || roomId.length > 64) {
        send(socket, { type: "error", message: "Invalid room" });
        return;
      }
      if (socket.meta) socket.meta.room.delete(socket.meta.role);
      socket.meta = { room: roomFor(roomId), role };
      socket.meta.room.set(role, socket);
      send(socket, { type: "joined", room: roomId, role });

      if (role === "viewer" && socket.meta.room.has("host")) {
        send(socket.meta.room.get("host"), { type: "peer_joined", role: "viewer" });
      }
      if (role === "host") {
        const viewer = socket.meta.room.get("viewer");
        if (viewer) send(viewer, { type: "peer_joined", role: "host" });
      }
      return;
    }

    if (!socket.meta) return;
    const targetRole = socket.meta.role === "host" ? "viewer" : "host";
    const target = socket.meta.room.get(targetRole);
    if (target) send(target, message);
  });

  socket.on("close", () => {
    if (!socket.meta) return;
    const { room, role } = socket.meta;
    if (room.get(role) === socket) room.delete(role);
    const targetRole = role === "host" ? "viewer" : "host";
    const target = room.get(targetRole);
    if (target) send(target, { type: "peer_left", role });
  });
});

const port = Number(process.env.PORT || 8080);
server.listen(port, "0.0.0.0", () => {
  console.log(`VisionPartage signaling server listening on ${port}`);
});
