"use strict";

const { http } = require("@google-cloud/functions-framework");
const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getAppCheck } = require("firebase-admin/app-check");
const { getFirestore } = require("firebase-admin/firestore");
const { createHash } = require("node:crypto");
const { createHandler, createIdentityVerifier } = require("./handler");

const {
  FIREBASE_PROJECT_ID, FIREBASE_APP_ID, RATE_LIMIT_PROJECT_ID, RATE_LIMIT_DATABASE_ID,
  STRAVA_CLIENT_ID, STRAVA_CLIENT_SECRET
} = process.env;
if (!FIREBASE_PROJECT_ID || !FIREBASE_APP_ID || !RATE_LIMIT_PROJECT_ID || !RATE_LIMIT_DATABASE_ID ||
    !STRAVA_CLIENT_ID || !STRAVA_CLIENT_SECRET) {
  throw new Error("Missing required backend configuration");
}

const app = initializeApp({ projectId: FIREBASE_PROJECT_ID });
const auth = getAuth(app);
const appCheck = getAppCheck(app);
const rateLimitApp = initializeApp({ projectId: RATE_LIMIT_PROJECT_ID }, "rate-limits");
const db = getFirestore(rateLimitApp, RATE_LIMIT_DATABASE_ID);
const rateLimits = db.collection("strava_auth_rate_limits");

const verifyIdentity = createIdentityVerifier({ auth, appCheck, expectedAppId: FIREBASE_APP_ID });

async function limit(uid) {
  const hour = Math.floor(Date.now() / 3600000);
  const userHash = createHash("sha256").update(uid).digest("hex");
  const user = rateLimits.doc(`user_${userHash}`);
  const global = rateLimits.doc("global");
  return db.runTransaction(async (tx) => {
    const [userSnapshot, globalSnapshot] = await Promise.all([tx.get(user), tx.get(global)]);
    const userCount = userSnapshot.get("hour") === hour ? userSnapshot.get("count") : 0;
    const globalCount = globalSnapshot.get("hour") === hour ? globalSnapshot.get("count") : 0;
    if (userCount >= 30 || globalCount >= 1000) return false;
    tx.set(user, { hour, count: userCount + 1 });
    tx.set(global, { hour, count: globalCount + 1 });
    return true;
  });
}

async function exchange(grantType, token) {
  const body = new URLSearchParams({
    client_id: STRAVA_CLIENT_ID,
    client_secret: STRAVA_CLIENT_SECRET,
    grant_type: grantType,
    [grantType === "authorization_code" ? "code" : "refresh_token"]: token
  });
  const response = await fetch("https://www.strava.com/oauth/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body,
    signal: AbortSignal.timeout(10000)
  });
  if (!response.ok) {
    const error = new Error("Token exchange failed");
    error.code = response.status === 400 || response.status === 401 ? "INVALID_TOKEN" : "UPSTREAM";
    throw error;
  }
  const result = await response.json();
  if (
    typeof result.access_token !== "string" ||
    typeof result.refresh_token !== "string" ||
    !Number.isSafeInteger(result.expires_at)
  ) {
    const error = new Error("Invalid upstream response");
    error.code = "UPSTREAM";
    throw error;
  }
  return {
    access_token: result.access_token,
    refresh_token: result.refresh_token,
    expires_at: result.expires_at
  };
}

http("stravaToken", createHandler({ verifyIdentity, limit, exchange }));
