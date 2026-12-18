package com.example.database

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.example.core.security.SecurityUtils
import java.io.File

data class SqlQueryResult(
    val columns: List<String>,
    val rows: List<List<String>>,
    val message: String,
    val elapsedMs: Long,
    val isError: Boolean = false
)

data class TableColumnInfo(
    val name: String,
    val type: String,
    val notNull: Boolean,
    val primaryKey: Boolean
)

/**
 * Genuine on-device SQLite management engine built on Android's native SQLiteDatabase.
 * Supports database creation, listing, table browsing, row CRUD, SQL console, SQL dump export, and import.
 */
class SqliteManager(private val databasesDir: File) {

    init {
        databasesDir.mkdirs()
    }

    fun listDatabases(): List<File> =
        databasesDir.listFiles { f ->
            f.isFile && (f.name.endsWith(".sqlite", true) || f.name.endsWith(".db", true) || f.name.endsWith(".sqlite3", true))
        }?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun createDatabase(rawName: String): Result<File> = runCatching {
        val clean = SecurityUtils.sanitizeFilename(rawName.trim())
        val finalName = if (clean.endsWith(".sqlite", true) || clean.endsWith(".db", true)) clean else "$clean.sqlite"
        val file = File(databasesDir, finalName)
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("PRAGMA user_version = 1;")
        }
        file
    }

    fun deleteDatabase(dbFile: File): Result<Boolean> = runCatching {
        val canonicalRoot = databasesDir.canonicalFile
        val canonicalTarget = dbFile.canonicalFile
        if (canonicalTarget.parentFile?.canonicalPath != canonicalRoot.path) {
            throw SecurityException("Refusing to delete database outside workspace directory.")
        }
        listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
            val f = File("${canonicalTarget.path}$suffix")
            if (f.exists()) f.delete()
        }
        !canonicalTarget.exists()
    }

    fun seedSampleGuestbook(file: File) {
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS guestbook (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    author TEXT NOT NULL,
                    message TEXT NOT NULL,
                    created_at TEXT DEFAULT CURRENT_TIMESTAMP
                );
                """.trimIndent()
            )
            val cursor = db.rawQuery("SELECT COUNT(*) FROM guestbook", null)
            val count = cursor.use { if (it.moveToFirst()) it.getInt(0) else 0 }
            if (count == 0) {
                val cv = ContentValues().apply {
                    put("author", "OpenHost")
                    put("message", "Welcome to your on-device SQLite database!")
                }
                db.insert("guestbook", null, cv)
            }
        }
    }

    fun listTables(dbFile: File): List<String> = runCatching {
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name != 'android_metadata' ORDER BY name",
                null
            ).use { cursor ->
                val list = mutableListOf<String>()
                while (cursor.moveToNext()) list.add(cursor.getString(0))
                list
            }
        }
    }.getOrDefault(emptyList())

    fun getTableSchema(dbFile: File, table: String): List<TableColumnInfo> = runCatching {
        val safeTable = table.replace("\"", "\"\"")
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("PRAGMA table_info(\"$safeTable\")", null).use { c ->
                val cols = mutableListOf<TableColumnInfo>()
                while (c.moveToNext()) {
                    cols.add(
                        TableColumnInfo(
                            name = c.getString(1) ?: "",
                            type = c.getString(2) ?: "TEXT",
                            notNull = c.getInt(3) != 0,
                            primaryKey = c.getInt(5) != 0
                        )
                    )
                }
                cols
            }
        }
    }.getOrDefault(emptyList())

    fun countTableRows(dbFile: File, table: String): Long = runCatching {
        val safeTable = table.replace("\"", "\"\"")
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM \"$safeTable\"", null).use { c ->
                if (c.moveToFirst()) c.getLong(0) else 0L
            }
        }
    }.getOrDefault(0L)

    fun queryTableRows(dbFile: File, table: String, limit: Int = 50, offset: Int = 0): SqlQueryResult {
        val safeTable = table.replace("\"", "\"\"")
        return executeSql(dbFile, "SELECT rowid AS _rowid_, * FROM \"$safeTable\" LIMIT $limit OFFSET $offset")
    }

    fun insertRow(dbFile: File, table: String, values: Map<String, String>): Result<Long> = runCatching {
        val cv = ContentValues().apply {
            values.forEach { (k, v) -> put(k, v) }
        }
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.insertOrThrow(table, null, cv)
        }
    }

    fun updateRowByRowId(dbFile: File, table: String, rowId: Long, values: Map<String, String>): Result<Int> = runCatching {
        val cv = ContentValues().apply {
            values.forEach { (k, v) -> put(k, v) }
        }
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.update(table, cv, "rowid = ?", arrayOf(rowId.toString()))
        }
    }

    fun deleteRowByRowId(dbFile: File, table: String, rowId: Long): Result<Int> = runCatching {
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.delete(table, "rowid = ?", arrayOf(rowId.toString()))
        }
    }

    fun executeSql(dbFile: File, sql: String): SqlQueryResult {
        val start = System.currentTimeMillis()
        val trimmed = sql.trim()
        if (trimmed.isEmpty()) {
            return SqlQueryResult(emptyList(), emptyList(), "Enter a SQL statement.", 0, isError = true)
        }
        return try {
            SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
                val upper = trimmed.uppercase()
                val returnsRows = upper.startsWith("SELECT") ||
                    upper.startsWith("PRAGMA") ||
                    upper.startsWith("EXPLAIN") ||
                    upper.startsWith("WITH")
                if (returnsRows) {
                    db.rawQuery(trimmed, null).use { cursor ->
                        val cols = cursor.columnNames.toList()
                        val rows = mutableListOf<List<String>>()
                        while (cursor.moveToNext()) {
                            val row = List(cols.size) { idx ->
                                when {
                                    cursor.isNull(idx) -> "NULL"
                                    cursor.getType(idx) == android.database.Cursor.FIELD_TYPE_BLOB ->
                                        "[BLOB ${cursor.getBlob(idx).size} B]"
                                    else -> cursor.getString(idx) ?: ""
                                }
                            }
                            rows.add(row)
                        }
                        val elapsed = System.currentTimeMillis() - start
                        SqlQueryResult(cols, rows, "${rows.size} row(s) returned", elapsed)
                    }
                } else {
                    val statements = splitSqlStatements(trimmed)
                    db.beginTransaction()
                    try {
                        statements.forEach { stmt -> db.execSQL(stmt) }
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                    val elapsed = System.currentTimeMillis() - start
                    SqlQueryResult(
                        emptyList(),
                        emptyList(),
                        "${statements.size} statement(s) executed successfully.",
                        elapsed
                    )
                }
            }
        } catch (e: Exception) {
            SqlQueryResult(
                emptyList(),
                emptyList(),
                e.message ?: "SQL error",
                System.currentTimeMillis() - start,
                isError = true
            )
        }
    }

    fun exportToSqlDump(dbFile: File): String {
        val sb = StringBuilder()
        sb.appendLine("-- OpenHost SQLite SQL Dump: ${dbFile.name}")
        sb.appendLine("BEGIN TRANSACTION;")
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val tables = mutableListOf<Pair<String, String>>()
            db.rawQuery(
                "SELECT name, sql FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name != 'android_metadata' AND sql IS NOT NULL",
                null
            ).use { c ->
                while (c.moveToNext()) tables.add(c.getString(0) to c.getString(1))
            }
            for ((name, createSql) in tables) {
                sb.appendLine()
                sb.appendLine("$createSql;")
                val safeName = name.replace("\"", "\"\"")
                db.rawQuery("SELECT * FROM \"$safeName\"", null).use { rows ->
                    val cols = rows.columnNames.joinToString(", ") { "\"${it.replace("\"", "\"\"")}\"" }
                    while (rows.moveToNext()) {
                        val vals = (0 until rows.columnCount).joinToString(", ") { idx ->
                            when (rows.getType(idx)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> "NULL"
                                android.database.Cursor.FIELD_TYPE_INTEGER -> rows.getLong(idx).toString()
                                android.database.Cursor.FIELD_TYPE_FLOAT -> rows.getDouble(idx).toString()
                                android.database.Cursor.FIELD_TYPE_BLOB ->
                                    "X'${rows.getBlob(idx).joinToString("") { "%02X".format(it) }}'"
                                else -> "'${(rows.getString(idx) ?: "").replace("'", "''")}'"
                            }
                        }
                        sb.appendLine("INSERT INTO \"$safeName\" ($cols) VALUES ($vals);")
                    }
                }
            }
        }
        sb.appendLine("COMMIT;")
        return sb.toString()
    }

    fun importSqlScript(dbFile: File, sqlScript: String): SqlQueryResult = executeSql(dbFile, sqlScript)

    private fun splitSqlStatements(script: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < script.length) {
            val ch = script[i]
            if (ch == '\'' && !inDouble) {
                current.append(ch)
                if (inSingle && i + 1 < script.length && script[i + 1] == '\'') {
                    current.append('\'')
                    i++
                } else {
                    inSingle = !inSingle
                }
            } else if (ch == '"' && !inSingle) {
                inDouble = !inDouble
                current.append(ch)
            } else if (ch == '-' && !inSingle && !inDouble && i + 1 < script.length && script[i + 1] == '-') {
                while (i < script.length && script[i] != '\n') i++
            } else if (ch == ';' && !inSingle && !inDouble) {
                val stmt = current.toString().trim()
                if (stmt.isNotEmpty() &&
                    !stmt.equals("BEGIN TRANSACTION", true) &&
                    !stmt.equals("BEGIN", true) &&
                    !stmt.equals("COMMIT", true)
                ) {
                    result.add(stmt)
                }
                current.setLength(0)
            } else {
                current.append(ch)
            }
            i++
        }
        val tail = current.toString().trim()
        if (tail.isNotEmpty() &&
            !tail.equals("BEGIN TRANSACTION", true) &&
            !tail.equals("BEGIN", true) &&
            !tail.equals("COMMIT", true)
        ) {
            result.add(tail)
        }
        return result
    }
}
