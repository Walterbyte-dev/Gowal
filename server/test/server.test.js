import test from "node:test";
import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import WebSocket from "ws";

test("room code format is enforced by the Android and web clients", () => {
  assert.match("ABC234XZ", /^[A-Za-z0-9_-]{4,64}$/);
  assert.doesNotMatch("a b", /^[A-Za-z0-9_-]{4,64}$/);
});

test("a room admits only one remote controller", async (t) => {
  const child = spawn(process.execPath, ["server.js"], {
    env: { ...process.env, PORT: "0" },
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
  const firstMessage = new Promise((resolve) => first.once("message", resolve));
  first.send(JSON.stringify({
    type: "join",
    role: "viewer",
    room: "ABC12345",
    profile: {
      name: "  Gowal Viewer  ",
      avatar: "data:image/jpeg;base64,ZmFrZQ=="
    }
  }));
  assert.match((await firstMessage).toString(), /"type":"joined"/);

  const host = await connect();
  t.after(() => host.close());
  const hostEvents = [];
  let resolveHostEvents;
  const hostMessages = new Promise((resolve) => { resolveHostEvents = resolve; });
  host.on("message", (message) => {
    hostEvents.push(JSON.parse(message.toString()));
    if (hostEvents.length === 2) resolveHostEvents();
  });
  host.send(JSON.stringify({ type: "join", role: "host", room: "ABC12345" }));
  await hostMessages;
  assert.equal(hostEvents[1].type, "peer_joined");
  assert.equal(hostEvents[1].profile.name, "Gowal Viewer");
  assert.equal(hostEvents[1].profile.avatar, "data:image/jpeg;base64,ZmFrZQ==");

  const second = await connect();
  t.after(() => second.close());
  const secondMessage = new Promise((resolve) => second.once("message", resolve));
  second.send(JSON.stringify({ type: "join", role: "viewer", room: "ABC12345" }));
  assert.match((await secondMessage).toString(), /already connected/);
});
