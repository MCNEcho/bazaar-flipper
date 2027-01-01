package com.bazaarflipper.client

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

object TextSanitizer {
    const val MAX_SIGN_CHARS = 15
    const val MAX_SIGN_WIDTH_PX = 90

    private val LEGACY_FORMAT_REGEX = Regex("§.")
    private val CONTROL_CHARS_REGEX = Regex("[\\u0000-\\u001F\\u007F]")
    private val PRIVATE_USE_AREA_REGEX = Regex("[\\uE000-\\uF8FF]")
    private val WHITESPACE_RUN_REGEX = Regex("\\s+")
    private val COMPACT_NUMBER_REGEX = Regex("""^([+-]?(?:\d+(?:\.\d*)?|\.\d+))\s*([kKmMbBtT])?$""")

    private val THOUSAND = BigDecimal("1000")
    private val MILLION = BigDecimal("1000000")
    private val BILLION = BigDecimal("1000000000")
    private val TRILLION = BigDecimal("1000000000000")

    private val GENERIC_SEARCH_WORDS = setOf(
        "enchanted", "block", "of", "the", "shard", "minion", "upgrade", "stone", "book", "box",
        "raw", "cooked", "polished", "refined", "compacted", "flawed", "fine", "flawless",
        "perfect", "rough", "uncommon", "common", "rare", "epic", "legendary", "mythic",
        "gemstone", "fragment", "crystal", "essence", "bait", "potion", "candy", "bottle",
        "experience", "water", "orb", "xii", "xi", "ix", "viii", "vii", "vi", "iv", "v", "iii",
        "ii", "i", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "log", "seed", "seeds",
        "flower", "dust", "ingot", "gem", "catalyst", "egg", "drop", "booster", "dye", "scroll",
        "star", "master", "core", "plate", "tier", "bundle",
    )

    fun vanillaChatText(input: String): String =
        input
            .replace(LEGACY_FORMAT_REGEX, "")
            .replace(CONTROL_CHARS_REGEX, "")
            .trim()

    fun stripPrivateUseIcons(input: String): String =
        vanillaChatText(input)
            .replace(PRIVATE_USE_AREA_REGEX, "")
            .replace(WHITESPACE_RUN_REGEX, " ")
            .trim()

    fun estimateVanillaPixelWidth(text: String): Int {
        var total = 0
        for (ch in text) {
            total += when (ch) {
                'i', '!', ':', '.', ',', ';', '|', '\'' -> 2
                'l', '`' -> 3
                'I', 't', ' ', '[', ']', '"' -> 4
                'f', 'k', '<', '>', '(', ')', '{', '}' -> 5
                else -> 6
            }
        }
        return total
    }

    fun truncateToSignLimit(
        text: String,
        maxChars: Int = MAX_SIGN_CHARS,
        maxWidthPx: Int = MAX_SIGN_WIDTH_PX,
    ): String {
        var current = vanillaChatText(text)
        if (maxChars <= 0 || maxWidthPx <= 0 || current.isEmpty()) return ""
        while (current.isNotEmpty() && (current.length > maxChars || estimateVanillaPixelWidth(current) > maxWidthPx)) {
            current = current.dropLast(1)
        }
        return current.trimEnd()
    }

    fun buildSignSearchQuery(
        displayName: String,
        maxChars: Int = MAX_SIGN_CHARS,
        maxWidthPx: Int = MAX_SIGN_WIDTH_PX,
    ): String {
        val clean = stripPrivateUseIcons(displayName)
        if (clean.isEmpty()) return ""
        if (clean.length <= maxChars && estimateVanillaPixelWidth(clean) <= maxWidthPx) {
            return clean
        }

        val words = clean.split(' ').filter { it.isNotEmpty() }
        var bestCandidate: String? = null
        var bestScore = Double.NEGATIVE_INFINITY

        for (i in words.indices) {
            for (j in i until words.size) {
                val candidate = words.subList(i, j + 1).joinToString(" ")
                if (candidate.length > maxChars || estimateVanillaPixelWidth(candidate) > maxWidthPx) {
                    continue
                }
                val slice = words.subList(i, j + 1)
                val distinctive = slice.filter { w ->
                    w.lowercase(Locale.ROOT).trim('\'', '"') !in GENERIC_SEARCH_WORDS
                }
                if (distinctive.isEmpty()) continue
                val genericCount = slice.size - distinctive.size
                val score = distinctive.size * 100.0 +
                    distinctive.sumOf { it.length } * 6.0 +
                    candidate.length * 1.5 -
                    genericCount * 2.0 +
                    j * 0.5
                if (score > bestScore) {
                    bestScore = score
                    bestCandidate = candidate
                }
            }
        }

        if (bestCandidate != null) {
            return bestCandidate
        }

        val longestDistinctive = words
            .filter { it.lowercase(Locale.ROOT).trim('\'', '"') !in GENERIC_SEARCH_WORDS }
            .maxByOrNull { it.length }
        if (longestDistinctive != null) {
            val truncatedWord = truncateToSignLimit(longestDistinctive, maxChars, maxWidthPx)
            if (truncatedWord.isNotEmpty()) return truncatedWord
        }

        return truncateToSignLimit(clean, maxChars, maxWidthPx)
    }

    fun parseCompactDecimal(raw: String): BigDecimal? {
        val cleaned = raw.trim().replace(",", "").replace("_", "")
        if (cleaned.isEmpty()) return null
        val match = COMPACT_NUMBER_REGEX.matchEntire(cleaned) ?: return null
        val base = runCatching { BigDecimal(match.groupValues[1]) }.getOrNull() ?: return null
        val multiplier = when (match.groupValues[2].lowercase(Locale.ROOT)) {
            "" -> BigDecimal.ONE
            "k" -> THOUSAND
            "m" -> MILLION
            "b" -> BILLION
            "t" -> TRILLION
            else -> return null
        }
        return base.multiply(multiplier)
    }

    fun expandCompactNumber(raw: String): String? {
        val value = parseCompactDecimal(raw) ?: return null
        val normalized = value.stripTrailingZeros()
        return if (normalized.compareTo(BigDecimal.ZERO) == 0) "0" else normalized.toPlainString()
    }

    fun parseCompactNumber(raw: String): Double? =
        parseCompactDecimal(raw)?.toDouble()?.takeIf { it.isFinite() }

    fun parseCompactLong(raw: String): Long? {
        val value = parseCompactDecimal(raw) ?: return null
        return runCatching { value.longValueExact() }.getOrNull()
    }

    fun parseCompactInt(raw: String): Int? {
        val value = parseCompactDecimal(raw) ?: return null
        return runCatching { value.intValueExact() }.getOrNull()
    }

    fun formatSignPrice(price: Double): String {
        if (!price.isFinite() || price <= 0.0) return "0"
        val decimal = BigDecimal.valueOf(price)
            .setScale(1, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()
        if (decimal.length <= MAX_SIGN_CHARS && estimateVanillaPixelWidth(decimal) <= MAX_SIGN_WIDTH_PX) {
            return decimal
        }
        val roundedInt = BigDecimal.valueOf(price)
            .setScale(0, RoundingMode.HALF_UP)
            .toPlainString()
        return truncateToSignLimit(roundedInt)
    }
}
