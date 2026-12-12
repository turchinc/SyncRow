"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const { createHash } = require("node:crypto");
const { createRateLimiter } = require("./rate-limit");

function database(initial = {}) {
  const docs = new Map(Object.entries(initial));
  return {
    docs,
    collection: () => ({ doc: (id) => id }),
    runTransaction: async (run) => run({
      get: async (id) => ({ get: (field) => docs.get(id)?.[field] }),
      set: (id, value) => docs.set(id, value)
    })
  };
}

const userId = `user_${createHash("sha256").update("user").digest("hex")}`;
const now = () => 10 * 3600000;

test("enforces existing hourly limits and resets counts in a new hour", async () => {
  const db = database({ [userId]: { hour: 10, count: 29 }, global: { hour: 9, count: 1000 } });
  const limit = createRateLimiter(db, now);
  assert.equal(await limit("user"), true);
  assert.equal(db.docs.get(userId).count, 30);
  assert.equal(db.docs.get("global").count, 1);
  assert.equal(await limit("user"), false);
  assert.equal(db.docs.get("global").count, 1);
});

test("deletion lock prevents both token exchange and rate record recreation", async () => {
  const lock = { blocked: true };
  const db = database({ [userId]: lock, global: { hour: 10, count: 3 } });
  const limit = createRateLimiter(db, now);
  assert.equal(await limit("user"), false);
  assert.deepEqual(db.docs.get(userId), lock);
  assert.deepEqual(db.docs.get("global"), { hour: 10, count: 3 });
});
