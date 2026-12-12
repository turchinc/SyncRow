# Account deletion page (not operational)

`public/delete-account.html` is an unpublished integration draft. Its empty
configuration disables sign-in and deletion. It is not linked from the site.
The existing Pages workflow publishes all of `web/public` on pushes to `main`;
do not merge or publish this draft until the complete flow is ready.

Before enabling it:

- Complete the backend prerequisites in `backend/account-deletion/README.md`,
  including recovery, abuse protection, Firestore rules, TTLs and review of
  retention and privacy wording. Complete and verify the Android flow and
  local-data handling separately. An anonymous account cannot be recovered in
  a different browser or after its device credentials are lost.
- Register a Firebase **web** app in the same project as the Android accounts,
  enable Google sign-in, and authorize `syncrow.ing` in Firebase Authentication
  and the Google OAuth configuration. Add its public `apiKey`, `authDomain`,
  `projectId` and `appId` to `public/deletion-config.mjs`, and set `endpoint`
  to the deployed HTTPS deletion endpoint without a query string or fragment.
  The backend currently allows browser requests only from `https://syncrow.ing`.
  The page also deliberately refuses to run on other origins. The endpoint must
  be stable: a saved receipt is bound to the exact endpoint URL.
- Verify the exact production origin, Firebase configuration, OAuth popup and
  CORS, then test end-to-end in an isolated project with disposable Google
  identities, including interrupted requests, worker retries, status checks,
  wrong-account retries, and device-local data. Do not use real user data for
  verification. Publish and link the page only after these checks and the
  backend deployment prerequisites are complete.
- Treat authorization headers, ID tokens and receipts as secrets in all
  infrastructure and client logs. The receipt is saved in browser localStorage
  before POST and remains until confirmed completion. It is a bearer secret for
  status checks, accessible to scripts on the same origin; clearing site data
  or changing browsers loses it. Never place it in a URL. The page uses
  in-memory Firebase auth and the Web Locks API to avoid concurrent receipt
  replacement in multiple tabs; unsupported browsers cannot initiate deletion.

Run the dependency-free focused checks from the repository root:

```
node --test web/tests/deletion.test.mjs
```
