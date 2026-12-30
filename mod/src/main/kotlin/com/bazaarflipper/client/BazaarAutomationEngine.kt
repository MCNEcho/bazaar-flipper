package com.bazaarflipper.client

import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.engine.UnstackableItems
import com.bazaarflipper.market.BazaarCatalogResolver
import com.bazaarflipper.market.GardenMutations
import com.bazaarflipper.market.GuiBazaarMarketSource
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

enum class AutomationMode {
    IDLE,
    SWITCH_ADVANCED,
    BUY_ORDER,
    SELL_OFFER,
    MANAGE_ORDERS,
    AUTO_FLIP,
    SELL_THEM_OFF,
}

sealed interface AutomationAction {
    data object None : AutomationAction
    data class SendCommand(val command: String) : AutomationAction
    data class ClickSlot(
        val containerId: Int,
        val slotIndex: Int,
        val button: Int = 0,
        val shift: Boolean = false,
        val reason: String,
    ) : AutomationAction

    data class TypeSignAndSubmit(val text: String, val reason: String) : AutomationAction
    data object CloseScreen : AutomationAction
    data class Completed(val summary: String) : AutomationAction
    data class Aborted(val reason: String, val closeScreen: Boolean = false) : AutomationAction
}

data class AutomationStatus(
    val mode: AutomationMode,
    val step: String,
    val activeOrdersCount: Int,
    val lastMessage: String,
    val cooldownRemainingSec: Int = 0,
    val dailyLimitPaused: Boolean = false,
    val paused: Boolean = false,
    val thinkRemainingSec: Int = 0,
    val marketDataStale: Boolean = false,
)

object ServerSafetyDetector {
    private val SAFETY_PATTERNS = listOf(
        "evacuating to hub",
        "game update",
        "scheduled reboot",
        "server will restart",
        "you were spawned in limbo",
        "an exception occurred in your connection",
        "sending to server",
    )

    private val CHANNEL_CHAT_REGEX = Regex(
        """^(?:(?:guild|officer|party|co-op|coop)\s*>|(?:from|to)\s+(?:\[[^\]]+\]\s*)*[A-Za-z0-9_]{1,16}\s*:)""",
        RegexOption.IGNORE_CASE,
    )

    private val PLAYER_CHAT_COLON_REGEX = Regex(
        """^(?:(?:[^\w:\s]+\s*)*(?:\[[^\]]+\]\s*)*)?[A-Za-z0-9_]{1,16}(?:\s*\[[^\]]+\])?\s*:""",
    )

    fun isPlayerChatMessage(rawMessage: String): Boolean {
        val clean = TextSanitizer.vanillaChatText(rawMessage).trim()
        if (clean.isEmpty()) return false
        if (CHANNEL_CHAT_REGEX.containsMatchIn(clean)) return true
        val colonIdx = clean.indexOf(':')
        if (colonIdx <= 0) return false
        val prefix = clean.substring(0, colonIdx).trim()
        if (prefix.startsWith("[Bazaar]", ignoreCase = true) ||
            prefix.startsWith("[Important]", ignoreCase = true) ||
            prefix.equals("Escrow", ignoreCase = true)
        ) {
            return false
        }
        return PLAYER_CHAT_COLON_REGEX.containsMatchIn(clean)
    }

    fun detectPauseReason(rawMessage: String): String? {
        val clean = TextSanitizer.vanillaChatText(rawMessage)
        if (isPlayerChatMessage(clean)) return null
        val lower = clean.lowercase(Locale.ROOT)
        val matched = SAFETY_PATTERNS.firstOrNull { lower.contains(it) } ?: return null
        return "Server safety auto-pause ($matched)"
    }
}

class BazaarAutomationEngine(
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val actionDelayMsProvider: () -> Long = { 350L },
    private val maxOrderBudgetProvider: () -> Double = { 50_000_000.0 },
    private val maxActiveOrdersProvider: () -> Int = { 14 },
    private val stuckTimeoutMs: Long = DEFAULT_STUCK_TIMEOUT_MS,
    private val cooldownBackoffMs: Long = DEFAULT_COOLDOWN_BACKOFF_MS,
    private val navigationModeProvider: () -> BazaarNavigationMode = { BazaarNavigationMode.SEARCH_SIGN },
    private val routeIndex: BazaarRouteIndex = BazaarRouteIndex.defaultInstance(),
    private val livePurseProvider: () -> Double? = { null },
    private val requireLivePurseProvider: () -> Boolean = { false },
    private val requireVerifiedBazaarCatalogProvider: () -> Boolean = { true },
    private val excludeGardenMutationsProvider: () -> Boolean = { true },
    private val freeInventorySlotsProvider: () -> Int = { UnstackableItems.MAIN_INVENTORY_SIZE },
    private val confirmTolerancePercentProvider: () -> Double = { 10.0 },
    private val minOrderAgeBeforeCancelSecProvider: () -> Long = { 300L },
    private val outbidRelistCooldownSecProvider: () -> Long = { 20L },
    private val useFlipOrderOnFullFillProvider: () -> Boolean = { false },
    private val thinkPauseEnabledProvider: () -> Boolean = { false },
    private val thinkPauseRangeMsProvider: () -> LongRange = { 2_000L..4_000L },
    private val orderCancelMinutesPerMillionProvider: () -> Double = { 15.0 },
    private val cancelSuppressSecProvider: () -> Long = { 30L },
    private val marketTopPriceProvider: (side: String, itemName: String) -> Double? = { _, _ -> null },
    private val heldSellItemProvider: () -> String? = { null },
    private val dailyLimitRemainingProvider: () -> Double = { Double.MAX_VALUE },
    private val taxRateProvider: () -> Double = { 0.0125 },
    private val maxRelistLossPercentProvider: () -> Double = { 5.0 },
    private val maxActiveOrdersPerItemProvider: () -> Int = { 1 },
    private val maxSingleItemPursePercentProvider: () -> Double = { 25.0 },
    private val maxPricePerItemProvider: () -> Double = { 0.0 },
    private val orderSizeLimitProvider: () -> Int = { MAX_ORDER_QTY },
    private val marketDataStaleProvider: () -> Boolean = { false },
    private val itemQuoteFreshProvider: (itemName: String) -> Boolean = { true },
    private val itemCostBasisProvider: (itemName: String) -> Double? = { null },
    private val inventoryItemCountProvider: ((itemName: String) -> Int)? = null,
    private val onNotification: (level: String, message: String) -> Unit = { _, _ -> },
    private val onTradeVolumeRecorded: (Double) -> Unit = {},
    private val onTradeVolumeReverted: (Double) -> Unit = {},
    private val onOrderFilledOrFlipped: ((side: String, itemName: String, quantity: Int, unitPrice: Double) -> Unit)? = null,
    val orderTracker: BazaarOrderTracker = BazaarOrderTracker(clockMs),
) {
    private data class PendingSellItem(
        val itemName: String,
        val quantity: Int,
        val usePartialRightClick: Boolean,
    )

    private data class RelistRequest(
        val itemName: String,
        val quantity: Int,
    )

    private data class PendingFlipRecord(
        val itemName: String,
        val quantity: Int,
        val buyUnitPrice: Double,
    )

    private data class PendingInventoryVerification(
        val itemName: String,
        val quantity: Int,
        val beforeCount: Int,
        val usePartialRightClick: Boolean,
        val recordedAtMs: Long,
    )

    private data class ClaimOrderSignature(
        val side: String,
        val itemSlug: String,
        val orderAmount: Int?,
        val pricePerUnit: Double?,
    ) {
        companion object {
            fun from(entry: ActiveOrderEntry): ClaimOrderSignature = ClaimOrderSignature(
                side = entry.side.uppercase(Locale.ROOT),
                itemSlug = GuiBazaarMarketSource.normalizeItemId(entry.itemName),
                orderAmount = entry.orderAmount,
                pricePerUnit = entry.pricePerUnit,
            )
        }
    }

    private data class PendingClaimItem(
        val signature: ClaimOrderSignature,
        val side: String,
        val itemName: String,
        val pricePerUnit: Double,
        val unclaimedUnits: Int,
        val totalUnclaimedForSignature: Int,
        val isFullFill: Boolean,
        val queueInventorySellAfterClaim: Boolean,
        val usePartialRightClick: Boolean,
        val beforeInventoryCount: Int?,
        val clickedAtMs: Long,
    )

    private data class PendingSubmitVerification(
        val side: String,
        val itemName: String,
        val slug: String,
        val quantity: Int,
        val customPrice: Double?,
        val expectedRefPrice: Double?,
        val expectedExitPrice: Double?,
        val usePartialRightClick: Boolean,
        val recordedVolumeCoins: Double,
        val addedOrderCoins: Double,
        val incrementedActiveOrders: Boolean,
        val wasInOrderIds: Boolean,
        val wasInSideIds: Boolean,
        val wasWaitingForFlip: Boolean,
        val previousTrackedOrder: TrackedOrder?,
        val expectedCountAfterPlace: Int,
        val confirmClickedAtMs: Long,
        val retryCount: Int = 0,
        var confirmedBySuccessChat: Boolean = false,
        var needsManageVerify: Boolean = false,
    )

    companion object {
        const val DEFAULT_STUCK_TIMEOUT_MS = 15_000L
        const val DEFAULT_COOLDOWN_BACKOFF_MS = 3_000L
        const val ONE_MINUTE_COOLDOWN_BACKOFF_MS = 62_000L
        const val ORDER_TRANSACTION_DELAY_MS = 1_100L
        const val CONFIRM_WAIT_TIMEOUT_MS = 3_000L
        const val SACKS_VERIFY_TIMEOUT_MS = 1_500L
        const val LAG_BACKOFF_MS = 5_000L
        const val STOP_LOSS_HOLD_MS = 120_000L
        const val MAX_ORDER_QTY = 71_680
        const val MAX_CONSECUTIVE_CONFIRM_SKIPS = 5
        const val CONFIRM_BUDGET_HEADROOM = 0.98
        private val COOLDOWN_MIN_REGEX = Regex("""(\d+)\s*(?:min|minute|minutes|m)\b""", RegexOption.IGNORE_CASE)
        private val COOLDOWN_SEC_REGEX = Regex("""(\d+)\s*(?:sec|second|seconds|s)\b""", RegexOption.IGNORE_CASE)
        private val FLIP_TOP_OFFER_REGEX = Regex(
            """(?:top offer|sell offer|price per unit|unit price)[^0-9]*([0-9,]+(?:\.[0-9]+)?)""",
            RegexOption.IGNORE_CASE,
        )
        private val DAILY_LIMIT_SERVER_REGEX = Regex(
            """^(?:\[bazaar\]\s*)?(?:you(?:'ve|\s+have)?\s+reached\s+(?:the|your)\s+daily\s+(?:bazaar\s+)?limit|daily\s+bazaar\s+limit\s+reached|you\s+cannot\s+.*daily\s+(?:bazaar\s+)?limit)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val ORDER_SETUP_SUCCESS_REGEX = Regex(
            """^(?:\[bazaar\]\s*)?(?:buy\s+order\s+setup|sell\s+offer\s+setup|order\s+flipped)\b""",
            RegexOption.IGNORE_CASE,
        )

        private fun utcDateString(epochMs: Long): String =
            Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC).toLocalDate().toString()

        internal fun formatPriceForSign(price: Double): String =
            TextSanitizer.formatSignPrice(price)

        internal fun parseTopOfferFromLore(lore: List<String>): Double? {
            for (line in lore) {
                val match = FLIP_TOP_OFFER_REGEX.find(line) ?: continue
                val parsed = GuiBazaarMarketSource.parseCompactNumber(match.groupValues[1])
                if (parsed != null && parsed > 0.0) return parsed
            }
            return null
        }
    }

    private enum class Step {
        OPEN_BZ,
        CHECK_MODE,
        WAIT_SETTINGS_BACK,
        MENU_STEP,
        SEARCH_SIGN,
        SELECT_PRODUCT,
        ITEM_OPEN_BUY,
        BUY_PICK_QTY,
        BUY_QTY_SIGN,
        BUY_PICK_PRICE,
        BUY_PRICE_SIGN,
        BUY_CONFIRM,
        ITEM_OPEN_SELL,
        SELL_PICK_PRICE,
        SELL_PRICE_SIGN,
        SELL_CONFIRM,
        AWAIT_SUBMIT,
        OPEN_MANAGE,
        INSPECT_MANAGE,
        CANCEL_ORDER_OPTIONS,
        FLIP_ORDER_OPTIONS,
    }

    var mode: AutomationMode = AutomationMode.IDLE
        private set

    var activeOrdersCount: Int = 0
        private set

    var lastMessage: String = "Idle"
        private set

    private var step: Step = Step.OPEN_BZ
    private var targetItemName: String = ""
    private var targetQuantity: Int = 0
    private var targetCustomPrice: Double? = null
    private var expectedReferencePrice: Double? = null
    private var expectedExitSellPrice: Double? = null
    private var autoPortfolioProvider: ((activeItemIds: Set<String>) -> List<FlipCandidate>)? = null

    private var activeNavMode: BazaarNavigationMode = BazaarNavigationMode.SEARCH_SIGN
    private var menuRoute: List<String> = emptyList()
    private var menuRouteIndex: Int = 0
    private var pendingCancelOrder: ActiveOrderEntry? = null
    private var pendingCancelDecision: CancelDecision? = null
    private var pendingPartialClaimAndCancel: ActiveOrderEntry? = null
    private var pendingPartialClaimAtMs: Long = 0L
    private var pendingFlipOrder: ActiveOrderEntry? = null
    private var pendingFlipRecord: PendingFlipRecord? = null
    private var pendingInventoryCheck: PendingInventoryVerification? = null
    private var relistAfterCancel: RelistRequest? = null
    private val activeOrderItemIds = LinkedHashSet<String>()
    private val activeBuyItemIds = LinkedHashSet<String>()
    private val activeSellItemIds = LinkedHashSet<String>()
    private val activeOrderCountsByItem = LinkedHashMap<String, Int>()
    private val activeSideItemCounts = LinkedHashMap<Pair<String, String>, Int>()
    private val activeOrderCoinsByItem = LinkedHashMap<String, Double>()
    private val stopLossHeldUntilMs = LinkedHashMap<String, Long>()
    private val pendingSellItems = ArrayDeque<PendingSellItem>()
    private val flipFallbackItemIds = HashSet<String>()
    private var activeSellPartialRightClick: Boolean = false
    private var waitingForFlipResult: Boolean = false
    private var pendingInventorySellItem: String? = null
    private var consecutiveCooldownWarnings: Int = 0
    private var consecutiveConfirmSkips: Int = 0
    private var currentSubmitRetryCount: Int = 0
    private var dailyLimitHitUtcDate: String? = null
    private var pendingClaims: List<PendingClaimItem> = emptyList()
    private var lastManageOrdersActiveOrders: List<ActiveOrderEntry> = emptyList()
    private val confirmSellSuppressedUntilMs = LinkedHashMap<String, Long>()
    private var pendingSubmitVerification: PendingSubmitVerification? = null
    private var pendingChatSkipSide: String? = null
    private var pendingChatSkipReason: String? = null
    private var confirmClicked: Boolean = false
    private var paused: Boolean = false
    private var thinkUntilMs: Long = 0L
    private val thinkRandom = java.util.Random(42L)

    private var lastActionAtMs: Long = 0L
    private var lastProgressAtMs: Long = 0L
    private var backoffUntilMs: Long = 0L
    private var switchedFromMainCategory: Boolean = false
    private var openedBzCommandSent: Boolean = false
    private var submitSent: Boolean = false
    private var autoNextMode: AutomationMode? = null
    private var lastManageOrdersSweepMs: Long = 0L
    private var needsManageOrdersSweep: Boolean = false
    private var urgentFillPending: Boolean = false
    private var orderTxnWaitUntilMs: Long = 0L

    fun status(): AutomationStatus {
        val now = clockMs()
        val cooldownSec = if (now < backoffUntilMs) {
            ((backoffUntilMs - now + 999L) / 1_000L).toInt()
        } else {
            0
        }
        val thinkSec = if (!paused && now < thinkUntilMs) {
            ((thinkUntilMs - now + 999L) / 1_000L).toInt()
        } else {
            0
        }
        val dailyPaused = isDailyLimitChatActive(now) || dailyLimitRemainingProvider() <= 0.0
        return AutomationStatus(
            mode = mode,
            step = step.name,
            activeOrdersCount = activeOrdersCount,
            lastMessage = lastMessage,
            cooldownRemainingSec = cooldownSec,
            dailyLimitPaused = dailyPaused,
            paused = paused,
            thinkRemainingSec = thinkSec,
            marketDataStale = marketDataStaleProvider(),
        )
    }

    private fun isDailyLimitChatActive(now: Long = clockMs()): Boolean {
        val hitDate = dailyLimitHitUtcDate ?: return false
        if (utcDateString(now) != hitDate) {
            dailyLimitHitUtcDate = null
            return false
        }
        return true
    }

    fun isRunning(): Boolean = mode != AutomationMode.IDLE

    fun isPaused(): Boolean = paused

    fun activeSellItemIds(): Set<String> = LinkedHashSet(activeSellItemIds)

    fun isSellTemporarilyBlocked(itemName: String): Boolean {
        val now = clockMs()
        return isStopLossHeld(itemName, now) || isConfirmSellSuppressed(itemName, now)
    }

    fun isUrgentFillPending(): Boolean = urgentFillPending

    fun notifyBackgroundOutbid() {
        needsManageOrdersSweep = true
    }

    fun triggerUrgentManageSweep() {
        if (!isRunning() || paused || mode != AutomationMode.AUTO_FLIP) return
        val canInterrupt = thinkUntilMs > 0L ||
            (autoNextMode == AutomationMode.MANAGE_ORDERS && step == Step.OPEN_MANAGE) ||
            (autoNextMode == AutomationMode.BUY_ORDER && step == Step.OPEN_BZ && !openedBzCommandSent)
        if (!canInterrupt) return
        thinkUntilMs = 0L
        autoNextMode = AutomationMode.MANAGE_ORDERS
        step = Step.OPEN_MANAGE
        lastProgressAtMs = maxOf(lastProgressAtMs, clockMs())
    }

    fun pause(reason: String = "Paused") {
        if (!isRunning()) return
        paused = true
        lastMessage = reason
    }

    fun resume() {
        if (!paused) return
        paused = false
        lastProgressAtMs = clockMs()
        lastMessage = "Resumed"
    }

    fun togglePause(): Boolean {
        if (!isRunning()) return false
        if (paused) resume() else pause()
        return paused
    }

    fun nextThinkPauseMs(): Long {
        val range = thinkPauseRangeMsProvider()
        val minMs = range.first.coerceAtLeast(0L)
        val maxMs = range.last.coerceAtLeast(minMs)
        if (maxMs == minMs) return minMs
        val span = (maxMs - minMs + 1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return minMs + thinkRandom.nextInt(span).toLong()
    }

    fun updateActiveOrdersCount(count: Int) {
        activeOrdersCount = count.coerceAtLeast(0)
    }

    fun startSwitchToAdvanced() {
        val now = clockMs()
        mode = AutomationMode.SWITCH_ADVANCED
        step = Step.CHECK_MODE
        resetTransientState(now)
        lastMessage = "Switching Bazaar to Advanced Mode"
    }

    fun startBuyOrder(itemName: String, quantity: Int, customUnitPrice: Double? = null): String? {
        val sanitizedName = TextSanitizer.vanillaChatText(itemName)
        if (sanitizedName.isBlank()) return "Item name cannot be blank"
        if (quantity !in 1..MAX_ORDER_QTY) return "Quantity must be between 1 and $MAX_ORDER_QTY"
        val maxQtyLimit = orderSizeLimitProvider().coerceIn(1, MAX_ORDER_QTY)
        if (quantity > maxQtyLimit) return "Quantity $quantity exceeds orderSizeLimit ($maxQtyLimit)"
        if (excludeGardenMutationsProvider() && GardenMutations.isGardenMutation(sanitizedName, sanitizedName)) {
            return "Refused Garden Mutation '$sanitizedName' (excludeGardenMutations enabled)"
        }
        if (requireVerifiedBazaarCatalogProvider() && BazaarCatalogResolver(routeIndex).resolve(sanitizedName, sanitizedName) == null) {
            return "Refused unverified non-Bazaar item '$sanitizedName' (requireVerifiedBazaarCatalog enabled)"
        }

        val unstackable = UnstackableItems.isUnstackableItem(sanitizedName)
        val cappedQty = UnstackableItems.capQuantityForInventory(
            requestedQty = quantity,
            freeSlots = freeInventorySlotsProvider(),
            unstackable = unstackable,
        )
        if (cappedQty <= 0) {
            return "No free main inventory slots for unstackable item '$sanitizedName'"
        }

        val livePurse = livePurseProvider()
        if (requireLivePurseProvider() && livePurse == null) {
            lastMessage = "Paused: live scoreboard purse unavailable"
            return "Live scoreboard purse unavailable; auto-buy paused"
        }

        val now = clockMs()
        val remainingDaily = dailyLimitRemainingProvider()
        if (isDailyLimitChatActive(now) || remainingDaily <= 0.0) {
            lastMessage = "Daily Bazaar limit reached"
            return "Daily Bazaar limit reached; new buy orders paused"
        }

        val effectiveBudget = livePurse?.let { min(maxOrderBudgetProvider(), it) } ?: maxOrderBudgetProvider()
        val maxPrice = maxPricePerItemProvider().takeIf { it.isFinite() && it > 0.0 }
        val estimatedUnitPrice: Double? = if (customUnitPrice != null) {
            if (!customUnitPrice.isFinite() || customUnitPrice <= 0.0) {
                return "Unit price must be positive"
            }
            customUnitPrice
        } else if (!marketDataStaleProvider()) {
            marketTopPriceProvider("BUY", sanitizedName)
                ?.takeIf { it.isFinite() && it > 0.0 }
                ?.let { it + 0.1 }
        } else {
            null
        }

        if (estimatedUnitPrice != null) {
            if (maxPrice != null && estimatedUnitPrice > maxPrice) {
                return "Unit price $estimatedUnitPrice exceeds maxPricePerItem ($maxPrice)"
            }
            val totalCost = estimatedUnitPrice * cappedQty
            if (totalCost > effectiveBudget) {
                return "Order cost $totalCost exceeds maxOrderBudgetCoins ($effectiveBudget)"
            }
            if (totalCost > remainingDaily) {
                lastMessage = "Daily Bazaar limit reached"
                return "Order cost $totalCost exceeds remaining daily Bazaar limit ($remainingDaily)"
            }
            checkSingleItemExposure(sanitizedName, totalCost, livePurse)?.let { exposureErr ->
                lastMessage = exposureErr
                return exposureErr
            }
        } else {
            checkSingleItemExposure(sanitizedName, 0.0, livePurse)?.let { exposureErr ->
                lastMessage = exposureErr
                return exposureErr
            }
        }

        mode = AutomationMode.BUY_ORDER
        targetItemName = sanitizedName
        targetQuantity = cappedQty
        targetCustomPrice = customUnitPrice
        expectedReferencePrice = estimatedUnitPrice
        expectedExitSellPrice = null
        prepareNavigation()
        resetTransientState(now)
        lastMessage = "Buy order: ${targetQuantity}x $targetItemName"
        return null
    }

    fun startSellOffer(itemName: String, customUnitPrice: Double? = null): String? {
        val sanitizedName = TextSanitizer.vanillaChatText(itemName)
        if (sanitizedName.isBlank()) return "Item name cannot be blank"
        if (customUnitPrice != null && (!customUnitPrice.isFinite() || customUnitPrice <= 0.0)) {
            return "Unit price must be positive"
        }
        val now = clockMs()
        mode = AutomationMode.SELL_OFFER
        targetItemName = sanitizedName
        targetQuantity = 0
        targetCustomPrice = customUnitPrice
        expectedReferencePrice = customUnitPrice
        expectedExitSellPrice = null
        prepareNavigation()
        resetTransientState(now)
        lastMessage = "Sell offer: $targetItemName"
        return null
    }

    fun startManageOrders() {
        val now = clockMs()
        mode = AutomationMode.MANAGE_ORDERS
        step = Step.OPEN_MANAGE
        resetTransientState(now)
        lastMessage = "Managing Bazaar orders"
    }

    fun startAutoFlip(candidateProvider: () -> FlipCandidate?) {
        startAutoFlipPortfolio { _ -> listOfNotNull(candidateProvider()) }
    }

    fun startAutoFlipPortfolio(candidatesProvider: (activeItemIds: Set<String>) -> List<FlipCandidate>) {
        val now = clockMs()
        mode = AutomationMode.AUTO_FLIP
        autoPortfolioProvider = candidatesProvider
        autoNextMode = AutomationMode.MANAGE_ORDERS
        step = Step.OPEN_MANAGE
        resetTransientState(now)
        lastMessage = "Auto-flip loop started"
    }

    fun startSellThemOff() {
        val now = clockMs()
        mode = AutomationMode.SELL_THEM_OFF
        autoPortfolioProvider = null
        autoNextMode = AutomationMode.MANAGE_ORDERS
        step = Step.OPEN_MANAGE
        resetTransientState(now)
        lastMessage = "Unwinding open buy orders and selling held items"
    }

    fun stop(reason: String = "Emergency stop", closeScreen: Boolean = false): AutomationAction.Aborted {
        mode = AutomationMode.IDLE
        step = Step.OPEN_BZ
        autoPortfolioProvider = null
        autoNextMode = null
        pendingCancelOrder = null
        pendingCancelDecision = null
        pendingPartialClaimAndCancel = null
        pendingPartialClaimAtMs = 0L
        pendingFlipOrder = null
        pendingFlipRecord = null
        pendingInventoryCheck = null
        relistAfterCancel = null
        stopLossHeldUntilMs.clear()
        pendingClaims = emptyList()
        lastManageOrdersActiveOrders = emptyList()
        confirmSellSuppressedUntilMs.clear()
        pendingSubmitVerification = null
        pendingChatSkipSide = null
        pendingChatSkipReason = null
        confirmClicked = false
        dailyLimitHitUtcDate = null
        pendingSellItems.clear()
        flipFallbackItemIds.clear()
        activeSellPartialRightClick = false
        waitingForFlipResult = false
        pendingInventorySellItem = null
        targetCustomPrice = null
        expectedReferencePrice = null
        expectedExitSellPrice = null
        consecutiveCooldownWarnings = 0
        consecutiveConfirmSkips = 0
        currentSubmitRetryCount = 0
        paused = false
        thinkUntilMs = 0L
        menuRoute = emptyList()
        menuRouteIndex = 0
        switchedFromMainCategory = false
        openedBzCommandSent = false
        submitSent = false
        lastManageOrdersSweepMs = 0L
        needsManageOrdersSweep = false
        urgentFillPending = false
        orderTxnWaitUntilMs = 0L
        backoffUntilMs = 0L
        lastMessage = reason
        return AutomationAction.Aborted(reason, closeScreen = closeScreen)
    }

    fun onChatMessage(message: String) {
        val clean = TextSanitizer.vanillaChatText(message)
        if (ServerSafetyDetector.isPlayerChatMessage(clean)) {
            return
        }
        val lower = clean.lowercase(Locale.ROOT)
        val now = clockMs()
        ServerSafetyDetector.detectPauseReason(clean)?.let { reason ->
            if (isRunning()) {
                pause(reason)
                onNotification("WARN", reason)
            }
            return
        }
        if (ORDER_SETUP_SUCCESS_REGEX.containsMatchIn(clean)) {
            pendingSubmitVerification?.let { it.confirmedBySuccessChat = true }
            return
        }
        if (DAILY_LIMIT_SERVER_REGEX.containsMatchIn(clean)) {
            dailyLimitHitUtcDate = utcDateString(now)
            lastMessage = "Paused: Daily Bazaar limit reached"
            return
        }
        if (lower.contains("too laggy to use the bazaar") || lower.contains("too laggy") || lower.contains("escrow")) {
            backoffUntilMs = maxOf(backoffUntilMs, now + LAG_BACKOFF_MS)
            lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
            if (confirmClicked) {
                pendingSubmitVerification?.needsManageVerify = true
            }
            lastMessage = "Bazaar lag/escrow backoff (${LAG_BACKOFF_MS / 1_000L}s)"
            return
        }
        val isBuyFill = lower.contains("your buy order") && lower.contains("filled")
        val isAnyFill = lower.contains("was filled") ||
            ((lower.contains("your buy order for") || lower.contains("your sell offer for")) && lower.contains("filled"))
        if (isAnyFill) {
            needsManageOrdersSweep = true
            thinkUntilMs = 0L
            if (isBuyFill || (lower.contains("was filled") && !lower.contains("sell offer"))) {
                urgentFillPending = true
            }
        }
        val isRateLimit = lower.contains("placing orders too fast") ||
            lower.contains("claiming orders too fast") ||
            lower.contains("too many orders") ||
            lower.contains("too many") ||
            lower.contains("1 minute") ||
            lower.contains("on cooldown")
        val isShortThrottle = lower.contains("slow down") ||
            lower.contains("clicking too fast") ||
            lower.contains("please wait") ||
            lower.contains("wait a moment") ||
            lower.contains("cooldown")
        if (isRateLimit || isShortThrottle) {
            val parsedMinsMs = COOLDOWN_MIN_REGEX.find(lower)?.groupValues?.get(1)?.toLongOrNull()?.times(60_000L) ?: 0L
            val parsedSecsMs = COOLDOWN_SEC_REGEX.find(lower)?.groupValues?.get(1)?.toLongOrNull()?.times(1_000L) ?: 0L
            val parsedMs = maxOf(parsedMinsMs, parsedSecsMs)
            val delayMs = if (isRateLimit || parsedMs >= 60_000L) {
                maxOf(ONE_MINUTE_COOLDOWN_BACKOFF_MS, parsedMs + 2_000L)
            } else {
                maxOf(cooldownBackoffMs, parsedMs)
            }
            backoffUntilMs = now + delayMs
            lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
            if (confirmClicked) {
                pendingSubmitVerification?.needsManageVerify = true
            }
            lastMessage = "Cooldown backoff (${(delayMs + 999L) / 1_000L}s)"
        } else if (lower.contains("not enough coins") ||
            lower.contains("do not have enough coins") ||
            lower.contains("don't have enough coins") ||
            lower.contains("cannot afford")
        ) {
            val pending = pendingSubmitVerification
            if (pending != null) {
                rollbackPendingSubmit()
                if (mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) {
                    pendingChatSkipSide = pending.side
                    pendingChatSkipReason = "Server rejected order: $clean"
                    lastProgressAtMs = now
                    return
                }
            }
            if (mode == AutomationMode.BUY_ORDER || mode == AutomationMode.SELL_OFFER) {
                stop("Server rejected order: $clean")
            } else {
                pendingChatSkipSide = "BUY"
                pendingChatSkipReason = "Server rejected order: $clean"
                lastProgressAtMs = now
            }
        }
    }

    fun tick(screen: ClassifiedBazaarScreen?, signOpen: Boolean): AutomationAction {
        if (mode == AutomationMode.IDLE) {
            return AutomationAction.None
        }

        val now = clockMs()
        if (paused) {
            lastProgressAtMs = maxOf(lastProgressAtMs, now)
            return AutomationAction.None
        }
        if (thinkUntilMs > 0L) {
            if (now < thinkUntilMs) {
                lastProgressAtMs = maxOf(lastProgressAtMs, now)
                return AutomationAction.None
            }
            lastProgressAtMs = now
            thinkUntilMs = 0L
        }
        if (backoffUntilMs > 0L) {
            if (now < backoffUntilMs) {
                // Keep stuck timeout paused while cleanly waiting out a server cooldown.
                lastProgressAtMs = maxOf(lastProgressAtMs, now)
                return AutomationAction.None
            }
            // Cooldown expired (even if clock jumped straight past it): reset stuck timer cleanly.
            lastProgressAtMs = now
            backoffUntilMs = 0L
        }
        if (orderTxnWaitUntilMs > 0L) {
            if (now < orderTxnWaitUntilMs) {
                lastProgressAtMs = maxOf(lastProgressAtMs, now)
                return AutomationAction.None
            }
            orderTxnWaitUntilMs = 0L
        }
        val minDelay = actionDelayMsProvider().coerceAtLeast(0L)
        if (lastActionAtMs != 0L && now - lastActionAtMs < minDelay) {
            return AutomationAction.None
        }
        if (now - lastProgressAtMs >= stuckTimeoutMs) {
            return stop("Stuck timeout in $mode/$step")
        }

        val chatSkipReason = pendingChatSkipReason
        if (chatSkipReason != null) {
            val chatSkipSide = pendingChatSkipSide ?: "BUY"
            pendingChatSkipReason = null
            pendingChatSkipSide = null
            return handleConfirmFailure(chatSkipSide, chatSkipReason, now)
        }

        if (screen != null && screen.kind == BazaarScreenKind.CONFIRM_WARNING) {
            if (screen.warningReadyToConfirm) {
                return recordAction(
                    now,
                    AutomationAction.ClickSlot(screen.containerId, 13, reason = "Confirm warning ready"),
                )
            }
            lastProgressAtMs = now
            return AutomationAction.None
        }

        val pendingVerify = pendingSubmitVerification
        if (pendingVerify != null && pendingVerify.needsManageVerify) {
            return tickVerifyPendingSubmit(now, screen, pendingVerify)
        }

        if (mode == AutomationMode.SWITCH_ADVANCED) {
            return tickSwitchAdvanced(now, screen)
        }
        if (screen != null && !signOpen) {
            val switchAction = maybeAutoSwitchDirectMode(now, screen)
            if (switchAction != null) {
                return switchAction
            }
        }

        return when (mode) {
            AutomationMode.IDLE -> AutomationAction.None
            AutomationMode.SWITCH_ADVANCED -> AutomationAction.None
            AutomationMode.BUY_ORDER -> tickBuyOrder(now, screen, signOpen)
            AutomationMode.SELL_OFFER -> tickSellOffer(now, screen, signOpen)
            AutomationMode.MANAGE_ORDERS -> tickManageOrders(now, screen)
            AutomationMode.AUTO_FLIP, AutomationMode.SELL_THEM_OFF -> tickAutoFlip(now, screen, signOpen)
        }
    }

    private fun prepareNavigation() {
        val requested = navigationModeProvider()
        if (requested == BazaarNavigationMode.MENU_TRAVERSAL) {
            val route = routeIndex.routeFor(targetItemName)
            if (route != null && route.isNotEmpty()) {
                activeNavMode = BazaarNavigationMode.MENU_TRAVERSAL
                menuRoute = route
                menuRouteIndex = 0
                step = Step.OPEN_BZ
                return
            }
            // Fall back cleanly to SEARCH_SIGN when item has no mapped menu route.
            activeNavMode = BazaarNavigationMode.SEARCH_SIGN
        } else {
            activeNavMode = requested
        }
        menuRoute = emptyList()
        menuRouteIndex = 0
        step = Step.OPEN_BZ
    }

    private fun resetTransientState(now: Long) {
        pendingCancelOrder = null
        pendingCancelDecision = null
        pendingPartialClaimAndCancel = null
        pendingPartialClaimAtMs = 0L
        pendingFlipOrder = null
        pendingFlipRecord = null
        pendingInventoryCheck = null
        relistAfterCancel = null
        pendingClaims = emptyList()
        confirmSellSuppressedUntilMs.clear()
        pendingSubmitVerification = null
        pendingChatSkipSide = null
        pendingChatSkipReason = null
        confirmClicked = false
        activeSellPartialRightClick = false
        waitingForFlipResult = false
        consecutiveCooldownWarnings = 0
        consecutiveConfirmSkips = 0
        currentSubmitRetryCount = 0
        switchedFromMainCategory = false
        openedBzCommandSent = false
        submitSent = false
        lastManageOrdersSweepMs = 0L
        needsManageOrdersSweep = false
        urgentFillPending = false
        orderTxnWaitUntilMs = 0L
        lastProgressAtMs = now
        lastActionAtMs = 0L
    }

    private fun maybeAutoSwitchDirectMode(
        now: Long,
        screen: ClassifiedBazaarScreen,
    ): AutomationAction? {
        if (screen.kind == BazaarScreenKind.SETTINGS) {
            if (screen.viewMode == BazaarViewMode.DIRECT && screen.viewModeToggleSlot != null) {
                switchedFromMainCategory = true
                return recordAction(
                    now,
                    AutomationAction.ClickSlot(screen.containerId, screen.viewModeToggleSlot, reason = "Toggle Direct->Advanced in Settings"),
                )
            }
            if (switchedFromMainCategory && screen.viewMode == BazaarViewMode.ADVANCED && screen.goBackSlot != null) {
                switchedFromMainCategory = false
                return recordAction(
                    now,
                    AutomationAction.ClickSlot(screen.containerId, screen.goBackSlot, reason = "Return from Bazaar Settings"),
                )
            }
            return null
        }

        if ((screen.kind == BazaarScreenKind.PRODUCT_LIST || screen.kind == BazaarScreenKind.PRODUCT_GROUP) &&
            screen.viewMode == BazaarViewMode.DIRECT &&
            screen.viewModeToggleSlot != null
        ) {
            return recordAction(
                now,
                AutomationAction.ClickSlot(screen.containerId, screen.viewModeToggleSlot, reason = "Toggle Direct->Advanced on product list"),
            )
        }

        if (screen.kind == BazaarScreenKind.MAIN_CATEGORY &&
            screen.viewMode == BazaarViewMode.DIRECT &&
            screen.settingsSlot != null
        ) {
            switchedFromMainCategory = true
            return recordAction(
                now,
                AutomationAction.ClickSlot(screen.containerId, screen.settingsSlot, reason = "Open Bazaar Settings for Advanced Mode"),
            )
        }

        return null
    }

    private fun tickSwitchAdvanced(now: Long, screen: ClassifiedBazaarScreen?): AutomationAction {
        if (screen == null) {
            if (!openedBzCommandSent) {
                openedBzCommandSent = true
                return recordAction(now, sendCleanCommand("bz"))
            }
            return AutomationAction.None
        }

        return when (screen.kind) {
            BazaarScreenKind.SETTINGS -> {
                when {
                    screen.viewMode == BazaarViewMode.DIRECT && screen.viewModeToggleSlot != null -> {
                        step = Step.WAIT_SETTINGS_BACK
                        recordAction(
                            now,
                            AutomationAction.ClickSlot(screen.containerId, screen.viewModeToggleSlot, reason = "Switch Settings to Advanced Mode"),
                        )
                    }
                    screen.viewMode == BazaarViewMode.ADVANCED && switchedFromMainCategory && screen.goBackSlot != null -> {
                        switchedFromMainCategory = false
                        recordAction(
                            now,
                            AutomationAction.ClickSlot(screen.containerId, screen.goBackSlot, reason = "Return to Bazaar"),
                        )
                    }
                    screen.viewMode == BazaarViewMode.ADVANCED -> finish("Advanced Mode enabled")
                    else -> AutomationAction.None
                }
            }
            BazaarScreenKind.PRODUCT_LIST, BazaarScreenKind.PRODUCT_GROUP -> {
                if (screen.viewMode == BazaarViewMode.DIRECT && screen.viewModeToggleSlot != null) {
                    recordAction(
                        now,
                        AutomationAction.ClickSlot(screen.containerId, screen.viewModeToggleSlot, reason = "Switch product list to Advanced Mode"),
                    )
                } else if (screen.viewMode == BazaarViewMode.ADVANCED) {
                    finish("Advanced Mode enabled")
                } else {
                    AutomationAction.None
                }
            }
            BazaarScreenKind.MAIN_CATEGORY -> {
                if (screen.viewMode == BazaarViewMode.DIRECT && screen.settingsSlot != null) {
                    switchedFromMainCategory = true
                    recordAction(
                        now,
                        AutomationAction.ClickSlot(screen.containerId, screen.settingsSlot, reason = "Open Bazaar Settings"),
                    )
                } else if (screen.viewMode == BazaarViewMode.ADVANCED) {
                    finish("Advanced Mode enabled")
                } else {
                    AutomationAction.None
                }
            }
            else -> AutomationAction.None
        }
    }

    private fun tickNavigationOpen(now: Long): AutomationAction {
        if (!openedBzCommandSent) {
            openedBzCommandSent = true
            val cmd = if (activeNavMode == BazaarNavigationMode.DIRECT_COMMAND) {
                step = Step.SELECT_PRODUCT
                "bz ${TextSanitizer.vanillaChatText(targetItemName)}"
            } else {
                "bz"
            }
            return recordAction(now, sendCleanCommand(cmd))
        }
        return AutomationAction.None
    }

    private fun tickSearchResults(
        now: Long,
        screen: ClassifiedBazaarScreen,
        onItemSelectedStep: Step,
    ): AutomationAction {
        val productSlot = BazaarScreenClassifier.findProductSlot(screen, targetItemName)
        if (productSlot != null) {
            step = onItemSelectedStep
            return recordAction(
                now,
                AutomationAction.ClickSlot(screen.containerId, productSlot.slotIndex, reason = "Select search result '$targetItemName'"),
            )
        }
        if (screen.nextPageSlot != null) {
            return recordAction(
                now,
                AutomationAction.ClickSlot(screen.containerId, screen.nextPageSlot, reason = "Next search results page for '$targetItemName'"),
            )
        }
        // Only click Search if we haven't searched yet (e.g. unrelated old search screen was already open).
        if (step == Step.OPEN_BZ && screen.searchSlot != null) {
            step = Step.SEARCH_SIGN
            return recordAction(now, AutomationAction.ClickSlot(screen.containerId, screen.searchSlot, reason = "Open Bazaar Search"))
        }
        return AutomationAction.None
    }

    private fun tickMenuOrSearchScreen(
        now: Long,
        screen: ClassifiedBazaarScreen,
        onItemSelectedStep: Step,
    ): AutomationAction {
        if (activeNavMode == BazaarNavigationMode.MENU_TRAVERSAL && menuRouteIndex < menuRoute.size) {
            val stepLabel = menuRoute[menuRouteIndex]
            val slot = BazaarScreenClassifier.findNavigationSlot(screen, stepLabel)
            if (slot != null) {
                menuRouteIndex++
                step = if (menuRouteIndex >= menuRoute.size) onItemSelectedStep else Step.MENU_STEP
                return recordAction(
                    now,
                    AutomationAction.ClickSlot(screen.containerId, slot.slotIndex, reason = "Menu step '$stepLabel'"),
                )
            }
            if (screen.nextPageSlot != null) {
                return recordAction(
                    now,
                    AutomationAction.ClickSlot(screen.containerId, screen.nextPageSlot, reason = "Next page for '$stepLabel'"),
                )
            }
            return AutomationAction.None
        }

        if (screen.kind == BazaarScreenKind.MAIN_CATEGORY) {
            val searchSlot = screen.searchSlot ?: return stop("Search slot missing on main category")
            step = Step.SEARCH_SIGN
            return recordAction(now, AutomationAction.ClickSlot(screen.containerId, searchSlot, reason = "Open Bazaar Search"))
        }

        val productSlot = BazaarScreenClassifier.findProductSlot(screen, targetItemName)
            ?: return AutomationAction.None
        step = onItemSelectedStep
        return recordAction(
            now,
            AutomationAction.ClickSlot(screen.containerId, productSlot.slotIndex, reason = "Select $targetItemName"),
        )
    }

    private fun verifyConfirmPriceReason(screen: ClassifiedBazaarScreen): String? {
        val expected = targetCustomPrice ?: expectedReferencePrice ?: return null
        if (!expected.isFinite() || expected <= 0.0) return null
        val observed = screen.confirmUnitPrice
            ?: return "Confirm price failsafe: missing 'Price per unit:' on ${screen.title}"
        val tolerancePct = confirmTolerancePercentProvider().coerceAtLeast(0.0)
        val deviationPct = abs(observed - expected) / expected * 100.0
        if (deviationPct > tolerancePct) {
            val fmtDev = String.format(Locale.US, "%.1f", deviationPct)
            return "Confirm price failsafe: $observed deviates ${fmtDev}% from expected $expected (limit ±${tolerancePct}%)"
        }
        return null
    }

    private fun handleConfirmFailure(side: String, reason: String, now: Long): AutomationAction {
        if (mode != AutomationMode.AUTO_FLIP && mode != AutomationMode.SELL_THEM_OFF) {
            return stop(reason, closeScreen = true)
        }
        consecutiveConfirmSkips++
        val suppressSec = cancelSuppressSecProvider().coerceAtLeast(10L)
        if (targetItemName.isNotBlank()) {
            orderTracker.suppress(
                side = side,
                itemName = targetItemName,
                suppressSec = suppressSec,
                nowMs = now,
            )
            if (side.equals("SELL", ignoreCase = true)) {
                val slug = GuiBazaarMarketSource.normalizeItemId(targetItemName)
                confirmSellSuppressedUntilMs[slug] = now + suppressSec * 1_000L
                enqueuePendingSell(
                    itemName = targetItemName,
                    quantity = targetQuantity.coerceAtLeast(1),
                    usePartialRightClick = activeSellPartialRightClick,
                    highPriority = false,
                )
            }
        }
        onNotification(
            "WARN",
            "$reason — skipping $targetItemName ($consecutiveConfirmSkips/$MAX_CONSECUTIVE_CONFIRM_SKIPS)",
        )
        if (consecutiveConfirmSkips >= MAX_CONSECUTIVE_CONFIRM_SKIPS) {
            return stop(
                "Stopped auto-flip after $consecutiveConfirmSkips consecutive confirm failures (last: $reason)",
                closeScreen = true,
            )
        }
        submitSent = false
        confirmClicked = false
        pendingSubmitVerification = null
        openedBzCommandSent = false
        pendingFlipRecord = null
        waitingForFlipResult = false
        activeSellPartialRightClick = false
        targetCustomPrice = null
        expectedReferencePrice = null
        expectedExitSellPrice = null
        currentSubmitRetryCount = 0
        autoNextMode = AutomationMode.MANAGE_ORDERS
        step = Step.OPEN_MANAGE
        lastProgressAtMs = now
        lastMessage = "Skipped $targetItemName: $reason"
        return AutomationAction.CloseScreen
    }

    private fun rollbackPendingSubmit() {
        val rb = pendingSubmitVerification ?: return
        pendingSubmitVerification = null
        submitSent = false
        confirmClicked = false
        waitingForFlipResult = rb.wasWaitingForFlip
        step = if (rb.side == "BUY") Step.BUY_CONFIRM else Step.SELL_CONFIRM
        if (rb.incrementedActiveOrders) {
            activeOrdersCount = (activeOrdersCount - 1).coerceAtLeast(0)
        }
        val prevCount = activeOrderCountsByItem[rb.slug] ?: 0
        if (prevCount <= 1) {
            activeOrderCountsByItem.remove(rb.slug)
        } else {
            activeOrderCountsByItem[rb.slug] = prevCount - 1
        }
        val sideKey = rb.side to rb.slug
        val prevSideCount = activeSideItemCounts[sideKey] ?: 0
        if (prevSideCount <= 1) {
            activeSideItemCounts.remove(sideKey)
        } else {
            activeSideItemCounts[sideKey] = prevSideCount - 1
        }
        if (rb.addedOrderCoins > 0.0) {
            val remainingCoins = (activeOrderCoinsByItem[rb.slug] ?: 0.0) - rb.addedOrderCoins
            if (remainingCoins <= 0.0) {
                activeOrderCoinsByItem.remove(rb.slug)
            } else {
                activeOrderCoinsByItem[rb.slug] = remainingCoins
            }
        }
        if (!rb.wasInOrderIds) {
            activeOrderItemIds.remove(rb.slug)
        }
        if (!rb.wasInSideIds) {
            if (rb.side == "BUY") {
                activeBuyItemIds.remove(rb.slug)
            } else {
                activeSellItemIds.remove(rb.slug)
            }
        }
        orderTracker.restoreOrRemoveOrder(rb.side, rb.itemName, rb.previousTrackedOrder)
        if (rb.recordedVolumeCoins > 0.0) {
            onTradeVolumeReverted(rb.recordedVolumeCoins)
        }
    }

    private fun tickVerifyPendingSubmit(
        now: Long,
        screen: ClassifiedBazaarScreen?,
        pending: PendingSubmitVerification,
    ): AutomationAction {
        if (screen == null) {
            if (!openedBzCommandSent) {
                openedBzCommandSent = true
                return recordAction(now, sendCleanCommand("bz"))
            }
            return AutomationAction.None
        }
        return when (screen.kind) {
            BazaarScreenKind.MAIN_CATEGORY,
            BazaarScreenKind.ITEM_DETAIL,
            BazaarScreenKind.SEARCH_RESULTS -> {
                val slot = screen.manageOrdersSlot
                if (slot != null) {
                    step = Step.INSPECT_MANAGE
                    recordAction(now, AutomationAction.ClickSlot(screen.containerId, slot, reason = "Verify pending ${pending.side} in Manage Orders"))
                } else {
                    openedBzCommandSent = false
                    recordAction(now, AutomationAction.CloseScreen)
                }
            }
            BazaarScreenKind.MANAGE_ORDERS -> {
                if (!screen.isManageOrdersLoaded) {
                    return AutomationAction.None
                }
                val liveSideCount = screen.activeOrders.count {
                    it.side.equals(pending.side, ignoreCase = true) &&
                        GuiBazaarMarketSource.normalizeItemId(it.itemName) == pending.slug
                }
                if (liveSideCount >= pending.expectedCountAfterPlace) {
                    pendingSubmitVerification = null
                    confirmClicked = false
                    submitSent = false
                    consecutiveConfirmSkips = 0
                    currentSubmitRetryCount = 0
                    if (mode == AutomationMode.BUY_ORDER || mode == AutomationMode.SELL_OFFER) {
                        return finish("Verified ${pending.side.lowercase(Locale.ROOT)} order placed: ${pending.itemName}")
                    }
                    autoNextMode = AutomationMode.MANAGE_ORDERS
                    step = Step.INSPECT_MANAGE
                    lastMessage = "Verified ${pending.side} ${pending.itemName} in Manage Orders"
                    return tickManageOrders(now, screen)
                }
                // Order is NOT present in Manage Orders -> roll back and retry safely!
                rollbackPendingSubmit()
                if (pending.wasWaitingForFlip) {
                    waitingForFlipResult = false
                    pendingFlipRecord = null
                    if (pending.retryCount >= 1) {
                        flipFallbackItemIds.add(pending.slug)
                    }
                    autoNextMode = AutomationMode.MANAGE_ORDERS
                    step = Step.INSPECT_MANAGE
                    lastProgressAtMs = now
                    lastMessage = "Flip Order ${pending.itemName} missing in Manage Orders; rolled back"
                    return tickManageOrders(now, screen)
                }
                if (pending.retryCount >= 1) {
                    return handleConfirmFailure(
                        pending.side,
                        "Order ${pending.side} ${pending.itemName} missing from Manage Orders after retry",
                        now,
                    )
                }
                targetItemName = pending.itemName
                targetQuantity = pending.quantity
                targetCustomPrice = pending.customPrice
                expectedReferencePrice = pending.expectedRefPrice
                expectedExitSellPrice = pending.expectedExitPrice
                activeSellPartialRightClick = pending.usePartialRightClick
                currentSubmitRetryCount = pending.retryCount + 1
                openedBzCommandSent = false
                if (mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) {
                    autoNextMode = if (pending.side == "BUY") AutomationMode.BUY_ORDER else AutomationMode.SELL_OFFER
                }
                prepareNavigation()
                lastProgressAtMs = now
                lastMessage = "Order ${pending.side} ${pending.itemName} not placed; rolled back and retrying"
                recordAction(now, AutomationAction.CloseScreen)
            }
            else -> {
                openedBzCommandSent = false
                recordAction(now, AutomationAction.CloseScreen)
            }
        }
    }

    private fun handleSubmittedScreenClosed(now: Long, summary: String, currentScreen: ClassifiedBazaarScreen? = null): AutomationAction {
        val pending = pendingSubmitVerification
        if (pending != null && !pending.confirmedBySuccessChat) {
            pending.needsManageVerify = true
            openedBzCommandSent = false
            lastProgressAtMs = now
            lastMessage = "Verifying ${pending.side} ${pending.itemName} in Manage Orders"
            return tickVerifyPendingSubmit(now, currentScreen, pending)
        }
        return completeSubFlow(summary, currentScreen)
    }

    private fun sizedQtyWithHeadroom(requestedQty: Int, unitPrice: Double, capCoins: Double): Int {
        if (requestedQty <= 0 || !unitPrice.isFinite() || unitPrice <= 0.0 || !capCoins.isFinite() || capCoins <= 0.0) {
            return 0
        }
        val rawMax = floor(capCoins / unitPrice).toInt().coerceAtLeast(0)
        if (rawMax <= 0) return 0
        val headroomMax = floor((capCoins * CONFIRM_BUDGET_HEADROOM) / unitPrice)
            .toInt()
            .coerceAtLeast(1)
        return min(requestedQty, headroomMax)
    }

    private fun tickBuyOrder(now: Long, screen: ClassifiedBazaarScreen?, signOpen: Boolean): AutomationAction {
        if (signOpen) {
            return when (step) {
                Step.SEARCH_SIGN -> {
                    step = Step.SELECT_PRODUCT
                    recordAction(now, cleanSign(TextSanitizer.buildSignSearchQuery(targetItemName), "Search item"))
                }
                Step.BUY_QTY_SIGN -> {
                    step = Step.BUY_PICK_PRICE
                    recordAction(now, cleanSign(targetQuantity.toString(), "Enter buy quantity"))
                }
                Step.BUY_PRICE_SIGN -> {
                    val price = targetCustomPrice ?: return stop("Missing custom buy unit price")
                    step = Step.BUY_CONFIRM
                    recordAction(now, cleanSign(formatPriceForSign(price), "Enter buy unit price"))
                }
                else -> AutomationAction.None
            }
        }

        if (screen == null) {
            if (submitSent) {
                return handleSubmittedScreenClosed(now, "Submitted buy order: ${targetQuantity}x $targetItemName")
            }
            return tickNavigationOpen(now)
        }

        return when (screen.kind) {
            BazaarScreenKind.MAIN_CATEGORY -> {
                if (submitSent) {
                    return handleSubmittedScreenClosed(now, "Submitted buy order: ${targetQuantity}x $targetItemName", screen)
                }
                tickMenuOrSearchScreen(now, screen, Step.ITEM_OPEN_BUY)
            }
            BazaarScreenKind.SEARCH_RESULTS -> {
                if (submitSent) {
                    return handleSubmittedScreenClosed(now, "Submitted buy order: ${targetQuantity}x $targetItemName", screen)
                }
                tickSearchResults(now, screen, Step.ITEM_OPEN_BUY)
            }
            BazaarScreenKind.PRODUCT_LIST, BazaarScreenKind.PRODUCT_GROUP -> {
                tickMenuOrSearchScreen(now, screen, Step.ITEM_OPEN_BUY)
            }
            BazaarScreenKind.ITEM_DETAIL -> {
                if (submitSent) {
                    return handleSubmittedScreenClosed(now, "Submitted buy order: ${targetQuantity}x $targetItemName", screen)
                }
                step = Step.BUY_PICK_QTY
                recordAction(now, AutomationAction.ClickSlot(screen.containerId, 15, reason = "Create Buy Order"))
            }
            BazaarScreenKind.BUY_ORDER_QTY -> {
                step = Step.BUY_QTY_SIGN
                recordAction(now, AutomationAction.ClickSlot(screen.containerId, 16, reason = "Custom Amount"))
            }
            BazaarScreenKind.BUY_ORDER_PRICE -> {
                if (targetCustomPrice != null) {
                    step = Step.BUY_PRICE_SIGN
                    recordAction(now, AutomationAction.ClickSlot(screen.containerId, 16, reason = "Custom Price"))
                } else {
                    step = Step.BUY_CONFIRM
                    recordAction(now, AutomationAction.ClickSlot(screen.containerId, 12, reason = "Top Order +0.1"))
                }
            }
            BazaarScreenKind.CONFIRM_BUY_ORDER -> {
                if (confirmClicked) {
                    val pending = pendingSubmitVerification
                    if (screen.hasCooldownWarning) {
                        consecutiveCooldownWarnings++
                        val delayMs = if (consecutiveCooldownWarnings >= 2) ONE_MINUTE_COOLDOWN_BACKOFF_MS else cooldownBackoffMs
                        backoffUntilMs = now + delayMs
                        lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
                        pending?.needsManageVerify = true
                        lastMessage = "Unclear confirm (cooldown); verifying in Manage Orders after backoff"
                        return AutomationAction.None
                    }
                    if (pending != null && !pending.confirmedBySuccessChat && now - pending.confirmClickedAtMs >= CONFIRM_WAIT_TIMEOUT_MS) {
                        pending.needsManageVerify = true
                        openedBzCommandSent = false
                        lastProgressAtMs = now
                        lastMessage = "Confirm screen timed out; verifying in Manage Orders"
                        return recordAction(now, AutomationAction.CloseScreen)
                    }
                    return AutomationAction.None
                }
                if (screen.hasCooldownWarning) {
                    consecutiveCooldownWarnings++
                    val delayMs = if (consecutiveCooldownWarnings >= 2) ONE_MINUTE_COOLDOWN_BACKOFF_MS else cooldownBackoffMs
                    backoffUntilMs = now + delayMs
                    lastProgressAtMs = now
                    lastMessage = if (consecutiveCooldownWarnings >= 2) "Order cooldown (62s); auto-resuming" else "Order cooldown; backing off"
                    return AutomationAction.None
                }
                consecutiveCooldownWarnings = 0
                if (mode == AutomationMode.AUTO_FLIP && !itemQuoteFreshProvider(targetItemName)) {
                    return handleConfirmFailure("BUY", "Confirm buy freshness failsafe: quote for $targetItemName is stale", now)
                }
                verifyConfirmPriceReason(screen)?.let { reason ->
                    return handleConfirmFailure("BUY", reason, now)
                }
                val confirmPrice = screen.confirmUnitPrice ?: targetCustomPrice
                    ?: return handleConfirmFailure("BUY", "Confirm buy failsafe: missing 'Price per unit:' on ${screen.title}", now)
                if (!confirmPrice.isFinite() || confirmPrice <= 0.0) {
                    return handleConfirmFailure("BUY", "Confirm buy failsafe: invalid unit price $confirmPrice on ${screen.title}", now)
                }
                val maxQtyLimit = orderSizeLimitProvider().coerceIn(1, MAX_ORDER_QTY)
                if (targetQuantity > maxQtyLimit) {
                    return handleConfirmFailure("BUY", "Confirm buy failsafe: quantity $targetQuantity exceeds orderSizeLimit ($maxQtyLimit)", now)
                }
                val maxPrice = maxPricePerItemProvider().takeIf { it.isFinite() && it > 0.0 }
                if (maxPrice != null && confirmPrice > maxPrice) {
                    return handleConfirmFailure("BUY", "Confirm buy failsafe: unit price $confirmPrice exceeds maxPricePerItem ($maxPrice)", now)
                }
                val livePurse = livePurseProvider()
                val effectiveBudget = livePurse?.let { min(maxOrderBudgetProvider(), it) } ?: maxOrderBudgetProvider()
                val totalCost = confirmPrice * targetQuantity.toDouble()
                if (totalCost > effectiveBudget) {
                    return handleConfirmFailure("BUY", "Confirm buy failsafe: order cost $totalCost exceeds maxOrderBudgetCoins ($effectiveBudget)", now)
                }
                val remainingDaily = dailyLimitRemainingProvider()
                if (totalCost > remainingDaily) {
                    return handleConfirmFailure("BUY", "Confirm buy failsafe: order cost $totalCost exceeds remaining daily Bazaar limit ($remainingDaily)", now)
                }
                checkSingleItemExposure(targetItemName, totalCost, livePurse)?.let { exposureErr ->
                    return handleConfirmFailure("BUY", "Confirm buy failsafe: $exposureErr", now)
                }
                if (mode == AutomationMode.AUTO_FLIP) {
                    val liveSellExit = if (!marketDataStaleProvider()) {
                        marketTopPriceProvider("SELL", targetItemName)
                            ?.takeIf { it.isFinite() && it > 0.0 }
                            ?.let { (it - 0.1).coerceAtLeast(0.0) }
                    } else {
                        null
                    }
                    val effectiveSellExit = when {
                        expectedExitSellPrice != null && liveSellExit != null -> minOf(expectedExitSellPrice!!, liveSellExit)
                        liveSellExit != null -> liveSellExit
                        else -> expectedExitSellPrice
                    }
                    if (effectiveSellExit != null) {
                        val taxRate = taxRateProvider().coerceIn(0.0, 1.0)
                        val liveNetProfit = effectiveSellExit * (1.0 - taxRate) - confirmPrice
                        if (!liveNetProfit.isFinite() || liveNetProfit <= 0.0) {
                            return handleConfirmFailure(
                                "BUY",
                                "Confirm buy profit failsafe: live price $confirmPrice is unprofitable vs sell $effectiveSellExit",
                                now,
                            )
                        }
                    }
                }
                val buySlug = GuiBazaarMarketSource.normalizeItemId(targetItemName)
                val prevTracked = orderTracker.tracked("BUY", targetItemName)
                val wasInOrderIds = buySlug in activeOrderItemIds
                val wasInBuyIds = buySlug in activeBuyItemIds
                val preSideCount = activeSideItemCounts["BUY" to buySlug] ?: 0
                val recordedVol = if (confirmPrice > 0.0 && targetQuantity > 0) totalCost else 0.0
                orderTracker.recordOrderPlaced(
                    side = "BUY",
                    itemName = targetItemName,
                    expectedPrice = confirmPrice,
                    quantity = targetQuantity,
                    nowMs = now,
                )
                if (recordedVol > 0.0) {
                    onTradeVolumeRecorded(recordedVol)
                }
                activeOrdersCount++
                activeOrderItemIds.add(buySlug)
                activeBuyItemIds.add(buySlug)
                activeOrderCountsByItem[buySlug] = (activeOrderCountsByItem[buySlug] ?: 0) + 1
                activeSideItemCounts["BUY" to buySlug] = preSideCount + 1
                activeOrderCoinsByItem[buySlug] = (activeOrderCoinsByItem[buySlug] ?: 0.0) + totalCost
                pendingSubmitVerification = PendingSubmitVerification(
                    side = "BUY",
                    itemName = targetItemName,
                    slug = buySlug,
                    quantity = targetQuantity,
                    customPrice = targetCustomPrice,
                    expectedRefPrice = expectedReferencePrice,
                    expectedExitPrice = expectedExitSellPrice,
                    usePartialRightClick = false,
                    recordedVolumeCoins = recordedVol,
                    addedOrderCoins = totalCost,
                    incrementedActiveOrders = true,
                    wasInOrderIds = wasInOrderIds,
                    wasInSideIds = wasInBuyIds,
                    wasWaitingForFlip = false,
                    previousTrackedOrder = prevTracked,
                    expectedCountAfterPlace = preSideCount + 1,
                    confirmClickedAtMs = now,
                    retryCount = currentSubmitRetryCount,
                )
                submitSent = true
                confirmClicked = true
                step = Step.AWAIT_SUBMIT
                recordAction(now, AutomationAction.ClickSlot(screen.containerId, 13, reason = "Confirm Buy Order"))
            }
            else -> AutomationAction.None
        }
    }

    private fun tickSellOffer(now: Long, screen: ClassifiedBazaarScreen?, signOpen: Boolean): AutomationAction {
        if (signOpen) {
            return when (step) {
                Step.SEARCH_SIGN -> {
                    step = Step.SELECT_PRODUCT
                    recordAction(now, cleanSign(TextSanitizer.buildSignSearchQuery(targetItemName), "Search item"))
                }
                Step.SELL_PRICE_SIGN -> {
                    val price = targetCustomPrice ?: return stop("Missing custom sell unit price")
                    if (waitingForFlipResult) {
                        submitSent = true
                        step = Step.AWAIT_SUBMIT
                    } else {
                        step = Step.SELL_CONFIRM
                    }
                    recordAction(now, cleanSign(formatPriceForSign(price), "Enter sell unit price"))
                }
                else -> AutomationAction.None
            }
        }

        if (screen == null) {
            if (submitSent) {
                finalizePendingFlipIfAny(now)
                return handleSubmittedScreenClosed(now, "Submitted sell offer: $targetItemName")
            }
            return tickNavigationOpen(now)
        }

        return when (screen.kind) {
            BazaarScreenKind.MAIN_CATEGORY -> {
                if (submitSent) {
                    return handleSubmittedScreenClosed(now, "Submitted sell offer: $targetItemName", screen)
                }
                BazaarScreenClassifier.findPlayerInventorySlot(screen, targetItemName)?.let { invSlot ->
                    step = Step.ITEM_OPEN_SELL
                    return recordAction(
                        now,
                        AutomationAction.ClickSlot(
                            screen.containerId,
                            invSlot.slotIndex,
                            button = 0,
                            reason = "Click $targetItemName in inventory to sell",
                        ),
                    )
                }
                tickMenuOrSearchScreen(now, screen, Step.ITEM_OPEN_SELL)
            }
            BazaarScreenKind.SEARCH_RESULTS -> {
                if (submitSent) {
                    return handleSubmittedScreenClosed(now, "Submitted sell offer: $targetItemName", screen)
                }
                BazaarScreenClassifier.findPlayerInventorySlot(screen, targetItemName)?.let { invSlot ->
                    step = Step.ITEM_OPEN_SELL
                    return recordAction(
                        now,
                        AutomationAction.ClickSlot(
                            screen.containerId,
                            invSlot.slotIndex,
                            button = 0,
                            reason = "Click $targetItemName in inventory to sell",
                        ),
                    )
                }
                tickSearchResults(now, screen, Step.ITEM_OPEN_SELL)
            }
            BazaarScreenKind.PRODUCT_LIST, BazaarScreenKind.PRODUCT_GROUP -> {
                BazaarScreenClassifier.findPlayerInventorySlot(screen, targetItemName)?.let { invSlot ->
                    step = Step.ITEM_OPEN_SELL
                    return recordAction(
                        now,
                        AutomationAction.ClickSlot(
                            screen.containerId,
                            invSlot.slotIndex,
                            button = 0,
                            reason = "Click $targetItemName in inventory to sell",
                        ),
                    )
                }
                tickMenuOrSearchScreen(now, screen, Step.ITEM_OPEN_SELL)
            }
            BazaarScreenKind.ITEM_DETAIL -> {
                if (submitSent) {
                    return handleSubmittedScreenClosed(now, "Submitted sell offer: $targetItemName", screen)
                }
                step = Step.SELL_PICK_PRICE
                val button = if (activeSellPartialRightClick) 1 else 0
                val label = if (activeSellPartialRightClick) "Create Sell Offer (partial right-click)" else "Create Sell Offer"
                recordAction(now, AutomationAction.ClickSlot(screen.containerId, 16, button = button, reason = label))
            }
            BazaarScreenKind.MANAGE_ORDERS -> {
                if (waitingForFlipResult) {
                    if (submitSent) {
                        if (!screen.isManageOrdersLoaded) {
                            return AutomationAction.None
                        }
                        resolvePendingClaims(screen, now)
                        finalizePendingFlipIfAny(now)
                        waitingForFlipResult = false
                        return completeSubFlow("Flipped buy order into sell offer: $targetItemName", screen)
                    }
                    // Sign prompt exited without submitting -> never falsely report success; fall back to claim & sell!
                    if (screen.isManageOrdersLoaded) {
                        resolvePendingClaims(screen, now)
                    }
                    val slug = GuiBazaarMarketSource.normalizeItemId(targetItemName)
                    flipFallbackItemIds.add(slug)
                    pendingFlipRecord = null
                    waitingForFlipResult = false
                    autoNextMode = AutomationMode.MANAGE_ORDERS
                    step = Step.INSPECT_MANAGE
                    lastMessage = "Flip Order sign cancelled; falling back to claim & sell"
                    onNotification("WARN", lastMessage)
                    return AutomationAction.None
                }
                if (submitSent) {
                    if (screen.isManageOrdersLoaded) {
                        resolvePendingClaims(screen, now)
                    }
                    return handleSubmittedScreenClosed(now, "Submitted sell offer: $targetItemName", screen)
                }
                BazaarScreenClassifier.findPlayerInventorySlot(screen, targetItemName)?.let { invSlot ->
                    step = Step.ITEM_OPEN_SELL
                    return recordAction(
                        now,
                        AutomationAction.ClickSlot(
                            screen.containerId,
                            invSlot.slotIndex,
                            button = 0,
                            reason = "Click $targetItemName in inventory to sell",
                        ),
                    )
                }
                screen.goBackSlot?.let { backSlot ->
                    return recordAction(
                        now,
                        AutomationAction.ClickSlot(
                            screen.containerId,
                            backSlot,
                            button = 0,
                            reason = "Go back to Bazaar to sell $targetItemName",
                        ),
                    )
                }
                AutomationAction.None
            }
            BazaarScreenKind.SELL_OFFER_PRICE -> {
                if (targetCustomPrice != null) {
                    step = Step.SELL_PRICE_SIGN
                    recordAction(now, AutomationAction.ClickSlot(screen.containerId, 16, reason = "Custom Price"))
                } else {
                    step = Step.SELL_CONFIRM
                    recordAction(now, AutomationAction.ClickSlot(screen.containerId, 12, reason = "Best Offer -0.1"))
                }
            }
            BazaarScreenKind.CONFIRM_SELL_OFFER -> {
                if (confirmClicked) {
                    val pending = pendingSubmitVerification
                    if (screen.hasCooldownWarning) {
                        consecutiveCooldownWarnings++
                        val delayMs = if (consecutiveCooldownWarnings >= 2) ONE_MINUTE_COOLDOWN_BACKOFF_MS else cooldownBackoffMs
                        backoffUntilMs = now + delayMs
                        lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
                        pending?.needsManageVerify = true
                        lastMessage = "Unclear confirm (cooldown); verifying in Manage Orders after backoff"
                        return AutomationAction.None
                    }
                    if (pending != null && !pending.confirmedBySuccessChat && now - pending.confirmClickedAtMs >= CONFIRM_WAIT_TIMEOUT_MS) {
                        pending.needsManageVerify = true
                        openedBzCommandSent = false
                        lastProgressAtMs = now
                        lastMessage = "Confirm screen timed out; verifying in Manage Orders"
                        return recordAction(now, AutomationAction.CloseScreen)
                    }
                    return AutomationAction.None
                }
                if (screen.hasCooldownWarning) {
                    consecutiveCooldownWarnings++
                    val delayMs = if (consecutiveCooldownWarnings >= 2) ONE_MINUTE_COOLDOWN_BACKOFF_MS else cooldownBackoffMs
                    backoffUntilMs = now + delayMs
                    lastProgressAtMs = now
                    lastMessage = if (consecutiveCooldownWarnings >= 2) "Order cooldown (62s); auto-resuming" else "Order cooldown; backing off"
                    return AutomationAction.None
                }
                consecutiveCooldownWarnings = 0
                verifyConfirmPriceReason(screen)?.let { reason ->
                    return handleConfirmFailure("SELL", reason, now)
                }
                val confirmPrice = screen.confirmUnitPrice ?: targetCustomPrice ?: 0.0
                if (confirmPrice > 0.0 && !checkStopLoss(targetItemName, confirmPrice, now)) {
                    pendingFlipRecord = null
                    waitingForFlipResult = false
                    pendingInventorySellItem = null
                    submitSent = false
                    return completeSubFlow("Stop-loss held $targetItemName")
                }
                // Capture prior SELL state BEFORE finalizing any flip state so rollback restores cleanly (Finding 8).
                val wasWaitingForFlip = waitingForFlipResult
                val sellSlug = GuiBazaarMarketSource.normalizeItemId(targetItemName)
                val prevTracked = orderTracker.tracked("SELL", targetItemName)
                val wasInOrderIds = sellSlug in activeOrderItemIds
                val wasInSellIds = sellSlug in activeSellItemIds
                val preSideCount = activeSideItemCounts["SELL" to sellSlug] ?: 0
                finalizePendingFlipIfAny(now, recordSellVolume = false)
                val sellQty = targetQuantity.coerceAtLeast(1)
                val recordedVol = if (confirmPrice > 0.0) confirmPrice * sellQty.toDouble() else 0.0
                val incrementedOrders = !wasWaitingForFlip
                orderTracker.recordOrderPlaced(
                    side = "SELL",
                    itemName = targetItemName,
                    expectedPrice = confirmPrice,
                    quantity = sellQty,
                    nowMs = now,
                )
                if (recordedVol > 0.0) {
                    onTradeVolumeRecorded(recordedVol)
                }
                if (incrementedOrders) {
                    activeOrdersCount++
                }
                activeOrderItemIds.add(sellSlug)
                activeSellItemIds.add(sellSlug)
                activeOrderCountsByItem[sellSlug] = (activeOrderCountsByItem[sellSlug] ?: 0) + 1
                activeSideItemCounts["SELL" to sellSlug] = preSideCount + 1
                pendingSubmitVerification = PendingSubmitVerification(
                    side = "SELL",
                    itemName = targetItemName,
                    slug = sellSlug,
                    quantity = sellQty,
                    customPrice = targetCustomPrice,
                    expectedRefPrice = expectedReferencePrice,
                    expectedExitPrice = null,
                    usePartialRightClick = activeSellPartialRightClick,
                    recordedVolumeCoins = recordedVol,
                    addedOrderCoins = 0.0,
                    incrementedActiveOrders = incrementedOrders,
                    wasInOrderIds = wasInOrderIds,
                    wasInSideIds = wasInSellIds,
                    wasWaitingForFlip = wasWaitingForFlip,
                    previousTrackedOrder = prevTracked,
                    expectedCountAfterPlace = preSideCount + 1,
                    confirmClickedAtMs = now,
                    retryCount = currentSubmitRetryCount,
                )
                pendingInventorySellItem = null
                waitingForFlipResult = false
                submitSent = true
                confirmClicked = true
                step = Step.AWAIT_SUBMIT
                recordAction(now, AutomationAction.ClickSlot(screen.containerId, 13, reason = "Confirm Sell Offer"))
            }
            else -> AutomationAction.None
        }
    }

    private fun tickManageOrders(now: Long, screen: ClassifiedBazaarScreen?): AutomationAction {
        if (screen == null) {
            if (!openedBzCommandSent) {
                openedBzCommandSent = true
                return recordAction(now, sendCleanCommand("bz"))
            }
            return AutomationAction.None
        }

        return when (screen.kind) {
            BazaarScreenKind.MAIN_CATEGORY -> {
                val slot = screen.manageOrdersSlot ?: return stop("Manage Orders slot missing")
                step = Step.INSPECT_MANAGE
                recordAction(now, AutomationAction.ClickSlot(screen.containerId, slot, reason = "Open Manage Orders"))
            }
            BazaarScreenKind.ITEM_DETAIL -> {
                val slot = screen.manageOrdersSlot ?: return stop("Manage Orders slot missing")
                step = Step.INSPECT_MANAGE
                recordAction(now, AutomationAction.ClickSlot(screen.containerId, slot, reason = "Open Manage Orders"))
            }
            BazaarScreenKind.ORDER_OPTIONS -> {
                val flipOrder = pendingFlipOrder
                if (flipOrder != null) {
                    val flipSlot = screen.slots.firstOrNull {
                        it.slotIndex == 15 && it.displayName.trim().equals("Flip Order", ignoreCase = true)
                    } ?: screen.slots.firstOrNull {
                        it.displayName.trim().equals("Flip Order", ignoreCase = true)
                    }
                    if (flipSlot != null && flipSlot.lore.none { it.contains("can't be flipped", ignoreCase = true) }) {
                        val unclaimedQty = parseUnclaimedUnitsOrLog(flipOrder)
                        val qty = unclaimedQty ?: (flipOrder.filledAmount ?: flipOrder.orderAmount ?: 1)
                        val buyPrice = flipOrder.pricePerUnit ?: 0.0
                        val topSell = marketTopPriceProvider("SELL", flipOrder.itemName)?.takeIf { it > 0.0 }
                            ?: parseTopOfferFromLore(flipSlot.lore)
                        val targetSellPrice = topSell?.let { (it - 0.1).takeIf { p -> p > 0.0 } }
                        if (targetSellPrice == null) {
                            flipFallbackItemIds.add(GuiBazaarMarketSource.normalizeItemId(flipOrder.itemName))
                            pendingFlipOrder = null
                            step = Step.INSPECT_MANAGE
                            return screen.goBackSlot?.let {
                                recordAction(now, AutomationAction.ClickSlot(screen.containerId, it, reason = "Flip Order missing price; back to claim"))
                            } ?: AutomationAction.None
                        }
                        if (!checkStopLoss(flipOrder.itemName, targetSellPrice, now)) {
                            pendingFlipOrder = null
                            step = Step.INSPECT_MANAGE
                            return screen.goBackSlot?.let {
                                recordAction(now, AutomationAction.ClickSlot(screen.containerId, it, reason = "Stop-loss held Flip Order for ${flipOrder.itemName}"))
                            } ?: AutomationAction.None
                        }
                        pendingClaims = listOfNotNull(
                            buildPendingClaim(
                                entry = flipOrder,
                                ordersSnapshot = lastManageOrdersActiveOrders.ifEmpty { listOf(flipOrder) },
                                isFullFill = flipOrder.isFilled,
                                queueInventorySell = false,
                                usePartialRightClick = false,
                                now = now,
                                preParsedUnits = unclaimedQty,
                            ),
                        )
                        pendingFlipRecord = PendingFlipRecord(flipOrder.itemName, qty, buyPrice)
                        pendingFlipOrder = null
                        targetItemName = TextSanitizer.vanillaChatText(flipOrder.itemName)
                        targetQuantity = qty
                        targetCustomPrice = targetSellPrice
                        activeSellPartialRightClick = false
                        waitingForFlipResult = true
                        autoNextMode = AutomationMode.SELL_OFFER
                        // MC server Flip Order (slot 15) opens a Sign prompt directly, not SELL_OFFER_PRICE.
                        step = Step.SELL_PRICE_SIGN
                        return recordAction(
                            now,
                            AutomationAction.ClickSlot(
                                containerId = screen.containerId,
                                slotIndex = flipSlot.slotIndex,
                                button = 0,
                                reason = "Flip filled BUY ${flipOrder.itemName}",
                            ),
                        )
                    }
                    flipFallbackItemIds.add(GuiBazaarMarketSource.normalizeItemId(flipOrder.itemName))
                    pendingFlipOrder = null
                    step = Step.INSPECT_MANAGE
                    return screen.goBackSlot?.let {
                        recordAction(now, AutomationAction.ClickSlot(screen.containerId, it, reason = "Flip Order unavailable; back to claim"))
                    } ?: AutomationAction.None
                }

                val order = pendingCancelOrder
                if (order == null) {
                    return screen.goBackSlot?.let {
                        recordAction(now, AutomationAction.ClickSlot(screen.containerId, it, reason = "Back to Manage Orders"))
                    } ?: AutomationAction.None
                }
                // Partial-fill safety: always Collect/Claim before Cancel Order.
                if (screen.orderOptionCollectSlot != null) {
                    val queueSell = order.side.equals("BUY", ignoreCase = true) &&
                        (mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF)
                    pendingClaims = listOfNotNull(
                        buildPendingClaim(
                            entry = order,
                            ordersSnapshot = lastManageOrdersActiveOrders.ifEmpty { listOf(order) },
                            isFullFill = false,
                            queueInventorySell = queueSell,
                            usePartialRightClick = true,
                            now = now,
                        ),
                    )
                    return recordOrderTxnAction(
                        now,
                        AutomationAction.ClickSlot(
                            containerId = screen.containerId,
                            slotIndex = screen.orderOptionCollectSlot,
                            reason = "Collect partial fill before cancel (${order.itemName})",
                        ),
                    )
                }
                if (screen.orderOptionCancelSlot != null) {
                    val decision = pendingCancelDecision
                    pendingCancelOrder = null
                    pendingCancelDecision = null
                    orderTracker.recordCancelled(
                        side = order.side,
                        itemName = order.itemName,
                        cancelSuppressSec = cancelSuppressSecProvider(),
                        nowMs = now,
                        decision = decision,
                    )
                    if (mode == AutomationMode.AUTO_FLIP &&
                        decision == CancelDecision.OUTBID &&
                        order.side.equals("BUY", ignoreCase = true)
                    ) {
                        relistAfterCancel = RelistRequest(
                            itemName = TextSanitizer.vanillaChatText(order.itemName),
                            quantity = (order.orderAmount ?: 1).coerceIn(1, MAX_ORDER_QTY),
                        )
                    } else if ((mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) &&
                        order.side.equals("SELL", ignoreCase = true)
                    ) {
                        // Cancelled SELL offer refunds unsold items into inventory -> relist FIRST!
                        val unsoldQty = ((order.orderAmount ?: 1) - (order.filledAmount ?: 0)).coerceAtLeast(1)
                        recordInventoryClaimOrEnqueue(order.itemName, unsoldQty, usePartialRightClick = false, now = now)
                    }
                    step = Step.INSPECT_MANAGE
                    return recordOrderTxnAction(
                        now,
                        AutomationAction.ClickSlot(
                            containerId = screen.containerId,
                            slotIndex = screen.orderOptionCancelSlot,
                            reason = "Cancel ${order.side} ${order.itemName}",
                        ),
                    )
                }
                AutomationAction.None
            }
            BazaarScreenKind.MANAGE_ORDERS -> {
                // A blank or half-loaded Manage Orders frame never counts as "gone" or empty.
                if (!screen.isManageOrdersLoaded) {
                    return AutomationAction.None
                }
                activeOrdersCount = screen.activeOrders.size
                lastManageOrdersSweepMs = now
                lastManageOrdersActiveOrders = screen.activeOrders
                activeOrderItemIds.clear()
                activeBuyItemIds.clear()
                activeSellItemIds.clear()
                activeOrderCountsByItem.clear()
                activeSideItemCounts.clear()
                activeOrderCoinsByItem.clear()
                for (order in screen.activeOrders) {
                    val slug = GuiBazaarMarketSource.normalizeItemId(order.itemName)
                    val upperSide = order.side.uppercase(Locale.ROOT)
                    activeOrderItemIds.add(slug)
                    if (upperSide == "BUY") {
                        activeBuyItemIds.add(slug)
                    } else {
                        activeSellItemIds.add(slug)
                    }
                    activeOrderCountsByItem[slug] = (activeOrderCountsByItem[slug] ?: 0) + 1
                    activeSideItemCounts[upperSide to slug] = (activeSideItemCounts[upperSide to slug] ?: 0) + 1
                    val remaining = ((order.orderAmount ?: 1) - (order.filledAmount ?: 0)).coerceAtLeast(0)
                    val openCoins = (order.pricePerUnit ?: 0.0) * remaining.toDouble()
                    activeOrderCoinsByItem[slug] = (activeOrderCoinsByItem[slug] ?: 0.0) + openCoins
                }

                // Resolve any pending claim now that a fully loaded Manage Orders screen is visible.
                resolvePendingClaims(screen, now)

                // Resolve any pending Sacks-routing inventory delta check from prior claim/cancel.
                resolvePendingInventoryVerification(now)
                if (pendingInventoryCheck != null) {
                    lastProgressAtMs = now
                    return AutomationAction.None
                }

                // Finish cancelling the remainder of a partial BUY/SELL right after claiming partial items/coins.
                val partialPending = pendingPartialClaimAndCancel
                if (partialPending != null) {
                    val partialSlug = GuiBazaarMarketSource.normalizeItemId(partialPending.itemName)
                    val matching = screen.activeOrders.firstOrNull {
                        it.side.equals(partialPending.side, ignoreCase = true) &&
                            GuiBazaarMarketSource.normalizeItemId(it.itemName) == partialSlug
                    }
                    if (matching == null) {
                        pendingPartialClaimAndCancel = null
                    } else if (!matching.hasClaimable) {
                        pendingPartialClaimAndCancel = null
                        pendingCancelOrder = matching
                        step = Step.CANCEL_ORDER_OPTIONS
                        return recordAction(
                            now,
                            AutomationAction.ClickSlot(
                                containerId = screen.containerId,
                                slotIndex = matching.slotIndex,
                                button = 0,
                                reason = "Open Order options to cancel remainder of ${matching.side} ${matching.itemName}",
                            ),
                        )
                    } else if (now - pendingPartialClaimAtMs >= 2_000L) {
                        pendingPartialClaimAndCancel = null
                    } else {
                        lastProgressAtMs = now
                        return AutomationAction.None
                    }
                }

                // Inventory-first priority: sell any claimed/refunded items before new BUY orders or relists.
                if ((mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) &&
                    hasActionableInventorySell(now)
                ) {
                    if (screen.activeOrders.none { it.isFilled || it.hasClaimable } && !screen.claimAllCoinsHasCoins) {
                        needsManageOrdersSweep = false
                        urgentFillPending = false
                    }
                    return completeSubFlow("Inventory-first sell ready", screen)
                }

                // Prioritize claiming filled orders BEFORE outbid BUY relists!
                val filled = screen.activeOrders.firstOrNull { it.isFilled }
                if (filled != null) {
                    val slug = GuiBazaarMarketSource.normalizeItemId(filled.itemName)
                    val isBuy = filled.side.equals("BUY", ignoreCase = true)
                    val chainedMode = mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF
                    if (isBuy && chainedMode && useFlipOrderOnFullFillProvider() && slug !in flipFallbackItemIds) {
                        pendingFlipOrder = filled
                        step = Step.FLIP_ORDER_OPTIONS
                        return recordAction(
                            now,
                            AutomationAction.ClickSlot(
                                containerId = screen.containerId,
                                slotIndex = filled.slotIndex,
                                button = 1,
                                shift = false,
                                reason = "Open Flip Order options for filled BUY ${filled.itemName}",
                            ),
                        )
                    }
                    flipFallbackItemIds.remove(slug)
                    pendingClaims = listOfNotNull(
                        buildPendingClaim(
                            entry = filled,
                            ordersSnapshot = screen.activeOrders,
                            isFullFill = true,
                            queueInventorySell = isBuy && chainedMode,
                            usePartialRightClick = false,
                            now = now,
                        ),
                    )
                    return recordOrderTxnAction(
                        now,
                        AutomationAction.ClickSlot(
                            containerId = screen.containerId,
                            slotIndex = filled.slotIndex,
                            button = 0,
                            shift = false,
                            reason = "Claim filled ${filled.side} ${filled.itemName}",
                        ),
                    )
                }

                // Immediate outbid BUY relist ("Go to item after cancel") once no filled orders remain.
                if (mode == AutomationMode.AUTO_FLIP && relistAfterCancel != null) {
                    if (screen.activeOrders.none { it.isFilled || it.hasClaimable } && !screen.claimAllCoinsHasCoins) {
                        needsManageOrdersSweep = false
                        urgentFillPending = false
                    }
                    return completeSubFlow("Relisting cancelled outbid buy order", screen)
                }

                if (screen.claimAllCoinsHasCoins && screen.claimAllCoinsSlot != null) {
                    pendingClaims = buildClaimAllCoinsPendingClaims(screen.activeOrders, now)
                    return recordOrderTxnAction(
                        now,
                        AutomationAction.ClickSlot(screen.containerId, screen.claimAllCoinsSlot, reason = "Claim All Coins"),
                    )
                }

                if (mode == AutomationMode.SELL_THEM_OFF) {
                    val openBuy = screen.activeOrders.firstOrNull {
                        !it.isFilled && it.side.equals("BUY", ignoreCase = true)
                    }
                    if (openBuy != null) {
                        if (openBuy.hasClaimable) {
                            pendingClaims = listOfNotNull(
                                buildPendingClaim(
                                    entry = openBuy,
                                    ordersSnapshot = screen.activeOrders,
                                    isFullFill = false,
                                    queueInventorySell = true,
                                    usePartialRightClick = false,
                                    now = now,
                                ),
                            )
                            pendingPartialClaimAndCancel = openBuy
                            pendingPartialClaimAtMs = now
                            pendingCancelDecision = null
                            return recordOrderTxnAction(
                                now,
                                AutomationAction.ClickSlot(
                                    containerId = screen.containerId,
                                    slotIndex = openBuy.slotIndex,
                                    button = 0,
                                    reason = "Sell-off: claim partial BUY ${openBuy.itemName} before cancel",
                                ),
                            )
                        }
                        pendingCancelOrder = openBuy
                        pendingCancelDecision = null
                        step = Step.CANCEL_ORDER_OPTIONS
                        return recordAction(
                            now,
                            AutomationAction.ClickSlot(
                                containerId = screen.containerId,
                                slotIndex = openBuy.slotIndex,
                                reason = "Sell-off: cancel open BUY ${openBuy.itemName}",
                            ),
                        )
                    }
                    needsManageOrdersSweep = false
                    urgentFillPending = false
                    return completeSubFlow("No open buy orders remaining", screen)
                }

                // Check fast outbid relist (default 20s) and stale orders (default >= 300s).
                val staleData = marketDataStaleProvider()
                for (entry in screen.activeOrders) {
                    if (orderTracker.isCancelSuppressed(entry.side, entry.itemName, now)) continue
                    val topPrice = if (staleData) null else marketTopPriceProvider(entry.side, entry.itemName)
                    val decision = orderTracker.shouldCancel(
                        entry = entry,
                        marketTopPrice = topPrice,
                        nowMs = now,
                        minOrderAgeBeforeCancelSec = minOrderAgeBeforeCancelSecProvider(),
                        outbidRelistCooldownSec = outbidRelistCooldownSecProvider(),
                        orderCancelMinutesPerMillion = orderCancelMinutesPerMillionProvider(),
                    )
                    if (decision != null) {
                        if (entry.hasClaimable) {
                            // Claim partial items/coins directly via Left-click FIRST, then cancel the remaining order!
                            pendingClaims = listOfNotNull(
                                buildPendingClaim(
                                    entry = entry,
                                    ordersSnapshot = screen.activeOrders,
                                    isFullFill = false,
                                    queueInventorySell = entry.side.equals("BUY", ignoreCase = true) && mode == AutomationMode.AUTO_FLIP,
                                    usePartialRightClick = false,
                                    now = now,
                                ),
                            )
                            pendingPartialClaimAndCancel = entry
                            pendingPartialClaimAtMs = now
                            pendingCancelDecision = decision
                            return recordOrderTxnAction(
                                now,
                                AutomationAction.ClickSlot(
                                    containerId = screen.containerId,
                                    slotIndex = entry.slotIndex,
                                    button = 0,
                                    reason = "Claim partial ${entry.side} ${entry.itemName} before $decision cancel",
                                ),
                            )
                        }
                        pendingCancelOrder = entry
                        pendingCancelDecision = decision
                        step = Step.CANCEL_ORDER_OPTIONS
                        return recordAction(
                            now,
                            AutomationAction.ClickSlot(
                                containerId = screen.containerId,
                                slotIndex = entry.slotIndex,
                                reason = "Open Order options to cancel ($decision) ${entry.side} ${entry.itemName}",
                            ),
                        )
                    }
                }

                if (screen.activeOrders.none { it.isFilled || it.hasClaimable } && !screen.claimAllCoinsHasCoins) {
                    needsManageOrdersSweep = false
                    urgentFillPending = false
                }
                completeSubFlow("Managed orders ($activeOrdersCount active)", screen)
            }
            else -> AutomationAction.None
        }
    }

    private fun tickAutoFlip(now: Long, screen: ClassifiedBazaarScreen?, signOpen: Boolean): AutomationAction {
        val currentPhase = autoNextMode ?: AutomationMode.MANAGE_ORDERS
        return when (currentPhase) {
            AutomationMode.MANAGE_ORDERS -> {
                val action = tickManageOrders(now, screen)
                if (action is AutomationAction.None && screen?.kind == BazaarScreenKind.MANAGE_ORDERS) {
                    lastProgressAtMs = now
                }
                action
            }
            AutomationMode.BUY_ORDER -> tickBuyOrder(now, screen, signOpen)
            AutomationMode.SELL_OFFER -> tickSellOffer(now, screen, signOpen)
            else -> AutomationAction.None
        }
    }

    private fun enqueuePendingSell(
        itemName: String,
        quantity: Int,
        usePartialRightClick: Boolean,
        highPriority: Boolean = false,
    ) {
        val cleanName = TextSanitizer.vanillaChatText(itemName)
        if (cleanName.isBlank()) return
        val slug = GuiBazaarMarketSource.normalizeItemId(cleanName)
        if (pendingSellItems.any { GuiBazaarMarketSource.normalizeItemId(it.itemName) == slug }) return
        val entry = PendingSellItem(cleanName, quantity.coerceAtLeast(1), usePartialRightClick)
        if (highPriority) {
            pendingSellItems.addFirst(entry)
        } else {
            pendingSellItems.addLast(entry)
        }
    }

    private fun recordInventoryClaimOrEnqueue(
        itemName: String,
        quantity: Int,
        usePartialRightClick: Boolean,
        now: Long,
    ) {
        val cleanName = TextSanitizer.vanillaChatText(itemName)
        if (cleanName.isBlank()) return
        val qty = quantity.coerceAtLeast(1)
        val countProvider = inventoryItemCountProvider
        if (countProvider == null) {
            enqueuePendingSell(cleanName, qty, usePartialRightClick, highPriority = true)
            return
        }
        pendingInventoryCheck = PendingInventoryVerification(
            itemName = cleanName,
            quantity = qty,
            beforeCount = countProvider(cleanName),
            usePartialRightClick = usePartialRightClick,
            recordedAtMs = now,
        )
    }

    private fun resolvePendingInventoryVerification(now: Long) {
        val pending = pendingInventoryCheck ?: return
        val countProvider = inventoryItemCountProvider ?: run {
            pendingInventoryCheck = null
            return
        }
        if (now <= pending.recordedAtMs) return
        val afterCount = countProvider(pending.itemName)
        if (afterCount > pending.beforeCount) {
            pendingInventoryCheck = null
            enqueuePendingSell(pending.itemName, pending.quantity, pending.usePartialRightClick, highPriority = true)
            return
        }
        if (now - pending.recordedAtMs < SACKS_VERIFY_TIMEOUT_MS) {
            return
        }
        pendingInventoryCheck = null
        val slug = GuiBazaarMarketSource.normalizeItemId(pending.itemName)
        if (pendingInventorySellItem != null && GuiBazaarMarketSource.normalizeItemId(pendingInventorySellItem!!) == slug) {
            pendingInventorySellItem = null
        }
        val msg = "Claimed ${pending.itemName} routed to Sacks / not in inventory — skipping inventory sell"
        lastMessage = msg
        onNotification("WARN", msg)
    }

    private fun finalizePendingFlipIfAny(now: Long, recordSellVolume: Boolean = true) {
        val rec = pendingFlipRecord ?: return
        pendingFlipRecord = null
        val sellPrice = targetCustomPrice ?: 0.0
        if (recordSellVolume && sellPrice > 0.0) {
            onTradeVolumeRecorded(sellPrice * rec.quantity.toDouble())
        }
        orderTracker.recordOrderPlaced(
            side = "SELL",
            itemName = rec.itemName,
            expectedPrice = sellPrice,
            quantity = rec.quantity,
            nowMs = now,
        )
    }

    private fun isStopLossHeld(itemName: String, now: Long): Boolean {
        val slug = GuiBazaarMarketSource.normalizeItemId(itemName)
        val until = stopLossHeldUntilMs[slug] ?: return false
        if (now >= until) {
            stopLossHeldUntilMs.remove(slug)
            return false
        }
        return true
    }

    private fun checkStopLoss(itemName: String, sellPrice: Double, now: Long): Boolean {
        val costBasis = itemCostBasisProvider(itemName) ?: return true
        if (!costBasis.isFinite() || costBasis <= 0.0 || !sellPrice.isFinite() || sellPrice <= 0.0) return true
        val taxRate = taxRateProvider().coerceIn(0.0, 1.0)
        val maxLossPct = maxRelistLossPercentProvider().coerceIn(0.0, 50.0)
        val netUnit = sellPrice * (1.0 - taxRate)
        val floorNetUnit = costBasis * (1.0 - maxLossPct / 100.0)
        if (netUnit < floorNetUnit) {
            val slug = GuiBazaarMarketSource.normalizeItemId(itemName)
            stopLossHeldUntilMs[slug] = now + STOP_LOSS_HOLD_MS
            val msg = "Stop-loss held $itemName: sell ${formatPriceForSign(sellPrice)} >${maxLossPct}% below cost ${formatPriceForSign(costBasis)}"
            lastMessage = msg
            onNotification("WARN", msg)
            return false
        }
        return true
    }

    private fun checkSingleItemExposure(itemName: String, newOrderCost: Double, livePurse: Double?): String? {
        val slug = GuiBazaarMarketSource.normalizeItemId(itemName)
        val maxPerItem = maxActiveOrdersPerItemProvider().coerceAtLeast(1)
        val hasPendingSell = pendingSellItems.any { GuiBazaarMarketSource.normalizeItemId(it.itemName) == slug }
        if (slug in activeBuyItemIds) {
            return "Duplicate order blocked: active BUY order already exists for $itemName"
        }
        if (hasPendingSell) {
            return "Duplicate order blocked: pending inventory sell exists for $itemName"
        }
        val activeCount = activeOrderCountsByItem[slug] ?: 0
        if (activeCount >= maxPerItem) {
            return "Single-item cap: $activeCount/$maxPerItem active orders for $itemName"
        }
        if (livePurse != null && livePurse.isFinite() && livePurse > 0.0 && newOrderCost > 0.0) {
            val maxPct = maxSingleItemPursePercentProvider().coerceIn(5.0, 100.0)
            val maxCoins = livePurse * (maxPct / 100.0)
            val existingCoins = activeOrderCoinsByItem[slug] ?: 0.0
            if (existingCoins + newOrderCost > maxCoins) {
                return "Single-item exposure cap: ${itemName} exceeds ${maxPct}% of purse"
            }
        }
        return null
    }

    private fun isConfirmSellSuppressed(itemName: String, now: Long): Boolean {
        val slug = GuiBazaarMarketSource.normalizeItemId(itemName)
        val until = confirmSellSuppressedUntilMs[slug] ?: return false
        if (now >= until) {
            confirmSellSuppressedUntilMs.remove(slug)
            return false
        }
        return true
    }

    private fun hasActionableInventorySell(now: Long): Boolean {
        if (pendingSellItems.any { !isStopLossHeld(it.itemName, now) && !isConfirmSellSuppressed(it.itemName, now) }) return true
        val held = heldSellItemProvider()?.trim().orEmpty()
        if (held.isNotEmpty()) {
            val slug = GuiBazaarMarketSource.normalizeItemId(held)
            if (slug !in activeSellItemIds && !isStopLossHeld(held, now) && !isConfirmSellSuppressed(held, now)) return true
        }
        return false
    }

    private fun pollNextActionablePendingSell(now: Long): PendingSellItem? {
        val count = pendingSellItems.size
        repeat(count) {
            val item = pendingSellItems.removeFirst()
            if (isStopLossHeld(item.itemName, now) || isConfirmSellSuppressed(item.itemName, now)) {
                pendingSellItems.addLast(item)
            } else {
                val topSell = if (marketDataStaleProvider()) null else marketTopPriceProvider("SELL", item.itemName)?.takeIf { it > 0.0 }
                if (topSell != null && !checkStopLoss(item.itemName, (topSell - 0.1).coerceAtLeast(0.1), now)) {
                    pendingSellItems.addLast(item)
                } else {
                    return item
                }
            }
        }
        return null
    }

    private fun sweepIntervalMs(): Long =
        maxOf(15_000L, outbidRelistCooldownSecProvider().coerceAtLeast(0L) * 1_000L)

    private fun shouldSweepManageOrders(now: Long): Boolean =
        urgentFillPending ||
            needsManageOrdersSweep ||
            activeOrdersCount >= maxActiveOrdersProvider().coerceAtLeast(1) ||
            lastManageOrdersSweepMs == 0L ||
            (now - lastManageOrdersSweepMs) >= sweepIntervalMs()

    private fun parseUnclaimedUnitsOrLog(entry: ActiveOrderEntry): Int? {
        val parsed = BazaarScreenClassifier.parseUnclaimedUnits(entry, taxRateProvider())
        if (parsed == null) {
            onNotification(
                "WARN",
                "Could not read unclaimed amount from ${entry.side} ${entry.itemName} lore (not guessing): ${entry.lore}",
            )
        }
        return parsed
    }

    private fun buildPendingClaim(
        entry: ActiveOrderEntry,
        ordersSnapshot: List<ActiveOrderEntry>,
        isFullFill: Boolean,
        queueInventorySell: Boolean,
        usePartialRightClick: Boolean,
        now: Long,
        preParsedUnits: Int? = null,
    ): PendingClaimItem? {
        val unclaimed = preParsedUnits ?: parseUnclaimedUnitsOrLog(entry) ?: return null
        if (unclaimed <= 0) return null
        val sig = ClaimOrderSignature.from(entry)
        val tax = taxRateProvider()
        val sumForSig = ordersSnapshot
            .filter { ClaimOrderSignature.from(it) == sig }
            .sumOf { BazaarScreenClassifier.parseUnclaimedUnits(it, tax) ?: 0 }
            .coerceAtLeast(unclaimed)
        val cleanName = TextSanitizer.vanillaChatText(entry.itemName)
        val beforeInv = if (queueInventorySell) inventoryItemCountProvider?.invoke(cleanName) else null
        return PendingClaimItem(
            signature = sig,
            side = entry.side.uppercase(Locale.ROOT),
            itemName = entry.itemName,
            pricePerUnit = entry.pricePerUnit ?: 0.0,
            unclaimedUnits = unclaimed,
            totalUnclaimedForSignature = sumForSig,
            isFullFill = isFullFill,
            queueInventorySellAfterClaim = queueInventorySell,
            usePartialRightClick = usePartialRightClick,
            beforeInventoryCount = beforeInv,
            clickedAtMs = now,
        )
    }

    private fun buildClaimAllCoinsPendingClaims(
        ordersSnapshot: List<ActiveOrderEntry>,
        now: Long,
    ): List<PendingClaimItem> {
        val bySignature = LinkedHashMap<ClaimOrderSignature, MutableList<Pair<ActiveOrderEntry, Int>>>()
        for (order in ordersSnapshot) {
            if (!order.side.equals("SELL", ignoreCase = true)) continue
            if (!order.hasClaimable && !order.isFilled && order.unclaimedCoins == null) continue
            val units = parseUnclaimedUnitsOrLog(order) ?: continue
            if (units <= 0) continue
            val sig = ClaimOrderSignature.from(order)
            bySignature.getOrPut(sig) { ArrayList() }.add(order to units)
        }
        return bySignature.map { (sig, entries) ->
            val first = entries.first().first
            val totalUnits = entries.sumOf { it.second }
            PendingClaimItem(
                signature = sig,
                side = "SELL",
                itemName = first.itemName,
                pricePerUnit = first.pricePerUnit ?: 0.0,
                unclaimedUnits = totalUnits,
                totalUnclaimedForSignature = totalUnits,
                isFullFill = entries.any { it.first.isFilled },
                queueInventorySellAfterClaim = false,
                usePartialRightClick = false,
                beforeInventoryCount = null,
                clickedAtMs = now,
            )
        }
    }

    private fun resolvePendingClaims(screen: ClassifiedBazaarScreen, now: Long) {
        if (!screen.isManageOrdersLoaded || pendingClaims.isEmpty()) return
        val claims = pendingClaims
        pendingClaims = emptyList()
        val tax = taxRateProvider()
        for (pc in claims) {
            val matchingOrders = screen.activeOrders.filter { ClaimOrderSignature.from(it) == pc.signature }
            var currentTotal = 0
            var unreadableRemaining = false
            for (order in matchingOrders) {
                val parsed = BazaarScreenClassifier.parseUnclaimedUnits(order, tax)
                if (parsed != null) {
                    currentTotal += parsed
                } else if (order.hasClaimable || order.isFilled) {
                    onNotification(
                        "WARN",
                        "Could not read unclaimed amount while verifying ${order.side} ${order.itemName} (not guessing): ${order.lore}",
                    )
                    unreadableRemaining = true
                    break
                }
            }
            if (unreadableRemaining) {
                continue
            }
            val claimedDelta = min(pc.unclaimedUnits, (pc.totalUnclaimedForSignature - currentTotal).coerceAtLeast(0))
            if (claimedDelta <= 0) {
                continue
            }
            if (pc.isFullFill) {
                orderTracker.recordOrderFilled(pc.side, pc.itemName, now)
            }
            onOrderFilledOrFlipped?.invoke(pc.side, pc.itemName, claimedDelta, pc.pricePerUnit)
            if (pc.queueInventorySellAfterClaim) {
                val cleanName = TextSanitizer.vanillaChatText(pc.itemName)
                pendingInventorySellItem = cleanName
                val countProvider = inventoryItemCountProvider
                if (countProvider == null || pc.beforeInventoryCount == null) {
                    enqueuePendingSell(cleanName, claimedDelta, pc.usePartialRightClick, highPriority = true)
                } else if (countProvider(cleanName) > pc.beforeInventoryCount) {
                    enqueuePendingSell(cleanName, claimedDelta, pc.usePartialRightClick, highPriority = true)
                } else {
                    pendingInventoryCheck = PendingInventoryVerification(
                        itemName = cleanName,
                        quantity = claimedDelta,
                        beforeCount = pc.beforeInventoryCount,
                        usePartialRightClick = pc.usePartialRightClick,
                        recordedAtMs = pc.clickedAtMs,
                    )
                }
            }
        }
    }

    private fun tryStartNextInventorySell(now: Long, currentScreen: ClassifiedBazaarScreen?): AutomationAction? {
        val staleData = marketDataStaleProvider()
        pollNextActionablePendingSell(now)?.let { pending ->
            targetItemName = pending.itemName
            targetQuantity = pending.quantity
            targetCustomPrice = null
            expectedReferencePrice = if (staleData) {
                null
            } else {
                marketTopPriceProvider("SELL", pending.itemName)
                    ?.takeIf { it > 0.0 }
                    ?.let { (it - 0.1).coerceAtLeast(0.1) }
            }
            activeSellPartialRightClick = pending.usePartialRightClick
            prepareNavigation()
            autoNextMode = AutomationMode.SELL_OFFER
            lastMessage = if (pending.usePartialRightClick) {
                "Selling partial fill: $targetItemName"
            } else {
                "Auto-flip sell: $targetItemName"
            }
            if (currentScreen != null && !pending.usePartialRightClick) {
                BazaarScreenClassifier.findPlayerInventorySlot(currentScreen, pending.itemName)?.let { invSlot ->
                    step = Step.ITEM_OPEN_SELL
                    return recordAction(
                        now,
                        AutomationAction.ClickSlot(
                            currentScreen.containerId,
                            invSlot.slotIndex,
                            button = 0,
                            reason = "Click ${pending.itemName} in inventory to sell",
                        ),
                    )
                }
                if (currentScreen.kind == BazaarScreenKind.MANAGE_ORDERS && currentScreen.goBackSlot != null) {
                    step = Step.ITEM_OPEN_SELL
                    return recordAction(
                        now,
                        AutomationAction.ClickSlot(
                            currentScreen.containerId,
                            currentScreen.goBackSlot,
                            button = 0,
                            reason = "Go back to Bazaar to sell ${pending.itemName}",
                        ),
                    )
                }
            }
            return if (currentScreen != null) AutomationAction.CloseScreen else tickNavigationOpen(now)
        }

        val heldItem = heldSellItemProvider()?.trim().orEmpty()
        if (heldItem.isNotEmpty()) {
            val heldSlug = GuiBazaarMarketSource.normalizeItemId(heldItem)
            val alreadySelling = heldSlug in activeSellItemIds
            val heldByStopLoss = isStopLossHeld(heldItem, now)
            val suppressedSell = isConfirmSellSuppressed(heldItem, now)
            val topSell = if (staleData) null else marketTopPriceProvider("SELL", heldItem)?.takeIf { it > 0.0 }
            val allowedByStopLoss = topSell == null || checkStopLoss(heldItem, (topSell - 0.1).coerceAtLeast(0.1), now)
            if (!alreadySelling && !heldByStopLoss && !suppressedSell && allowedByStopLoss) {
                targetItemName = TextSanitizer.vanillaChatText(heldItem)
                targetQuantity = 0
                targetCustomPrice = null
                expectedReferencePrice = topSell?.let { (it - 0.1).coerceAtLeast(0.1) }
                activeSellPartialRightClick = false
                prepareNavigation()
                autoNextMode = AutomationMode.SELL_OFFER
                lastMessage = if (mode == AutomationMode.SELL_THEM_OFF) {
                    "Sell-off selling: $targetItemName"
                } else {
                    "Inventory-first sell: $targetItemName"
                }
                if (currentScreen != null) {
                    BazaarScreenClassifier.findPlayerInventorySlot(currentScreen, targetItemName)?.let { invSlot ->
                        step = Step.ITEM_OPEN_SELL
                        return recordAction(
                            now,
                            AutomationAction.ClickSlot(
                                currentScreen.containerId,
                                invSlot.slotIndex,
                                button = 0,
                                reason = "Click $targetItemName in inventory to sell",
                            ),
                        )
                    }
                    return AutomationAction.CloseScreen
                }
                return tickNavigationOpen(now)
            }
        }
        return null
    }

    private fun tryStartNextBuyOrder(now: Long, currentScreen: ClassifiedBazaarScreen?): AutomationAction? {
        if (urgentFillPending) return null
        if (marketDataStaleProvider()) {
            lastMessage = "Paused: market data stale"
            return null
        }
        val maxOrders = maxActiveOrdersProvider().coerceAtLeast(1)
        if (activeOrdersCount >= maxOrders) return null
        val remainingDaily = dailyLimitRemainingProvider()
        if (isDailyLimitChatActive(now) || remainingDaily <= 0.0) {
            lastMessage = "Daily Bazaar limit reached"
            return null
        }
        val livePurse = livePurseProvider()
        if (requireLivePurseProvider() && livePurse == null) {
            lastMessage = "Paused: live scoreboard purse unavailable"
            return null
        }

        val effectiveBudget = livePurse?.let { min(maxOrderBudgetProvider(), it) } ?: maxOrderBudgetProvider()
        val maxQtyLimit = orderSizeLimitProvider().coerceIn(1, MAX_ORDER_QTY)
        val maxPrice = maxPricePerItemProvider().takeIf { it.isFinite() && it > 0.0 }
        val excludedIds = LinkedHashSet<String>(activeOrderItemIds)
        for (pending in pendingSellItems) {
            excludedIds.add(GuiBazaarMarketSource.normalizeItemId(pending.itemName))
        }
        val next = autoPortfolioProvider?.invoke(excludedIds)?.firstOrNull { candidate ->
            if (!itemQuoteFreshProvider(candidate.displayName)) return@firstOrNull false
            if (maxPrice != null && candidate.entryBuyPrice > maxPrice) return@firstOrNull false
            val candCapCoins = if (livePurse != null && livePurse.isFinite() && livePurse > 0.0) {
                val maxPct = maxSingleItemPursePercentProvider().coerceIn(5.0, 100.0)
                val slug = GuiBazaarMarketSource.normalizeItemId(candidate.displayName)
                val existingCoins = activeOrderCoinsByItem[slug] ?: 0.0
                minOf(effectiveBudget, remainingDaily, (livePurse * (maxPct / 100.0) - existingCoins).coerceAtLeast(0.0))
            } else {
                min(effectiveBudget, remainingDaily)
            }
            val qty = sizedQtyWithHeadroom(
                requestedQty = candidate.recommendedQuantity.coerceIn(1, maxQtyLimit),
                unitPrice = candidate.entryBuyPrice,
                capCoins = candCapCoins,
            )
            if (qty <= 0) return@firstOrNull false
            val estCost = candidate.entryBuyPrice * qty
            candidate.itemId !in excludedIds &&
                !orderTracker.isSuppressed("BUY", candidate.displayName, now) &&
                estCost <= effectiveBudget &&
                estCost <= remainingDaily &&
                checkSingleItemExposure(candidate.displayName, estCost, livePurse) == null
        } ?: return null

        val unstackable = UnstackableItems.isUnstackableItem(next.displayName, next.itemId)
        val invCappedQty = min(
            maxQtyLimit,
            UnstackableItems.capQuantityForInventory(
                requestedQty = next.recommendedQuantity,
                freeSlots = freeInventorySlotsProvider(),
                unstackable = unstackable,
            ),
        )
        val budgetHeadroomQty = sizedQtyWithHeadroom(invCappedQty, next.entryBuyPrice, effectiveBudget)
        val dailyCapQty = sizedQtyWithHeadroom(invCappedQty, next.entryBuyPrice, remainingDaily)
        val exposureHeadroomQty = if (livePurse != null && livePurse.isFinite() && livePurse > 0.0) {
            val maxPct = maxSingleItemPursePercentProvider().coerceIn(5.0, 100.0)
            val slug = GuiBazaarMarketSource.normalizeItemId(next.displayName)
            val existingCoins = activeOrderCoinsByItem[slug] ?: 0.0
            val remainingExposure = (livePurse * (maxPct / 100.0) - existingCoins).coerceAtLeast(0.0)
            sizedQtyWithHeadroom(invCappedQty, next.entryBuyPrice, remainingExposure)
        } else {
            invCappedQty
        }
        val cappedQty = minOf(invCappedQty, budgetHeadroomQty, dailyCapQty, exposureHeadroomQty)
        val orderCost = next.entryBuyPrice * cappedQty
        if (cappedQty > 0 && orderCost <= effectiveBudget && orderCost <= remainingDaily &&
            checkSingleItemExposure(next.displayName, orderCost, livePurse) == null
        ) {
            targetItemName = TextSanitizer.vanillaChatText(next.displayName)
            targetQuantity = cappedQty.coerceIn(1, maxQtyLimit)
            // Always click slot 12 (Top Order +0.1) on normal AUTO_FLIP orders; keep reference for ±10% Confirm check!
            targetCustomPrice = null
            expectedReferencePrice = next.entryBuyPrice
            expectedExitSellPrice = next.exitSellPrice
            prepareNavigation()
            autoNextMode = AutomationMode.BUY_ORDER
            lastMessage = "Auto-flip buy: ${targetQuantity}x $targetItemName"
            return if (currentScreen != null) AutomationAction.CloseScreen else tickNavigationOpen(now)
        }
        if (cappedQty > 0 && orderCost > remainingDaily) {
            lastMessage = "Daily Bazaar limit reached"
        }
        return null
    }

    private fun completeSubFlow(summary: String, currentScreen: ClassifiedBazaarScreen? = null): AutomationAction {
        if (mode != AutomationMode.AUTO_FLIP && mode != AutomationMode.SELL_THEM_OFF) {
            return finish(summary)
        }

        val now = clockMs()
        if (submitSent) {
            pendingSubmitVerification = null
            consecutiveConfirmSkips = 0
            currentSubmitRetryCount = 0
        }
        lastProgressAtMs = now
        submitSent = false
        confirmClicked = false
        openedBzCommandSent = false
        pendingCancelOrder = null
        pendingCancelDecision = null
        pendingFlipOrder = null
        waitingForFlipResult = false
        activeSellPartialRightClick = false
        expectedExitSellPrice = null
        lastMessage = summary

        if (autoNextMode == AutomationMode.MANAGE_ORDERS) {
            resolvePendingInventoryVerification(now)
            if (pendingPartialClaimAndCancel != null) {
                return AutomationAction.None
            }

            // 1-2. Inventory-First Priority Queue (pending claims/refunds + live held flip items).
            tryStartNextInventorySell(now, currentScreen)?.let { return it }
            if (mode == AutomationMode.SELL_THEM_OFF) {
                val held = heldSellItemProvider()?.trim().orEmpty()
                val hasUnsoldHeld = held.isNotEmpty() && GuiBazaarMarketSource.normalizeItemId(held) !in activeSellItemIds
                if (pendingSellItems.isNotEmpty() || hasUnsoldHeld) {
                    val nextExpiry = (confirmSellSuppressedUntilMs.values + stopLossHeldUntilMs.values)
                        .filter { it > now }
                        .minOrNull()
                    backoffUntilMs = maxOf(now + 1_000L, nextExpiry ?: (now + cooldownBackoffMs))
                    lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
                    lastMessage = "Sell-off waiting for suppressed/held items to retry"
                    return AutomationAction.None
                }
                return finish("Sell-off complete")
            }

            // 3. Relist cancelled outbid BUY order ONLY if it still passes freshness, profit, budget, and exposure checks.
            if (mode == AutomationMode.AUTO_FLIP) {
                relistAfterCancel?.let { req ->
                    relistAfterCancel = null
                    val remainingDaily = dailyLimitRemainingProvider()
                    val livePurse = livePurseProvider()
                    val staleData = marketDataStaleProvider()
                    val canRelist = !staleData &&
                        itemQuoteFreshProvider(req.itemName) &&
                        !isDailyLimitChatActive(now) &&
                        remainingDaily > 0.0 &&
                        (!requireLivePurseProvider() || livePurse != null)
                    if (canRelist) {
                        val reqSlug = GuiBazaarMarketSource.normalizeItemId(req.itemName)
                        val excludedIds = LinkedHashSet<String>(activeOrderItemIds)
                        for (pending in pendingSellItems) {
                            excludedIds.add(GuiBazaarMarketSource.normalizeItemId(pending.itemName))
                        }
                        val refreshed = autoPortfolioProvider?.invoke(excludedIds)?.firstOrNull { cand ->
                            cand.itemId.equals(reqSlug, ignoreCase = true) ||
                                GuiBazaarMarketSource.normalizeItemId(cand.displayName) == reqSlug
                        }
                        val maxPrice = maxPricePerItemProvider().takeIf { it.isFinite() && it > 0.0 }
                        if (refreshed != null &&
                            refreshed.netProfitPerUnit > 0.0 &&
                            refreshed.entryBuyPrice.isFinite() &&
                            refreshed.entryBuyPrice > 0.0
                        ) {
                            val liveBuyEntry = marketTopPriceProvider("BUY", req.itemName)
                                ?.takeIf { it.isFinite() && it > 0.0 }
                                ?.let { it + 0.1 }
                            val liveSellExit = marketTopPriceProvider("SELL", req.itemName)
                                ?.takeIf { it.isFinite() && it > 0.0 }
                                ?.let { (it - 0.1).coerceAtLeast(0.0) }
                            val effectiveEntryBuy = maxOf(refreshed.entryBuyPrice, liveBuyEntry ?: refreshed.entryBuyPrice)
                            val effectiveExitSell = minOf(refreshed.exitSellPrice, liveSellExit ?: refreshed.exitSellPrice)
                            val taxRate = taxRateProvider().coerceIn(0.0, 1.0)
                            val liveNetProfitPerUnit = effectiveExitSell * (1.0 - taxRate) - effectiveEntryBuy
                            if (liveNetProfitPerUnit > 0.0 && (maxPrice == null || effectiveEntryBuy <= maxPrice)) {
                                val effectiveBudget = livePurse?.let { min(maxOrderBudgetProvider(), it) } ?: maxOrderBudgetProvider()
                                val maxQtyLimit = orderSizeLimitProvider().coerceIn(1, MAX_ORDER_QTY)
                                val unstackable = UnstackableItems.isUnstackableItem(refreshed.displayName, refreshed.itemId)
                                val invCap = UnstackableItems.capQuantityForInventory(
                                    requestedQty = min(req.quantity, refreshed.recommendedQuantity),
                                    freeSlots = freeInventorySlotsProvider(),
                                    unstackable = unstackable,
                                )
                                val budgetCap = sizedQtyWithHeadroom(invCap, effectiveEntryBuy, effectiveBudget)
                                val dailyCap = sizedQtyWithHeadroom(invCap, effectiveEntryBuy, remainingDaily)
                                val exposureCap = if (livePurse != null && livePurse.isFinite() && livePurse > 0.0) {
                                    val maxPct = maxSingleItemPursePercentProvider().coerceIn(5.0, 100.0)
                                    val existingCoins = activeOrderCoinsByItem[reqSlug] ?: 0.0
                                    val remainingExposure = (livePurse * (maxPct / 100.0) - existingCoins).coerceAtLeast(0.0)
                                    sizedQtyWithHeadroom(invCap, effectiveEntryBuy, remainingExposure)
                                } else {
                                    MAX_ORDER_QTY
                                }
                                val safeQty = minOf(invCap, maxQtyLimit, budgetCap, dailyCap, exposureCap)
                                val relistCost = effectiveEntryBuy * safeQty.toDouble()
                                val exposureErr = checkSingleItemExposure(refreshed.displayName, relistCost, livePurse)
                                if (safeQty > 0 &&
                                    relistCost <= effectiveBudget &&
                                    relistCost <= remainingDaily &&
                                    exposureErr == null
                                ) {
                                    targetItemName = TextSanitizer.vanillaChatText(refreshed.displayName)
                                    targetQuantity = safeQty
                                    targetCustomPrice = null
                                    expectedReferencePrice = effectiveEntryBuy
                                    expectedExitSellPrice = effectiveExitSell
                                    prepareNavigation()
                                    autoNextMode = AutomationMode.BUY_ORDER
                                    lastMessage = "Relisting outbid BUY: ${targetQuantity}x $targetItemName"
                                    return AutomationAction.CloseScreen
                                }
                            }
                        }
                        lastMessage = "Skipped relist of ${req.itemName}: flip no longer passes profit/budget checks"
                    } else if (staleData) {
                        lastMessage = "Paused: market data stale"
                    }
                }
            }

            // 4. Place new BUY order when slots/purse/exposure/freshness allow (blocked while urgent buy fill awaits claim).
            val maxOrders = maxActiveOrdersProvider().coerceAtLeast(1)
            if (!urgentFillPending && activeOrdersCount < maxOrders) {
                if (marketDataStaleProvider()) {
                    lastMessage = "Paused: market data stale"
                    backoffUntilMs = now + cooldownBackoffMs
                    return AutomationAction.None
                }
                if (isDailyLimitChatActive(now) || dailyLimitRemainingProvider() <= 0.0) {
                    lastMessage = "Daily Bazaar limit reached"
                    backoffUntilMs = now + cooldownBackoffMs
                    return AutomationAction.None
                }
                if (requireLivePurseProvider() && livePurseProvider() == null) {
                    lastMessage = "Paused: live scoreboard purse unavailable"
                    backoffUntilMs = now + cooldownBackoffMs
                    return AutomationAction.None
                }
                tryStartNextBuyOrder(now, currentScreen)?.let { return it }
            }

            // 5. Idle-only THINKING pause (no pending sells, claims, cancels, or queued orders).
            if (thinkPauseEnabledProvider()) {
                val thinkMs = nextThinkPauseMs()
                if (thinkMs > 0L) {
                    thinkUntilMs = now + thinkMs
                    lastProgressAtMs = maxOf(lastProgressAtMs, thinkUntilMs)
                    lastMessage = "Thinking (${(thinkMs + 999L) / 1_000L}s)"
                    return AutomationAction.None
                }
            }
            backoffUntilMs = now + cooldownBackoffMs
            return AutomationAction.None
        }

        // After finishing a BUY_ORDER or SELL_OFFER in AUTO_FLIP:
        // 1. Chain straight into pending inventory sells if any.
        if (mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) {
            tryStartNextInventorySell(now, currentScreen)?.let { return it }
        }
        // 2. Chain straight into the next BUY order if no Manage Orders sweep is needed.
        if (mode == AutomationMode.AUTO_FLIP && !shouldSweepManageOrders(now)) {
            tryStartNextBuyOrder(now, currentScreen)?.let { return it }
        }

        // 3. Otherwise sweep Manage Orders (initial scan, chat fill, full slots, sweep interval elapsed, or no queued BUY).
        autoNextMode = AutomationMode.MANAGE_ORDERS
        step = Step.OPEN_MANAGE
        return AutomationAction.None
    }

    private fun finish(summary: String): AutomationAction.Completed {
        mode = AutomationMode.IDLE
        step = Step.OPEN_BZ
        autoPortfolioProvider = null
        autoNextMode = null
        pendingCancelOrder = null
        pendingCancelDecision = null
        pendingPartialClaimAndCancel = null
        pendingPartialClaimAtMs = 0L
        pendingFlipOrder = null
        pendingFlipRecord = null
        pendingInventoryCheck = null
        relistAfterCancel = null
        pendingClaims = emptyList()
        confirmSellSuppressedUntilMs.clear()
        pendingSubmitVerification = null
        pendingChatSkipSide = null
        pendingChatSkipReason = null
        confirmClicked = false
        activeSellPartialRightClick = false
        waitingForFlipResult = false
        pendingInventorySellItem = null
        targetCustomPrice = null
        expectedReferencePrice = null
        expectedExitSellPrice = null
        consecutiveCooldownWarnings = 0
        consecutiveConfirmSkips = 0
        currentSubmitRetryCount = 0
        paused = false
        thinkUntilMs = 0L
        menuRoute = emptyList()
        menuRouteIndex = 0
        switchedFromMainCategory = false
        openedBzCommandSent = false
        submitSent = false
        lastManageOrdersSweepMs = 0L
        needsManageOrdersSweep = false
        urgentFillPending = false
        orderTxnWaitUntilMs = 0L
        lastMessage = summary
        return AutomationAction.Completed(summary)
    }

    private fun recordOrderTxnAction(now: Long, action: AutomationAction): AutomationAction {
        val delayMs = maxOf(actionDelayMsProvider().coerceAtLeast(0L), ORDER_TRANSACTION_DELAY_MS)
        orderTxnWaitUntilMs = now + delayMs
        return recordAction(now, action)
    }

    private fun sendCleanCommand(command: String): AutomationAction.SendCommand =
        AutomationAction.SendCommand(TextSanitizer.vanillaChatText(command))

    private fun cleanSign(text: String, reason: String): AutomationAction.TypeSignAndSubmit =
        AutomationAction.TypeSignAndSubmit(TextSanitizer.vanillaChatText(text), reason)

    private fun recordAction(
        now: Long,
        action: AutomationAction,
        advanceProgress: Boolean = true,
    ): AutomationAction {
        lastActionAtMs = now
        if (advanceProgress) {
            lastProgressAtMs = now
        }
        return action
    }
}
