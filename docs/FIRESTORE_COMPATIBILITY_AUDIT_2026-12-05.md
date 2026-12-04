# Klyro Firestore client/rules compatibility audit — 2026-12-05

## Scope and safety
Compared the current `app/src/main/assets/index.html` client operations with `firestore.rules`. This is a static source audit supplemented by emulator tests; it is not a production database test or Android device test. No Firebase rules were changed or deployed.

Source revisions originally inspected:
- Client HTML: `4a18a0b19fa26aac409011a869a95b5c956bc8b2`
- Firestore rules: `11a7d7d13a6cad7d26bb6abb158ed2cc03704d1f`

## Confirmed client/rules mismatches

| Feature / operation | Client behavior | Current rule result |
|---|---|---|
| Close Friends list | Updates own user doc with `closeFriendsUids` | Rejected: field absent from owner update allowlist |
| Story upload | Writes `visibility` and `closeFriendsUids` | Rejected: fields absent from story create allowlist |
| Voice DM | Sends `type:'voice'`, URL in `text`, plus `duration` | Rejected: `duration` absent from message create allowlist |
| Follow-request acceptance | Recipient creates a follow doc with `follower = request.from` | Rejected: follows create requires `follower == request.auth.uid`; the recipient is not the requester |
| Coin award/referral/boost | Client updates `users.coins` directly | Rejected by owner update allowlist; do not permit this client write |
| Admin verification/blocking | Client updates `verified` / `isBlocked` | Allowed only when Firebase Auth custom claim `admin == true`; app UI also reads this claim |

## Other confirmed rule/security concerns

1. **Public content reads:** `/videos` and `/stories` currently allow public reads. Client-side filtering for private accounts, blocked users and Close Friends cannot enforce privacy against direct Firestore reads.
2. **Counters:** any signed-in client can update `likes` and `views` on any video under current rules. These counters can be forged or replayed. Move counter mutation to trusted server logic or design a per-user event model with abuse controls.
3. **Story audience fields:** the client sends audience metadata, but current rules reject it. Simply adding the fields to an allowlist would not be sufficient: reads must enforce the audience server-side.
4. **User document exposure:** all user docs are readable by every authenticated user. The document includes fields such as email and Close Friends membership; split public profile data from private account data before broad discovery.
5. **Message type validation:** message create checks allowed keys but does not constrain `type` or validate type-specific payloads. The app uses text, image, voice, video-share/story-reply/call and internal request marker types. Exact full payload shapes must be catalogued before writing validators.
6. **Follow acceptance design:** current recipient-side client flow cannot create the follow edge under current rules. Do not weaken follows create to allow arbitrary users to impersonate the follower; use a trusted callable operation or redesign the follow-edge write so the authenticated recipient can safely accept a specific pending request.
7. **Username uniqueness:** no server-enforced uniqueness mechanism is present in the inspected rules; client-side lookup alone is race-prone.

## Operations that appear aligned in this static comparison

- New user document fields currently match the user-create allowlist and initial constants.
- Profile edits to name, picture, bio and username match the owner update allowlist.
- Presence writes to lastActive/typingTo/typingAt match the owner update allowlist.
- Story highlight/archive/restore updates use fields already permitted for the story owner. The displayed story owner-name update is also permitted.
- Follow-request creation matches the current request-create constraints.
- Notification create/read operations match the current notification schema and recipient read/update checks.
- Call creation and participant accept/reject/end updates appear to match the current call schema and transition checks.
- Message read updates and reaction updates appear compatible with current participant update conditions.
- Owner deletion of videos/stories and sender deletion of messages appear compatible with current delete rules.

These are source-level compatibility observations only; they do not prove successful runtime behavior.

## Emulator test status

The Firestore Emulator workflow currently reports **13 passing, 7 pending**. The enabled tests cover owner profile updates, coin-write denial, message participant access/read updates, known public-read exposures, story audience-field rejection, story owner-name update, Close Friends list rejection, and voice-duration rejection. The seven pending tests are release-blocking scenarios that require the secure schema migration and/or trusted operations before activation.

Repository setup now includes root `firebase.json`, `package.json`, `tests/firestore.rules.test.cjs`, and `.github/workflows/firestore-emulator.yml`. The emulator test workflow is active and passing; it runs against the local emulator, not production.

## Safe implementation order

1. Keep production rules unchanged while the migration is being prepared.
2. Choose a privacy-safe data model: public profile documents separate from private account fields; audience-aware video/story reads must be enforceable by Firestore rules or a trusted backend.
3. Move coins, referrals, boosts and engagement counters to trusted server-side operations. Do not open client writes to balances or admin-only fields.
4. Define a trusted follow-request acceptance operation so a recipient can accept only the exact pending request without impersonating the requester.
5. Freeze and validate every message type, including voice duration and internal request markers; add strict type-specific key/value validation.
6. Add and pass Firebase Emulator Suite allow/deny tests against the candidate rules and migrated client schema.
7. After tests pass, back up current rules, review the final diff, deploy rules, and verify the app with two test accounts. Production deployment remains deferred until the app's security model is ready.

## Current decision
No production Firebase rules were modified or deployed. Continue target-schema design, client migration planning, and test coverage before preparing a complete replacement rules file.
