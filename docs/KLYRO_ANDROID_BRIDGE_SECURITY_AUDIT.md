# Klyro Android JavaScript bridge security audit

Audit scope: `MainActivity.kt` and the bundled `index.html` on the Android WebView path.

## Current bridge inventory

The activity currently registers eight objects with `addJavascriptInterface`:

| JavaScript object | Native interface | Exposed methods |
|---|---|---|
| `AndroidAds` | `AdsBridge` | `onContentMilestone()` |
| `KlyroTranslate` | `TranslateBridge` | `translate(text, targetTag, callbackId)` |
| `KlyroDownloads` | `DownloadsBridge` | `openLocalVideoPicker()`, `openLocalVideoLibrary()`, `saveMedia(rawUrl, rawName)`, `listDownloads()`, `playDownload(rawId)`, `openDownload(rawId)`, `removeDownload(rawId)` |
| `AndroidUploadNotifications` | `UploadNotificationsBridge` | `update(label, percent)`, `finish(success, message)` |
| `KlyroVaultPrivacy` | `VaultPrivacyBridge` | `setScreenProtection(enabled)` |
| `KlyroAppPrivacy` | `AppPrivacyBridge` | `openSecuritySettings()`, `openAppsSettings()` |
| `KlyroAppLock` | `AppLockBridge` | `openSettings()` |
| `KlyroQr` | `KlyroQrBridge` | `generateQr(payload)`, `scan()` |

## Findings

1. **High-priority architectural limitation:** Android's legacy `addJavascriptInterface` does not provide per-origin or main-frame restrictions. An injected object can be visible to frames in the WebView. Native methods therefore must not be treated as protected merely because the top-level page is trusted.
2. The activity loads the bundled app from `https://appassets.androidplatform.net/assets/index.html` through `WebViewAssetLoader`.
3. The page currently declares CSP directives `frame-src 'none'`, `object-src 'none'`, and `base-uri 'self'`. The web CI also rejects iframe markup. These are useful defense-in-depth controls, but do not turn legacy JavaScript interfaces into origin-scoped APIs.
4. The activity routes external HTTPS top-level navigation to the external browser and blocks other navigation schemes. This is a navigation control, not an origin boundary for legacy bridge objects.
5. The page uses remote Firebase ES modules from `www.gstatic.com`; changing CSP or script loading policy without a full dependency inventory risks breaking sign-in and database functions.
6. The native interfaces contain operations with meaningful device effects: opening system settings, launching QR scanning, downloading files, changing screenshot protection, showing notifications, and invoking local media playback. Keep each operation narrow and validate arguments on the native side.

## Migration requirements

- Replace the legacy interfaces with AndroidX WebKit `WebViewCompat.addWebMessageListener` only after verifying `WebViewFeature.WEB_MESSAGE_LISTENER` at runtime.
- Register the listener with the exact trusted origin rule `https://appassets.androidplatform.net`; reject messages unless `isMainFrame` is true and `sourceOrigin` has HTTPS, the exact host, and the default/443 port.
- Define a versioned, allowlisted JSON message protocol. Validate message size, action name, required fields, types, identifier formats, and URL policy before dispatching to native code.
- Use `JavaScriptReplyProxy` for asynchronous responses and correlate replies with bounded request IDs. Never evaluate JavaScript using untrusted string concatenation.
- Migrate all HTML call sites and native operations together; preserve callback behavior for translation and QR scan, and preserve list/download result schemas.
- If the WebMessageListener feature is unavailable, fail closed for privileged bridge features or provide a separately reviewed compatibility strategy. Do not silently fall back to unrestricted `addJavascriptInterface`.
- Remove every legacy `addJavascriptInterface` registration and corresponding `removeJavascriptInterface` cleanup only after all call sites have migrated.
- Add tests for wrong origins, subframes, malformed/oversized JSON, unknown actions, invalid IDs, unsafe URLs, duplicate request IDs, and missing WebView feature support.

## Current status

**Audited, not migrated.** This document records the current exposure and the safe migration contract. The eight legacy interfaces remain active in the app until the protocol and all call sites can be migrated and tested as one coherent change. No claim of origin-restricted messaging is made.
