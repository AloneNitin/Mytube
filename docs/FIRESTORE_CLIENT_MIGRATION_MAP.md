# Klyro Firestore Migration — Client Dependency Map

Status: planning and source inspection only. No client schema or production rules changed.

## Why a one-step rules replacement is unsafe

The current client is coupled to the legacy `users` collection in multiple features. Tightening `users` reads or moving fields without updating these call sites would break sign-in, profile display, creator discovery, follow controls, Close Friends management, and video privacy checks.

## Confirmed legacy dependencies in `app/src/main/assets/index.html`

| Client area | Current dependency | Migration requirement |
|---|---|---|
| Registration | Creates a random-ID `users` document with UID, profile, email, coins, moderation flags | Create separate public/private documents with stable UID paths; do not let the client assign trusted fields or balances |
| Sign-in bootstrap | Queries `users` by auth UID and loads email-adjacent/private fields | Load `public_profiles/{uid}` plus owner-only `private_users/{uid}`; fail safely if either is missing |
| Global user loading | `loadUsers()` reads up to 100 full `users` documents into `allUsers` | Replace with public-only profile query; never load private fields into global client state |
| Profile / search / suggested creators | Uses `allUsers` for name, username, picture, bio, privacy and verified status | Use public profile fields only; verified status must be trusted and not client-editable |
| Private account follow action | Reads `isPrivate` from `allUsers`; writes `follow_requests` and notifications | Keep public privacy flag; move acceptance to a trusted, request-bound operation |
| Close Friends manager | Reads `closeFriendsUids` from own entry in `allUsers`; saves it to legacy user doc | Read/write owner-only `private_users/{uid}`; never include membership lists in global profiles |
| Video visibility helper | Resolves owner from `allUsers` and checks `isPrivate` client-side | Keep this for UI only; enforce visibility at Firestore/backend boundary |
| Referral flow | Queries users by UID and increments both users' coin fields directly | Remove client balance writes; trusted backend must validate referral eligibility and atomically award balances |
| Coin reward flush | Increments current user's legacy `users/{docId}.coins` | Replace with trusted, idempotent reward endpoint; client must not choose amount or recipient |
| Verified / moderation state | Reads legacy profile fields | Read verified display from public profile; moderation changes only through trusted admin claim/backend |

## Required migration sequence

### Phase A — prepare and observe
- Keep the currently published rules untouched.
- Add migration code behind explicit compatibility helpers, not a partially deployed rules change.
- Define a stable UID mapping for legacy random-ID user documents.
- Produce a dry-run report for duplicate UIDs, missing profile fields, and inconsistent values before any data migration.

### Phase B — write new documents
- Create `public_profiles/{uid}` with only discoverable creator fields.
- Create `private_users/{uid}` with email, private settings, and Close Friends membership.
- Do not copy balances or moderation authority into client-writable documents.
- Make writes idempotent and preserve a rollback mapping to legacy document IDs.

### Phase C — dual-read / compatibility verification
- Update sign-in bootstrap and profile loading to prefer new documents.
- Keep a temporary legacy fallback only while old rules remain in place; do not expose legacy private fields in global state.
- Verify profile, search, suggestions, follow requests, Close Friends, feed visibility, and account settings with separate test accounts.
- Remove fallback only after migrated records and reads are verified.

### Phase D — trusted operations
- Implement trusted, authenticated, idempotent operations for coin rewards/referrals and follow-request acceptance.
- Validate the caller, target, request state, allowed amount/action, and duplicate/replay protection server-side.
- If no trusted backend is available, keep these operations disabled rather than opening privileged client writes.

### Phase E — rules and release
- Enable all release-blocking emulator tests.
- Add allow and deny tests for every migrated path and message/call payload.
- Run tests against the exact candidate rules and migrated client.
- Only then prepare a complete replacement rules file for manual review and publication.

## Explicitly not done
- No data migration was run.
- No Cloud Functions or other paid backend was deployed.
- No Firebase production rules were edited or published.
- No live users or documents were modified.
- No claim is made that private content is currently protected from direct Firestore reads.
