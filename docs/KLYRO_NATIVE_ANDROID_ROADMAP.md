# Klyro Native Android Roadmap

Last updated: 2026-12-09

## Implemented in the native Kotlin/Compose launcher

- Native launcher activity is the Android app entry point.
- Firestore-backed public creator feed with bounded creator/post reads.
- Feed and Reels filtering (Reels currently show records whose `type` is `short`).
- Native Firebase Phone OTP sign-in flow.
- Native Google Sign-In using Google Sign-In SDK ID token -> Firebase Auth credential.
- Text-only post composer writing the existing `videos` document schema.
- Profile view/editor backed by `public_profiles`; profile edits are mirrored to matching `users` documents.
- Native image/video picker, media preview, captions, and unsigned Cloudinary upload using the same cloud name and preset already used by the website; published media records use the existing `videos` schema.
- Native feed image rendering and tap-to-play video playback with Media3; video playback is user-initiated (no autoplay).
- Native likes update the existing Firestore `videos.likes` counter; same-device like state is stored locally. A rapid-tap guard prevents duplicate in-flight requests.
- Native comments read and create records using the existing `comments` schema and parent-post audience checks.
- Native creator profile preview supports public follow/unfollow and private-account follow requests; an incoming Requests screen supports accept/decline.
- Native creator profiles expose follower/following lists, with private-account list access limited to the owner or an approved follower.
- Native feed now includes followed creators and requests public plus followers-only posts using existing Firestore audience rules; CI passed for this commit.
- Native feed search filters loaded posts by creator name, title, and caption; search is local to the currently loaded feed (latest CI verification pending).
- Legacy full-featured website remains accessible through the More entry point.

## Verification status

- Native feed, auth, text composer, profile editor, media publishing, playback, likes, and comments changes have passed the Android GitHub Actions workflow through the comments commit.
- The rapid-like-tap guard is committed separately and its workflow is pending; verify that run before treating that latest change as build-verified.
- No physical-device test has been performed from this workflow. Google OAuth SHA fingerprints, phone OTP delivery, Cloudinary preset acceptance, media playback, and Firestore index/rule behavior still need device-side validation.

## Important integration boundaries

- Native Firebase Auth state is not automatically shared with the WebView's Firebase JavaScript Auth instance.
- The personalized following feed is build-verified but not yet device-tested; actual visibility depends on deployed Firestore rules and follow edges.
- Native media publishing currently supports image/video posts. Story creation, editing existing media posts, captions on upload, and native Reels authoring remain future work.
- Native follower/following lists currently read the existing public `follows` collection; the production rules still allow public reads of relationship edges. A future privacy-hardening migration is needed before changing that policy.
- Native messaging, calls, notifications, and creator monetization are not yet implemented in the native Compose experience.
- Native like state is currently device-local and can become inconsistent across devices; a secure per-user like record design and compatible rules/tests are still needed.
- Cloudinary uses the existing unsigned upload preset. No Cloudinary API secret is embedded in the app.
- No production Firebase rules, indexes, functions, or live data have been changed by this work.

## Android-first full-feature completion commitment

Android is the first and only platform in active delivery until the complete Android feature scope is implemented and verified. iPhone, Mac, and Windows remain deferred.

The Android release target is full Klyro feature parity, not only the current native core:
- Social feed, personalized following feed, search, saved posts, sharing, likes, comments, reposts, and notifications.
- Stories: capture/upload, viewing, expiry, audience controls, replies, reactions, and story insights where supported.
- Reels and video: creation, editing tools, camera, filters, trimming, audio/music selection where licensed, playback, and creator discovery.
- Profiles: editing, public/private accounts, follow requests, follower/following lists, blocking, and reporting.
- Messaging: one-to-one and group conversations, media, delivery/read state, and notification handling.
- Voice/video calls: signaling, TURN relay, call lifecycle, permissions, and a documented end-to-end encryption design before any strong-encryption claim.
- Safety and privacy: access-control rules, reporting, blocking, account controls, secure session handling, and data deletion flows.
- Creator/business features: ads, subscriptions, gifts, and monetization only with compliant billing, platform policies, and tested payment flows.
- Settings, language/localization, accessibility, performance, and visual polish.

## Fast-track delivery method

### Phase A — stabilize the native core
- Finish feed/search/refresh/pagination, auth, profile, follow graph, post creation, upload, playback, likes, and comments.
- Add upload progress/retry/cancel and reliable error states.
- Resolve native-to-WebView authentication continuity.
- Test OTP, Google OAuth, uploads, playback, and private-account visibility on a real Android device.

### Phase B — bring the existing website capabilities into Android
- Keep existing website modules accessible while native equivalents are built.
- Audit each existing Stories, chat, calls, notifications, and Reels flow against its Firestore schema and access rules before relying on it.
- Reuse compatible models and services; do not treat code presence as proof of feature readiness.

### Phase C — complete native Android parity
1. Stories and Reels creation and editing.
2. Notifications, saved posts, sharing, and synchronized per-user likes.
3. Direct and group messaging.
4. Calling, after signaling, TURN relay, and encryption design are implemented and verified.
5. Safety, moderation, creator subscriptions, gifts, and ads.
6. Localization, accessibility, performance, and full regression testing.

### Phase D — Android release gate
- All agreed Android features implemented; no placeholder or fake feature flows.
- Firestore security rules and backend behavior tested with emulator and real accounts.
- Real-device testing for authentication, media, permissions, privacy, messaging, and calls.
- Release signing, crash/error checks, and final install/update verification.
- Do not label Android complete until this gate passes.

## Speed and safety rules

- Batch related code changes into fewer coherent commits and CI runs.
- Reuse the existing Firebase project and website data model where safe.
- Keep the free-tier constraint; flag any feature that requires paid infrastructure before enabling it.
- Do not change production Firestore rules, deploy functions, run backfills, or modify live data without explicit approval.
- Do not claim end-to-end encrypted calls, payments, or production readiness until verified.
- Defer all other platform development until Android's release gate passes.

## Next native milestones

1. Finish CI verification for feed search; resolve any compiler/test failures before adding more screens.
2. Test Google sign-in and phone OTP on a real Android device after confirming Firebase app SHA-1/SHA-256 configuration.
3. Add upload progress, retry, and safe cancellation; validate Cloudinary uploads on a real device.
4. Verify native follow-request acceptance and follower/following lists on device; plan a privacy-safe relationship projection before tightening public `follows` reads. Do not enable projection reads until security rules explicitly support them.
5. Design secure per-user like state before replacing the current device-local liked-post cache.
6. Add Stories/Reels authoring, notifications, DMs, and calling only after their data models and access rules are reviewed.
7. Plan a trusted auth handoff or full native migration so the WebView and native screens do not appear signed out independently.
