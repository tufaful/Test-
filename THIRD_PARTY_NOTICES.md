# Third-Party Notices & License Status

OpenHost is licensed under **GNU GPL-3.0-or-later** (see `LICENSE` and canonical FSF text in `COPYING`).

> **Scope note:** Direct runtime dependency licenses below were verified from Maven `.pom` files in the build cache and OpenType `name` tables inside bundled `.ttf` files on 2026-12-18. A complete **transitive** dependency license scan (e.g., via Gradle license-report plugin) has **not** yet been executed and should be run before first public Play Store release.

| Component | Version | License | Verification Evidence | Distribution Scope |
|---|---|---|---|---|
| AndroidX Core KTX | 1.18.0 | Apache-2.0 | Verified in `core-ktx-1.18.0.pom` | Bundled in APK |
| AndroidX Activity Compose | 1.10.1 | Apache-2.0 | Verified in `activity-compose-1.10.1.pom` | Bundled in APK |
| AndroidX Lifecycle (runtime-ktx, viewmodel-compose, runtime-compose) | 2.8.7 | Apache-2.0 | Verified in `lifecycle-*-2.8.7.pom` | Bundled in APK |
| AndroidX DocumentFile | 1.0.1 | Apache-2.0 | Verified in `documentfile-1.0.1.pom` | Bundled in APK |
| AndroidX Room (runtime, ktx, compiler) | 2.7.0 | Apache-2.0 | Verified in `room-*-2.7.0.pom` | Runtime in APK; compiler build-time only |
| Jetpack Compose BOM & Material 3 / UI / Icons | BOM 2026.06.01 (`material3 1.4.0`, `ui 1.7.2`, `material-icons-* 1.7.8`) | Apache-2.0 | Verified in `compose-bom-2026.06.01.pom` and module `.pom` files | Bundled in APK |
| Kotlinx Coroutines (core, android) | 1.10.2 | Apache-2.0 | Verified in `kotlinx-coroutines-*-1.10.2.pom` | Bundled in APK |
| ZXing Core (QR encoding) | 3.5.3 | Apache-2.0 | Inherited from verified `zxing-parent-3.5.3.pom` | Bundled in APK |
| Inter (`inter.ttf`) | 4.001 | SIL OFL-1.1 | TTF `name` table points to `https://openfontlicense.org` (attach full OFL text before release) | Bundled asset |
| JetBrains Mono (`jetbrains_mono.ttf`) | 2.211 | SIL OFL-1.1 | TTF `name` table points to `https://scripts.sil.org/OFL` (attach full OFL text before release) | Bundled asset |
| Noto Sans Bengali (`noto_sans_bengali.ttf`) | 3.011 | SIL OFL-1.1 | TTF `name` table points to `https://openfontlicense.org` (attach full OFL text before release) | Bundled asset |
| Space Grotesk (`space_grotesk.ttf`) | 2.000 | SIL OFL-1.1 | TTF `name` table points to `https://scripts.sil.org/OFL` (attach full OFL text before release) | Bundled asset |
| JUnit 4 | 4.13.2 | EPL-1.0 | Verified in `junit-4.13.2.pom` | **Test-only** (`testImplementation`, NOT in APK) |
| Robolectric | 4.16.1 | MIT | Verified in `robolectric-4.16.1.pom` | **Test-only** (`testImplementation`, NOT in APK) |
| Code Editor (`app/src/main/assets/editor/index.html`) | 1.0.0 | GPL-3.0-or-later | First-party zero-dependency HTML/CSS/JS tokenizer written for OpenHost (**CodeMirror is NOT bundled**) | Bundled asset |
| MySQL/MariaDB Client (`database/MysqlClient.kt`) | 1.0.0 | GPL-3.0-or-later | First-party pure-Kotlin TCP v10 client | Bundled in APK |
| PHP 8.4 (optional native build via `native/php-build/`) | `8.4.29` (pinned, not built) | PHP License v3.01 | Not yet built/extracted; separate subprocess aggregate (see `native/php-build/THIRD_PARTY_NATIVE.md`) | **Not bundled yet** |
| SQLite (Android platform + optional PHP build) | Platform / `3.55.0` (pinned, not built) | Public Domain | Upstream sqlite.org dedication (verify extracted source header at build time) | Platform OS / optional static PHP dep |
