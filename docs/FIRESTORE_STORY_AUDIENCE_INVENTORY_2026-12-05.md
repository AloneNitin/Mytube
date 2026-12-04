# Klyro Story and Audience Payload Inventory

Reviewed: 2026-12-05
Source: `app/src/main/assets/index.html` story upload, feed, archive, and profile update flows.

## Current story creation payload

The client creates a `stories/{autoId}` document with:

| Field | Current value / purpose |
|---|---|
| `url` | Cloudinary uploaded media URL |
| `type` | Story media type, normally image or video |
| `owner` | Creator display name |
| `ownerUid` | Creator Firebase UID |
| `ownerPic` | Creator profile image URL |
| `created` | Client timestamp in milliseconds |
| `visibility` | Selected audience value; UI uses public or closeFriends |
| `closeFriendsUids` | Snapshot of creator's Close Friends UID list for Close Friends stories; otherwise empty array |

Story upload currently writes both `visibility` and `closeFriendsUids`, while the current story-create rule rejects those audience fields. The emulator suite has a passing test documenting this rejection.

## Observed story operations

- Story loading reads the stories collection and filters archived, blocked, hidden, private-account, and Close Friends stories in client JavaScript.
- The client treats a story as Close Friends-only when `visibility === 'closeFriends'`, then checks the current viewer UID against `closeFriendsUids`.
- Close Friends membership is currently stored on the creator's user document as `closeFriendsUids`; the client updates that field directly.
- Profile rename updates matching story documents' `owner` and `ownerPic` fields.
- The current rules permit the owner display-name update; this behavior is covered by an emulator test.
- Story archive/highlight/restore fields are handled by additional owner-side updates; exact values and lifecycle semantics should be frozen before final rules are written.

## Privacy and integrity risks

1. Current story documents are publicly readable under the inspected rules. Client-side audience filtering does not protect story media or metadata from direct Firestore reads.
2. Copying a Close Friends UID list into each story duplicates private relationship data and can expose the list to anyone who can read the story document.
3. A client-supplied `visibility` or `closeFriendsUids` field cannot be trusted as authorization proof.
4. Private-account and Close Friends checks must be enforced by Firestore rules or trusted backend reads, not only by UI filtering.
5. Story expiry is currently not enforced by automatic server deletion in the inspected client behavior; archive is a manual action. Expiry policy must be defined separately.
6. Story media URLs need upload ownership, content-type, size, and abuse validation beyond checking that the URL is HTTPS.
7. Owner display fields (`owner`, `ownerPic`) are denormalized presentation data. Prefer a public profile lookup or tightly constrained owner-only refresh rather than allowing arbitrary edits to security-sensitive fields.

## Recommended target design

- Keep public creator profile fields separate from private user fields.
- Store audience mode as a constrained enum, but do not treat client-supplied audience lists as authorization.
- Prefer a trusted membership model for Close Friends (for example, a creator-owned membership subcollection) so lists are not copied into public story documents.
- Enforce story owner, expiry, public/private account status, follower relationship, and Close Friends membership on the server side.
- Ensure Firestore query patterns are compatible with the rules; a client-side post-filter after a broad collection read is not secure.
- Keep story media access private as well as the Firestore metadata. A public Cloudinary URL remains accessible to anyone who obtains it, regardless of Firestore rules. If audience privacy is required, media delivery must also use an access-controlled design or explicitly acknowledge the limitation.

## Safety decision

No client code, production data, or production Firebase rules were changed for this inventory. Do not solve the current upload rejection by simply adding audience fields to the allowlist: that would not secure reads or media delivery. Complete a coordinated client/data/backend migration and emulator tests first.
