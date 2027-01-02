package com.bazaarflipper.client

import java.util.Locale

/**
 * Pure parser for authoritative `[Bazaar]` server chat lines.
 * Only lines starting with `[Bazaar]` are accepted so player chat can never forge events.
 */
sealed interface BazaarChatEvent {
    data class OrderSetup(
        val side: String,
        val quantity: Int,
        val itemName: String,
        val totalCoins: Double,
    ) : BazaarChatEvent

    data class OrderFilled(
        val side: String,
        val quantity: Int,
        val itemName: String,
    ) : BazaarChatEvent

    data class BuyClaimed(
        val quantity: Int,
        val itemName: String,
        val totalCoins: Double,
        val unitPrice: Double,
    ) : BazaarChatEvent

    /** Sell totals from `[Bazaar] Claimed ...` are already after tax; [grossUnitPrice] is before tax. */
    data class SellClaimed(
        val totalNetCoins: Double,
        val quantity: Int,
        val itemName: String,
        val grossUnitPrice: Double,
    ) : BazaarChatEvent

    /** Buy refunds do not name the item; matched to the order being cancelled. */
    data class BuyCancelled(val refundCoins: Double) : BazaarChatEvent

    data class SellCancelled(val quantity: Int, val itemName: String) : BazaarChatEvent

    data class AlreadyCancelled(val rawMessage: String) : BazaarChatEvent

    data class InstantSold(
        val quantity: Int,
        val itemName: String,
        val totalCoins: Double,
    ) : BazaarChatEvent

    data object GoodsToClaim : BazaarChatEvent

    data class ClaimError(val rawMessage: String, val nothingToClaim: Boolean) : BazaarChatEvent

    data class MaxOrdersReached(val limit: Int) : BazaarChatEvent

    data class ServerTooLaggy(val rawMessage: String) : BazaarChatEvent

    data class OrderCooldown(val waitMs: Long) : BazaarChatEvent

    data class NotEnoughCoins(val rawMessage: String) : BazaarChatEvent

    data class PriceRejected(val rawMessage: String) : BazaarChatEvent

    data object DailyLimitReached : BazaarChatEvent

    data object Ignored : BazaarChatEvent

    data class Unrecognized(val rawMessage: String) : BazaarChatEvent
}

object BazaarChatParser {
    private const val ONE_MINUTE_COOLDOWN_MS = 62_000L

    private val REPEAT_SUFFIX_REGEX = Regex("""\s+\(\d+\)$""")
    private val TRAILING_BRACKET_TAG_REGEX = Regex("""(?:\s+\[[^\]]+\])+$""")

    private val ORDER_SETUP_REGEX = Regex(
        """^\[Bazaar\]\s+(Buy Order|Sell Offer)\s+Setup!\s+([0-9,]+)x\s+(.+?)\s+for\s+([0-9,]+(?:\.[0-9]+)?)\s+coins\.?$""",
        RegexOption.IGNORE_CASE,
    )

    // Both Buy Order and Sell Offer filled formats are confirmed from live logs.
    private val ORDER_FILLED_REGEX = Regex(
        """^\[Bazaar\]\s+Your\s+(Buy Order|Sell Offer)\s+for\s+([0-9,]+)x\s+(.+?)\s+was filled!$""",
        RegexOption.IGNORE_CASE,
    )

    private val BUY_CLAIMED_REGEX = Regex(
        """^\[Bazaar\]\s+Claimed\s+([0-9,]+)x\s+(.+?)\s+worth\s+([0-9,]+(?:\.[0-9]+)?)\s+coins\s+bought\s+for\s+([0-9,]+(?:\.[0-9]+)?)\s+each!$""",
        RegexOption.IGNORE_CASE,
    )

    private val SELL_CLAIMED_REGEX = Regex(
        """^\[Bazaar\]\s+Claimed\s+([0-9,]+(?:\.[0-9]+)?)\s+coins\s+from\s+selling\s+([0-9,]+)x\s+(.+?)\s+at\s+([0-9,]+(?:\.[0-9]+)?)\s+each!$""",
        RegexOption.IGNORE_CASE,
    )

    private val BUY_CANCELLED_REGEX = Regex(
        """^\[Bazaar\]\s+Cancelled!\s+Refunded\s+([0-9,]+(?:\.[0-9]+)?)\s+coins\s+from\s+cancelling\s+Buy Order!$""",
        RegexOption.IGNORE_CASE,
    )

    private val SELL_CANCELLED_REGEX = Regex(
        """^\[Bazaar\]\s+Cancelled!\s+Refunded\s+([0-9,]+)x\s+(.+?)\s+from\s+cancelling\s+Sell Offer!$""",
        RegexOption.IGNORE_CASE,
    )

    private val GOODS_TO_CLAIM_REGEX = Regex(
        """^\[Bazaar\]\s+You have goods to claim on this order!$""",
        RegexOption.IGNORE_CASE,
    )

    private val ORDER_COOLDOWN_REGEX = Regex(
        """^\[Bazaar\]\s+Placing orders is on cooldown(?:\s+for(?:\s+up to)?\s+(\d+)\s*(minute|second)s?)?!?""",
        RegexOption.IGNORE_CASE,
    )

    private val INSTANT_SOLD_REGEX = Regex(
        """^\[Bazaar\]\s+Sold\s+([0-9,]+)x\s+(.+?)\s+for\s+([0-9,]+(?:\.[0-9]+)?)\s+coins!$""",
        RegexOption.IGNORE_CASE,
    )

    private val CLAIMING_PROGRESS_REGEX = Regex(
        """^\[Bazaar\]\s+Claiming orders?\.\.\.$""",
        RegexOption.IGNORE_CASE,
    )

    private val CANCELLING_PROGRESS_REGEX = Regex(
        """^\[Bazaar\]\s+Cancelling orders?\.\.\.$""",
        RegexOption.IGNORE_CASE,
    )

    private val ALREADY_CANCELLED_REGEX = Regex(
        """^\[Bazaar\]\s+Apparently,\s+this order is already cancelled!.*$""",
        RegexOption.IGNORE_CASE,
    )

    private val NOTHING_TO_CLAIM_REGEX = Regex(
        """^\[Bazaar\]\s+Somehow,\s+there was nothing to claim!$""",
        RegexOption.IGNORE_CASE,
    )

    private val ERROR_CLAIMING_ORDER_REGEX = Regex(
        """^\[Bazaar\]\s+There was an error claiming that order!$""",
        RegexOption.IGNORE_CASE,
    )

    private val MAX_ORDERS_REACHED_REGEX = Regex(
        """^\[Bazaar\]\s+You reached your maximum of\s+(\d+)\s+Bazaar orders!$""",
        RegexOption.IGNORE_CASE,
    )

    private val SERVER_TOO_LAGGY_REGEX = Regex(
        """^\[Bazaar\]\s+This server is too laggy to use the Bazaar.*$""",
        RegexOption.IGNORE_CASE,
    )

    private val PRICE_REJECTED_REGEX = Regex(
        """^\[Bazaar\]\s+This price doesn.t work\.?$""",
        RegexOption.IGNORE_CASE,
    )

    private val IGNORED_PROGRESS_AND_INSTANT_REGEX = Regex(
        """^\[Bazaar\]\s+(?:Claiming orders?\.\.\.|Cancelling order\.\.\.|Submitting buy order\.\.\.|Submitting sell offer\.\.\.|Putting goods in escrow\.\.\.|Executing instant buy\.\.\.|Executing instant sell\.\.\.|Please try again later!|Couldn't find any buyers for .+?[!.]?|Bought\s+[0-9,]+x\s+.+?\s+for\s+[0-9,]+(?:\.[0-9]+)?\s+coins!)$""",
        RegexOption.IGNORE_CASE,
    )

    // UNCONFIRMED: not captured in workspace logs yet.
    private val NOT_ENOUGH_COINS_REGEX = Regex(
        """^\[Bazaar\].*(?:not enough coins|do not have enough coins|don't have enough coins|cannot afford)""",
        RegexOption.IGNORE_CASE,
    )

    // UNCONFIRMED: not captured in workspace logs yet.
    private val DAILY_LIMIT_REGEX = Regex(
        """^\[Bazaar\].*(?:daily\s+bazaar\s+limit|daily\s+limit|15\s*billion.*limit)""",
        RegexOption.IGNORE_CASE,
    )

    /** Returns true if the controller should forward this game chat line to [BazaarAutomationEngine.onChatMessage]. */
    fun shouldForwardToEngine(rawMessage: String): Boolean {
        val clean = TextSanitizer.vanillaChatText(rawMessage).trim()
        if (clean.isEmpty() || ServerSafetyDetector.isPlayerChatMessage(clean)) return false
        return clean.startsWith("[Bazaar]", ignoreCase = true) ||
            ServerSafetyDetector.detectPauseReason(clean) != null
    }

    /** Returns true if this line is Hypixel's `[Bazaar] Claiming order(s)...` in-flight acknowledgement. */
    fun isClaimingProgress(rawMessage: String): Boolean {
        val clean = TextSanitizer.vanillaChatText(rawMessage).trim()
        if (!clean.startsWith("[Bazaar]", ignoreCase = true)) return false
        val withoutRepeat = REPEAT_SUFFIX_REGEX.replace(clean, "").trim()
        val normalized = TRAILING_BRACKET_TAG_REGEX.replace(withoutRepeat, "").trim()
        return CLAIMING_PROGRESS_REGEX.matches(normalized)
    }

    /** Returns true if this line is Hypixel's `[Bazaar] Cancelling order...` in-flight acknowledgement. */
    fun isCancellingProgress(rawMessage: String): Boolean {
        val clean = TextSanitizer.vanillaChatText(rawMessage).trim()
        if (!clean.startsWith("[Bazaar]", ignoreCase = true)) return false
        val withoutRepeat = REPEAT_SUFFIX_REGEX.replace(clean, "").trim()
        val normalized = TRAILING_BRACKET_TAG_REGEX.replace(withoutRepeat, "").trim()
        return CANCELLING_PROGRESS_REGEX.matches(normalized)
    }

    /**
     * Parses a `[Bazaar]` chat line into a typed [BazaarChatEvent], or returns null for non-`[Bazaar]` lines.
     */
    fun parse(rawMessage: String): BazaarChatEvent? {
        val clean = TextSanitizer.vanillaChatText(rawMessage).trim()
        if (!clean.startsWith("[Bazaar]", ignoreCase = true)) return null
        val withoutRepeat = REPEAT_SUFFIX_REGEX.replace(clean, "").trim()
        val normalized = TRAILING_BRACKET_TAG_REGEX.replace(withoutRepeat, "").trim()

        if (NOTHING_TO_CLAIM_REGEX.matches(normalized)) {
            return BazaarChatEvent.ClaimError(normalized, nothingToClaim = true)
        }
        if (ERROR_CLAIMING_ORDER_REGEX.matches(normalized)) {
            return BazaarChatEvent.ClaimError(normalized, nothingToClaim = false)
        }
        MAX_ORDERS_REACHED_REGEX.matchEntire(normalized)?.let { m ->
            val limit = m.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: return BazaarChatEvent.Unrecognized(normalized)
            return BazaarChatEvent.MaxOrdersReached(limit)
        }
        if (SERVER_TOO_LAGGY_REGEX.matches(normalized)) {
            return BazaarChatEvent.ServerTooLaggy(normalized)
        }
        if (PRICE_REJECTED_REGEX.matches(normalized)) {
            return BazaarChatEvent.PriceRejected(normalized)
        }
        if (ALREADY_CANCELLED_REGEX.matches(normalized)) {
            return BazaarChatEvent.AlreadyCancelled(normalized)
        }
        if (IGNORED_PROGRESS_AND_INSTANT_REGEX.matches(normalized)) {
            return BazaarChatEvent.Ignored
        }
        ORDER_SETUP_REGEX.matchEntire(normalized)?.let { m ->
            val side = if (m.groupValues[1].startsWith("Buy", ignoreCase = true)) "BUY" else "SELL"
            val qty = parseInt(m.groupValues[2]) ?: return BazaarChatEvent.Unrecognized(normalized)
            val item = m.groupValues[3].trim()
            val coins = parseDouble(m.groupValues[4]) ?: return BazaarChatEvent.Unrecognized(normalized)
            return BazaarChatEvent.OrderSetup(side, qty, item, coins)
        }
        ORDER_FILLED_REGEX.matchEntire(normalized)?.let { m ->
            val side = if (m.groupValues[1].startsWith("Buy", ignoreCase = true)) "BUY" else "SELL"
            val qty = parseInt(m.groupValues[2]) ?: return BazaarChatEvent.Unrecognized(normalized)
            val item = m.groupValues[3].trim()
            return BazaarChatEvent.OrderFilled(side, qty, item)
        }
        BUY_CLAIMED_REGEX.matchEntire(normalized)?.let { m ->
            val qty = parseInt(m.groupValues[1]) ?: return BazaarChatEvent.Unrecognized(normalized)
            val item = m.groupValues[2].trim()
            val totalCoins = parseDouble(m.groupValues[3]) ?: return BazaarChatEvent.Unrecognized(normalized)
            val unitPrice = parseDouble(m.groupValues[4]) ?: return BazaarChatEvent.Unrecognized(normalized)
            return BazaarChatEvent.BuyClaimed(qty, item, totalCoins, unitPrice)
        }
        SELL_CLAIMED_REGEX.matchEntire(normalized)?.let { m ->
            val totalNetCoins = parseDouble(m.groupValues[1]) ?: return BazaarChatEvent.Unrecognized(normalized)
            val qty = parseInt(m.groupValues[2]) ?: return BazaarChatEvent.Unrecognized(normalized)
            val item = m.groupValues[3].trim()
            val grossUnitPrice = parseDouble(m.groupValues[4]) ?: return BazaarChatEvent.Unrecognized(normalized)
            return BazaarChatEvent.SellClaimed(totalNetCoins, qty, item, grossUnitPrice)
        }
        BUY_CANCELLED_REGEX.matchEntire(normalized)?.let { m ->
            val refund = parseDouble(m.groupValues[1]) ?: return BazaarChatEvent.Unrecognized(normalized)
            return BazaarChatEvent.BuyCancelled(refund)
        }
        SELL_CANCELLED_REGEX.matchEntire(normalized)?.let { m ->
            val qty = parseInt(m.groupValues[1]) ?: return BazaarChatEvent.Unrecognized(normalized)
            val item = m.groupValues[2].trim()
            return BazaarChatEvent.SellCancelled(qty, item)
        }
        INSTANT_SOLD_REGEX.matchEntire(normalized)?.let { m ->
            val qty = parseInt(m.groupValues[1]) ?: return BazaarChatEvent.Unrecognized(normalized)
            val item = m.groupValues[2].trim()
            val totalCoins = parseDouble(m.groupValues[3]) ?: return BazaarChatEvent.Unrecognized(normalized)
            return BazaarChatEvent.InstantSold(qty, item, totalCoins)
        }
        if (GOODS_TO_CLAIM_REGEX.matches(normalized)) {
            return BazaarChatEvent.GoodsToClaim
        }
        ORDER_COOLDOWN_REGEX.find(normalized)?.let { m ->
            val amount = m.groupValues[1].toLongOrNull()
            val unit = m.groupValues[2].lowercase(Locale.ROOT)
            val waitMs = when {
                amount == null -> ONE_MINUTE_COOLDOWN_MS
                unit.startsWith("min") -> maxOf(ONE_MINUTE_COOLDOWN_MS, amount * 60_000L + 2_000L)
                else -> (amount * 1_000L).coerceAtLeast(1_000L)
            }
            return BazaarChatEvent.OrderCooldown(waitMs)
        }
        if (DAILY_LIMIT_REGEX.containsMatchIn(normalized)) {
            return BazaarChatEvent.DailyLimitReached
        }
        if (NOT_ENOUGH_COINS_REGEX.containsMatchIn(normalized)) {
            return BazaarChatEvent.NotEnoughCoins(normalized)
        }
        return BazaarChatEvent.Unrecognized(normalized)
    }

    private fun parseInt(raw: String): Int? =
        raw.replace(",", "").toIntOrNull()?.takeIf { it > 0 }

    private fun parseDouble(raw: String): Double? =
        raw.replace(",", "").toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
}
