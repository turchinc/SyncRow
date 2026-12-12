"use strict";

function createWorker({ userDb, deleteAccount }) {
  return async (event) => {
    const match = /^account_deletions\/([^/]+)$/.exec(event.document || "");
    if (
      event.type !== "google.cloud.firestore.document.v1.created" ||
      event.database !== "(default)" || !match
    ) {
      throw new Error("Invalid deletion event");
    }

    const uid = match[1];
    const marker = await userDb.collection("account_deletions").doc(uid).get();
    if (!marker.exists || marker.get("state") !== "in_progress") return;
    await deleteAccount(uid, { resumeOnly: true });
  };
}

module.exports = { createWorker };
