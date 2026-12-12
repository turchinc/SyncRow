"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const { createWorker } = require("./worker");

function fixture(state) {
  const calls = [];
  const userDb = {
    collection: () => ({ doc: () => ({ get: async () => ({
      exists: state !== undefined,
      get: () => state
    }) }) })
  };
  return {
    calls,
    worker: createWorker({ userDb, deleteAccount: async (...args) => { calls.push(args); } })
  };
}

test("resumes only a requested deletion after a Firestore-created event", async () => {
  const f = fixture("in_progress");
  const event = {
    type: "google.cloud.firestore.document.v1.created",
    database: "(default)",
    document: "account_deletions/caller"
  };
  await f.worker(event);
  assert.deepEqual(f.calls, [["caller", { resumeOnly: true }]]);
  await assert.rejects(f.worker({ ...event, document: "users/caller" }));
  await assert.rejects(f.worker({ ...event, database: "another-database" }));
});

test("ignores completed or expired markers", async () => {
  for (const state of ["complete", undefined]) {
    const f = fixture(state);
    await f.worker({
      type: "google.cloud.firestore.document.v1.created",
      database: "(default)",
      document: "account_deletions/caller"
    });
    assert.deepEqual(f.calls, []);
  }
});
