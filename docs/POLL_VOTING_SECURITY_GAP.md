# Klyro poll-voting security gap

## Finding

The current client submits poll votes by updating the parent `videos/{postId}` document's `poll.votes` array with `arrayUnion()`. The current Firestore update rule for videos permits owner presentation edits or non-owner changes limited to `likes` and `views`. A poll vote changes `poll`, so a normal signed-in voter is rejected by the rules.

## Why this is not being fixed with a broad rule exception

Allowing arbitrary client updates to `poll.votes` would let clients rewrite or remove other people's votes, submit duplicate votes, or forge option counts. Firestore rules do not provide a straightforward safe iteration over an array of vote maps to enforce one vote per authenticated UID.

## Required implementation

1. Store each vote as a separate document under a dedicated poll-vote path, with document ID equal to the authenticated UID.
2. Validate that the parent post exists, contains a poll, is readable by the voter, and that the option index is within the stored options list.
3. Permit create-only vote documents; deny updates and deletes so a vote cannot be changed or removed by the client.
4. Read vote documents to render counts and the current user's selection. Do not trust client-supplied aggregate counts.
5. Add emulator tests for valid vote creation, duplicate vote rejection, invalid option index, private-post audience denial, cross-user write denial, and immutable votes.
6. Migrate or gracefully read legacy embedded vote arrays before switching the UI.

## Release status

This is a confirmed client/rules incompatibility from static inspection, not a passing test or a production deployment. Poll voting should be treated as unavailable under the current rules until the secure vote-document model and UI migration are implemented and emulator-tested.
