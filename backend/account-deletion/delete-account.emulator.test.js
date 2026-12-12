"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const { createHash } = require("node:crypto");
const { createAccountDeleter } = require("./delete-account");
const { createWorker } = require("./worker");
const { createSweep } = require("./sweep");

const host = process.env.FIRESTORE_EMULATOR_HOST;

test("deletes only the requested account and can resume after a partial failure",
  { skip: !host }, async () => {
    assert.match(host, /^127\.0\.0\.1:\d+$/);
    const { initializeApp, deleteApp } = require("firebase-admin/app");
    const { getFirestore } = require("firebase-admin/firestore");
    const app = initializeApp({ projectId: "demo-syncrow-deletion" }, "deletion-integration");
    const userDb = getFirestore(app);
    const rateDb = getFirestore(app, "rates");
    const uid = "integration-user";
    const receiptHash = "c".repeat(64);
    const hash = createHash("sha256").update(uid).digest("hex");
    const user = userDb.collection("users").doc(uid);
    const other = userDb.collection("users").doc("integration-other");
    const rate = rateDb.collection("strava_auth_rate_limits").doc(`user_${hash}`);
    const global = rateDb.collection("strava_auth_rate_limits").doc("global");

    try {
      await user.set({ name: "test" });
      await user.collection("workouts").doc("one").set({ value: 1 });
      await user.collection("training_plans").doc("one").set({ value: 1 });
      await other.set({ name: "unrelated" });
      await rate.set({ hour: 1, count: 7 });
      await global.set({ hour: 1, count: 3 });
      let attempts = 0;
      const deleteAccount = createAccountDeleter({
        userDb, rateDb,
        auth: { deleteUser: async () => {
          if (++attempts === 1) throw new Error("temporary failure");
        } }
      });

      await assert.rejects(deleteAccount(uid, { receiptHash }));
      assert.equal((await user.get()).exists, false);
      assert.equal((await user.collection("workouts").get()).empty, true);
      assert.equal((await user.collection("training_plans").get()).empty, true);
      assert.equal((await rate.get()).get("blocked"), true);
      assert.equal((await userDb.collection("account_deletions").doc(uid).get()).get("state"), "in_progress");

      const worker = createWorker({ userDb, deleteAccount });
      await worker({
        type: "google.cloud.firestore.document.v1.created",
        database: "(default)",
        document: `account_deletions/${uid}`
      });
      assert.equal((await userDb.collection("account_deletions").doc(uid).get()).get("state"), "complete");
      assert.equal((await userDb.collection("account_deletion_receipts").doc(receiptHash).get()).get("state"), "complete");
      assert.equal((await other.get()).get("name"), "unrelated");
      assert.equal((await global.get()).get("count"), 3);
    } finally {
      await deleteApp(app);
    }
  }
);

test("concurrent requests cannot replace another deletion receipt",
  { skip: !host }, async () => {
    assert.match(host, /^127\.0\.0\.1:\d+$/);
    const { initializeApp, deleteApp } = require("firebase-admin/app");
    const { getFirestore } = require("firebase-admin/firestore");
    const app = initializeApp({ projectId: "demo-syncrow-deletion" }, "deletion-race");
    const userDb = getFirestore(app);
    const rateDb = getFirestore(app, "rates");
    const uid = "concurrent-user";
    try {
      await userDb.collection("users").doc(uid).set({ name: "test" });
      const deleteAccount = createAccountDeleter({
        userDb, rateDb, auth: { deleteUser: async () => {} }
      });
      const receipts = ["e".repeat(64), "f".repeat(64)];
      const results = await Promise.allSettled(
        receipts.map((receiptHash) => deleteAccount(uid, { receiptHash }))
      );
      assert.equal(results.filter((result) => result.status === "fulfilled").length, 1);
      const failure = results.find((result) => result.status === "rejected");
      assert.equal(failure.reason.code, "RECEIPT_CONFLICT");
      const marker = await userDb.collection("account_deletions").doc(uid).get();
      const stored = await Promise.all(receipts.map((hash) =>
        userDb.collection("account_deletion_receipts").doc(hash).get()));
      assert.equal(stored.filter((snapshot) => snapshot.exists).length, 1);
      assert.equal(stored.find((snapshot) => snapshot.exists).id, marker.get("receiptHash"));
    } finally {
      await deleteApp(app);
    }
  }
);

test("scheduled sweep finds and completes an interrupted deletion",
  { skip: !host }, async () => {
    assert.match(host, /^127\.0\.0\.1:\d+$/);
    const { initializeApp, deleteApp } = require("firebase-admin/app");
    const { getFirestore } = require("firebase-admin/firestore");
    const app = initializeApp({ projectId: "demo-syncrow-deletion" }, "deletion-sweep");
    const userDb = getFirestore(app);
    const rateDb = getFirestore(app, "sweep-rates");
    const uid = "sweep-user";
    const receiptHash = "9".repeat(64);
    let attempts = 0;
    try {
      await userDb.collection("users").doc(uid).set({ name: "test" });
      const deleteAccount = createAccountDeleter({
        userDb, rateDb, auth: { deleteUser: async () => {
          if (++attempts === 1) throw new Error("temporary failure");
        } }
      });
      await assert.rejects(deleteAccount(uid, { receiptHash }));
      await createSweep({ userDb, deleteAccount })({
        type: "google.cloud.pubsub.topic.v1.messagePublished"
      });
      assert.equal((await userDb.collection("account_deletions").doc(uid).get()).get("state"), "complete");
      assert.equal((await userDb.collection("account_deletion_receipts").doc(receiptHash).get()).get("state"), "complete");
    } finally {
      await deleteApp(app);
    }
  }
);
