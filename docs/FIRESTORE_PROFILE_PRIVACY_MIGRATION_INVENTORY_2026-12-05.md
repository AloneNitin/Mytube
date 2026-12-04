# Klyro Public/Private Profile Migration Inventory

Reviewed: 2026-12-05
Source: `app/src/main/assets/index.html` and current `firestore.rules`.

## Current user document lifecycle

The app currently stores public-facing and private account fields together in random-ID documents under `users/{docId}`.

Registration and first-login bootstrap create or find a document by querying `users.uid == Firebase Auth UID`. The app stores the resulting random document ID in `currentUserDocId`.

The client then loads up to 100 complete user documents into `allUsers` using a collection query. Search, profile cards, messaging contacts, creator labels, privacy filtering, and other UI features use this shared in-memory list.

## Fields observed in user documents

| Field | Observed purpose | Target classification |
|---|---|---|
| `uid` | Firebase Auth identity | Public profile key / immutable |
| `name` | Display name | Public |
| `username` | Handle/search | Public |
| `pic` | Avatar URL | Public |
| `bio` | Profile description | Public |
| `email` | Account email | Private |
| `coins` | Balance/rewards | Private, trusted writes only |
| `created` | Account creation timestamp | Private or limited public metadata |
| `isPrivate` | Account privacy mode | Public policy metadata |
| `isBlocked` | Moderation/account restriction | Private/admin-controlled |
| `verified` | Verification status | Public display, trusted admin writes only |
| `isAdmin` | Legacy admin field | Never trusted; custom claim is authority |
| `closeFriendsUids` | Private creator membership list | Private relationship data |
| `lastActive` | Presence | Limited visibility; policy required |
| `typingTo`, `typingAt` | Chat typing/presence | Private/participant-limited |
| referral fields | Referral attribution/rewards | Private, trusted writes only |
| other moderation fields | Restriction and enforcement | Private/admin-controlled |

This is a working inventory; verify every field and all query consumers again before implementation.

## Client dependencies that block a simple rules-only split

1. Login looks up the current user's legacy document by `uid`, then reads profile, email-derived defaults, balance, and privacy settings from that document.
2. `loadUsers()` reads up to 100 entire user documents. The client expects email, Close Friends list, moderation fields, and public profile details to coexist.
3. Messaging reads a peer's user document for typing and last-active status.
4. Profile editing writes name, username, picture, and bio to the legacy document.
5. Privacy toggle writes `isPrivate` to the legacy document.
6. Close Friends management writes `closeFriendsUids` to the legacy document.
7. Coin flush writes `coins` directly from the client; this must not be made valid by loosening rules.
8. Heartbeat and typing indicators write presence fields to the legacy document.
9. Account deletion deletes the legacy user document; a split model needs a coordinated deletion process.
10. Admin UI checks the Auth custom claim, but some old profile fields such as `isAdmin` remain in the legacy data and must never become authorization sources.

## Proposed target document split

- `public_profiles/{uid}`: name, username, avatar, bio, privacy mode, public verification display flag, and carefully selected public metadata.
- `private_users/{uid}`: email/account settings, balances, referral state, private moderation data, and private preferences.
- `user_presence/{uid}` or a controlled subdocument: last-active and typing data with limited read/write access.
- `users/{legacyDocId}`: temporary compatibility source during a staged migration only; do not leave broad reads enabled indefinitely.
- `close_friends/{ownerUid}/members/{memberUid}` or equivalent: private creator-controlled membership records, with authorization that prevents members from self-adding.

Exact collection names and field lists are provisional until every code path and query has been audited.

## Migration sequence

1. Freeze the canonical field schema and enumerate all reads/writes, including less-used settings and account deletion.
2. Add public/private/presence read adapters to the client while retaining legacy reads.
3. Create new documents for new accounts and dual-write only non-sensitive, safe fields during transition.
4. Backfill existing accounts through a trusted migration process; do not ask clients to copy balances, email, or moderation flags into public documents.
5. Switch all UI reads to the split documents and remove full-user collection reads.
6. Move balances, referrals, moderation, and other privileged writes to trusted operations. If this requires paid billing or a paid backend, stop and get an explicit decision; do not enable billing automatically.
7. Add emulator tests for owner, signed-in stranger, signed-out visitor, follower, non-follower, Close Friends member, and admin custom-claim cases.
8. Only then prepare and test one complete replacement rules file.

## Open decisions / blockers

- How the current random-ID user docs will be mapped and deduplicated by Auth UID.
- Whether public profile discovery is available to signed-out users or only signed-in users.
- Exact privacy policy for presence, follower lists, verification, and blocked-account visibility.
- Safe trusted migration and account deletion strategy.
- Trusted backend availability without enabling paid billing.
- Query/index compatibility after removing broad `users` collection reads.

## Safety decision

This is documentation only. No user records were migrated, no client code changed, and no production Firestore rules were modified or deployed. Do not deploy replacement rules until migration and tests are complete.
