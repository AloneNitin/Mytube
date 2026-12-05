# Klyro Firestore Security Release Gate

Last reviewed: 2026-12-05 (latest CI review)

## Current status

- Latest Firestore Emulator Test #22 passed on commit `055f84f1`.
- Current-rule suite: 17 passing, 7 pending (the 7 pending tests are release blockers, not approvals).
- Isolated candidate message/call rules suite: 16 passing.
- Latest Android Build #122 passed on commit `57515409`.
- The isolated candidate suite is a prototype and does not yet constitute a complete app-wide replacement ruleset.
- CI confirms compilation and the enabled emulator tests only; it is not a production security certification or physical-device test.
- No production Firebase rules have been deployed or changed by this work.

## Latest verified CI checkpoint

- Commit: `055f84f1`
- Firestore Emulator Test #22: passed; isolated candidate suite reports 16 passing tests.
- Android Build #122: passed; WebView navigation and camera/microphone origin restrictions are included.
- Candidate tests cover supported message types, read/reaction updates, participant-only reads, sender-only message deletion, call state transitions, participant-only call reads, and caller-only call deletion.
- These tests run against `firestore.rules.candidate`; they do not deploy or alter production rules.
- Physical Android device testing has not been performed by CI.

## Workstreams 1–5: implementation status at 2026-12-05

The following were re-audited against the current client source. These are not complete migrations:

- Profile privacy: `users` documents still combine public profile fields with `email`, `coins`, `isAdmin`, and `closeFriendsUids`; the client queries `users` by `uid` for the creator directory and reads account data from that same document. A split public/private profile schema and client migration are still required before private-field rules can be tightened safely.
- Private videos and stories: `canViewerSeeVideo()` and story filtering enforce visibility only in the client. `videos` and `stories` remain publicly readable in the live rules. Story uploads write `visibility` and `closeFriendsUids`, which the live story create allowlist currently rejects. No server-side audience enforcement has been deployed.
- Messages and voice: the client sends voice messages with `duration`; live create rules omit this field. The isolated candidate accepts a bounded duration and validates message types, but it is not the production ruleset and broader client payload compatibility still needs validation.
- Coins/referrals: client code still writes coin increments directly to the user document. Do not loosen rules to permit client-controlled balances. A trusted backend ledger/operation is required; no such backend migration is deployed.
- Follow requests/calls/notifications: follow-request acceptance currently attempts to create a follow edge as the recipient, while live follow rules require the creator to be the follower. Notifications are client-created, and call signalling remains client-driven. A trusted acceptance operation and stricter notification/call validation are still required.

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


## Feed-query security checkpoint (2026-12-05, latest)

- Firestore Emulator Test #39 passed on commit `b0a6b7b7`, including the new check that rejects an unscoped mixed feed query and permits a public creator-scoped query.
- Android Build #146 passed on the same commit.
- A follow-up candidate test is now added for private creator-scoped feed queries: approved follower allowed, stranger denied. Its workflow is Firestore Test #40 on commit `017ce38c`; Android Build #148 is running for the same commit.
- The migration map records the remaining social-graph exposure decision: candidate follow-edge reads are currently available to all signed-in users, while the existing client relies on public follower/following counts. Do not finalize that policy without deciding whether follower lists are public or whether counts should be served separately.
- The actual client still uses random follow/request document IDs, legacy public-profile documents, and an unscoped video feed query. No client privacy migration or production rules deployment has occurred.


### Latest verified query-test result

- Firestore Emulator Test #40 passed on commit `017ce38c`: **36 passing, 0 failing**. This includes a creator-scoped private video query that succeeds for an approved follower and fails for a stranger.
- Firestore Test #41 adds the equivalent private story query check and is pending at the time of this update.
- Android Build #146 passed on commit `b0a6b7b7`; Android Build #151 is pending on the commit containing the story-query test.


### Media delivery is a separate privacy gate

The current app stores and directly renders Cloudinary `secure_url` values. Firestore rules can prevent discovery of a video/story document, but they cannot stop access to a public asset URL once it is copied or shared. Private-profile and Close Friends media must not be described as fully private until media delivery itself requires authorized access (or uses an appropriately short-lived signed URL). This must be designed and tested separately from Firestore rules; no Cloudinary paid feature or production setting has been enabled.


### Private story query test correction and result (2026-12-05)

- Firestore Emulator Test #44 exposed an incorrect test expectation, not a rules defect: the approved follower's creator-scoped query filtered by both `ownerUid == creatorUid` and `visibility == public` was correctly authorized by the candidate rule.
- The test now checks both sides of the intended boundary: approved follower query succeeds; stranger query fails.
- Firestore Emulator Test #45 passed on commit `c6f4ec7d`: **37 passing, 0 failing**.
- Android Builds #158 and #159 passed on commits `667de79b` and `71dc7632`. Builds for the corrected test and latest migration documentation are still being checked.
- The current app still issues broad story reads (main rail and archive), so this query test is not evidence that the client has been migrated. Candidate rules remain isolated; live Firebase rules are unchanged.
- **Production decision remains HOLD.** Private-media delivery, client query/schema migration, social-graph policy, privileged server operations, and physical Android validation remain release blockers.


### Latest verified checkpoint — Firestore Test #46 (2026-12-05)

- Firestore Emulator Test #46 passed on commit `ed38986c`: **39 passing, 7 pending, 0 failing**. The two newly added tests passed: Close Friends story queries are permitted only for listed approved followers, and archived-story queries are scoped to the requesting creator.
- The 7 pending baseline tests remain release blockers; pending does not mean passed.
- Android Build #164 passed on commit `ed38986c`.
- Android Build #165 passed on commit `87ff683a`, which also records the creator-scoped feed/story migration plan in `docs/FIRESTORE_CLIENT_MIGRATION_MAP.md`.
- These are candidate emulator tests and Android CI compilation results only. No production Firebase rules were deployed or changed, and the actual app client has not yet been migrated to the new query/schema contract.
- **Production decision remains HOLD.** Continue coordinated client migration, media-delivery privacy design, social-graph policy review, trusted operations, and physical Android testing before preparing a production rules replacement.


### DM payload compatibility checkpoint and latest Android CI (2026-12-05)

- Android Build #168 passed on commit `69d94dd5`; Android Builds #166 and #167 also passed on commits `ea8fb48f` and `9bfdd43b`.
- The DM payload compatibility review is recorded in `docs/FIRESTORE_MESSAGE_PAYLOAD_INVENTORY_2026-12-05.md`. It confirms the current client payload shapes for text, image, voice, video-share, story-reply, call-history, and request marker messages.
- The review identifies remaining candidate-rule gaps: unvalidated `replyTo` map shape and relationship, unbounded text/URL lengths, unconstrained reactions, type-inappropriate optional fields, and client-created request markers.
- No client message code or production Firestore rules were changed. This is an audit checkpoint, not a completed DM migration.
- **Production decision remains HOLD.** Add allow/deny emulator tests for the identified malformed payloads and coordinate any schema change with the app before considering deployment.


### Latest verified checkpoint — DM schema validation (2026-12-05)

- Firestore Emulator Test #48 passed on commit `e7527cbc`: **41 passing, 0 failing**. This includes the latest strict message checks for bounded text, exact reply-snapshot keys and field types, supported reactions, and rejection of type-inappropriate duration/share fields.
- Firestore Emulator Test #47 also passed on commit `2c3fef02`; Test #48 includes the latest expanded cases.
- Android Build #171 passed on commit `2c3fef02`; Android Build #172 passed on commit `e7527cbc`. The latest workflow completed JavaScript syntax validation, Gradle debug APK build, and APK artifact upload successfully.
- These results validate only the isolated candidate rules and automated Android build. They do not prove physical-device behaviour, client migration compatibility, or production security.
- The client voice recorder now automatically stops and sends at 300 seconds (commit `92e7040f`; Android Build #174 passed). This aligns the client with the candidate rule's 300-second cap. Physical-device recording, upload, and playback validation is still required before rollout.
- Production Firestore rules remain unchanged; candidate rules have not been deployed. **Production decision remains HOLD.**


### Voice recording duration compatibility update (2026-12-05)

- Client-side DM voice recording now has a 300-second auto-stop and send timer; manually stopping earlier clears the timer.
- Android Build #174 passed on commit `92e7040f`; Android Build #173 passed on commit `1f6b32a2`.
- This is source-level and CI build verification only. Physical Android microphone permission, five-minute recording, Cloudinary upload, message delivery, and playback have not yet been tested on a device.
- Candidate rules remain isolated; production Firestore rules remain unchanged. **Production decision remains HOLD.**
