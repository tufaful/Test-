package com.example

import com.example.core.security.SecurityUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class SecurityUtilsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun pbkdf2HashAndVerifyWork() {
        val hashed = SecurityUtils.hashSecret("4829")
        assertTrue(SecurityUtils.verifySecret("4829", hashed.hashBase64, hashed.saltBase64))
        assertFalse(SecurityUtils.verifySecret("9999", hashed.hashBase64, hashed.saltBase64))
        assertFalse(SecurityUtils.verifySecret("4829", "", hashed.saltBase64))
    }

    @Test
    fun resolveSafePathBlocksTraversal() {
        val root = tempFolder.newFolder("site")
        val inside = File(root, "index.html").apply { writeText("ok") }
        assertEquals(inside.canonicalPath, SecurityUtils.resolveSafePath(root, "/index.html")?.canonicalPath)
        assertNull(SecurityUtils.resolveSafePath(root, "/../../etc/passwd"))
        assertNull(SecurityUtils.resolveSafePath(root, "/%2e%2e/%2e%2e/secret"))
        assertNull(SecurityUtils.resolveSafePath(root, "/index.html\u0000.txt"))
    }

    @Test
    fun sanitizeFilenameStripsSeparators() {
        assertEquals("report.pdf", SecurityUtils.sanitizeFilename("../../evil/report.pdf"))
        assertEquals("a_b.txt", SecurityUtils.sanitizeFilename("a*b.txt"))
    }

    @Test
    fun redactionMasksHeadersAndBodySecrets() {
        val headers = mapOf(
            "Host" to "127.0.0.1:8080",
            "Authorization" to "Basic secret123",
            "Cookie" to "oh_transfer=abc"
        )
        val redacted = SecurityUtils.redactHeaders(headers)
        assertEquals("127.0.0.1:8080", redacted["Host"])
        assertEquals("[REDACTED]", redacted["Authorization"])
        assertEquals("[REDACTED]", redacted["Cookie"])

        val body = """{"user":"dev","password":"mySecretValue","pin":"1234"}"""
        val masked = SecurityUtils.redactBody(body)
        assertFalse(masked.contains("mySecretValue"))
        assertFalse(masked.contains("1234"))
        assertTrue(masked.contains("[REDACTED]"))
    }

    @Test
    fun parseBasicAuthDecodesValidHeader() {
        val token = Base64.getEncoder().encodeToString("admin:hunter2".toByteArray())
        val pair = SecurityUtils.parseBasicAuthHeader("Basic $token")
        assertNotNull(pair)
        assertEquals("admin", pair?.first)
        assertEquals("hunter2", pair?.second)
    }
}
