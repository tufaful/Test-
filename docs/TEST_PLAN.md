# Test Plan — OpenHost

## Automated Local JVM & Robolectric Tests (Verified in Workspace)
- **`SecurityUtilsTest`**: PBKDF2 hashing/verification, wrong PIN rejection, canonical path traversal (`../`, URL-encoded `%2e%2e`, null bytes), filename sanitization, header/body redaction, Basic Auth parsing.
- **`HttpServerTest`**: Starts real `OpenHostHttpServer` on ephemeral localhost port; verifies `GET`, `HEAD` (empty body), `404` custom page, `Range: bytes=2-5` (`206 Partial Content`), Basic Auth `401`/`200`, `php.ini` hardening, and starter templates.
- **`PhpRuntimeTest`**: Verifies honest `NotBundled` status when `libphp.so` is absent, inline execution returns `exitCode = 127` with no fake output, multi-directory `open_basedir` + CGI `php.ini` generation, RFC 3875 CGI header/status/multi-cookie parsing, and HTTP `503` response for `.php` when native binaries are absent.

## Pending Real-Device PHP 8.4 Verification (Requires NDK Build of `arm64-v8a`)
Record Device Model, Android API Level, and ABI before marking PHP 8.4 `COMPLETE`:
1. Native library extraction check (`applicationInfo.nativeLibraryDir/libphp.so` and `libphp_cgi.so` executable).
2. `php -v` reports `PHP 8.4.x`.
3. `php -m` confirms `sqlite3`, `pdo`, `pdo_sqlite`, `json`, `mbstring`, `ctype`, `filter`, `session`, `tokenizer`, `zlib`.
4. Basic PHP script stdout & stderr capture.
5. Invalid PHP syntax error reporting & non-zero exit code.
6. SQLite PDO create table, insert, and select via Guestbook starter.
7. Authorized file read/write inside site root & blocked `open_basedir` escape.
8. HTTP `GET`/`POST` to localhost and LAN `.php` site (including `$_GET`, `$_POST`, `header()`, `Set-Cookie`, HTTP status).
9. Runtime shutdown terminates active PHP child processes cleanly.
