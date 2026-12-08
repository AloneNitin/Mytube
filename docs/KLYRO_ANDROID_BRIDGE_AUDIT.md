# Klyro Android JavaScript bridge audit

## Scope

Reviewed `app/src/main/java/com/alonenitin/mytube/MainActivity.kt`,
`app/src/main/assets/index.html`, and the Klyro Web Validation workflow.

The Android WebView registers these JavaScript interfaces:

| Interface | Annotated methods | Intended capability |
|---|---|---|
| `AndroidAds` | `onContentMilestone()` | Request an eligible native-ad milestone |
| `KlyroTranslate` | `translate(text, targetTag, callbackId)` | Translate text through the native ML Kit bridge |
| `KlyroDownloads` | `openLocalVideoPicker()`, `openLocalVideoLibrary()`, `saveMedia(rawUrl, rawName)`, `listDownloads()`, `playDownload(rawId)`, `openDownload(rawId)`, `removeDownload(rawId)` | Local video and download actions |
| `AndroidUploadNotifications` | `update(label, percent)`, `finish(success, message)` | Show upload progress notifications |
| `KlyroVaultPrivacy` | `setScreenProtection(enabled)` | Toggle Android secure-window protection |
| `KlyroAppPrivacy` | `openSecuritySettings()`, `openAppsSettings()` | Open Android system settings |
| `KlyroAppLock` | `openSettings()` | Open native app-lock settings |
| `KlyroQr` | `generateQr(payload)`, `scan()` | Generate and scan QR codes |

## Current protections verified in source

- The bundled application entry point is loaded from
  `https://appassets.androidplatform.net/assets/index.html` through
  `WebViewAssetLoader`.
- Camera and microphone WebView permission requests are accepted only for
  the HTTPS app-assets origin, on the default/443 port, and only for the
  supported audio/video capture resources.
- Top-level navigation is retained only for the app-assets HTTPS origin.
  Other HTTPS destinations are handed to an external Android activity;
  cleartext and unknown schemes are blocked.
- SSL certificate errors are cancelled.
- File access is disabled, mixed content is blocked, and Safe Browsing is
  enabled on Android 8 and later.
- The web validation workflow rejects iframe markup in the bridged WebView
  entry point, preventing embedded third-party frames from being introduced
  without a CI failure.
- Native bridge interfaces are removed when the activity is destroyed.

## Important limitation

Android's `addJavascriptInterface` API does **not** provide per-origin
allowlisting for an injected interface: an interface is exposed to every
frame in that WebView. The iframe prohibition and external top-level
navigation reduce exposure, but they do not create a browser-enforced
origin boundary for JavaScript executing in the trusted page. In particular,
third-party JavaScript loaded by the page executes in the page's context and
must be treated as trusted code.

Do not describe the bridge as origin-isolated or assume that the iframe CI
check alone protects against compromised or malicious scripts. A stronger
future design should evaluate AndroidX WebKit message listeners with explicit
allowed-origin rules, or move privileged operations behind a narrowly scoped
native interface after checking the minimum supported WebView/API versions.
Any migration must preserve required camera, media, translation, QR,
download, notification, and privacy flows and must be tested on real devices.

## Verification boundary

This is a source-level audit, not a penetration test. It does not establish
that all bridge flows work on devices, that remote scripts are uncompromised,
or that the app has passed an external security assessment.
