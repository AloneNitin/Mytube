# Klyro Firestore runtime compatibility checkpoint

Date: 9 December 2026

This is a source-level compatibility review of the bundled client at `app/src/main/assets/index.html` and the repository rules at `firestore.rules`. It is not a Firebase Emulator run and does not prove that the repository rules are deployed to the user's Firebase project.

## Confirmed client query shapes

### Public creator directory

- The client calls `loadPublicDirectory()` and then loads the signed-in user's own `public_profiles/{uid}` document if it was not included in the directory.
- The client does not need a global read of every private `users` document for this directory path.
- The repository rules permit public reads of `public_profiles` and restrict legacy `users` reads to the owner or an admin. Keep private account data out of public profile documents.

### Follow graph

- Follow edges use deterministic document IDs: `{followerUid}_{followingUid}`.
- The client queries by `follower == currentUser.uid` for the following list and by `following == profileUid` for follower counts/lists.
- The repository's `isFollowingOwner(viewerUid, ownerUid)` helper checks the same deterministic `follows/{viewerUid}_{ownerUid}` path.
- Public-account follow creates are initiated by the follower. Private-account follow requests use `follow_requests/{fromUid}_{toUid}`; the target accepts by creating the follow edge and deleting the pending request.
- The rules explicitly permit the target to create that edge only while the matching pending request exists. Keep acceptance and request deletion ordered; do not replace this with a client-created arbitrary follower edge.

### Story audience reads

- The client queries stories by a specific `ownerUid` and an explicit `visibility` value for public, followers, and close-friends audiences. It also queries the current user's own stories.
- Close-friends membership is checked through `close_friends/{ownerUid}/members/{viewerUid}`; membership is not meant to be copied into story documents or public profile data.
- Story queries must continue to include the owner and visibility constraints required by the rules. Do not replace them with a broad collection query and rely on Firestore rules to filter results.
- The client has a bounded, owner-only legacy visibility backfill for the signed-in user's own videos and stories. It must be reviewed against the exact deployed rules and real legacy records before relying on it as a migration.

## Native Firestore migration gate

Do not add native repository reads or writes against legacy `users`, `videos`, `stories`, `follows`, or messaging collections until all of the following are established:

1. The exact production rules version is exported from Firebase Console or CLI and compared with the repository file.
2. A Firebase Emulator test suite exercises the exact query shapes above, including both allowed and denied cases.
3. The native app's authenticated UID and web app's authenticated UID are confirmed to match for each provider flow.
4. Profile and follow data migration behavior is defined for existing accounts, including missing or duplicate profile mappings.
5. Each screen's required fields are explicitly mapped; private fields, coin balances, moderation flags, and membership lists are not loaded into public models.

## Current status

- Source query patterns and corresponding repository rule predicates have been inspected.
- No Firestore production data was read or changed.
- No Firebase rules were edited or published.
- No native Firestore repository or screen integration is claimed complete.
- No emulator or physical-device compatibility test is claimed by this source review.

## Release blocker

The repository rules are candidate source until their exact match with the deployed Firebase rules is confirmed. Never tell the user that privacy enforcement is live based only on the presence of `firestore.rules` in GitHub.
