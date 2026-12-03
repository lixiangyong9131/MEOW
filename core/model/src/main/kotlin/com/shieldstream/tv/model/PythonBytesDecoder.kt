package com.shieldstream.tv.model

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Decodes Python 3 `bytes.__repr__` literals (such as `b'\xe4\xb8\x80'` -> `"一"`)
 * leaked into upstream Douban catalog metadata strings.
 */
object PythonBytesDecoder {
    private data class ParsedLiteral(val decoded: String, val nextIndex: Int)

    fun decode(text: String): String {
        if (!text.contains("\\x") || (!text.contains("b'") && !text.contains("b\""))) {
            return text
        }
        val out = StringBuilder(text.length)
        var i = 0
        var changed = false
        while (i < text.length) {
            val quote = if (
                text[i] == 'b' &&
                i + 1 < text.length &&
                (text[i + 1] == '\'' || text[i + 1] == '"') &&
                (i == 0 || (text[i - 1] !in 'a'..'z' && text[i - 1] !in 'A'..'Z'))
            ) {
                text[i + 1]
            } else {
                null
            }
            if (quote != null) {
                val parsed = tryParseLiteral(text, i + 2, quote)
                if (parsed != null) {
                    out.append(parsed.decoded)
                    i = parsed.nextIndex
                    changed = true
                    continue
                }
            }
            out.append(text[i])
            i++
        }
        return if (changed) out.toString() else text
    }

    private fun tryParseLiteral(text: String, start: Int, quote: Char): ParsedLiteral? {
        val bytes = ByteArrayOutputStream()
        var j = start
        var hasHexEscape = false
        while (j < text.length) {
            val ch = text[j]
            if (ch == quote) {
                if (!hasHexEscape) return null
                val decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                val decoded = runCatching {
                    decoder.decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
                }.getOrNull() ?: return null
                return ParsedLiteral(decoded, j + 1)
            }
            if (ch == '\\') {
                if (j + 1 >= text.length) return null
                when (text[j + 1]) {
                    'x' -> {
                        if (j + 3 >= text.length) return null
                        val hi = hexDigit(text[j + 2])
                        val lo = hexDigit(text[j + 3])
                        if (hi < 0 || lo < 0) return null
                        bytes.write((hi shl 4) or lo)
                        hasHexEscape = true
                        j += 4
                    }
                    '\\' -> { bytes.write('\\'.code); j += 2 }
                    '\'' -> { bytes.write('\''.code); j += 2 }
                    '"' -> { bytes.write('"'.code); j += 2 }
                    'n' -> { bytes.write('\n'.code); j += 2 }
                    'r' -> { bytes.write('\r'.code); j += 2 }
                    't' -> { bytes.write('\t'.code); j += 2 }
                    'a' -> { bytes.write(0x07); j += 2 }
                    'b' -> { bytes.write(0x08); j += 2 }
                    'f' -> { bytes.write(0x0C); j += 2 }
                    else -> return null
                }
            } else if (ch.code in 0x20..0x7E) {
                bytes.write(ch.code)
                j++
            } else {
                return null
            }
        }
        return null
    }

    private fun hexDigit(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> -1
    }
}
