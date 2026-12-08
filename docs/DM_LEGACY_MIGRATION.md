# Legacy Direct Message Migration Plan

Status: **DESIGN ONLY — no production data has been read or changed.**

## Why a migration is needed

New direct-message writes are authorized by deterministic
`dm_requests/{senderUid}_{recipientUid}` documents. A first message and its
pending request are created atomically. Later messages require an accepted
request. Old conversations may contain only message documents and historical
`request_accepted` / `request_ignored` marker messages, without a request
document.

The current client deliberately refuses to convert a legacy conversation into
an accepted request. A marker message is not sufficient proof of consent:
legacy clients could have written it, it may be stale, or it may conflict with
later messages.

## Required migration safeguards

1. **Do not infer acceptance from conversation existence.** A message history
   proves contact, not that both parties consented to continue messaging.
2. **Do not infer acceptance from a marker alone.** A historical
   `request_accepted` marker is ambiguous unless its provenance and chronology
   can be independently verified.
3. **Preserve ignored decisions.** If either participant has a credible
   unresolved ignore/rejection signal, do not migrate the pair to accepted.
4. **Use deterministic pair IDs.** Store at most one request per direction:
   `{fromUid}_{toUid}`. Never trust a client-provided status or resolvedBy.
5. **Use a trusted Admin SDK process only.** A future migration must run in a
   controlled server/administrative environment, never in the Android app or
   browser. Do not commit service-account keys or credentials.
6. **Dry-run first.** Produce counts and a redacted classification report;
   do not print message bodies, media URLs, phone numbers, tokens, or other
   private content.
7. **Require explicit policy for ambiguous pairs.** The safe default is to
   leave the pair unmigrated. Users can re-establish contact through the
   normal new request flow.
8. **Make writes idempotent and conflict-safe.** Before any write, re-read the
   request document in a transaction and skip existing documents. Never
   overwrite an existing pending, accepted, or ignored decision.
9. **Back up and stage.** Test against a sanitized export or emulator first.
   Record the exact code version, counts, and rollback plan before a production
   run. A rollback must not erase user decisions created after migration.
10. **Obtain explicit owner approval.** No production migration or Firestore
    deployment is authorized by this plan.

## Conservative classification

| Legacy evidence | Proposed action |
| --- | --- |
| No history | Do not create a request |
| Incoming message(s), no reliable acceptance evidence | Leave unmigrated; use a fresh request |
| Only an old acceptance marker | Leave unmigrated pending provenance review |
| Ignore/rejection marker or conflicting signals | Do not migrate as accepted |
| Existing deterministic request document | Preserve it; never overwrite |
| Both participants explicitly re-consent through the current flow | Use the current request/accept flow, not a legacy backfill |

## Validation before implementation

- Inventory every legacy marker format and the exact client versions that
  emitted it.
- Confirm whether historical records contain trustworthy server timestamps
  and immutable audit provenance. Client timestamps alone are not proof.
- Test mixed old/new data, duplicate pairs, missing participants, deleted
  accounts, and pre-existing request documents.
- Add emulator tests for every classification and conflict outcome.
- Review privacy, retention, and user-notification requirements.

## Current behavior

The app can send a new one-message request, accept or ignore a new request,
and exchange messages after acceptance. Legacy conversations without a
deterministic request document may remain read-only until a safe migration or
fresh re-consent path is available.

## Deployment boundary

This document does not deploy `firestore.rules`, change Firebase production
data, provision admin claims, or authorize a paid service. See
[Firestore Rules Deployment Checklist](FIRESTORE_RULES_DEPLOYMENT.md).
