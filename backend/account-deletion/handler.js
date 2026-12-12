"use strict";

const { hashReceipt } = require("./receipt");

const MAX_TOKEN_AGE_SECONDS = 300;
const MAX_AUTH_AGE_SECONDS = 300;

function createHandler({ verifyIdToken, deleteAccount, getDeletionStatus, now = () => Date.now() }) {
  return async (req, res) => {
    res.set("Cache-Control", "no-store");
    const origin = req.get("origin");
    if (origin && origin !== "https://syncrow.ing") {
      return res.status(403).json({ error: "origin_not_allowed" });
    }
    if (origin) {
      res.set("Access-Control-Allow-Origin", origin);
      res.set("Vary", "Origin");
    }
    if (req.method === "OPTIONS") {
      res.set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
      res.set("Access-Control-Allow-Headers", "Authorization, Content-Type");
      return res.status(204).end();
    }
    if (req.method === "GET") {
      const authorization = req.get("authorization");
      const receiptHash = typeof authorization === "string" && authorization.startsWith("Receipt ")
        ? hashReceipt(authorization.slice(8)) : null;
      if (!receiptHash) return res.status(401).json({ error: "unauthorized" });
      try {
        const status = await getDeletionStatus(receiptHash);
        if (!status) return res.status(404).json({ error: "not_found" });
        return res.status(200).json({ status });
      } catch (error) {
        console.error("Deletion status unavailable", safeErrorCode(error));
        return res.status(503).json({ error: "status_unavailable" });
      }
    }
    if (req.method !== "POST") return res.status(405).json({ error: "method_not_allowed" });

    const body = req.body;
    const receiptHash = hashReceipt(body?.receipt);
    if (
      !body || typeof body !== "object" || Array.isArray(body) ||
      Object.keys(body).length !== 2 || body.confirm !== "delete" || !receiptHash
    ) {
      return res.status(400).json({ error: "invalid_request" });
    }

    const authorization = req.get("authorization");
    if (typeof authorization !== "string" || !authorization.startsWith("Bearer ")) {
      return res.status(401).json({ error: "unauthorized" });
    }

    let identity;
    try {
      identity = await verifyIdToken(authorization.slice(7));
    } catch (error) {
      const code = safeErrorCode(error);
      if ([
        "auth/argument-error", "auth/invalid-argument", "auth/invalid-id-token",
        "auth/id-token-expired", "auth/id-token-revoked", "auth/user-not-found",
        "auth/user-disabled"
      ].includes(code)) {
        return res.status(401).json({ error: "unauthorized" });
      }
      console.error("Deletion authentication unavailable", code);
      return res.status(503).json({ error: "authentication_unavailable" });
    }

    const time = Math.floor(now() / 1000);
    const provider = identity?.firebase?.sign_in_provider;
    if (
      typeof identity?.uid !== "string" || !identity.uid ||
      !Number.isInteger(identity.iat) || identity.iat > time ||
      time - identity.iat > MAX_TOKEN_AGE_SECONDS ||
      (provider !== "anonymous" && provider !== "google.com") ||
      (provider !== "anonymous" &&
        (!Number.isInteger(identity.auth_time) || identity.auth_time > time ||
          time - identity.auth_time > MAX_AUTH_AGE_SECONDS))
    ) {
      return res.status(401).json({ error: "reauthentication_required" });
    }

    try {
      await deleteAccount(identity.uid, { receiptHash });
      return res.status(200).json({ status: "deleted" });
    } catch (error) {
      if (error?.code === "RECEIPT_CONFLICT") {
        return res.status(409).json({ error: "deletion_in_progress" });
      }
      console.error("Account deletion failed", safeErrorCode(error));
      return res.status(503).json({ error: "deletion_incomplete" });
    }
  };
}

function safeErrorCode(error) {
  return typeof error?.code === "string" && /^[a-z-]+\/[a-z-]+$/.test(error.code)
    ? error.code : "UNKNOWN";
}

module.exports = { createHandler };
