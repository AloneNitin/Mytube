# Klyro On-device AI Search — Security and Integration Gate

Status: approved for evaluation; model inference is **not yet shipped**.
Last updated: 2026-12-11.

## Goal

Improve search relevance with multilingual semantic embeddings while keeping user content and queries on the Android device. The first target is the existing native feed search, not a global crawler or a new server-side content index.

## Candidate model

- Base model: `intfloat/multilingual-e5-small`, a multilingual sentence-embedding model (MIT licence; model card reports support for 94 languages).
- Rejected for Android: the original author's 118 MB `model_qint8_avx512_vnni.onnx` is explicitly AVX-512 VNNI optimized and is not the Android ARM64 target.
- ARM64 evaluation candidate: `deepfile/multilingual-e5-small-onnx-qint8`, file `onnx/model_qint8_arm64.onnx`, immutable revision `acc85de235fa4f10a4024bb0fdf9c66448a6149a`, SHA-256 `dd476dd0c2514e9b9be83aeb3853fac0763e0bdf4a71645407587d77c48a2d88`, reported size 118 MB. The repository lists this as a community export. It is a candidate only; independently validate provenance, license, ONNX graph and runtime compatibility.
- The candidate repository also contains tokenizer assets, but their exact immutable file revisions and checksums have not yet been pinned for this app. Do not download or use an unpinned tokenizer.
- E5 input conventions must be followed: query text uses the query prefix; indexed post text uses the passage prefix. Confirm the export's actual pooling and normalization before coding the inference adapter.
- Do not bundle model weights in the APK. Model assets are optional, downloaded only after a clear user choice, and stored in app-private no-backup storage.
- Do not download from a mutable `main` URL. Pin an immutable model revision and exact SHA-256 for every model/tokenizer/config asset before enabling downloads. Reject size mismatches, checksum mismatches, unexpected redirects/hosts, and incomplete files. Load only after all checks pass.
- No model code, scripts, or executable plugins are downloaded. The ONNX file is treated only as model data and is loaded by a pinned, updated runtime.

## Strict privacy boundary

1. **No remote inference.** Search query text, captions, usernames, profile data, embeddings, and ranking signals must never be sent to a model provider or third-party analytics endpoint.
2. **No new Firestore index.** Do not upload embeddings or searchable copies of captions to Firestore, Cloudinary, or any external vector database.
3. **Authorized candidates only.** The search engine accepts only the posts already returned by the existing authenticated Firestore feed queries. Firestore Security Rules remain the authority; client filtering is not a security boundary.
4. **Audience isolation.** Public content may appear only if the current Firestore read allows it. Followers-only content may be ranked only for the already-authorized viewer. Never reuse a private/follower-only candidate or embedding across accounts or sessions.
5. **No sensitive collections.** Never index DMs, calls, contact details, private profile fields, authentication tokens, or hidden moderation data.
6. **Minimal input.** Embed only the post's display title, caption, and public creator display name. Exclude media URLs, owner UIDs, private profile fields, and other identifiers from model input.
7. **Ephemeral embeddings first.** Keep query and candidate vectors in memory for the active search session. Do not persist them until a separate privacy review, deletion design, and threat assessment are approved.
8. **Safe fallback.** If the model is missing, fails checksum/runtime validation, runs out of memory, or is too slow, fall back to the existing local text filter. Never fail open to broader Firestore reads.
9. **No silent background download.** Download only after user opt-in; show exact download size, use Wi-Fi-only default, support cancel, and provide a delete-model control.
10. **No production policy changes.** Do not change Firestore rules, indexes, Functions, or live data for this feature without explicit approval.

## Performance and battery constraints

- AI Search is an optional, user-opened mode. Never initialize the runtime or load model weights at app launch, during feed loading, or while scrolling.
- Never run inference during video playback, camera recording, upload, or Creator Studio export. Cancel pending work when the query changes or the search screen closes.
- Execute inference on a bounded background worker, not the main thread. Limit concurrent inference to one request and cap the input/candidate batch size.
- Do not automatically use every CPU core. Benchmark a conservative one-thread configuration against two threads on representative devices; choose per-device only from measurements.
- Evaluate ONNX Runtime sequential execution and disable idle thread spinning for mobile if measurements confirm the expected power benefit. Runtime documentation warns that spinning can improve latency while consuming additional CPU and power.
- Measure cold-load time, warm-query p50/p95 latency, peak memory, CPU, battery/thermal behavior, and feed/video/editor regressions on low-, mid-, and high-tier phones.
- If memory pressure, thermal throttling, battery saver, or a protected media task is active, skip AI inference and use keyword search.
- No performance target may be claimed from model size or desktop benchmarks alone. Real-device measurements are required before release.

## Android implementation sequence

1. Keep the current Firestore feed queries and their audience constraints unchanged.
2. Introduce a small search interface that accepts only the already-loaded visible post list.
3. Validate the ARM64 candidate's provenance and license, then validate tokenizer compatibility, ONNX input/output tensor names, mean pooling, normalization, and multilingual query/passage prefixes with golden test vectors. The candidate model is not yet loaded or approved.
4. Pin and hash-verify every tokenizer/config asset from the same compatible model revision.
5. Add an optional model download manager with immutable revision, SHA-256 verification, strict size bounds, HTTPS allowlist, atomic install, cancellation, and delete.
6. Add on-device ONNX inference on a background dispatcher with bounded thread count, short input limits, memory checks, and a lexical fallback.
7. Rank only the current visible candidate list. Re-check that candidate IDs are still in the current visible list before displaying results.
8. Add unit tests for audience isolation, no network inference, checksum rejection, cancellation, empty/malformed vectors, ranking determinism, and fallback.
9. Test cold start, low-memory devices, battery/thermal behavior, airplane mode, and app upgrade/deletion on real Android devices before enabling by default.

## Release gate

Do not label AI Search as active until:
- Model and tokenizer assets are pinned and hash-verified.
- On-device inference passes golden tests on supported Android ABIs.
- A security review confirms no content/query/vector egress and no cross-account cache reuse.
- Existing Firestore rules and read paths are unchanged and tests confirm the AI layer cannot add candidates.
- Performance and storage impact are measured on low- and mid-range Android phones.
- The user can opt out, cancel download, and delete the model.

## Current truth

The native app currently filters the loaded feed locally by creator name, title, and caption. That is keyword filtering, not semantic AI search. This document is an implementation/security gate, not a claim that model inference is already implemented.
