"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const { createHash } = require("node:crypto");
const { createAccountDeleter } = require("./delete-account");
const receiptHash = "b".repeat(64);

function fixture() {
  const calls = [];
  const documents = new Map();
  let fail = null;
  const makeDb = (name) => ({
    collection: (collection) => ({
      doc: (id) => ({
        path: `${name}/${collection}/${id}`,
        set: async (value) => {
          const path = `${name}/${collection}/${id}`;
          calls.push(`set:${path}`);
          if (fail === path) throw new Error("unavailable");
          documents.set(path, value);
        },
        update: async (value) => {
          const path = `${name}/${collection}/${id}`;
          calls.push(`update:${path}`);
          if (!documents.has(path)) throw new Error("not found");
          documents.set(path, { ...documents.get(path), ...value });
        }
      })
    }),
    recursiveDelete: async (ref) => {
      calls.push(`recursive:${ref.path}`);
      if (fail === ref.path) throw new Error("unavailable");
    },
    runTransaction: async (run) => {
      const writes = [];
      const result = await run({
        get: async (ref) => ({
          exists: documents.has(ref.path),
          get: (field) => documents.get(ref.path)?.[field]
        }),
        create: (ref, value) => writes.push(() => {
          if (documents.has(ref.path)) throw new Error("already exists");
          return ref.set(value);
        }),
        set: (ref, value) => writes.push(() => ref.set(value)),
        update: (ref, value) => writes.push(() => ref.update(value))
      });
      for (const write of writes) await write();
      return result;
    }
  });
  const auth = {
    deleteUser: async (uid) => {
      calls.push(`auth:${uid}`);
      if (fail === "auth") throw new Error("unavailable");
      if (fail === "auth/user-not-found") {
        throw Object.assign(new Error("not found"), { code: fail });
      }
    }
  };
  return {
    calls,
    documents,
    setFailure: (value) => { fail = value; },
    deleteAccount: createAccountDeleter({
      userDb: makeDb("users"),
      rateDb: makeDb("rate"),
      auth,
      now: () => 1_800_000_000_000
    })
  };
}

test("locks both data stores before deleting only the authenticated account", async () => {
  const f = fixture();
  const hash = createHash("sha256").update("caller").digest("hex");
  await f.deleteAccount("caller", { receiptHash });
  assert.deepEqual(f.calls, [
    "set:users/account_deletions/caller",
    `set:users/account_deletion_receipts/${receiptHash}`,
    `set:rate/strava_auth_rate_limits/user_${hash}`,
    "recursive:users/users/caller",
    "auth:caller",
    `set:rate/strava_auth_rate_limits/user_${hash}`,
    "update:users/account_deletions/caller",
    `update:users/account_deletion_receipts/${receiptHash}`
  ]);
  assert.equal(f.documents.get("users/account_deletions/caller").state, "complete");
  assert.equal(f.documents.get(`rate/strava_auth_rate_limits/user_${hash}`).blocked, true);
  assert.equal(
    f.documents.get("users/account_deletions/caller").deleteAfter.getTime(),
    1_800_000_000_000 + 2 * 60 * 60 * 1000
  );
  assert.equal(
    f.documents.get(`users/account_deletion_receipts/${receiptHash}`).deleteAfter.getTime(),
    1_800_000_000_000 + 7 * 24 * 60 * 60 * 1000
  );
});

test("retry completes when the Firebase identity was already deleted", async () => {
  const f = fixture();
  f.setFailure("auth/user-not-found");
  await f.deleteAccount("caller", { receiptHash });
  assert.equal(f.documents.get("users/account_deletions/caller").state, "complete");
});

test("a delayed retry cannot recreate an expired deletion marker", async () => {
  const f = fixture();
  await f.deleteAccount("caller", { resumeOnly: true });
  assert.equal(f.calls.includes("auth:caller"), false);
  assert.equal(f.documents.has("users/account_deletions/caller"), false);
});

test("a delayed retry does not restart a completed deletion", async () => {
  const f = fixture();
  await f.deleteAccount("caller", { receiptHash });
  const priorCalls = f.calls.length;
  await f.deleteAccount("caller", { resumeOnly: true });
  assert.equal(f.calls.length, priorCalls);
});

test("a concurrent retry preserves an existing rate-lock expiry", async () => {
  const f = fixture();
  const hash = createHash("sha256").update("caller").digest("hex");
  const ratePath = `rate/strava_auth_rate_limits/user_${hash}`;
  const expiry = new Date(1_800_000_100_000);
  f.documents.set("users/account_deletions/caller", { state: "in_progress", receiptHash });
  f.documents.set(ratePath, { blocked: true, deleteAfter: expiry });
  f.setFailure("users/users/caller");
  await assert.rejects(f.deleteAccount("caller", { resumeOnly: true }));
  assert.deepEqual(f.documents.get(ratePath), { blocked: true, deleteAfter: expiry });
});

test("a partial failure leaves a lock and can be retried without deleting the identity early", async () => {
  const f = fixture();
  f.setFailure("users/users/caller");
  await assert.rejects(f.deleteAccount("caller", { receiptHash }));
  assert.equal(f.documents.get("users/account_deletions/caller").state, "in_progress");
  assert.equal(f.calls.includes("auth:caller"), false);
  f.setFailure(null);
  await f.deleteAccount("caller", { receiptHash });
  assert.equal(f.documents.get("users/account_deletions/caller").state, "complete");
});
