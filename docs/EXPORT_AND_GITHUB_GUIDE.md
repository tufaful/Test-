# OpenHost — Export, GitHub Upload & Android Studio Guide

This guide prepares OpenHost for clean export from Google AI Studio to Android Studio, GitHub, and external Linux PHP 8.4.29 NDK compilation.

## 1. Export from Google AI Studio
- Download the project ZIP via AI Studio's export/settings menu.
- Do **not** commit `.env`, `*.jks`, `debug.keystore`, `debug.keystore.base64`, `.build-outputs/`, `.gradle/`, `build/`, or `native/php-build/.work/`.
- The canonical unmodified GNU GPL-3.0 `COPYING` file is already included at repository root alongside `LICENSE`.

## 2. Optional Environment Variables & Properties
No secrets are required for debug builds or local development.

| Variable / Property | Purpose | Default / Status |
|---|---|---|
| `ANDROID_NDK_HOME` | Path to Android NDK r27+ for `native/php-build/build_php_android.sh` | Required only when building PHP native binaries |
| `RELEASE_BUILD=1` | Enforces mandatory archive checksum checks (forbids `ALLOW_UNVERIFIED_SOURCE=1`) | `0` (`RELEASE_BUILD=1` recommended for releases) |
| `PHP_VERSION` / `PHP_SHA256` | PHP 8.4 source archive and SHA-256 checksum | Pinned to `8.4.29` / `f9b561a9...285db47` |
| `SQLITE_YEAR` / `SQLITE_VERSION` / `SQLITE_VERSION_NUM` | SQLite amalgamation source version | Pinned to `2026` / `3.55.0` / `3550000` |
| `SQLITE_SHA3_256` / `SQLITE_SHA256` | SQLite amalgamation checksums | Pinned (both verified before extraction) |
| `ABIS` | Space-separated ABIs for PHP build | `arm64-v8a` |
| `-Popenhost.abis="arm64-v8a"` | Explicit Gradle ABI filter (auto-defaults to `arm64-v8a` once `libphp.so` exists) | Optional |
| `KEYSTORE_PATH` / `STORE_PASSWORD` / `KEY_PASSWORD` | Release signing keystore credentials | Required only for signed release APK/AAB |

## 3. Application Identity (Before First Public Release)
Current identifiers are intentionally kept unchanged for export compatibility:
- `namespace = "com.example"`
- `applicationId = "com.aistudio.openhost.kzvqpm"`

Before publishing to Google Play or locking public releases, replace the temporary `applicationId` (and optionally `namespace`) in the files listed under **Permanent Application Identity** in `/docs/RELEASE_PLAN.md`.

## 4. Initialize & Push to GitHub (Manual)
```bash
unzip OpenHost.zip -d OpenHost
cd OpenHost

# Ensure executable permissions survive ZIP extraction and are recorded in Git
chmod +x gradlew native/php-build/build_php_android.sh native/php-build/verify_php_android.sh

git init
git add .
git update-index --chmod=+x gradlew native/php-build/build_php_android.sh native/php-build/verify_php_android.sh
git status

# Confirm COPYING exists and matches FSF GPL-3.0 (674 lines, 35149 bytes)
sha256sum COPYING

git commit -m "Initial OpenHost Android source export (PHP 8.4.29 native build pending)"
git branch -M main
git remote add origin https://github.com/<your-username>/OpenHost.git
git push -u origin main
```

## 5. GitHub Actions Workflows
- `.github/workflows/android-ci.yml` (**active**): Uses Temurin JDK 21, validates shell script syntax, runs `./gradlew :app:testDebugUnitTest`, builds `:app:assembleDebug`, and uploads unit test reports + debug APK artifacts. It does **not** compile native PHP binaries.
- `.github/workflows/php-ndk-build.yml.disabled` (**inactive template**): Design only. Rename to `.yml` only after the first real Linux NDK r27+ build of PHP `8.4.29` is verified end-to-end.

## 6. Open & Build in Android Studio
1. Open the `OpenHost/` root folder in Android Studio (supporting AGP 9.1.1 / Gradle 9.3.1 / Kotlin 2.4.21, JDK 21).
2. Let Gradle sync. Android Studio generates your local `local.properties` automatically (gitignored).
3. Run unit tests: `./gradlew :app:testDebugUnitTest`
4. Build debug APK: `./gradlew :app:assembleDebug`

## 7. Build PHP 8.4.29 Native Runtime (External Linux Host)
Follow `/docs/PHP_RUNTIME_BUILD.md`:
```bash
export ANDROID_NDK_HOME="$HOME/Android/Sdk/ndk/27.2.12479018"
RELEASE_BUILD=1 ABIS="arm64-v8a" ./native/php-build/build_php_android.sh
./native/php-build/verify_php_android.sh "arm64-v8a"
```
Then rebuild and test on a real `arm64-v8a` Android device (API 26+) using `/docs/TEST_PLAN.md`.
