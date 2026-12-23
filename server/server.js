import express from "express";
import { createHash, randomBytes, timingSafeEqual } from "node:crypto";
import { createServer } from "node:http";
import { WebSocketServer, WebSocket } from "ws";

const app = express();
const server = createServer(app);
const wss = new WebSocketServer({ server, path: "/ws", maxPayload: 64 * 1024 });
const rooms = new Map();
const authTickets = new Map();
const authAttempts = new Map();
const CONTROLLER_PASSWORD = process.env.CONTROLLER_PASSWORD;
const ROOM_PATTERN = /^[A-Za-z0-9_-]{4,64}$/;
const AUTH_WINDOW_MS = 15 * 60 * 1000;
const AUTH_MAX_ATTEMPTS = 5;

app.set("trust proxy", 1);
app.post("/auth/controller", express.json({ limit: "4kb" }), (request, response) => {
  const roomId = typeof request.body?.room === "string" ? request.body.room.trim() : "";
  if (!ROOM_PATTERN.test(roomId)) {
    response.status(400).json({ error: "Invalid room." });
    return;
  }
  const now = Date.now();
  for (const [ip, attempt] of authAttempts) {
    if (now >= attempt.blockedUntil && now - attempt.windowStarted >= AUTH_WINDOW_MS) {
      authAttempts.delete(ip);
    }
  }
  const ip = request.ip;
  const previous = authAttempts.get(ip);
  if (previous?.blockedUntil > now) {
    response.status(429).json({ error: "Too many attempts. Try again later." });
    return;
  }
  const attempt = previous && now - previous.windowStarted < AUTH_WINDOW_MS
    ? previous : { count: 0, windowStarted: now, blockedUntil: 0 };

  if (!CONTROLLER_PASSWORD) {
    response.status(503).json({ error: "Controller authentication is not configured." });
    return;
  }
  const submittedPassword = typeof request.body?.password === "string"
    ? request.body.password : "";
  const submittedDigest = createHash("sha256").update(submittedPassword).digest();
  const expectedDigest = createHash("sha256").update(CONTROLLER_PASSWORD).digest();
  if (!timingSafeEqual(submittedDigest, expectedDigest)) {
    attempt.count += 1;
    if (attempt.count >= AUTH_MAX_ATTEMPTS) {
      attempt.blockedUntil = now + AUTH_WINDOW_MS;
    }
    authAttempts.set(ip, attempt);
    response.status(401).json({ error: "Controller password rejected." });
    return;
  }

  authAttempts.delete(ip);
  for (const [ticket, expiresAt] of authTickets) {
    if (expiresAt.expiresAt <= now) authTickets.delete(ticket);
  }
  const ticket = randomBytes(32).toString("base64url");
  authTickets.set(ticket, { expiresAt: now + 5 * 60 * 1000, roomId });
  response.json({ ticket });
});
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

function leaveCurrentRoom(socket) {
  if (!socket.meta) return;
  const { room, roomId, role } = socket.meta;
  if (room.get(role) === socket) {
    room.delete(role);
    const target = room.get(role === "host" ? "viewer" : "host");
    if (target) send(target, { type: "peer_left", role });
  }
  socket.meta = null;
  if (room.size === 0) rooms.delete(roomId);
}

function ticketIsValid(ticket, roomId) {
  const record = authTickets.get(ticket);
  if (!record) return false;
  if (record.expiresAt <= Date.now()) {
    authTickets.delete(ticket);
    return false;
  }
  return record.roomId === roomId;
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

    if (message === null || typeof message !== "object" || Array.isArray(message)) {
      send(socket, { type: "error", message: "Invalid message" });
      return;
    }

    if (message.type === "join") {
      const roomId = String(message.room || "").trim();
      const role = message.role;
      if (role !== "host" && role !== "viewer") {
        send(socket, { type: "error", message: "Invalid role" });
        socket.close(4002, "Invalid role");
        return;
      }
      if (!ROOM_PATTERN.test(roomId)) {
        send(socket, { type: "error", message: "Invalid room" });
        return;
      }
      const ticket = role === "viewer" ? message.ticket : null;
      if (role === "viewer" && !ticketIsValid(ticket, roomId)) {
        send(socket, { type: "error", message: "Controller authentication required" });
        socket.close(4003, "Controller authentication required");
        return;
      }
      const existingRoom = rooms.get(roomId);
      const participant = existingRoom?.get(role);
      if (participant && participant !== socket &&
          participant.readyState === WebSocket.OPEN) {
        send(socket, { type: "error", message: `A ${role} is already connected to this room` });
        socket.close(4001, "Room role already occupied");
        return;
      }
      if (role === "viewer") authTickets.delete(ticket);
      leaveCurrentRoom(socket);
      const room = roomFor(roomId);
      socket.meta = { room, roomId, role };
      room.set(role, socket);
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
    leaveCurrentRoom(socket);
  });
});

const port = Number(process.env.PORT || 8080);
server.listen(port, "0.0.0.0", () => {
  console.log(`Gowal signaling server listening on ${server.address().port}`);
});
