# Klyro Gateway + Firebase Connect (free-tier deployment plan)

## Decision

Use one Cloudflare Worker as the candidate shared edge service for:
1. Klyro's private-media signature/delivery API.
2. A remote MCP endpoint for the private Firebase Android Connect plugin.

This is a proposed architecture, not a deployed service. The user must own and authorize the Cloudflare account, domain/worker endpoint, Firebase project access, and Cloudinary credentials. Never paste secrets into chat or commit them.

## Why not deploy Firebase Functions immediately?

The existing repository does not contain a Functions service. Deploying Firebase/Google Cloud Functions requires enabling the relevant billing plan for the project; that conflicts with the user's ₹0/free-tier-only requirement unless the account's current plan and quotas are explicitly checked. Do not enable billing automatically.

Cloudflare Workers has a free plan with usage limits. Confirm current quotas, data residency, and any account-specific restrictions before production use. Do not promise zero cost at arbitrary traffic levels.

## Worker components

### A. Shared authentication layer
- Require HTTPS.
- Verify Firebase ID tokens using Google's published Secure Token signing keys and strict JWT checks: RS256, key ID, issuer `https://securetoken.google.com/<projectId>`, audience exactly `<projectId>`, expiry, subject.
- Cache public signing keys only according to Google's cache headers.
- For sensitive administrative Firebase operations, use explicit user OAuth authorization with least-privilege scopes. Never treat a normal app ID token as Firebase Admin authority.
- Apply per-user and per-IP rate limits; reject malformed/oversized JSON; redact all credentials and tokens from logs.

### B. Klyro private media endpoints
- `POST /v1/media/upload-signature`: validate Firebase identity; allowlist image/video; cap file size; generate owner-scoped public ID server-side; sign an upload with delivery type `authenticated`.
- `POST /v1/media/delivery-url`: verify Firebase identity, fetch the Story/post and Close Friends membership from Firestore using an authorized server-side credential, check current audience access, then create a Cloudinary signed delivery URL with a short expiry.
- `DELETE /v1/media/assets`: verify owner against Firestore and delete only the exact owner-scoped asset.
- Store only asset identifiers and metadata in Firestore, not long-lived signed delivery URLs.
- The client must stop using unsigned presets for private assets. Keep public assets on the existing public pipeline only when the creator explicitly chooses public visibility.

Cloudinary authenticated assets require signed delivery URLs or supported access tokens. Generate signatures only server-side. Never send the Cloudinary API secret to the browser or Android app. A signed URL is a bearer token until it expires.

### C. Firebase Android Connect MCP endpoint
- Implement MCP Streamable HTTP at a dedicated path such as `/mcp`.
- Authenticate ChatGPT connection using a supported OAuth authorization-code flow with PKCE and exact redirect URI validation. Do not implement an insecure static bearer token pasted into a manifest.
- Provide read-only tools first: list allowed projects, inspect allowlisted collections, read selected documents with redaction, inspect rules metadata, and summarize emulator/deployment status.
- Every tool must enforce project allowlists and collection allowlists server-side. Redact fields such as passwords, tokens, phone numbers, email addresses, API keys, and private profile data unless a narrowly scoped task explicitly needs them.
- Any write tool must be separate, disabled by default, require explicit user confirmation at invocation, validate schemas, and write to a development project first. No production rule deploy or destructive operation by default.
- Keep Firebase OAuth client secret, Cloudinary API secret, and any service credentials in Worker secrets only.

## Firestore authorization caution

Cloudinary URL generation is an application authorization decision. Firestore rules do not automatically run for Admin SDK / privileged REST requests. The gateway must reproduce the audience checks correctly and fail closed:
- Story/post owner
- Public/followers/Close Friends visibility
- Private-account follow relationship
- Close Friends membership edge
- Parent content visibility for comments or related objects
- Current membership at URL-issuance time

A previously issued URL remains usable until expiry even if a member is removed. Keep expiry short and avoid long-lived CDN caching for sensitive media.

## Test gates before production
- JWT: missing, malformed, expired, wrong-project, revoked/disabled user.
- OAuth: invalid redirect, CSRF state mismatch, missing scope, expired access token.
- MCP: unauthorized project, unauthorized collection, attempted secret-field read, prompt injection in document content, malformed arguments, rate limit.
- Media: owner allowed; public viewer allowed only for public content; non-follower denied for private account; follower allowed for followers-only; Close Friends member allowed; removed member denied on next request; wrong owner asset denied; unsigned public URL fails for authenticated assets.
- Audit: no secrets or signed URLs in logs; no service credential in client bundles or git history.
- Rollback: preserve asset IDs and restore previous client release without changing production visibility rules.

## Current status / blockers
- Architecture only; no Worker code is deployed and no MCP endpoint exists yet.
- No Cloudflare account/domain authorization or OAuth client configuration is available in this task.
- No Cloudinary API credentials are available as server secrets.
- No Firebase project OAuth/admin authorization is connected.
- No Android app changes have yet switched private uploads to authenticated delivery.
- Therefore do not claim automatic ChatGPT-to-Firebase connection or private media protection is ready.
