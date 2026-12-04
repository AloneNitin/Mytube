# Klyro Firestore Security Audit — 2026-12-05

## Scope and status

This is a static comparison of the current `firestore.rules` and the client implementation in `app/src/main/assets/index.html`. It is not an emulator test, penetration test, or deployment. **Do not deploy a replacement ruleset based only on this document.** Current production rules have not been changed.

## Release-blocking findings

### 1. Private-account and Close Friends data is not protected by Firestore
- `/videos/{id}` and `/stories/{id}` currently allow public reads (`allow read: if true`).
- The client filters private-account, blocked, hidden, and Close Friends content after loading. Those filters do not prevent a user from querying Firestore directly.
- Story uploads write `visibility` and `closeFriendsUids`, but the current story create allowlist does not include either field. Those uploads are therefore rejected by the current rules.
- Story update rules also do not define a safe audience/visibility update model.
- User documents are readable by every signed-in user and contain profile/account fields. Split public profile data from private account data before allowing public discovery.

**Required design:** enforce audience checks in server rules or trusted backend access paths; do not rely on JavaScript filtering. For queries, design rules and query constraints together.

### 2. Coin writes are incompatible and insecure
- Client coin flush and referral code attempt direct `users/{id}.coins` increments.
- User update rules deliberately forbid changing `coins`.
- The current client therefore cannot reliably persist coin rewards/referrals under these rules.
- Allowing arbitrary client coin increments would be exploitable. Coins, referrals, boosts, and rewards need trusted server-side validation (for example, a callable backend with abuse controls) before enabling persisted balances.

### 3. Voice-message schema does not match the message allowlist
- Voice sending calls the message writer with `type: 'voice'`, URL text, and `duration`.
- The `/messages/{id}` create allowlist omits `duration`, so voice-message writes are rejected.
- Add a validated non-negative bounded duration field only after confirming every message type and payload shape.

### 4. Message-request marker schema needs explicit validation
- Client uses `request_accepted` and `request_ignored` marker message types.
- Current rules permit arbitrary `type` strings and do not validate type-specific fields.
- Tighten message type and field validation while preserving the marker workflow and image, voice, reply, share, and read/reaction behavior.

## Other important risks

### Video counters
- Any signed-in user can currently update `likes` and `views` on any video. Client-side increments are easy to forge or replay.
- Move counter changes to trusted server logic or use an abuse-resistant event/counter design. Do not grant broad counter writes as a quick fix.

### Story archive and highlights
- Client changes `archived` and `highlighted` fields. The current rules allow owner updates to those fields, but story creation currently does not initialize them. Verify optional-field handling and archive query behavior in emulator tests.
- Story deletion is owner-only, which is consistent with the client.

### User profile fields
- Close Friends list is stored as `users/{uid}.closeFriendsUids`, but the current user update allowlist omits this field. Saving the list will fail.
- Profile update also changes `username`; uniqueness is not enforced by these rules. Add a trusted username reservation/uniqueness strategy before public launch.
- Account deletion and all user-owned data cleanup need a deliberate retention/deletion design.

### DM payload validation
- Message documents include optional `duration` for voice messages. The rules also allow optional image/url/reply/share fields but do not validate types, sizes, or allowed combinations.
- Participant checks use `from` and `to`; verify all DM reads and writes are strictly one-to-one. Group chat must use a separately designed collection and membership rules, not the current `from`/`to` model.

## Collections observed in the current client

- `users`
- `videos`
- `comments`
- `follows`
- `follow_requests`
- `notifications`
- `stories`
- `messages`
- `calls`

The rules include explicit default-deny behavior for unlisted collections. Do not open any new collection until its exact schema, query patterns, and authorization model are documented.

## Safe next steps before any rule deployment

1. Freeze the current Firestore schema and inventory every read, create, update, and delete operation.
2. Design server-enforced public/private/follower/Close Friends access, including query compatibility.
3. Move coins, referrals, boosts, and engagement counters to trusted server-side operations.
4. Define exact validators for every message type, including voice duration and request markers.
5. Add/update Firestore Emulator tests for both allowed and denied cases, including cross-account access attempts.
6. Back up the deployed rules, deploy only after tests pass, then verify with two or more real test accounts and the Android APK.

## Current decision

**No rules were deployed or modified during this audit.** Existing privacy controls remain client-side for some surfaces and must not be represented as secure server-side privacy until the release-blocking findings are fixed and tested.
