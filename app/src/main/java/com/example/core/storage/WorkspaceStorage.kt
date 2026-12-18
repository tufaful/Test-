package com.example.core.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.core.security.SecurityUtils
import java.io.File

/**
 * Manages OpenHost's sandboxed workspace directories and SAF DocumentFile imports.
 * Never requests broad storage permissions.
 */
class WorkspaceStorage(private val context: Context) {

    val rootDir: File = File(context.filesDir, "openhost").apply { mkdirs() }
    val sitesDir: File = File(rootDir, "sites").apply { mkdirs() }
    val defaultSiteDir: File = File(sitesDir, "default").apply { mkdirs() }
    val transferDir: File = File(rootDir, "transfer").apply { mkdirs() }
    val fileDropDir: File = File(rootDir, "file_drop").apply { mkdirs() }
    val databasesDir: File = File(rootDir, "databases").apply { mkdirs() }
    val runtimeDir: File = File(rootDir, "runtime").apply { mkdirs() }

    fun ensureDefaultContent() {
        val indexFile = File(defaultSiteDir, "index.html")
        if (!indexFile.exists()) {
            indexFile.writeText(DEFAULT_INDEX_HTML)
        }
        val styleFile = File(defaultSiteDir, "style.css")
        if (!styleFile.exists()) {
            styleFile.writeText(DEFAULT_STYLE_CSS)
        }
        val notFoundFile = File(defaultSiteDir, "404.html")
        if (!notFoundFile.exists()) {
            notFoundFile.writeText(DEFAULT_404_HTML)
        }
        val apiDemo = File(defaultSiteDir, "api.php")
        if (!apiDemo.exists()) {
            apiDemo.writeText(DEFAULT_API_PHP)
        }
        val infoFile = File(defaultSiteDir, "status.json")
        if (!infoFile.exists()) {
            infoFile.writeText("""{"app":"OpenHost","status":"online","license":"GPL-3.0-or-later"}""")
        }
        val readmeTransfer = File(transferDir, "welcome.txt")
        if (!readmeTransfer.exists()) {
            readmeTransfer.writeText("OpenHost Wi-Fi File Transfer folder.\nUpload files from any device on the same LAN.\n")
        }
    }

    fun siteDirectoryFor(name: String): File {
        val safe = SecurityUtils.sanitizeFilename(name.lowercase().replace(' ', '-'))
        return File(sitesDir, safe).apply { mkdirs() }
    }

    fun listFilesRecursive(baseDir: File, maxItems: Int = 300): List<File> {
        if (!baseDir.exists()) return emptyList()
        val result = mutableListOf<File>()
        baseDir.walkTopDown()
            .filter { it.isFile }
            .take(maxItems)
            .forEach { result.add(it) }
        return result.sortedBy { it.relativeTo(baseDir).path.lowercase() }
    }

    fun copySafTreeToDir(treeUri: Uri, targetDir: File): Int {
        val tree = DocumentFile.fromTreeUri(context, treeUri) ?: return 0
        targetDir.mkdirs()
        var copied = 0
        fun copyRecursive(doc: DocumentFile, dest: File) {
            if (doc.isDirectory) {
                val sub = File(dest, SecurityUtils.sanitizeFilename(doc.name ?: "dir")).apply { mkdirs() }
                doc.listFiles().forEach { child -> copyRecursive(child, sub) }
            } else if (doc.isFile) {
                val name = SecurityUtils.sanitizeFilename(doc.name ?: "file")
                val outFile = File(dest, name)
                context.contentResolver.openInputStream(doc.uri)?.use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output) }
                    copied++
                }
            }
        }
        tree.listFiles().forEach { child -> copyRecursive(child, targetDir) }
        return copied
    }

    fun readFilePage(file: File, pageIndex: Int, pageSizeBytes: Int = 65_536, encoding: String = "UTF-8"): Pair<String, Int> {
        if (!file.exists()) return "" to 0
        val charset = try {
            charset(encoding)
        } catch (_: Exception) {
            Charsets.UTF_8
        }
        val totalLength = file.length()
        val totalPages = ((totalLength + pageSizeBytes - 1) / pageSizeBytes).coerceAtLeast(1L).toInt()
        val safePage = pageIndex.coerceIn(0, totalPages - 1)
        val offset = safePage.toLong() * pageSizeBytes
        val buf = ByteArray(pageSizeBytes)
        java.io.RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset)
            val read = raf.read(buf)
            if (read <= 0) return "" to totalPages
            return String(buf, 0, read, charset) to totalPages
        }
    }

    companion object {
        private val DEFAULT_INDEX_HTML = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>OpenHost — Local Server Active</title>
              <link rel="stylesheet" href="/style.css" />
            </head>
            <body>
              <main class="card">
                <div class="badge">GPL-3.0-or-later</div>
                <h1>OpenHost Server Online</h1>
                <p>Your Android. Your Server. No Limits.</p>
                <p class="hint">Edit <code>index.html</code> inside the OpenHost Code tab and save to see live reload in action.</p>
                <div class="links">
                  <a href="/status.json">status.json</a>
                  <a href="/api.php">api.php</a>
                </div>
              </main>
            </body>
            </html>
        """.trimIndent()

        private val DEFAULT_STYLE_CSS = """
            body {
              margin: 0; min-height: 100vh; display: grid; place-items: center;
              font-family: system-ui, -apple-system, sans-serif;
              background: #0d1117; color: #f1f5f9;
            }
            .card {
              max-width: 520px; padding: 32px; border-radius: 20px;
              background: #161b22; border: 1px solid #2dd4bf44;
              box-shadow: 0 24px 60px rgba(0,0,0,0.45);
            }
            .badge {
              display: inline-block; padding: 4px 10px; border-radius: 999px;
              font-size: 12px; background: #2dd4bf22; color: #2dd4bf; font-weight: 600;
            }
            h1 { margin: 16px 0 8px; font-size: 28px; }
            p { color: #94a3b8; line-height: 1.5; }
            code { background: #0f172a; padding: 2px 6px; border-radius: 6px; color: #38bdf8; }
            .links { margin-top: 20px; display: flex; gap: 12px; }
            .links a {
              text-decoration: none; color: #0d1117; background: #2dd4bf;
              padding: 8px 16px; border-radius: 10px; font-weight: 600; font-size: 14px;
            }
        """.trimIndent()

        private val DEFAULT_404_HTML = """
            <!DOCTYPE html>
            <html lang="en">
            <head><meta charset="UTF-8" /><title>404 Not Found — OpenHost</title></head>
            <body style="font-family:system-ui;background:#0d1117;color:#f1f5f9;display:grid;place-items:center;min-height:100vh;margin:0;">
              <div style="text-align:center;">
                <h1 style="font-size:56px;color:#f43f5e;margin:0;">404</h1>
                <p style="color:#94a3b8;">The requested file was not found on this OpenHost site.</p>
                <a href="/" style="color:#2dd4bf;">Return Home</a>
              </div>
            </body>
            </html>
        """.trimIndent()

        private val DEFAULT_API_PHP = """
            <?php
            header('Content-Type: application/json; charset=utf-8');
            echo json_encode([
                'server' => 'OpenHost',
                'php_version' => PHP_VERSION,
                'timestamp' => date(DATE_ATOM),
                'message' => 'Hello from OpenHost PHP runtime!'
            ], JSON_PRETTY_PRINT);
        """.trimIndent()
    }
}
