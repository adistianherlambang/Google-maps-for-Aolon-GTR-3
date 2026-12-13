package com.aolon.gtr3maps.maps

import com.aolon.gtr3maps.protocol.Gtr3Protocol
import java.text.Normalizer
import kotlin.math.roundToInt

data class RawMapsNotification(
    val packageName: String,
    val category: String?,
    val isOngoing: Boolean,
    val title: String?,
    val text: String?,
    val subText: String?,
    val isGroupSummary: Boolean = false
)

data class ParsedNavigation(
    val arrow: Char,
    val distanceMeters: Int?,
    val distanceDisplay: String?,
    val instruction: String,
    val normalizedManeuver: String,
    val watchText: String
)

object MapsNavigationParser {
    private const val MAPS_PACKAGE = "com.google.android.apps.maps"

    private val DISTANCE_REGEX = Regex(
        pattern = """(?i)(?:^|\s)(\d+(?:[.,]\d+)?)\s*(km|m|mi|mil|ft|yd)(?=\s|$|[.,;:])"""
    )

    private val NON_NAV_PHRASES = listOf(
        "downloading",
        "mengunduh",
        "offline map",
        "peta offline",
        "updating",
        "memperbarui",
        "sharing location",
        "berbagi lokasi",
        "using your location",
        "menggunakan lokasi",
        "searching for gps",
        "mencari gps",
        "menemukan lokasi"
    )

    private val ARRIVED_PHRASES = listOf(
        "telah tiba",
        "you have arrived",
        "you've arrived",
        "arrived",
        "tiba",
        "sampai",
        "at destination",
        "di tujuan",
        "your destination"
    )

    private val UTURN_PHRASES = listOf(
        "make a u-turn",
        "putar balik",
        "putaran balik",
        "u-turn",
        "uturn",
        "u turn"
    )

    private val RIGHT_PHRASES = listOf(
        "belok kanan",
        "serong kanan",
        "ambil kanan",
        "tetap di kanan",
        "arah kanan",
        "ke kanan",
        "turn right",
        "keep right",
        "slight right",
        "sharp right",
        "bear right",
        "right onto",
        "kanan",
        "right"
    )

    private val LEFT_PHRASES = listOf(
        "belok kiri",
        "serong kiri",
        "ambil kiri",
        "tetap di kiri",
        "arah kiri",
        "ke kiri",
        "turn left",
        "keep left",
        "slight left",
        "sharp left",
        "bear left",
        "left onto",
        "kiri",
        "left"
    )

    private val TOWARD_DESTINATION_REGEX = Regex(
        """(?i)\b(?:menuju|toward|towards|to)\s+(?:your\s+)?(?:tujuan|destination)\b"""
    )

    fun isActiveNavigation(raw: RawMapsNotification): Boolean {
        if (raw.packageName != MAPS_PACKAGE) return false
        if (raw.isGroupSummary) return false
        if (!raw.isOngoing && raw.category != "navigation") return false

        val primary = listOfNotNull(raw.title, raw.text)
            .joinToString(" ")
            .trim()
            .lowercase()
        if (primary.isBlank() && raw.subText.isNullOrBlank()) return false
        if (NON_NAV_PHRASES.any { primary.contains(it) }) return false
        return true
    }

    fun parse(raw: RawMapsNotification): ParsedNavigation? {
        if (!isActiveNavigation(raw)) return null

        val cleanTitle = sanitizeForWatch(raw.title.orEmpty())
        val cleanText = sanitizeForWatch(raw.text.orEmpty())
        val fallbackSub = if (cleanTitle.isEmpty() && cleanText.isEmpty()) {
            sanitizeForWatch(raw.subText.orEmpty())
        } else {
            ""
        }

        if (cleanTitle.isEmpty() && cleanText.isEmpty() && fallbackSub.isEmpty()) return null

        // Ignore EXTRA_SUB_TEXT for maneuver & distance when title/text exist so ETA ticks never buzz.
        val distanceFromTitle = extractDistance(cleanTitle)
        val distanceFromText = if (distanceFromTitle == null) extractDistance(cleanText) else null
        val distanceFromFallback = if (distanceFromTitle == null && distanceFromText == null && fallbackSub.isNotEmpty()) {
            extractDistance(fallbackSub)
        } else {
            null
        }
        val distanceMatch = distanceFromTitle ?: distanceFromText ?: distanceFromFallback

        val titleRemainder = if (distanceFromTitle != null) {
            removeMatch(cleanTitle, distanceFromTitle.range)
        } else {
            cleanTitle
        }
        val textRemainder = if (distanceFromText != null) {
            removeMatch(cleanText, distanceFromText.range)
        } else {
            cleanText
        }

        val combinedForArrow = listOf(cleanTitle, cleanText, fallbackSub)
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        val arrow = detectArrow(combinedForArrow)

        val parts = mutableListOf<String>()
        if (titleRemainder.isNotEmpty()) parts.add(titleRemainder)
        if (textRemainder.isNotEmpty() && !textRemainder.equals(titleRemainder, ignoreCase = true)) {
            parts.add(textRemainder)
        }
        if (parts.isEmpty() && fallbackSub.isNotEmpty()) {
            val fallbackRemainder = if (distanceFromFallback != null) {
                removeMatch(fallbackSub, distanceFromFallback.range)
            } else {
                fallbackSub
            }
            if (fallbackRemainder.isNotEmpty()) parts.add(fallbackRemainder)
        }

        val instruction = parts.joinToString(" ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', ',', ':', '.')

        val watchText = listOfNotNull(
            arrow.toString(),
            distanceMatch?.display,
            instruction.takeIf { it.isNotEmpty() }
        ).joinToString(" ").take(Gtr3Protocol.MAX_CHARS)

        val normalizedManeuver = "$arrow|${instruction.lowercase()}"

        return ParsedNavigation(
            arrow = arrow,
            distanceMeters = distanceMatch?.meters,
            distanceDisplay = distanceMatch?.display,
            instruction = instruction,
            normalizedManeuver = normalizedManeuver,
            watchText = watchText
        )
    }

    fun detectArrow(text: String): Char {
        val lower = sanitizeForWatch(text).lowercase()
        if (ARRIVED_PHRASES.any { containsPhrase(lower, it) }) {
            return Gtr3Protocol.ARROW_ARRIVED
        }
        if ((containsPhrase(lower, "tujuan") || containsPhrase(lower, "destination")) &&
            !TOWARD_DESTINATION_REGEX.containsMatchIn(lower)
        ) {
            return Gtr3Protocol.ARROW_ARRIVED
        }
        if (UTURN_PHRASES.any { containsPhrase(lower, it) }) {
            return Gtr3Protocol.ARROW_UTURN
        }
        if (RIGHT_PHRASES.any { containsPhrase(lower, it) }) {
            return Gtr3Protocol.ARROW_RIGHT
        }
        if (LEFT_PHRASES.any { containsPhrase(lower, it) }) {
            return Gtr3Protocol.ARROW_LEFT
        }
        return Gtr3Protocol.ARROW_STRAIGHT
    }

    fun sanitizeForWatch(input: String): String {
        if (input.isEmpty()) return ""
        val replaced = buildString(input.length) {
            for (ch in input) {
                when (ch) {
                    '\u00A0', '\u202F', '\u2007', '\u2009', '\u200A', '\u3000', '\u00B7', '\u2022' -> append(' ')
                    '\u200B', '\u200C', '\u200D', '\u200E', '\u200F', '\uFEFF' -> {}
                    '\u2018', '\u2019' -> append('\'')
                    '\u201C', '\u201D' -> append('"')
                    '\u2013', '\u2014' -> append('-')
                    else -> append(ch)
                }
            }
        }
        val decomposed = Normalizer.normalize(replaced, Normalizer.Form.NFD)
        val filtered = buildString(decomposed.length) {
            for (ch in decomposed) {
                if (Character.getType(ch) == Character.NON_SPACING_MARK.toInt()) continue
                val isAllowedArrow = ch == Gtr3Protocol.ARROW_STRAIGHT ||
                    ch == Gtr3Protocol.ARROW_RIGHT ||
                    ch == Gtr3Protocol.ARROW_LEFT ||
                    ch == Gtr3Protocol.ARROW_UTURN ||
                    ch == Gtr3Protocol.ARROW_ARRIVED
                if (isAllowedArrow || ch in ' '..'~') {
                    append(ch)
                }
            }
        }
        return filtered.replace(Regex("""\s+"""), " ").trim()
    }

    private data class DistanceMatch(
        val meters: Int,
        val display: String,
        val range: IntRange
    )

    private fun extractDistance(text: String): DistanceMatch? {
        if (text.isBlank()) return null
        val match = DISTANCE_REGEX.find(text) ?: return null
        val rawNumber = match.groupValues[1]
        val unitRaw = match.groupValues[2].lowercase()

        val numericValue = parseDistanceNumber(rawNumber, unitRaw) ?: return null
        val meters = when (unitRaw) {
            "km" -> (numericValue * 1000.0).roundToInt()
            "m" -> numericValue.roundToInt()
            "mi", "mil" -> (numericValue * 1609.34).roundToInt()
            "ft" -> (numericValue * 0.3048).roundToInt()
            "yd" -> (numericValue * 0.9144).roundToInt()
            else -> return null
        }

        val normalizedNumber = rawNumber.replace(',', '.')
        val display = "$normalizedNumber $unitRaw"
        val tokenStart = match.groups[1]?.range?.first ?: match.range.first
        val tokenEnd = match.groups[2]?.range?.last ?: match.range.last
        return DistanceMatch(
            meters = meters,
            display = display,
            range = tokenStart..tokenEnd
        )
    }

    private fun parseDistanceNumber(rawNumber: String, unit: String): Double? {
        if (',' in rawNumber && '.' !in rawNumber) {
            val parts = rawNumber.split(',')
            if (parts.size == 2 && parts[1].length == 3 && unit in setOf("m", "ft", "yd")) {
                return (parts[0] + parts[1]).toDoubleOrNull()
            }
            return rawNumber.replace(',', '.').toDoubleOrNull()
        }
        return rawNumber.replace(",", "").toDoubleOrNull()
    }

    private fun removeMatch(source: String, range: IntRange): String {
        val before = source.substring(0, range.first)
        val after = source.substring((range.last + 1).coerceAtMost(source.length))
        return (before + " " + after)
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', ',', ':', '.')
    }

    private fun containsPhrase(lowerText: String, phrase: String): Boolean {
        val escaped = Regex.escape(phrase)
        return Regex("""(?<![a-z0-9])$escaped(?![a-z0-9])""").containsMatchIn(lowerText)
    }
}
