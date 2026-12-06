# Klyro web version

The web entry point is `app/src/main/assets/index.html`. The same frontend is packaged by the Android app and can be hosted as a website.

## Local preview

Serve `app/src/main/assets` from a local HTTP server (not by opening the HTML as a `file://` URL). For example, from the repository root:

```bash
python3 -m http.server 8000 --directory app/src/main/assets
```

Then open `http://localhost:8000`. Firebase authentication and other cloud features still require the correct Firebase web configuration and authorized domains.

## Firebase Hosting deployment

The repository's `firebase.json` points Hosting at `app/src/main/assets`, so only the web app assets are published.

1. Install the Firebase CLI: `npm install -g firebase-tools`.
2. Sign in: `firebase login`.
3. Select the existing Firebase project: `firebase use --add` and choose the intended project.
4. Preview locally if desired: `firebase emulators:start` (Hosting emulator configuration may be added separately).
5. Publish only the web frontend: `firebase deploy --only hosting`.

Do not publish Firestore rules as part of this web-only deployment. The deployment command above targets Hosting only. Confirm the Firebase project and authorized domains before publishing.

## Installability and offline behavior

The web app includes `manifest.json`, `klyro-icon.svg`, and `sw.js`. Service workers require HTTPS (or localhost). The service worker caches the app shell for offline opening; live Firebase, uploads, messaging, and other network-backed features still require connectivity. Offline caching does not make cloud features work offline.

## Validation

The `Klyro Web Validation` workflow checks the entry point, manifest, icon and service worker on changes to these web assets.
