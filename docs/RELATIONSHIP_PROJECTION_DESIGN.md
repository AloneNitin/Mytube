# Klyro Relationship Read Model — Security Design

Status: design only. No production data, client behavior, or published rules changed.

## Problem

The profile UI currently queries `follows` directly for complete follower/following lists and counts. The candidate Firestore rules intentionally expose an individual follow edge only to its two participants. Loosening edge reads would expose the social graph and is not an acceptable shortcut.

The existing client also uses random document IDs and split writes. The candidate schema uses deterministic `{followerUid}_{ownerUid}` edge IDs and request-bound acceptance. These are not yet migrated together.

## Required read model

Use one server-maintained projection per profile and direction:

- `relationship_views/{ownerUid}/followers/{followerUid}`
- `relationship_views/{ownerUid}/following/{followedUid}`
- Optional aggregate document: `relationship_views/{ownerUid}/summary` with follower/following totals.

Projection records contain only the subject UID and minimal display-safe metadata (preferably UID only; fetch the public profile separately). Never copy email, Close Friends membership, private settings, admin flags, or balances into a projection.

The summary counts must be derived from accepted edges by trusted code. Clients must never choose or increment authoritative counts.

## Trusted write contract

A trusted authenticated endpoint or equivalent trusted backend must:
1. Verify the Firebase ID token and derive the caller UID from the verified token.
2. Validate the exact deterministic edge and target profile privacy state.
3. For private follows, verify the matching pending request and recipient's acceptance.
4. Create/delete the canonical edge and both directional projection records atomically or idempotently.
5. Update counts transactionally or rebuild them from canonical edges; reject replay and duplicate transitions.
6. Never accept caller-supplied owner UID, follower UID, count, or authorization result without checking them against the verified identity and canonical records.

A client-only projection writer is not approved: it permits forged social proof, stale records, or count manipulation. A Firestore batch written by a normal client is not a trusted backend.

## Read authorization

- Profile owner may read both lists and summary.
- Public-profile relationship lists may be readable to signed-in users, according to the product's chosen public visibility policy.
- Private-profile relationship lists must be readable only by the owner and approved followers (plus any separately defined administrative access).
- Public profile fields are fetched from `public_profiles/{uid}`; private account data remains in owner-only `private_users/{uid}`.
- Rules must be tested against actual Firestore query shapes. Security rules are not filters: a query that could return unauthorized documents must fail rather than silently omit those documents.
- Do not use a public projection to reveal private-profile relationships.

## Free-tier constraint and decision

The current repository has no deployed trusted backend; its Firebase configuration only points to Firestore rules and the emulator. Firebase Cloud Functions deployment generally requires the Firebase/Google Cloud billing (Blaze) plan, even though usage may fit within no-cost quotas. The project requirement is to avoid paid commitments.

Therefore:
- Do not add a Cloud Function deployment or switch billing plans without explicit user approval.
- A reputable external serverless service with a genuine free tier could be evaluated later, but it must verify Firebase ID tokens, keep admin credentials server-side, enforce rate limits, and be reviewed for its free-tier limits and operational risks.
- Until a trusted writer is selected and implemented, keep the restrictive candidate edge-read policy and do not ship complete follower/following lists or authoritative counts under the new rules.
- Do not deploy candidate rules as a standalone change.

## Acceptance tests before release

1. Follower can see the correct owner's follower/following projections after an accepted follow.
2. Unapproved user cannot read a private profile's projections or summary.
3. Public profile list access follows the documented policy.
4. Unfollow removes both directional projections and decrements counts exactly once.
5. Duplicate follow, duplicate acceptance, retry, and replay cannot duplicate projections or counts.
6. Client cannot create, edit, or delete projections or summary records directly.
7. Forged UIDs, forged counts, stale edges, and cross-profile writes are denied.
8. Query tests use the exact filters/order/limits used by the Android/WebView client.
9. All release-blocking privacy tests pass against the candidate rules and migrated client.
10. Production rules and data are changed only after an explicit migration/rollback plan is reviewed.

## Current verified state (2026-12-05)

- Candidate Firestore emulator workflow #59: 52 passing.
- Production-rules baseline in that workflow: 17 passing, 7 pending release-blocking tests.
- Android build workflow #192 passed.
- This verification does not mean the new relationship read model or client migration is implemented.
