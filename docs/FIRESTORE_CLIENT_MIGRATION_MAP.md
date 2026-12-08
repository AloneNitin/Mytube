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


## Consolidated execution review — five requested security workstreams

Reviewed against the current client and current production rules on 2026-12-05. This section is an implementation contract, not a claim that the migration has shipped.

### 1. Public/private profile split
Target documents:
- `public_profiles/{uid}`: `uid`, `name`, `username`, `pic`, `bio`, `isPrivate`, and server-managed `verified` only.
- `private_users/{uid}`: owner-only `email`, `closeFriendsUids`, private settings, and account preferences. Never put admin/moderation claims or balances in client-writable fields.
- `users/{randomId}`: legacy read-only during migration, then removed only after every client path and record is reconciled.

Required client touchpoints: auth bootstrap, registration, loadUsers/creator directory, profile/search/suggestions, settings, Close Friends manager, and any feature reading `coins`, `email`, `isBlocked`, or `isAdmin`. The current app has not yet been migrated; the global `loadUsers()` still downloads complete legacy user documents.

### 2. Private videos
A server-side authorization decision must use the creator's public profile privacy flag and a trusted follow edge. The existing random-ID `follows` documents are not a safe deterministic lookup for a per-document rule. Before enabling private-video reads, migrate follow edges to a deterministic UID-keyed representation and verify that list/query shapes satisfy Firestore rules. A private-video URL stored in a third-party media host must also not be treated as protected merely because its Firestore metadata is private; media delivery needs an access-control design.

Current status: client helper `canViewerSeeVideo()` is presentation filtering only; production rules still allow public reads of every video document. No private-video server enforcement has shipped.

### 3. Stories and Close Friends
Story access must check owner, public/private account relationship, expiry, and the authoritative Close Friends membership stored under the owner's private document. A client-supplied `closeFriendsUids` array on a story is not an authorization source. Do not return the membership list to other clients. Story queries must be redesigned to be compatible with Firestore's rules-as-query-constraints behaviour; a broad collection query cannot rely on rules to silently filter unauthorized stories.

Current status: client story filtering is presentation-only. Production rules still allow public story reads and reject the app's current audience fields on create. No server enforcement has shipped.

### 4. Message and voice schema
The candidate message rules are a separate test prototype. They currently cover the eight observed message types and bounded voice duration, plus video-share/story-reply payload validation. Before migration, inventory every sender and receiver rendering branch, attachment shape, message request marker, read receipt, reaction, and call-summary payload. Preserve the current sender/recipient read patterns and test every type against actual client payloads.

Current status: candidate message/call suite passes 16 tests, but the production rules still omit voice `duration` and do not strictly validate types. Do not deploy candidate rules as a drop-in replacement.

### 5. Follow requests and calls
Follow acceptance must be performed by trusted code or by a transaction model that cannot let the recipient forge an arbitrary follower edge. The existing recipient-side follow-edge creation conflicts with the current `follows` rule. Notifications should be created by the trusted acceptance operation, not by accepting a client-supplied recipient/actor identity. Call signalling needs strict participant identity, SDP shape/size, and state transitions; the candidate call rules have a tested prototype but remain isolated from production.

Current status: no trusted follow-acceptance backend is deployed. The client still creates notifications and call documents directly. Candidate call rules pass their current emulator tests, but production compatibility and physical-device calling tests remain outstanding.

### Execution guardrails
- Keep `firestore.rules` unchanged until all client migrations, query-shape tests, emulator allow/deny tests, and Android regression tests pass.
- Do not enable billing or deploy paid infrastructure as part of this migration.
- Do not weaken rules to preserve client-side coin/referral writes or client-controlled likes/views. Those need trusted operations.
- Never describe client-side filtering as private-content protection.
- A green Android build proves compilation/package creation, not data-security correctness or device-level behaviour.


## Additional source verification — 2026-12-05

A second pass against the current client source confirms these concrete migration blockers:

- **Registration is still a legacy write.** The sign-up handler creates an Auth account, updates the Auth display name/photo, then uses `addDoc(collection(db,"users"), ...)` with a random document ID. The payload includes `email`, `isBlocked`, `verified`, `isAdmin`, and `coins: 1`. A replacement must create deterministic `public_profiles/{uid}` and owner-only `private_users/{uid}` records, with trusted moderation/verification/balance fields initialized only by trusted code. Auth account creation must be rolled back or surfaced clearly if profile provisioning fails.
- **Creator directory is a full-document read.** `loadUsers()` executes `getDocs(query(collection(db,"users"),limit(100)))` and places every returned field in `allUsers`. This is the central source for creator cards, profile privacy, and Close Friends selection. It must become a public-profile-only query before private account documents can be denied.
- **Chat status performs a legacy peer lookup.** The DM listener queries `users` by `uid == peerUid` to read the peer's `lastActive` and typing fields. Move these fields to a deliberately public, minimal presence/profile document or a separate presence path with explicit access rules; do not reopen private account documents for chat status.
- **Close Friends membership is read from the global user cache.** `openCloseFriends()` takes `closeFriendsUids` from the current user's object in `allUsers`, and the save handler writes that field to the legacy user document. Move membership to an owner-only private document and ensure story authorization uses that trusted membership rather than story-supplied arrays.
- **Referral rewards are performed in the signup client.** The client queries users by referral UID and increments both the referrer's and new user's `coins`. This must be replaced with an idempotent trusted operation that validates referral ownership/eligibility; the client must never set either balance.

These are source-confirmed dependencies, not evidence that the migration is complete. The production rules and client remain on the legacy schema. No production rules were changed by this audit.


## Video engagement migration checkpoint (2026-12-05)

- The current client directly increments `videos/{videoId}.likes` and `views`; the candidate rules now reject client updates to these counters.
- Candidate rules permit a deterministic `videos/{videoId}/likes/{uid}` edge, created/deleted only by that authenticated UID, with a strict `uid` + `created` schema. This prevents one user from creating likes attributed to another user and gives one stable document per user/video.
- The client has **not** yet migrated to this edge model. The existing `likedIds` localStorage list is only a UI cache and is not authoritative. The migration must read/write the edge document and derive like state from Firestore; displayed counts should use a trusted aggregate or Firestore count aggregation over the likes subcollection.
- View counts remain a separate server-owned concern: a client can submit view events, but it must not increment the public counter or award coins directly. A trusted backend is required for abuse-resistant counting and rewards. Do not activate these candidate rules until the client and trusted view/reward path are migrated and tested.


## Deterministic follow-edge candidate (2026-12-05)

The isolated candidate rules now require follow edge IDs in the form `{followerUid}_{followingUid}`. A public-profile follow can be created by the follower. A private-profile follow can be created by the recipient only when the matching deterministic `follow_requests/{followerUid}_{followingUid}` document exists with `status: "pending"`. The request creator is bound to `from == request.auth.uid`; the recipient or requester may delete the request. Random-ID follow edges and requests are rejected.

### Required client migration before activating this candidate

- Replace `addDoc(collection(db, "follows"), ...)` with `setDoc(doc(db, "follows", followerUid + "_" + followingUid), ...)` for public follows.
- Replace random follow-request creation with `setDoc(doc(db, "follow_requests", currentUser.uid + "_" + targetUid), ...)`.
- On acceptance, the recipient creates the exact deterministic follow edge while the pending request still exists, then deletes that request. Do not delete the request first.
- On unfollow, delete the deterministic edge directly; continue using filtered queries for follower/following counts until a separate query/index migration is validated.
- Migrate all existing random-ID follow edges and pending requests before enforcing the candidate rules. Handle duplicate pairs and stale requests explicitly; do not blindly copy duplicate records.
- Update profile/video/story reads to use the deterministic edge for authorization. Public/private profile records must be migrated to `public_profiles/{uid}` before privacy rules are activated.
- Add client integration tests for public follow, private request, accept, reject/delete, unfollow, duplicate taps, offline retry, and legacy-record migration.

These changes are a candidate contract only. The production `firestore.rules` file and current client have not been switched. Do not publish candidate rules until migration, emulator coverage, and a rollback plan are complete.


## Private-profile follower authorization checkpoint (2026-12-05)

The isolated candidate rules now use the deterministic follow edge `follows/{followerUid}_{ownerUid}` as the authorization proof for private-profile media:

- An approved follower can read a private creator's videos and stories whose audience is `public`.
- A Close Friends story remains limited to UIDs in the creator's owner-only `private_users/{uid}.closeFriendsUids` list, even if a viewer is an approved follower.
- A private-profile viewer must have an exact edge whose `follower` and `following` fields match the authenticated UID and media owner. A pending request alone does not grant access.
- The edge can be created by the recipient only while the matching deterministic pending request exists; the request's stored `from` and `to` are checked against the edge.

Three new emulator tests cover approved-follower video access, private-profile public-audience stories, and the Close Friends boundary. These are candidate-only rules and tests. The current client still uses random-ID follow documents and broad feed queries; it has not migrated to this contract. Firestore rules do not filter query results, so feed/profile queries must be redesigned and tested against the exact authorization constraints before activation.


## Follow-request client migration contract (2026-12-05)

The candidate follow rules are intentionally incompatible with the current client. The client must be migrated as one coordinated change before candidate rules can be activated.

### Current client calls that must change

- `loadMyFollowing()` currently queries `follows` by `follower == currentUser.uid` and maps document fields. It must use deterministic document IDs or a query contract explicitly supported by the final rules.
- `getFollowCounts(uid)` currently performs broad collection queries for `following == uid` and `follower == uid`. Counts and profile lists must be tested against final read authorization; rules do not filter unauthorized documents from query results.
- `handleFollowClick()` currently creates random-ID follow edges with `addDoc`, and random-ID follow requests. It must use deterministic IDs matching the candidate rule contract and handle an existing request/edge idempotently.
- `answerFollowRequest()` currently creates a random-ID follow edge as the recipient and queries existing edges by two fields. It must create `follows/{from}_{to}` as the recipient only after re-reading and validating the exact pending request, then delete that request. The rules enforce the same pending-request proof on edge creation.
- Unfollow currently queries then deletes all matching random-ID edges. It must delete only the deterministic edge and refresh following/count caches.

### Required client behaviour and migration order

1. Add helper functions that derive deterministic follow-edge and request document references; validate both UIDs and reject self-follow.
2. For public profiles, create the edge at the deterministic ID. For private profiles, create a deterministic pending request; do not add the viewer to the following list until the recipient accepts.
3. On acceptance, the recipient re-reads the request, verifies `to == currentUser.uid` and `status == pending`, creates the deterministic edge, deletes the request, and refreshes local state. If the edge already exists, treat acceptance as idempotent.
4. On rejection/deletion, only delete the exact request after verifying the recipient; do not create an edge.
5. On unfollow, delete the exact edge; on blocked/removed relationships, clear caches and re-check media authorization.
6. Update feed/profile queries so they can only return media the viewer is allowed to read. A private creator's media must not be fetched into broad public feed queries and then hidden only in JavaScript.
7. Test existing users with legacy random-ID edges. Provide a safe one-time migration or dual-read transition; do not silently strand existing followers or loosen production rules to preserve legacy writes.

### Activation gate

The candidate contract has emulator coverage for public follow creation, private request acceptance, rejection of strangers, approved-follower private-video/story access, and the additional Close Friends restriction. The live client is not migrated, so these candidate rules must remain unpublished. Do not paste or deploy them to the Firebase console yet.


## Feed query compatibility finding (2026-12-05)

A source-level check confirms the current client still loads the home feed with an unscoped query: `getDocs(query(collection(db, "videos"), orderBy("created", "desc"), limit(30)))` in `app/src/main/assets/index.html` (around line 1597). The candidate video read rule makes access depend on each document owner's public/private profile and the viewer's deterministic follow edge. Firestore rules do not act as result filters, so this mixed, unscoped query is not compatible with that rule model and must not be enabled against the candidate rules.

A new candidate emulator test now checks the boundary directly: an unscoped mixed feed query is denied, while a creator-scoped query for a public creator is allowed. The next client migration must build the feed from individually authorized creator queries (or a trusted feed endpoint), merge/sort the results locally, and separately handle the viewer's own content. It must not fetch all videos and hide private items only in JavaScript.

This is a compatibility proof and migration requirement, not a client fix. The production query and production rules remain unchanged.


## Creator-scoped private feed query test (2026-12-05)

Added a candidate emulator case for the proposed creator-scoped query `videos where ownerUid == creatorUid`: an approved follower must be able to query that private creator's posts, while a stranger must be denied. This complements the existing public creator query and unscoped mixed-feed denial test. The result will be recorded after CI completes.

The candidate `follows` collection currently permits any signed-in user to read all follow edges. This may expose social-graph relationships, including private-account follower relationships. Narrowing reads to relationship participants would affect the existing public follower/following counts and lists, which currently query another creator's edges directly. Treat this as an explicit privacy/product decision and design public aggregate counts separately before finalizing follow-edge read access. Do not treat the current broad read as an approved final policy.


A companion candidate emulator test now covers creator-scoped private story queries as well: the approved follower should be allowed to query the creator's public-audience stories, while a stranger should be denied. This is separate from individual story-document checks and helps verify the actual query shape the migrated profile/story UI will need. CI result is pending.


## Media URL privacy boundary (2026-12-05)

Firestore document authorization alone does not make private video/story media private. The current client uploads media to Cloudinary and stores the returned `secure_url` in Firestore; those delivery URLs are used directly by browser video/image elements. If a URL is publicly retrievable, someone who already has or copies the URL may access the media without passing Firestore rules. Hiding a story or video in the app UI, or denying its Firestore document to a stranger, does not revoke the underlying Cloudinary URL.

Before claiming private-account or Close Friends media is fully protected, choose and test a media-delivery design that enforces authorization at the asset boundary (for example, authenticated signed delivery with short-lived access, or a trusted media proxy). Do not assume an unsigned upload preset or an opaque URL is private. Avoid enabling Cloudinary paid features or changing production upload configuration without an explicit cost and rollout review.


## Private story query compatibility correction (2026-12-05)

- The first query test incorrectly expected an approved follower's creator-scoped public-audience story query to fail. Emulator run #44 demonstrated that this exact query is authorized by the current candidate rule when it includes `ownerUid == creatorUid` and `visibility == public`.
- The corrected test now requires that approved followers can query that creator's public-audience stories and strangers are denied. This is consistent with the existing direct-document authorization test.
- This does not prove that the current broad story-feed query is safe, nor does it cover Close Friends query semantics. The client still needs creator-scoped story queries, deterministic follow-edge migration, and a separate media-delivery privacy design. Keep production rules unchanged until the full client migration and complete emulator suite pass.


## Exact story-client compatibility inventory (2026-12-05)

Source inspection of `app/src/main/assets/index.html` confirms the client still uses broad story reads in at least two places:

- Main story rail: `collection(db, "stories")` ordered by `created`, limited to 50 (around line 1980).
- Story history/archive view: `collection(db, "stories")` ordered by `created`, limited to 100 (around line 2120).

The main story rail then filters private-profile and Close Friends visibility in JavaScript. That is not a secure substitute for Firestore authorization and the broad query is incompatible with the candidate private-story rule. Migrate these reads to creator-scoped queries using `ownerUid == creatorUid` and the appropriate audience filter, or a trusted feed service; merge authorized results in the client. The candidate emulator query now covers the public-audience creator-scoped case for approved followers and denies strangers.

The current upload writes a `closeFriendsUids` array directly into each story document (around line 2196), while the candidate story-create allowlist intentionally does not permit that field: membership is intended to live in the owner-only `private_users/{uid}` document. The client must remove that per-story audience list and use the private membership source; do not broaden the story document allowlist to expose that list.

The profile-edit rename flow also issues owner-name-based queries over videos and stories (around lines 2229–2230). These need to be reviewed during migration because candidate ownership is based on immutable `ownerUid`, not display names. No client changes have been made in this checkpoint.


## Video and story feed migration implementation plan (2026-12-05)

The current home feed at `app/src/main/assets/index.html` still performs one broad `videos` query ordered by `created` (around line 1597). The current story rail performs one broad `stories` query ordered by `created` (around line 1980). Both then depend on client-side filtering for privacy, which cannot be the authorization boundary.

### Required query strategy

1. Resolve the signed-in viewer's creator set from the migrated public profile/follow-edge model. Keep the viewer's own UID in the set.
2. Query each creator's media with an explicit `ownerUid == creatorUid` constraint. Do not use one unscoped collection query and do not assume a client-side filter secures results.
3. For video feed results, merge and sort the individually authorized creator results by `created` before applying the existing relevance ranking. Keep pagination per creator and cap concurrent requests so a large following list does not create an uncontrolled burst of reads.
4. For stories, query each creator's public-audience stories with both `ownerUid == creatorUid` and `visibility == public`. Fetch Close Friends stories only through the corresponding creator-scoped query and only for approved followers whose membership is checked against the owner's private audience data. The emulator tests added in this checkpoint will determine whether the current candidate rule supports this query shape.
5. The story archive is different from the public story rail: it should query only `ownerUid == currentUser.uid` and `archived == true`. It must never load a global archive and filter to the current user afterward.
6. Treat query/index failures as visible feed errors; do not silently fall back to the legacy broad query.

### Data and rollout dependencies

- Migrate legacy follow and follow-request IDs to the deterministic candidate format before using the candidate relationship checks.
- Move Close Friends membership from the public `users` document and per-story `closeFriendsUids` arrays into the owner's `private_users/{uid}` document. Do not copy that private list into story documents.
- Ensure every video/story has immutable `ownerUid`; backfill or quarantine records without a valid owner UID before enabling owner-scoped rules.
- Keep Cloudinary asset privacy as a separate release gate: creator-scoped Firestore queries do not revoke an already copied public media URL.
- Do not implement a partial client switch while production rules still have the current legacy contract. The client migration and complete replacement rules must be tested together in a staging project first.

No app client query has been changed in this checkpoint; this section is the implementation contract to avoid a half-migrated feed.


## Follow-edge and Close Friends client dependency checkpoint (2026-12-05)

Source inspected: `app/src/main/assets/index.html`, blob `7490118a4a871b63eebb8b36dff13fd84f7dc9bd`.

- `handleFollowClick` (around line 1437) creates public follow edges with `addDoc(collection(db, "follows"), ...)`, so document IDs are random rather than the candidate deterministic `{followerUid}_{ownerUid}` format. Unfollow also queries by follower/following fields and deletes matching random-ID docs.
- `loadMyFollowing` (around line 1430) queries edges by `follower == currentUser.uid`; `getFollowCounts` queries all edges by `following == uid` and `follower == uid`. These list/count flows depend on the current broad signed-in read policy for follows. Narrowing follow-edge reads without a replacement count/list design will break current profile UI and privacy expectations.
- `handleFollowClick` creates private follow requests with `addDoc` (random IDs). `answerFollowRequest` (around line 2975) accepts a request by client-side creation of a follow edge using `addDoc`, then deletes the request. This is incompatible with candidate deterministic IDs and trusted acceptance semantics. Do not weaken candidate rules to allow a recipient to forge arbitrary follower edges; migrate the complete request/accept flow together.
- Close Friends editor save (around line 2175) writes `closeFriendsUids` to the public `users/{docId}` record. Story upload (around line 2196) copies that list into each story document. Both must move to owner-only `private_users/{uid}` storage; no partial migration is safe while the current client expects the legacy fields.
- The story query tests now establish candidate query behaviour: public-audience creator-scoped query is allowed for approved followers; Close Friends creator-scoped query is allowed only for a listed approved follower; strangers and non-members are denied; owner-scoped archived-story query succeeds only for the owner. These are rule-query tests, not evidence the app now issues those query shapes.

### Migration sequencing requirement

Migrate user/profile storage, deterministic follow/request IDs, trusted private-request acceptance, Close Friends storage, and creator-scoped media queries as one coordinated client + rules release. Before rollout, preserve follower/following counts and list semantics with an explicit product decision about whether social graph relationships are public. No production rule change is approved by this audit.


## Additional source audit — archive, user directory, and profile rename (2026-12-05)

Re-inspection of the current `app/src/main/assets/index.html` (blob `e4c6badd41a177fb403196502396dfac1d15a2a6`) confirms three more migration dependencies:

- **Story archive:** `openStoryArchive` currently reads the latest 100 documents from the entire `stories` collection, then filters by `ownerUid === currentUser.uid` and `archived === true` in JavaScript. Replace this with a server-constrained owner query (`ownerUid == currentUser.uid`, `archived == true`) and verify the matching composite index/query proof in the emulator before switching.
- **User directory / private audience data:** `loadUsers` currently reads up to 100 complete `users` documents. The Close Friends editor saves `closeFriendsUids` directly into the current user's `users/{docId}` record, so a broad user-directory read can expose another user's private Close Friends membership list. Move this field into owner-only `private_users/{uid}` and make public directory reads return only the public profile projection. Do not merely hide the field in UI code.
- **Profile rename:** the edit flow queries videos and stories by mutable `owner == oldName`, then updates their display-name fields. This is not a safe ownership selector and may fail under owner-UID-scoped rules. Use `ownerUid == currentUser.uid` for the owner's own content, preserve immutable `ownerUid`, and update only allowed presentation fields. Add emulator tests for rename updates and for denial of edits to another creator's content.

These are additional blockers for a coordinated schema/client migration. No production rules or client queries were changed in this audit checkpoint.


## Follow graph and request acceptance — exact client audit (2026-12-05)

Inspected the live client call sites in `app/src/main/assets/index.html`. This is a source audit only; no follow data or client behavior was changed.

| Call site | Current behavior | Required coordinated migration |
|---|---|---|
| `loadMyFollowing()` | Queries `follows` by `follower == currentUser.uid`; reads random document IDs | Query the deterministic UID edge path or a supported owner-scoped index; handle legacy random-ID edges during migration |
| `getFollowCounts(uid)` | Reads all edges matching `following == uid` and `follower == uid` | Decide whether public follower/following lists remain public; candidate rules' broad signed-in read exposes the entire social graph, while participant-only reads break these public profile lists |
| `handleFollowClick()` | Unfollow queries by both fields then deletes random-ID docs; public follow uses `addDoc`; private request checks a query then uses `addDoc` with random ID | Use deterministic edge/request IDs consistently; make duplicate prevention atomic/rule-enforced; preserve legacy-edge compatibility until backfill is verified |
| `openFollowRequests()` | Recipient queries all requests by `to`, filters pending in JavaScript | Use a recipient/status-constrained query and deterministic `{from}_{to}` request IDs; prove the exact query against rules |
| `answerFollowRequest()` | Recipient reads request, creates random-ID follow edge, then deletes request in separate writes | Candidate rules expect the deterministic edge and exact pending request. A client-side two-write sequence is not atomic; use a trusted operation or a rules-safe transaction/batch with replay protection |
| Follow notifications | Request/follow and notification are separate client writes; notification carries client-provided display name and actor UID | Notification identity and creation should be derived from the authenticated operation, not trusted from arbitrary client payloads |
| `loadRelationshipRows()` | Public profile followers/following lists query all edges for another UID, then resolve names from global `allUsers` | Requires an explicit social-graph visibility policy and public profile projection; do not accidentally expose all private relationships while fixing private-account reads |

### Migration blockers confirmed

1. **Random IDs conflict with candidate rules.** Existing follow and follow-request writes use `addDoc`; candidate authorization and private-media lookup expect deterministic `follows/{followerUid}_{ownerUid}` and `follow_requests/{fromUid}_{toUid}` paths. Switching the rules alone would break current clients and existing edges.
2. **Acceptance is split across writes.** The recipient currently creates a follow edge and deletes the request separately. A failure between writes can leave a pending request and an accepted edge, or a deleted request without a durable edge if the order is changed. A trusted atomic operation is the clean target; do not deploy an untrusted client-side workaround.
3. **Counts and lists create a privacy trade-off.** Current public profile UI exposes followers/following lists and counts. Candidate `follows` read access for every signed-in user makes the full graph enumerable. Restricting reads to participants would break the existing profile UI. Decide whether to publish aggregate counts/public edges separately or change list visibility before final rules.
4. **No data backfill is safe yet.** Before any deterministic-path migration, produce a read-only inventory of duplicate edges, duplicate requests, malformed records, and random-ID records; then design idempotent backfill and rollback. No production data migration was run.

### Required order before a rules release

- Decide public follower/following list visibility and how counts are served.
- Design trusted, authenticated follow-request acceptance and notification creation without requiring paid infrastructure by default.
- Add legacy-compatible read helpers and a dry-run duplicate/malformed-record report.
- Backfill deterministic edge/request paths idempotently, verify counts and relationships, and retain rollback mapping.
- Migrate follow/unfollow, request creation/listing/acceptance/deletion, profile lists, and private media authorization as one release.
- Run emulator allow/deny tests against the exact migrated client queries and candidate rules; only then prepare a complete replacement rules file.

**Release status:** the production client still uses random IDs and split writes. Candidate rules are not a drop-in replacement. Production Firestore rules remain unchanged.

## Follow authorization replay and lifecycle proof (2026-12-05)

Candidate emulator suite Test #50 passed **46 tests, 0 failures**. Android Build #179 also passed for the same commit (`278b8750`). New tests prove:

- A second create at the same deterministic pending-request path is denied rather than overwriting the original request.
- Replaying the recipient's atomic acceptance batch after the request has been consumed is denied.
- Only the follower may delete the deterministic follow edge; the followed account and unrelated users cannot unfollow on the follower's behalf.

These are candidate-rule emulator results only. They do not validate production data or change the current client.

### Remaining implementation constraint

The live client still uses random `addDoc` IDs for follow edges and requests, and `answerFollowRequest` still performs separate writes. It is unsafe to switch the client to deterministic paths in isolation because current production rules and legacy records still use the existing schema. The social-graph visibility decision and legacy-data inventory/backfill remain prerequisites. Keep production rules and live follow behavior unchanged until the coordinated migration is complete.

## Profile relationship privacy and settings audit (2026-12-05)

A fresh inspection of `app/src/main/assets/index.html` confirms `loadRelationshipRows()` reads every follow edge for the selected profile and renders the follower/following list from the global `allUsers` cache. `getFollowCounts()` uses the same graph-wide queries. `togglePrivateAccount()` still updates `users/{currentUserDocId}.isPrivate`, while the candidate media rules consult `public_profiles/{uid}.isPrivate`. The current client therefore does not yet write the profile document that candidate authorization expects.

### Recommended product policy for the coordinated migration

- Public account: signed-in users may see follower/following lists and counts, matching the existing profile experience.
- Private account: only the account owner and approved followers may see its follower/following lists; non-approved viewers see neither list nor private media. Follow requests remain visible only to their sender and recipient.
- Keep relationship counts as aggregate profile fields or a trusted aggregate, not as a reason to grant every signed-in user read access to every private edge. Do not expose private relationship edges merely to preserve the current count queries.
- Make the public profile projection (`public_profiles/{uid}`) the canonical source for `isPrivate`; keep email and Close Friends membership in owner-only `private_users/{uid}`. Migrate the privacy toggle and profile reads in the same release as the media rules.

This is an implementation recommendation, not a production policy change. It still requires emulator proof for the exact list/count queries and a data migration plan. No client code, live data, or production Firestore rules were changed in this audit.


## Follow-edge read restriction prototype (2026-12-05)

The first attempt to authorize complete private-profile relationship-list queries directly from the shared `follows` collection failed emulator query evaluation: Firestore could not safely resolve an unconstrained relationship endpoint field during a collection query. The candidate rules were tightened rather than weakening the test or granting broad signed-in reads.

Current candidate behavior:
- A follow edge can be read only by its follower or followed account.
- Unrelated signed-in accounts cannot read an individual edge.
- This is intentionally stricter than the current profile UI: it does **not** yet support complete follower/following lists for approved followers or public profile visitors.
- Do not deploy this candidate rule set as a drop-in replacement. The app's existing broad relationship-list/count queries would stop working.

Required next design:
- Create a per-profile relationship projection keyed by the profile UID, with separately authorized follower and following list views; or use trusted aggregate count fields plus a separately authorized list projection.
- Keep private-profile projections readable only by the owner and approved followers.
- Define public-profile list visibility explicitly before implementing projection writes.
- Ensure projection writes are trusted/atomic with follow/unfollow operations; never let clients forge counts or arbitrary relationship rows.
- Add emulator tests for public lists, private owner lists, approved-follower lists, unrelated viewers, counts, and follow/unfollow consistency before changing client queries.

No production rules, production data, or client relationship UI were changed.


## Verification result — private relationship edge restriction (2026-12-05)

- Candidate emulator run #59 passed: **52 passing**.
- The production-rules baseline in the same workflow remains **17 passing, 7 pending**; the pending cases are known release blockers, not approvals.
- Android builds #189, #190, and #191 passed.
- Candidate rules commit: `8ebf7bea`; corrected test commit: `e31ac94b`; documentation checkpoint: `63cf0acf`.

Important behavior contract:
- The candidate now allows reading a follow edge only to the follower or the followed account.
- This is deliberately conservative. It does not satisfy the existing profile UI's broad follower/following list queries or graph-wide counts.
- Do not merge this candidate into production or claim the profile lists are migrated.
- Next implementation should use a trusted server-side projection/aggregate strategy, then migrate the UI to those authorized read models. A client-writable count or projection would allow users to forge social proof and is not acceptable.


## Latest source audit — 2026-12-08

The following implementation details were rechecked against the current `main` branch:

- `loadUsers()` now assigns its creator directory from `loadPublicDirectory()`, which queries up to 100 `public_profiles` documents and validates that the stored UID matches the document ID.
- `doSignup()` still creates the legacy random-ID `users` document first, then writes `public_profiles/{uid}`. The public profile write currently includes `updatedAt`, while the candidate rule's allowed create-field list currently expects `created`; this is a schema mismatch that must be reconciled before that candidate rule can be deployed.
- Signup does not yet create `private_users/{uid}`. The current `loadSplitProfile()` reads owner-only `private_profiles/{uid}` and maps email/Close Friends from that document, while the candidate rules define `private_users/{uid}` as the owner-only account/Close Friends document. The client and candidate schema therefore still disagree on the private-document path and responsibilities.
- The signup flow still performs referral coin increments directly from the client against legacy `users` documents. This remains a privileged-operation release blocker and must not be migrated into client-writable private profile data.
- The existing legacy write is still needed by other app paths and production rules have not been coordinated with the split schema. Do not remove it or add mandatory writes to a new collection until the exact production rules and all dependent call sites are coordinated.

### Safe next implementation gates

1. Normalize the schema contract first: decide whether account email/Close Friends belong in `private_users` and contact details belong in `private_profiles`; make the candidate rules and client readers agree exactly.
2. Align public-profile create fields (`created` versus `updatedAt`) and add a strict emulator test for the exact document emitted by signup.
3. Confirm the live rules permit the current signup sequence before adding any new mandatory write. Until then, preserve the existing signup path.
4. Replace direct referral coin increments only after a trusted, authenticated, idempotent server operation exists. Do not make coin balances client-editable to make the flow pass.
5. Add migration/backfill tooling and dry-run duplicate/missing-field reporting before relying on new public profiles for every existing account.

No production Firestore rules, live user documents, or Firebase account settings were changed during this audit.
