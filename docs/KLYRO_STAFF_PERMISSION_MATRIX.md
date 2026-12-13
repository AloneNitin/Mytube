# Klyro Staff Permission Matrix

This document defines least-privilege staff access for the Klyro Owner Console. It is a product/security specification, not proof that each permission is already enforced in production.

## Role hierarchy

- **Owner**: one bootstrap-provisioned account; full platform administration. Owner identity cannot be changed by staff tools.
- **Admin**: operational platform controls explicitly granted by the Owner; cannot grant Owner access, change ownership, or edit Owner security settings.
- **Moderator**: review user-submitted reports and take only approved moderation actions. No staff management, billing, exports, or global settings.
- **Support**: view limited account-support metadata and record support outcomes. No content removal, account suspension, private message/call access, or role management.
- **User**: ordinary product access; no console access.

## Permission matrix

| Capability | Owner | Admin | Moderator | Support |
|---|---:|---:|---:|---:|
| View platform health aggregates | Yes | Yes, if granted | No | No |
| Read moderation queue | Yes | Yes, if granted | Yes | No |
| Resolve/dismiss reports | Yes | Yes, if granted | Yes | No |
| Suspend/restore accounts | Yes | Yes, if granted | No by default | No |
| Assign/remove staff roles | Yes | No | No | No |
| Change global feature flags | Yes | Allowlisted only | No | No |
| Publish platform announcements | Yes | If granted | No | No |
| View audit history | Full | Own actions only, if granted | Own actions only, if granted | Own actions only, if granted |
| View private messages, calls, passwords, or authentication secrets | No | No | No | No |
| Change Owner identity or bootstrap | No self-service | No | No | No |

## Enforcement requirements

1. Enforce every permission in callable/server-side code; hiding Android controls is not authorization.
2. Derive actor UID and role from verified Firebase Auth claims on the server. Never accept actor UID or role from client payloads.
3. Use explicit allowlists per callable action. Default deny unknown roles, actions, and malformed inputs.
4. Keep Owner bootstrap separate from normal staff-role management. Never allow Admin, Moderator, or Support to grant Owner.
5. Record actor UID, action, target UID/report ID, timestamp, outcome, and a request correlation ID in append-only audit records. Do not log message bodies, call contents, passwords, tokens, or unnecessary personal data.
6. Require a reason for account-impacting moderation actions. Prefer confirmation and reversible suspension over permanent deletion.
7. Apply rate limits and idempotency to sensitive callables; prevent self-suspension and self-role escalation.
8. Test each callable with Owner, Admin, Moderator, Support, ordinary user, unauthenticated caller, and forged client claims.
9. Firestore rules must deny direct client writes to staff roles and audit records. Admin SDK writes must be guarded by callable authorization.
10. Deploy only after emulator tests and review of the actual deployed Firebase project and Owner UID.

## Release gate

The console is not production-ready until server-side enforcement, emulator tests, Android UI gating, audit integrity, and a verified Owner bootstrap have all been checked. A passing Android build alone does not prove backend authorization.
