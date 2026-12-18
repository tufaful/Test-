package com.example.transfer

import com.example.core.network.NetworkUtils
import com.example.core.security.SecurityUtils
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Browser-accessible Wi-Fi File Transfer backend logic:
 * - Optional PBKDF2 PIN protection with HttpOnly SameSite=Strict session cookie & brute-force cooldown
 * - Temporary sharing expiration enforcement
 * - Safe path resolution, multi-file upload, deletion, and filename sanitization inside selected folder
 */
class FileTransferHandler(
    private val sharedDirProvider: () -> File,
    private val pinHashProvider: () -> Pair<String?, String?>,
    private val expiryEpochProvider: () -> Long
) {
    private val sessions = ConcurrentHashMap<String, Long>()
    private val failedAttempts = AtomicInteger(0)
    private val lockedUntilEpochMs = AtomicLong(0L)

    fun isExpired(): Boolean {
        val expiry = expiryEpochProvider()
        return expiry > 0L && System.currentTimeMillis() > expiry
    }

    fun remainingExpiryText(): String? {
        val expiry = expiryEpochProvider()
        if (expiry <= 0L) return null
        val diffSec = ((expiry - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
        if (diffSec == 0L) return "Expired"
        val h = diffSec / 3600L
        val m = (diffSec % 3600L) / 60L
        val s = diffSec % 60L
        return if (h > 0) "${h}h ${m}m left" else "${m}m ${s}s left"
    }

    fun isPinRequired(): Boolean {
        val (hash, salt) = pinHashProvider()
        return !hash.isNullOrBlank() && !salt.isNullOrBlank()
    }

    fun isLockedOut(): Boolean {
        val until = lockedUntilEpochMs.get()
        if (until > 0L && System.currentTimeMillis() < until) return true
        if (until > 0L) {
            lockedUntilEpochMs.set(0L)
            failedAttempts.set(0)
        }
        return false
    }

    fun isAuthorized(cookieHeader: String?): Boolean {
        if (!isPinRequired()) return true
        val token = parseSessionCookie(cookieHeader) ?: return false
        val expiresAt = sessions[token] ?: return false
        if (System.currentTimeMillis() > expiresAt) {
            sessions.remove(token)
            return false
        }
        return true
    }

    fun verifyPinAndCreateSession(pin: String): String? {
        if (isLockedOut()) return null
        val (hash, salt) = pinHashProvider()
        if (!SecurityUtils.verifySecret(pin, hash, salt)) {
            val fails = failedAttempts.incrementAndGet()
            if (fails >= MAX_FAILED_ATTEMPTS) {
                lockedUntilEpochMs.set(System.currentTimeMillis() + LOCKOUT_MS)
            }
            return null
        }
        failedAttempts.set(0)
        lockedUntilEpochMs.set(0L)
        pruneExpiredSessions()
        val token = SecurityUtils.generateSessionToken()
        sessions[token] = System.currentTimeMillis() + SESSION_TTL_MS
        return token
    }

    fun revokeSession(cookieHeader: String?) {
        val token = parseSessionCookie(cookieHeader) ?: return
        sessions.remove(token)
    }

    fun listSharedFiles(): List<File> {
        val dir = sharedDirProvider().apply { mkdirs() }
        return dir.listFiles { f -> f.isFile }?.sortedBy { it.name.lowercase() } ?: emptyList()
    }

    fun saveUpload(rawFilename: String, bytes: ByteArray): Result<File> = runCatching {
        val dir = sharedDirProvider().apply { mkdirs() }
        val safeName = SecurityUtils.sanitizeFilename(rawFilename)
        var target = File(dir, safeName)
        var counter = 1
        while (target.exists()) {
            val base = safeName.substringBeforeLast('.')
            val ext = safeName.substringAfterLast('.', "")
            target = if (ext.isNotEmpty() && ext != safeName) {
                File(dir, "${base}_$counter.$ext")
            } else {
                File(dir, "${safeName}_$counter")
            }
            counter++
        }
        target.writeBytes(bytes)
        target
    }

    fun deleteSharedFile(rawFilename: String): Boolean {
        val file = resolveDownload(rawFilename) ?: return false
        return runCatching { file.delete() }.getOrDefault(false)
    }

    fun resolveDownload(rawFilename: String): File? {
        val dir = sharedDirProvider()
        val safe = SecurityUtils.resolveSafePath(dir, "/$rawFilename") ?: return null
        return if (safe.exists() && safe.isFile) safe else null
    }

    fun renderPinPage(error: Boolean = false, locked: Boolean = false): String {
        val errHtml = when {
            locked -> """<p style="color:#fbbf24;margin-bottom:12px;">Too many failed attempts. Wait 30 seconds and try again.</p>"""
            error -> """<p style="color:#f43f5e;margin-bottom:12px;">Incorrect PIN. Please try again.</p>"""
            else -> ""
        }
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
              <title>OpenHost Wi-Fi Transfer — PIN Required</title>
              <style>
                body{margin:0;min-height:100vh;display:grid;place-items:center;background:#0d1117;color:#f1f5f9;font-family:system-ui,sans-serif;}
                .card{background:#161b22;border:1px solid #334155;border-radius:16px;padding:28px;width:min(360px,90vw);text-align:center;}
                input{width:100%;box-sizing:border-box;padding:12px;border-radius:10px;border:1px solid #475569;background:#0f172a;color:#fff;font-size:18px;text-align:center;letter-spacing:4px;margin:12px 0;}
                button{width:100%;padding:12px;border:0;border-radius:10px;background:#2dd4bf;color:#0d1117;font-weight:700;font-size:15px;cursor:pointer;}
              </style>
            </head>
            <body>
              <div class="card">
                <h2>OpenHost Wi-Fi Transfer</h2>
                <p style="color:#94a3b8;font-size:14px;">Enter the session PIN shown on your Android device.</p>
                $errHtml
                <form method="post" action="/__auth">
                  <input type="password" name="pin" inputmode="numeric" placeholder="PIN" required autofocus />
                  <button type="submit">Unlock</button>
                </form>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    fun renderTransferPortal(statusMessage: String? = null, isError: Boolean = false): String {
        val files = listSharedFiles()
        val expiryBadge = remainingExpiryText()?.let {
            """<span class="badge">⏳ ${SecurityUtils.escapeHtml(it)}</span>"""
        }.orEmpty()
        val logoutBtn = if (isPinRequired()) {
            """<a class="ghost" href="/__logout">Lock</a>"""
        } else ""
        val banner = statusMessage?.let {
            val bg = if (isError) "#4c0519" else "#064e3b"
            val bd = if (isError) "#f43f5e" else "#10b981"
            val fg = if (isError) "#fecdd3" else "#d1fae5"
            """<div id="statusBox" style="background:$bg;border:1px solid $bd;color:$fg;padding:12px;border-radius:10px;margin-bottom:14px;">${SecurityUtils.escapeHtml(it)}</div>"""
        } ?: """<div id="statusBox" style="display:none;padding:12px;border-radius:10px;margin-bottom:14px;"></div>"""

        val rowsHtml = if (files.isEmpty()) {
            """<p style="color:#94a3b8;">No files in the shared folder yet. Upload one above.</p>"""
        } else {
            files.joinToString("\n") { f ->
                val encoded = URLEncoder.encode(f.name, "UTF-8").replace("+", "%20")
                val escapedName = SecurityUtils.escapeHtml(f.name)
                """
                <div class="row">
                  <div class="info">
                    <div class="name">$escapedName</div>
                    <div class="meta">${NetworkUtils.formatBytes(f.length())}</div>
                  </div>
                  <div class="actions">
                    <a class="dl" href="/download/$encoded">Download</a>
                    <form method="post" action="/delete/$encoded" style="margin:0;" onsubmit="return confirm('Delete $escapedName?');">
                      <button type="submit" class="del">Delete</button>
                    </form>
                  </div>
                </div>
                """.trimIndent()
            }
        }
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
              <title>OpenHost Wi-Fi File Transfer</title>
              <style>
                body{margin:0;padding:24px;background:#0d1117;color:#f1f5f9;font-family:system-ui,sans-serif;}
                .wrap{max-width:760px;margin:0 auto;}
                .top{display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:16px;flex-wrap:wrap;}
                h1{margin:0;font-size:24px;}
                .badge{background:#1e293b;color:#fbbf24;padding:4px 10px;border-radius:999px;font-size:12px;}
                .ghost{color:#cbd5e1;border:1px solid #334155;padding:6px 12px;border-radius:8px;text-decoration:none;font-size:13px;}
                .card{background:#161b22;border:1px solid #334155;border-radius:16px;padding:20px;margin-bottom:16px;}
                .dropzone{border:2px dashed #2dd4bf66;border-radius:12px;padding:22px;text-align:center;margin-bottom:12px;transition:border-color .15s,background .15s;}
                .dropzone.drag{border-color:#2dd4bf;background:#2dd4bf14;}
                .row{display:flex;justify-content:space-between;align-items:center;padding:12px 0;border-bottom:1px solid #1e293b;gap:12px;flex-wrap:wrap;}
                .info{min-width:0;flex:1;}
                .name{font-weight:600;word-break:break-all;}
                .meta{font-size:12px;color:#94a3b8;}
                .actions{display:flex;gap:8px;align-items:center;}
                .dl,button{background:#2dd4bf;color:#0d1117;text-decoration:none;border:0;padding:8px 14px;border-radius:8px;font-weight:700;cursor:pointer;white-space:nowrap;font-size:13px;}
                .del{background:#334155;color:#fda4af;}
                .progress-wrap{height:8px;background:#0f172a;border-radius:999px;overflow:hidden;margin-top:10px;display:none;}
                .progress-bar{height:100%;width:0%;background:#2dd4bf;transition:width .1s;}
                input[type=file]{color:#cbd5e1;max-width:100%;}
              </style>
            </head>
            <body>
              <div class="wrap">
                <div class="top">
                  <div style="display:flex;align-items:center;gap:10px;flex-wrap:wrap;">
                    <h1>OpenHost Wi-Fi Transfer</h1>
                    $expiryBadge
                  </div>
                  $logoutBtn
                </div>
                $banner
                <div class="card">
                  <h3 style="margin-top:0;">Upload to Phone</h3>
                  <form id="uploadForm" method="post" action="/upload" enctype="multipart/form-data">
                    <div class="dropzone" id="dropzone">
                      <p style="margin:0 0 10px;color:#94a3b8;">Drag &amp; drop files here or choose files (max 32 MB per request)</p>
                      <input id="fileInput" type="file" name="file" multiple required />
                    </div>
                    <button id="submitBtn" type="submit">Upload Selected Files</button>
                    <div class="progress-wrap" id="progWrap"><div class="progress-bar" id="progBar"></div></div>
                    <div id="progText" style="font-size:12px;color:#94a3b8;margin-top:6px;"></div>
                  </form>
                </div>
                <div class="card">
                  <h3 style="margin-top:0;">Shared Files (${files.size})</h3>
                  $rowsHtml
                </div>
              </div>
              <script>
              (function(){
                var form = document.getElementById('uploadForm');
                var input = document.getElementById('fileInput');
                var dz = document.getElementById('dropzone');
                var wrap = document.getElementById('progWrap');
                var bar = document.getElementById('progBar');
                var txt = document.getElementById('progText');
                var status = document.getElementById('statusBox');
                var btn = document.getElementById('submitBtn');
                function showMsg(msg, err){
                  status.style.display = 'block';
                  status.style.background = err ? '#4c0519' : '#064e3b';
                  status.style.border = '1px solid ' + (err ? '#f43f5e' : '#10b981');
                  status.style.color = err ? '#fecdd3' : '#d1fae5';
                  status.textContent = msg;
                }
                ['dragenter','dragover'].forEach(function(e){
                  dz.addEventListener(e, function(ev){ ev.preventDefault(); dz.classList.add('drag'); });
                });
                ['dragleave','drop'].forEach(function(e){
                  dz.addEventListener(e, function(ev){ ev.preventDefault(); dz.classList.remove('drag'); });
                });
                dz.addEventListener('drop', function(ev){
                  if (ev.dataTransfer && ev.dataTransfer.files.length) input.files = ev.dataTransfer.files;
                });
                form.addEventListener('submit', function(ev){
                  if (!window.XMLHttpRequest || !input.files.length) return;
                  ev.preventDefault();
                  var fd = new FormData();
                  for (var i = 0; i < input.files.length; i++) fd.append('file', input.files[i]);
                  var xhr = new XMLHttpRequest();
                  xhr.open('POST', '/upload', true);
                  xhr.setRequestHeader('X-OpenHost-XHR', '1');
                  wrap.style.display = 'block';
                  bar.style.width = '0%';
                  btn.disabled = true;
                  xhr.upload.onprogress = function(e){
                    if (e.lengthComputable) {
                      var pct = Math.round((e.loaded / e.total) * 100);
                      bar.style.width = pct + '%';
                      txt.textContent = 'Uploading… ' + pct + '%';
                    }
                  };
                  xhr.onload = function(){
                    btn.disabled = false;
                    if (xhr.status >= 200 && xhr.status < 300) {
                      var msg = 'Upload complete.';
                      try { msg = JSON.parse(xhr.responseText).message || msg; } catch(e){}
                      showMsg(msg, false);
                      setTimeout(function(){ location.reload(); }, 600);
                    } else {
                      var err = 'Upload failed (HTTP ' + xhr.status + ').';
                      try { err = JSON.parse(xhr.responseText).message || err; } catch(e){}
                      showMsg(err, true);
                    }
                  };
                  xhr.onerror = function(){
                    btn.disabled = false;
                    showMsg('Network error during upload.', true);
                  };
                  xhr.send(fd);
                });
              })();
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun pruneExpiredSessions() {
        val now = System.currentTimeMillis()
        sessions.entries.removeIf { it.value < now }
    }

    private fun parseSessionCookie(cookieHeader: String?): String? {
        if (cookieHeader.isNullOrBlank()) return null
        return cookieHeader.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("oh_transfer=") }
            ?.substringAfter("oh_transfer=")
    }

    companion object {
        private const val MAX_FAILED_ATTEMPTS = 5
        private const val LOCKOUT_MS = 30_000L
        private const val SESSION_TTL_MS = 6L * 3600_000L
    }
}
