# Legacy DM Request Migration Plan

Status: design only. No production messages or request documents were changed.

## Why this is needed

The current client historically represented request decisions with ordinary messages whose types were `request_accepted` and `request_ignored`. The hardened client now uses deterministic `dm_requests/{fromUid}_{toUid}` documents. It deliberately refuses to convert a legacy marker into an accepted request on the client: a client-authored marker is not sufficient proof that the recipient made a valid decision.

As a result, legacy conversations without a request document may be visible but cannot safely resume sending until migrated. Do not weaken the message rules or auto-create accepted request documents from client code to work around this.

## Required migration properties

1. Run with trusted server-side Admin SDK credentials only; never ship credentials in the Android app, web assets, or repository.
2. Default to dry-run. The first run must produce a report and perform zero writes.
3. Be idempotent: a repeated run must not change an already migrated decision.
4. Never grant access based only on a marker message authored by the original sender.
5. Preserve direction. `from` is the person who initiated the request; `to` is the intended recipient.
6. Ambiguous, conflicting, malformed, or incomplete histories must be reported for manual review and left untouched.
7. Do not delete or rewrite legacy messages as part of request-state migration.
8. Do not deploy rules or run against production until the owner explicitly approves a reviewed migration and backup.

## Conservative classification

For each distinct unordered pair of user IDs, inspect the complete relevant message history in chronological order and classify each direction independently.

| Evidence | Dry-run classification | Automatic action |
|---|---|---|
| No request markers and no deterministic request doc | Legacy state unknown | None |
| A valid initial message from A to B, with no later valid recipient decision | Pending candidate | None by default; report only |
| A recipient-authored acceptance marker from B after A's initial request, with no later ignore marker and no conflicting history | Accepted candidate | Require explicit migration policy approval before writing |
| A recipient-authored ignore marker from B after A's initial request, with no later acceptance marker | Ignored candidate | Require explicit migration policy approval before writing |
| Markers authored by the requester, impossible ordering, multiple conflicting decisions, malformed IDs, or missing participants | Ambiguous | Never auto-migrate |
| Existing deterministic request document | Already migrated | Validate and leave unchanged |

The classification above is intentionally conservative. If the legacy client allowed a sender to forge or create a marker that appears recipient-authored, marker authorship alone may still be insufficient. Before enabling automatic accepted-state migration, inspect the old client code and historical write rules to establish whether a recipient-only write guarantee actually existed at the time those messages were created. If it did not, accepted candidates must remain manual-review cases.

## Proposed implementation stages

### Stage 1 — read-only audit
- Use a dedicated Admin SDK script with an explicit project ID allowlist.
- Require an explicit `--dry-run` flag; reject unknown projects.
- Read messages in bounded pages and group by canonical pair without assuming random document IDs encode participants.
- Report counts and document IDs for pending, accepted, ignored, ambiguous, and already-migrated pairs.
- Avoid printing message bodies, email addresses, phone numbers, or media URLs.
- Export the report to a local file that is not committed to Git.

### Stage 2 — independent review
- Review the old client implementation and the production rules history for marker write permissions.
- Compare audit samples against known test accounts and user-confirmed outcomes.
- Decide whether any class of legacy history is strong enough to migrate automatically. If evidence is insufficient, preserve it as manual review.

### Stage 3 — controlled write mode (not implemented)
- Only after explicit approval, accept a separate `--apply` flag and require a second confirmation of the exact Firebase project.
- Use create-if-absent semantics for `dm_requests/{fromUid}_{toUid}`; never overwrite an existing decision.
- Write only the exact allowed schema: `from`, `to`, `status`, `created`, and for resolved requests `resolvedBy`, `resolvedAt`.
- Re-read and validate the source evidence immediately before each write.
- Record an audit log of migrated request document IDs and source message IDs, without message content.
- Stop on any unexpected existing document or write conflict.

### Stage 4 — client recovery
- Add a clear legacy-conversation state in the UI so users understand why sending is unavailable.
- Provide a safe support/recovery path for ambiguous histories; do not silently treat them as accepted.
- Test both directions, ignored requests, repeated decisions, and users with multiple legacy chats using emulator fixtures before release.

## Current safeguards and limitations

- New requests are created transactionally with the first message.
- Only the recipient can transition a pending request to accepted or ignored.
- The sender cannot resolve their own request, reopen an ignored request, or send additional messages while the request remains pending.
- Legacy marker messages cannot authorize new messages under the candidate rules.
- Emulator tests and Android CI pass for the latest regression suite; this does not prove production migration safety or physical-device behaviour.
- Production Firebase rules have not been deployed or changed by this work.
