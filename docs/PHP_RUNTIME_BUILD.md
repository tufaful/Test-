# PHP 8.4 Native Runtime Build — OpenHost

## Current Status: NOT COMPLETE (Blocked on External NDK Build Host)
The Google AI Studio build container does **not** include Android NDK or native C build tools (`clang`, `gcc`, `make`, `cmake`, `autoconf`, `automake`, `libtool`, `bison`, `re2c`, `pkg-config`). Therefore:
- **No placeholder `libphp.so` or `libphp_cgi.so` is bundled.**
- OpenHost reports `PhpRuntimeStatus.NotBundled` and returns HTTP `503 Service Unavailable` for `.php` requests instead of faking PHP output.
- The build pipeline (`native/php-build/build_php_android.sh` and `verify_php_android.sh`) has passed `bash -n` syntax validation only — it has **not** yet been executed end-to-end against PHP `8.4.29` on Linux NDK r27+.

## Pinned Verified Source Versions (as of 2026-12-18)
| Component | Version | Source URL | Checksum (Verified) |
|---|---|---|---|
| **PHP** (security release, 2026-12-17) | `8.4.29` | `https://www.php.net/distributions/php-8.4.29.tar.xz` | SHA-256: `f9b561a9990affaf48d0bec376a6b8c15c3324db0eac178b2a90a31bd285db47` (from `php.net/releases/index.php?json&version=8.4`) |
| **SQLite Amalgamation** (2026) | `3.55.0` (`3550000`) | `https://www.sqlite.org/2026/sqlite-amalgamation-3550000.zip` | SHA3-256: `d1ae05ff834bde94ce8d795034d3727ea12fae09711b96703539ba580b824214` (from `sqlite.org/download.html`)<br>SHA-256: `c3408626159420e3096ff78825648787eb92e3e1250ecbae1ea096cfeb1fd782` (verified against downloaded SHA3-256-checked archive) |

Checksum validation runs **before archive extraction** (including on cached files in `native/php-build/.work/`). Setting `RELEASE_BUILD=1` strictly forbids unverified overrides (`ALLOW_UNVERIFIED_SOURCE=1`).

## Target Priority
1. **`arm64-v8a`** (default in `build_php_android.sh` and `app/build.gradle.kts`)
2. `armeabi-v7a` and `x86_64` — **do not claim support** until each is built and tested individually on matching hardware/emulators.

## Step-by-Step Build Instructions (Linux x86_64 Host Recommended)

1. Install host prerequisites:
   ```bash
   sudo apt-get update
   sudo apt-get install -y curl tar xz-utils unzip make bison re2c autoconf automake libtool pkg-config python3
   ```
2. Install **Android NDK r27+** via Android Studio SDK Manager (or `sdkmanager "ndk;27.2.12479018"`) and export:
   ```bash
   export ANDROID_NDK_HOME="$HOME/Android/Sdk/ndk/27.2.12479018"
   ```
3. Build PHP `8.4.29` CLI (`libphp.so`) and CGI (`libphp_cgi.so`) + static SQLite amalgamation (`3.55.0`) for `arm64-v8a`:
   ```bash
   chmod +x ./native/php-build/build_php_android.sh ./native/php-build/verify_php_android.sh
   RELEASE_BUILD=1 ABIS="arm64-v8a" ./native/php-build/build_php_android.sh
   ```
   Outputs generated under `app/src/main/jniLibs/arm64-v8a/`:
   - `libphp.so` (CLI)
   - `libphp_cgi.so` (CGI)
   - `build-manifest.json` (source SHA-256 & SHA3-256 hashes, ABI, API 26, NDK version, 16 KB page alignment, binary SHA-256 checksums)
4. Verify ELF headers, `DT_NEEDED` dependencies, and 16 KB LOAD alignment:
   ```bash
   ./native/php-build/verify_php_android.sh "arm64-v8a"
   ```
5. Confirm canonical unmodified GNU GPL-3.0 `COPYING` is present at repo root (already included; SHA-256 `3972dc9744f6499f0f9b2dbf76696f2ae7ad8af9b23dde66d6af86c9dfb36986`).
6. Build & install the Android app (Gradle automatically sets `abiFilters += ["arm64-v8a"]` once `libphp.so` exists, and packages executables with `useLegacyPackaging = true`):
   ```bash
   ./gradlew :app:assembleDebug
   ```
7. On a real `arm64-v8a` Android device (API 26+), verify PHP version (`8.4.29`), configured extensions (`sqlite3`, `pdo`, `pdo_sqlite`, `json`, `mbstring`, `ctype`, `filter`, `session`, `tokenizer`, `zlib`), inline execution, starter projects, and localhost/LAN `.php` HTTP requests. (Note: `openssl` and `curl` PHP extensions are **not** enabled by default in `build_php_android.sh`.)
