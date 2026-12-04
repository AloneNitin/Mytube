# Klyro Direct Message Payload Inventory

Reviewed: 2026-12-05
Source: `app/src/main/assets/index.html` messaging implementation.

## Scope

This is a source-level inventory of the current client message writes and updates. It is not a proposed permissive rules file. Keep production rules unchanged until the complete schema, query behavior, and trusted-operation design are tested together.

## Common message fields

The `push(to, fields)` helper creates a message with these defaults:

| Field | Default | Purpose |
|---|---|---|
| `from` | authenticated user's UID | Sender |
| `to` | supplied recipient UID | Recipient |
| `type` | `text` | Message discriminator |
| `text` | empty string | Text or current media URL/summary |
| `created` | `Date.now()` | Client timestamp in milliseconds |
| `read` | `false` | Recipient read state |
| `reaction` | `null` | Single emoji reaction |
| `replyTo` | `null` | Optional quoted-message snapshot |

The helper uses `Object.assign(defaults, fields)`, so a caller can override defaults. Firestore rules must validate actual resulting values and must not trust the client-supplied sender or timestamp.

## Observed message types

| Type | Extra fields | Observed use |
|---|---|---|
| `text` | `text`, optional `replyTo` | Normal text message |
| `image` | `text` contains Cloudinary secure URL | Photo attachment |
| `voice` | `text` contains Cloudinary secure URL; `duration` is integer seconds | Voice recording |
| `video_share` | `text`; `share:{id,title,owner,url,thumb}` | Shared Klyro video |
| `story_reply` | `text`; `share:{url,type}`; optional `replyTo` only if sent through generic helper | Reply to a story |
| `call` | `text` contains call summary/duration | Caller-side call history message |
| `request_accepted` | `text:''`, `read:true` | Internal request-state marker |
| `request_ignored` | `text:''`, `read:true` | Internal request-state marker |

The current UI also writes these mutable fields after creation:

- `read`: recipient marks incoming messages read.
- `reaction`: a participant sets or clears one emoji.
- `delete`: sender can unsend their own message.

Reply snapshots currently contain `{id,text,from}`. They are copied from the referenced message; they are not a live reference.

## Security implications

1. **Sender identity:** require `from == request.auth.uid` at create time. Do not allow a client to impersonate another sender.
2. **Recipient:** require a non-empty recipient UID and prevent self-messaging unless product policy explicitly supports it.
3. **Type allowlist:** accept only the eight observed type values above. Unknown values must fail closed.
4. **Type-specific payloads:** validate exact keys and value types per message type. For example, voice messages need a bounded positive integer `duration`; video shares need a constrained `share` map; internal request markers need restricted semantics.
5. **Immutable fields:** after creation, clients must not change `from`, `to`, `type`, `created`, `text`, `share`, `duration`, or `replyTo` through generic updates.
6. **Read updates:** only the recipient should be able to change `read` from false to true. A sender should not be able to mark the recipient's message as read.
7. **Reaction updates:** both participants may need reaction access, but only the `reaction` field should change and the value should be null or an approved emoji.
8. **Unsend:** current client deletes only messages sent by the current user. Rules should restrict delete to the sender and consider retention/moderation requirements.
9. **Internal markers:** `request_accepted` and `request_ignored` are currently ordinary client-created messages. This is not a strong authorization model for request acceptance/ignore. A recipient-side trusted operation or carefully validated request-state document is needed before making these markers authoritative.
10. **Cloudinary URLs:** HTTPS URL shape alone does not prove that a file is safe, belongs to the sender, or is a valid image/audio asset. Validate uploads and content limits at the upload/backend layer as well.

## Current known compatibility failure

The current Firestore create allowlist rejects the `duration` field on `voice` messages. The emulator test documents this mismatch. Do not fix it by broadly allowing arbitrary message fields; first implement a strict type-specific schema and update the client and rules together.

## Required next implementation steps

- Decide whether to keep `text` as the media URL field or migrate attachments to explicit `mediaUrl` and metadata fields. Prefer a coordinated migration rather than changing only the rules.
- Define exact bounds for text length, URL length, voice duration, share-map keys, and reply snapshot fields.
- Decide whether call history should remain in `messages` or use a separate call-history collection.
- Move request acceptance/ignore state to a model where the recipient can act only on a real pending request from the intended sender.
- Add emulator allow/deny tests for each type, malformed payload, unauthorized update, and participant boundary before activating strict message rules.

## Safety decision

No application code, production data, or production Firestore rules were changed as part of this inventory. This document is preparation for a later coordinated migration, not authorization to deploy new rules.
