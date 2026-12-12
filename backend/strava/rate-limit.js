"use strict";

const { createHash } = require("node:crypto");

function createRateLimiter(db, now = () => Date.now()) {
  const rateLimits = db.collection("strava_auth_rate_limits");
  return async (uid) => {
    const hour = Math.floor(now() / 3600000);
    const userHash = createHash("sha256").update(uid).digest("hex");
    const user = rateLimits.doc(`user_${userHash}`);
    const global = rateLimits.doc("global");
    return db.runTransaction(async (tx) => {
      const [userSnapshot, globalSnapshot] = await Promise.all([tx.get(user), tx.get(global)]);
      if (userSnapshot.get("blocked") === true) return false;
      const userCount = userSnapshot.get("hour") === hour ? userSnapshot.get("count") : 0;
      const globalCount = globalSnapshot.get("hour") === hour ? globalSnapshot.get("count") : 0;
      if (userCount >= 30 || globalCount >= 1000) return false;
      tx.set(user, { hour, count: userCount + 1 });
      tx.set(global, { hour, count: globalCount + 1 });
      return true;
    });
  };
}

module.exports = { createRateLimiter };
