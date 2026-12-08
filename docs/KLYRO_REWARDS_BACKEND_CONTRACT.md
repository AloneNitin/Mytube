# Klyro rewards and creator-ledger backend contract

**Status:** design contract only. No Cloud Functions are deployed, no reward ledger is active, and no live Firebase configuration or data has been changed.

This document defines the security boundary that must exist before Klyro enables coin rewards, boosts, creator gifts, subscriptions, or payouts.

## 1. Non-negotiable trust boundary

- The Android/WebView client is untrusted. It may request an operation, but it must never choose an authoritative balance or write a reward event.
- Clients must not create, update, or delete reward ledger entries, balances, payment records, creator subscription records, gift records, or payout records.
- Only authenticated server code using the Firebase Admin SDK may issue or spend coins. Admin SDK bypasses Firestore Security Rules, so server IAM, code review, input validation, and audit logging are mandatory.
- Never ship service-account credentials, payment secrets, webhook secrets, or private signing keys in the APK, HTML bundle, or repository.
- Keep the existing deny-all client rules for monetization collections. Do not loosen them to make a client feature appear functional.

## 2. Suggested data model

Use server-owned collections (names are proposals; confirm schemas before implementation):

- `users/{uid}`: existing profile data. If a cached coin balance is added, it is a server-maintained projection, not an authority clients can edit.
- `coin_ledger/{eventId}`: immutable event record with `uid`, `type`, signed `amount`, `reason`, `sourceId`, `createdAt`, and an idempotency key. Never allow client writes.
- `reward_claims/{claimId}`: server-created claim state and eligibility evidence. Deterministic IDs prevent repeated claims.
- `creator_balances/{uid}`: server-maintained creator earnings projection, separate from spendable user coins.
- `creator_gifts/{giftId}`, `creator_subscriptions/{subscriptionId}`, `payments/{paymentId}`, and `payouts/{payoutId}`: server/provider-owned records, not client-authored.

A ledger event is the durable accounting record. A displayed balance is a projection that can be reconciled from ledger entries. Do not mix virtual promotional coins, purchased coins, creator earnings, and withdrawable money into one balance.

## 3. Idempotent reward issuance

Every callable endpoint must:

1. Verify Firebase Authentication and derive the UID from the verified auth context; never trust a UID supplied in request data.
2. Validate App Check where supported and enforce request size, rate limits, and per-user eligibility.
3. Validate the underlying event on the server. An upload reward requires a server-observed eligible published post, not a client toast or local flag. A referral reward requires server-verifiable referral and qualification evidence. A daily reward uses a documented timezone/day-boundary policy.
4. Derive or validate a deterministic claim/event ID from the eligible source. A repeated request must return the original outcome or a clear already-claimed response, not create another credit.
5. In one Firestore transaction, read the claim/event and current balance, reject duplicates, validate limits, write the immutable ledger event and claim, and update the balance projection.
6. Return the authoritative balance and event ID only after the transaction commits.

Do not trust client timestamps, client-supplied amounts, local storage, or a client-generated “success” state.

## 4. Spending coins and boosts

- Server validates the authenticated owner, target post, allowed boost product, duration, price, and account eligibility.
- A single transaction checks sufficient spendable balance, writes a negative ledger event, and creates the boost job/order.
- A unique operation ID prevents duplicate spending on retries.
- Boost delivery must be a separate, observable job with pending/active/failed/refunded states. Failed delivery requires an auditable compensating ledger entry; never edit or delete the original ledger event.
- The client must not decrement a balance optimistically and treat that as proof of purchase.

## 5. Payments, subscriptions, gifts, and payouts

These are separate from free promotional rewards.

- Enable paid coin purchases or subscriptions only after a compliant provider and server-side receipt/webhook verification are selected and tested.
- Verify provider signatures, product IDs, currency, amount, transaction state, environment, and replay protection on the server.
- Never credit value based only on an Android client callback or a success screen.
- Gifts must atomically debit the sender and record the gift/creator credit under one idempotent transaction.
- Creator earnings and payouts require separate accounting, eligibility, identity/tax/legal checks as applicable, provider reconciliation, and auditable payout states.
- Do not represent virtual coins as cash or promise withdrawal until a compliant payout system is actually operating.

## 6. Access control and privacy

- Keep client read access narrowly scoped to the signed-in user's own ledger and balance, if those read paths are enabled. Do not expose other users' private transaction histories.
- Server-owned collections remain client write-denied. Creator balances and payout records should not be publicly readable.
- Use custom claims/IAM for administrative operations; never trust an `isAdmin` field in a user-editable profile.
- Log privileged adjustments with operator identity, reason, timestamp, and reference. Require a separate audited correction event instead of rewriting history.

## 7. Required tests before release

Run Firebase Emulator Suite tests for at least:

- Anonymous and unrelated users cannot read private ledger/balance records.
- All clients are denied writes to ledger, claims, balances, gifts, subscriptions, payments, and payouts.
- Repeated identical claim requests credit exactly once.
- Concurrent duplicate claims cannot double-credit.
- Two simultaneous spends cannot overspend a balance.
- Failed boost delivery produces a compensating refund event without deleting the original spend.
- Invalid, expired, replayed, or mismatched payment webhooks never credit value.
- Referral and upload rewards require server-verified qualifying evidence.
- User A cannot inspect or spend User B's balance.
- Admin operations require trusted server authorization and produce audit records.

## 8. Free-tier and rollout gate

The current repository configures Firestore and Hosting but has no Cloud Functions configuration or Functions runtime. Do not add a deployable backend or enable paid flows until the runtime, billing requirements, and a free-tier-compatible operating plan have been checked against current Firebase documentation and the user's budget preference.

Recommended rollout:

1. Keep rewards and paid actions visibly unavailable in the client.
2. Agree the exact reward policy and data schema.
3. Select a backend runtime and verify current pricing/billing requirements.
4. Implement server endpoints and emulator tests in a development environment.
5. Review security rules, App Check, IAM, abuse controls, and privacy implications.
6. Obtain explicit approval before any live Firebase deployment.
7. Enable one feature at a time with monitoring, reconciliation, and a rollback plan.

**No production deployment is authorized by this document.**
