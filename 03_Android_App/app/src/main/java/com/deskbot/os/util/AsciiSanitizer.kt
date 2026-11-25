package com.deskbot.os.util

import java.text.Normalizer

/**
 * Utility to sanitize UTF-8/Unicode strings into clean, pure ASCII (32..126)
 * formatted strictly according to the ESP8266 DeskBot v4.5 OLED display firmware contract.
 */
object AsciiSanitizer {

    /**
     * Sanitizes input to ASCII (code points 32..126).
     * Replaces common typography symbols (smart quotes, dashes, ellipsis),
     * normalizes accented characters into plain Latin letters, removes emojis,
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
        val candidate = when {
            !customNickname.isNullOrBlank() -> customNickname
            !sender.isNullOrBlank() -> sender
            else -> "WhatsApp"
        }
        return sanitize(candidate, maxLength = 15, fallback = "WhatsApp")
    }

    /**
     * Sanitizes notification message body to max 38 ASCII characters.
     * Guaranteed max 38 ASCII chars conforming to ESP8266 `char msg[40]`.
     */
    fun sanitizeMessage(message: String?): String {
        return sanitize(message, maxLength = 38, fallback = "New message")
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
