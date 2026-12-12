# Account deletion backend (unfinished)

This service is not deployed or connected to an app or website. Do not enable it
until the entire deletion flow, including recovery and local-data handling, is
implemented and verified.

Android has an unconnected request client, a no-backup receipt and profile-ID
journal, and a local cleanup helper. They do not expose a deletion button or
run cleanup automatically. Integration must recover a pending journal at
startup, stop all relevant sync and profile switching safely, handle
reauthentication and clean up affected local profiles before clearing the
journal. A `not_found` status does not establish that deletion succeeded.

The HTTP handler accepts a freshly authenticated Firebase identity and deletes
only that identity's records. An anonymous identity requires a fresh ID token;
Google sign-in requires recent authentication. The deletion process locks the
user's Firestore data and the separate Strava rate-limit record, recursively
deletes the user document and its subcollections, then deletes the Firebase
identity. It keeps temporary lock records to prevent old, still-valid ID tokens
from recreating data. An Eventarc worker is intended to retry an interrupted
deletion. Clients must generate a 32-byte cryptographically random receipt,
store it before requesting deletion, and use it to check status after the
Firebase identity is deleted. Only its hash and status are stored server-side.
Completed receipts are eligible for TTL deletion after seven days; completed
account and rate-limit locks are eligible after two hours. Firestore TTL
deletion is asynchronous and may occur later.

Before any deployment, all of the following must be verified:

- Deploy and verify `firestore.rules` and the lock-aware Strava backend **before**
  starting the deletion service. Old Strava backends do not honor its lock.
- Configure and verify Firestore TTL on `deleteAfter` for the
  `account_deletions` and `account_deletion_receipts` collection groups in
  the Firebase database and the
  `strava_auth_rate_limits` collection group in the separate rate-limit
  database. Normal rate-limit records have no TTL field. Incomplete deletions
  deliberately retain their locks; a worker must retry them.
- Configure a Firestore document-created Eventarc trigger for
  `account_deletions/{uid}` in the Firebase project's default database, with
  retries enabled. Confirm the trigger location, service-account permissions,
  cross-project database access, event format and actual retries in isolated
  test projects. Restrict worker invocation to the Eventarc identity.
- Event delivery retries are finite. Deploy `sweepDeletions` as a separate
  Pub/Sub CloudEvent function and schedule periodic messages with Cloud
  Scheduler so stranded `in_progress` markers are retried beyond that window.
  Restrict topic publishing and function invocation to their dedicated
  scheduler and Eventarc identities; enable delivery retries and alert on
  sweep failures and aging in-progress markers. The sweep scans all pending
  markers in document-ID order and reports failures after attempting each;
  size its timeout and monitor backlog so it can finish. Test delivery and
  recovery with disposable accounts in an isolated project.
- Supply `FIREBASE_PROJECT_ID`, `RATE_LIMIT_PROJECT_ID` and
  `RATE_LIMIT_DATABASE_ID`. Use a dedicated least-privilege service identity for
  the Firebase identity and both databases.
- Implement authenticated Android and independent web flows, with confirmation,
  clear failure/retry handling, and safe handling of shared local profiles and
  plans. Store and protect the receipt before starting deletion; the Firebase
  identity can no longer authenticate after it is deleted. Existing anonymous
  identities cannot be recovered in a browser after their device credentials are
  lost.
- Protect the public receipt-status endpoint against abusive request volume
  without logging the receipt or authorization headers, including in proxy,
  request and error logs.
- Verify runtime request and worker execution bounds and concurrency against
  the two-hour lock retention: a stale in-flight operation must not outlive
  the locks or delete data for a subsequently recreated identity.
- Verify provider retention, backups, logs, historical analytics, and the final
  privacy wording. Deletion of live app records does not establish deletion of
  provider backups or Strava activities.

Unit tests: `npm test` in this directory. The Firestore integration tests require
an isolated local emulator and the repository's `firebase.deletion-test.json`;
they are skipped by the ordinary unit-test command when no emulator is running.
