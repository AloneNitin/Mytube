# Klyro Product Advantage Plan — Android First

Last updated: 2026-12-13

This plan records the approved product direction. It is a roadmap, not a claim that these features are shipped.

## Product principle

Compete through a faster, safer, creator-first experience rather than matching every Instagram feature. Keep Android Native as the first release target. Preserve existing working features while adding capabilities in small, testable modules.

## Approved workstreams

1. **Smart Feed AI** — rank only posts already returned by the authorized feed query. Provide clear For You / Latest controls and preserve Following access. Ranking must be bounded, deterministic when possible, and must never grant visibility.
2. **Klyro AI Assistant** — optional, lightweight creator help for caption ideas, hashtags, and content planning. Suggestions stay editable and require a user action before insertion or publishing.
3. **Safety AI** — conservative spam/risk signals that assist review. No automatic bans, deletions, or silent hiding from heuristic scores. Block/report and server-side authorization remain the real safety controls.
4. **Creator AI / Growth Studio** — show only measured analytics with source and time-window labels; offer suggestions as experiments, never promises. Do not invent reach, retention, or audience data when the backend does not provide it.
5. **Creator Passport** — a public, owner-controlled creator portfolio with bio, published work, collaborations, achievements supported by verifiable app events, and optional business contact links. Private-account rules and field-level privacy must be preserved.
6. **Collaboration Posts** — explicit co-author invitations, acceptance/rejection, ownership and removal rules, shared attribution, and consistent engagement counts. No co-author may be added without consent.
7. **Communities** — interest-based spaces with membership controls, moderator roles, reporting, blocking, spam controls, and auditable moderation actions.

## Delivery sequence

### Gate 1 — Native core reliability
Stabilize feed, Reels playback, media upload/retry/cancel, profile, audience visibility, and security rules. Validate on real Android devices before release claims.

### Gate 2 — Creator workflow
Finish Creator Studio reliability and export, then Creator Passport and measured Creator Insights. Keep editing available to all account types.

### Gate 3 — Collaboration and community
Build collaboration invitations and community membership/moderation against explicit Firestore schemas and emulator tests before exposing production UI.

### Gate 4 — Optional lightweight intelligence
Integrate the local helper features behind clear UI controls. Keep inference and network calls off scrolling/playback/export critical paths. Use a feature flag and safe fallback. Do not embed Rudra AI or a large mandatory model.

### Gate 5 — Release hardening
Test privacy boundaries, accessibility, localization, low-memory behavior, battery, upload failures, playback, and account deletion. Verify Firebase deployment/configuration and physical-device behavior.

## Non-negotiable performance and privacy rules

- **Rudra AI is excluded** from Klyro dependencies, APK assets, model downloads, and runtime.
- No mandatory large model download and no large AI runtime in the base APK without separate approval and measured proof of benefit.
- AI helpers must not block the UI thread or run during video playback, camera recording, uploads, or Creator Studio export.
- No private messages, calls, authentication tokens, hidden moderation data, or private profile fields may be sent to AI.
- Do not add a new paid API, cloud inference provider, or paid infrastructure without explicit approval.
- AI output is advisory; user retains control over publishing, moderation appeals, and account actions.
- Existing product features must not be removed solely to simplify implementation. Audit usage, security, and migration impact first.

## Current implementation truth (2026-12-13)

- Lightweight local feed ranking, heuristic safety signals, hashtag suggestions, and basic creator metrics exist in the native codebase.
- Caption-idea helper foundations have now been added with unit tests; UI integration and CI verification are still pending.
- Current Creator Insights are limited to counts available from recently loaded posts. They are not full reach, retention, or audience analytics.
- Creator Passport, collaboration workflow, and communities are roadmap items, not implemented features.
- Semantic AI search remains an evaluation candidate only; no model inference or download is enabled.
- No physical Android device validation or production Firebase deployment is implied by passing GitHub Actions.

## Definition of done

A feature is complete only when its UI, data model, authorization/rules, loading/error/empty states, migration behavior, automated tests, and supported-device performance have been verified. A roadmap entry, helper function, or visible button alone does not count as completion.
