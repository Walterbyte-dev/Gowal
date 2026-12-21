import express from "express";
import { createServer } from "node:http";
import { WebSocketServer, WebSocket } from "ws";

const app = express();
const server = createServer(app);
const wss = new WebSocketServer({ server, path: "/ws", maxPayload: 64 * 1024 });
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

function profileForJoin(value) {
  if (!value || typeof value !== "object" || Array.isArray(value)) return null;
  const name = typeof value.name === "string" ? value.name.trim().slice(0, 40) : "";
  const avatar = typeof value.avatar === "string" &&
    value.avatar.length <= 33_000 &&
    /^data:image\/jpeg;base64,[A-Za-z0-9+/]+={0,2}$/.test(value.avatar)
    ? value.avatar
    : "";
  return { name, avatar };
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
      if (socket.meta) {
        const previous = socket.meta.room;
        if (previous.get(socket.meta.role) === socket) {
          previous.delete(socket.meta.role);
        }
      }
      const room = roomFor(roomId);
      const participant = room.get(role);
      if (participant && participant !== socket &&
          participant.readyState === WebSocket.OPEN) {
        send(socket, { type: "error", message: `A ${role} is already connected to this room` });
        socket.close(4001, "Room role already occupied");
        return;
      }
      socket.meta = {
        room,
        roomId,
        role,
        profile: role === "viewer" ? profileForJoin(message.profile) : null
      };
      room.set(role, socket);
      send(socket, { type: "joined", room: roomId, role });

      if (role === "viewer" && socket.meta.room.has("host")) {
        send(socket.meta.room.get("host"), {
          type: "peer_joined",
          role: "viewer",
          profile: socket.meta.profile
        });
      }
      if (role === "host") {
        const viewer = socket.meta.room.get("viewer");
        if (viewer) {
          send(viewer, { type: "peer_joined", role: "host" });
          send(socket, {
            type: "peer_joined",
            role: "viewer",
            profile: viewer.meta?.profile || null
          });
        }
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
    const { room, roomId, role } = socket.meta;
    if (room.get(role) === socket) room.delete(role);
    const targetRole = role === "host" ? "viewer" : "host";
    const target = room.get(targetRole);
    if (target) send(target, { type: "peer_left", role });
    if (room.size === 0) rooms.delete(roomId);
  });
});

const port = Number(process.env.PORT || 8080);
server.listen(port, "0.0.0.0", () => {
  console.log(`VisionPartage signaling server listening on ${server.address().port}`);
});
