package com.deskbot.os.util

import com.deskbot.os.data.OledScriptMode
import java.text.Normalizer

/**
 * Utility to sanitize UTF-8/Unicode strings into clean, pure ASCII (32..126)
 * formatted strictly according to the ESP8266 DeskBot v4.5/v4.6 OLED display firmware contract.
 */
object AsciiSanitizer {

    private val EMOJI_ASCII_TAGS: List<Pair<String, String>> = listOf(
        "👍" to " [OK] ",
        "❤️" to " <3 ",
        "❤" to " <3 ",
        "📞" to " [CALL] ",
        "📷" to " [IMG] ",
        "🔥" to " [HOT] ",
        "😂" to " XD ",
        "😊" to " :) ",
        "😀" to " :) ",
        "🙂" to " :) "
    )

    /** Replaces common emoji glyphs with compact ASCII tags BEFORE stripping non-ASCII or truncating. */
    fun mapEmojisToAsciiTags(input: String): String {
        var out = input
        for ((emoji, tag) in EMOJI_ASCII_TAGS) {
            if (out.contains(emoji)) {
                out = out.replace(emoji, tag)
            }
        }
        return out
    }

    /** Detects dominant non-Latin script for clean language-tag fallback messages. */
    fun detectNonLatinScriptTag(input: String, preferredLanguage: String = "English"): String? {
        var hasNonAscii = false
        for (ch in input) {
            val code = ch.code
            if (code in 0x0A80..0x0AFF) return "Gujarati"
            if (code in 0x0900..0x097F) {
                return if (preferredLanguage.equals("Marathi", ignoreCase = true)) "Marathi" else "Hindi"
            }
            if (code in 0x0A00..0x0A7F) return "Punjabi"
            if (code in 0x0980..0x09FF) return "Bengali"
            if (code in 0x0B80..0x0BFF) return "Tamil"
            if (code in 0x0C00..0x0C7F) return "Telugu"
            if (code in 0x0C80..0x0CFF) return "Kannada"
            if (code in 0x0D00..0x0D7F) return "Malayalam"
            if (code in 0x0600..0x06FF) return "Urdu"
            if (code > 126) hasNonAscii = true
        }
        if (!hasNonAscii) return null
        return if (preferredLanguage.isNotBlank() && !preferredLanguage.equals("English", ignoreCase = true)) {
            preferredLanguage.trim().take(12)
        } else {
            "Regional"
        }
    }

    /** Safe Android Log.w wrapper that is a no-op on host JVM unit tests. Never logs message bodies. */
    private fun logWarnSafe(msg: String) {
        try {
            val logClass = Class.forName("android.util.Log")
            val wMethod = logClass.getMethod("w", String::class.java, String::class.java)
            wMethod.invoke(null, "AsciiSanitizer", msg)
        } catch (_: Throwable) {
            // Host JVM unit test environment
        }
    }

    /**
     * Best-effort Android ICU transliteration (API 29+: "Any-Latin; Latin-ASCII").
     * Logs exception class name ONLY (never message content) when unavailable or failing.
     */
    fun trySystemTransliterate(input: String): String {
        val rules = arrayOf("Any-Latin; Latin-ASCII", "Any-Latin")
        var lastError: String? = null
        try {
            val clazz = Class.forName("android.icu.text.Transliterator")
            val getInstance = clazz.getMethod("getInstance", String::class.java)
            val method = clazz.getMethod("transliterate", String::class.java)
            for (rule in rules) {
                try {
                    val translit = getInstance.invoke(null, rule) ?: continue
                    val out = method.invoke(translit, input) as? String
                    if (!out.isNullOrBlank()) {
                        if (!hasNonAsciiLetters(out)) return out
                        return out
                    }
                } catch (t: Throwable) {
                    lastError = "${rule}:${t.javaClass.simpleName}"
                }
            }
            if (lastError != null) {
                logWarnSafe("ICU Transliterator failed ($lastError); using Kotlin fallback.")
            }
        } catch (t: Throwable) {
            logWarnSafe("ICU Transliterator unavailable (${t.javaClass.simpleName}); using Kotlin fallback.")
        }
        return input
    }

    private val GUJARATI_VOWELS = mapOf(
        '\u0A85' to "a", '\u0A86' to "aa", '\u0A87' to "i", '\u0A88' to "ee",
        '\u0A89' to "u", '\u0A8A' to "oo", '\u0A8B' to "ru", '\u0A8D' to "e",
        '\u0A8F' to "e", '\u0A90' to "ai", '\u0A91' to "o", '\u0A93' to "o", '\u0A94' to "au"
    )
    private val GUJARATI_CONSONANTS = mapOf(
        '\u0A95' to "k", '\u0A96' to "kh", '\u0A97' to "g", '\u0A98' to "gh", '\u0A99' to "ng",
        '\u0A9A' to "ch", '\u0A9B' to "chh", '\u0A9C' to "j", '\u0A9D' to "jh", '\u0A9E' to "ny",
        '\u0A9F' to "t", '\u0AA0' to "th", '\u0AA1' to "d", '\u0AA2' to "dh", '\u0AA3' to "n",
        '\u0AA4' to "t", '\u0AA5' to "th", '\u0AA6' to "d", '\u0AA7' to "dh", '\u0AA8' to "n",
        '\u0AAA' to "p", '\u0AAB' to "ph", '\u0AAC' to "b", '\u0AAD' to "bh", '\u0AAE' to "m",
        '\u0AAF' to "y", '\u0AB0' to "r", '\u0AB2' to "l", '\u0AB3' to "l", '\u0AB5' to "v",
        '\u0AB6' to "sh", '\u0AB7' to "sh", '\u0AB8' to "s", '\u0AB9' to "h"
    )
    private val GUJARATI_MATRAS = mapOf(
        '\u0ABE' to "a", '\u0ABF' to "i", '\u0AC0' to "i", '\u0AC1' to "u", '\u0AC2' to "u",
        '\u0AC3' to "ru", '\u0AC5' to "e", '\u0AC7' to "e", '\u0AC8' to "ai",
        '\u0AC9' to "o", '\u0ACB' to "o", '\u0ACC' to "au"
    )

    private val DEVANAGARI_VOWELS = mapOf(
        '\u0905' to "a", '\u0906' to "aa", '\u0907' to "i", '\u0908' to "ee",
        '\u0909' to "u", '\u090A' to "oo", '\u090B' to "ru", '\u090D' to "e",
        '\u090F' to "e", '\u0910' to "ai", '\u0911' to "o", '\u0913' to "o", '\u0914' to "au"
    )
    private val DEVANAGARI_CONSONANTS = mapOf(
        '\u0915' to "k", '\u0916' to "kh", '\u0917' to "g", '\u0918' to "gh", '\u0919' to "ng",
        '\u091A' to "ch", '\u091B' to "chh", '\u091C' to "j", '\u091D' to "jh", '\u091E' to "ny",
        '\u091F' to "t", '\u0920' to "th", '\u0921' to "d", '\u0922' to "dh", '\u0923' to "n",
        '\u0924' to "t", '\u0925' to "th", '\u0926' to "d", '\u0927' to "dh", '\u0928' to "n",
        '\u092A' to "p", '\u092B' to "ph", '\u092C' to "b", '\u092D' to "bh", '\u092E' to "m",
        '\u092F' to "y", '\u0930' to "r", '\u0932' to "l", '\u0933' to "l", '\u0935' to "v",
        '\u0936' to "sh", '\u0937' to "sh", '\u0938' to "s", '\u0939' to "h",
        '\u0958' to "q", '\u0959' to "kh", '\u095A' to "gh", '\u095B' to "z",
        '\u095C' to "d", '\u095D' to "dh", '\u095E' to "f", '\u095F' to "y"
    )
    private val DEVANAGARI_MATRAS = mapOf(
        '\u093E' to "a", '\u093F' to "i", '\u0940' to "i", '\u0941' to "u", '\u0942' to "u",
        '\u0943' to "ru", '\u0945' to "e", '\u0947' to "e", '\u0948' to "ai",
        '\u0949' to "o", '\u094B' to "o", '\u094C' to "au"
    )

    /**
     * Pure-Kotlin offline transliteration fallback for Gujarati (U+0A80..U+0AFF) and
     * Devanagari/Hindi/Marathi (U+0900..U+097F). Handles consonants, matras, virama,
     * anusvara, visarga, and native digits when Android ICU Transliterator is unavailable
     * or returns non-ASCII text.
     */
    fun transliterateIndicFallback(input: String): String {
        val sb = StringBuilder(input.length * 2)
        val n = input.length
        var i = 0
        while (i < n) {
            val ch = input[i]
            val next = if (i + 1 < n) input[i + 1] else '\u0000'
            when {
                // Gujarati consonants
                ch in GUJARATI_CONSONANTS -> {
                    sb.append(GUJARATI_CONSONANTS[ch])
                    when {
                        next == '\u0ACD' -> i++ // virama suppresses inherent 'a'
                        next in GUJARATI_MATRAS -> {
                            sb.append(GUJARATI_MATRAS[next])
                            i++
                        }
                        else -> {
                            // Append inherent 'a' unless word-final
                            val isWordEnd = next == '\u0000' || next.isWhitespace() || next.code in 33..47
                            if (!isWordEnd) sb.append('a')
                        }
                    }
                }
                ch in GUJARATI_VOWELS -> sb.append(GUJARATI_VOWELS[ch])
                ch in GUJARATI_MATRAS -> sb.append(GUJARATI_MATRAS[ch])
                ch == '\u0A81' || ch == '\u0A82' -> sb.append('n') // chandrabindu / anusvara
                ch == '\u0A83' -> sb.append('h') // visarga
                ch == '\u0ACD' || ch == '\u0ABC' -> Unit // virama / nukta
                ch in '\u0AE6'..'\u0AEF' -> sb.append(('0'.code + (ch.code - 0x0AE6)).toChar())
                // Devanagari consonants
                ch in DEVANAGARI_CONSONANTS -> {
                    sb.append(DEVANAGARI_CONSONANTS[ch])
                    when {
                        next == '\u094D' -> i++
                        next in DEVANAGARI_MATRAS -> {
                            sb.append(DEVANAGARI_MATRAS[next])
                            i++
                        }
                        else -> {
                            val isWordEnd = next == '\u0000' || next.isWhitespace() || next.code in 33..47
                            if (!isWordEnd) sb.append('a')
                        }
                    }
                }
                ch in DEVANAGARI_VOWELS -> sb.append(DEVANAGARI_VOWELS[ch])
                ch in DEVANAGARI_MATRAS -> sb.append(DEVANAGARI_MATRAS[ch])
                ch == '\u0901' || ch == '\u0902' -> sb.append('n')
                ch == '\u0903' -> sb.append('h')
                ch == '\u094D' || ch == '\u093C' -> Unit
                ch == '\u0964' || ch == '\u0965' -> sb.append('.') // danda
                ch in '\u0966'..'\u096F' -> sb.append(('0'.code + (ch.code - 0x0966)).toChar())
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString()
    }

    fun hasNonAsciiLetters(input: String): Boolean {
        for (ch in input) {
            if (ch.code > 126 && Character.isLetter(ch)) return true
        }
        return false
    }

    /**
     * Formats notification message according to user-selected [mode] and [preferredLanguage].
     * Always applies: emoji-to-ASCII tags -> script mode/transliteration -> strict ASCII filter -> truncate.
     * Injectable [transliterator] lets host JVM unit tests verify both transliteration and fallback paths.
     */
    fun sanitizeMessageWithMode(
        message: String?,
        mode: OledScriptMode = OledScriptMode.AUTO_TRANSLITERATE,
        preferredLanguage: String = "English",
        maxLength: Int = 38,
        transliterator: (String) -> String = ::trySystemTransliterate
    ): String {
        if (message.isNullOrBlank()) return "New message"
        val withEmojiTags = mapEmojisToAsciiTags(message)
        val hasScript = hasNonAsciiLetters(withEmojiTags)

        return when (mode) {
            OledScriptMode.AUTO_TRANSLITERATE -> {
                val transformed = if (hasScript) {
                    val icuOut = try {
                        transliterator(withEmojiTags)
                    } catch (t: Throwable) {
                        logWarnSafe("Transliterator threw (${t.javaClass.simpleName}); using Kotlin fallback.")
                        withEmojiTags
                    }
                    if (hasNonAsciiLetters(icuOut)) transliterateIndicFallback(icuOut) else icuOut
                } else {
                    withEmojiTags
                }
                val ascii = sanitize(transformed, maxLength = maxLength, fallback = "")
                if (ascii.isNotBlank()) {
                    ascii
                } else {
                    val langTag = detectNonLatinScriptTag(withEmojiTags, preferredLanguage)
                    if (langTag != null) "[$langTag Msg]".take(maxLength) else "New message"
                }
            }

            OledScriptMode.SENDER_TAG_ONLY -> {
                if (hasScript) {
                    val langTag = detectNonLatinScriptTag(withEmojiTags, preferredLanguage) ?: "Regional"
                    "[$langTag Msg]".take(maxLength)
                } else {
                    sanitize(withEmojiTags, maxLength = maxLength, fallback = "New message")
                }
            }

            OledScriptMode.STRICT_ASCII -> {
                val ascii = sanitize(withEmojiTags, maxLength = maxLength, fallback = "")
                if (ascii.isNotBlank()) ascii else "[Non-ASCII Msg]".take(maxLength)
            }
        }
    }

    /** Formats sender name (1..15 printable ASCII chars) applying emoji map + transliteration safely. */
    fun sanitizeSenderWithMode(
        sender: String?,
        customNickname: String? = null,
        preferredLanguage: String = "English",
        transliterator: (String) -> String = ::trySystemTransliterate
    ): String {
        val candidate = when {
            !customNickname.isNullOrBlank() -> customNickname
            !sender.isNullOrBlank() -> sender
            else -> "WhatsApp"
        }
        val withEmojiTags = mapEmojisToAsciiTags(candidate)
        val transformed = if (hasNonAsciiLetters(withEmojiTags)) {
            val icuOut = try {
                transliterator(withEmojiTags)
            } catch (t: Throwable) {
                logWarnSafe("Sender transliterator threw (${t.javaClass.simpleName}); using Kotlin fallback.")
                withEmojiTags
            }
            if (hasNonAsciiLetters(icuOut)) transliterateIndicFallback(icuOut) else icuOut
        } else {
            withEmojiTags
        }
        val fallback = detectNonLatinScriptTag(withEmojiTags, preferredLanguage)
            ?.take(15)
            ?: "WhatsApp"
        return sanitize(transformed, maxLength = 15, fallback = fallback)
    }

    /**
     * Sanitizes input to ASCII (code points 32..126).
     * Replaces common typography symbols (smart quotes, dashes, ellipsis),
     * normalizes accented characters into plain Latin letters, removes remaining non-ASCII,
     * collapses excessive whitespaces into single spaces, and truncates to [maxLength].
     */
    fun sanitize(input: String?, maxLength: Int, fallback: String = ""): String {
        if (input.isNullOrBlank()) return fallback.take(maxLength)

        val sb = StringBuilder()
        var i = 0
        val len = input.length

        while (i < len && sb.length < maxLength) {
            val codePoint = input.codePointAt(i)
            val charCount = Character.charCount(codePoint)

            when (codePoint) {
                // Typographical quotes & apostrophes
                0x2018, 0x2019, 0x201A, 0x201B -> sb.append('\'')
                0x201C, 0x201D, 0x201E, 0x201F -> sb.append('"')
                // Hyphens & dashes
                0x2010, 0x2011, 0x2012, 0x2013, 0x2014, 0x2015 -> sb.append('-')
                // Ellipsis & bullets
                0x2026 -> {
                    if (sb.length + 3 <= maxLength) sb.append("...") else sb.append('.')
                }
                0x2022, 0x2023, 0x25E6, 0x2043 -> sb.append('*')
                // Standard ASCII printable characters
                in 32..126 -> {
                    if (codePoint == 32) {
                        if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                    } else {
                        sb.append(codePoint.toChar())
                    }
                }
                // Whitespace controls (newlines, carriage returns, tabs)
                10, 13, 9 -> {
                    if (sb.isNotEmpty() && sb.last() != ' ') {
                        sb.append(' ')
                    }
                }
                else -> {
                    // Try Latin decomposition (e.g. é -> e, ü -> u, ñ -> n)
                    val chars = Character.toChars(codePoint)
                    val normalized = Normalizer.normalize(String(chars), Normalizer.Form.NFD)
                    for (ch in normalized) {
                        if (ch.code in 32..126) {
                            if (ch == ' ') {
                                if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                            } else if (sb.length < maxLength) {
                                sb.append(ch)
                            }
                        }
                    }
                }
            }
            i += charCount
        }

        val cleaned = sb.toString().trim().replace(Regex("\\s+"), " ")
        return if (cleaned.isBlank()) fallback.take(maxLength) else cleaned.take(maxLength)
    }

    /**
     * Sanitizes a WhatsApp sender or custom nickname to max 15 ASCII characters.
     * Guaranteed 1-15 ASCII chars conforming to ESP8266 `char sender[16]`.
     */
    fun sanitizeSender(sender: String?, customNickname: String? = null): String {
        return sanitizeSenderWithMode(sender, customNickname)
    }

    /**
     * Sanitizes notification message body to max 38 ASCII characters.
     * Guaranteed max 38 ASCII chars conforming to ESP8266 `char msg[40]`.
     */
    fun sanitizeMessage(message: String?): String {
        return sanitizeMessageWithMode(message, mode = OledScriptMode.AUTO_TRANSLITERATE)
    }

    /**
     * Sanitizes a task title to max 23 ASCII characters conforming to ESP8266 `char title[24]`.
     */
    fun sanitizeTaskTitle(title: String?): String {
        return sanitize(title, maxLength = 23, fallback = "Task")
    }

    /**
     * Sanitizes a task category to max 7 ASCII characters conforming to ESP8266 `char cat[8]`.
     */
    fun sanitizeTaskCategory(category: String?): String {
        return sanitize(category, maxLength = 7, fallback = "FOCUS").uppercase()
    }

    /**
     * Sanitizes a timetable event title to max 21 ASCII characters conforming to ESP8266 `char title[22]`.
     */
    fun sanitizeTimetableTitle(title: String?): String {
        return sanitize(title, maxLength = 21, fallback = "Event")
    }
}
