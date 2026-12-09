# Klyro Android Firebase integration notes

## Shared Firebase project

The Android application and the existing HTML/WebView application use the same Firebase project:

- Project ID: `mytube-64f4b`
- Android application ID: `com.alonenitin.mytube`
- Android Firebase app ID: `1:847617014950:android:f9b63059c44fef4df50867`
- Android configuration: `app/google-services.json`

Do not create a second Firebase project or replace the existing web app registration.

## Current Android setup

The Android Gradle project applies Google Services plugin `4.4.2` and Firebase BoM `33.7.0`, with Firebase Authentication and Cloud Firestore Android SDK dependencies. The bundled HTML client remains the active UI and continues to use Firebase Web SDK `10.12.2`.

## Existing web authentication behavior

The bundled HTML app currently uses Firebase Web Auth for:
- Google sign-in through `GoogleAuthProvider` and `signInWithRedirect`, with `getRedirectResult` handling.
- Phone OTP through `RecaptchaVerifier`, `signInWithPhoneNumber`, and confirmation of the six-digit code.
- Auth state through `onAuthStateChanged`.

The existing web app also has email/password sign-up and sign-in. Do not remove or silently replace these paths during the native migration.

## Native migration requirements

1. Confirm Android package registration and the matching `google-services.json`.
2. For native Google sign-in, register the Android signing certificate SHA-1/SHA-256 fingerprints in Firebase and verify that Firebase has generated the matching Android OAuth client. The current JSON includes a web OAuth client; do not assume that alone completes native Google sign-in.
3. Implement native phone verification with Firebase Phone Auth and test SMS/Play Integrity or reCAPTCHA fallback on real devices. Do not reuse the web `RecaptchaVerifier` object in native code.
4. Preserve one Firebase Auth identity across web and native clients by using the same Firebase project and provider accounts.
5. Before migrating Firestore reads/writes, map each screen's current collection paths, document IDs, security-rule expectations, and user profile migration behavior. Avoid broad reads of private user documents.
6. Do not loosen or deploy Firestore rules as part of client integration. Validate against the emulator and current rules first.
7. Verify Android sign-in, sign-out, token refresh, Firestore reads/writes, and account recovery on device before calling the integration complete.

## Authentication session handoff decision

Using the same Firebase project gives Android and Web the same user directory, but it does **not** automatically share their in-memory Firebase Auth sessions. A native Firebase ID token is not a Firebase Web Auth credential that can simply be passed to the Web SDK to sign the WebView in.

Safe choices:
- **Keep WebView authentication as the source of truth** for the current hybrid app. The bundled web UI continues to sign in directly with Firebase Web Auth. Do not add a second native sign-in screen until the app is ready to use native auth independently.
- **Use a trusted custom-token exchange** for a future native-to-WebView handoff. A trusted backend must verify the native Firebase ID token and mint a Firebase custom token for the same UID using the Firebase Admin SDK. The WebView can then call Firebase Web Auth `signInWithCustomToken`. Admin SDK credentials must remain server-side; never embed a service-account key or signing secret in the APK, HTML, or JavaScript. This backend has not been deployed.
- **Complete a full native migration later**, moving authenticated UI and data access to Android Firebase SDKs as a coordinated migration while retaining the web client until feature parity is verified.

Do not send a raw native ID token to the page and label it a shared Web SDK session. Never trust a client-supplied UID when minting a custom token. Any bridge must restrict origin and main-frame access and avoid logging tokens.

## Native implementation checkpoint (9 December 2026)

Implemented in the Android source:
- Firebase startup initializes Auth and Firestore only after checking the configured project ID and Android Firebase app ID.
- A native authentication gateway supports Firebase credential sign-in with a Google ID token, phone OTP requests, SMS-code credential sign-in, current-user access, and sign-out.
- E.164 phone-number validation is isolated in a policy helper and covered by unit tests for valid international numbers and malformed inputs.
- Latest validation commits `6f23f623` and `72b66f5f` both passed GitHub Actions.

Not yet implemented or verified:
- The gateway is not connected to a native sign-in screen or the WebView's authentication state. The bundled website remains the active sign-in UI.
- No native Google ID-token acquisition flow is wired in. Android signing SHA-1/SHA-256 fingerprints and the matching Firebase OAuth configuration still need verification.
- Phone OTP delivery, automatic SMS retrieval, resend behavior, and sign-in on a physical device have not been tested.
- Native Firestore repository operations and profile synchronization are not implemented.
- No end-to-end device test has verified shared web/native sign-in and sign-out behavior.

## Current limitations

Adding the Android SDK dependencies and configuration does not itself make native authentication or Firestore operations active. The main activity currently hosts the bundled web app; native Firebase flows still need explicit UI and lifecycle integration. No production Firebase rules or Authentication provider settings are changed by this setup.

Do not report native authentication as complete until the UI is integrated and Google/phone flows are verified on a real Android device. Keep the existing web sign-in paths available throughout migration.
