"use strict";

const PAGE_SIZE = 100;

function createSweep({ userDb, deleteAccount }) {
  return async (event) => {
    if (event.type !== "google.cloud.pubsub.topic.v1.messagePublished") {
      throw new Error("Invalid deletion sweep event");
    }

    let last;
    let failed = false;
    do {
      let query = userDb.collection("account_deletions")
        .where("state", "==", "in_progress").orderBy("__name__").limit(PAGE_SIZE);
      if (last) query = query.startAfter(last);
      const page = await query.get();
      for (const marker of page.docs) {
        try {
          await deleteAccount(marker.id, { resumeOnly: true });
        } catch {
          failed = true;
          console.error("Deletion sweep could not resume a request");
        }
      }
      last = page.size === PAGE_SIZE ? page.docs[page.docs.length - 1] : null;
    } while (last);
    if (failed) throw new Error("Deletion sweep incomplete");
  };
}

module.exports = { createSweep };
