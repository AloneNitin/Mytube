# Klyro follow-list privacy migration design

## Status

Design only. This document does not change Firestore rules, write relationship data, deploy Cloud Functions, or change the live Firebase project.

## Existing website behavior

The current website reads the `follows` collection directly:
- Following IDs: `where("follower", "==", currentUser.uid)`.
- Follower counts: `where("following", "==", profileUid)` and `where("follower", "==", profileUid)`.
- Profile follower/following lists: query by the selected profile UID, then resolve the other UIDs from `public_profiles`.

The current repository rules permit public reads of `follows`. This exposes relationship edges and their two UIDs.

## Why the stricter candidate rules are not a drop-in replacement

The candidate rules permit a read only when the authenticated user is the edge's follower or followed account. That protects edge privacy, but a third-party visitor cannot read another public profile's follower/following list using the website's current queries. Those queries will fail under the candidate rules.

Do not deploy the candidate rules unchanged while the existing website still depends on those collection queries.

## Proposed migration: server-maintained relationship projections

Keep canonical relationship edges private. Introduce separate, minimal projection documents for profile lists:

- `public_relationships/{profileUid}/followers/{followerUid}`
- `public_relationships/{profileUid}/following/{followingUid}`

Each projection should contain only the minimum required fields, such as the other UID and a server timestamp. Do not copy email, phone, private account fields, Close Friends membership, or authentication data.

A trusted backend (Cloud Functions or another authenticated server using the Admin SDK) should create/delete projections when a canonical follow edge is created/deleted. The backend must validate the canonical edge and keep projection updates idempotent. Client apps must not be able to forge or edit projections.

### Read policy

- Public profile: signed-in users may read its public follower/following projections, subject to product privacy decisions.
- Private profile: only the profile owner and approved followers may read its projections.
- Canonical `follows/{followerUid}_{followingUid}`: only the two participants and trusted server may access it.
- Counts should be derived from authorized projection queries or maintained server-side; never expose private relationship data through a global counter document.

### Required transition plan

1. Confirm the exact production rules and deployed project configuration.
2. Deploy backend projection handlers and verify create, delete, retries, duplicate events, and partial failures in an isolated Firebase project.
3. Backfill projections from canonical edges with a one-time Admin SDK migration, recording progress and validating counts.
4. Update the website to query projections, with safe fallback/monitoring during a controlled rollout.
5. Update native Android to use the same projection contract.
6. Run Emulator tests for public profile visitors, private profile owner, approved follower, stranger, edge participants, and unauthenticated reads.
7. Only then propose tightening canonical edge reads in production. Export and retain the prior rules for rollback.

## Important consistency requirements

- A pending follow request must not create a visible follower projection.
- A private follow projection must not appear until the target accepts the request and the canonical edge exists.
- Unfollow must remove both directional projections.
- Account privacy changes must update which readers can access projections immediately through rules; they must not rely only on hiding UI.
- Backend event retries must not create duplicate list entries.
- Existing website code should not switch to projections until the backend and backfill are ready.

## Current verified boundary

The repository contains source-level rules tests and an isolated candidate rules test suite. Passing emulator tests for candidate rules would prove only the tested rule behavior, not that the production Firebase Console rules match the repository. No live rules, user data, backend functions, or production relationship records have been changed.

## Initial backend implementation scaffold (not deployed)

The repository now contains an isolated Cloud Functions v2 TypeScript scaffold under `functions/`:

- `projectFollowCreated` writes minimal follower/following projections only after re-reading the canonical edge in a transaction.
- `projectFollowDeleted` removes projections only if the canonical edge is still absent, protecting a rapid re-follow from a delayed delete event.
- Malformed edge IDs or payloads are ignored and logged.
- Candidate rules now define read access for the projection paths and deny all client writes.
- Emulator tests cover public list reads, private owner/follower access, stranger denial, and client-write denial.

The Functions TypeScript source has passed the repository CI compile step on commit `dfa3655f`; later backfill and consistency changes are still awaiting their own CI runs. The functions have not been exercised in the Functions Emulator or deployed, and the website still queries canonical `follows` documents.

A guarded Admin SDK backfill is available as `npm run backfill:follow-projections -- --project=mytube-64f4b`. It is dry-run by default. A write run additionally requires `--apply --confirm-project=mytube-64f4b`. The script validates deterministic edge IDs and re-reads each canonical edge transactionally before writing projections, so a stale scan page cannot restore an edge deleted before the transaction. Do not run the apply mode until the Functions and rules migration has been tested in an isolated project and production rules/data have been backed up.

Do not deploy candidate rules or Functions as a production migration yet.

## Website projection-read integration (feature flag remains OFF)

The website now contains a guarded read-path integration for the projection contract:

- `loadMyFollowing()` can read the profile's `following` projection.
- Profile follower/following lists can read the corresponding projection subcollection.
- Follow counts can be derived from both projection subcollections.
- New-post follower notifications can enumerate the follower projection.

The switch `KLYRO_USE_RELATIONSHIP_PROJECTIONS` is deliberately `false`. The current canonical `follows` queries remain active. Do not change this flag until Functions are deployed and tested, the projection backfill has been validated, the candidate rules have been reviewed against production rules, and the rollout is explicitly approved. The existing website's follow/unfollow writes still target canonical `follows` documents; backend triggers are intended to maintain projections after deployment.


## Latest CI verification

On 2026-12-09, the website validation workflow for the gated projection-read integration completed successfully (run `48266849406`). The Android workflow for the same website integration commit completed successfully (run `48266849453`), and the subsequent Android documentation commit also passed (run `48266873498`). These checks cover repository validation, Android unit tests, and debug APK compilation/artifact upload. They do not exercise deployed Cloud Functions, live Firebase rules, production relationship data, or physical-device behavior.

The follow-projection concurrency hardening was verified by Firestore Emulator workflow run `48267883823` on commit `2f870c40`: TypeScript compilation and the existing Firestore rules Emulator suite both passed. This still does not invoke the Cloud Functions handlers in the Functions Emulator. Android build run `48267883676` had passed unit tests and was compiling the debug APK at the time of this note.

## Local Cloud Functions Emulator integration test

The repository now includes `tests/follow-projections.integration.cjs` and the `npm run test:functions:projections` command. It starts the Firestore and Functions Emulators under the isolated `demo-klyro-functions` project and checks:

1. A canonical follow edge creates both directional projections.
2. Deleting the canonical edge removes both projections.
3. A rapid unfollow/re-follow leaves the newest projection generation intact.

The GitHub Actions Firestore workflow runs this integration test after the existing rules suites. This exercises actual trigger delivery in the local Functions Emulator; it is stronger than TypeScript compilation alone. It does not yet simulate arbitrary duplicate/retried event payloads or production traffic, and it does not validate deployed Firebase Console configuration. Production deployment, backfill, rules changes, and the website feature flag remain blocked pending isolated verification and explicit rollout approval.
