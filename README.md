# Niro Authentication

A simple, lightweight, fully offline authenticator app for Android. It generates standard
six-digit TOTP codes (RFC 6238) that refresh every 30 seconds.

## Features

- Local account (username and password) created on first launch, then straight to the Home Screen
- Home Screen with your username, all added accounts, live codes, a countdown ring and a **Copy Code** button
- Three ways to add an account, and all three produce the same kind of code:
  1. **Setup Key** - paste the text key from the website
  2. **Scan QR** - scan the setup QR code with the camera
  3. **Upload QR** - pick a QR picture or screenshot from the phone
- Works with any service that offers standard authenticator-app (TOTP) two-step verification, for example GitHub, Google, Microsoft and Discord. There is no service-specific logic in the app.

### What is not supported automatically

Services that only use SMS codes, e-mail codes, passkeys or their own proprietary login method.

## Privacy and security

- AES-256-GCM encryption; the key lives in the Android Keystore and no screen lock is required
- No backend, no analytics, no tracking, **no INTERNET permission** (the build fails if it ever appears)
- Only permission requested: **Camera** (for Scan QR). Upload QR uses the system picker, so no storage permission is needed
- `FLAG_SECURE` blocks screenshots, screen recording and the recent-apps preview
- Android backup is disabled so secrets never leave the phone

## Building

The APKs are built by GitHub Actions (`.github/workflows/build.yml`) on every push to `main`
and can be started manually from the **Actions** tab (**Run workflow**).
Each run produces an `arm64-v8a` APK and a universal APK.

### Signing (one-time setup)

Signing credentials are never stored in the repository. Add these four repository secrets under
**Settings > Secrets and variables > Actions > New repository secret**:

| Secret | Value |
| --- | --- |
| `KEYSTORE_BASE64` | the keystore file, Base64 encoded |
| `KEYSTORE_PASSWORD` | the keystore password |
| `KEY_ALIAS` | the key alias |
| `KEY_PASSWORD` | the key password |

With all four present the workflow signs with your persistent key and publishes a GitHub Release.
Always keep using the same key so new versions install as updates over old ones.
Keep a private backup of the keystore: if it is lost, updates can no longer be signed with the same key.
