"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const { createIdentityVerifier } = require("./verify-identity");

function verifier(error) {
  const identity = { uid: "caller" };
  const auth = {
    verifyIdToken: async (token, checkRevoked) => {
      assert.equal(token, "signed-token");
      assert.equal(checkRevoked, true);
      if (error) throw Object.assign(new Error("rejected"), { code: error });
      return identity;
    }
  };
  return createIdentityVerifier({ auth });
}

test("accepts an unrevoked verified Firebase identity", async () => {
  assert.deepEqual(await verifier()("signed-token"), { uid: "caller" });
});

test("does not bypass other revocation or verification errors", async () => {
  await assert.rejects(verifier("auth/user-not-found")("signed-token"));
  await assert.rejects(verifier("auth/id-token-revoked")("signed-token"));
  await assert.rejects(verifier("auth/user-disabled")("signed-token"));
});
