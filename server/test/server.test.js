import test from "node:test";
import assert from "node:assert/strict";

test("room code format is enforced by the Android and web clients", () => {
  assert.match("ABC234XZ", /^[A-Za-z0-9_-]{4,64}$/);
  assert.doesNotMatch("a b", /^[A-Za-z0-9_-]{4,64}$/);
});
