# Klyro target Firestore schema and security test plan

Status: design proposal only. This document does not change the live schema, client, Firebase rules, or deployed data.

## Goals

- Enforce private-account and Close Friends visibility at the database boundary, not only in JavaScript.
- Keep email, balances, moderation flags and private relationship lists out of public profile reads.
- Ensure only trusted code changes coins, referral rewards, boosts and engagement counters.
- Let a recipient accept only a follow request addressed to them.
- Validate message/call payloads by type.
- Preserve current app functionality where it can be made secure.

## Proposed document layout

### `public_profiles/{uid}`
Public creator card only:
- `uid`, `name`, `username`, `pic`, `bio`, `isPrivate`, `verified`, `created`
- Read: signed-in users (or public if discovery is intentionally public).
- Update: owner may change name/username/pic/bio/isPrivate only.
- `verified`: trusted admin claim only.
- No email, coins, admin flag, blocked flag, or Close Friends UIDs.

### `private_users/{uid}`
Private account data:
- `uid`, `email`, `isBlocked`, account settings, private preferences, `closeFriendsUids`
- Read: owner only; trusted admin access only where operationally required.
- Update: owner may update a narrowly validated preference subset. Moderation fields are trusted-admin/server only.
- Do not store a client-readable balance here.

### `user_balances/{uid}`
Trusted-server managed:
- `coins`, `updatedAt`
- Read: owner only.
- Client create/update/delete: denied.
- Callable/Cloud Functions using Admin SDK update this after validating a reward/referral/boost event. No balance write is allowed directly from the app.

### `follows/{followerUid}_{followingUid}`
Deterministic relationship ID:
- `follower`, `following`, `created`
- Read: signed-in users only if relationship discovery needs it; otherwise participant reads.
- Client create: only when `follower == request.auth.uid` and target profile is followable.
- Client delete: only by `follower`.
- Follow-request acceptance: trusted callable validates the exact pending request, then creates this edge. This avoids allowing a recipient to impersonate the follower.
- Migration needed from existing random-ID follow documents; do not change IDs in-place without a migration and rollback plan.

### `follow_requests/{requestId}`
- `from`, `to`, `status:'pending'`, `created`
- Create: requester only, with no duplicate pending request.
- Read: requester and recipient only.
- Accept: recipient calls trusted operation; backend verifies recipient and pending state, creates deterministic follow edge and marks request accepted atomically.
- Ignore/delete: recipient only, with explicit status semantics and idempotency.

### `videos/{videoId}`
Keep existing media metadata, but add explicit `visibility:'public'|'followers'` (default public for existing public posts).
- Read public: anyone/signed-in users according to product decision.
- Read followers-only: owner or a viewer with a valid deterministic follow edge.
- Create: owner only, strict field/type validation.
- Update: owner may edit presentation fields only.
- Delete: owner or trusted admin.
- Client updates to `likes`, `views`, `boostUntil` are denied. Use per-user interaction documents and trusted server aggregation, or a carefully rate-limited trusted endpoint.

### `stories/{storyId}`
- Fields: `ownerUid`, `url`, `type`, `created`, `visibility:'public'|'followers'|'closeFriends'`, `closeFriendsUids` (only for close-friends stories), archive/highlight metadata.
- Read: owner; public story; follower if audience is followers; Close Friends only when viewer UID is in audience list and the owner is followed where required.
- Create/update: owner only, exact field allowlist and valid enum/value types.
- Client filtering remains useful for presentation but is not treated as security.
- Firestore rules have expression/access-call limits; if the audience model exceeds safe rule complexity, move story delivery to a trusted backend rather than widening reads.

### `messages/{messageId}`
Keep one-to-one participant fields `from` and `to`; no group chats in this collection.
- Read: only sender or recipient.
- Create: sender must equal auth UID; recipient must exist; type-specific payload validation.
- Types to explicitly validate after a complete source scan: `text`, `image`, `voice`, `video_share`, `story_reply`, `call`, `request_accepted`, `request_ignored`.
- Voice: require HTTPS Cloudinary URL and bounded numeric duration.
- Text: require non-empty bounded text and reject unexpected media fields.
- Internal request markers: empty text, only participant-created, and only permitted state transition; consider moving request state to a dedicated conversation/request document instead of marker messages.
- Update: recipient may update read state; participants may update reaction only with bounded allowed emoji/null.
- Delete: sender only, unless a separate moderation flow is designed.
- Validate `replyTo`, `share`, `image`, `url` against their actual client payloads before adding them to the final rules.

### `calls/{callId}`
- Participants only.
- Caller creates ringing call with valid audio/video type and bounded offer SDP.
- Recipient alone may accept/reject and attach answer.
- Either participant may end/miss.
- Test state transitions; prevent arbitrary status rewrites and unrelated field changes.

### `notifications/{id}`
- Recipient-only reads and read-state updates.
- Sender may create only notifications tied to a real allowed action; arbitrary notifications should be routed through trusted backend to prevent spam/impersonation.
- Keep the current app payload fields only after verifying each notification type.

## Important migration constraints

1. Existing `users/{randomDocId}` documents combine public profile and private fields. A migration must preserve UID lookup and handle duplicate/stale documents safely.
2. Existing follow edges use random document IDs. A deterministic-edge migration must detect duplicates and preserve follower/following pairs.
3. Existing videos/stories do not consistently carry audience fields. Decide defaults explicitly; do not accidentally expose formerly private content during migration.
4. Current client queries read the old `users` collection and filter locally. The client must be updated to query public profiles and owner-only private data before new rules are deployed.
5. Never delete old collections as part of the first migration. Dual-read/verify, backup, migrate, compare counts, then switch reads; retain rollback until verified.
6. Do not deploy this proposal as rules. It is a target architecture requiring code, backend functions and tests first.

## Emulator test matrix

Use Firebase Emulator Suite with two ordinary users (A and B), a private creator (C), and an admin custom-claim test identity.

| Test | Expected |
|---|---|
| Anonymous reads private profile data | Deny |
| User A reads B's private account document | Deny |
| Owner reads own private account document | Allow |
| Non-follower reads private creator video/story | Deny |
| Approved follower reads followers-only post | Allow |
| Non-Close-Friend reads Close Friends story | Deny |
| Close Friend reads Close Friends story | Allow |
| User changes own coins / verified / isBlocked | Deny |
| User changes another user's profile | Deny |
| User forges likes/views/boostUntil | Deny |
| Request recipient accepts an addressed pending request through callable | Allow |
| Other user accepts or replays request | Deny / idempotent no-op |
| Message participant reads message | Allow |
| Unrelated user reads message | Deny |
| Voice message with valid URL and duration | Allow |
| Voice message missing duration / excessive duration | Deny |
| Unknown message type or unexpected keys | Deny |
| Non-recipient changes read state | Deny |
| Non-participant updates call | Deny |
| Recipient accepts call with valid answer | Allow |
| Non-admin changes verified or blocked flags | Deny |
| Admin custom claim changes moderation flags | Allow |

## Work sequence

1. Complete the source scan for every collection operation and payload variant.
2. Add Emulator Suite configuration and tests without touching production rules.
3. Implement public/private profile split and client query migration.
4. Implement trusted follow acceptance and trusted coin/counter operations using free Firebase Functions/Emulator-compatible development; check current Firebase plan requirements before any deployment and do not enable billing.
5. Implement strict message/story/video validators.
6. Run emulator tests and CI; resolve every failure.
7. Back up production rules/data, review migration and rollback, then deploy rules only after explicit final readiness check.
8. Verify with two real test accounts and a real Android APK before public release.

## Non-goals for this phase

- No group messaging in the existing one-to-one message schema.
- No paid services, billing enablement, paid TURN relay, or premium infrastructure.
- No claim that this design is implemented or tested. It is a reviewable plan only.
