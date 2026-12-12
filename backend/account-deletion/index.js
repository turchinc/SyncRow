"use strict";

const { http, cloudEvent } = require("@google-cloud/functions-framework");
const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore } = require("firebase-admin/firestore");
const { createAccountDeleter } = require("./delete-account");
const { createHandler } = require("./handler");
const { createIdentityVerifier } = require("./verify-identity");
const { createWorker } = require("./worker");
const { createSweep } = require("./sweep");
const { createStatusReader } = require("./receipt");

const { FIREBASE_PROJECT_ID, RATE_LIMIT_PROJECT_ID, RATE_LIMIT_DATABASE_ID } = process.env;
if (!FIREBASE_PROJECT_ID || !RATE_LIMIT_PROJECT_ID || !RATE_LIMIT_DATABASE_ID) {
  throw new Error("Missing required account deletion configuration");
}

const app = initializeApp({ projectId: FIREBASE_PROJECT_ID });
const userDb = getFirestore(app);
const auth = getAuth(app);
const rateApp = initializeApp({ projectId: RATE_LIMIT_PROJECT_ID }, "rate-limits");
const rateDb = getFirestore(rateApp, RATE_LIMIT_DATABASE_ID);
const deleteAccount = createAccountDeleter({ userDb, rateDb, auth });
const verifyIdToken = createIdentityVerifier({ auth });

http("deleteAccount", createHandler({
  verifyIdToken, deleteAccount, getDeletionStatus: createStatusReader(userDb)
}));
cloudEvent("processDeletion", createWorker({ userDb, deleteAccount }));
cloudEvent("sweepDeletions", createSweep({ userDb, deleteAccount }));
