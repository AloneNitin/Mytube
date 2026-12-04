# Firestore Rules Deployment Checklist

Status: **NOT READY TO DEPLOY** (rules are committed only; they have not been deployed or emulator-tested).

## Verified source-to-rules findings

- The signup flow creates a `users` document with `uid`, `name`, `username`, `pic`, `email`, `bio`, `isBlocked`, `verified`, `isAdmin`, `coins`, and `created`. This matches the current create allowlist.
- Login searches `users` by `uid`, so existing random document IDs are expected. Admin authorization must not rely on a document ID matching the Auth UID.
- Comments are now created with `authorUid`; older comments created before this change may not have it and therefore cannot be owner-deleted under the new rule.
- Notifications are queried by `to` and created with `to`, `from`, `fromUid`, `type`, `read`, and `created`; these match the current notification rule shape.
- Video and story creation fields match the current allowlists.
- The client currently increments user coin balances directly. Sources include video upload rewards, view rewards, delayed coin flushes, and referral bonuses. The rules intentionally block these updates because a client must not be trusted to mint currency.
- Video likes and views are still client-updated. Current rules permit these counter updates, but they are not abuse-resistant: clients may attempt arbitrary counter values/deltas. A trusted transaction endpoint is needed before treating counts as tamper-proof.

## Required before deployment

1. Audit every remaining collection write/read (messages, DMs, calls, live streams, payments, saved items, and admin operations) against the exact runtime document fields and query patterns.
2. Migrate all coin grants, referral awards, boosts, and balance deductions to trusted server-side logic. Until then, deploying these rules will cause coin-related actions to fail. Do not loosen the rules to let clients edit balances.
3. Create and test a trusted admin-claim provisioning procedure. The app now checks the Firebase Auth custom claim `admin`; no client-side `isAdmin` field may grant admin privileges. Never put an Admin SDK service-account key in the repository or Android app.
4. Decide how public creator profiles are separated from private user fields. Current rules require authentication to read user documents because they contain email and account/security fields.
5. Backfill or otherwise handle legacy comments without `authorUid` if users need to delete their old comments.
6. Run Firebase Emulator Suite security-rule tests for signed-out, normal-user, owner, recipient, participant, and admin cases. Include both allowed and denied operations and test query behavior.
7. Review Cloudinary upload preset restrictions separately. Firestore rules do not secure direct Cloudinary uploads.

## Free-tier / cost guardrail

No billing upgrade, paid service, Firebase deployment, or production data migration is authorized by this checklist. Do not enable Blaze billing or purchase a TURN relay, payment service, or other paid dependency without the owner's explicit approval.

## Deployment gate

Only deploy after the schema audit, trusted coin/admin implementation, and emulator tests pass. A successful Android Gradle build does not validate Firestore rules.
