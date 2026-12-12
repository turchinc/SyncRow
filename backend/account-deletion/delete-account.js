"use strict";

const { createHash } = require("node:crypto");

const LOCK_RETENTION_MS = 2 * 60 * 60 * 1000;
const RECEIPT_RETENTION_MS = 7 * 24 * 60 * 60 * 1000;

function createAccountDeleter({ userDb, rateDb, auth, now = () => Date.now() }) {
  return async (uid, { resumeOnly = false, receiptHash } = {}) => {
    const userRef = userDb.collection("users").doc(uid);
    const marker = userDb.collection("account_deletions").doc(uid);
    const userHash = createHash("sha256").update(uid).digest("hex");
    const rateRef = rateDb.collection("strava_auth_rate_limits").doc(`user_${userHash}`);

    const activeReceipt = await userDb.runTransaction(async (tx) => {
      const snapshot = await tx.get(marker);
      if (resumeOnly) {
        if (!snapshot.exists || snapshot.get("state") !== "in_progress") return null;
        const existingHash = snapshot.get("receiptHash");
        if (typeof existingHash !== "string" || !/^[a-f0-9]{64}$/.test(existingHash)) {
          throw new Error("Invalid deletion receipt");
        }
        tx.update(marker, { state: "in_progress" });
        return existingHash;
      }
      if (typeof receiptHash !== "string" || !/^[a-f0-9]{64}$/.test(receiptHash)) {
        throw new Error("Invalid deletion receipt");
      }
      if (snapshot.exists) {
        if (snapshot.get("receiptHash") !== receiptHash) {
          throw Object.assign(new Error("Deletion already requested"), { code: "RECEIPT_CONFLICT" });
        }
        if (snapshot.get("state") === "complete") return null;
        if (snapshot.get("state") !== "in_progress") throw new Error("Invalid deletion state");
        return receiptHash;
      }
      const receipt = userDb.collection("account_deletion_receipts").doc(receiptHash);
      tx.create(marker, { state: "in_progress", receiptHash });
      tx.create(receipt, { state: "in_progress" });
      return receiptHash;
    });
    if (!activeReceipt) return;
    await rateDb.runTransaction(async (tx) => {
      const snapshot = await tx.get(rateRef);
      const deleteAfter = snapshot.get("deleteAfter");
      tx.set(rateRef, deleteAfter ? { blocked: true, deleteAfter } : { blocked: true });
    });
    await userDb.recursiveDelete(userRef);
    try {
      await auth.deleteUser(uid);
    } catch (error) {
      if (error.code !== "auth/user-not-found") throw error;
    }

    const deleteAfter = new Date(now() + LOCK_RETENTION_MS);
    const receiptDeleteAfter = new Date(now() + RECEIPT_RETENTION_MS);
    await rateRef.set({ blocked: true, deleteAfter });
    const receipt = userDb.collection("account_deletion_receipts").doc(activeReceipt);
    await userDb.runTransaction(async (tx) => {
      tx.update(marker, { state: "complete", deleteAfter });
      tx.update(receipt, { state: "complete", deleteAfter: receiptDeleteAfter });
    });
  };
}

module.exports = { createAccountDeleter };
