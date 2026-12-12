# Play Data safety notes (v0.9.7 and later)

Draft notes for the Play Console declarations; the app is not published on Google Play yet.

## Analytics (opt-in)
- Firebase Analytics is compiled in but **disabled by default** (manifest `firebase_analytics_collection_enabled=false`, advertising ID, SSAID and ad personalization off).
- Collection starts only after the user agrees (first-run prompt or About toggle). Turning it off disables collection and resets analytics data.
- Custom event `device_selected`: `device_type` (rower/hrm), `model` (Bluetooth device name, never the address, serial-like tokens removed), `app_version`. No user ID is set.
- Country, phone model and OS come from Firebase's standard reports.

## Data safety form
- **Device or other IDs** (app instance ID): collected only with opt-in; purpose Analytics; not shared; optional.
- **App activity / app info and performance** (device model names, app version): collected only with opt-in; purpose Analytics; optional.
- **Approximate location**: country only, derived by Google from standard reports (opt-in).
- No advertising SDKs, no data sold.
- Account data (Google sign-in) and workouts for cloud sync: see privacy policy; users can delete the cloud account in-app or at https://syncrow.ing/delete-account.html.
- Security: data encrypted in transit; deletion available in-app and on the web.
