# Klyro private media delivery and Cloudinary migration

Status: design gate for the security branch. This document is not a production configuration and does not change Cloudinary settings.

## Current verified state

- The web client uploads directly to Cloudinary using an unsigned upload preset.
- Firestore Stories store the returned `secure_url`.
- Firestore rules can control who reads a Story document, but cannot protect a Cloudinary URL once a user has it.
- A Cloudinary URL delivered as a public asset is a bearer URL: anyone who obtains it may fetch the media independently of Firestore.
- Therefore Close Friends and private-account Story privacy is not end-to-end until media delivery is separately access-controlled.

## Target design

Use Cloudinary authenticated assets for private media and a small HTTPS media gateway. Keep Cloudinary API secrets only in server-side secret storage; never ship them in HTML, Android assets, Firebase Remote Config, or a public repository.

### Upload flow

1. Client obtains a Firebase Authentication ID token.
2. Client calls `POST /v1/media/upload-signature` with the ID token and media metadata (image/video, byte size, MIME type).
3. Gateway verifies the Firebase ID token signature, issuer, audience, expiry and subject against the Klyro Firebase project.
4. Gateway enforces per-user rate limits, file size and MIME allowlists, and generates the Cloudinary public ID and owner-scoped folder itself. Never accept an arbitrary folder or public ID from the client.
5. Gateway signs a short-lived Cloudinary upload request with the Cloudinary API secret and sets the asset delivery type to authenticated. It returns only the signed upload parameters and upload endpoint.
6. Client uploads directly to Cloudinary with those parameters, then stores the asset identifier (public ID, resource type, version) in Firestore. Do not store a permanently public delivery URL for private media.

### Read / playback flow

1. Client first reads the Story/post document. Firestore rules enforce the parent post and audience relationship.
2. Client asks `POST /v1/media/delivery-token` for the asset ID.
3. Gateway verifies the Firebase ID token and independently checks the caller's current audience eligibility against Firestore using server credentials. It must not trust a client-supplied `isCloseFriend`, owner UID, or visibility flag.
4. Gateway returns a short-lived authenticated Cloudinary delivery URL/token with the narrowest practical expiry.
5. The app uses that URL only for playback and does not persist it in Firestore, logs, analytics, notifications, or caches beyond the required playback window.

A signed URL is still a bearer credential until it expires. Keep TTL short, avoid query-string logging, and do not expose it in share previews.

## Endpoint contract

- `POST /v1/media/upload-signature`: authenticated caller; allowlisted media type and size; server-generated owner folder/public ID; rate limited.
- `POST /v1/media/delivery-token`: authenticated caller; asset ID only; server performs Firestore authorization; short-lived response.
- `DELETE /v1/media/assets/:assetId`: owner-only deletion after verifying ownership in Firestore; idempotent.

All endpoints require HTTPS, strict CORS for the shipped app origins, JSON size limits, abuse throttling, structured redacted logs, and generic client errors. Never log Firebase ID tokens, Cloudinary signatures, API secrets, or signed delivery URLs.

## Migration and rollout

1. Create the gateway in a free-tier host only after confirming its free-tier limits and secret support. A free tier must not be assumed to be durable or production-SLA hosting.
2. Configure Cloudinary authenticated delivery and test upload/read/delete with a dedicated development folder and test account.
3. Update the client to store `assetPublicId`, `assetResourceType`, and `assetVersion`; keep legacy `url` only during a controlled transition.
4. Migrate private Stories first. Do not mass-rewrite or delete existing media before backup and owner verification.
5. Add tests: unauthenticated upload denied; wrong-project token denied; caller cannot choose another user's folder; oversize/unsupported upload denied; non-member delivery denied; removed Close Friends member denied on next token request; expired URL fails; owner deletion succeeds and non-owner deletion fails.
6. Confirm that authenticated delivery cannot be fetched through the old public URL. If an asset was originally uploaded as public, changing Firestore metadata alone does not make it private; re-upload or change the Cloudinary asset access mode and verify the old URL is no longer usable.
7. Roll out to a small test cohort, monitor errors and abuse, then migrate remaining private media. Only after verification should old public URLs be removed.

## Release blockers

- Do not claim private media is protected while public Cloudinary URLs remain usable.
- Do not deploy the current unsigned-upload client as a private-media solution.
- Do not put Cloudinary API secrets or Firebase service-account credentials in the Android app or Git repository.
- Do not make production Cloudinary changes until the authenticated gateway and rollback plan are tested.
- Do not merge this design as if it were implementation; it records the required security architecture.
