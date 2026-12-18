# Implementation Plan — OpenHost

1. **Phase 1 — Research & Scope Lock** (Done): Verified HostPilot public Play Store scope; documented free/pro mapping.
2. **Phase 2 — Technical Feasibility** (Done): Locked `minSdk = 26`, pure-Kotlin HTTP/1.1 & MySQL v10 client, native Android SQLite, offline WebView editor, ZXing QR, and NDK PHP 8.4 build pipeline.
3. **Phase 3 — Documentation & Repository Hygiene** (Done): Created `/docs/` (14 files), `LICENSE`, `README.md`, `CONTRIBUTING.md`, `SECURITY.md`, `CHANGELOG.md`, `THIRD_PARTY_NOTICES.md`, CI workflow.
4. **Phase 4 — Core Security, Storage, Network, Database & Runtime** (In Progress): SecurityUtils, WorkspaceStorage, NetworkUtils, Room DB, SqliteManager, MysqlClient, PhpRuntimeManager, StarterTemplates.
5. **Phase 5 — HTTP Server, File Transfer, File Drop, Inspector & FGS**: OpenHostHttpServer, SiteServerManager, FileTransferHandler, FileDropHandler, RequestInspectorStore, OpenHostServerService.
6. **Phase 6 — Compose UI, Offline Code Editor & Bilingual Strings**: Material 3 theme, bundled fonts, custom adaptive icon, Dashboard/Sites/Code/Data/Inspect/Settings screens, `values/` + `values-bn/`.
7. **Phase 7 — Tests & Build Verification**: JUnit/Robolectric tests for security, HTTP server, SQLite, PHP runtime, and request redaction; `compile_applet` build check.
8. **Phase 8 — Release & NDK PHP Pipeline** (User/CI Step): Build `libphp.so` via `/native/php-build/build_php_android.sh`, test on real API 26–36 devices, sign release AAB.
