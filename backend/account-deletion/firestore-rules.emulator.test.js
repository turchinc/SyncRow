"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");

const project = "demo-syncrow-deletion";
const host = process.env.FIRESTORE_EMULATOR_HOST;
const encode = (value) => Buffer.from(JSON.stringify(value)).toString("base64url");

function token(uid) {
  const now = Math.floor(Date.now() / 1000);
  return `${encode({ alg: "none", typ: "JWT" })}.${encode({
    iss: `https://securetoken.google.com/${project}`,
    aud: project, sub: uid, user_id: uid, iat: now, exp: now + 3600,
    auth_time: now, firebase: { sign_in_provider: "custom" }
  })}.`;
}

async function request(method, path, identity) {
  const headers = { "Content-Type": "application/json" };
  if (identity) headers.Authorization = `Bearer ${identity === "admin" ? "owner" : token(identity)}`;
  const response = await fetch(
    `http://${host}/v1/projects/${project}/databases/(default)/documents/${path}`,
    {
      method, headers,
      ...(method === "PATCH" ? { body: JSON.stringify({ fields: { value: { stringValue: "test" } } }) } : {})
    }
  );
  return response.status;
}

test("deletion markers block the owner without affecting other users", { skip: !host }, async () => {
  assert.match(host, /^127\.0\.0\.1:\d+$/);
  assert.equal(await request("PATCH", "users/caller", "caller"), 200);
  assert.equal(await request("PATCH", "users/caller/workouts/workout", "caller"), 200);
  assert.equal(await request("GET", "users/caller", "other"), 403);
  assert.equal(await request("GET", "users/caller"), 403);
  assert.equal(await request("PATCH", "account_deletions/caller", "caller"), 403);
  assert.equal(await request("PATCH", "account_deletions/caller", "admin"), 200);
  assert.equal(await request("GET", "users/caller", "caller"), 403);
  assert.equal(await request("PATCH", "users/caller/workouts/new", "caller"), 403);
  assert.equal(await request("PATCH", "users/caller/training_plans/new", "caller"), 403);
  assert.equal(await request("PATCH", "users/other", "other"), 200);
});
