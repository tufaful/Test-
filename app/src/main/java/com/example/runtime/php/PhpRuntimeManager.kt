package com.example.runtime.php

import android.content.Context
import android.os.Build
import com.example.core.security.SecurityUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.TimeUnit

data class PhpBuildManifest(
    val phpVersion: String,
    val sqliteVersion: String,
    val ndkVersion: String,
    val abi: String,
    val apiLevel: Int,
    val pageSizeAlignment: Int,
    val builtAtUtc: String,
    val cliSha256: String,
    val cgiSha256: String
)

sealed class PhpRuntimeStatus {
    data class Ready(
        val binaryPath: String,
        val cgiBinaryPath: String?,
        val version: String,
        val abi: String,
        val sha256: String,
        val extensions: List<String>,
        val missingExtensions: List<String>,
        val manifestPresent: Boolean,
        val manifest: PhpBuildManifest? = null
    ) : PhpRuntimeStatus()

    data class NotBundled(
        val searchedPaths: List<String>,
        val deviceAbi: String,
        val requiredExtensions: List<String> = PhpRuntimeManager.REQUIRED_EXTENSIONS
    ) : PhpRuntimeStatus()
}

data class PhpExecutionResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val elapsedMs: Long,
    val runtimeAvailable: Boolean,
    val timedOut: Boolean = false
)

data class PhpCgiRawResult(
    val exitCode: Int,
    val stdoutBytes: ByteArray,
    val stderr: String,
    val elapsedMs: Long,
    val runtimeAvailable: Boolean,
    val timedOut: Boolean = false
)

data class ParsedCgiResponse(
    val statusCode: Int,
    val statusReason: String,
    val headers: List<Pair<String, String>>,
    val bodyBytes: ByteArray
)

/**
 * Parses RFC 3875 CGI stdout (headers + blank line + body) produced by php-cgi.
 */
object PhpCgiResponseParser {
    fun parse(rawStdout: ByteArray): ParsedCgiResponse {
        val (sepIndex, sepLen) = findHeaderBodySeparator(rawStdout)
        if (sepIndex < 0) {
            return ParsedCgiResponse(
                statusCode = 200,
                statusReason = "OK",
                headers = listOf("Content-Type" to "text/html; charset=utf-8"),
                bodyBytes = rawStdout
            )
        }
        val headerText = String(rawStdout, 0, sepIndex, StandardCharsets.ISO_8859_1)
        val bodyBytes = rawStdout.copyOfRange(sepIndex + sepLen, rawStdout.size)
        var statusCode = 200
        var statusReason = "OK"
        val headers = mutableListOf<Pair<String, String>>()
        headerText.lines().forEach { rawLine ->
            val line = rawLine.trimEnd('\r')
            val colon = line.indexOf(':')
            if (colon <= 0) return@forEach
            val key = line.substring(0, colon).trim()
            val value = line.substring(colon + 1).trim()
            if (key.equals("Status", ignoreCase = true)) {
                val code = value.substringBefore(' ').toIntOrNull()
                if (code != null && code in 100..599) {
                    statusCode = code
                    statusReason = value.substringAfter(' ', "OK").ifBlank { "OK" }
                }
            } else if (!key.equals("Content-Length", ignoreCase = true)) {
                headers.add(key to value)
            }
        }
        if (headers.none { it.first.equals("Content-Type", ignoreCase = true) }) {
            headers.add("Content-Type" to "text/html; charset=utf-8")
        }
        return ParsedCgiResponse(statusCode, statusReason, headers, bodyBytes)
    }

    private fun findHeaderBodySeparator(bytes: ByteArray): Pair<Int, Int> {
        var i = 0
        while (i < bytes.size) {
            if (i + 3 < bytes.size &&
                bytes[i] == '\r'.code.toByte() &&
                bytes[i + 1] == '\n'.code.toByte() &&
                bytes[i + 2] == '\r'.code.toByte() &&
                bytes[i + 3] == '\n'.code.toByte()
            ) return i to 4
            if (i + 1 < bytes.size &&
                bytes[i] == '\n'.code.toByte() &&
                bytes[i + 1] == '\n'.code.toByte()
            ) return i to 2
            i++
        }
        return -1 to 0
    }
}

/**
 * Real Android native PHP 8.4 runtime integration.
 * - Executes standalone CLI (`libphp.so`) and CGI (`libphp_cgi.so`) binaries as separate subprocesses
 *   (preserves GPL-3.0-or-later aggregation separation from PHP License v3.01).
 * - Strictly avoids runtime dynamic binary downloads (Google Play DCL policy compliant).
 * - Never fakes or simulates PHP output when native binaries are absent.
 */
class PhpRuntimeManager(
    private val context: Context,
    private val runtimeDir: File
) {
    private val iniFile = File(runtimeDir, "php.ini")
    private val activeProcesses = CopyOnWriteArraySet<Process>()

    @Volatile
    private var cachedStatus: PhpRuntimeStatus? = null

    fun detectRuntime(forceRefresh: Boolean = false): PhpRuntimeStatus {
        if (!forceRefresh) cachedStatus?.let { return it }
        val deviceAbi = Build.SUPPORTED_ABIS?.firstOrNull()?.takeIf { it.isNotBlank() } ?: "arm64-v8a"
        val nativeLibDir = context.applicationInfo?.nativeLibraryDir?.takeIf { it.isNotBlank() }
        val cliCandidates = buildList {
            if (nativeLibDir != null) {
                add(File(nativeLibDir, "libphp.so"))
                add(File(nativeLibDir, "php"))
            }
            add(File(runtimeDir, "bin/php"))
        }
        val cgiCandidates = buildList {
            if (nativeLibDir != null) {
                add(File(nativeLibDir, "libphp_cgi.so"))
                add(File(nativeLibDir, "php-cgi"))
            }
            add(File(runtimeDir, "bin/php-cgi"))
        }
        val cliBinary = cliCandidates.firstOrNull { isExecutableSafe(it) }
        if (cliBinary == null) {
            val status = PhpRuntimeStatus.NotBundled(
                searchedPaths = cliCandidates.map { it.path },
                deviceAbi = deviceAbi
            )
            cachedStatus = status
            return status
        }

        val cgiBinary = cgiCandidates.firstOrNull { isExecutableSafe(it) }
        val version = runQuickCommand(cliBinary, listOf("-r", "echo PHP_VERSION;"))
            .ifBlank { "PHP (unknown version)" }
        val modules = runQuickCommand(cliBinary, listOf("-m"))
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("[") }
        val missing = REQUIRED_EXTENSIONS.filter { req -> modules.none { it.equals(req, ignoreCase = true) } }
        val hash = runCatching { SecurityUtils.sha256Hex(cliBinary).take(16) }.getOrDefault("n/a")
        val manifestFile = listOfNotNull(
            nativeLibDir?.let { File(it, "build-manifest.json") },
            File(runtimeDir, "build-manifest.json")
        ).firstOrNull { runCatching { it.exists() && it.isFile }.getOrDefault(false) }
        val manifest = manifestFile?.let { parseManifest(it) }

        val status = PhpRuntimeStatus.Ready(
            binaryPath = cliBinary.path,
            cgiBinaryPath = cgiBinary?.path,
            version = version,
            abi = deviceAbi,
            sha256 = hash,
            extensions = modules,
            missingExtensions = missing,
            manifestPresent = manifestFile != null,
            manifest = manifest
        )
        cachedStatus = status
        return status
    }

    private fun parseManifest(file: File): PhpBuildManifest? = runCatching {
        val json = JSONObject(file.readText(StandardCharsets.UTF_8))
        PhpBuildManifest(
            phpVersion = json.optString("phpVersion", ""),
            sqliteVersion = json.optString("sqliteVersion", ""),
            ndkVersion = json.optString("ndkVersion", ""),
            abi = json.optString("abi", ""),
            apiLevel = json.optInt("apiLevel", 26),
            pageSizeAlignment = json.optInt("pageSizeAlignment", 0),
            builtAtUtc = json.optString("builtAtUtc", ""),
            cliSha256 = json.optString("cliSha256", ""),
            cgiSha256 = json.optString("cgiSha256", "")
        )
    }.getOrNull()

    private fun isExecutableSafe(file: File): Boolean =
        runCatching { file.exists() && file.canExecute() }.getOrDefault(false)

    fun writeHardenedPhpIni(openBaseDirs: List<File>, cgiMode: Boolean = false): File {
        runtimeDir.mkdirs()
        val safeBase = openBaseDirs
            .mapNotNull { runCatching { it.canonicalPath }.getOrNull() }
            .distinct()
            .joinToString(File.pathSeparator)
        val content = buildPhpIniContent(safeBase, cgiMode)
        iniFile.writeText(content)
        return iniFile
    }

    suspend fun executeScript(
        scriptFile: File,
        workingDir: File = scriptFile.parentFile ?: runtimeDir,
        timeoutSeconds: Long = 15,
        extraEnv: Map<String, String> = emptyMap(),
        additionalBaseDirs: List<File> = emptyList()
    ): PhpExecutionResult = withContext(Dispatchers.IO) {
        val status = detectRuntime()
        if (status !is PhpRuntimeStatus.Ready) {
            return@withContext unavailableResult()
        }

        val allowedDirs = listOfNotNull(workingDir, scriptFile.parentFile) + additionalBaseDirs
        val ini = writeHardenedPhpIni(allowedDirs, cgiMode = false)
        val raw = runBinaryProcess(
            binaryPath = status.binaryPath,
            args = listOf("-c", ini.path, "-f", scriptFile.canonicalPath),
            workingDir = workingDir,
            stdinBytes = ByteArray(0),
            envVars = extraEnv,
            timeoutSeconds = timeoutSeconds
        )
        PhpExecutionResult(
            exitCode = raw.exitCode,
            stdout = String(raw.stdoutBytes, StandardCharsets.UTF_8),
            stderr = raw.stderr,
            elapsedMs = raw.elapsedMs,
            runtimeAvailable = raw.runtimeAvailable,
            timedOut = raw.timedOut
        )
    }

    suspend fun executeCgiRequest(
        scriptFile: File,
        rootDir: File,
        requestBody: ByteArray,
        cgiEnv: Map<String, String>,
        timeoutSeconds: Long = 15
    ): PhpCgiRawResult = withContext(Dispatchers.IO) {
        val status = detectRuntime()
        if (status !is PhpRuntimeStatus.Ready) {
            val unavail = unavailableResult()
            return@withContext PhpCgiRawResult(
                exitCode = unavail.exitCode,
                stdoutBytes = ByteArray(0),
                stderr = unavail.stderr,
                elapsedMs = 0,
                runtimeAvailable = false
            )
        }
        val binary = status.cgiBinaryPath ?: status.binaryPath
        val useCgiFlags = status.cgiBinaryPath != null
        val ini = writeHardenedPhpIni(listOf(rootDir, scriptFile.parentFile ?: rootDir), cgiMode = useCgiFlags)
        val args = if (useCgiFlags) {
            listOf("-c", ini.path)
        } else {
            listOf("-c", ini.path, "-f", scriptFile.canonicalPath)
        }
        runBinaryProcess(
            binaryPath = binary,
            args = args,
            workingDir = rootDir,
            stdinBytes = requestBody,
            envVars = cgiEnv,
            timeoutSeconds = timeoutSeconds
        )
    }

    suspend fun executeInlineCode(
        code: String,
        workingDir: File,
        timeoutSeconds: Long = 15
    ): PhpExecutionResult = withContext(Dispatchers.IO) {
        val tempScript = File(context.cacheDir, "openhost_run_${System.nanoTime()}.php")
        try {
            tempScript.writeText(code)
            // Explicitly allow both workingDir and tempScript parent (cacheDir) so open_basedir never blocks inline runs.
            executeScript(
                scriptFile = tempScript,
                workingDir = workingDir,
                timeoutSeconds = timeoutSeconds,
                additionalBaseDirs = listOf(context.cacheDir)
            )
        } finally {
            runCatching { tempScript.delete() }
        }
    }

    /**
     * Force-terminates all running PHP child processes (invoked on server shutdown / service destroy).
     */
    fun shutdownAll() {
        activeProcesses.forEach { proc ->
            runCatching { proc.destroyForcibly() }
        }
        activeProcesses.clear()
    }

    fun activeProcessCount(): Int = activeProcesses.size

    private fun runBinaryProcess(
        binaryPath: String,
        args: List<String>,
        workingDir: File,
        stdinBytes: ByteArray,
        envVars: Map<String, String>,
        timeoutSeconds: Long
    ): PhpCgiRawResult {
        val start = System.currentTimeMillis()
        var proc: Process? = null
        return try {
            val pb = ProcessBuilder(listOf(binaryPath) + args).directory(workingDir)
            val env = pb.environment()
            env["HOME"] = runtimeDir.path
            env["TMPDIR"] = context.cacheDir.path
            env.putAll(envVars)

            proc = pb.start()
            activeProcesses.add(proc)

            val stdoutOut = ByteArrayOutputStream()
            val stderrBuf = StringBuilder()

            val outThread = Thread {
                runCatching { proc.inputStream.use { it.copyTo(stdoutOut, 8192) } }
            }
            val errThread = Thread {
                runCatching { proc.errorStream.bufferedReader().use { stderrBuf.append(it.readText()) } }
            }
            outThread.start()
            errThread.start()

            if (stdinBytes.isNotEmpty()) {
                runCatching {
                    proc.outputStream.use { it.write(stdinBytes); it.flush() }
                }
            } else {
                runCatching { proc.outputStream.close() }
            }

            val finished = proc.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
            }
            outThread.join(1500)
            errThread.join(1500)

            PhpCgiRawResult(
                exitCode = if (finished) proc.exitValue() else -1,
                stdoutBytes = stdoutOut.toByteArray(),
                stderr = if (!finished) "Execution timed out after ${timeoutSeconds}s.\n$stderrBuf" else stderrBuf.toString(),
                elapsedMs = System.currentTimeMillis() - start,
                runtimeAvailable = true,
                timedOut = !finished
            )
        } catch (e: Exception) {
            PhpCgiRawResult(
                exitCode = 1,
                stdoutBytes = ByteArray(0),
                stderr = "Failed to launch PHP process: ${e.message}",
                elapsedMs = System.currentTimeMillis() - start,
                runtimeAvailable = true
            )
        } finally {
            proc?.let { activeProcesses.remove(it) }
        }
    }

    private fun unavailableResult(): PhpExecutionResult {
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        return PhpExecutionResult(
            exitCode = 127,
            stdout = "",
            stderr = "Native PHP 8.4 binaries (libphp.so / libphp_cgi.so) are not bundled in this build for ABI '$abi'.\n" +
                "Run native/php-build/build_php_android.sh with Android NDK r27+ to compile PHP 8.4 " +
                "with sqlite3, pdo_sqlite, json, mbstring, and zlib into app/src/main/jniLibs/$abi/ and rebuild.",
            elapsedMs = 0,
            runtimeAvailable = false
        )
    }

    private fun runQuickCommand(binary: File, args: List<String>): String = runCatching {
        val proc = ProcessBuilder(listOf(binary.path) + args).redirectErrorStream(false).start()
        val out = proc.inputStream.bufferedReader().readText().trim()
        proc.waitFor(5, TimeUnit.SECONDS)
        out
    }.getOrDefault("")

    companion object {
        val REQUIRED_EXTENSIONS = listOf("sqlite3", "pdo_sqlite", "json", "mbstring", "ctype", "filter", "session", "zlib")

        fun buildPhpIniContent(openBaseDirPath: String, cgiMode: Boolean = false): String = buildString {
            appendLine("[PHP]")
            appendLine("engine = On")
            appendLine("short_open_tag = Off")
            appendLine("expose_php = Off")
            appendLine("max_execution_time = 30")
            appendLine("max_input_time = 30")
            appendLine("memory_limit = 128M")
            appendLine("error_reporting = E_ALL")
            appendLine("display_errors = On")
            appendLine("display_startup_errors = On")
            appendLine("log_errors = On")
            appendLine("post_max_size = 32M")
            appendLine("upload_max_filesize = 32M")
            appendLine("file_uploads = On")
            appendLine("allow_url_fopen = Off")
            appendLine("allow_url_include = Off")
            appendLine("""default_charset = "UTF-8"""")
            appendLine("disable_functions = exec,passthru,shell_exec,system,proc_open,popen,pcntl_exec")
            if (openBaseDirPath.isNotBlank()) {
                appendLine("""open_basedir = "$openBaseDirPath"""")
            }
            if (cgiMode) {
                appendLine()
                appendLine("[cgi]")
                appendLine("cgi.force_redirect = 1")
                appendLine("cgi.fix_pathinfo = 0")
                appendLine("cgi.rfc2616_headers = 0")
            }
            appendLine()
            appendLine("[Session]")
            appendLine("session.cookie_httponly = 1")
            appendLine("session.use_strict_mode = 1")
            appendLine("session.cookie_samesite = Lax")
        }
    }
}

object StarterTemplates {

    enum class Template(val id: String, val title: String, val folderName: String) {
        JSON_REST_API("json_api", "JSON REST API", "starter-json-api"),
        SQLITE_GUESTBOOK("guestbook", "SQLite Guestbook", "starter-sqlite-guestbook")
    }

    fun install(template: Template, targetDir: File): File {
        targetDir.mkdirs()
        return when (template) {
            Template.JSON_REST_API -> {
                val index = File(targetDir, "index.php")
                index.writeText(
                    """
                    <?php
                    declare(strict_types=1);
                    header('Content-Type: application/json; charset=utf-8');
                    header('Access-Control-Allow-Origin: *');

                    ${'$'}method = ${'$'}_SERVER['REQUEST_METHOD'] ?? 'GET';
                    ${'$'}path = parse_url(${'$'}_SERVER['REQUEST_URI'] ?? '/', PHP_URL_PATH);

                    ${'$'}response = [
                        'app' => 'OpenHost JSON REST API Starter',
                        'php_version' => PHP_VERSION,
                        'method' => ${'$'}method,
                        'path' => ${'$'}path,
                        'timestamp' => gmdate('c'),
                        'endpoints' => ['/api/health', '/api/items']
                    ];

                    if (${'$'}path === '/api/items' && ${'$'}method === 'POST') {
                        ${'$'}input = json_decode(file_get_contents('php://input') ?: '{}', true);
                        ${'$'}response['received'] = ${'$'}input;
                    }

                    echo json_encode(${'$'}response, JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES);
                    """.trimIndent()
                )
                File(targetDir, "README.md").writeText(
                    "# JSON REST API Starter\n\nServe this folder in OpenHost Sites or run `index.php` from the Code tab."
                )
                index
            }
            Template.SQLITE_GUESTBOOK -> {
                val index = File(targetDir, "index.php")
                index.writeText(
                    """
                    <?php
                    declare(strict_types=1);
                    ${'$'}db = new PDO('sqlite:' . __DIR__ . '/guestbook.sqlite');
                    ${'$'}db->setAttribute(PDO::ATTR_ERRMODE, PDO::ERRMODE_EXCEPTION);
                    ${'$'}db->exec('CREATE TABLE IF NOT EXISTS entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        author TEXT NOT NULL,
                        message TEXT NOT NULL,
                        created_at TEXT DEFAULT CURRENT_TIMESTAMP
                    )');

                    if ((${'$'}_SERVER['REQUEST_METHOD'] ?? 'GET') === 'POST') {
                        ${'$'}author = trim(${'$'}_POST['author'] ?? '');
                        ${'$'}message = trim(${'$'}_POST['message'] ?? '');
                        if (${'$'}author !== '' && ${'$'}message !== '') {
                            ${'$'}stmt = ${'$'}db->prepare('INSERT INTO entries (author, message) VALUES (:a, :m)');
                            ${'$'}stmt->execute([':a' => ${'$'}author, ':m' => ${'$'}message]);
                        }
                    }

                    ${'$'}rows = ${'$'}db->query('SELECT id, author, message, created_at FROM entries ORDER BY id DESC')->fetchAll(PDO::FETCH_ASSOC);
                    ?>
                    <!DOCTYPE html>
                    <html lang="en">
                    <head><meta charset="UTF-8"><title>OpenHost SQLite Guestbook</title></head>
                    <body style="font-family:system-ui;max-width:640px;margin:32px auto;padding:0 16px;">
                      <h1>SQLite Guestbook</h1>
                      <form method="post">
                        <p><input name="author" placeholder="Your name" required style="width:100%;padding:8px;"></p>
                        <p><textarea name="message" placeholder="Write a message..." required style="width:100%;padding:8px;"></textarea></p>
                        <button type="submit">Post Entry</button>
                      </form>
                      <hr>
                      <?php foreach (${'$'}rows as ${'$'}r): ?>
                        <article style="margin:12px 0;padding:12px;border:1px solid #cbd5e1;border-radius:8px;">
                          <strong><?= htmlspecialchars(${'$'}r['author'], ENT_QUOTES, 'UTF-8') ?></strong>
                          <small> · <?= htmlspecialchars(${'$'}r['created_at'], ENT_QUOTES, 'UTF-8') ?></small>
                          <p><?= nl2br(htmlspecialchars(${'$'}r['message'], ENT_QUOTES, 'UTF-8')) ?></p>
                        </article>
                      <?php endforeach; ?>
                    </body>
                    </html>
                    """.trimIndent()
                )
                index
            }
        }
    }
}
