# MyTube Android

Android APK packaging for the uploaded MyTube social-video app.

## Build
Push to `main` or run **MyTube Android Build** from GitHub Actions. Download the `MyTube-debug-apk` artifact from a successful run.

## Architecture and current scope
The first APK is a hybrid Android app: the existing HTML interface is bundled locally inside an Android WebView, while Android handles app lifecycle, file selection, camera/microphone permissions and external links. This preserves the existing Firebase/Cloudinary web flows while a fully native Jetpack Compose rewrite is developed in stages. It is not accurate to call the current UI a fully native rewrite yet.

## Production checklist
- Verify Firebase Authentication and Firestore security rules, including owner-only edits/deletes and admin authorization enforced server-side.
- Replace or secure the public unsigned Cloudinary upload preset and enforce upload size/type limits.
- Replace demo coin purchases with a real payment provider and server-verified receipts. The uploaded HTML currently labels coin purchase as demo mode.
- Follow [the rewards and creator-ledger backend contract](docs/KLYRO_REWARDS_BACKEND_CONTRACT.md) before enabling rewards, boosts, gifts, subscriptions, or payouts.
- Test uploads, video playback, stories, direct messages, WebRTC calls, notifications, downloads, account deletion and moderation on physical devices.
- Add privacy policy, report/block workflows, retention controls, and store-compliant data disclosures.
- Never place service-account credentials or private API secrets in the Android app.
