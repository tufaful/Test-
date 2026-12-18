# Security Policy

OpenHost treats localhost and LAN exposure as hostile-by-default.

## Implemented Safeguards

- Default bind address is `127.0.0.1` (localhost-only) unless the user explicitly enables LAN mode.
- Canonical path confinement (`canonicalPath.startsWith(rootCanonical + File.separator)`) prevents directory traversal.
- File Transfer PINs and Website Basic Auth passwords are stored as PBKDF2-HMAC-SHA256 salted hashes, never plaintext.
- Request Inspector and access logs automatically redact `Authorization`, `Cookie`, `Set-Cookie`, `X-Api-Key`, and `Proxy-Authorization` headers.
- File Drop and File Transfer operate only inside selected workspace/SAF folders, sanitizing filenames and enforcing upload size limits.
- PHP runner refuses to execute unverified dynamic downloads (Play DCL policy compliant).

## Reporting Vulnerabilities

Open a private security advisory in the project repository with reproduction steps, affected Android API level, and network mode. Do not post exploit payloads publicly before a fix is released.
