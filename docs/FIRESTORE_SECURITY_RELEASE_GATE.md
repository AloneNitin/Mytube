# Klyro Firestore Security Release Gate

Last reviewed: 2026-12-05 (latest CI review)

## Current status

- Latest Firestore Emulator Test #22 passed on commit `055f84f1`.
- Current-rule suite: 17 passing, 7 pending (the 7 pending tests are release blockers, not approvals).
- Isolated candidate message/call rules suite: 16 passing.
- Latest Android Build #110 passed on commit `055f84f1`.
- The isolated candidate suite is a prototype and does not yet constitute a complete app-wide replacement ruleset.
- CI confirms compilation and the enabled emulator tests only; it is not a production security certification or physical-device test.
- No production Firebase rules have been deployed or changed by this work.

## Latest verified CI checkpoint

- Commit: `055f84f1`
- Firestore Emulator Test #22: passed; isolated candidate suite reports 16 passing tests.
- Android Build #110: passed.
- Candidate tests cover supported message types, read/reaction updates, participant-only reads, sender-only message deletion, call state transitions, participant-only call reads, and caller-only call deletion.
- These tests run against `firestore.rules.candidate`; they do not deploy or alter production rules.
- Physical Android device testing has not been performed by CI.

## Known current-rule gaps

The enabled emulator tests intentionally document current behaviour that must not be treated as approved:

- Video documents can currently be read without authentication.
- Story documents can currently be read without authentication.
- Any signed-in user can currently read another user's user document.
- Current message validation rejects the voice-message duration field used by the client.
- Current story create rules reject the app's audience fields, and current user rules reject the app's Close Friends list update.

These are tracked gaps, not desired product behaviour. Client-side filtering is not a substitute for Firestore authorization.

## Release blockers

Do not publish replacement production rules until the client migration and emulator suite prove all of the following:

1. Public profile fields are separated from private user data; private data is readable only by its owner and explicitly authorized trusted operations.
2. Private-account videos are not readable by non-followers. Public videos remain readable according to the product policy.
3. Story visibility, expiry, private-account access, and Close Friends access are enforced by server-side rules or trusted backend reads. A client-provided audience list must not grant access by itself.
4. Client writes cannot change balances, referral rewards, likes/views counters, or other privileged metrics. Trusted server operations validate and apply these changes.
5. Follow-request acceptance uses a trusted, validated operation; clients cannot forge another user's follow relationship.
6. Every supported message type has a strict type-specific schema, including voice duration and attachment fields. Participants alone can read messages.
7. Calls validate participant identity and allowed state transitions.
8. Notifications cannot be freely spammed or forged by arbitrary clients.
9. Admin permissions rely on verified Firebase Auth custom claims, never client-editable profile fields.
10. The emulator suite includes both allowed and denied cases for each security boundary, and all release-blocking tests are enabled and passing.

## Safe rollout checklist

- Complete the client data-model migration before tightening rules that would break current writes.
- Back up/export the production Firestore data and preserve the currently published rules before any release.
- Run the full emulator suite against the exact candidate rules and migrated client schema.
- Review rule query compatibility and test the real app flows on an Android device.
- Publish one complete reviewed rules file only after all release gates pass.
- Verify production behaviour with test accounts for owner, follower, non-follower, Close Friends, message participants, and non-participants.
- Keep the previous rules and a documented rollback procedure ready.

## Current decision

**HOLD production rules deployment.** Continue schema migration, test coverage, and client compatibility work. Do not ask the app owner to paste or publish new rules until the release blockers above are cleared and a complete replacement file is ready.
