"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const { createAccountDeleter } = require("./delete-account");
const { createHandler } = require("./handler");
const { createIdentityVerifier } = require("./verify-identity");
const { createStatusReader } = require("./receipt");

const firestoreHost = process.env.FIRESTORE_EMULATOR_HOST;
const authHost = process.env.FIREBASE_AUTH_EMULATOR_HOST;

test("a real anonymous emulator identity can delete its own account",
  { skip: !firestoreHost || !authHost }, async () => {
    assert.match(firestoreHost, /^127\.0\.0\.1:\d+$/);
    assert.match(authHost, /^127\.0\.0\.1:\d+$/);
    const { initializeApp, deleteApp } = require("firebase-admin/app");
    const { getAuth } = require("firebase-admin/auth");
    const { getFirestore } = require("firebase-admin/firestore");
    const app = initializeApp({ projectId: "demo-syncrow-deletion" }, "auth-integration");

    try {
      const signup = await fetch(
        `http://${authHost}/identitytoolkit.googleapis.com/v1/accounts:signUp?key=demo`,
        { method: "POST", headers: { "Content-Type": "application/json" }, body: "{}" }
      );
      assert.equal(signup.status, 200);
      const { idToken, localId: uid } = await signup.json();
      const auth = getAuth(app);
      const userDb = getFirestore(app);
      const rateDb = getFirestore(app, "auth-rates");
      await userDb.collection("users").doc(uid).set({ name: "test" });
      await userDb.collection("users").doc(uid).collection("workouts").doc("one").set({ value: 1 });
      const deleteAccount = createAccountDeleter({ userDb, rateDb, auth });
      const handler = createHandler({
        verifyIdToken: createIdentityVerifier({ auth }),
        deleteAccount,
        getDeletionStatus: createStatusReader(userDb)
      });
      const receipt = "d".repeat(43);
      async function invoke(method = "POST") {
        const req = {
          method, body: { confirm: "delete", receipt },
          get: (name) => name === "authorization"
            ? (method === "GET" ? `Receipt ${receipt}` : `Bearer ${idToken}`) : undefined
        };
        const res = {
          set() { return this; },
          status(code) { this.code = code; return this; },
          json(body) { this.body = body; return this; }
        };
        await handler(req, res);
        return res;
      }

      const result = await invoke();
      assert.equal(result.code, 200);
      assert.equal((await userDb.collection("users").doc(uid).get()).exists, false);
      assert.equal((await userDb.collection("users").doc(uid).collection("workouts").get()).empty, true);
      await assert.rejects(auth.getUser(uid), { code: "auth/user-not-found" });
      const retry = await invoke();
      assert.equal(retry.code, 401);
      assert.deepEqual(retry.body, { error: "unauthorized" });
      const status = await invoke("GET");
      assert.equal(status.code, 200);
      assert.deepEqual(status.body, { status: "complete" });
    } finally {
      await deleteApp(app);
    }
  }
);
