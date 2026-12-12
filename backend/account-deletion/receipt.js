"use strict";

const { createHash } = require("node:crypto");

function hashReceipt(receipt) {
  if (typeof receipt !== "string" || !/^[A-Za-z0-9_-]{43}$/.test(receipt)) return null;
  return createHash("sha256").update(receipt).digest("hex");
}

function createStatusReader(userDb) {
  return async (receiptHash) => {
    const snapshot = await userDb.collection("account_deletion_receipts").doc(receiptHash).get();
    if (!snapshot.exists) return null;
    const state = snapshot.get("state");
    if (state !== "in_progress" && state !== "complete") {
      throw new Error("Invalid deletion status");
    }
    return state;
  };
}

module.exports = { hashReceipt, createStatusReader };
