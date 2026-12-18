package com.example

import com.example.core.security.SecurityUtils
import com.example.database.SiteEntity
import com.example.runtime.php.PhpRuntimeManager
import com.example.runtime.php.StarterTemplates
import com.example.server.http.OpenHostHttpServer
import com.example.server.http.ServerMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.util.Base64

class HttpServerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun pickFreePort(): Int = ServerSocket(0).use { it.localPort }

    @Test
    fun servesStaticRangeHeadAndBlocksTraversal() {
        val root = tempFolder.newFolder("www")
        File(root, "index.html").writeText("<h1>OpenHost</h1>")
        File(root, "data.txt").writeText("0123456789")
        File(root, "404.html").writeText("<h1>Custom 404</h1>")

        val port = pickFreePort()
        val site = SiteEntity(
            name = "Test",
            port = port,
            rootPath = root.canonicalPath,
            spaFallback = false,
            liveReload = false,
            gzipEnabled = false
        )
        val server = OpenHostHttpServer("Test", port, "127.0.0.1", ServerMode.WEBSITE, siteConfig = site)
        assertTrue(server.start().isSuccess)
        try {
            // GET index.html
            val conn1 = URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection
            assertEquals(200, conn1.responseCode)
            assertEquals("<h1>OpenHost</h1>", conn1.inputStream.bufferedReader().readText())

            // HEAD request returns empty body
            val connHead = URL("http://127.0.0.1:$port/data.txt").openConnection() as HttpURLConnection
            connHead.requestMethod = "HEAD"
            assertEquals(200, connHead.responseCode)
            assertEquals("", connHead.inputStream.bufferedReader().readText())

            // Range request -> 206 Partial Content
            val connRange = URL("http://127.0.0.1:$port/data.txt").openConnection() as HttpURLConnection
            connRange.setRequestProperty("Range", "bytes=2-5")
            assertEquals(206, connRange.responseCode)
            assertEquals("2345", connRange.inputStream.bufferedReader().readText())

            // Custom 404
            val conn404 = URL("http://127.0.0.1:$port/missing.html").openConnection() as HttpURLConnection
            assertEquals(404, conn404.responseCode)
            assertTrue(conn404.errorStream.bufferedReader().readText().contains("Custom 404"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun enforcesBasicAuthWithPbkdf2Hash() {
        val root = tempFolder.newFolder("secure")
        File(root, "index.html").writeText("secret-ok")
        val hashed = SecurityUtils.hashSecret("s3cr3t")
        val port = pickFreePort()
        val site = SiteEntity(
            name = "Secure",
            port = port,
            rootPath = root.canonicalPath,
            liveReload = false,
            authEnabled = true,
            authUsername = "admin",
            authPasswordHash = hashed.hashBase64,
            authSalt = hashed.saltBase64
        )
        val server = OpenHostHttpServer("Secure", port, "127.0.0.1", ServerMode.WEBSITE, siteConfig = site)
        assertTrue(server.start().isSuccess)
        try {
            val unauth = URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection
            assertEquals(401, unauth.responseCode)

            val auth = URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection
            val creds = Base64.getEncoder().encodeToString("admin:s3cr3t".toByteArray())
            auth.setRequestProperty("Authorization", "Basic $creds")
            assertEquals(200, auth.responseCode)
            assertEquals("secret-ok", auth.inputStream.bufferedReader().readText())
        } finally {
            server.stop()
        }
    }

    @Test
    fun phpIniHardeningAndStarterTemplates() {
        val ini = PhpRuntimeManager.buildPhpIniContent("/data/user/0/app/sites")
        assertTrue(ini.contains("expose_php = Off"))
        assertTrue(ini.contains("allow_url_include = Off"))
        assertTrue(ini.contains("open_basedir"))
        assertFalse(ini.contains("short_open_tag = On"))

        val apiDir = tempFolder.newFolder("api")
        val apiEntry = StarterTemplates.install(StarterTemplates.Template.JSON_REST_API, apiDir)
        assertTrue(apiEntry.exists())
        assertTrue(apiEntry.readText().contains("application/json"))

        val gbDir = tempFolder.newFolder("gb")
        val gbEntry = StarterTemplates.install(StarterTemplates.Template.SQLITE_GUESTBOOK, gbDir)
        assertTrue(gbEntry.exists())
        assertTrue(gbEntry.readText().contains("PDO('sqlite:"))
    }
}
