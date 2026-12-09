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

## Current limitations

Adding the Android SDK dependencies and configuration does not itself make native authentication or Firestore operations active. The main activity currently hosts the bundled web app; native Firebase flows still need explicit UI and lifecycle integration. No production Firebase rules or Authentication provider settings are changed by this setup.
