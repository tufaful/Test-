package com.example.filedrop

import com.example.core.network.NetworkUtils
import com.example.core.security.SecurityUtils
import com.example.database.FileDropDao
import com.example.database.FileDropItemEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Browser-accessible File Drop backend handler.
 * Accepts incoming submissions strictly into the selected inbox folder and persists metadata in Room.
 */
class FileDropHandler(
    private val dropDirProvider: () -> File,
    private val fileDropDao: FileDropDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun saveDroppedFile(rawFilename: String, bytes: ByteArray, senderIp: String): Result<File> = runCatching {
        if (bytes.isEmpty()) throw IllegalArgumentException("Empty file cannot be saved.")
        val dir = dropDirProvider().apply { mkdirs() }
        val safeName = SecurityUtils.sanitizeFilename(rawFilename)
        val stamped = "${System.currentTimeMillis()}_${System.nanoTime() % 10000}_$safeName"
        val target = File(dir, stamped)
        target.writeBytes(bytes)
        val mime = NetworkUtils.mimeTypeFor(safeName)
        scope.launch {
            fileDropDao.insert(
                FileDropItemEntity(
                    originalName = safeName,
                    storedPath = target.canonicalPath,
                    mimeType = mime,
                    sizeBytes = target.length(),
                    senderIp = senderIp
                )
            )
        }
        target
    }

    fun renderDropPortal(statusMessage: String? = null, isError: Boolean = false): String {
        val banner = statusMessage?.let {
            val bg = if (isError) "#4c0519" else "#064e3b"
            val bd = if (isError) "#f43f5e" else "#10b981"
            val fg = if (isError) "#fecdd3" else "#d1fae5"
            """<div id="statusBox" style="background:$bg;border:1px solid $bd;color:$fg;padding:12px;border-radius:10px;margin-bottom:14px;">${SecurityUtils.escapeHtml(it)}</div>"""
        } ?: """<div id="statusBox" style="display:none;padding:12px;border-radius:10px;margin-bottom:14px;"></div>"""

        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
              <title>OpenHost File Drop</title>
              <style>
                body{margin:0;min-height:100vh;display:grid;place-items:center;background:#0d1117;color:#f1f5f9;font-family:system-ui,sans-serif;padding:16px;box-sizing:border-box;}
                .card{background:#161b22;border:1px solid #334155;border-radius:20px;padding:28px;width:min(480px,100%);text-align:center;box-sizing:border-box;}
                .dropzone{border:2px dashed #38bdf888;border-radius:14px;padding:26px 16px;margin:16px 0;transition:border-color .15s,background .15s;}
                .dropzone.drag{border-color:#38bdf8;background:#38bdf818;}
                input[type=file]{color:#cbd5e1;max-width:100%;}
                button{width:100%;padding:12px;border:0;border-radius:10px;background:#38bdf8;color:#0d1117;font-weight:700;font-size:15px;cursor:pointer;}
                button:disabled{opacity:.6;cursor:wait;}
                .progress-wrap{height:8px;background:#0f172a;border-radius:999px;overflow:hidden;margin-top:12px;display:none;}
                .progress-bar{height:100%;width:0%;background:#38bdf8;transition:width .1s;}
              </style>
            </head>
            <body>
              <div class="card">
                <h1 style="margin-top:0;">OpenHost File Drop</h1>
                <p style="color:#94a3b8;font-size:14px;">Send one or more files straight into this device's File Drop inbox (max 32 MB per request).</p>
                $banner
                <form id="dropForm" method="post" action="/drop" enctype="multipart/form-data">
                  <div class="dropzone" id="dropzone">
                    <p style="margin:0 0 12px;color:#94a3b8;font-size:13px;">Drag &amp; drop files here or tap below</p>
                    <input id="fileInput" type="file" name="file" multiple required />
                  </div>
                  <button id="sendBtn" type="submit">Send Files</button>
                  <div class="progress-wrap" id="progWrap"><div class="progress-bar" id="progBar"></div></div>
                  <div id="progText" style="font-size:12px;color:#94a3b8;margin-top:8px;"></div>
                </form>
              </div>
              <script>
              (function(){
                var form = document.getElementById('dropForm');
                var input = document.getElementById('fileInput');
                var dz = document.getElementById('dropzone');
                var wrap = document.getElementById('progWrap');
                var bar = document.getElementById('progBar');
                var txt = document.getElementById('progText');
                var status = document.getElementById('statusBox');
                var btn = document.getElementById('sendBtn');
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
                  xhr.open('POST', '/drop', true);
                  xhr.setRequestHeader('X-OpenHost-XHR', '1');
                  wrap.style.display = 'block';
                  bar.style.width = '0%';
                  btn.disabled = true;
                  xhr.upload.onprogress = function(e){
                    if (e.lengthComputable) {
                      var pct = Math.round((e.loaded / e.total) * 100);
                      bar.style.width = pct + '%';
                      txt.textContent = 'Sending… ' + pct + '%';
                    }
                  };
                  xhr.onload = function(){
                    btn.disabled = false;
                    if (xhr.status >= 200 && xhr.status < 300) {
                      var msg = 'Files delivered!';
                      try { msg = JSON.parse(xhr.responseText).message || msg; } catch(e){}
                      showMsg(msg, false);
                      txt.textContent = '';
                      input.value = '';
                    } else {
                      var err = 'Delivery failed (HTTP ' + xhr.status + ').';
                      try { err = JSON.parse(xhr.responseText).message || err; } catch(e){}
                      showMsg(err, true);
                    }
                  };
                  xhr.onerror = function(){
                    btn.disabled = false;
                    showMsg('Network error during transfer.', true);
                  };
                  xhr.send(fd);
                });
              })();
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}
