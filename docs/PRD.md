# Product Requirements Document (PRD) — OpenHost Android

- **Name**: OpenHost
- **Tagline**: Your Android. Your Server. No Limits.
- **Platform**: Native Android (Kotlin + Jetpack Compose)
- **SDK**: `minSdk = 26`, `compileSdk = 37`, `targetSdk = 37`
- **License**: GNU GPL-3.0-or-later
- **Monetization**: None (zero ads, zero subscriptions, zero paywalls, zero cloud account)
- **Languages**: English (`en`), Bengali (`bn`)

## Reference Scope Verification

Functional reference: **HostPilot** (`com.cosmovex.hostpilot`, CosmoVex — Google Play listing verified 2026-12-18).
Verified core areas:
1. Localhost & LAN web server (HTML/CSS/JS/media, Range, HEAD, GZIP, CORS, cache, custom 404, SPA fallback, live reload, multi-site, custom ports, Basic Auth password protection).
2. Offline PHP 8.4 execution & starter templates (JSON REST API, SQLite Guestbook).
3. Wi-Fi File Transfer (browser UI, upload/download, QR code, PIN, selected folder, temporary sharing).
4. File Drop (browser-accessible incoming file drop & inbox).
5. Database management (on-device SQLite console/browser/CRUD/import/export + external MySQL/MariaDB client).
6. Built-in code editor (PHP, HTML, CSS, JS, SQL, JSON, YAML, Markdown; undo/redo, find/replace, version history, large-file paging).
7. Request Inspector (HTTP/webhook/form capture, headers, body, history).
8. Persistent foreground server service (notification, uptime, access logs, battery guidance).

## Unverified / Out-of-Scope Boundaries
- No Node.js, Python, PostgreSQL, Docker, FTP/SFTP, Git hosting, or MySQL *server* on device.
- No cloud hosting, accounts, ads, or analytics.
- Some proprietary Play listing wording around "pro" sub-limits cannot be independently audited; OpenHost removes all artificial limits (sites, ports, DB queries, scripts, history).
