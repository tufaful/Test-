# OpenHost

**Your Android. Your Server. No Limits.**

OpenHost is a free, open-source, native Android (Kotlin + Jetpack Compose) local web server, PHP runtime integration, Wi-Fi file transfer tool, File Drop inbox, SQLite & external MySQL/MariaDB database client, offline code editor, and HTTP request inspector.

Licensed under **GNU GPL-3.0-or-later** (see `LICENSE` and canonical FSF text in `COPYING`). Zero ads, zero subscriptions, zero paywalls, zero mandatory cloud accounts.

> **Current Status:** Android app compiles and all `15/15` JVM/Robolectric unit tests pass. **Native PHP 8.4.29 compilation and real-device testing are NOT COMPLETE** — no placeholder PHP binaries are bundled.

## Key Capabilities

- **Embedded HTTP/1.1 Server**: Localhost (`127.0.0.1`) and LAN (`0.0.0.0`) binding, multi-site hosting, custom ports, HTTP `Range` (`206`), `HEAD`, `GZIP`, `CORS`, `Cache-Control` / `ETag`, SPA fallback, custom 404, directory listing toggle, live reload, UTF-8 filenames, Basic Auth (PBKDF2-HMAC-SHA256), and canonical path-traversal confinement.
- **PHP 8.4 Runtime Integration**: Native Android CLI/CGI process executor (`ProcessBuilder` inside `PhpRuntimeManager.kt`), hardened `php.ini` sandbox generator, multi-directory `open_basedir`, stdout/stderr capture, timeout guard, RFC 3875 CGI response parser, active subprocess shutdown tracking, starter projects (JSON REST API & SQLite Guestbook), plus a reproducible NDK cross-compilation pipeline in `/native/php-build/` pinned to **PHP 8.4.29** (SHA-256) and **SQLite 3.55.0** (SHA-256 + SHA3-256). Configured extensions: `sqlite3`, `pdo`, `pdo_sqlite`, `json`, `mbstring`, `ctype`, `filter`, `session`, `tokenizer`, `zlib` (`openssl` and `curl` are not enabled by default). Target priority is **`arm64-v8a`** only until other ABIs are built and tested.
- **Wi-Fi File Transfer & File Drop**: Browser-accessible upload/download console over LAN with QR code access, PBKDF2-hashed PIN protection, HttpOnly session cookie, temporary expiry timers, and scoped destination folders.
- **SQLite & External MySQL/MariaDB Client**: On-device SQLite DB creation, table/row browser, inline editing, SQL console, `.sql` import/export, plus a pure-Kotlin MySQL/MariaDB v10 wire-protocol client for external servers.
- **Offline Code Editor**: First-party zero-dependency WebView editor (`app/src/main/assets/editor/index.html`) with syntax highlighting for PHP, HTML, CSS, JavaScript, SQL, JSON, YAML, and Markdown, undo/redo, find/replace, large-file paging, and Room-backed version history.
- **Request Inspector & Foreground Service**: Real-time HTTP/webhook/form request capture with automatic credential/header redaction, `dataSync` foreground service with persistent notification, uptime counter, live access log, and Android 15+ `onTimeout()` handling (note: Android 15+ limits background `dataSync` sessions to 6 hours per 24h window).
- **Bilingual UI**: Full English and Bengali (`বাংলা`) localization.

## Build Requirements

- Android Studio (supporting AGP 9.1.1 / Gradle 9.3.1 / Kotlin 2.4.21) and **JDK 21**
- Android SDK (`minSdk = 26`, `compileSdk = 37`, `targetSdk = 37`)
- Optional for PHP `8.4.29` native execution: Linux host, Android NDK r27+, `curl`, `tar`, `xz`, `unzip`, `make`, `bison`, `re2c`, `autoconf`, `automake`, `libtool`, `pkg-config`, `python3`

## Documentation

All architecture, requirement traceability, security, database, network, PHP runtime, license audit, export/GitHub guide, test, and release docs live under `/docs/`.
