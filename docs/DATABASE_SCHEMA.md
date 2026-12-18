# Database Schema — OpenHost

OpenHost uses Room (`openhost_meta.db`, version 1) strictly for device-local configuration and history:

1. **`sites`** — Hosted websites
   - `id` (PK auto), `name`, `port`, `rootPath`, `safTreeUri` (nullable), `bindLan` (bool), `spaFallback` (bool), `custom404Path` (nullable), `directoryListing` (bool), `corsEnabled` (bool), `gzipEnabled` (bool), `cacheControlSeconds` (int), `liveReload` (bool), `authEnabled` (bool), `authUsername` (nullable), `authPasswordHash` (nullable PBKDF2), `authSalt` (nullable Base64), `isRunning` (bool), `createdAt` (long)
2. **`request_logs`** — Captured HTTP/webhook/form requests
   - `id` (PK auto), `siteName`, `method`, `path`, `queryString`, `headersJson` (redacted), `bodyPreview` (capped & redacted), `statusCode`, `latencyMs`, `clientIp`, `contentType`, `timestamp`
3. **`file_drop_items`** — Incoming File Drop submissions
   - `id` (PK auto), `originalName`, `storedPath`, `mimeType`, `sizeBytes`, `senderIp`, `receivedAt`
4. **`editor_snapshots`** — Code Editor version history
   - `id` (PK auto), `filePath`, `content`, `encoding`, `savedAt`, `note`
5. **`mysql_profiles`** — External MySQL/MariaDB client connections (passwords stored encrypted or prompted per session; never logged)
   - `id` (PK auto), `label`, `host`, `port`, `databaseName`, `username`, `useTls`, `createdAt`
6. **`app_settings`** — Key-value preferences (`language`, `theme_mode`, `default_port`, `bind_lan`, `transfer_pin_hash`, `transfer_pin_salt`, `transfer_port`, `transfer_expiry_epoch`, `transfer_dir`, `drop_port`, `drop_dir`, `drop_max_mb`)

User-created SQLite databases reside separately as standard `.sqlite` / `.db` files under `filesDir/openhost/databases/` (or user-selected folders).
