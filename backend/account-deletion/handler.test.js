"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const { createHash } = require("node:crypto");
const { createHandler } = require("./handler");

const now = 1_800_000_000;
const receipt = "a".repeat(43);
const receiptHash = createHash("sha256").update(receipt).digest("hex");

async function invoke(options = {}) {
  const deleted = [];
  const identity = options.identity || {
    uid: "caller",
    iat: now,
    auth_time: now,
    firebase: { sign_in_provider: "google.com" }
  };
  const handler = createHandler({
    now: () => now * 1000,
    verifyIdToken: async (token) => {
      if (token !== "valid") {
        throw Object.assign(new Error("invalid"), { code: "auth/invalid-id-token" });
      }
      return identity;
    },
    deleteAccount: async (uid, deletionOptions) => {
      deleted.push({ uid, ...deletionOptions });
      if (options.fail) throw new Error("sensitive details");
    },
    getDeletionStatus: async (hash) => hash === receiptHash ? "complete" : null
  });
  const req = {
    method: options.method || "POST",
    body: options.body === undefined ? { confirm: "delete", receipt } : options.body,
    get: (name) => {
      if (name === "origin") return options.origin;
      if (name === "authorization") {
        return options.authorization === undefined ? "Bearer valid" : options.authorization;
      }
    }
  };
  const res = {
    headers: {},
    set(name, value) { this.headers[name] = value; return this; },
    status(code) { this.code = code; return this; },
    json(body) { this.body = body; return this; },
    end() { return this; }
  };
  await handler(req, res);
  return { code: res.code, body: res.body, headers: res.headers, deleted };
}

test("deletes only the authenticated identity after explicit confirmation", async () => {
  const result = await invoke();
  assert.equal(result.code, 200);
  assert.deepEqual(result.deleted, [{ uid: "caller", receiptHash }]);
  const injection = await invoke({ body: { confirm: "delete", receipt, uid: "other-user" } });
  assert.equal(injection.code, 400);
  assert.deepEqual(injection.deleted, []);
});

test("a private receipt retrieves status without exposing the account identity", async () => {
  const result = await invoke({ method: "GET", authorization: `Receipt ${receipt}` });
  assert.equal(result.code, 200);
  assert.deepEqual(result.body, { status: "complete" });
  assert.deepEqual(result.deleted, []);
  const invalid = await invoke({ method: "GET", authorization: "Receipt bad" });
  assert.equal(invalid.code, 401);
});

test("requires a fresh identity and recent Google authentication", async () => {
  const base = { uid: "caller", iat: now, auth_time: now, firebase: { sign_in_provider: "google.com" } };
  for (const identity of [
    { ...base, iat: now - 301 },
    { ...base, auth_time: now - 301 },
    { ...base, iat: now + 1 },
    { ...base, firebase: { sign_in_provider: "password" } }
  ]) {
    const result = await invoke({ identity });
    assert.equal(result.code, 401);
    assert.deepEqual(result.deleted, []);
  }
  const anonymous = await invoke({
    identity: { ...base, auth_time: now - 1000, firebase: { sign_in_provider: "anonymous" } }
  });
  assert.equal(anonymous.code, 200);
});

test("does not claim success or disclose details when deletion fails", async () => {
  const result = await invoke({ fail: true });
  assert.equal(result.code, 503);
  assert.deepEqual(result.body, { error: "deletion_incomplete" });
  const invalid = await invoke({ authorization: "Bearer invalid" });
  assert.equal(invalid.code, 401);
  assert.deepEqual(invalid.deleted, []);
});

test("allows only the SyncRow site to make cross-origin browser requests", async () => {
  const preflight = await invoke({ method: "OPTIONS", origin: "https://syncrow.ing" });
  assert.equal(preflight.code, 204);
  assert.equal(preflight.headers["Access-Control-Allow-Origin"], "https://syncrow.ing");
  assert.deepEqual(preflight.deleted, []);
  const rejected = await invoke({ origin: "https://other.example" });
  assert.equal(rejected.code, 403);
  assert.deepEqual(rejected.deleted, []);
});
