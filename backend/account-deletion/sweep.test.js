"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const { createSweep } = require("./sweep");

function fixture(count, failures = []) {
  const docs = Array.from({ length: count }, (_, i) => ({ id: String(i).padStart(3, "0") }));
  const calls = [];
  const userDb = {
    collection(name) {
      assert.equal(name, "account_deletions");
      let start = 0;
      const query = {
        where(field, op, value) {
          assert.deepEqual([field, op, value], ["state", "==", "in_progress"]);
          return this;
        },
        orderBy(field) { assert.equal(field, "__name__"); return this; },
        limit(size) { assert.equal(size, 100); return this; },
        startAfter(doc) { start = docs.indexOf(doc) + 1; return this; },
        async get() {
          const page = docs.slice(start, start + 100);
          return { docs: page, size: page.length };
        }
      };
      return query;
    }
  };
  const sweep = createSweep({
    userDb,
    deleteAccount: async (uid, options) => {
      calls.push({ uid, options });
      if (failures.includes(uid)) throw new Error("private details");
    }
  });
  return { calls, sweep };
}

test("sweep paginates through pending requests and resumes each one", async () => {
  const f = fixture(101);
  await f.sweep({ type: "google.cloud.pubsub.topic.v1.messagePublished" });
  assert.equal(f.calls.length, 101);
  assert.deepEqual(f.calls[100], { uid: "100", options: { resumeOnly: true } });
});

test("sweep continues past individual failures and reports failure for retry", async () => {
  const f = fixture(2, ["000"]);
  await assert.rejects(f.sweep({ type: "google.cloud.pubsub.topic.v1.messagePublished" }),
    /Deletion sweep incomplete/);
  assert.equal(f.calls.length, 2);
});

test("sweep rejects unexpected event types", async () => {
  const f = fixture(1);
  await assert.rejects(f.sweep({ type: "unexpected" }), /Invalid deletion sweep event/);
  assert.equal(f.calls.length, 0);
});
