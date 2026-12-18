package com.example.database

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.net.ssl.SSLSocketFactory

/**
 * First-party pure-Kotlin MySQL / MariaDB Protocol v10 TCP CLIENT.
 * Note: Client-only — never starts a MySQL/MariaDB server on Android.
 * GPL-3.0-or-later with zero external JDBC dependencies.
 */
class MysqlClient {

    data class ConnectionConfig(
        val host: String,
        val port: Int = 3306,
        val database: String = "",
        val username: String,
        val password: String,
        val useTls: Boolean = false,
        val timeoutMs: Int = 8_000
    )

    data class TestResult(
        val success: Boolean,
        val serverVersion: String = "",
        val message: String,
        val latencyMs: Long
    )

    suspend fun testConnection(config: ConnectionConfig): TestResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            openAndAuthenticate(config).use { session ->
                val elapsed = System.currentTimeMillis() - start
                TestResult(
                    success = true,
                    serverVersion = session.serverVersion,
                    message = "Connected to ${session.serverVersion}",
                    latencyMs = elapsed
                )
            }
        } catch (e: Exception) {
            TestResult(
                success = false,
                message = e.message ?: "Connection failed",
                latencyMs = System.currentTimeMillis() - start
            )
        }
    }

    suspend fun executeQuery(config: ConnectionConfig, sql: String): SqlQueryResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        if (sql.isBlank()) {
            return@withContext SqlQueryResult(emptyList(), emptyList(), "Enter a SQL query.", 0, isError = true)
        }
        try {
            openAndAuthenticate(config).use { session ->
                session.sendQuery(sql.trim(), start)
            }
        } catch (e: Exception) {
            SqlQueryResult(
                emptyList(),
                emptyList(),
                e.message ?: "MySQL/MariaDB error",
                System.currentTimeMillis() - start,
                isError = true
            )
        }
    }

    private fun openAndAuthenticate(config: ConnectionConfig): MysqlSession {
        val rawSocket = Socket()
        rawSocket.connect(InetSocketAddress(config.host.trim(), config.port), config.timeoutMs)
        rawSocket.soTimeout = config.timeoutMs
        var socket: Socket = rawSocket
        var input: InputStream = BufferedInputStream(socket.getInputStream())
        var output: OutputStream = BufferedOutputStream(socket.getOutputStream())

        val handshake = readPacket(input)
        if (handshake.payload.isEmpty() || (handshake.payload[0].toInt() and 0xFF) == 0xFF) {
            socket.close()
            throw IllegalStateException(parseErrMessage(handshake.payload))
        }
        val hs = parseHandshakeV10(handshake.payload)

        var clientFlags = CLIENT_LONG_PASSWORD or
            CLIENT_LONG_FLAG or
            CLIENT_PROTOCOL_41 or
            CLIENT_TRANSACTIONS or
            CLIENT_SECURE_CONNECTION or
            CLIENT_PLUGIN_AUTH
        if (config.database.isNotBlank()) clientFlags = clientFlags or CLIENT_CONNECT_WITH_DB

        if (config.useTls) {
            if ((hs.capabilityFlags and CLIENT_SSL) == 0) {
                socket.close()
                throw IllegalStateException("Server does not advertise TLS support.")
            }
            clientFlags = clientFlags or CLIENT_SSL
            val sslReq = ByteArrayOutputStream().apply {
                writeLeInt32(clientFlags)
                writeLeInt32(MAX_PACKET_SIZE)
                write(UTF8_MB4_COLLATION)
                write(ByteArray(23))
            }.toByteArray()
            writePacket(output, 1, sslReq)
            val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
            socket = sslFactory.createSocket(rawSocket, config.host.trim(), config.port, true)
            input = BufferedInputStream(socket.getInputStream())
            output = BufferedOutputStream(socket.getOutputStream())
        }

        val authPlugin = hs.authPluginName.ifBlank { "mysql_native_password" }
        val authResponse = if (config.password.isEmpty()) {
            ByteArray(0)
        } else {
            when (authPlugin) {
                "mysql_native_password" -> scrambleNativePassword(config.password, hs.authData)
                "caching_sha2_password" -> scrambleCachingSha2(config.password, hs.authData)
                else -> scrambleNativePassword(config.password, hs.authData)
            }
        }

        val resp = ByteArrayOutputStream().apply {
            writeLeInt32(clientFlags)
            writeLeInt32(MAX_PACKET_SIZE)
            write(UTF8_MB4_COLLATION)
            write(ByteArray(23))
            write(config.username.toByteArray(StandardCharsets.UTF_8))
            write(0)
            write(authResponse.size and 0xFF)
            write(authResponse)
            if (config.database.isNotBlank()) {
                write(config.database.toByteArray(StandardCharsets.UTF_8))
                write(0)
            }
            write(authPlugin.toByteArray(StandardCharsets.UTF_8))
            write(0)
        }.toByteArray()

        val seqAfterSsl = if (config.useTls) 2 else 1
        writePacket(output, seqAfterSsl, resp)

        var reply = readPacket(input)
        var first = reply.payload.firstOrNull()?.toInt()?.and(0xFF) ?: 0xFF
        // Handle AuthSwitchRequest (0xFE) common on MariaDB & MySQL 8+ servers
        if (first == 0xFE && reply.payload.size > 1) {
            val switchPluginEnd = reply.payload.indexOfZero(1)
            val switchPlugin = String(reply.payload, 1, switchPluginEnd - 1, StandardCharsets.UTF_8)
            val nonceStart = (switchPluginEnd + 1).coerceAtMost(reply.payload.size)
            val rawNonce = reply.payload.copyOfRange(nonceStart, reply.payload.size)
            val switchNonce = if (rawNonce.isNotEmpty() && rawNonce.last() == 0.toByte()) {
                rawNonce.copyOf(rawNonce.size - 1)
            } else rawNonce
            val switchResp = when {
                config.password.isEmpty() -> ByteArray(0)
                switchPlugin == "mysql_native_password" -> scrambleNativePassword(config.password, switchNonce)
                switchPlugin == "caching_sha2_password" -> scrambleCachingSha2(config.password, switchNonce)
                else -> {
                    socket.close()
                    throw IllegalStateException("Unsupported auth plugin requested by server: $switchPlugin")
                }
            }
            writePacket(output, reply.sequence + 1, switchResp)
            reply = readPacket(input)
            first = reply.payload.firstOrNull()?.toInt()?.and(0xFF) ?: 0xFF
        }
        if (first == 0x01 && reply.payload.size >= 2) {
            val status = reply.payload[1].toInt() and 0xFF
            if (status == 0x03) {
                // Fast auth OK — read trailing OK packet
                reply = readPacket(input)
            } else if (status == 0x04) {
                // Full auth required (caching_sha2_password over TLS supports cleartext)
                if (!config.useTls) {
                    socket.close()
                    throw IllegalStateException("Server requires TLS for caching_sha2_password full auth. Enable TLS or use mysql_native_password.")
                }
                val pwBytes = config.password.toByteArray(StandardCharsets.UTF_8) + byteArrayOf(0)
                writePacket(output, reply.sequence + 1, pwBytes)
                reply = readPacket(input)
            }
        }
        val statusByte = reply.payload.firstOrNull()?.toInt()?.and(0xFF) ?: 0xFF
        if (statusByte == 0xFF) {
            socket.close()
            throw IllegalStateException(parseErrMessage(reply.payload))
        }
        return MysqlSession(socket, input, output, hs.serverVersion)
    }

    private class MysqlSession(
        private val socket: Socket,
        private val input: InputStream,
        private val output: OutputStream,
        val serverVersion: String
    ) : AutoCloseable {

        fun sendQuery(sql: String, startMs: Long): SqlQueryResult {
            val queryBytes = sql.toByteArray(StandardCharsets.UTF_8)
            val payload = ByteArray(1 + queryBytes.size)
            payload[0] = 0x03 // COM_QUERY
            System.arraycopy(queryBytes, 0, payload, 1, queryBytes.size)
            writePacket(output, 0, payload)

            val first = readPacket(input)
            val header = first.payload.firstOrNull()?.toInt()?.and(0xFF) ?: 0xFF
            return when (header) {
                0xFF -> SqlQueryResult(emptyList(), emptyList(), parseErrMessage(first.payload), System.currentTimeMillis() - startMs, isError = true)
                0x00 -> {
                    val affected = readLenEncInt(first.payload, 1).first
                    SqlQueryResult(emptyList(), emptyList(), "Query OK ($affected row(s) affected)", System.currentTimeMillis() - startMs)
                }
                else -> {
                    val colCount = readLenEncInt(first.payload, 0).first.toInt()
                    val columns = mutableListOf<String>()
                    repeat(colCount) {
                        val colPkt = readPacket(input)
                        columns.add(parseColumnName(colPkt.payload))
                    }
                    // EOF packet separating columns and rows
                    readPacket(input)
                    val rows = mutableListOf<List<String>>()
                    while (true) {
                        val rowPkt = readPacket(input)
                        val b0 = rowPkt.payload.firstOrNull()?.toInt()?.and(0xFF) ?: 0xFE
                        if (b0 == 0xFE && rowPkt.payload.size < 9) break
                        if (b0 == 0xFF) {
                            return SqlQueryResult(columns, rows, parseErrMessage(rowPkt.payload), System.currentTimeMillis() - startMs, isError = true)
                        }
                        rows.add(parseRow(rowPkt.payload, colCount))
                    }
                    SqlQueryResult(columns, rows, "${rows.size} row(s) returned", System.currentTimeMillis() - startMs)
                }
            }
        }

        override fun close() {
            runCatching {
                writePacket(output, 0, byteArrayOf(0x01)) // COM_QUIT
            }
            runCatching { socket.close() }
        }
    }

    private data class Packet(val sequence: Int, val payload: ByteArray)
    private data class HandshakeInfo(
        val serverVersion: String,
        val capabilityFlags: Int,
        val authData: ByteArray,
        val authPluginName: String
    )

    companion object {
        private const val CLIENT_LONG_PASSWORD = 0x00000001
        private const val CLIENT_LONG_FLAG = 0x00000004
        private const val CLIENT_CONNECT_WITH_DB = 0x00000008
        private const val CLIENT_PROTOCOL_41 = 0x00000200
        private const val CLIENT_SSL = 0x00000800
        private const val CLIENT_TRANSACTIONS = 0x00002000
        private const val CLIENT_SECURE_CONNECTION = 0x00008000
        private const val CLIENT_PLUGIN_AUTH = 0x00080000
        private const val MAX_PACKET_SIZE = 16 * 1024 * 1024
        private const val UTF8_MB4_COLLATION = 45

        private fun readFully(input: InputStream, buf: ByteArray, offset: Int = 0, len: Int = buf.size) {
            var pos = offset
            val end = offset + len
            while (pos < end) {
                val n = input.read(buf, pos, end - pos)
                if (n < 0) throw EOFException("Unexpected end of stream from MySQL/MariaDB server.")
                pos += n
            }
        }

        private fun readPacket(input: InputStream): Packet {
            val header = ByteArray(4)
            readFully(input, header)
            val length = (header[0].toInt() and 0xFF) or
                ((header[1].toInt() and 0xFF) shl 8) or
                ((header[2].toInt() and 0xFF) shl 16)
            if (length > MAX_PACKET_SIZE) {
                throw IllegalStateException("MySQL packet exceeds ${MAX_PACKET_SIZE / (1024 * 1024)} MB safety limit.")
            }
            val seq = header[3].toInt() and 0xFF
            val payload = ByteArray(length)
            readFully(input, payload)
            return Packet(seq, payload)
        }

        private fun writePacket(output: OutputStream, sequence: Int, payload: ByteArray) {
            val len = payload.size
            output.write(len and 0xFF)
            output.write((len shr 8) and 0xFF)
            output.write((len shr 16) and 0xFF)
            output.write(sequence and 0xFF)
            output.write(payload)
            output.flush()
        }

        private fun ByteArrayOutputStream.writeLeInt32(v: Int) {
            write(v and 0xFF)
            write((v shr 8) and 0xFF)
            write((v shr 16) and 0xFF)
            write((v shr 24) and 0xFF)
        }

        private fun parseHandshakeV10(data: ByteArray): HandshakeInfo {
            var idx = 1 // skip protocol version (10)
            val verEnd = data.indexOfZero(idx)
            val version = String(data, idx, verEnd - idx, StandardCharsets.UTF_8)
            idx = verEnd + 1 + 4 // skip null + connection id
            val auth1 = data.copyOfRange(idx, idx + 8)
            idx += 8 + 1 // skip filler
            val capLow = (data[idx].toInt() and 0xFF) or ((data[idx + 1].toInt() and 0xFF) shl 8)
            idx += 2
            var capHigh = 0
            var authLen = 0
            val authBuf = ByteArrayOutputStream()
            authBuf.write(auth1)
            if (idx < data.size) {
                idx += 1 // charset
                idx += 2 // status flags
                capHigh = (data[idx].toInt() and 0xFF) or ((data[idx + 1].toInt() and 0xFF) shl 8)
                idx += 2
                authLen = data[idx].toInt() and 0xFF
                idx += 1 + 10 // authLen + reserved
                val part2Len = maxOf(13, authLen - 8)
                if (idx + part2Len <= data.size) {
                    val part2 = data.copyOfRange(idx, idx + part2Len)
                    val trimmedLen = if (part2.isNotEmpty() && part2.last() == 0.toByte()) part2.size - 1 else part2.size
                    authBuf.write(part2, 0, trimmedLen)
                    idx += part2Len
                }
            }
            val pluginName = if (idx < data.size) {
                val pEnd = data.indexOfZero(idx)
                String(data, idx, pEnd - idx, StandardCharsets.UTF_8)
            } else ""
            return HandshakeInfo(version, capLow or (capHigh shl 16), authBuf.toByteArray(), pluginName)
        }

        private fun ByteArray.indexOfZero(start: Int): Int {
            for (i in start until size) if (this[i] == 0.toByte()) return i
            return size
        }

        private fun scrambleNativePassword(password: String, nonce: ByteArray): ByteArray {
            val sha1 = MessageDigest.getInstance("SHA-1")
            val stage1 = sha1.digest(password.toByteArray(StandardCharsets.UTF_8))
            val stage2 = sha1.digest(stage1)
            sha1.reset()
            sha1.update(nonce.take(20).toByteArray())
            sha1.update(stage2)
            val stage3 = sha1.digest()
            return ByteArray(stage1.size) { i -> (stage1[i].toInt() xor stage3[i].toInt()).toByte() }
        }

        private fun scrambleCachingSha2(password: String, nonce: ByteArray): ByteArray {
            val sha256 = MessageDigest.getInstance("SHA-256")
            val stage1 = sha256.digest(password.toByteArray(StandardCharsets.UTF_8))
            val stage2 = sha256.digest(stage1)
            sha256.reset()
            sha256.update(stage2)
            sha256.update(nonce.take(20).toByteArray())
            val stage3 = sha256.digest()
            return ByteArray(stage1.size) { i -> (stage1[i].toInt() xor stage3[i].toInt()).toByte() }
        }

        private fun readLenEncInt(data: ByteArray, offset: Int): Pair<Long, Int> {
            if (offset >= data.size) return 0L to data.size
            val first = data[offset].toInt() and 0xFF
            return when {
                first < 251 -> first.toLong() to (offset + 1)
                first == 0xFC && offset + 2 < data.size -> {
                    val v = (data[offset + 1].toInt() and 0xFF) or ((data[offset + 2].toInt() and 0xFF) shl 8)
                    v.toLong() to (offset + 3)
                }
                first == 0xFD && offset + 3 < data.size -> {
                    val v = (data[offset + 1].toInt() and 0xFF) or
                        ((data[offset + 2].toInt() and 0xFF) shl 8) or
                        ((data[offset + 3].toInt() and 0xFF) shl 16)
                    v.toLong() to (offset + 4)
                }
                offset + 8 < data.size -> {
                    var v = 0L
                    for (i in 0..7) v = v or ((data[offset + 1 + i].toLong() and 0xFF) shl (8 * i))
                    v to (offset + 9)
                }
                else -> 0L to data.size
            }
        }

        private fun readLenEncString(data: ByteArray, offset: Int): Pair<String?, Int> {
            if (offset >= data.size) return "" to offset
            if ((data[offset].toInt() and 0xFF) == 0xFB) return null to (offset + 1)
            val (len, next) = readLenEncInt(data, offset)
            val end = (next + len.toInt()).coerceAtMost(data.size)
            return String(data, next, end - next, StandardCharsets.UTF_8) to end
        }

        private fun parseColumnName(payload: ByteArray): String {
            var idx = 0
            // catalog, schema, table, org_table, name
            repeat(4) { idx = readLenEncString(payload, idx).second }
            return readLenEncString(payload, idx).first ?: "column"
        }

        private fun parseRow(payload: ByteArray, colCount: Int): List<String> {
            var idx = 0
            return List(colCount) {
                val (v, next) = readLenEncString(payload, idx)
                idx = next
                v ?: "NULL"
            }
        }

        private fun parseErrMessage(payload: ByteArray): String {
            if (payload.size < 3) return "Unknown server error"
            val code = (payload[1].toInt() and 0xFF) or ((payload[2].toInt() and 0xFF) shl 8)
            var msgOffset = 3
            if (msgOffset < payload.size && payload[msgOffset] == '#'.code.toByte()) {
                msgOffset += 6 // SQL state marker + 5-byte state
            }
            val msg = if (msgOffset < payload.size) {
                String(payload, msgOffset, payload.size - msgOffset, StandardCharsets.UTF_8)
            } else "Error $code"
            return "[$code] $msg"
        }
    }
}
