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


## Follow-up source-to-candidate compatibility review (2026-12-05)

Source inspected at commit `7490118a4a871b63eebb8b36dff13fd84f7dc9bd`; candidate rules inspected at `0692053ca809c238d6168106580a964c2b3ef802`.

### Observed call-site values

- The shared `push(to, fields)` helper defaults `read:false`, `reaction:null`, and `replyTo:null`; the request-accepted and request-ignored marker call sites override `read:true`, matching the candidate's initial read-state distinction.
- Voice send passes `type:'voice'`, a Cloudinary URL in `text`, and recorded `duration` seconds. The candidate requires duration from 1 through 300; the actual client recorder's maximum duration and cancellation path still need device validation.
- Video share passes all five candidate share keys: `id,title,owner,url,thumb`; each is currently serialized as a string with empty-string fallbacks for optional display/media values.
- Story reply passes `share:{url,type}`; its type is taken from the story and defaults to `image`. Confirm all persisted legacy story type values are only `image` or `video` before rollout.
- Image messages put the Cloudinary URL in `text`; call-history messages are also plain `call` type messages with a summary string. Neither needs a separate top-level media field in the current client.

### Candidate-rule hardening still required

The candidate rules' broad key allowlist and current validators are a useful prototype, but not yet a final strict type schema:

- `replyTo` is allowed but its map keys, types, string lengths, and referenced message relationship are not validated.
- Text and URL string lengths are not bounded. Cloudinary URL syntax alone would not establish asset ownership or content safety.
- Reaction is only checked as null or string; it is not constrained to an approved emoji/value set or length.
- The current generic share validator does not explicitly prohibit a `share` field on unrelated message types. Non-voice types are not required to omit `duration` either.
- The marker message types are still client-created. Their presence must not become the authoritative follow-request state transition; validate the pending request and perform acceptance/ignore as a trusted or otherwise tightly constrained operation.
- The client currently stores media URLs inside `text`; changing to explicit attachment fields requires a coordinated client and rules migration.

Add emulator allow/deny tests for malformed reply snapshots, oversized text/URLs, invalid reactions, unexpected type-specific fields, and unauthorized marker creation before treating the candidate message rules as release-ready. No production rules or client message code were changed in this review.


## DM source details verified after the compatibility review (2026-12-05)

The current Android WebView client source at the latest inspected default-branch revision confirms these additional exact contracts:

- Text send trims the input and rejects messages longer than **2,000 characters** in the UI. The candidate rules should enforce the same maximum; UI validation alone is not a security boundary.
- Reply snapshots are either `null` or a map with exactly `id`, `text`, and `from`. The client copies the referenced message ID, a display snapshot (image messages become `📷 Photo`), and sender UID. Candidate validation should enforce exact keys, string types, and bounded lengths. It cannot prove the referenced message exists or is visible without an additional relationship/read check.
- The six reaction values currently offered by the UI are `❤️`, `😂`, `😮`, `😢`, `😡`, and `👍`; the UI toggles a selected value back to `null`. Candidate rules can safely allow only this set or null without reducing current picker functionality.
- Voice recording duration is rounded to seconds and has no client-side maximum-duration stop. Candidate rules currently cap it at 300 seconds. The UI must be updated to stop or reject recordings beyond five minutes, or the server rule and product limit must be deliberately aligned before rollout.
- The app enforces the 2,000-character text limit only in the text-send function; image, voice, call, share, and marker payloads use the same shared `text` field with different content. A type-aware schema must preserve those legitimate values while bounding all strings.
- No app source was changed during this inspection. This is source evidence for the next candidate-rule/test change, not a production migration.
