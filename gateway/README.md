# Klyro Gateway (development scaffold)

This Worker is a non-production scaffold for server-signed Cloudinary uploads.

## Implemented
- Automated unit tests for canonical signature ordering and media preflight validation. CI runs both typechecking and tests.
- Firebase Auth ID-token signature verification against Firebase Secure Token public certificates.
- Strict Firebase project issuer/audience checks and RS256-only validation.
- Origin allowlist and no-store responses.
- User-scoped authenticated Cloudinary upload signature generation.
- Resource/MIME/declared-size preflight.
- Delivery endpoint fails closed with HTTP 501; it does not pretend to authorize private media.

## Required secrets (set with Wrangler; never commit)
```sh
npx wrangler secret put CLOUDINARY_API_SECRET
```

The API key and cloud name are non-secret Cloudinary identifiers; the API secret is secret.

## Local setup
```sh
npm install
npm run typecheck
npm test
npm run dev
```

Set a local secret with `npx wrangler secret put CLOUDINARY_API_SECRET` only after logging into the intended Cloudflare account. Do not deploy until the owner has reviewed the account, domain, free-plan limits, and secrets.

## Critical rollout requirements
1. Configure a Cloudinary signed-upload policy/preset with authenticated delivery and hard upload limits. Client-reported file size is not a security boundary.
2. Integrate the app to call this endpoint with `currentUser.getIdToken()`, then upload using returned signed fields. Remove unsigned preset use for private content only after the authenticated path is tested.
3. This Worker does not yet check Firestore audience eligibility for delivery. `/v1/media/delivery-url` intentionally returns 501.
4. Firebase token revocation/disabled-user checks are not implemented; Firebase ID tokens can remain valid until expiry. Add revocation checks before production.
5. Add rate limiting (Cloudflare Rate Limiting or a correctly configured storage binding) before exposing upload signatures publicly.
6. Configure allowed production origins after confirming the actual deployed domains.
7. Add emulator and Cloudinary test-account coverage before production.
8. Never use this endpoint as a replacement for Firestore Security Rules.

## Not deployed
No Cloudflare account was accessed, no secrets were set, and no production resources were changed.
