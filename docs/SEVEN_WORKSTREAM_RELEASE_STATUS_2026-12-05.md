# Klyro Release Workstream Execution Report

Reviewed: 2026-12-05
Repository: `AloneNitin/Mytube`

This report tracks the seven requested release workstreams. Work is performed autonomously where safe. Production data changes, billing enablement, live Firebase rule deployment, and unverified migrations are intentionally not performed.

## 1. Public/private profile data migration

**Status: audit and target design complete; migration not started.**

Completed:
- Inventoried legacy `users/{randomDocId}` fields and client dependencies.
- Documented public profile, private account, presence, and Close Friends target collections.
- Identified broad `loadUsers()` reads and random document IDs as migration blockers.

Remaining:
- Implement migration adapters and backfill strategy.
- Build an authenticated/trusted migration process with duplicate UID handling.
- Switch all UI reads/writes and account deletion to the new model.
- Verify every query and index with emulator tests.

Why not auto-migrate now: changing only client code would strand existing users or expose private data; a safe backfill requires trusted access to production data and a rollback plan.

## 2. Private videos, stories, and Close Friends

**Status: risks and target design documented; server enforcement not implemented.**

Completed:
- Confirmed current rules permit public reads of videos and stories.
- Documented client-side filters as insufficient authorization.
- Identified public Cloudinary URLs as a separate media privacy boundary.

Remaining:
- Decide and implement access-controlled media delivery if private media is a product requirement.
- Implement Firestore authorization compatible with actual query patterns.
- Add allow/deny tests for owner, follower, non-follower, Close Friends member, and outsider.

Why not loosen rules now: accepting audience fields without server-enforced reads and media access would create a false sense of privacy.

## 3. Message schema and voice compatibility

**Status: payload inventory complete; schema migration not implemented.**

Completed:
- Catalogued eight observed message types and mutable fields.
- Identified voice `duration` mismatch.
- Documented immutable fields, participant checks, and request-marker risks.

Remaining:
- Freeze exact type-specific schemas and bounds.
- Update client and rules together.
- Add positive and negative tests for every type, malformed data, read/reaction updates, and request transitions.

Why not simply allow `duration`: broadening the allowlist without validating type-specific payloads would weaken security.

## 4. Coins, referrals, and privileged operations

**Status: client risk identified; trusted replacement not implemented.**

Completed:
- Confirmed client-side balance writes are denied by current rules.
- Recorded that balances, referral rewards, boosts, and counters must not become client-writable.

Remaining:
- Design trusted processing for awards, referrals, boosts, likes/views, and moderation.
- Confirm backend availability and cost before choosing an implementation.
- Add replay/abuse controls and emulator tests.

No billing or paid backend has been enabled. If a secure trusted operation requires paid services, implementation must pause for an explicit cost decision.

## 5. Follow requests and call security

**Status: compatibility risks documented; full trusted flow not implemented.**

Completed:
- Identified recipient-side follow acceptance conflict with current follows-create rule.
- Recorded call participant/state validation requirements.

Remaining:
- Implement a trusted acceptance flow that only accepts a real pending request.
- Validate call participant identities and legal state transitions.
- Add emulator tests for forged requests, unrelated users, invalid state changes, and participant-only access.

## 6. Security emulator suite

**Status: baseline active; release gates remain open.**

Latest verified production-rules baseline: [Firestore Emulator Test #13](https://github.com/AloneNitin/Mytube/actions/runs/47417845499) — 17 passing, 7 pending. This run's candidate phase failed to compile because of a duplicate helper; that duplicate was removed in commit `a915e97f` and a fresh run is pending.
- The isolated candidate previously passed 8 tests in Firestore Emulator Test #10: [run #10](https://github.com/AloneNitin/Mytube/actions/runs/47417577501).
- Candidate test coverage now includes accepted/ignored message-request marker compatibility.
- The 7 release-blocking production migration tests remain pending/skipped until the required migrations and trusted operations exist.

The pending tests cover private user documents, private videos, Close Friends stories, counter writes, balances/referrals, trusted follow acceptance, and strict voice/message validation. Passing baseline tests do not certify production security.

## 7. Android testing and release preparation

**Status: CI compilation verified; physical-device verification not done.**

Latest completed Android CI build: [Android Build #100](https://github.com/AloneNitin/Mytube/actions/runs/47417845314) — passed on commit `a721aedc`. Build #101 is pending for commit `a915e97f`.

Still required:
- Install the APK on a real Android device.
- Test sign-in/sign-up, feed, uploads, playback, camera/microphone permissions, orientation, DMs, voice, calls, stories, private accounts, and app lifecycle.
- Test with at least two accounts and different privacy roles.
- Verify crash behavior, network loss, storage limits, and release signing.
- Prepare store assets, privacy disclosures, support contact, and production configuration.

A successful Gradle build does not prove runtime behavior or store readiness.

## Current release decision

**Do not publish the app as a secure public release yet.** Continue with staged client/data migration and trusted-operation design. Keep production Firestore rules unchanged until all release gates are implemented and pass. No production data was modified and no billing was enabled during this work.
