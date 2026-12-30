# Security Policy

## Supported Versions

Security fixes are applied to the latest release on the `main` branch.

| Version | Supported |
| :--- | :--- |
| Latest `v*` release | Yes |
| Older releases | No |

## Reporting a Vulnerability

Email clients process untrusted remote input and store high-value credentials. If you discover a security vulnerability in **smail** (such as an HTML sanitization bypass, CSP escape, TLS downgrade, phishing-check bypass, path traversal, or credential leak):

1. **Do NOT open a public GitHub issue.**
2. Report it privately via **GitHub Security Advisories** ("Report a vulnerability" under the **Security** tab of this repository).
3. Include a clear description, reproduction steps or proof-of-concept payload (e.g., sanitized MIME sample), and affected version.

We aim to acknowledge reports within 72 hours and coordinate a fix and advisory before public disclosure.

## Security Design Summary

- **Zero JavaScript in HTML Email Rendering:** Untrusted HTML is allowlist-sanitized via Jsoup + CSS property filtering and rendered in a locked-down `WebView` with permanent virtual-origin CSP (`default-src 'none'; img-src 'self' data:;`).
- **Default-Blocked Tracking & Proxied Opt-In Images:** Remote resources are blocked by default; opt-in image fetches run strictly over HTTPS without `Referer` or cookies, capped at 5 MiB, magic-byte validated, and with `image/svg+xml` rejected.
- **Strict Transport Security:** TLS 1.3 / TLS 1.2 only, strict hostname verification, `usesCleartextTraffic="false"`, and `starttls.required = true`.
- **Encrypted Credential Storage:** DataStore + Google Tink AES-256-GCM backed by Android Keystore, with `allowBackup="false"`, strict `dataExtractionRules`, and R8 release log stripping.
- **UI Security Boundary Enforcement:** Detekt (`:app:detektUiBoundary`) verifies in CI that UI packages never import cryptographic vault, raw mail socket, or Room DAO classes.
