# Klyro Profile Migration: Exact Client Dependency Map

Reviewed: 2026-12-05
Source inspected: `app/src/main/assets/index.html`
Status: source audit only; no client behavior or production data changed.

## Legacy user-document access inventory

The current client stores the random Firestore document ID in `currentUserDocId` and uses it for profile, presence, privacy, Close Friends, and coin writes. The authenticated Firebase UID is the stable identity, but it is not currently the Firestore document ID.

| Source location / behavior | Current operation | Required target |
|---|---|---|
| Registration | `addDoc(users, ...)` writes profile, email, flags, and initial coins together | Create `public_profiles/{uid}` and `private_users/{uid}`; privileged fields only from trusted code |
| Referral registration | Queries users by referral UID and increments both users' coins | Trusted referral transaction; no client balance writes |
| Sign-in bootstrap | Queries `users` by `uid`; stores random doc ID | Read deterministic profile/private docs by UID; keep a temporary legacy fallback during migration |
| `loadUsers()` | Reads up to 100 complete user documents | Read only public profile directory fields; never download private account fields |
| Profile and search | Uses `allUsers` for name, username, pic, bio, UID, verification and privacy | Use public profile projection; verification/admin authority remains trusted |
| Blocked creators / suggestions | Resolves display names and avatars through `allUsers` | Public profile fields only |
| Private account visibility | Reads `isPrivate` from `allUsers` | Public profile privacy flag, enforced by server-side content access too |
| Close Friends editor | Reads `closeFriendsUids` from own legacy user document | Private relationship documents readable only by owner and trusted operation |
| Close Friends save | Updates `users/{currentUserDocId}.closeFriendsUids` | Owner-controlled membership writes with strict UID validation, preferably relationship docs |
| Story creation | Copies Close Friends UID list into story document | Do not copy membership list into public story payload; enforce audience on read/media delivery |
| Profile save | Updates name, pic, bio, username in legacy user doc | Update `public_profiles/{uid}`; validate username uniqueness transactionally |
| Account deletion | Deletes one legacy user doc | Authenticated deletion workflow across all UID-keyed docs and owned content; trusted cleanup |
| Peer typing/presence | Subscribes to peer legacy user document; updates own typing fields | Separate `user_presence/{uid}` with narrow participant/visibility policy |
| Heartbeat | Updates `lastActive` in legacy user doc | Separate presence doc; rate limit and minimize exposure |
| Admin panel | Reads up to 200 user docs; updates verified/blocked flags | Admin custom-claim gated trusted operations; never rely on legacy `isAdmin` field |
| Coins display | Reads `coins` from legacy user doc | Private balance read; writes by trusted backend only |

## Exact client line references

Line numbers are from the reviewed version of `index.html` and may shift as the app changes:

- 1012: client coin flush to legacy user doc.
- 1363: registration creates legacy mixed user doc.
- 1368–1372: client-side referral coin increments.
- 1510–1532: sign-in profile lookup and fallback account creation.
- 1554: global user-directory query reads complete legacy user docs.
- 2167–2169: Close Friends list read/write on legacy user doc.
- 2222–2232: profile update and in-memory directory patch.
- 2249: account deletion removes one legacy user document.
- 2371–2413: admin directory read and verified/blocked updates.
- 2575: peer typing/presence listener reads peer legacy user document.
- 2636, 2645: typing state writes to legacy user document.
- 2892: heartbeat writes lastActive to legacy user document.
- 2950: private-account toggle writes legacy user document.

## Migration design decisions

1. **UID is the canonical key.** New profile and private documents use Firebase Auth UID, never random IDs.
2. **Public profile is a strict projection.** Candidate fields: `uid`, `name`, `username`, `pic`, `bio`, `isPrivate`, and a non-authoritative display verification flag. Do not put email, coins, moderation state, admin claims, referral details, Close Friends membership, or typing state in this collection.
3. **Private account data is isolated.** Candidate `private_users/{uid}`: email and balance display data; access only to that account and trusted operations. Moderation and admin authority should be held in trusted claims/server state, not user-editable fields.
4. **Presence is separate and optional.** Candidate `user_presence/{uid}`: lastActive, typingTo, typingAt. Define who can read it before enabling it.
5. **Relationships are separate.** Close Friends membership must not be copied into public story documents. Use owner-scoped membership records and server-enforced audience checks.
6. **Compatibility is temporary.** Legacy random-ID documents remain readable only during a controlled dual-read period. Do not delete them until backfill counts, duplicate resolution, and rollback are verified.
7. **No partial switch.** Registration, sign-in, directory, profile edit, privacy, stories, presence, admin, coins, and deletion must be migrated as a coordinated set. A half-migrated app can create duplicate accounts or lose profile edits.

## Duplicate legacy UID guard — 2026-12-05

The sign-in bootstrap now fails closed when `users.uid == Firebase Auth UID` returns more than one legacy document. It signs out instead of selecting the first arbitrary document, preventing profile identity from depending on Firestore query ordering. This is a defensive compatibility guard only: it does not deduplicate or migrate records, and the normal legacy read path remains in place until a verified backfill and coordinated client/rules rollout.

## Next implementation gate

Before client code switches:
- Decide duplicate legacy UID handling (do not silently select the first matching document).
- Define a trusted backfill method and verify it can run without enabling billing.
- Specify exact public/private/presence/relationship rules and query shapes.
- Add emulator tests for anonymous, owner, follower, non-follower, and unrelated-user access.
- Prepare rollback and verify old clients remain compatible during rollout.

**Release status:** migration not started. The current client and production Firestore rules remain unchanged.

## Isolated public-directory reader — 2026-12-05

Added `loadPublicDirectory()` to the client as an unused migration adapter. It reads only `public_profiles`, projects the approved public display fields, and rejects any document whose stored UID does not match its UID document key. It does not read private documents, does not modify `allUsers`, and is not wired into creator search or sign-in.

This helper is intentionally dormant: production rules currently default-deny the new collection and existing users have not been backfilled. Wiring it into the UI before both conditions are addressed would break creator discovery for legacy accounts. The legacy `loadUsers()` path remains unchanged for compatibility; this is preparation, not a completed profile migration.
