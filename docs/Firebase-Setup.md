# Firebase & Firestore Configuration

## Data Residency

SyncRow stores all cloud data in **European regions** to comply with GDPR and data protection regulations.

### Setting up Firebase Project

When creating your Firebase project:

1. Go to [Firebase Console](https://console.firebase.google.com/)
2. Create a new project
3. **IMPORTANT**: When configuring Cloud Firestore, select a European region:
   - Recommended: `europe-west3` (Frankfurt)
   - Alternatives: `europe-west1` (Belgium), `europe-west2` (London)
4. Download `google-services.json` and place it in `app/` directory

### Security Rules

The production `firestore.rules` (deployed to `syncrowing-7d92f`) are deliberately narrow:

- A signed-in user can **read** and **delete** only their own `users/{uid}` document and its `workouts` and `training_plans` subcollections (`request.auth.uid == uid`).
- Owners can create and update only their own `users/{uid}/**` docs, validated for field names, types and sizes (see `firestore.rules`); cloud backup is active. Rollback ruleset: `7476c25b-5f9f-4369-a439-5fea9f377da4`.
- Everything else is denied.

Deploy with the Firebase CLI (`firebase deploy --only firestore:rules`) or the firebaserules REST API. Test rule changes in the Firestore emulator first and keep the previous ruleset ID for rollback.

### Data Structure

All Firestore documents include a `syncVersion` field for schema versioning:

- **Users**: Profile data (name, weight, height, preferences)
- **Workouts**: Rowing sessions with splits
- **Training Plans**: Custom workout plans with blocks and segments

The app uses safe parsing with default values when restoring data to handle older schema versions gracefully.

## Per-profile identity

Each profile has its own Firebase identity (its own Google account). The app refuses to sync, restore or write a profile under another profile's login; enabling Cloud sync on a profile without its own account opens the Google chooser. Restore always runs before any upload. Profiles that used to share one login see the chooser once and should pick a different Google account each; no data is moved.

## Account deletion (free Spark plan, no backend)

- **In the app**: profile editor, "Delete cloud account". The user re-authenticates with Google, then the app deletes `workouts`, `training_plans` and the `users/{uid}` document, then the Firebase Auth user. Local data is kept.
- **On the web**: https://syncrow.ing/delete-account.html (Firebase JS SDK, Google sign-in, same order). Sources are in `web/public/`; deploy via Firebase Hosting (`firebase.json`).
- Documents are deleted before the Auth user, so a failed run is simply retried while the user still exists.
- Authorized domains must include `syncrowing-7d92f.web.app`; the Google sign-in provider must be enabled.
- Cloud Functions, Eventarc, Scheduler or a second database are not used and are not needed.

## Anonymous vs Google Auth

- **Anonymous Auth**: Device-only backup (data tied to app installation)
- **Google Sign-In**: Cross-device sync (same data across multiple devices)

An anonymous user can link a new Google account while the original installation is still
signed in; Firebase keeps the same UID. If the Google account is already linked to a different
Firebase user, the app switches to that account instead. Keep the original installation and
its local data until the Google account's data has been checked.

Uninstalling usually removes anonymous credentials. Reinstalling can therefore create a new UID,
which cannot read the old UID's backup under the Firestore rules. Android backup may preserve
some app data in certain circumstances, but it is not guaranteed. If the old installation or
another device still has the original signed-in identity, preserve it and link the Google account
before uninstalling. A previously linked Google account can be restored by signing in with that
same account and enabling cloud sync. An administrator may be able to inspect existing Firestore
documents or backups for a lost UID, but the existence, ownership, and completeness of a backup
must be verified before attempting a recovery; a new anonymous UID cannot access it directly.

SyncRow checks the server for the profile, workouts, and plans before uploading. A failed
cloud check prevents that sync attempt from uploading local data. Cloud sync is not a complete
device backup: for example, workout metric points and Strava credentials are not included.
Plans with the same name are kept separately rather than merged; switching accounts can also
preserve conflicting local and cloud versions as separate plans.

## Recovery regression tests

`CloudSyncManagerTest` runs only when the instrumentation argument `firebaseEmulators=true` is
provided. Run it on a disposable Android emulator with the Firebase Auth emulator on host port
19099 and Firestore emulator on host port 18080, using an isolated `demo-syncrow` project and
test-only Firebase configuration. The tests exercise restoration of an existing UID and ensure a
failed server check does not upload the local profile; they do not exercise Google Sign-In.
