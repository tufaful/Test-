# PHP 8.4 Extensions Checklist for OpenHost

| Extension | Purpose | Status in `build_php_android.sh` |
|---|---|---|
| `sqlite3` | Local SQLite database access | Enabled |
| `pdo` / `pdo_sqlite` | Prepared-statement SQLite queries (Guestbook starter) | Enabled |
| `json` | REST API encoding/decoding | Enabled |
| `mbstring` | UTF-8 & Bengali string handling | Enabled (pass `libonig` to enable mbregex) |
| `ctype` | Character type checks | Enabled |
| `filter` | Input validation & sanitization | Enabled |
| `session` | Local web app sessions | Enabled |
| `tokenizer` | PHP code tooling | Enabled |
| `zlib` | Compression | Enabled |
| `openssl` | HTTPS client / hashing | Add cross-compiled OpenSSL prefix (`--with-openssl=...`) |
| `curl` | Outbound HTTP requests | Optional (`--with-curl=...`) |

All produced binaries must be linked with `-Wl,-z,max-page-size=16384` for Android 15+/16 16 KB page-size compatibility.
