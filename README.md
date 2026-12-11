# Niro Authentication 2.5

A private, fast, fully offline authenticator for Android. Standard six-digit TOTP codes
(RFC 6238) that refresh every 30 seconds, for any service that supports authenticator apps
(GitHub, Google, Microsoft, Discord and more). No service-specific code.

Services that only offer SMS codes, e-mail codes, passkeys or their own proprietary login are not supported.

## Features

**Accounts**
- Local account on first launch, then straight to the Home Screen
- Add with a **Setup Key** (choose your own name) or **Scan QR**
- Live codes, countdown ring, **Copy Code** (clipboard is wiped after 30 seconds)
- Search, folders (filter chips), edit name/folder, service-coloured avatars
- Themes: system, light, dark, **AMOLED black**

**Security**
- Optional **PIN lock** with **Argon2id** key derivation and **AES-256-GCM** encryption
- **Decoy PIN**: a second PIN that opens a separate, empty vault
- Vault additionally wrapped by an Android Keystore key; no system screen lock required
- Auto-lock, wrong-PIN delays, `FLAG_SECURE` (no screenshots / screen recording / recents preview)
- No INTERNET permission (the build fails if it ever appears), no analytics, no backup to the cloud
- Only permission: Camera (for Scan QR)

**Backup and migration**
- Export / import a password-locked backup file (Argon2id + AES-256-GCM)
- Transfer to another phone with QR codes (same format as Google Authenticator's export)
- Import from **Aegis** (plain or encrypted JSON) and **Google Authenticator** (Transfer accounts QR)
- Updating from Niro 1.x keeps your existing accounts

## Building

APKs are built by GitHub Actions (`.github/workflows/build.yml`) on every push to `main`, or manually from
the **Actions** tab (**Run workflow**). Each run produces one universal APK.

### Signing (one-time setup)

Signing credentials are never stored in the repository. Add these repository secrets under
**Settings > Secrets and variables > Actions**: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
With all four present the workflow signs with your persistent key and publishes a GitHub Release.
Always keep the same key so new versions install as updates. Keep a private backup of the keystore.
