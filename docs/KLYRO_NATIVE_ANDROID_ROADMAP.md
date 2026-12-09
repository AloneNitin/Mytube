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
- Native image/video picker and unsigned Cloudinary upload using the same cloud name and preset already used by the website; published media records use the existing `videos` schema.
- Legacy full-featured website remains accessible through the More entry point.

## Verification status

- The native feed, auth and text composer commits passed the Android GitHub Actions workflow.
- Profile editor and Cloudinary media upload commits are in GitHub Actions verification; do not treat them as build-verified until the latest workflow is green.
- No physical-device test has been performed from this workflow. Google OAuth SHA fingerprints, phone OTP delivery, Cloudinary preset acceptance, media playback, and Firestore index/rule behavior still need device-side validation.

## Important integration boundaries

- Native Firebase Auth state is not automatically shared with the WebView's Firebase JavaScript Auth instance.
- The feed is a public creator feed plus the signed-in user's own posts; it is not yet a personalized following feed and does not yet include follower-only posts from followed accounts.
- Native media publishing currently supports image/video posts. Story creation, editing existing media posts, captions on upload, and native Reels authoring remain future work.
- Likes, comments, follow actions, messaging, calls, notifications, and creator monetization are not yet implemented in the native Compose experience.
- Cloudinary uses the existing unsigned upload preset. No Cloudinary API secret is embedded in the app.
- No production Firebase rules, indexes, functions, or live data have been changed by this work.

## Next native milestones

1. Verify the latest Android build and resolve any compiler/test failures.
2. Test Google sign-in and phone OTP on a real Android device after confirming Firebase app SHA-1/SHA-256 configuration.
3. Add image/video preview, captions, upload progress, retry, and safe cancellation.
4. Build a personalized feed with follow graph and audience rules, aligned with the existing Firestore security rules.
5. Add likes/comments and then Stories/Reels creation.
6. Plan a trusted auth handoff or full native migration so the WebView and native screens do not appear signed out independently.
