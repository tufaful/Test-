# Dependency & License Audit — OpenHost

Project License: **GNU GPL-3.0-or-later** (`LICENSE` header + canonical unmodified FSF text in `COPYING`, SHA-256 `3972dc9744f6499f0f9b2dbf76696f2ae7ad8af9b23dde66d6af86c9dfb36986`).

## Verification Status
- **Verified direct dependencies** (2026-12-18): Inspected `.pom` `<license>` tags from the Gradle module cache and OpenType `name` tables inside `app/src/main/res/font/*.ttf`.
- **Not yet verified**: Full **transitive** dependency tree license report (recommended: run a Gradle license-report task prior to public release), exact NDK `NOTICE` files (once PHP is compiled), and bundled SIL OFL-1.1 license text files for the 4 fonts (only the license URLs are embedded in the TTF tables).

## Direct Dependencies

| Dependency | Version | License | Evidence | Scope / GPL-3.0 Note |
|---|---|---|---|---|
| `androidx.core:core-ktx` | 1.18.0 | Apache-2.0 | `core-ktx-1.18.0.pom` | Runtime — compatible with GPL-3.0 |
| `androidx.activity:activity-compose` | 1.10.1 | Apache-2.0 | `activity-compose-1.10.1.pom` | Runtime — compatible with GPL-3.0 |
| `androidx.lifecycle:*` | 2.8.7 | Apache-2.0 | `lifecycle-*-2.8.7.pom` | Runtime — compatible with GPL-3.0 |
| `androidx.documentfile:documentfile` | 1.0.1 | Apache-2.0 | `documentfile-1.0.1.pom` | Runtime — compatible with GPL-3.0 |
| `androidx.room:*` | 2.7.0 | Apache-2.0 | `room-*-2.7.0.pom` | Runtime/KSP — compatible with GPL-3.0 |
| `androidx.compose:compose-bom` (`material3 1.4.0`, `ui 1.7.2`, `material-icons-* 1.7.8`) | 2026.06.01 | Apache-2.0 | `compose-bom-2026.06.01.pom` + module POMs | Runtime — compatible with GPL-3.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-*` | 1.10.2 | Apache-2.0 | `kotlinx-coroutines-*-1.10.2.pom` | Runtime — compatible with GPL-3.0 |
| `com.google.zxing:core` | 3.5.3 | Apache-2.0 | `zxing-parent-3.5.3.pom` | Runtime — compatible with GPL-3.0 |
| Bundled TTF fonts (`inter`, `jetbrains_mono`, `noto_sans_bengali`, `space_grotesk`) | 4.001 / 2.211 / 3.011 / 2.000 | SIL OFL-1.1 (URL verified in TTF `name` table) | Attach full OFL-1.1 text per font before Play/GitHub binary release | Bundled asset — OFL allows bundling in GPL apps |
| `junit:junit` | 4.13.2 | EPL-1.0 | `junit-4.13.2.pom` | **Test-only** (`testImplementation`; NOT distributed in APK) |
| `org.robolectric:robolectric` | 4.16.1 | MIT | `robolectric-4.16.1.pom` | **Test-only** (`testImplementation`; NOT distributed in APK) |
| `php-8.4.29.tar.xz` (optional native build) | 8.4.29 | PHP License v3.01 | Not yet extracted/built | **GPL-incompatible for linking** — compiled as standalone CLI/CGI executables invoked via `ProcessBuilder` |
| `sqlite-amalgamation-3550000.zip` (optional native build) | 3.55.0 | Public Domain | Upstream sqlite.org dedication (not yet extracted) | Compatible; verify header when building |

## Code Editor Clarification
`app/src/main/assets/editor/index.html` is a **first-party, zero-dependency HTML/CSS/JavaScript syntax highlighter and editor** written specifically for OpenHost and licensed under **GNU GPL-3.0-or-later**. **CodeMirror is NOT included in this project.**
