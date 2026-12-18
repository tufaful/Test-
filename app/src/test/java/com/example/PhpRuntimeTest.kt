package com.example

import com.example.database.SiteEntity
import com.example.runtime.php.PhpCgiResponseParser
import com.example.runtime.php.PhpRuntimeManager
import com.example.runtime.php.PhpRuntimeStatus
import com.example.server.http.OpenHostHttpServer
import com.example.server.http.ServerMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
class PhpRuntimeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun detectRuntimeReportsNotBundledHonestly() {
        val ctx = RuntimeEnvironment.getApplication()
        val rtDir = tempFolder.newFolder("rt")
        val manager = PhpRuntimeManager(ctx, rtDir)
        val status = manager.detectRuntime(forceRefresh = true)
        assertTrue(status is PhpRuntimeStatus.NotBundled)
        val notBundled = status as PhpRuntimeStatus.NotBundled
        assertTrue(notBundled.requiredExtensions.contains("sqlite3"))
        assertTrue(notBundled.requiredExtensions.contains("pdo_sqlite"))
        assertTrue(notBundled.requiredExtensions.contains("mbstring"))
    }

    @Test
    fun executeInlineReturnsUnavailableWithoutFakingOutput() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        val rtDir = tempFolder.newFolder("rt2")
        val workDir = tempFolder.newFolder("site")
        val manager = PhpRuntimeManager(ctx, rtDir)
        val res = manager.executeInlineCode("<?php echo 'hello';", workDir)
        assertFalse(res.runtimeAvailable)
        assertEquals(127, res.exitCode)
        assertEquals("", res.stdout)
        assertTrue(res.stderr.contains("build_php_android.sh"))
        assertEquals(0, manager.activeProcessCount())
    }

    @Test
    fun writeHardenedPhpIniSupportsMultipleBaseDirsAndCgiMode() {
        val ctx = RuntimeEnvironment.getApplication()
        val rtDir = tempFolder.newFolder("rt3")
        val siteDir = tempFolder.newFolder("siteDir")
        val cacheDir = tempFolder.newFolder("cacheDir")
        val manager = PhpRuntimeManager(ctx, rtDir)

        val iniFile = manager.writeHardenedPhpIni(listOf(siteDir, cacheDir), cgiMode = true)
        val content = iniFile.readText()
        assertTrue(content.contains("open_basedir"))
        assertTrue(content.contains(siteDir.canonicalPath))
        assertTrue(content.contains(cacheDir.canonicalPath))
        assertTrue(content.contains("cgi.force_redirect = 1"))
        assertTrue(content.contains("cgi.fix_pathinfo = 0"))
        assertTrue(content.contains("expose_php = Off"))
        assertTrue(content.contains("allow_url_include = Off"))
    }

    @Test
    fun cgiResponseParserExtractsStatusMultipleCookiesAndBody() {
        val raw = (
            "Status: 201 Created\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Set-Cookie: a=1; HttpOnly\r\n" +
                "Set-Cookie: b=2; SameSite=Strict\r\n" +
                "Content-Length: 999\r\n" +
                "\r\n" +
                """{"ok":true}"""
            ).toByteArray(StandardCharsets.UTF_8)

        val parsed = PhpCgiResponseParser.parse(raw)
        assertEquals(201, parsed.statusCode)
        assertEquals("Created", parsed.statusReason)
        assertEquals("""{"ok":true}""", String(parsed.bodyBytes, StandardCharsets.UTF_8))
        assertEquals(2, parsed.headers.count { it.first.equals("Set-Cookie", true) })
        // Content-Length from CGI is stripped so HTTP server emits exact byte length
        assertTrue(parsed.headers.none { it.first.equals("Content-Length", true) })
    }

    @Test
    fun httpServerReturns503ForPhpWhenRuntimeMissing() {
        val ctx = RuntimeEnvironment.getApplication()
        val rtDir = tempFolder.newFolder("rt4")
        val www = tempFolder.newFolder("www")
        File(www, "index.php").writeText("<?php echo 'real';")

        val port = ServerSocket(0).use { it.localPort }
        val site = SiteEntity(
            name = "PhpSite",
            port = port,
            rootPath = www.canonicalPath,
            liveReload = false
        )
        val manager = PhpRuntimeManager(ctx, rtDir)
        val server = OpenHostHttpServer("PhpSite", port, "127.0.0.1", ServerMode.WEBSITE, siteConfig = site, phpRuntime = manager)
        assertTrue(server.start().isSuccess)
        try {
            val conn = URL("http://127.0.0.1:$port/index.php").openConnection() as HttpURLConnection
            assertEquals(503, conn.responseCode)
            val body = conn.errorStream.bufferedReader().readText()
            assertTrue(body.contains("not bundled"))
        } finally {
            server.stop()
            manager.shutdownAll()
        }
    }
}
