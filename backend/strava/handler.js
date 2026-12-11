"use strict";

const TOKEN = /^[A-Za-z0-9._~-]{1,512}$/;
const MAX_BODY_BYTES = 2048;

function createIdentityVerifier({ auth, appCheck, expectedAppId }) {
  return async (authorization, appCheckToken) => {
    if (!authorization?.startsWith("Bearer ") || !appCheckToken) {
      console.warn("Authentication headers missing");
      throw new Error("Unauthorized");
    }
    const reportFailure = (kind) => (error) => {
      const code = typeof error.code === "string" && /^[a-z-]+\/[a-z-]+$/.test(error.code)
        ? error.code : "UNKNOWN";
      console.warn(`${kind} verification failed`, code);
      throw error;
    };
    const [identity, appClaims] = await Promise.all([
      auth.verifyIdToken(authorization.slice(7)).catch(reportFailure("Firebase ID token")),
      appCheck.verifyToken(appCheckToken, { consume: true }).catch(reportFailure("App Check"))
    ]);
    if (appClaims.alreadyConsumed) {
      console.warn("App Check token already consumed");
      throw new Error("Unauthorized");
    }
    if (appClaims.appId !== expectedAppId) {
      console.warn("App Check app ID mismatch");
      throw new Error("Unauthorized");
    }
    return identity.uid;
  };
}

function createHandler({ verifyIdentity, limit, exchange }) {
  return async (req, res) => {
    res.set("Cache-Control", "no-store");
    if (req.method !== "POST") return res.status(405).json({ error: "method_not_allowed" });
    if (Number(req.get("content-length") || 0) > MAX_BODY_BYTES) {
      return res.status(413).json({ error: "request_too_large" });
    }

    const body = req.body;
    if (!body || typeof body !== "object" || Array.isArray(body)) {
      return res.status(400).json({ error: "invalid_request" });
    }
    const { grantType, token } = body;
    if (
      Object.keys(body).length !== 2 ||
      !["authorization_code", "refresh_token"].includes(grantType) ||
      typeof token !== "string" ||
      !TOKEN.test(token)
    ) {
      return res.status(400).json({ error: "invalid_request" });
    }

    let uid;
    try {
      uid = await verifyIdentity(req.get("authorization"), req.get("x-firebase-appcheck"));
    } catch {
      return res.status(401).json({ error: "unauthorized" });
    }

    try {
      if (!(await limit(uid))) return res.status(429).json({ error: "rate_limited" });
      const result = await exchange(grantType, token);
      return res.status(200).json(result);
    } catch (error) {
      if (error.code === "INVALID_TOKEN") {
        return res.status(400).json({ error: "invalid_token" });
      }
      console.error("Strava token exchange unavailable", error.code || "UNKNOWN");
      return res.status(502).json({ error: "service_unavailable" });
    }
  };
}

module.exports = { createHandler, createIdentityVerifier };
