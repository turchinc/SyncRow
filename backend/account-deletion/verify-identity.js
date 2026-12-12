"use strict";

function createIdentityVerifier({ auth }) {
  return (token) => auth.verifyIdToken(token, true);
}

module.exports = { createIdentityVerifier };
