"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const { createHandler, createIdentityVerifier } = require("./handler");

test("accepts Firebase Admin's verified App Check result and rejects replay or wrong app", async () => {
  const auth = { verifyIdToken: async (token) => {
    assert.equal(token, "id-token");
    return { uid: "user" };
  } };
  let claims = { appId: "expected-app", token: { app_id: "expected-app" }, alreadyConsumed: false };
  const appCheck = { verifyToken: async (token, options) => {
    assert.equal(token, "app-check-token");
    assert.deepEqual(options, { consume: true });
    return claims;
  } };
  const verify = createIdentityVerifier({ auth, appCheck, expectedAppId: "expected-app" });
  assert.equal(await verify("Bearer id-token", "app-check-token"), "user");
  claims = { appId: "other-app", alreadyConsumed: false };
  await assert.rejects(verify("Bearer id-token", "app-check-token"), /Unauthorized/);
  claims = { appId: "expected-app", alreadyConsumed: true };
  await assert.rejects(verify("Bearer id-token", "app-check-token"), /Unauthorized/);
});

async function invoke(body, overrides = {}) {
  let upstreamCalls = 0;
  const handler = createHandler({
    verifyIdentity: async (auth, check) => {
      if (auth !== "Bearer valid" || check !== "valid") throw new Error("invalid");
      return "user";
    },
    limit: overrides.limit || (async () => true),
    exchange: async (grant, token) => {
      upstreamCalls++;
      if (overrides.exchange) return overrides.exchange(grant, token);
      return { access_token: "access", refresh_token: "refresh", expires_at: 123 };
    }
  });
  const headers = { authorization: "Bearer valid", "x-firebase-appcheck": "valid", ...overrides.headers };
  const req = {
    method: overrides.method || "POST",
    body,
    get: (name) => headers[name.toLowerCase()]
  };
  const res = {
    set() { return this; },
    status(code) { this.code = code; return this; },
    json(value) { this.body = value; return this; }
  };
  await handler(req, res);
  return { code: res.code, body: res.body, upstreamCalls };
}

test("supports both Strava grants", async () => {
  for (const grantType of ["authorization_code", "refresh_token"]) {
    const response = await invoke({ grantType, token: "test-token" });
    assert.equal(response.code, 200);
    assert.equal(response.body.refresh_token, "refresh");
    assert.equal(response.upstreamCalls, 1);
  }
});

test("rejects malformed or unrestricted proxy requests", async () => {
  for (const body of [
    { grantType: "client_credentials", token: "test" },
    { grantType: "refresh_token", token: "test", url: "https://example.com" },
    { grantType: "refresh_token", token: "" },
    { grantType: "refresh_token", token: "a".repeat(513) }
  ]) {
    const response = await invoke(body);
    assert.equal(response.code, 400);
    assert.equal(response.upstreamCalls, 0);
  }
});

test("rejects missing credentials and rate-limited callers", async () => {
  const body = { grantType: "refresh_token", token: "test" };
  const unauthenticated = await invoke(body, { headers: { authorization: "" } });
  assert.equal(unauthenticated.code, 401);
  assert.equal(unauthenticated.upstreamCalls, 0);
  const unattested = await invoke(body, { headers: { "x-firebase-appcheck": "" } });
  assert.equal(unattested.code, 401);
  assert.equal(unattested.upstreamCalls, 0);
  const limited = await invoke(body, { limit: async () => false });
  assert.equal(limited.code, 429);
  assert.equal(limited.upstreamCalls, 0);
});

test("does not return upstream errors or tokens on failure", async () => {
  const error = Object.assign(new Error("sensitive"), { code: "INVALID_TOKEN" });
  const response = await invoke({ grantType: "refresh_token", token: "test" }, {
    exchange: async () => { throw error; }
  });
  assert.equal(response.code, 400);
  assert.deepEqual(response.body, { error: "invalid_token" });
});
