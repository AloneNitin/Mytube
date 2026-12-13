# Klyro staff access matrix

All privileged callable functions validate Firebase Auth custom claims on the server. Hiding a screen in the Android app is not an authorization boundary.

| Role | Callable access in this release | Explicitly unavailable |
| --- | --- | --- |
| owner | Platform flags, announcements, owner overview, user moderation, staff-role assignment, report queue/review, owner audit history | Password access and private message/call content |
| moderator | Report queue and report decisions only | Platform flags, announcements, user moderation, staff-role assignment, owner overview, owner audit history |
| admin | No new owner-console callable permissions are granted by the staff-role assignment flow | Owner bootstrap, owner-only callables, staff-role assignment, owner audit history |
| support | No support callable tools are enabled yet | All owner-console callables and report decisions |

## Important compatibility note

The existing Firestore rules still recognize the trusted `admin` custom claim for legacy admin-readable resources (including existing user/report rules). This change does not broaden those rules or treat the `moderator` and `support` claims as admin. The report-only moderator capability is enforced by the callable backend, not by client UI state.

## Moderator report workflow

- `getKlyroOwnerReportQueue` returns a bounded list of report metadata.
- `reviewKlyroReport` accepts only `reviewed`, `resolved`, or `dismissed` decisions.
- Report state and its audit event are written in one Firestore transaction.
- The audit event records actor UID and role. Owner audit-history access remains owner-only.

## Rollout requirements

- Assign roles only through the owner-only staff-role callable.
- Ask staff to refresh their Firebase ID token after a role change.
- Do not deploy Firebase Functions or Firestore rules from this code change automatically.
- Add support/admin callable capabilities only with a named action allowlist, server-side authorization, audit logging, and tests for every allowed and denied role.
