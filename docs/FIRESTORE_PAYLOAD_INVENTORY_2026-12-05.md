# Klyro Firestore payload inventory — 2026-12-05

Static inspection of `app/src/main/assets/index.html` against `firestore.rules`. This is not an emulator/runtime test. No production rules or app behavior were changed.

## User documents

| Operation | Client payload / changed fields | Assessment |
|---|---|---|
| Registration | `uid,name,username,pic,email,bio,isBlocked:false,verified:false,isAdmin:false,coins:1,created` | Matches current create allowlist; private email and security-sensitive fields are mixed into a broadly readable document |
| Profile edit | `name,pic,bio,username` | Matches owner update allowlist |
| Private toggle | `isPrivate` | Matches owner update allowlist |
| Close Friends save | `closeFriendsUids:[uid...]` | Rejected by current update allowlist |
| Presence | `lastActive`, `typingTo`, `typingAt` | Matches owner update allowlist |
| Coin reward/referral | `coins: increment(...)` | Rejected by current allowlist; correct to keep client balance writes denied |
| Admin moderation | `verified`, `isBlocked` | Only permitted with trusted Auth admin claim |

## Videos

| Operation | Client payload / changed fields | Assessment |
|---|---|---|
| Upload | `title,url,thumb,type,category,owner,ownerUid,ownerPic,likes:0,views:0,created` | Matches create allowlist |
| View | `views: increment(1)` | Currently allowed to any signed-in user; forgeable |
| Like/unlike | `likes: increment(+1/-1)` | Currently allowed to any signed-in user; forgeable and not tied to per-user state |
| Boost | `boostUntil` plus client coin debit | Video owner update is allowed, but the client-controlled boost and coin flow is not trustworthy |
| Rename profile | Updates owned videos with `owner,ownerPic` | Matches owner video update allowlist |
| Delete | Owner deletes video | Matches owner delete rule |

## Stories

| Operation | Client payload / changed fields | Assessment |
|---|---|---|
| Upload | `url,type,owner,ownerUid,ownerPic,created,visibility,closeFriendsUids` | Rejected: current create allowlist omits audience fields |
| Close Friends list | Stored on user doc as `closeFriendsUids` | Rejected by user update rule |
| Highlight | `highlighted` | Allowed for story owner |
| Archive/restore | `archived` | Allowed for story owner |
| Rename profile | Updates stories with `owner,ownerPic` | **Mismatch:** current story update allowlist permits `ownerPic` but not `owner`; the client silently catches this error |
| Delete | Owner deletes story | Matches owner delete rule |
| Story reply | Sends DM `type:'story_reply'`, `text`, `share:{url,type}`; also creates recipient notification | Message schema allowlist includes share/text, but type is not constrained; notification fields are allowlisted |

## Follow graph and requests

| Operation | Client payload / changed fields | Assessment |
|---|---|---|
| Public follow | `follower:currentUser.uid,following:profileUid,created` | Matches create rule |
| Unfollow | Deletes docs where current UID is follower | Matches delete rule |
| Private follow request | `from:currentUser.uid,to:profileUid,status:'pending',created` | Matches create rule |
| Follow-request notification | `to,from,fromUid,type:'follow_request',read:false,created` | Matches notification key allowlist |
| Accept request | Recipient creates follow edge with `follower:d.from`, then deletes request | **Mismatch:** follows create requires follower to be the authenticated user, but the recipient is writing on behalf of requester; acceptance flow fails |
| Accept notification | `type:'follow'` | Matches notification key allowlist |

## Notifications

Observed client types: `follow_request`, `follow`, `like`, `comment`, `story_reply`.
- Create fields: `to,from,fromUid,type,read,created`, with story reply adding `message`.
- Recipient marks `read:true`.
- Current key allowlist permits these fields, and recipient-only read/update behavior matches the basic flow.
- Current create rule does not verify that the referenced follow/like/comment/story event exists; notification spam or false notifications may be possible. Consider trusted creation or event-bound validation.

## Messages

Common defaults: `from,to,type:'text',text:'',created,read:false,reaction:null,replyTo:null`.

Observed payload variants:
- Text: default fields; `replyTo` may be null or object `{id,text,from}`.
- Image: `type:'image',text:secureUrl`.
- Voice: `type:'voice',text:secureUrl,duration:seconds` — **rejected** because `duration` is not in current create allowlist.
- Video share: `type:'video_share',text:caption,share:{id,title,owner,url,thumb}`.
- Story reply: `type:'story_reply',text,share:{url,type}`.
- Call summary: `type:'call',text`.
- Request state markers: `type:'request_accepted'` and `type:'request_ignored'`, empty text and read true.

Observed updates:
- Recipient sets `read:true`.
- Participant sets `reaction` to one of a small emoji set or null.
- Sender deletes message.

Current message rules permit the base keys except `duration`, but do not constrain the type enum, required fields by type, URL schemes, string lengths, duration bounds, nested object shapes, or reply/share ownership. The exact payloads above must be represented in strict type-specific validators before changing rules.

## Calls

- Create: `from,to,type,status:'ringing',offer:{type,sdp},created`.
- Accept: recipient updates `status:'accepted'` and `answer:{type,sdp}`.
- Reject: recipient updates `status:'rejected'`.
- End/miss: either participant updates status.
- Caller writes a DM call summary after the call.
- Current call rule checks participants and affected keys, but does not strictly constrain audio/video type, offer/answer map shape, SDP size, or state transition history.

## Additional issues to resolve before release

1. Story profile-name propagation fails because the client updates `owner`, but the story rule omits that field.
2. Private account and Close Friends reads are not protected server-side by the current public story/video reads.
3. User documents contain private fields such as email and Close Friends membership while all signed-in users can read the collection.
4. Follow-request acceptance must move to a trusted operation or use a different verifiable workflow.
5. Notification creation should be linked to a real event or handled by trusted code.
6. Video counters and coin rewards/boosts must not be trusted to client writes.
7. The source has no evidenced group-chat schema; do not add group messages to the current `from/to` one-to-one model.

## Decision

Keep production rules unchanged. Use this inventory to write emulator tests and make coordinated client/backend changes. Do not simply add missing fields to allowlists: audience enforcement, identity checks and state validation are required.
