# Technical Requirements — OpenHost

- **Language**: Kotlin 2.4.21
- **UI Framework**: Jetpack Compose + Material 3 (BOM 2026.06.01)
- **AGP**: 9.1.1 with KSP 2.3.14 (Gradle 9.3.1, JDK 21 recommended for CI/local builds)
- **SDK**: `minSdk = 26`, `compileSdk = 37`, `targetSdk = 37`
- **Persistence**: Room 2.7.0 (local app metadata, sites, request logs, editor snapshots, DB profiles, file drop inbox, preferences)
- **Concurrency**: Kotlin Coroutines + StateFlow / SharedFlow (`Dispatchers.IO` for sockets, file I/O, SQL, and child processes)
- **QR Generation**: `com.google.zxing:core:3.5.3` (Apache-2.0)
- **Storage**: App-private workspace (`filesDir/openhost/`) + Android Storage Access Framework (`androidx.documentfile`)
- **Networking**: Native `java.net.ServerSocket` / `Socket` (HTTP/1.1 server & MySQL/MariaDB v10 client)
- **Permissions (Least Privilege)**: `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (optional user action). Zero broad storage permissions.
- **Foreground Service Limitations**: Currently declares `foregroundServiceType="dataSync"` (`START_NOT_STICKY` + `Service.onTimeout()`). Under Android 15+ (API 35+), `dataSync` background sessions are strictly capped at **6 cumulative hours per 24-hour window**; reopening the app resets the timer. Switching to `specialUse` for unrestricted local-server uptime would require a Play Console manual declaration, `android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE`, and demo video review.
- **PHP Native Pipeline**: Cross-compilation scripts under `/native/php-build/` prioritizing **`arm64-v8a`** (API 26, 16 KB ELF page alignment) with pinned PHP `8.4.29` (SHA-256) and SQLite `3.55.0` (SHA-256 + SHA3-256). `armeabi-v7a` and `x86_64` are **not** claimed supported until individually built and tested.
