# Klyro Firebase App Check readiness audit

Audit date: 2026-12-08

## Current repository findings

- The Android Gradle module does not currently declare the Firebase App Check Android SDK.
- The bundled web application does not contain an App Check initialization or token-enforcement integration.
- `firebase.json` configures Firestore rules, Hosting, and the Firestore emulator only. It does not configure App Check or a Functions backend.
- The existing Firestore rules are an authorization layer; they do not replace App Check.
- No App Check provider has been registered or enforcement state verified from this repository.

This is a source-repository audit, not a read of the live Firebase console. It does not prove whether App Check was configured manually in the Firebase project.

## Safe rollout plan

1. Register the Android app in Firebase App Check and configure the Play Integrity provider. Add the matching Firebase App Check Android dependency using the Firebase BoM/version policy already adopted by the project, then initialize the provider before Firebase product calls.
2. Register the hosted web app in Firebase App Check and choose an appropriate supported web provider. Keep debug tokens limited to local development; never commit debug tokens or provider secrets.
3. Add token initialization to the web Firebase bootstrap and verify valid tokens are issued in development before enabling enforcement.
4. Monitor App Check metrics for Firestore and any other supported Firebase products used by Klyro. Identify legitimate clients that are not yet sending valid tokens.
5. Enable enforcement one Firebase product at a time only after metrics show expected traffic is attested. Keep Authentication, Firestore, Storage and other products' enforcement decisions separate.
6. Retest Android, hosted web, and any WebView flows. App Check does not replace Firestore Security Rules, user authentication, server-side authorization, or Cloudinary upload restrictions.

## Release blockers / questions

- Confirm the Firebase project and Android package registration match the app's actual Firebase configuration.
- Confirm the production Hosting domain(s) and register the web app/provider for those domains.
- Determine whether the Android WebView uses the hosted web origin or a bundled local origin in production; App Check web provider setup must match the real deployment and must be tested in that runtime.
- Check Firebase App Check metrics before enabling enforcement.
- Do not enable enforcement or deploy configuration from this audit. No live Firebase settings were changed.

## Completion criteria

- Android SDK dependency and provider initialization are committed and Android CI passes.
- Web provider initialization is committed and web CI passes.
- Both clients obtain valid App Check tokens in their real production-like runtime.
- Firebase console metrics show expected traffic; enforcement is enabled only after deliberate approval.
- Firestore emulator tests continue to pass, confirming App Check rollout has not been mistaken for authorization coverage.

## Exact integration blockers confirmed during follow-up inspection

The current web bootstrap in `app/src/main/assets/index.html` imports Firebase Web SDK 10.12.2 modules for App, Authentication, and Firestore, then calls `initializeApp(firebaseConfig)`, `getAuth(app)`, and `getFirestore(app)`. It does not import the Firebase App Check module or call `initializeAppCheck`.

The Android module currently uses application ID `com.alonenitin.mytube`. Its Gradle file applies only the Android application, Kotlin Android, and Kotlin Compose plugins. It has no Firebase BoM, Firebase App Check dependency, or Google Services Gradle plugin. The expected `app/google-services.json` file is absent from the repository.

Therefore, the Android client currently has no Firebase Android configuration file from which to initialize App Check, and adding only the Play Integrity dependency would not initialize Firebase or attest requests. The web client also has no reCAPTCHA site key/provider configuration. These values must be created or confirmed in the Firebase Console; they must not be guessed or committed as invented placeholders.

## Required inputs before implementation

- Confirm the Android app registration for package `com.alonenitin.mytube` and obtain its matching `google-services.json` through the Firebase Console.
- Confirm the Play Integrity App Check provider is registered for that Android app and the Play signing setup is correct.
- Register/confirm the Firebase web app and choose the supported web App Check provider; obtain its real site key and approved hosting domains.
- Confirm whether the production Android app loads the web UI from a hosted HTTPS origin or from the bundled WebView asset origin. The correct App Check provider and allowed domains depend on this runtime.
- Keep enforcement disabled until both real clients have been exercised and App Check metrics show valid traffic.

No App Check code, keys, Android Firebase configuration, or live Firebase settings were changed in this follow-up. This is intentional: a placeholder key or an unconfigured Android Firebase app would create a false sense of protection and could interrupt authentication or database access.
