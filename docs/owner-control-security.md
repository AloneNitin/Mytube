# Klyro Owner Control Security

## Product behavior
- The ordinary Klyro app remains a normal social app for every account.
- Owner privileges are not exposed as a public profile badge or ordinary navigation item.
- The owner console must be a separate, authenticated management surface and must re-check Firebase custom claims on every privileged operation.
- Hiding a route or button is presentation only; authorization is enforced by callable functions and Firestore rules.

## Roles
- `owner`: one founder-controlled platform owner; provisioned out-of-band with the Admin SDK.
- `admin`: trusted staff with the existing admin moderation capabilities.
- `moderator` and `support`: reserved least-privilege roles; they do not satisfy the Firestore admin predicate.
- `user`: no staff custom claims.

## Provisioning
1. Verify the founder's Firebase Auth UID in the Firebase console.
2. In a trusted environment with Firebase Admin SDK credentials, run:
   `KLYRO_OWNER_UID=<verified-uid> npm run bootstrap:owner`
3. Never put service-account credentials or the owner UID in Android/web client source.
4. The owner signs out and signs back in to refresh the ID token claims.
5. Do not run this against production until the Firebase project and UID have been independently verified.

## Staff management
- `setKlyroStaffRole` is callable only by a token carrying `klyroRole=owner`.
- It can assign admin, moderator, support, or remove a staff role.
- It refuses self-demotion and refuses to alter an existing owner account.
- Every successful role change writes an append-only server-side record to `owner_audit_logs`.
- Firestore rules permit only the owner to read audit records; clients cannot create, update, or delete them.

## Explicitly not included
- No hidden access to private DMs, calls, passwords, or authentication credentials.
- No client-side self-promotion or trust in editable `users.isAdmin` fields.
- No automatic production deployment or Firebase custom-claim assignment.
- A dedicated owner dashboard UI and moderation workflows still require implementation and testing.
