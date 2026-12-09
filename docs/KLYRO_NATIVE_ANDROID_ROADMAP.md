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

## Fast-track completion plan

The shortest path to a usable Android release is a staged hybrid release, not a rewrite of every website feature at once.

### Phase A — Android core release gate
- Keep the native Compose launcher and finish feed/search, auth, profile, follow graph, post creation, upload, playback, likes, and comments.
- Add pull-to-refresh/pagination and upload progress/retry/cancel.
- Resolve native-to-WebView authentication continuity so users do not appear signed out when opening More.
- Complete real-device checks for OTP, Google OAuth, upload, media playback, and private-account visibility.
- Fix every CI failure and produce a signed release build only after the release gate passes.

### Phase B — Reuse existing website capabilities
- Keep the current website experience available inside the Android app for Stories, messaging, calls, notifications, and creator features while their native implementations are unfinished.
- The existing HTML asset contains code paths for Stories, chat/messaging, calls, notifications, and Reels; code presence is not proof of production readiness, so validate each module before presenting it as complete.
- Do not duplicate these modules in Compose until their website flows, Firestore schemas, and access rules have been audited.

### Phase C — Native parity in priority order
1. Stories creation/viewing and Reels authoring.
2. Notifications and synchronized per-user likes.
3. Direct messaging.
4. Calling only after signaling, TURN relay, permissions, and end-to-end security design are verified.
5. Creator subscriptions, gifts, and ads after policy, billing, and test configuration are ready.

### Phase D — Other platforms
- Start iPhone after Android's core release is stable.
- Mac and Windows are later targets; no native implementation is claimed for them yet.

### Speed rules
- Batch related code changes into one commit/CI run instead of triggering a full Android workflow for every tiny edit.
- Reuse the existing Firebase project and website data model; avoid migrations unless required for security.
- Do not change production Firestore rules, deploy functions, run backfills, or modify live data as a shortcut.
- Keep a single prioritized release gate; defer non-blocking polish until the app is installable, secure, and testable.

## Next native milestones

1. Finish CI verification for feed search; resolve any compiler/test failures before adding more screens.
2. Test Google sign-in and phone OTP on a real Android device after confirming Firebase app SHA-1/SHA-256 configuration.
3. Add upload progress, retry, and safe cancellation; validate Cloudinary uploads on a real device.
4. Verify native follow-request acceptance and follower/following lists on device; plan a privacy-safe relationship projection before tightening public `follows` reads. Do not enable projection reads until security rules explicitly support them.
5. Design secure per-user like state before replacing the current device-local liked-post cache.
6. Add Stories/Reels authoring, notifications, DMs, and calling only after their data models and access rules are reviewed.
7. Plan a trusted auth handoff or full native migration so the WebView and native screens do not appear signed out independently.
