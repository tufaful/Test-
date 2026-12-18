# Application Flow — OpenHost

## Navigation Topology

Adaptive Material 3 navigation switches automatically between:
- **Compact (`< 600dp`)**: Bottom `NavigationBar` with 5 destinations.
- **Medium / Expanded (`>= 600dp`)**: Side `NavigationRail`.

### Top-Level Tabs
1. **Server (Dashboard)** → Start/Stop foreground server, toggle Localhost / LAN, copy URL, view QR code sheet, open starter projects, monitor PHP runtime state, inspect live access log.
2. **Sites (Hosting, Transfer & Drop)** → Sub-tabs:
   - *Websites*: Create/Edit/Delete site, configure port, root folder (workspace or SAF), Basic Auth, SPA fallback, custom 404, dir listing, CORS, GZIP, Cache-Control, live reload, open in browser or file manager.
   - *Wi-Fi Transfer*: Select shared folder, set PIN, set expiry timer, toggle active, view LAN URL + QR code.
   - *File Drop*: Select inbox folder, toggle active, inspect/open/delete incoming submissions, view LAN Drop URL + QR code.
3. **Code (Editor & PHP Runner)** → File tree drawer/picker, starter project installer, offline syntax-highlighted WebView editor, undo/redo, find/replace, large-file page controls, encoding selector, Save + Version History restore sheet, PHP Run output/error drawer.
4. **Data (Databases)** → Segmented toggle:
   - *SQLite*: Database list, Create DB, Table browser, Row browser with Add/Edit/Delete dialog, SQL Console, Export/Import `.sql`.
   - *MySQL / MariaDB*: Saved external connection profiles, Add/Edit/Delete profile, Test Connection, SQL Console with tabular results & error reporting.
5. **Inspect (Request Inspector)** → Searchable live capture list, method/status filter chips, request detail sheet (headers redacted, body preview, copy cURL), clear history.

### Secondary Screen (Top Bar Settings Icon)
- **Settings & Security**: Language (English / বাংলা), Theme (System / Dark / Light), Default bind mode, Default port, Battery optimization guidance, Security checklist, PHP runtime diagnostics & native build notes, GPL-3.0 & third-party licenses.
