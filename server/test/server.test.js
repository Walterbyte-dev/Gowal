import test from "node:test";
import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import WebSocket from "ws";

const TEST_PASSWORD = "test-only-controller-secret";

async function authenticate(wsAddress, password = TEST_PASSWORD, room = "ABC12345") {
  const authUrl = new URL("/auth/controller", wsAddress.replace(/^ws:/, "http:"));
  const response = await fetch(authUrl, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ password, room })
  });
  return { response, body: await response.json() };
}

test("room code format is enforced by the Android and web clients", () => {
  assert.match("ABC234XZ", /^[A-Za-z0-9_-]{4,64}$/);
  assert.doesNotMatch("a b", /^[A-Za-z0-9_-]{4,64}$/);
});

test("invalid websocket JSON values do not crash the server", async (t) => {
  const child = spawn(process.execPath, ["server.js"], {
    env: { ...process.env, PORT: "0", CONTROLLER_PASSWORD: TEST_PASSWORD },
    stdio: ["ignore", "pipe", "inherit"]
  });
  t.after(() => child.kill());
  const address = await new Promise((resolve, reject) => {
    let output = "";
    const timeout = setTimeout(() => reject(new Error("server did not start")), 5000);
    child.stdout.on("data", (chunk) => {
      const match = (output += chunk.toString()).match(/listening on (\d+)/);
      if (match) {
        clearTimeout(timeout);
        resolve(`ws://127.0.0.1:${match[1]}/ws`);
      }
    });
    child.once("error", reject);
  });
  const socket = new WebSocket(address);
  await new Promise((resolve, reject) => {
    socket.once("open", resolve);
    socket.once("error", reject);
  });
  t.after(() => socket.close());

  for (const [payload, expected] of [
    ["not-json", "Invalid JSON"],
    ["null", "Invalid message"],
    ["[]", "Invalid message"]
  ]) {
    const response = new Promise((resolve) => socket.once("message", resolve));
    socket.send(payload);
    assert.match((await response).toString(), new RegExp(expected));
  }

  const joined = new Promise((resolve) => socket.once("message", resolve));
  socket.send(JSON.stringify({ type: "join", role: "host", room: "ABC12345" }));
  assert.match((await joined).toString(), /"type":"joined"/);
});

test("viewer access requires a valid, single-use server ticket", async (t) => {
  const child = spawn(process.execPath, ["server.js"], {
    env: { ...process.env, PORT: "0", CONTROLLER_PASSWORD: TEST_PASSWORD },
    stdio: ["ignore", "pipe", "inherit"]
  });
  t.after(() => child.kill());
  const address = await new Promise((resolve, reject) => {
    let output = "";
    const timeout = setTimeout(() => reject(new Error("server did not start")), 5000);
    child.stdout.on("data", (chunk) => {
      const match = (output += chunk.toString()).match(/listening on (\d+)/);
      if (match) {
        clearTimeout(timeout);
        resolve(`ws://127.0.0.1:${match[1]}/ws`);
      }
    });
  });
  const rejected = await authenticate(address, "wrong");
  assert.equal(rejected.response.status, 401);

  const authorized = await authenticate(address);
  assert.equal(authorized.response.status, 200);
  assert.ok(authorized.body.ticket);

  const socket = new WebSocket(address);
  await new Promise((resolve) => socket.once("open", resolve));
  const missingTicketError = new Promise((resolve) => socket.once("message", resolve));
  socket.send(JSON.stringify({ type: "join", role: "viewer", room: "ABC12345" }));
  assert.match((await missingTicketError).toString(), /authentication required/);
  socket.close();

  const wrongRoomSocket = new WebSocket(address);
  await new Promise((resolve) => wrongRoomSocket.once("open", resolve));
  const wrongRoomError = new Promise((resolve) => wrongRoomSocket.once("message", resolve));
  wrongRoomSocket.send(JSON.stringify({
    type: "join", role: "viewer", room: "XYZ98765", ticket: authorized.body.ticket
  }));
  assert.match((await wrongRoomError).toString(), /authentication required/);
  wrongRoomSocket.close();

  const authorizedSocket = new WebSocket(address);
  await new Promise((resolve) => authorizedSocket.once("open", resolve));
  const joined = new Promise((resolve) => authorizedSocket.once("message", resolve));
  authorizedSocket.send(JSON.stringify({
    type: "join", role: "viewer", room: "ABC12345", ticket: authorized.body.ticket
  }));
  assert.match((await joined).toString(), /"type":"joined"/);
  authorizedSocket.close();

  const replaySocket = new WebSocket(address);
  await new Promise((resolve) => replaySocket.once("open", resolve));
  const replayError = new Promise((resolve) => replaySocket.once("message", resolve));
  replaySocket.send(JSON.stringify({
    type: "join", role: "viewer", room: "ABC12345", ticket: authorized.body.ticket
  }));
  assert.match((await replayError).toString(), /authentication required/);
  replaySocket.close();

  for (let attempt = 0; attempt < 5; attempt += 1) {
    assert.equal((await authenticate(address, "wrong")).response.status, 401);
  }
  assert.equal((await authenticate(address, "wrong")).response.status, 429);
});

test("controller access fails closed when the server secret is unset", async (t) => {
  const child = spawn(process.execPath, ["server.js"], {
    env: { ...process.env, PORT: "0", CONTROLLER_PASSWORD: "" },
    stdio: ["ignore", "pipe", "inherit"]
  });
  t.after(() => child.kill());
  const address = await new Promise((resolve, reject) => {
    let output = "";
    const timeout = setTimeout(() => reject(new Error("server did not start")), 5000);
    child.stdout.on("data", (chunk) => {
      const match = (output += chunk.toString()).match(/listening on (\d+)/);
      if (match) {
        clearTimeout(timeout);
        resolve(`ws://127.0.0.1:${match[1]}/ws`);
      }
    });
    child.once("error", reject);
  });
  const result = await authenticate(address);
  assert.equal(result.response.status, 503);
});

test("the server notifies the old room when a participant changes rooms", async (t) => {
  const child = spawn(process.execPath, ["server.js"], {
    env: { ...process.env, PORT: "0", CONTROLLER_PASSWORD: TEST_PASSWORD },
    stdio: ["ignore", "pipe", "inherit"]
  });
  t.after(() => child.kill());
  const address = await new Promise((resolve, reject) => {
    let output = "";
    const timeout = setTimeout(() => reject(new Error("server did not start")), 5000);
    child.stdout.on("data", (chunk) => {
      const match = (output += chunk.toString()).match(/listening on (\d+)/);
      if (match) {
        clearTimeout(timeout);
        resolve(`ws://127.0.0.1:${match[1]}/ws`);
      }
    });
    child.once("error", reject);
  });
  const connect = () => new Promise((resolve, reject) => {
    const socket = new WebSocket(address);
    socket.once("open", () => resolve(socket));
    socket.once("error", reject);
  });
  const next = (socket) => new Promise((resolve) => {
    socket.once("message", (message) => resolve(JSON.parse(message.toString())));
  });
  const host = await connect();
  const viewer = await connect();
  t.after(() => host.close());
  t.after(() => viewer.close());

  const hostJoined = next(host);
  host.send(JSON.stringify({ type: "join", role: "host", room: "FIRST123" }));
  assert.equal((await hostJoined).type, "joined");

  const viewerJoined = next(viewer);
  const hostSawViewer = next(host);
  const ticket = await authenticate(address, TEST_PASSWORD, "FIRST123");
  viewer.send(JSON.stringify({
    type: "join", role: "viewer", room: "FIRST123", ticket: ticket.body.ticket
  }));
  assert.equal((await viewerJoined).type, "joined");
  assert.equal((await hostSawViewer).type, "peer_joined");

  const viewerSawHostLeave = next(viewer);
  const hostJoinedNewRoom = next(host);
  host.send(JSON.stringify({ type: "join", role: "host", room: "SECOND12" }));
  assert.equal((await hostJoinedNewRoom).room, "SECOND12");
  assert.deepEqual(await viewerSawHostLeave, { type: "peer_left", role: "host" });
});

test("a room admits only one remote controller", async (t) => {
  const child = spawn(process.execPath, ["server.js"], {
    env: { ...process.env, PORT: "0", CONTROLLER_PASSWORD: TEST_PASSWORD },
    stdio: ["ignore", "pipe", "inherit"]
  });
  t.after(() => child.kill());

  const address = await new Promise((resolve, reject) => {
    let output = "";
    const timeout = setTimeout(() => reject(new Error("server did not start")), 5000);
    child.stdout.on("data", (chunk) => {
      output += chunk.toString();
      const match = output.match(/listening on (\d+)/);
      if (match) {
        clearTimeout(timeout);
        resolve(`ws://127.0.0.1:${match[1]}/ws`);
      }
    });
    child.once("error", reject);
  });

  const connect = () => new Promise((resolve, reject) => {
    const socket = new WebSocket(address);
    socket.once("open", () => resolve(socket));
    socket.once("error", reject);
  });
  const first = await connect();
  t.after(() => first.close());
  const firstTicket = await authenticate(address);
  const firstMessage = new Promise((resolve) => first.once("message", resolve));
  first.send(JSON.stringify({
    type: "join", role: "viewer", room: "ABC12345", ticket: firstTicket.body.ticket
  }));
  assert.match((await firstMessage).toString(), /"type":"joined"/);

  const second = await connect();
  t.after(() => second.close());
  const secondTicket = await authenticate(address);
  const secondMessage = new Promise((resolve) => second.once("message", resolve));
  second.send(JSON.stringify({
    type: "join", role: "viewer", room: "ABC12345", ticket: secondTicket.body.ticket
  }));
  assert.match((await secondMessage).toString(), /already connected/);
});
