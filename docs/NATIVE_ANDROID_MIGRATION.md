# MyTube Native Android Migration

## Product decisions
- Android first; iPhone (SwiftUI) later.
- Worldwide audience from launch.
- Start with free tiers and require approval before enabling paid services.
- Reuse the existing Firebase project and Cloudinary account.
- Authentication: phone OTP and Google only.
- Monetization target: advertising, creator subscriptions, and gifts.
- Privacy target: private calls with strong encryption.
- Localization target: major world languages, delivered in stages.
- Product name remains MyTube until a later naming decision.

## Current verified baseline
- The current Android launcher is a WebView wrapper around the bundled `app/src/main/assets/index.html`.
- The existing HTML application uses Firebase web SDK and Cloudinary upload configuration.
- This is not yet a native Jetpack Compose implementation.
- Existing user content and Firebase data must not be deleted or migrated destructively.
- Coin purchase in the current HTML is explicitly demo behavior and must not be treated as a real payment.
- The current WebRTC ICE configuration lists STUN servers only; production calling needs TURN relay capacity and a reviewed privacy design.

## Architecture recommendation
- Android client: Kotlin + Jetpack Compose.
- Identity and application data: retain Firebase Authentication and Firestore initially.
- Server-side privileged operations: Firebase Cloud Functions (or equivalent trusted backend), never secrets or admin authority in the mobile client.
- Media: retain Cloudinary initially; use signed, constrained uploads for production and validate type, size, ownership and moderation server-side.
- Calls: WebRTC with TURN; evaluate a managed SFU only when usage and budget justify it.
- iOS later: SwiftUI using the same backend contracts.

## Delivery gates
1. Repair and verify Android CI build. Do not call an APK ready until the workflow passes and the artifact exists.
2. Inventory existing Firebase collections, auth providers, Cloudinary presets, and all feature flows. Back up before any schema change.
3. Create native app foundation and navigation without fake content or success states.
4. Implement and verify phone OTP and Google sign-in against the existing Firebase project.
5. Implement real feed, profile, follow, post/video upload, engagement, messaging and notifications against existing data.
6. Implement private calls with documented encryption boundaries, TURN, permission handling and device testing.
7. Integrate monetization only after choosing a supported provider, server-side receipt verification, country availability, legal requirements and explicit owner approval.
8. Add localization, moderation, reporting/blocking, privacy disclosures, account deletion and production monitoring.
9. Run automated checks and real-device acceptance tests before each release.

## Non-negotiable engineering rules
- No fake users, sample feed items presented as real, mock payment success, or fake call success.
- Features that need missing credentials or paid infrastructure must show a clear unavailable/setup state.
- Never put service-account credentials, private signing keys, payment secrets or Cloudinary API secrets in the APK or public repository.
- Keep existing web app available during migration until native feature parity and data safety are verified.
- Clearly distinguish CI build success from real-device functional testing.
