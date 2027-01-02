<p align="center">
  <img src="docs/feature-graphic.png" alt="smail — Minimalist, Security-First FOSS Email for Android" width="100%" />
</p>

<h1 align="center">smail</h1>

<p align="center">
  <strong>Minimalist, security-first, pure FOSS Android email client for custom domains and standard IMAP/SMTP providers.</strong>
</p>

<p align="center">
  <a href="https://github.com/fraggelabs/smail/actions/workflows/ci.yml"><img src="https://github.com/fraggelabs/smail/actions/workflows/ci.yml/badge.svg" alt="CI" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="License: GPL-3.0-or-later" /></a>
  <img src="https://img.shields.io/badge/Android-14%2B%20(API%2034%2B)-0E3B4F.svg" alt="Android 14+" />
  <img src="https://img.shields.io/badge/UI-Material%203%20Expressive-184E68.svg" alt="Material 3 Expressive" />
</p>

<p align="center">
  <a href="https://github.com/fraggelabs/smail/releases/latest"><img src="docs/badges/get-it-on-github.png" alt="Get it on GitHub" width="210" /></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fapp%2F%257B%2522id%2522%253A%2522dev.fraggelabs.smail%2522%252C%2522url%2522%253A%2522https%253A%252F%252Fgithub.com%252Ffraggelabs%252Fsmail%2522%252C%2522author%2522%253A%2522fraggelabs%2522%252C%2522name%2522%253A%2522smail%2522%257D"><img src="docs/badges/get-it-on-obtainium.png" alt="Get it on Obtainium" width="210" /></a>
</p>

---

## Screenshots

<p align="center">
  <img src="docs/screenshots/01-inbox-light.png" alt="Inbox — Light Theme" width="205" />
  <img src="docs/screenshots/02-reader-light.png" alt="Message Reader — Light Theme" width="205" />
  <img src="docs/screenshots/03-inbox-dark.png" alt="Inbox — Aurora Dark Theme" width="205" />
  <img src="docs/screenshots/04-settings-dark.png" alt="Settings — Sunset Dark Theme" width="205" />
</p>

---

## Philosophy

**smail** is built for people who own their domains and use clean, standards-based mail hosts (such as **Purelymail**, **Migadu**, or self-hosted Dovecot/Stalwart/Postfix servers) — and want an Android mail client that feels calm, modern, and trustworthy.

- **Anti-Bloat Mandate:** Only essential email features belong here. No built-in calendar, contacts, task manager, AI summaries, or sprawling nested settings trees.
- **Material 3 Expressive:** Native Jetpack Compose UI built with `MaterialExpressiveTheme`, physics-based `MotionScheme.expressive()`, dynamic color, floating toolbars, split buttons, and calm editorial typography.
- **Modern Android Only:** Targets Android 14+ (`minSdk = 34`) exclusively — zero legacy compatibility shims.
- **100% Pure FOSS:** Zero Google Play Services, zero Firebase, zero analytics, zero telemetry.

### Strict Non-Goals
- No proprietary provider OAuth flows (Gmail, Microsoft 365, Yahoo). Standard username / app-password **IMAP + SMTP** only.
- No push notifications (no FCM, no UnifiedPush, no persistent foreground services, and **no IMAP IDLE**). Background checks are strictly schedule-based via Android **WorkManager**.

---

## Features

- **Thunderbird-Style Automatic Configuration Discovery:** Enter your email address and `smail` automatically discovers IMAP & SMTP settings via a prioritized, privacy-preserving pipeline:
  1. Domain HTTPS Mozilla Autoconfig (`https://autoconfig.<domain>/mail/config-v1.1.xml` and `/.well-known/autoconfig/mail/config-v1.1.xml`)
  2. RFC 6186 DNS SRV records (`_imaps._tcp.<domain>`, `_submissions._tcp.<domain>`) via Android `DnsResolver` (respecting system Private DNS / DoT / VPN)
  3. MX record resolution → provider base-domain HTTPS autoconfig (ideal for custom domains hosted on Purelymail or Migadu) → Mozilla ISPDB fallback
  - Always shows discovered hostnames, ports, TLS mode, and discovery source for your review before any password is submitted, with seamless manual fallback.
- **Custom-Domain Sender Aliases:** Add multiple sender identities per account and automatically pre-select the matching alias when replying (prioritizing `Delivered-To` → `To` → `Cc` → primary address).
- **Colored IMAP Labels, Stars & Custom Folders:** Create unlimited colored labels synced via standard RFC 3501 IMAP keywords (with automatic discovery of existing server keywords including Thunderbird's `$label1`–`$label5`), star important messages (`\Flagged`), and create, rename, or delete custom IMAP folders.
- **Curated Color & Gradient Themes:** Supports Android Dynamic Color (Material You) plus 10 hand-tuned Solid and Vibrant & Gradient themes (*Ocean*, *Forest*, *Indigo*, *Ember*, *Graphite*, *Solar*, *Neon*, *Sunset*, *Aurora*, and *Hyper*) adapted for both Light and Dark mode.
- **Scheduled Sync & Offline-First Architecture:** WorkManager polling (`Manual`, `15m`, `30m`, `1h`, `4h`), pull-to-refresh, local notifications for newly arrived unread Inbox mail, Room FTS4 instant offline search, intentional Move/Delete swipe actions with Undo Trash, Empty Trash, tactile Android 14+ haptics, and an idempotent two-phase outbox (`SMTP send` → deduplicated `IMAP \Sent APPEND`).
- **Multi-Account Ready, Single-Account Clean:** Supports multiple accounts cleanly while keeping account-switcher chrome completely hidden if you use a single account.

---

## Security & Privacy Architecture

Email clients parse untrusted remote content daily. `smail` is hardened by default:

| Threat | Technical Control |
| :--- | :--- |
| **HTML XSS & Active Content** | Two-stage Jsoup strict allowlist sanitizer + CSS property allowlist (`CssAllowlistFilter`), rendered in a zero-JavaScript locked-down `WebView` (`javaScriptEnabled = false`, no cookies/storage/file access) on a virtual origin (`https://appassets.androidplatform.net`) with permanent strict CSP (`default-src 'none'; img-src 'self' data:; base-uri 'none'; form-action 'none'`). |
| **Tracking Pixels & IP Leaks** | Remote images are stripped and blocked by default. Tapping **Load** rewrites only pre-approved HTTPS images in Kotlin (zero JS) to a local virtual proxy that strips `Referer`, caps size at 5 MiB, validates raster magic bytes, blocks `image/svg+xml` and cleartext HTTP, and rejects loopback/private LAN IPs (SSRF protection). |
| **Phishing Links** | Every `<a>` tag is analyzed during sanitization (zero JS needed): strips `javascript:`/`intent:`/`file:` schemes and warns before opening links with display-text domain mismatches, Punycode/IDN homographs, `user@host` spoofing, or plaintext HTTP. |
| **Autoconfig & XXE Attacks** | Strictly HTTPS-only (blocks HTTPS→HTTP redirects), never sends your email local-part externally, rejects `<!DOCTYPE`/`<!ENTITY` (XXE & Billion Laughs) with a 128 KiB cap, and rejects plaintext server entries. |
| **Transport & MitM** | Enforces **TLS 1.3 / TLS 1.2 only**, strict certificate & hostname verification (`checkserveridentity = true`), `usesCleartextTraffic="false"`, and `starttls.required = true` (zero silent plaintext downgrade). |
| **SMTP Header Injection** | Strips CR/LF/NUL/control characters from all outgoing MIME headers (`Subject`, `From`/`Alias` display names, recipients, thread IDs). |
| **Credentials & Backups** | Passwords are encrypted at rest with **Google Tink AES-256-GCM + Android Keystore** (with graceful Keystore recovery instead of crash-looping). `allowBackup="false"`, strict `dataExtractionRules`, optional `FLAG_SECURE`, R8 release log stripping, and full FTS4, attachment cache, inline CID, and outbox cleanup on account removal. |
| **Malicious Attachments** | Never auto-downloaded or auto-executed. Filenames are stripped of path traversal (`../`) and Unicode RLO (`U+202E`) spoofing, streamed to a sandboxed cache, warned on dangerous extensions **and** spoofed/mismatched `Content-Type` MIME types (`.apk`, `.svg`, `.html`, `.js`, etc.), and served read-only via `FileProvider`. |

See [SECURITY.md](SECURITY.md) for our threat model and responsible vulnerability disclosure policy.

---

## Installation

### Recommended: Obtainium (Automatic Updates)
1. Install [Obtainium](https://obtainium.imranr.dev/) and tap the **Get it on Obtainium** button at the top of this page — or tap **Add App** and enter:
   ```text
   https://github.com/fraggelabs/smail
   ```
2. Obtainium automatically tracks signed release APKs (`smail-v*-release.apk`) from GitHub Releases and verifies APK signature continuity across updates.

### Direct APK Download & Signature Verification
Download the latest `smail-v<version>-release.apk` and its `.sha256` checksum from [GitHub Releases](https://github.com/fraggelabs/smail/releases).

Official APK signing certificate fingerprint (**SHA-256**):
```text
DD:2D:75:59:E6:2E:88:3A:00:2C:72:C8:02:D9:41:5D:08:10:47:35:CB:3C:A7:BD:1E:B1:2E:FE:0E:2E:DD:65
```

---

## Building from Source

### Prerequisites
- JDK 21+ (or Android Studio JBR)
- Android SDK Platform `37.1` (`compileSdk = 37.1`, `minSdk = 34`)

### Commands
```bash
# Run static analysis & UI security boundary checks
./gradlew detekt :app:detektUiBoundary

# Run all JVM security, autoconfig, MIME & GreenMail TLS tests
./gradlew testDebugUnitTest

# Run Android Lint (Release)
./gradlew :app:lintRelease

# Assemble Debug & R8-minified Release APKs
./gradlew :app:assembleDebug :app:assembleRelease
```

### Module Layout
```text
smail/
├── app/            # Jetpack Compose M3 Expressive UI, Navigation 3, Hilt, WorkManager sync, repositories
├── core/security/  # Tink + Keystore vault, HTML/CSS/Link/Header/Filename sanitizers, strict TLS
├── core/database/  # Offline-first multi-account Room database & FTS4 search index
└── core/mail/      # Hardened Angus Mail IMAP/SMTP clients, MIME parser/builder, Autoconfig & hybrid DNS
```

---

## License

`smail` is Free and Open-Source Software licensed under the **GNU General Public License v3.0 or later** ([GPL-3.0-or-later](LICENSE)).
