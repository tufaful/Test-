# System Architecture — OpenHost

## Packaging & Modularity Decision
To maintain strict clean architecture while preserving seamless single-module incremental builds in Android Studio / AI Studio (`compile_applet`), code is partitioned into acyclic domain packages under `app/src/main/java/com/example/`:

- `core/common` — shared models, formatting helpers, locale helper, DI container (`AppContainer`)
- `core/security` — PBKDF2-HMAC-SHA256 hashing, constant-time verify, canonical path confinement, upload filename sanitization, header/body redaction, Basic Auth parsing
- `core/storage` — workspace manager, SAF `DocumentFile` bridge, starter project bootstrapper
- `core/network` — Wi-Fi/LAN IPv4 resolver, MIME type registry, port availability checker
- `database` — Room DB (`OpenHostDatabase`), DAOs, entities, `SqliteManager` (native Android SQLite console/CRUD/dump/import), `MysqlClient` (pure-Kotlin MySQL/MariaDB v10 TCP protocol)
- `runtime/php` — `PhpRuntimeManager.kt` (`PhpRuntimeManager`, `PhpRuntimeStatus`, `PhpCgiResponseParser`, `StarterTemplates`)
- `server/http` — `OpenHostHttpServer` (HTTP/1.1, Range, HEAD, GZIP, CORS, ETag, SPA, 404, dir listing, live reload, Basic Auth), `SiteServerManager`
- `transfer` — `FileTransferHandler`, `QrCodeGenerator` (ZXing)
- `filedrop` — `FileDropHandler`
- `inspector` — `RequestInspectorStore` (in-memory flow + Room persistence + redaction + cURL export)
- `service` — `OpenHostServerService` (`dataSync` Foreground Service with `START_NOT_STICKY`, Android 15+ `onTimeout()` handler, notification channel, uptime ticker)
- `feature/dashboard`, `feature/websites`, `feature/editor`, `feature/database`, `feature/requests`, `feature/settings` — Compose screens + ViewModels
- `ui/theme` — Material 3 theme, colors, typography (with bundled local fonts)

## Dependency Direction
`feature/*` → `service` / domain managers → `database` / `core/*`. Zero circular dependencies. UI never touches sockets, `ProcessBuilder`, or SQLite directly.

## Future Multi-Module Extraction
Each package boundary maps 1:1 to a future Gradle module (`:core-security`, `:php-runtime`, `:web-server`, `:database`, etc.) once the repository expands past initial release.
