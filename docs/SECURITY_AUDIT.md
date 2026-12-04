# MyTube Security and Production Readiness Audit

Audit date: 2026-12-04
Repository: AloneNitin/Mytube
Scope: current Android WebView wrapper and bundled `app/src/main/assets/index.html`.

## Verified build

- GitHub Actions run #8 completed successfully for commit `0987c1f4abf8f18393a6d7df732cdbd62a794fee`.
- The workflow uploaded a `MyTube-debug-apk` artifact (about 2.53 MB). This verifies CI compilation and artifact upload only; it does not prove runtime behavior on a physical device or production readiness.

## Findings requiring attention

### 1. Firestore rules are not present in this repository

The repository tree currently has no `firestore.rules`, `firebase.json`, or Realtime Database rules file. The client uses Firestore collections including `users`, `videos`, `stories`, `follows`, `notifications`, `comments`, `messages`, and `calls`.

**Risk:** Without reviewing the live Firebase Security Rules, it is not possible to confirm that users can only modify their own records, that private messages/call signaling are private to participants, or that privileged operations are protected.

**Safe next step:** Export or provide the current Firestore Rules (not passwords or service-account keys). Do not deploy guessed rules: the app's data model and admin workflows must be mapped first to avoid locking out users or exposing data.

### 2. Admin status is read from a client-writable user document

The bundled JavaScript loads `isAdmin` from the matching `users` document and uses that client-side flag to show the Admin Panel. Hiding the button and checking `isAdmin` in JavaScript are not security boundaries.

**Risk:** If Firestore rules allow a user to edit their own `isAdmin` field, a user may grant themselves admin UI access. All admin reads and writes must be enforced by Firestore rules and/or trusted server functions using a server-controlled role (for example, custom claims).

### 3. Cloudinary uploads use an unsigned preset

The client contains Cloudinary cloud name `cfshiajg` and upload preset `Mytube_preset`; upload requests send the preset directly from the client for stories, profile images, videos, and message images.

**Risk:** An unsigned preset is public by design. Its allowed formats, size limits, transformations, folder restrictions, and quota exposure must be checked in the Cloudinary dashboard. Do not put an API secret in the app or repository.

**Safe next step:** Review the preset's restrictions. For stronger control, move to server-generated, short-lived signed upload parameters after a trusted backend endpoint is configured. This may require backend usage or paid quota; no paid service has been enabled.

### 4. Voice/video calls configure STUN only

The WebRTC configuration contains Google STUN servers but no TURN relay.

**Risk:** Calls may fail on restrictive NATs, carrier networks, or corporate firewalls. A TURN relay is needed for reliable worldwide connectivity; it can incur costs, so it has not been enabled.

### 5. Legacy authentication differs from the selected native-app plan

The current bundled web app uses Firebase email/password sign-up and sign-in. The selected native app direction is Phone OTP and Google sign-in. No native Firebase Android configuration or verified Google sign-in setup is present yet.

**Risk:** Do not claim the selected native authentication methods are implemented. Keep the existing login/data intact until migration and account linking are planned and tested.

### 6. AdMob integration is awaiting the owner's existing IDs/code

No AdMob SDK or verified AdMob App ID/ad-unit IDs were found in the Android project during this audit. Integration should use the owner's actual IDs, test ads during development, and frequency-capped placements between story/Reels items. Never fabricate ad impressions or use production ads for test clicks.

## What was deliberately not changed

- No Firebase rules were guessed or deployed.
- No Cloudinary secret or service-account credential was added.
- No paid TURN, hosting, Firebase, Cloudinary, or advertising service was activated.
- No existing user content or account data was migrated or deleted.
- The fake coin-purchase action remains disabled until secure payment verification exists.

## Current status

The Android project is still a WebView wrapper around the existing HTML app, not the planned fully native Kotlin/Compose app. A successful CI build is not equivalent to feature-complete, security-reviewed, or device-tested release software.
