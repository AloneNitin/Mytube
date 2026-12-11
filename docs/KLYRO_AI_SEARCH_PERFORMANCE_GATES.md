# Klyro AI Search — performance admission gates

Status: policy for implementation and device validation; semantic inference is not enabled.

## Non-negotiable product rule

AI Search is an optional enhancement. It must never make the ordinary feed, keyword search, upload, Creator Studio export, messaging, calls, or video playback slower or less reliable. If a device cannot run the model within the gates below, keep the existing local keyword search.

## Runtime isolation

- Do not bundle the model or ONNX Runtime in the base APK until compatibility and size have been reviewed.
- Do not download or initialize the model at app startup, feed startup, or while the user is scrolling.
- Load only after explicit opt-in and only when the user opens AI Search; show a clear way to cancel and disable it.
- Run inference off the main/UI thread. Never run it during video playback, recording, upload, or Creator Studio export.
- Use a bounded worker queue and a small CPU thread count. Cancel stale queries when a newer query arrives or the screen closes.
- Keep embeddings and candidate text in memory only for the active search session; clear them when the session ends. Do not persist or upload embeddings.
- Do not request extra Firestore reads to feed the model. Rank only the already-authorized candidate set.
- Keep the lexical search path available at all times. Any timeout, OOM, thermal restriction, model error, or unsupported device must fall back without blocking the UI.

## Admission gates before enabling on a device

Measure on representative low-, mid-, and high-tier Android devices, including Android 10 / API 29 and the minimum supported API 24 where practical:

1. Baseline feed scrolling, first-frame video playback, upload, and editor export with AI disabled.
2. Repeat the same workloads with the model installed but idle, then during AI Search.
3. Record cold model-load time, warm query latency (p50/p95), peak process memory, CPU use, battery drain, thermal status, crash/ANR rate, and APK/download size.
4. Reject activation if the UI thread is blocked, if inference overlaps a protected media workload, or if memory pressure causes app instability.
5. Set device-tier thresholds only from measurements on real devices; do not guess from model file size alone.
6. Keep AI disabled by default until the model graph, tokenizer, licence/provenance, numerical output, and device performance have all passed review.

## Safe fallback behavior

- If the model is absent, not opted into, still downloading, incompatible, too slow, or under memory/thermal pressure: use current keyword search.
- If inference is cancelled or fails: show ordinary search results, not an empty screen.
- Never silently download a model, silently increase network usage, or send query text to a remote service.
- Provide a user-controlled option to disable AI and delete its downloaded model.

## Current implementation truth

The repository currently contains a pinned model evaluation catalogue and unit tests for its metadata. It does not yet contain an ONNX Runtime dependency, tokenizer integration, model downloader, inference pipeline, device benchmark, or enabled semantic ranking. Do not describe AI Search as shipped until these are implemented and validated on physical devices.
