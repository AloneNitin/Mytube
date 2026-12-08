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
