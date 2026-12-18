# Network Architecture — OpenHost

## Embedded HTTP/1.1 Server
- Built on pure Kotlin `java.net.ServerSocket` with coroutine-backed worker pool (`Dispatchers.IO`).
- Supports simultaneous listeners: multiple configured website ports + optional Wi-Fi File Transfer port (default `8085`) + optional File Drop port (default `8086`).
- Bind host:
  - Localhost-only: `127.0.0.1`
  - LAN/Wi-Fi: `0.0.0.0` (displayed URL resolves active site-local non-loopback IPv4 via `NetworkInterface`).

## Protocol Features
- Methods: `GET`, `HEAD`, `POST`, `PUT`, `DELETE`, `OPTIONS`
- Streaming I/O with 64 KB buffer for large video/audio/archives
- HTTP `Range: bytes=start-end` → `206 Partial Content` with `Accept-Ranges: bytes` & `Content-Range`
- Conditional caching via weak `ETag` + `If-None-Match` → `304 Not Modified`
- Optional `GZIP` compression for text/JSON/HTML/CSS/JS/SVG responses
- Configurable `CORS` headers + `OPTIONS` preflight
- Live reload polling endpoint (`/__openhost_reload`) injected into HTML when enabled
- UTF-8 percent-decoded path resolution with canonical confinement

## External MySQL / MariaDB Client
- Connects outward over TCP (default port `3306`) using MySQL Protocol v10.
- Supports Initial Handshake v10, `mysql_native_password` authentication, optional TLS socket upgrade, `COM_QUERY` execution, and length-encoded result-set decoding.
