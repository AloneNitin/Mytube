# Klyro security release checklist

This checklist tracks release-blocking work discovered while validating the current Firestore rules. Passing emulator tests means the current tested behavior is enforced; it does not mean every feature is production-private.

## Current known gaps

- [ ] Private-account posts: `videos` are currently readable without authentication. Move feed content to a visibility-aware schema and update feed queries before denying reads.
- [ ] Close Friends Stories: `stories` are currently readable without authentication. Move audience membership checks to trusted rules/data and update story loading before restricting reads.
- [ ] Public/private profiles: the app still reads `users` as a directory. Backfill `public_profiles/{uid}`, keep contact/account fields in `private_profiles/{uid}`, update profile reads/writes, then restrict legacy `users` access.
- [ ] Likes/views: clients can currently alter aggregate counters. Move likes to per-user records and counters to a trusted server operation; do not trust client-provided totals.
- [ ] Poll votes: votes are currently stored in the post document and client-writable. Move votes to one immutable vote record per user/post and derive totals from trusted data.
- [ ] Follow request acceptance: implement a trusted operation that verifies the recipient and updates follow state atomically.
- [ ] Admin access: provision Firebase Auth custom claims through a trusted admin process; do not rely on the client-editable `users.isAdmin` field.
- [ ] Validate the full message/call payload schema and enforce server-side rate limits/abuse controls.

## Safe migration order

1. Add new collections and dual-read support without weakening existing rules.
2. Backfill legacy records using an Admin SDK script or trusted Cloud Function. Never run a migration with client credentials.
3. Switch app writes to the new schema, then switch reads and verify query behavior.
4. Add emulator tests for owner, follower, non-follower, Close Friends, unrelated user, and unauthenticated access.
5. Only after the app and tests use the new schema, tighten Firestore rules and remove legacy access.
6. Verify Android build and emulator workflows, then test with two real accounts in a non-production Firebase project.
7. Promote to production only after privacy tests pass.

## Current release decision

The current rules and Android build workflows pass, but this checklist contains unresolved privacy and integrity gaps. Treat the current rules as a temporary development baseline only. Do not use real private content, sensitive personal data, or real payments until the relevant items are complete.
