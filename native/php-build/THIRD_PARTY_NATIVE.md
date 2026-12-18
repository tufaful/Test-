# Native PHP Runtime Dependencies & GPL-3.0 Compliance

OpenHost is distributed under **GNU GPL-3.0-or-later**. The canonical unmodified FSF license text is included at repository root as `COPYING`.

## Separate-Process Aggregation Rule
The **PHP License v3.01** contains advertising/naming clauses that make it incompatible with *direct static/dynamic linking* into a GPL-3.0 binary. To maintain clean licensing separation, OpenHost:
1. Compiles `libphp.so` (CLI) and `libphp_cgi.so` (CGI) as standalone native executables.
2. Launches them strictly as **separate OS subprocesses** via `ProcessBuilder` with standard input/output/error pipes and CGI environment variables.
3. Never links `libphp` symbols into the Android JVM/DEX application or any GPL-3.0 native library.

## Native Runtime Dependency Inventory

| Component | Source / Pinned Version | Checksum Status | License (Verification Basis) | Role |
|---|---|---|---|---|
| PHP 8.4 (not yet built) | `php-8.4.29.tar.xz` (`https://www.php.net/distributions/`) | SHA-256 pinned (`f9b561a9990affaf48d0bec376a6b8c15c3324db0eac178b2a90a31bd285db47`) | PHP License v3.01 (per php.net distribution; verify `LICENSE` inside extracted archive at build time) | CLI & CGI interpreter subprocesses |
| SQLite Amalgamation (not yet built) | `sqlite-amalgamation-3550000.zip` (`3.55.0`, `https://www.sqlite.org/2026/`) | SHA3-256 (`d1ae05ff834bde94ce8d795034d3727ea12fae09711b96703539ba580b824214`) & SHA-256 (`c3408626159420e3096ff78825648787eb92e3e1250ecbae1ea096cfeb1fd782`) pinned | Public Domain dedication (per sqlite.org; verify header comment in extracted `sqlite3.c`) | Statically linked into PHP for `sqlite3` and `pdo_sqlite` |
| zlib | Android NDK Bionic sysroot (`-lz`) | Provided by target Android NDK / OS | zlib License (expected; verify NDK `NOTICE` file during build) | Compression extension (`zlib`) |
| Android Bionic libc / libm / libdl | Android OS runtime | Provided by device OS | BSD / Apache-2.0 (expected; verify NDK `NOTICE` file during build) | System runtime libraries |

When publishing native binaries, always include the generated `build-manifest.json` alongside `libphp.so` and `libphp_cgi.so` so users can reproduce the build from pinned source archives and checksums.
