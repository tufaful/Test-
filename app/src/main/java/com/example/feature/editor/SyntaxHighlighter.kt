package com.example.feature.editor

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.example.ui.theme.SyntaxPalette

/**
 * First-party, zero-dependency, single-pass O(n) syntax highlighter for Jetpack Compose.
 * Avoids regex backtracking and guarantees `result.text == raw` so OffsetMapping.Identity is always safe.
 */
object SyntaxHighlighter {

    const val MAX_HIGHLIGHT_LENGTH = 20_000

    private val PHP_KEYWORDS = setOf(
        "php", "echo", "print", "return", "function", "class", "interface", "trait",
        "public", "private", "protected", "if", "else", "elseif", "foreach", "for",
        "while", "do", "switch", "case", "break", "continue", "new", "try", "catch",
        "finally", "throw", "declare", "strict_types", "true", "false", "null", "array",
        "use", "namespace", "const", "static", "match", "require", "require_once",
        "include", "include_once", "fn"
    )

    private val JS_KEYWORDS = setOf(
        "const", "let", "var", "function", "return", "if", "else", "for", "while", "do",
        "switch", "case", "break", "class", "import", "export", "from", "async", "await",
        "try", "catch", "finally", "throw", "new", "true", "false", "null", "undefined",
        "typeof", "instanceof"
    )

    private val SQL_KEYWORDS = setOf(
        "select", "from", "where", "insert", "into", "values", "update", "set", "delete",
        "create", "table", "drop", "alter", "primary", "key", "integer", "text", "real",
        "blob", "not", "null", "order", "by", "limit", "offset", "join", "left", "inner",
        "on", "group", "having", "and", "or", "as", "if", "exists", "autoincrement",
        "begin", "commit", "rollback", "transaction", "pragma", "union", "distinct",
        "count", "index"
    )

    private val JSON_KEYWORDS = setOf("true", "false", "null")

    fun highlight(raw: String, language: String, palette: SyntaxPalette): AnnotatedString {
        if (raw.isEmpty() || raw.length > MAX_HIGHLIGHT_LENGTH) {
            return AnnotatedString(raw)
        }
        val lang = language.lowercase()
        val builder = AnnotatedString.Builder(raw)
        val kwStyle = SpanStyle(color = palette.keyword, fontWeight = FontWeight.SemiBold)
        val strStyle = SpanStyle(color = palette.string)
        val numStyle = SpanStyle(color = palette.number)
        val comStyle = SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic)
        val tagStyle = SpanStyle(color = palette.tag)
        val varStyle = SpanStyle(color = palette.variable)

        when (lang) {
            "html", "htm", "xml", "svg" -> scanMarkup(raw, builder, comStyle, tagStyle, strStyle)
            "json" -> scanJson(raw, builder, tagStyle, strStyle, kwStyle, numStyle)
            "yaml", "yml" -> scanYaml(raw, builder, comStyle, tagStyle, strStyle, numStyle)
            "md", "markdown" -> scanMarkdown(raw, builder, kwStyle, strStyle, tagStyle, numStyle)
            "sql" -> scanSql(raw, builder, comStyle, strStyle, kwStyle, numStyle)
            "php" -> scanCode(raw, builder, comStyle, strStyle, kwStyle, numStyle, varStyle, null, PHP_KEYWORDS, isPhp = true, isCss = false)
            "js", "javascript", "mjs", "cjs", "ts" -> scanCode(raw, builder, comStyle, strStyle, kwStyle, numStyle, null, null, JS_KEYWORDS, isPhp = false, isCss = false)
            "css", "scss" -> scanCode(raw, builder, comStyle, strStyle, kwStyle, numStyle, null, tagStyle, emptySet(), isPhp = false, isCss = true)
        }
        return builder.toAnnotatedString()
    }

    private fun scanMarkup(
        s: String,
        b: AnnotatedString.Builder,
        comStyle: SpanStyle,
        tagStyle: SpanStyle,
        strStyle: SpanStyle
    ) {
        val n = s.length
        var i = 0
        while (i < n) {
            when {
                s.startsWith("<!--", i) -> {
                    val end = s.indexOf("-->", i + 4).let { if (it < 0) n else it + 3 }
                    b.addStyle(comStyle, i, end)
                    i = end
                }
                s[i] == '"' || s[i] == '\'' -> {
                    val end = readQuoted(s, i, allowEscape = true)
                    b.addStyle(strStyle, i, end)
                    i = end
                }
                s[i] == '<' -> {
                    var j = i + 1
                    if (j < n && (s[j] == '/' || s[j] == '!' || s[j] == '?')) j++
                    while (j < n && (s[j].isLetterOrDigit() || s[j] == '-' || s[j] == '_' || s[j] == ':')) j++
                    if (j > i + 1) {
                        b.addStyle(tagStyle, i, j)
                        i = j
                    } else {
                        i++
                    }
                }
                else -> i++
            }
        }
    }

    private fun scanJson(
        s: String,
        b: AnnotatedString.Builder,
        tagStyle: SpanStyle,
        strStyle: SpanStyle,
        kwStyle: SpanStyle,
        numStyle: SpanStyle
    ) {
        val n = s.length
        var i = 0
        while (i < n) {
            val c = s[i]
            when {
                c == '"' -> {
                    val end = readQuoted(s, i, allowEscape = true)
                    var k = end
                    while (k < n && s[k].isWhitespace()) k++
                    b.addStyle(if (k < n && s[k] == ':') tagStyle else strStyle, i, end)
                    i = end
                }
                c.isLetter() -> {
                    val end = readWordEnd(s, i)
                    if (s.substring(i, end) in JSON_KEYWORDS) b.addStyle(kwStyle, i, end)
                    i = end
                }
                c.isDigit() || (c == '-' && i + 1 < n && s[i + 1].isDigit()) -> {
                    val end = readNumberEnd(s, if (c == '-') i + 1 else i)
                    b.addStyle(numStyle, i, end)
                    i = end
                }
                else -> i++
            }
        }
    }

    private fun scanYaml(
        s: String,
        b: AnnotatedString.Builder,
        comStyle: SpanStyle,
        tagStyle: SpanStyle,
        strStyle: SpanStyle,
        numStyle: SpanStyle
    ) {
        val n = s.length
        var i = 0
        var atLineStart = true
        while (i < n) {
            val c = s[i]
            if (c == '\n') {
                atLineStart = true
                i++
                continue
            }
            if (atLineStart) {
                var j = i
                while (j < n && (s[j] == ' ' || s[j] == '\t')) j++
                if (j < n && s[j] == '#') {
                    val end = s.indexOf('\n', j).let { if (it < 0) n else it }
                    b.addStyle(comStyle, j, end)
                    i = end
                    continue
                }
                var k = j
                while (k < n && (s[k].isLetterOrDigit() || s[k] == '_' || s[k] == '-')) k++
                if (k > j && k < n && s[k] == ':') {
                    b.addStyle(tagStyle, j, k)
                    i = k + 1
                    atLineStart = false
                    continue
                }
                atLineStart = false
            }
            when {
                c == '#' -> {
                    val end = s.indexOf('\n', i).let { if (it < 0) n else it }
                    b.addStyle(comStyle, i, end)
                    i = end
                }
                c == '"' || c == '\'' -> {
                    val end = readQuoted(s, i, allowEscape = (c == '"'))
                    b.addStyle(strStyle, i, end)
                    i = end
                }
                c.isLetter() -> {
                    val end = readWordEnd(s, i)
                    if (s.substring(i, end) in JSON_KEYWORDS) b.addStyle(numStyle, i, end)
                    i = end
                }
                c.isDigit() -> {
                    val end = readNumberEnd(s, i)
                    b.addStyle(numStyle, i, end)
                    i = end
                }
                else -> i++
            }
        }
    }

    private fun scanMarkdown(
        s: String,
        b: AnnotatedString.Builder,
        kwStyle: SpanStyle,
        strStyle: SpanStyle,
        tagStyle: SpanStyle,
        numStyle: SpanStyle
    ) {
        val n = s.length
        var i = 0
        var atLineStart = true
        while (i < n) {
            val c = s[i]
            if (c == '\n') {
                atLineStart = true
                i++
                continue
            }
            if (atLineStart && c == '#') {
                val end = s.indexOf('\n', i).let { if (it < 0) n else it }
                b.addStyle(kwStyle, i, end)
                i = end
                continue
            }
            atLineStart = false
            when {
                c == '`' -> {
                    val end = s.indexOf('`', i + 1).let { if (it < 0) n else it + 1 }
                    b.addStyle(strStyle, i, end)
                    i = end
                }
                s.startsWith("**", i) -> {
                    val end = s.indexOf("**", i + 2).let { if (it < 0) n else it + 2 }
                    b.addStyle(tagStyle, i, end)
                    i = end
                }
                c == '[' -> {
                    val mid = s.indexOf("](", i + 1)
                    val end = if (mid >= 0) s.indexOf(')', mid + 2) else -1
                    if (mid >= 0 && end >= 0) {
                        b.addStyle(numStyle, i, end + 1)
                        i = end + 1
                    } else {
                        i++
                    }
                }
                else -> i++
            }
        }
    }

    private fun scanSql(
        s: String,
        b: AnnotatedString.Builder,
        comStyle: SpanStyle,
        strStyle: SpanStyle,
        kwStyle: SpanStyle,
        numStyle: SpanStyle
    ) {
        val n = s.length
        var i = 0
        while (i < n) {
            val c = s[i]
            when {
                c == '-' && i + 1 < n && s[i + 1] == '-' -> {
                    val end = s.indexOf('\n', i + 2).let { if (it < 0) n else it }
                    b.addStyle(comStyle, i, end)
                    i = end
                }
                c == '\'' -> {
                    var j = i + 1
                    while (j < n) {
                        if (s[j] == '\'') {
                            if (j + 1 < n && s[j + 1] == '\'') {
                                j += 2
                            } else {
                                j++
                                break
                            }
                        } else {
                            j++
                        }
                    }
                    b.addStyle(strStyle, i, j)
                    i = j
                }
                c.isLetter() || c == '_' -> {
                    val end = readWordEnd(s, i)
                    if (s.substring(i, end).lowercase() in SQL_KEYWORDS) b.addStyle(kwStyle, i, end)
                    i = end
                }
                c.isDigit() -> {
                    val end = readNumberEnd(s, i)
                    b.addStyle(numStyle, i, end)
                    i = end
                }
                else -> i++
            }
        }
    }

    private fun scanCode(
        s: String,
        b: AnnotatedString.Builder,
        comStyle: SpanStyle,
        strStyle: SpanStyle,
        kwStyle: SpanStyle,
        numStyle: SpanStyle,
        varStyle: SpanStyle?,
        propStyle: SpanStyle?,
        keywords: Set<String>,
        isPhp: Boolean,
        isCss: Boolean
    ) {
        val n = s.length
        var i = 0
        while (i < n) {
            val c = s[i]
            when {
                c == '/' && i + 1 < n && s[i + 1] == '*' -> {
                    val end = s.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                    b.addStyle(comStyle, i, end)
                    i = end
                }
                c == '/' && i + 1 < n && s[i + 1] == '/' && !isCss -> {
                    val end = s.indexOf('\n', i + 2).let { if (it < 0) n else it }
                    b.addStyle(comStyle, i, end)
                    i = end
                }
                c == '"' || c == '\'' -> {
                    val end = readQuoted(s, i, allowEscape = true)
                    b.addStyle(strStyle, i, end)
                    i = end
                }
                isPhp && c == '$' && i + 1 < n && (s[i + 1].isLetter() || s[i + 1] == '_') -> {
                    val end = readWordEnd(s, i + 1)
                    if (varStyle != null) b.addStyle(varStyle, i, end)
                    i = end
                }
                isCss && (c.isLetter() || c == '-') -> {
                    var j = i
                    while (j < n && (s[j].isLetterOrDigit() || s[j] == '-')) j++
                    var k = j
                    while (k < n && (s[k] == ' ' || s[k] == '\t')) k++
                    if (propStyle != null && k < n && s[k] == ':') {
                        b.addStyle(propStyle, i, j)
                        i = k + 1
                    } else {
                        i = j.coerceAtLeast(i + 1)
                    }
                }
                c.isLetter() || c == '_' -> {
                    val end = readWordEnd(s, i)
                    if (keywords.isNotEmpty() && s.substring(i, end) in keywords) {
                        b.addStyle(kwStyle, i, end)
                    }
                    i = end
                }
                c.isDigit() -> {
                    val end = readNumberEnd(s, i)
                    b.addStyle(numStyle, i, end)
                    i = end
                }
                else -> i++
            }
        }
    }

    private fun readQuoted(s: String, start: Int, allowEscape: Boolean): Int {
        val quote = s[start]
        val n = s.length
        var j = start + 1
        while (j < n) {
            val ch = s[j]
            if (allowEscape && ch == '\\') {
                j += 2
                continue
            }
            if (ch == quote) return j + 1
            j++
        }
        return n
    }

    private fun readWordEnd(s: String, start: Int): Int {
        val n = s.length
        var j = start
        while (j < n && (s[j].isLetterOrDigit() || s[j] == '_')) j++
        return j
    }

    private fun readNumberEnd(s: String, start: Int): Int {
        val n = s.length
        var j = start
        while (j < n && s[j].isDigit()) j++
        if (j + 1 < n && s[j] == '.' && s[j + 1].isDigit()) {
            j++
            while (j < n && s[j].isDigit()) j++
        }
        return j
    }
}
