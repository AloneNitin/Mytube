# Klyro Staff Permission Matrix

This document distinguishes permissions currently implemented in callable backend code from future permissions that are not enabled. Client-side screen visibility is not an authorization boundary.

## Implemented server-side permissions

| Capability | Owner | Admin | Moderator | Support |
| --- | --- | --- | --- | --- |
| Platform flags and announcements | Yes | No | No | No |
| Owner overview and audit history | Yes | No | No | No |
| Read/review report queue | Yes | No | Yes | No |
| Suspend/restore account profile | Yes | Yes | No | No |
| Verify/unverify account profile | Yes | No | No | No |
| Exact-UID support account status lookup | Yes | No | No | Yes |
| Record structured support outcome | Yes | No | No | Yes |
| Assign/remove staff roles | Yes | No | No | No |
| Read private messages/call content, passwords, or auth secrets | No | No | No | No |

## Support tool privacy limits

- Support lookup requires an exact Firebase Auth UID; there is no unrestricted user directory search.
- Returned fields are limited to UID, Auth-disabled state, active/suspended status, whether a unique profile exists, and verification state.
- Email address, phone number, display name, private profile fields, messages, calls, passwords, tokens, and payment details are not returned.
- Every lookup is audit logged with actor UID, target UID, and role.
- Support outcomes use fixed categories and outcomes. No free-text note is accepted, reducing accidental storage of sensitive user information.
- Support cases and their audit entries are created atomically. Support cannot suspend, verify, or remove content.

## Current role enforcement

1. Owner-only callables validate the Firebase Auth `klyroRole=owner` custom claim on the server.
2. Admin account moderation is limited to `suspend` and `restore`; verification remains Owner-only.
3. Moderator access is limited to report queue and report decisions.
4. Support access is limited to exact-UID account status lookup and structured support-case recording.
5. Unknown roles and unauthenticated requests fail closed in the shared role policy.
6. Role assignment remains Owner-only. No staff role can grant Owner.
7. Report decisions and support-case outcomes write audit records with actor UID and role.
8. Firebase Admin SDK callables bypass Firestore client rules, so authorization must remain inside every callable.

## Important rollout notes

- These changes are committed to the GitHub branch; they are not proof of deployment to the production Firebase project.
- Firestore rules still contain legacy admin access paths. Do not interpret this callable matrix as a complete audit of every legacy Firestore read rule.
- Account suspend/restore currently updates the profile `isBlocked` field. It does not disable the Firebase Authentication account; app enforcement must also honor that profile state.
- Add more staff capabilities only with an explicit action allowlist, server-side authorization, audit logging, and allow/deny tests for every role.
- Never grant support or moderator access to private messages, calls, passwords, tokens, or payout data.
- Production rollout requires a verified Owner bootstrap, review of the intended Firebase project, emulator tests, and an explicit deployment decision.
