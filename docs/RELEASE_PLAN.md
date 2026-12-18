# Release Plan — OpenHost

> **Current Status:** Not production-ready. Native PHP `8.4.29` compilation, real-device QA, permanent `applicationId` assignment, transitive license scan, and SIL OFL-1.1 font license files remain pending.

## Pre-Release Checklist
1. **License & Compliance Files**:
   - Confirm canonical unmodified FSF GPL-3.0 `COPYING` file is present at repo root (SHA-256 `3972dc9744f6499f0f9b2dbf76696f2ae7ad8af9b23dde66d6af86c9dfb36986`).
   - Attach full SIL OFL-1.1 license text files for bundled fonts (`Inter`, `JetBrains Mono`, `Noto Sans Bengali`, `Space Grotesk`).
   - Run a full transitive Gradle dependency license audit before distributing binaries.
2. **Permanent Application Identity** (once supplied by the project owner):
   - Current temporary identity: `namespace = "com.example"`, `applicationId = "com.aistudio.openhost.kzvqpm"`.
   - Exact files to update before first public release:
     1. `app/build.gradle.kts` (`applicationId`, and `namespace` if migrating Kotlin package tree)
     2. `app/src/main/java/com/example/service/OpenHostServerService.kt` (`ACTION_START` / `ACTION_STOP` intent action constants — currently `com.example.openhost.*`)
     3. `app/src/main/AndroidManifest.xml` (only if `namespace` changes from `com.example`, because `.OpenHostApp`, `.MainActivity`, and `.service.OpenHostServerService` are relative to `namespace`; `FileProvider` already uses `${applicationId}.fileprovider`)
     4. `app/src/main/java/com/example/...` & `app/src/test/java/com/example/...` + `app/src/androidTest/java/com/example/...` (only if migrating package/namespace)
     5. `app/proguard-rules.pro` (only if adding package-scoped keep rules)
     6. Optional Firebase config (`google-services.json`), if Firebase is ever enabled in a downstream fork.
3. **PHP 8.4.29 Native Build & Verification (`arm64-v8a` first)**:
   - Execute `RELEASE_BUILD=1 ABIS="arm64-v8a" ./native/php-build/build_php_android.sh` on Linux with NDK r27+.
   - Verify ELF headers, `DT_NEEDED`, 16 KB LOAD alignment, and `build-manifest.json` via `./native/php-build/verify_php_android.sh "arm64-v8a"`.
   - Do **not** declare `armeabi-v7a` or `x86_64` supported until individually built and tested.
4. **Tests & Device QA**:
   - Run `./gradlew :app:testDebugUnitTest` and verify all unit & Robolectric tests pass.
   - Run full device QA pass from `/docs/TEST_PLAN.md` on real `arm64-v8a` hardware across API 26, API 34, and API 35/36+ (including verifying `dataSync` 6-hour `onTimeout()` handling).
5. **Foreground Service Play Console Declaration**:
   - Decide before Play submission: keep `dataSync` (accepting the Android 15+ 6-hour/24h background session cap and documenting it for users) **or** migrate to `specialUse` with `android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE` and submit the required Play Console justification + demo video.
6. **Signing & Distribution**:
   - Configure release signing keystore via CI secrets (never commit keys to Git).
   - Build signed release APK (`assembleRelease`) and Android App Bundle (`bundleRelease`).
   - Publish source archive, `COPYING`, `build-manifest.json`, and build instructions on GitHub Releases alongside binaries (GPL-3.0 compliance).
   - Submit Google Play listing (`OpenHost`, <= 30 chars, no buzzwords, zero broad storage permissions).
