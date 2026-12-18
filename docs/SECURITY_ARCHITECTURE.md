# Security Architecture — OpenHost

1. **Network Isolation**: Default server bind is `127.0.0.1` (localhost-only). LAN exposure (`0.0.0.0`) requires explicit user toggle.
2. **Authentication & Hashing**: Website HTTP Basic Auth passwords and Wi-Fi File Transfer PINs are hashed with `PBKDF2WithHmacSHA256` (120,000 iterations, 16-byte random salt) and verified using constant-time comparison (`MessageDigest.isEqual`). Plaintext secrets are never persisted or logged.
3. **File Confinement**: Every HTTP path and File Transfer path undergoes URL decoding, null-byte rejection, canonical resolution, and strict prefix check (`target.canonicalPath == root.canonicalPath || target.canonicalPath.startsWith(root.canonicalPath + File.separator)`).
4. **Upload Security**: Filenames are sanitized against path separators, control chars, and reserved names. Upload payloads enforce configurable size caps and reject oversized requests with `413 Payload Too Large`.
5. **Request Redaction**: Sensitive headers (`Authorization`, `Cookie`, `Set-Cookie`, `X-Api-Key`, `Proxy-Authorization`) and JSON/form secret keys (`password`, `token`, `secret`, `pin`) are redacted before storage or display in Request Inspector.
6. **External DB Credentials**: MySQL/MariaDB passwords are not stored in plaintext in Room; users provide them for the active session or authenticate securely.
7. **PHP Runtime Sandbox**: Generated `php.ini` configures `open_basedir`, `memory_limit = 128M`, `expose_php = Off`, `max_execution_time = 30`, and disables dangerous shell execution functions (`exec`, `shell_exec`, `system`, `passthru`, `proc_open`, `popen`).
8. **Google Play DCL Compliance**: OpenHost never downloads executable `.so`/`.dex`/`.jar` binaries at runtime. Native PHP binaries must be compiled and bundled inside the signed APK/AAB via `/native/php-build/`.
