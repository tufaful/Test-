package com.example.core.security

import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Core security primitives for OpenHost:
 * - PBKDF2-HMAC-SHA256 salted password/PIN hashing with constant-time verify
 * - Canonical path confinement preventing directory traversal
 * - Safe upload filename sanitization
 * - Sensitive HTTP header & payload redaction
 */
object SecurityUtils {

    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16

    private val SENSITIVE_HEADERS = setOf(
        "authorization",
        "proxy-authorization",
        "cookie",
        "set-cookie",
        "x-api-key",
        "x-auth-token",
        "x-secret",
        "x-access-token"
    )

    private val SENSITIVE_BODY_REGEX = Regex(
        """("(?:password|pass|pin|secret|token|api_?key|authorization|access_token)"\s*:\s*")([^"]*)(")""",
        RegexOption.IGNORE_CASE
    )

    private val BEARER_TOKEN_REGEX = Regex(
        """(\b(?:Bearer|Basic)\s+)([A-Za-z0-9\-._~+/=]{6,})""",
        RegexOption.IGNORE_CASE
    )

    private val FORM_SECRET_REGEX = Regex(
        """((?:^|&)(?:password|pass|pin|secret|token|api_?key|auth|access_token|key)=)([^&]*)""",
        RegexOption.IGNORE_CASE
    )

    data class HashedSecret(val hashBase64: String, val saltBase64: String)

    fun hashSecret(plain: String): HashedSecret {
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)
        val hash = deriveKey(plain.toCharArray(), salt)
        val encoder = Base64.getEncoder()
        return HashedSecret(
            hashBase64 = encoder.encodeToString(hash),
            saltBase64 = encoder.encodeToString(salt)
        )
    }

    fun verifySecret(plain: String, expectedHashBase64: String?, saltBase64: String?): Boolean {
        if (expectedHashBase64.isNullOrBlank() || saltBase64.isNullOrBlank()) return false
        return try {
            val decoder = Base64.getDecoder()
            val salt = decoder.decode(saltBase64)
            val expected = decoder.decode(expectedHashBase64)
            val actual = deriveKey(plain.toCharArray(), salt)
            MessageDigest.isEqual(actual, expected)
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun deriveKey(chars: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(chars, salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
        return factory.generateSecret(spec).encoded
    }

    /**
     * Resolves an untrusted request path strictly within [rootDir].
     * Returns null if null bytes, traversal attempts, or symlink escapes occur.
     */
    fun resolveSafePath(rootDir: File, rawRequestPath: String): File? {
        if (rawRequestPath.contains('\u0000')) return null
        val decoded = try {
            URLDecoder.decode(rawRequestPath.substringBefore('?').substringBefore('#'), StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            return null
        }
        if (decoded.contains('\u0000') || decoded.contains('\\')) return null
        val relative = decoded.trimStart('/')
        val rootCanonical = try {
            rootDir.canonicalFile
        } catch (_: Exception) {
            return null
        }
        val candidate = File(rootCanonical, relative)
        val candidateCanonical = try {
            candidate.canonicalFile
        } catch (_: Exception) {
            return null
        }
        val rootPrefix = if (rootCanonical.path.endsWith(File.separator)) {
            rootCanonical.path
        } else {
            rootCanonical.path + File.separator
        }
        return if (candidateCanonical.path == rootCanonical.path || candidateCanonical.path.startsWith(rootPrefix)) {
            candidateCanonical
        } else {
            null
        }
    }

    fun sanitizeFilename(rawName: String): String {
        val base = rawName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\u0000-\\u001F<>:\"|?*]+"), "_")
            .trim()
            .trim('.')
        val safe = if (base.isEmpty()) "upload_${System.currentTimeMillis()}" else base
        return if (safe.length > 120) {
            val ext = safe.substringAfterLast('.', "")
            if (ext.isNotEmpty() && ext.length <= 12) {
                safe.take(120 - ext.length - 1) + "." + ext
            } else {
                safe.take(120)
            }
        } else {
            safe
        }
    }

    fun redactHeaders(headers: Map<String, String>): Map<String, String> =
        headers.mapValues { (key, value) ->
            if (key.lowercase() in SENSITIVE_HEADERS) "[REDACTED]" else value
        }

    fun redactQueryString(query: String): String {
        if (query.isBlank()) return ""
        return FORM_SECRET_REGEX.replace(query) { match ->
            "${match.groupValues[1]}[REDACTED]"
        }
    }

    fun redactBody(body: String, maxLength: Int = 16_384): String {
        val truncated = if (body.length > maxLength) {
            body.take(maxLength) + "\n… [truncated]"
        } else {
            body
        }
        val jsonRedacted = SENSITIVE_BODY_REGEX.replace(truncated) { match ->
            "${match.groupValues[1]}[REDACTED]${match.groupValues[3]}"
        }
        val formRedacted = FORM_SECRET_REGEX.replace(jsonRedacted) { match ->
            "${match.groupValues[1]}[REDACTED]"
        }
        return BEARER_TOKEN_REGEX.replace(formRedacted) { match ->
            "${match.groupValues[1]}[REDACTED]"
        }
    }

    fun parseBasicAuthHeader(headerValue: String?): Pair<String, String>? {
        if (headerValue.isNullOrBlank() || !headerValue.startsWith("Basic ", ignoreCase = true)) {
            return null
        }
        return try {
            val encoded = headerValue.substring(6).trim()
            val decoded = String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8)
            val idx = decoded.indexOf(':')
            if (idx <= 0) return null
            decoded.substring(0, idx) to decoded.substring(idx + 1)
        } catch (_: Exception) {
            null
        }
    }

    fun generateSessionToken(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
