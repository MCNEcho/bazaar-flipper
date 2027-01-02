package com.bazaarflipper.client

import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.FlipSpeed
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.engine.EssenceItems
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.engine.ItemStackLimits
import com.bazaarflipper.engine.UnstackableItems
import com.bazaarflipper.market.BazaarCatalogResolver
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.GardenMutations
import com.bazaarflipper.market.GuiBazaarMarketSource
import com.bazaarflipper.profit.OrderJournal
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
    private val LIMBO_LINE_PATTERNS: List<Pair<String, Regex>> = listOf(
        "you were spawned in limbo" to Regex("""^you were spawned in limbo\b""", RegexOption.IGNORE_CASE),
        "routed to limbo" to Regex("""^an exception occurred in your connection.*routed to limbo\b""", RegexOption.IGNORE_CASE),
        "sent to limbo" to Regex("""^(?:you have been |you were )?(?:sent|routed) to limbo\b""", RegexOption.IGNORE_CASE),
        "you are afk. move around a bit" to Regex("""^you are afk\.\s*move around a bit\b""", RegexOption.IGNORE_CASE),
    )

    private val SAFETY_SUBSTRING_PATTERNS = listOf(
        "evacuating to hub",
        "evacuating to your island",
        "game update",
        "scheduled reboot",
        "server will restart",
        "you were spawned in limbo",
        "an exception occurred in your connection",
    )

    private val SAFETY_LINE_PATTERNS: List<Pair<String, Regex>> = listOf(
        "sending to server" to Regex("""^sending to server\b""", RegexOption.IGNORE_CASE),
        "sending you to" to Regex("""^sending you to\s+\S+""", RegexOption.IGNORE_CASE),
        "warping..." to Regex("""^warping\.\.\.$""", RegexOption.IGNORE_CASE),
        "a kick occurred in your connection" to Regex("""^a kick occurred in your connection\b""", RegexOption.IGNORE_CASE),
        "you were kicked while joining" to Regex("""^you were kicked while joining\b""", RegexOption.IGNORE_CASE),
        "cannot join skyblock" to Regex("""^cannot join skyblock\b""", RegexOption.IGNORE_CASE),
        "problem joining skyblock" to Regex("""^there was a problem joining skyblock\b""", RegexOption.IGNORE_CASE),
        "connection throttled" to Regex("""^connection throttled\b""", RegexOption.IGNORE_CASE),
        "dynamic pool error" to Regex("""^dynamic pool error\b""", RegexOption.IGNORE_CASE),
        "server closed" to Regex("""^server closed\b""", RegexOption.IGNORE_CASE),
    )

    private val CHANNEL_CHAT_REGEX = Regex(
        """^(?:(?:guild|officer|party|co-op|coop)\s*>|(?:from|to)\s+(?:\[[^\]]+\]\s*)*[A-Za-z0-9_]{1,16}\s*:)""",
        RegexOption.IGNORE_CASE,
    )

    private val NPC_CHAT_REGEX = Regex(
        """^\[NPC\]\s+[^:]{1,40}:""",
        RegexOption.IGNORE_CASE,
    )

    private val PLAYER_CHAT_COLON_REGEX = Regex(
        """^(?:(?:[^\w:\s]+\s*)|(?:\[[^\]]+\]\s*))*[A-Za-z0-9_]{1,16}(?:\s*\[[^\]]+\])?\s*:""",
    )

    fun isPlayerChatMessage(rawMessage: String): Boolean {
        val clean = TextSanitizer.vanillaChatText(rawMessage).trim()
        if (clean.isEmpty()) return false
        if (CHANNEL_CHAT_REGEX.containsMatchIn(clean)) return true
        if (NPC_CHAT_REGEX.containsMatchIn(clean)) return true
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
        val clean = TextSanitizer.vanillaChatText(rawMessage).trim()
        if (clean.isEmpty() || isPlayerChatMessage(clean)) return null
        val lower = clean.lowercase(Locale.ROOT)
        val matched = LIMBO_LINE_PATTERNS.firstOrNull { (_, regex) -> regex.containsMatchIn(clean) }?.first
            ?: SAFETY_SUBSTRING_PATTERNS.firstOrNull { lower.contains(it) }
            ?: SAFETY_LINE_PATTERNS.firstOrNull { (_, regex) -> regex.containsMatchIn(clean) }?.first
            ?: return null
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
    private val portfolioCapitalProvider: () -> Double? = { null },
    private val requireLivePurseProvider: () -> Boolean = { false },
    private val requireVerifiedBazaarCatalogProvider: () -> Boolean = { true },
    private val excludeGardenMutationsProvider: () -> Boolean = { true },
    private val freeInventorySlotsProvider: () -> Int = { UnstackableItems.MAIN_INVENTORY_SIZE },
    private val confirmTolerancePercentProvider: () -> Double = { 10.0 },
    private val minOrderAgeBeforeCancelSecProvider: () -> Long = { 300L },
    private val outbidRelistCooldownSecProvider: () -> Long = { 20L },
    private val thinkPauseEnabledProvider: () -> Boolean = { false },
    private val thinkPauseRangeMsProvider: () -> LongRange = { 2_000L..4_000L },
    private val humanizedPacingEnabledProvider: () -> Boolean = { false },
    private val flipSpeedProvider: () -> FlipSpeed = { FlipSpeed.NORMAL },
    private val flipStyleProvider: () -> FlipStyle = { FlipStyle.ACTIVE },
    private val naturalBreaksEnabledProvider: () -> Boolean = { false },
    private val humanizedPacer: HumanizedPacer = HumanizedPacer(),
    private val purseFloorReserveCoinsProvider: () -> Double = { 0.0 },
    private val heldLedgerPositionsProvider: () -> Map<String, Double> = { emptyMap() },
    private val orderCancelMinutesPerMillionProvider: () -> Double = { 15.0 },
    private val cancelSuppressSecProvider: () -> Long = { 30L },
    private val marketTopPriceProvider: (side: String, itemName: String) -> Double? = { _, _ -> null },
    private val marketQuoteProvider: (itemName: String) -> BazaarQuote? = { null },
    private val heldSellItemProvider: () -> String? = { null },
    private val heldSellItemsProvider: (() -> List<String>)? = null,
    private val dailyLimitRemainingProvider: () -> Double = { Double.MAX_VALUE },
    private val taxRateProvider: () -> Double = { 0.0125 },
    private val taxTierProvider: () -> BazaarTaxTier = { BazaarTaxTier.NONE },
    private val budgetFractionOfPurseProvider: () -> Double = { 0.20 },
    private val dynamicSlotScalingEnabledProvider: () -> Boolean = { false },
    private val earlyPartialBuyHarvestEnabledProvider: () -> Boolean = { false },
    private val partialHarvestMinCoinsProvider: () -> Double = { 2_000_000.0 },
    private val timedStopLossEscapeMinutesProvider: () -> Int = { 0 },
    private val maxSessionStopLossCoinsProvider: () -> Double = { 5_000_000.0 },
    private val baselineReadyProvider: (candidate: FlipCandidate) -> Boolean = { true },
    private val suppressServerSafetyProvider: () -> Boolean = { false },
    private val onServerSafetyPause: ((reason: String) -> Unit)? = null,
    private val onServerTooLaggy: ((reason: String) -> Unit)? = null,
    private val onStuckMenuOpenRecovery: ((reason: String) -> Boolean)? = null,
    private val maxRelistLossPercentProvider: () -> Double = { 5.0 },
    private val maxActiveOrdersPerItemProvider: () -> Int = { 1 },
    private val maxSingleItemPursePercentProvider: () -> Double = { 25.0 },
    private val maxPricePerItemProvider: () -> Double = { 0.0 },
    private val orderSizeLimitProvider: () -> Int = { MAX_ORDER_QTY },
    private val marketDataStaleProvider: () -> Boolean = { false },
    private val itemQuoteFreshProvider: (itemName: String) -> Boolean = { true },
    private val itemCostBasisProvider: (itemName: String) -> Double? = { null },
    private val isItemBlacklistedProvider: (itemName: String) -> Boolean = { false },
    private val inventoryItemCountProvider: ((itemName: String) -> Int)? = null,
    private val onNotification: (level: String, message: String) -> Unit = { _, _ -> },
    private val onDiagnosticLog: (level: String, message: String) -> Unit = { _, _ -> },
    private val onTradeVolumeRecorded: (Double) -> Unit = {},
    private val onTradeVolumeReverted: (Double) -> Unit = {},
    private val onOrderClaimed: ((side: String, itemName: String, quantity: Int, totalCoins: Double, unitPrice: Double) -> Unit)? = null,
    private val onInstantSold: ((itemName: String, quantity: Int, totalCoins: Double) -> Unit)? = null,
    private val onPositionCleared: ((itemName: String) -> Unit)? = null,
    val orderTracker: BazaarOrderTracker = BazaarOrderTracker(clockMs),
    val orderJournal: OrderJournal = OrderJournal(clockMs),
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

    private data class AwaitingClaimCheck(
        val label: String,
        val side: String,
        val itemSlug: String?,
        val clickedAtMs: Long,
        var receivedClaimChat: Boolean = false,
        var sawClaimingProgress: Boolean = false,
    )

    private data class RecentConfirmedPlacement(
        val side: String,
        val slug: String,
        val quantity: Int,
        val unitPrice: Double,
        val confirmedAtMs: Long,
        val matchPrice: Boolean = true,
    )

    private data class PendingCancelConfirmation(
        val order: ActiveOrderEntry,
        val decision: CancelDecision?,
        val clickedAtMs: Long,
        var blockedByGoodsToClaim: Boolean = false,
        var sawCancellingProgress: Boolean = false,
        var alreadyCancelledSeen: Boolean = false,
        var alreadyCancelledAtMs: Long = 0L,
        var verifyOnceOnManageOrders: Boolean = false,
        val preMatchingCount: Int = 1,
        val trackedVolumeCoins: Double = 0.0,
        val trackedVolumeUtcDate: String = "",
        val trackedExpectedPrice: Double = 0.0,
        var volumeReverted: Boolean = false,
    )

    private data class RecentScreenFinalizedCancel(
        val side: String,
        val slug: String,
        val quantity: Int,
        val finalizedAtMs: Long,
    )

    private data class RecentCancelledVolume(
        val side: String,
        val slug: String,
        val unitPrice: Double,
        val recordedVolumeCoins: Double,
        val recordedVolumeUtcDate: String,
        val finalizedAtMs: Long,
    )

    private data class RecentBuyPurseReservation(
        val slug: String,
        val coins: Double,
        val purseAtPlacement: Double?,
        val placedAtMs: Long,
    )

    private data class EscapeReservation(
        var remainingQuantity: Int,
        val unitPrice: Double,
        var remainingLossCoins: Double,
    )

    private data class PendingSubmitVerification(
        val side: String,
        val itemName: String,
        val slug: String,
        val quantity: Int,
        val unitPrice: Double,
        val recordedVolumeCoins: Double,
        val addedOrderCoins: Double,
        val wasInOrderIds: Boolean,
        val wasInSideIds: Boolean,
        val previousTrackedOrder: TrackedOrder?,
        val preMatchingCount: Int,
        val confirmClickedAtMs: Long,
        val escapeLossCoins: Double = 0.0,
        var confirmedBySetup: Boolean = false,
        var needsManageVerify: Boolean = false,
        var firstMissingAtMs: Long = 0L,
        var rolledBackAtMs: Long = 0L,
    )

    companion object {
        const val DEFAULT_STUCK_TIMEOUT_MS = 15_000L
        const val DEFAULT_COOLDOWN_BACKOFF_MS = 3_000L
        const val ONE_MINUTE_COOLDOWN_BACKOFF_MS = 62_000L
        const val ORDER_TRANSACTION_DELAY_MS = 1_100L
        const val CONFIRM_WAIT_TIMEOUT_MS = 3_000L
        const val MAX_CUSTOM_PRICE_CLICKS = 4
        const val CUSTOM_PRICE_RECLICK_INTERVAL_MS = 1_000L
        const val CUSTOM_PRICE_SIGN_TIMEOUT_MS = 3_000L
        const val MAX_CONSECUTIVE_CLAIM_ATTEMPTS = 3
        const val STUCK_CLAIM_SKIP_MS = 30_000L
        const val MISSING_VERIFY_SETTLE_MS = 3_000L
        const val MISSING_ORDER_SUPPRESS_SEC = 120L
        const val LATE_SETUP_RESTORE_WINDOW_MS = 300_000L
        const val CLAIM_CHAT_WARN_TIMEOUT_MS = 5_500L
        const val CANCEL_CHAT_WAIT_TIMEOUT_MS = 5_500L
        const val ALREADY_CANCELLED_WAIT_TIMEOUT_MS = 1_500L
        const val CLAIM_PROGRESS_EXTEND_MS = 3_000L
        const val SCREEN_CLOSE_REOPEN_DEBOUNCE_MS = 1_500L
        const val NAV_CLICK_RETRY_INTERVAL_MS = 1_200L
        const val MAX_NAV_CLICK_RETRIES = 3
        const val MAX_NAV_REOPEN_CYCLES = 2
        const val RECENT_PLACEMENT_GRACE_MS = 5_000L
        const val CLAIM_ERROR_SKIP_MS = 10_000L
        const val FINISH_SELLING_COMPLETE_PREFIX = "Finish selling complete"
        const val NOTHING_TO_CLAIM_SKIP_MS = 5_000L
        const val BZ_RETRY_INTERVAL_MS = 4_000L
        const val MAX_BZ_RETRIES = 2
        const val STOP_LOSS_HOLD_MS = 120_000L
        const val PARTIAL_HARVEST_IDLE_MS = 180_000L
        const val PARTIAL_HARVEST_RETRY_COOLDOWN_MS = 60_000L
        const val TIMED_STOP_LOSS_HARD_FLOOR_PERCENT = 15.0
        const val TIMED_STOP_LOSS_CANCEL_PRICE_BUFFER = 0.99
        const val MAX_ORDER_QTY = 71_680
        const val MAX_CONSECUTIVE_CONFIRM_SKIPS = 5
        const val CONFIRM_BUDGET_HEADROOM = 0.98
        const val MAX_BUY_PRICE_CLICKS = 3
        const val MAX_BUY_QTY_CLICKS = 4
        const val BUY_CLICK_RECLICK_INTERVAL_MS = 1_000L
        const val BUY_CLICK_TIMEOUT_MS = 3_000L
        const val RECENT_BUY_PURSE_RESERVE_MS = 5_000L

        private fun utcDateString(epochMs: Long): String =
            Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC).toLocalDate().toString()

        internal fun formatPriceForSign(price: Double): String =
            TextSanitizer.formatSignPrice(price)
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
    private var pendingCancelConfirmation: PendingCancelConfirmation? = null
    private val recentScreenFinalizedCancels = ArrayDeque<RecentScreenFinalizedCancel>()
    private val recentCancelledVolumes = ArrayList<RecentCancelledVolume>()
    private var pendingPartialClaimAndCancel: ActiveOrderEntry? = null
    private var pendingPartialClaimAtMs: Long = 0L
    private var recentSellCancelAtMs: Long = 0L
    private var recentSellCancelItemName: String? = null
    private var customSellPriceSubmitted: Boolean = false
    private var customSellPriceAttempts: Int = 0
    private var customSellPriceClicks: Int = 0
    private var customSellPriceFirstClickAtMs: Long = 0L
    private var customSellPriceLastClickAtMs: Long = 0L
    private var buyPriceClickCount: Int = 0
    private var buyPriceFirstClickAtMs: Long = 0L
    private var buyPriceLastClickAtMs: Long = 0L
    private var buyQtyClickCount: Int = 0
    private var buyQtyFirstClickAtMs: Long = 0L
    private var buyQtyLastClickAtMs: Long = 0L
    private var forceManageOrdersRefresh: Boolean = false
    private val recentBuyPurseReservations = ArrayList<RecentBuyPurseReservation>()
    private var lastClaimAttemptKey: String = ""
    private var consecutiveClaimAttempts: Int = 0
    private val claimSkipUntilMs = LinkedHashMap<String, Long>()
    private var awaitingClaimCheck: AwaitingClaimCheck? = null
    private var relistAfterCancel: RelistRequest? = null
    private val activeOrderItemIds = LinkedHashSet<String>()
    private val activeBuyItemIds = LinkedHashSet<String>()
    private val activeSellItemIds = LinkedHashSet<String>()
    private val activeOrderCountsByItem = LinkedHashMap<String, Int>()
    private val activeBuyOrderCountsByItem = LinkedHashMap<String, Int>()
    private val activeSellOrderCountsByItem = LinkedHashMap<String, Int>()
    private val activeOrderCoinsByItem = LinkedHashMap<String, Double>()
    private val activeBuyCoinsByItem = LinkedHashMap<String, Double>()
    private val activeSellCoinsByItem = LinkedHashMap<String, Double>()
    private val activeSellUnitsByItem = LinkedHashMap<String, Long>()
    private val recentConfirmedPlacements = ArrayList<RecentConfirmedPlacement>()
    private var nullScreenSinceMs: Long = 0L
    private var lastSignActivityAtMs: Long = 0L
    private var pendingNavClickContainerId: Int = -1
    private var pendingNavClickSlot: Int = -1
    private var pendingNavClickCount: Int = 0
    private var pendingNavClickLastAtMs: Long = 0L
    private var navReopenCycles: Int = 0
    private var serverOrderLimit: Int? = null
    private var maxOrdersHitUntilClear: Boolean = false
    private var lastManageOrdersGridOverflowed: Boolean = false
    private val sellCancelSlotSkipLoggedAtMs = LinkedHashMap<String, Long>()
    private val sellCancelSlotWarnNotifiedAtMs = LinkedHashMap<String, Long>()
    private val consecutiveSellRollbackCountsBySlug = LinkedHashMap<String, Int>()
    private var taxTierMismatchWarnedLimit: Int? = null
    private var lastInvReserveLogAtMs: Long = 0L
    @Volatile
    private var publishedBuyOrderCoins: Double = 0.0
    @Volatile
    private var publishedSellOrderCoins: Double = 0.0
    @Volatile
    private var publishedBuyOrderCount: Int = 0
    @Volatile
    private var publishedSellOrderCount: Int = 0
    @Volatile
    private var publishedActiveOrderItemIds: Set<String> = emptySet()
    private val stopLossHeldUntilMs = LinkedHashMap<String, Long>()
    private val harvestAttemptCooldownUntilMs = LinkedHashMap<Long, Long>()
    private var sessionStopLossEscapeRealizedCoins: Double = 0.0
    private val activeEscapeReservationsBySlug = LinkedHashMap<String, MutableList<EscapeReservation>>()
    private val pendingSellItems = ArrayDeque<PendingSellItem>()
    private var activeSellPartialRightClick: Boolean = false
    private var sellOffIgnoreStopLoss: Boolean = false
    private var dailyLimitAlertSentUtcDate: String? = null
    private var inventoryFullAlertSent: Boolean = false
    private var nextActionDelayMs: Long = 0L
    private var consecutiveCooldownWarnings: Int = 0
    private var consecutiveConfirmSkips: Int = 0
    private var dailyLimitHitUtcDate: String? = null
    private var lastManageOrdersActiveOrders: List<ActiveOrderEntry> = emptyList()
    private var lastObservedScreen: ClassifiedBazaarScreen? = null
    private val confirmSellSuppressedUntilMs = LinkedHashMap<String, Long>()
    private var pendingSubmitVerification: PendingSubmitVerification? = null
    private val rolledBackSubmits = ArrayList<PendingSubmitVerification>()
    private var pendingChatSkipSide: String? = null
    private var pendingChatSkipReason: String? = null
    private var confirmClicked: Boolean = false
    private var paused: Boolean = false
    private var userPaused: Boolean = false
    var safetyAnomalyLatched: Boolean = false
        private set
    private var thinkUntilMs: Long = 0L
    private val thinkRandom = java.util.Random(42L)

    private var lastActionAtMs: Long = 0L
    private var lastProgressAtMs: Long = 0L
    private var backoffUntilMs: Long = 0L
    private var switchedFromMainCategory: Boolean = false
    private var openedBzCommandSent: Boolean = false
    private var bzCommandSentAtMs: Long = 0L
    private var bzRetryCount: Int = 0
    private var submitSent: Boolean = false
    private var autoNextMode: AutomationMode? = null
    private var lastManageOrdersSweepMs: Long = 0L
    private var needsManageOrdersSweep: Boolean = false
    private var needsManageOrdersReopen: Boolean = false
    private var staleManageOrdersContainerId: Int? = null
    private var staleManageOrdersRefreshAtMs: Long = 0L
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

    @Volatile
    var lastBuyCapitalLimiter: String = ""
        private set

    @Volatile
    var lastUsableCandidateCount: Int? = null
        private set

    @Volatile
    var lastQuarantinedCandidateCount: Int = 0
        private set

    private var lastStarvationLogAtMs: Long = 0L

    @Volatile
    private var publishedUnlistedHeldCoins: Double = 0.0

    fun isRunning(): Boolean = mode != AutomationMode.IDLE

    fun isPaused(): Boolean = paused

    fun lastCapitalLimiter(): String = lastBuyCapitalLimiter

    fun unlistedHeldInventoryCoins(): Double = publishedUnlistedHeldCoins

    fun activeSellItemIds(): Set<String> = LinkedHashSet(activeSellItemIds)

    fun activeBuyOrderCoins(): Double = publishedBuyOrderCoins

    fun activeOpenOrderCoins(): Double = publishedBuyOrderCoins + publishedSellOrderCoins

    private fun publishOpenOrderCoins() {
        var buySum = 0.0
        for (coins in activeBuyCoinsByItem.values) {
            if (coins.isFinite() && coins > 0.0) buySum += coins
        }
        var sellSum = 0.0
        for (coins in activeSellCoinsByItem.values) {
            if (coins.isFinite() && coins > 0.0) sellSum += coins
        }
        var heldUnlisted = 0.0
        val heldMap = heldLedgerPositionsProvider()
        for ((rawSlug, heldCoins) in heldMap) {
            if (!heldCoins.isFinite() || heldCoins <= 0.0) continue
            val norm = GuiBazaarMarketSource.normalizeItemId(rawSlug)
            val sellEscrow = activeSellCoinsByItem[norm] ?: activeSellCoinsByItem[rawSlug] ?: 0.0
            heldUnlisted += (heldCoins - sellEscrow).coerceAtLeast(0.0)
        }
        publishedBuyOrderCoins = buySum
        publishedSellOrderCoins = sellSum
        publishedUnlistedHeldCoins = heldUnlisted
        publishedBuyOrderCount = activeBuyOrderCountsByItem.values.sum().coerceAtLeast(0)
        publishedSellOrderCount = activeSellOrderCountsByItem.values.sum().coerceAtLeast(0)
        publishedActiveOrderItemIds = activeOrderItemIds.toSet()
    }

    fun activeBuyAndSellCounts(): Pair<Int, Int> = publishedBuyOrderCount to publishedSellOrderCount

    private fun revertRecordedCancelVolume(
        side: String,
        itemSlug: String?,
        refundCoins: Double,
        quantity: Int,
        pending: PendingCancelConfirmation?,
        now: Long,
    ) {
        val today = utcDateString(now)
        recentCancelledVolumes.removeAll { now - it.finalizedAtMs > 15_000L }

        if (pending != null && !pending.volumeReverted &&
            pending.trackedVolumeCoins > 0.0 &&
            pending.trackedVolumeUtcDate == today
        ) {
            val rawAmount = if (side == "BUY") {
                refundCoins
            } else {
                val unitPrice = pending.order.pricePerUnit?.takeIf { it > 0.0 } ?: pending.trackedExpectedPrice
                if (unitPrice > 0.0 && quantity > 0) unitPrice * quantity.toDouble() else 0.0
            }
            val toRevert = min(rawAmount, pending.trackedVolumeCoins).coerceAtLeast(0.0)
            pending.volumeReverted = true
            if (toRevert > 0.0) {
                onTradeVolumeReverted(toRevert)
            }
            return
        }

        // Check recently-finalized cancel snapshot (in case Manage Orders finalized before the chat line arrived).
        val recentIdx = recentCancelledVolumes.indexOfFirst { rec ->
            rec.side == side && (itemSlug == null || rec.slug == itemSlug)
        }
        if (recentIdx >= 0) {
            val rec = recentCancelledVolumes.removeAt(recentIdx)
            if (rec.recordedVolumeCoins > 0.0 && rec.recordedVolumeUtcDate == today) {
                val rawAmount = if (side == "BUY") refundCoins else rec.unitPrice * quantity.toDouble()
                val toRevert = min(rawAmount, rec.recordedVolumeCoins).coerceAtLeast(0.0)
                if (toRevert > 0.0) {
                    onTradeVolumeReverted(toRevert)
                }
            }
            return
        }

        // Manual cancel of a tracked order placed today by the bot (never revert yesterday's or untracked manual orders).
        val tracked = if (itemSlug != null) {
            orderTracker.tracked(side, itemSlug)
        } else {
            null
        }
        if (tracked != null && tracked.recordedVolumeCoins > 0.0 && tracked.recordedVolumeUtcDate == today) {
            val rawAmount = if (side == "BUY") refundCoins else tracked.expectedPrice * quantity.toDouble()
            val toRevert = min(rawAmount, tracked.recordedVolumeCoins).coerceAtLeast(0.0)
            if (toRevert > 0.0) {
                onTradeVolumeReverted(toRevert)
            }
        }
    }

    private fun maxOrderQtyForItem(itemName: String, itemId: String? = null): Int {
        val baseLimit = orderSizeLimitProvider().coerceIn(1, MAX_ORDER_QTY)
        return if (EssenceItems.isEssenceItem(itemName, itemId)) {
            min(baseLimit, EssenceItems.MAX_ORDER_QTY)
        } else {
            baseLimit
        }
    }

    fun isSellTemporarilyBlocked(itemName: String): Boolean {
        val now = clockMs()
        return isStopLossHeld(itemName, now) || isConfirmSellSuppressed(itemName, now)
    }

    fun isUrgentFillPending(): Boolean = urgentFillPending

    fun clearDailyLimitBlock() {
        dailyLimitHitUtcDate = null
    }

    fun onServerDisconnect() {
        clearDailyLimitBlock()
        serverOrderLimit = null
        maxOrdersHitUntilClear = false
        lastManageOrdersGridOverflowed = false
        taxTierMismatchWarnedLimit = null
    }

    fun notifyBackgroundOutbid() {
        needsManageOrdersSweep = true
        thinkUntilMs = 0L
        if (lastObservedScreen?.kind == BazaarScreenKind.MANAGE_ORDERS) {
            needsManageOrdersReopen = true
        }
    }

    fun triggerUrgentManageSweep() {
        if (!isRunning() || paused || (mode != AutomationMode.AUTO_FLIP && mode != AutomationMode.SELL_THEM_OFF)) return
        val wakingFromThink = thinkUntilMs > 0L
        val switchingFromIdleBuyOpen = autoNextMode == AutomationMode.BUY_ORDER && step == Step.OPEN_BZ && !openedBzCommandSent
        if (!wakingFromThink && !switchingFromIdleBuyOpen) return
        if (wakingFromThink) {
            thinkUntilMs = 0L
            if (lastObservedScreen?.kind == BazaarScreenKind.MANAGE_ORDERS) {
                needsManageOrdersReopen = true
            }
        }
        autoNextMode = AutomationMode.MANAGE_ORDERS
        if (lastObservedScreen?.kind != BazaarScreenKind.MANAGE_ORDERS) {
            step = Step.OPEN_MANAGE
        }
        lastProgressAtMs = maxOf(lastProgressAtMs, clockMs())
    }

    fun isUserPaused(): Boolean = userPaused

    fun pause(reason: String = "Paused") {
        if (!isRunning()) return
        paused = true
        lastMessage = reason
    }

    fun markUserPaused(reason: String = "Paused") {
        if (!isRunning()) return
        paused = true
        userPaused = true
        lastMessage = reason
    }

    fun pauseForSafetyAnomaly(reason: String) {
        if (!isRunning()) return
        paused = true
        safetyAnomalyLatched = true
        lastMessage = reason
    }

    fun clearSafetyAnomalyLatch() {
        safetyAnomalyLatched = false
    }

    fun resume() {
        if (!paused) return
        paused = false
        userPaused = false
        safetyAnomalyLatched = false
        lastProgressAtMs = clockMs()
        lastMessage = "Resumed"
    }

    /**
     * Resumes after a hub-kick / Limbo auto-recovery (or manual resume after pause/transfer):
     * clears stale mid-flow screen/command flags and restarts cleanly at `OPEN_MANAGE` while
     * preserving any `pendingSubmitVerification` so an unconfirmed order is still verified.
     */
    fun resumeFromRecovery() {
        if (!isRunning()) return
        val now = clockMs()
        paused = false
        userPaused = false
        safetyAnomalyLatched = false
        openedBzCommandSent = false
        bzCommandSentAtMs = 0L
        bzRetryCount = 0
        confirmClicked = false
        submitSent = false
        pendingCancelOrder = null
        pendingCancelDecision = null
        pendingCancelConfirmation?.let { cancel ->
            cancel.sawCancellingProgress = false
            cancel.alreadyCancelledSeen = false
            cancel.alreadyCancelledAtMs = 0L
            cancel.blockedByGoodsToClaim = false
            cancel.verifyOnceOnManageOrders = true
        }
        pendingPartialClaimAndCancel = null
        pendingPartialClaimAtMs = 0L
        staleManageOrdersContainerId = null
        staleManageOrdersRefreshAtMs = 0L
        nullScreenSinceMs = 0L
        lastSignActivityAtMs = 0L
        navReopenCycles = 0
        clearPendingNavClick()
        needsManageOrdersReopen = false
        forceManageOrdersRefresh = false
        backoffUntilMs = 0L
        thinkUntilMs = 0L
        orderTxnWaitUntilMs = 0L
        lastActionAtMs = 0L
        lastProgressAtMs = now
        pendingSubmitVerification?.needsManageVerify = true
        if (mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) {
            autoNextMode = AutomationMode.MANAGE_ORDERS
            step = Step.OPEN_MANAGE
        } else {
            step = Step.OPEN_MANAGE
        }
        lastMessage = "Resumed after auto-recovery"
    }

    /** Refreshes the stuck-progress timer while user-opened mod/chat screens intentionally hold ticking. */
    fun touchProgress(nowMs: Long = clockMs()) {
        if (isRunning() && !paused) {
            lastProgressAtMs = maxOf(lastProgressAtMs, nowMs)
        }
    }

    fun togglePause(): Boolean {
        if (!isRunning()) return false
        if (paused) {
            if (mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) {
                val activeBackoff = backoffUntilMs
                resumeFromRecovery()
                if (activeBackoff > clockMs()) {
                    backoffUntilMs = activeBackoff
                }
                lastMessage = "Resumed"
            } else {
                resume()
            }
        } else {
            markUserPaused("Paused")
        }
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

    fun sessionStopLossEscapeSpent(): Double =
        sessionStopLossEscapeRealizedCoins +
            activeEscapeReservationsBySlug.values.sumOf { list -> list.sumOf { it.remainingLossCoins } }

    fun currentEffectiveMaxBuyOrders(now: Long = clockMs()): Int = effectiveMaxOrdersForNewBuy(now)

    fun activeOrderItemIdsSnapshot(): Set<String> = publishedActiveOrderItemIds

    /**
     * Observes any fully loaded Manage Orders screen (even when automation is idle) to keep
     * activeOrdersCount, active escrowed SELL units, and ghost-order pruning reconciled.
     */
    fun observeManageOrdersScreen(screen: ClassifiedBazaarScreen) {
        if (screen.kind != BazaarScreenKind.MANAGE_ORDERS || !screen.isManageOrdersLoaded) return
        val now = clockMs()
        val (_, hiddenTracked) = reconcileManageOrdersOrders(screen, now, updateFullState = false)
        val visibleBuy = screen.activeOrders.count { it.side.equals("BUY", ignoreCase = true) }
        val visibleSell = (screen.activeOrders.size - visibleBuy).coerceAtLeast(0)
        val hiddenBuy = hiddenTracked.count { it.side.equals("BUY", ignoreCase = true) }
        val hiddenSell = (hiddenTracked.size - hiddenBuy).coerceAtLeast(0)
        publishedBuyOrderCount = visibleBuy + hiddenBuy
        publishedSellOrderCount = visibleSell + hiddenSell
        val liveKeys = screen.activeOrders.mapTo(HashSet()) {
            BazaarOrderTracker.keyFor(it.side, it.itemName)
        }
        val overflowSkipKeys = overflowProtectedKeys(screen, hiddenTracked)
        orderTracker.pruneMissingOrders(liveKeys, nowMs = now, containerId = screen.containerId, skipKeys = overflowSkipKeys)
        orderJournal.pruneMissingOrders(liveKeys, nowMs = now, containerId = screen.containerId, skipKeys = overflowSkipKeys)
    }

    /** Seeds escrowed SELL quantities from the replayed `OrderJournal` at mod startup. Client-thread only. */
    fun seedEscrowFromJournal() {
        val journalEscrow = orderJournal.activeSellEscrowByItem()
        for ((slug, qty) in journalEscrow) {
            if (qty > 0L) {
                activeSellUnitsByItem[slug] = maxOf(activeSellUnitsByItem[slug] ?: 0L, qty)
            }
        }
    }

    private fun reserveBuyPurse(slug: String, coins: Double, purseAtPlacement: Double?, now: Long) {
        if (!coins.isFinite() || coins <= 0.0) return
        recentBuyPurseReservations.removeAll { now - it.placedAtMs > RECENT_BUY_PURSE_RESERVE_MS }
        val priorReserved = recentBuyPurseReservations.sumOf { it.coins }
        val baseline = purseAtPlacement?.takeIf { it.isFinite() && it >= 0.0 }?.let {
            (it - priorReserved).coerceAtLeast(0.0)
        }
        recentBuyPurseReservations.add(
            RecentBuyPurseReservation(
                slug = slug,
                coins = coins,
                purseAtPlacement = baseline,
                placedAtMs = now,
            ),
        )
    }

    /**
     * Returns live scoreboard purse minus any very-recent BUY orders whose deduction hasn't yet
     * shown up on the scoreboard, preventing back-to-back orders from overspending stale purse.
     */
    private fun effectiveAvailablePurse(now: Long): Double? {
        val raw = livePurseProvider()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val iter = recentBuyPurseReservations.iterator()
        var reserved = 0.0
        while (iter.hasNext()) {
            val res = iter.next()
            if (now - res.placedAtMs > RECENT_BUY_PURSE_RESERVE_MS) {
                iter.remove()
                continue
            }
            if (res.purseAtPlacement != null && raw <= res.purseAtPlacement - res.coins * 0.85) {
                // Scoreboard already updated downward to reflect this buy — release reservation.
                iter.remove()
                continue
            }
            reserved += res.coins
        }
        val reserveFloor = purseFloorReserveCoinsProvider().takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        return (raw - reserved - reserveFloor).coerceAtLeast(0.0)
    }

    fun startSwitchToAdvanced() {
        val now = clockMs()
        mode = AutomationMode.SWITCH_ADVANCED
        step = Step.CHECK_MODE
        paused = false
        userPaused = false
        safetyAnomalyLatched = false
        resetTransientState(now)
        lastMessage = "Switching Bazaar to Advanced Mode"
    }

    fun startBuyOrder(itemName: String, quantity: Int, customUnitPrice: Double? = null): String? {
        val sanitizedName = TextSanitizer.vanillaChatText(itemName)
        if (sanitizedName.isBlank()) return "Item name cannot be blank"
        if (quantity !in 1..MAX_ORDER_QTY) return "Quantity must be between 1 and $MAX_ORDER_QTY"
        val maxQtyLimit = maxOrderQtyForItem(sanitizedName)
        if (quantity > maxQtyLimit) return "Quantity $quantity exceeds orderSizeLimit ($maxQtyLimit)"
        if (excludeGardenMutationsProvider() && GardenMutations.isGardenMutation(sanitizedName, sanitizedName)) {
            return "Refused Garden Mutation '$sanitizedName' (excludeGardenMutations enabled)"
        }
        if (requireVerifiedBazaarCatalogProvider() && BazaarCatalogResolver(routeIndex).resolve(sanitizedName, sanitizedName) == null) {
            return "Refused unverified non-Bazaar item '$sanitizedName' (requireVerifiedBazaarCatalog enabled)"
        }

        val maxUnits = ItemStackLimits.maxUnitsForFreeSlots(freeInventorySlotsProvider(), sanitizedName)
        val cappedQty = min(quantity, maxUnits)
        if (cappedQty <= 0) {
            return "No free main inventory slots for '$sanitizedName'"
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

        val availablePurse = effectiveAvailablePurse(now)
        val effectiveBudget = availablePurse?.let { min(maxOrderBudgetProvider(), it) } ?: maxOrderBudgetProvider()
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
                val rawBudget = livePurse?.let { min(maxOrderBudgetProvider(), it) } ?: maxOrderBudgetProvider()
                val reason = if (totalCost <= rawBudget && purseFloorReserveCoinsProvider() > 0.0) {
                    "Order cost $totalCost exceeds spendable purse above Purse Floor Reserve ($effectiveBudget)"
                } else {
                    "Order cost $totalCost exceeds maxOrderBudgetCoins ($effectiveBudget)"
                }
                return reason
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
        paused = false
        userPaused = false
        safetyAnomalyLatched = false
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
        paused = false
        userPaused = false
        safetyAnomalyLatched = false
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
        paused = false
        userPaused = false
        safetyAnomalyLatched = false
        resetTransientState(now)
        lastMessage = "Managing Bazaar orders"
    }

    fun startAutoFlip(candidateProvider: () -> FlipCandidate?) {
        startAutoFlipPortfolio { _ -> listOfNotNull(candidateProvider()) }
    }

    fun startAutoFlipPortfolio(candidatesProvider: (activeItemIds: Set<String>) -> List<FlipCandidate>) {
        val now = clockMs()
        mode = AutomationMode.AUTO_FLIP
        paused = false
        userPaused = false
        safetyAnomalyLatched = false
        autoPortfolioProvider = candidatesProvider
        autoNextMode = AutomationMode.MANAGE_ORDERS
        step = Step.OPEN_MANAGE
        resetTransientState(now)
        harvestAttemptCooldownUntilMs.clear()
        sessionStopLossEscapeRealizedCoins = 0.0
        activeEscapeReservationsBySlug.clear()
        humanizedPacer.resetBreaks(now)
        lastMessage = "Auto-flip loop started"
    }

    fun startSellThemOff(ignoreStopLoss: Boolean = false) {
        val now = clockMs()
        mode = AutomationMode.SELL_THEM_OFF
        paused = false
        userPaused = false
        safetyAnomalyLatched = false
        autoPortfolioProvider = null
        autoNextMode = AutomationMode.MANAGE_ORDERS
        step = Step.OPEN_MANAGE
        resetTransientState(now)
        harvestAttemptCooldownUntilMs.clear()
        sessionStopLossEscapeRealizedCoins = 0.0
        activeEscapeReservationsBySlug.clear()
        sellOffIgnoreStopLoss = ignoreStopLoss
        if (ignoreStopLoss) {
            stopLossHeldUntilMs.clear()
        }
        lastMessage = if (ignoreStopLoss) {
            "Force finish selling: unlisting BUY orders & finishing all SELLs (stop-loss bypassed)"
        } else {
            "Finish selling: unlisting BUY orders & finishing SELL offers to purse"
        }
    }

    private fun clearTransientFlowState(clearIdleSession: Boolean) {
        pendingCancelOrder = null
        pendingCancelDecision = null
        pendingCancelConfirmation = null
        pendingPartialClaimAndCancel = null
        pendingPartialClaimAtMs = 0L
        recentSellCancelAtMs = 0L
        recentSellCancelItemName = null
        customSellPriceSubmitted = false
        customSellPriceAttempts = 0
        customSellPriceClicks = 0
        customSellPriceFirstClickAtMs = 0L
        customSellPriceLastClickAtMs = 0L
        buyPriceClickCount = 0
        buyPriceFirstClickAtMs = 0L
        buyPriceLastClickAtMs = 0L
        buyQtyClickCount = 0
        buyQtyFirstClickAtMs = 0L
        buyQtyLastClickAtMs = 0L
        forceManageOrdersRefresh = false
        lastClaimAttemptKey = ""
        consecutiveClaimAttempts = 0
        claimSkipUntilMs.clear()
        awaitingClaimCheck = null
        relistAfterCancel = null
        confirmSellSuppressedUntilMs.clear()
        consecutiveSellRollbackCountsBySlug.clear()
        sellCancelSlotWarnNotifiedAtMs.clear()
        pendingSubmitVerification = null
        pendingChatSkipSide = null
        pendingChatSkipReason = null
        confirmClicked = false
        activeSellPartialRightClick = false
        sellOffIgnoreStopLoss = false
        inventoryFullAlertSent = false
        nextActionDelayMs = 0L
        consecutiveCooldownWarnings = 0
        consecutiveConfirmSkips = 0
        switchedFromMainCategory = false
        openedBzCommandSent = false
        bzCommandSentAtMs = 0L
        bzRetryCount = 0
        submitSent = false
        lastManageOrdersSweepMs = 0L
        needsManageOrdersSweep = false
        needsManageOrdersReopen = false
        staleManageOrdersContainerId = null
        staleManageOrdersRefreshAtMs = 0L
        urgentFillPending = false
        orderTxnWaitUntilMs = 0L
        thinkUntilMs = 0L
        nullScreenSinceMs = 0L
        lastSignActivityAtMs = 0L
        clearPendingNavClick()
        navReopenCycles = 0

        if (clearIdleSession) {
            mode = AutomationMode.IDLE
            step = Step.OPEN_BZ
            autoPortfolioProvider = null
            autoNextMode = null
            lastBuyCapitalLimiter = ""
            recentBuyPurseReservations.clear()
            recentScreenFinalizedCancels.clear()
            sellCancelSlotSkipLoggedAtMs.clear()
            stopLossHeldUntilMs.clear()
            harvestAttemptCooldownUntilMs.clear()
            sessionStopLossEscapeRealizedCoins = 0.0
            activeEscapeReservationsBySlug.clear()
            activeBuyOrderCountsByItem.clear()
            activeSellOrderCountsByItem.clear()
            // Intentionally preserve activeSellUnitsByItem and recentConfirmedPlacements across stop()/idle
            // because live Sell Offers stay in escrow on Hypixel and manual instant-sells still run while idle!
            lastManageOrdersActiveOrders = emptyList()
            lastObservedScreen = null
            pendingSellItems.clear()
            targetCustomPrice = null
            expectedReferencePrice = null
            expectedExitSellPrice = null
            paused = false
            userPaused = false
            safetyAnomalyLatched = false
            menuRoute = emptyList()
            menuRouteIndex = 0
            backoffUntilMs = 0L
        }
    }

    /**
     * Returns currently escrowed + unclaimed SELL units for [itemName] still backed by the profit
     * ledger's open position. Must be called from the Minecraft client thread.
     */
    fun activeEscrowedSellQuantity(itemName: String): Long {
        val slug = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (slug.isEmpty()) return 0L
        return activeSellUnitsByItem[slug]?.coerceAtLeast(0L) ?: 0L
    }

    private fun adjustActiveSellUnits(slug: String, delta: Long) {
        if (slug.isEmpty() || delta == 0L) return
        val next = (activeSellUnitsByItem[slug] ?: 0L) + delta
        if (next <= 0L) {
            activeSellUnitsByItem.remove(slug)
        } else {
            activeSellUnitsByItem[slug] = next
        }
    }

    /**
     * Computes total units of a live SELL order that are still represented in `RealizedProfitLedger.positions`
     * (unfilled units remaining in escrow + filled-but-unclaimed units whose `SellClaimed` hasn't landed yet).
     */
    private fun escrowUnitsForSellOrder(order: ActiveOrderEntry): Long {
        val ordAmt = (order.orderAmount ?: 0).coerceAtLeast(0)
        val fillAmt = (order.filledAmount ?: 0).coerceAtLeast(0)
        val unfilled = (ordAmt - fillAmt).coerceAtLeast(0)
        val taxRate = taxRateProvider().coerceIn(0.0, 0.5)
        val unclaimedSold = when {
            order.claimableCoinsAmount != null &&
                order.claimableCoinsAmount > 0.0 &&
                order.pricePerUnit != null &&
                order.pricePerUnit > 0.0 -> {
                val netUnit = (order.pricePerUnit * (1.0 - taxRate)).coerceAtLeast(0.01)
                val upper = if (fillAmt > 0) fillAmt else if (ordAmt > 0) ordAmt else Int.MAX_VALUE
                kotlin.math.round(order.claimableCoinsAmount / netUnit).toInt().coerceIn(0, upper)
            }
            order.hasClaimable || order.isFilled -> if (fillAmt > 0) fillAmt else ordAmt
            else -> 0
        }
        val combined = unfilled + unclaimedSold
        return (if (ordAmt > 0) min(combined, ordAmt) else combined).coerceAtLeast(0).toLong()
    }

    private fun placementMatchesActiveOrder(
        placement: RecentConfirmedPlacement,
        order: ActiveOrderEntry,
    ): Boolean {
        if (!order.side.equals(placement.side, ignoreCase = true)) return false
        if (GuiBazaarMarketSource.normalizeItemId(order.itemName) != placement.slug) return false
        if (placement.quantity > 0 && order.orderAmount != null && order.orderAmount != placement.quantity) {
            return false
        }
        if (placement.matchPrice && placement.unitPrice > 0.0 && order.pricePerUnit != null) {
            if (abs(order.pricePerUnit - placement.unitPrice) > 0.11) return false
        }
        return true
    }

    private fun removeMatchingRecentPlacement(side: String, slug: String, quantity: Int = 0) {
        val idx = recentConfirmedPlacements.indexOfFirst { p ->
            p.side.equals(side, ignoreCase = true) &&
                p.slug == slug &&
                (quantity <= 0 || p.quantity <= 0 || p.quantity == quantity)
        }
        if (idx >= 0) {
            recentConfirmedPlacements.removeAt(idx)
        } else {
            val fallbackIdx = recentConfirmedPlacements.indexOfFirst { p ->
                p.side.equals(side, ignoreCase = true) && p.slug == slug
            }
            if (fallbackIdx >= 0) {
                recentConfirmedPlacements.removeAt(fallbackIdx)
            }
        }
    }

    /**
     * Computes the set of tracked order keys that must be shielded from ghost-pruning while a 6-row
     * Manage Orders chest is overflowed. SELL offers render first and can only be hidden if all 28
     * interior cells are SELL offers; otherwise SELL offers continue to be pruned normally while
     * hidden BUY orders are preserved.
     */
    private fun overflowProtectedKeys(
        screen: ClassifiedBazaarScreen,
        hiddenTracked: List<TrackedOrder>,
    ): Set<String> {
        if (!screen.isManageOrdersGridOverflowed || hiddenTracked.isEmpty()) return emptySet()
        return hiddenTracked.mapTo(HashSet()) { BazaarOrderTracker.keyFor(it.side, it.itemName) }
    }

    /**
     * Shared Manage Orders reconciliation called from both `observeManageOrdersScreen` (idle/every tick)
     * and `tickManageOrders` (active sweep). Performs one-to-one matching of `recentConfirmedPlacements`
     * against live screen slots so unrendered placements aren't double-counted and escrow stays exact.
     */
    private fun reconcileManageOrdersOrders(
        screen: ClassifiedBazaarScreen,
        now: Long,
        updateFullState: Boolean,
    ): Pair<List<RecentConfirmedPlacement>, List<TrackedOrder>> {
        recentConfirmedPlacements.removeAll { now - it.confirmedAtMs >= RECENT_PLACEMENT_GRACE_MS }
        val unmatchedScreenOrders = screen.activeOrders.toMutableList()
        val iter = recentConfirmedPlacements.iterator()
        while (iter.hasNext()) {
            val placement = iter.next()
            val matchIdx = unmatchedScreenOrders.indexOfFirst { placementMatchesActiveOrder(placement, it) }
            if (matchIdx >= 0) {
                unmatchedScreenOrders.removeAt(matchIdx)
                iter.remove()
            }
        }

        val unrenderedPlacements = if (screen.activeOrders.isNotEmpty()) {
            recentConfirmedPlacements.toList()
        } else {
            emptyList()
        }
        if (serverOrderLimit != null && screen.activeOrders.size > serverOrderLimit!!) {
            serverOrderLimit = screen.activeOrders.size
        }
        lastManageOrdersGridOverflowed = screen.isManageOrdersGridOverflowed
        if (!screen.isManageOrdersGridOverflowed) {
            val srvLim = serverOrderLimit
            if (srvLim == null || screen.activeOrders.size < srvLim) {
                maxOrdersHitUntilClear = false
            }
        }
        val visibleKeys = screen.activeOrders.mapTo(HashSet()) {
            BazaarOrderTracker.keyFor(it.side, it.itemName)
        }
        val unrenderedKeys = unrenderedPlacements.mapTo(HashSet()) {
            "${it.side.uppercase(Locale.ROOT)}:${it.slug.uppercase(Locale.ROOT)}"
        }
        // If a pending cancel just disappeared from the live screen, do NOT merge it back as "hidden"
        // (lets finalizeCancel + relistAfterCancel proceed cleanly on the same tick!).
        val disappearingCancelKey = pendingCancelConfirmation?.let { cancel ->
            if (!cancel.blockedByGoodsToClaim && countMatchingCancelOrders(screen.activeOrders, cancel.order) < cancel.preMatchingCount) {
                BazaarOrderTracker.keyFor(cancel.order.side, cancel.order.itemName)
            } else {
                null
            }
        }
        val visibleSellCount = screen.activeOrders.count { it.side.equals("SELL", ignoreCase = true) }
        val sellsCouldBeHidden = visibleSellCount >= 28
        val hiddenTrackedOrders = if (screen.isManageOrdersGridOverflowed) {
            orderTracker.allTrackedOrders().filter { tracked ->
                val isSell = tracked.side.equals("SELL", ignoreCase = true)
                if (isSell && !sellsCouldBeHidden) return@filter false
                val key = BazaarOrderTracker.keyFor(tracked.side, tracked.itemName)
                key !in visibleKeys && key !in unrenderedKeys && key != disappearingCancelKey
            }
        } else {
            emptyList()
        }
        val baseCount = screen.activeOrders.size + unrenderedPlacements.size + hiddenTrackedOrders.size
        activeOrdersCount = if (screen.isManageOrdersGridOverflowed && maxOrdersHitUntilClear && serverOrderLimit != null) {
            maxOf(baseCount, serverOrderLimit!!)
        } else {
            baseCount
        }
        activeSellUnitsByItem.clear()
        for (order in screen.activeOrders) {
            if (order.side.equals("SELL", ignoreCase = true)) {
                val slug = GuiBazaarMarketSource.normalizeItemId(order.itemName)
                val escrow = escrowUnitsForSellOrder(order)
                if (escrow > 0L) {
                    adjustActiveSellUnits(slug, escrow)
                }
            }
        }
        for (pendingPlace in unrenderedPlacements) {
            if (pendingPlace.side.equals("SELL", ignoreCase = true) && pendingPlace.quantity > 0) {
                adjustActiveSellUnits(pendingPlace.slug, pendingPlace.quantity.toLong())
            }
        }
        for (hidden in hiddenTrackedOrders) {
            if (hidden.side.equals("SELL", ignoreCase = true) && hidden.quantity > 0) {
                adjustActiveSellUnits(GuiBazaarMarketSource.normalizeItemId(hidden.itemName), hidden.quantity.toLong())
            }
        }
        if (updateFullState) {
            lastManageOrdersSweepMs = now
            lastManageOrdersActiveOrders = screen.activeOrders
            activeOrderItemIds.clear()
            activeBuyItemIds.clear()
            activeSellItemIds.clear()
            activeOrderCountsByItem.clear()
            activeBuyOrderCountsByItem.clear()
            activeSellOrderCountsByItem.clear()
            activeOrderCoinsByItem.clear()
            activeBuyCoinsByItem.clear()
            activeSellCoinsByItem.clear()
            for (order in screen.activeOrders) {
                val slug = GuiBazaarMarketSource.normalizeItemId(order.itemName)
                val upperSide = order.side.uppercase(Locale.ROOT)
                activeOrderItemIds.add(slug)
                val remaining = ((order.orderAmount ?: 1) - (order.filledAmount ?: 0)).coerceAtLeast(0)
                val openCoins = (order.pricePerUnit ?: 0.0) * remaining.toDouble()
                if (upperSide == "BUY") {
                    activeBuyItemIds.add(slug)
                    activeBuyOrderCountsByItem[slug] = (activeBuyOrderCountsByItem[slug] ?: 0) + 1
                    activeBuyCoinsByItem[slug] = (activeBuyCoinsByItem[slug] ?: 0.0) + openCoins
                } else {
                    activeSellItemIds.add(slug)
                    activeSellOrderCountsByItem[slug] = (activeSellOrderCountsByItem[slug] ?: 0) + 1
                    activeSellCoinsByItem[slug] = (activeSellCoinsByItem[slug] ?: 0.0) + openCoins
                }
                activeOrderCountsByItem[slug] = (activeOrderCountsByItem[slug] ?: 0) + 1
                activeOrderCoinsByItem[slug] = (activeOrderCoinsByItem[slug] ?: 0.0) + openCoins
                val filledNow = order.filledAmount ?: 0
                if (filledNow > 0) {
                    orderJournal.recordProgress(
                        side = upperSide,
                        itemName = order.itemName,
                        orderedQuantity = order.orderAmount ?: filledNow,
                        filledQuantity = filledNow,
                        unitPrice = order.pricePerUnit ?: 0.0,
                        nowMs = now,
                    )
                }
            }
            for (pendingPlace in unrenderedPlacements) {
                activeOrderItemIds.add(pendingPlace.slug)
                activeOrderCountsByItem[pendingPlace.slug] = (activeOrderCountsByItem[pendingPlace.slug] ?: 0) + 1
                if (pendingPlace.side.equals("BUY", ignoreCase = true)) {
                    activeBuyItemIds.add(pendingPlace.slug)
                    activeBuyOrderCountsByItem[pendingPlace.slug] = (activeBuyOrderCountsByItem[pendingPlace.slug] ?: 0) + 1
                } else {
                    activeSellItemIds.add(pendingPlace.slug)
                    activeSellOrderCountsByItem[pendingPlace.slug] = (activeSellOrderCountsByItem[pendingPlace.slug] ?: 0) + 1
                }
            }
            for (hidden in hiddenTrackedOrders) {
                val hSlug = GuiBazaarMarketSource.normalizeItemId(hidden.itemName)
                if (hSlug.isEmpty()) continue
                val hCoins = (hidden.expectedPrice * hidden.quantity.coerceAtLeast(1).toDouble()).takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                activeOrderItemIds.add(hSlug)
                activeOrderCountsByItem[hSlug] = (activeOrderCountsByItem[hSlug] ?: 0) + 1
                activeOrderCoinsByItem[hSlug] = (activeOrderCoinsByItem[hSlug] ?: 0.0) + hCoins
                if (hidden.side.equals("BUY", ignoreCase = true)) {
                    activeBuyItemIds.add(hSlug)
                    activeBuyOrderCountsByItem[hSlug] = (activeBuyOrderCountsByItem[hSlug] ?: 0) + 1
                    activeBuyCoinsByItem[hSlug] = (activeBuyCoinsByItem[hSlug] ?: 0.0) + hCoins
                } else {
                    activeSellItemIds.add(hSlug)
                    activeSellOrderCountsByItem[hSlug] = (activeSellOrderCountsByItem[hSlug] ?: 0) + 1
                    activeSellCoinsByItem[hSlug] = (activeSellCoinsByItem[hSlug] ?: 0.0) + hCoins
                }
            }
            publishOpenOrderCoins()
        }
        return unrenderedPlacements to hiddenTrackedOrders
    }

    private fun clearPendingNavClick() {
        pendingNavClickContainerId = -1
        pendingNavClickSlot = -1
        pendingNavClickCount = 0
        pendingNavClickLastAtMs = 0L
    }

    private fun clickNavigationSlotWithBackoff(
        now: Long,
        screen: ClassifiedBazaarScreen,
        slotIndex: Int,
        reason: String,
    ): AutomationAction {
        if (pendingNavClickContainerId == screen.containerId && pendingNavClickSlot == slotIndex) {
            // Check elapsed wait BEFORE closing on max retries so the final retry click gets its full wait window.
            val waitMs = NAV_CLICK_RETRY_INTERVAL_MS * pendingNavClickCount.coerceAtLeast(1)
            if (now - pendingNavClickLastAtMs < waitMs) {
                if (navReopenCycles < MAX_NAV_REOPEN_CYCLES) {
                    lastProgressAtMs = maxOf(lastProgressAtMs, now)
                }
                return AutomationAction.None
            }
            if (pendingNavClickCount >= MAX_NAV_CLICK_RETRIES) {
                navReopenCycles++
                onDiagnosticLog(
                    "WARN",
                    "$reason did not open after $MAX_NAV_CLICK_RETRIES clicks on container=${screen.containerId}; reopening /bz (cycle=$navReopenCycles)",
                )
                clearPendingNavClick()
                openedBzCommandSent = false
                return recordAction(
                    now,
                    AutomationAction.CloseScreen,
                    advanceProgress = navReopenCycles < MAX_NAV_REOPEN_CYCLES,
                )
            }
            pendingNavClickCount++
            pendingNavClickLastAtMs = now
            return recordAction(
                now,
                AutomationAction.ClickSlot(screen.containerId, slotIndex, reason = reason),
                advanceProgress = false,
            )
        }
        pendingNavClickContainerId = screen.containerId
        pendingNavClickSlot = slotIndex
        pendingNavClickCount = 1
        pendingNavClickLastAtMs = now
        return recordAction(
            now,
            AutomationAction.ClickSlot(screen.containerId, slotIndex, reason = reason),
            advanceProgress = navReopenCycles < MAX_NAV_REOPEN_CYCLES,
        )
    }

    private fun shouldReopenClosedScreen(now: Long): Boolean {
        if (!openedBzCommandSent || bzCommandSentAtMs != 0L || nullScreenSinceMs <= 0L) return false
        val postSignGrace = lastSignActivityAtMs > 0L
        val requiredWaitMs = if (postSignGrace) BZ_RETRY_INTERVAL_MS else SCREEN_CLOSE_REOPEN_DEBOUNCE_MS
        if (postSignGrace && now - lastSignActivityAtMs < BZ_RETRY_INTERVAL_MS) return false
        return now - nullScreenSinceMs >= requiredWaitMs
    }

    fun stop(reason: String = "Emergency stop", closeScreen: Boolean = false): AutomationAction.Aborted {
        clearTransientFlowState(clearIdleSession = true)
        lastMessage = reason
        return AutomationAction.Aborted(reason, closeScreen = closeScreen)
    }

    fun onChatMessage(message: String) {
        val clean = TextSanitizer.vanillaChatText(message).trim()
        if (clean.isEmpty() || ServerSafetyDetector.isPlayerChatMessage(clean)) {
            return
        }
        val now = clockMs()
        ServerSafetyDetector.detectPauseReason(clean)?.let { reason ->
            if (isRunning()) {
                val suppressed = suppressServerSafetyProvider()
                val isLimbo = AutoRecoveryManager.isLimboReason(reason)
                val canRecover = !userPaused &&
                    (!safetyAnomalyLatched || isLimbo) &&
                    (mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF)
                if (!suppressed) {
                    val alreadySafetyPaused = paused && (
                        lastMessage.startsWith("Server safety auto-pause", ignoreCase = true) ||
                            (safetyAnomalyLatched && !isLimbo)
                        )
                    if (!safetyAnomalyLatched || isLimbo) {
                        if (isLimbo) safetyAnomalyLatched = false
                        pause(reason)
                    }
                    if (!alreadySafetyPaused && !userPaused) {
                        onNotification("ALERT", reason)
                    }
                    if (canRecover) {
                        onServerSafetyPause?.invoke(reason)
                    }
                } else if (canRecover && AutoRecoveryManager.isRecoverableSafetyPause(reason)) {
                    // Real kick/Limbo/reboot occurring mid-lag-hop must escalate to full recovery.
                    if (isLimbo) safetyAnomalyLatched = false
                    onServerSafetyPause?.invoke(reason)
                }
            }
            return
        }
        if (BazaarChatParser.isClaimingProgress(clean)) {
            awaitingClaimCheck?.let { check ->
                check.sawClaimingProgress = true
                orderTxnWaitUntilMs = maxOf(orderTxnWaitUntilMs, now + CLAIM_PROGRESS_EXTEND_MS)
                lastProgressAtMs = maxOf(lastProgressAtMs, now)
            }
            return
        }
        if (BazaarChatParser.isCancellingProgress(clean)) {
            pendingCancelConfirmation?.let { cancel ->
                cancel.sawCancellingProgress = true
                lastProgressAtMs = maxOf(lastProgressAtMs, now)
            }
            return
        }
        val event = BazaarChatParser.parse(clean) ?: return
        when (event) {
            BazaarChatEvent.Ignored -> return
            is BazaarChatEvent.Unrecognized -> {
                onNotification("WARN", "Unrecognized [Bazaar] chat line: ${event.rawMessage}")
                return
            }
            is BazaarChatEvent.OrderSetup -> {
                val slug = GuiBazaarMarketSource.normalizeItemId(event.itemName)
                val pending = pendingSubmitVerification
                val matchedPending = pending != null && pending.side == event.side && pending.slug == slug
                // Sell Offer Setup! chat totals are after tax, while Manage Orders displays gross price.
                // Use gross pending.unitPrice when available; otherwise match SELL placements on (side, slug, qty) only.
                val grossUnitPrice = if (matchedPending && pending.unitPrice > 0.0) {
                    pending.unitPrice
                } else if (event.side == "BUY" && event.quantity > 0) {
                    event.totalCoins / event.quantity.toDouble()
                } else {
                    0.0
                }
                recentConfirmedPlacements.removeAll { now - it.confirmedAtMs >= RECENT_PLACEMENT_GRACE_MS }
                recentConfirmedPlacements.add(
                    RecentConfirmedPlacement(
                        side = event.side,
                        slug = slug,
                        quantity = event.quantity,
                        unitPrice = grossUnitPrice,
                        confirmedAtMs = now,
                        matchPrice = event.side == "BUY" || matchedPending,
                    ),
                )
                if (matchedPending) {
                    pending.confirmedBySetup = true
                    pending.needsManageVerify = false
                    lastProgressAtMs = now
                    return
                }
                val restored = restoreLateRolledBackOrder(event, slug, now)
                if (event.side == "SELL") {
                    consecutiveSellRollbackCountsBySlug.remove(slug)
                    if (!restored && event.quantity > 0) {
                        // Manual SELL placement (or idle placement without a sweep): protect its units in escrow immediately!
                        adjustActiveSellUnits(slug, event.quantity.toLong())
                    }
                }
                return
            }
            is BazaarChatEvent.OrderFilled -> {
                needsManageOrdersSweep = true
                if (lastObservedScreen?.kind == BazaarScreenKind.MANAGE_ORDERS) {
                    needsManageOrdersReopen = true
                }
                thinkUntilMs = 0L
                if (event.side == "BUY") {
                    urgentFillPending = true
                }
                return
            }
            is BazaarChatEvent.BuyClaimed -> {
                maxOrdersHitUntilClear = false
                awaitingClaimCheck?.receivedClaimChat = true
                consecutiveClaimAttempts = 0
                lastClaimAttemptKey = ""
                removeMatchingRecentPlacement("BUY", GuiBazaarMarketSource.normalizeItemId(event.itemName), event.quantity)
                orderTracker.recordOrderClaimed("BUY", event.itemName, event.quantity, now)
                orderJournal.recordClaimed("BUY", event.itemName, event.quantity, event.totalCoins, event.unitPrice, now)
                onOrderClaimed?.invoke("BUY", event.itemName, event.quantity, event.totalCoins, event.unitPrice)
                val cleanName = TextSanitizer.vanillaChatText(event.itemName)
                if ((mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) &&
                    canSellItem(cleanName)
                ) {
                    enqueuePendingSell(cleanName, event.quantity, usePartialRightClick = false, highPriority = true)
                }
                return
            }
            is BazaarChatEvent.SellClaimed -> {
                maxOrdersHitUntilClear = false
                awaitingClaimCheck?.receivedClaimChat = true
                consecutiveClaimAttempts = 0
                lastClaimAttemptKey = ""
                orderTracker.recordOrderClaimed("SELL", event.itemName, event.quantity, now)
                orderJournal.recordClaimed("SELL", event.itemName, event.quantity, event.totalNetCoins, event.grossUnitPrice, now)
                val claimSlug = GuiBazaarMarketSource.normalizeItemId(event.itemName)
                removeMatchingRecentPlacement("SELL", claimSlug, event.quantity)
                adjustActiveSellUnits(claimSlug, -event.quantity.toLong())
                val reservations = activeEscapeReservationsBySlug[claimSlug]
                if (!reservations.isNullOrEmpty()) {
                    val idx = if (event.grossUnitPrice > 0.0) {
                        reservations.indexOfFirst {
                            it.unitPrice > 0.0 && abs(it.unitPrice - event.grossUnitPrice) <= 0.11
                        }
                    } else {
                        0
                    }
                    if (idx >= 0) {
                        val costBasis = itemCostBasisProvider(event.itemName)?.takeIf { it.isFinite() && it > 0.0 }
                        val realizedLoss = if (costBasis != null && event.quantity > 0) {
                            (costBasis * event.quantity.toDouble() - event.totalNetCoins).coerceAtLeast(0.0)
                        } else {
                            0.0
                        }
                        sessionStopLossEscapeRealizedCoins += realizedLoss
                        val res = reservations[idx]
                        val claimedQty = event.quantity.coerceAtLeast(0)
                        if (claimedQty >= res.remainingQuantity || res.remainingLossCoins - realizedLoss <= 1e-6) {
                            reservations.removeAt(idx)
                        } else {
                            res.remainingQuantity = (res.remainingQuantity - claimedQty).coerceAtLeast(0)
                            res.remainingLossCoins = (res.remainingLossCoins - realizedLoss).coerceAtLeast(0.0)
                        }
                        if (reservations.isEmpty()) {
                            activeEscapeReservationsBySlug.remove(claimSlug)
                        }
                    }
                }
                onOrderClaimed?.invoke("SELL", event.itemName, event.quantity, event.totalNetCoins, event.grossUnitPrice)
                return
            }
            is BazaarChatEvent.BuyCancelled -> {
                maxOrdersHitUntilClear = false
                val pending = pendingCancelConfirmation?.takeIf { it.order.side.equals("BUY", ignoreCase = true) }
                revertRecordedCancelVolume(
                    side = "BUY",
                    itemSlug = pending?.let { GuiBazaarMarketSource.normalizeItemId(it.order.itemName) },
                    refundCoins = event.refundCoins,
                    quantity = 0,
                    pending = pending,
                    now = now,
                )
                if (pending != null) {
                    pendingCancelConfirmation = null
                    removeMatchingRecentPlacement("BUY", GuiBazaarMarketSource.normalizeItemId(pending.order.itemName), pending.order.orderAmount ?: 0)
                    finalizeCancel(pending.order, pending.decision, now, refundCoins = event.refundCoins)
                } else {
                    lastMessage = "Cancelled Buy Order (refunded ${event.refundCoins} coins)"
                }
                return
            }
            is BazaarChatEvent.SellCancelled -> {
                maxOrdersHitUntilClear = false
                val slug = GuiBazaarMarketSource.normalizeItemId(event.itemName)
                removeMatchingRecentPlacement("SELL", slug, event.quantity)
                val pending = pendingCancelConfirmation?.takeIf {
                    it.order.side.equals("SELL", ignoreCase = true) &&
                        GuiBazaarMarketSource.normalizeItemId(it.order.itemName) == slug
                }
                revertRecordedCancelVolume(
                    side = "SELL",
                    itemSlug = slug,
                    refundCoins = 0.0,
                    quantity = event.quantity,
                    pending = pending,
                    now = now,
                )
                if (pending != null) {
                    pendingCancelConfirmation = null
                    adjustActiveSellUnits(slug, -event.quantity.toLong())
                    finalizeCancel(pending.order, pending.decision, now)
                } else {
                    recentScreenFinalizedCancels.removeAll { now - it.finalizedAtMs > 15_000L }
                    val screenFinalizedIdx = recentScreenFinalizedCancels.indexOfFirst {
                        it.side == "SELL" &&
                            it.slug == slug &&
                            (it.quantity <= 0 || it.quantity == event.quantity)
                    }
                    if (screenFinalizedIdx >= 0) {
                        // Already finalized via Manage Orders screen disappearance: avoid double-journaling
                        // or decrementing a surviving sibling's count, escrow, or escape reservation.
                        recentScreenFinalizedCancels.removeAt(screenFinalizedIdx)
                    } else {
                        adjustActiveSellUnits(slug, -event.quantity.toLong())
                        val prevSellCount = activeSellOrderCountsByItem[slug] ?: 0
                        val reservations = activeEscapeReservationsBySlug[slug]
                        val hasNonEscapeSibling = reservations != null && prevSellCount > reservations.size
                        if (!hasNonEscapeSibling) {
                            releaseOneEscapeReservation(slug, quantity = event.quantity, unitPrice = 0.0)
                        }
                        if (prevSellCount <= 1) {
                            activeSellOrderCountsByItem.remove(slug)
                        } else {
                            activeSellOrderCountsByItem[slug] = prevSellCount - 1
                        }
                        orderTracker.recordCancelled("SELL", event.itemName, cancelSuppressSecProvider(), now, null)
                        orderJournal.recordCancelled("SELL", event.itemName, event.quantity, 0, 0.0, "MANUAL_CANCEL", now)
                    }
                }
                val cleanName = TextSanitizer.vanillaChatText(event.itemName)
                if ((mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) &&
                    canSellItem(cleanName)
                ) {
                    enqueuePendingSell(cleanName, event.quantity, usePartialRightClick = false, highPriority = true)
                } else if ((mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) &&
                    !EssenceItems.isEssenceItem(cleanName) &&
                    !isItemBlacklistedProvider(cleanName)
                ) {
                    // Server inventory-slot packet can arrive a tick after [Bazaar] Cancelled! chat.
                    // Queue it briefly and pause Manage Orders cancel scanning so we don't double-click the next cancel.
                    recentSellCancelAtMs = now
                    recentSellCancelItemName = cleanName
                    orderTxnWaitUntilMs = maxOf(orderTxnWaitUntilMs, now + 350L)
                    enqueuePendingSell(cleanName, event.quantity, usePartialRightClick = false, highPriority = true)
                }
                return
            }
            is BazaarChatEvent.AlreadyCancelled -> {
                pendingCancelConfirmation?.let { cancel ->
                    cancel.alreadyCancelledSeen = true
                    if (cancel.alreadyCancelledAtMs == 0L) {
                        cancel.alreadyCancelledAtMs = now
                    }
                    lastProgressAtMs = maxOf(lastProgressAtMs, now)
                }
                if (lastObservedScreen?.kind == BazaarScreenKind.MANAGE_ORDERS) {
                    needsManageOrdersReopen = true
                    forceManageOrdersRefresh = true
                }
                onDiagnosticLog("INFO", "Order already cancelled chat received: ${event.rawMessage}")
                return
            }
            is BazaarChatEvent.InstantSold -> {
                onInstantSold?.invoke(event.itemName, event.quantity, event.totalCoins)
                val slug = GuiBazaarMarketSource.normalizeItemId(event.itemName)
                if (EssenceItems.isEssenceItem(event.itemName) || !inventoryHasItem(event.itemName)) {
                    pendingSellItems.removeAll { GuiBazaarMarketSource.normalizeItemId(it.itemName) == slug }
                    orderJournal.clearUnderwater(event.itemName, now, "instant_sold")
                }
                return
            }
            BazaarChatEvent.GoodsToClaim -> {
                val pending = pendingCancelConfirmation
                if (pending != null) {
                    pending.blockedByGoodsToClaim = true
                    pending.sawCancellingProgress = false
                    pending.alreadyCancelledSeen = false
                    pending.alreadyCancelledAtMs = 0L
                    pendingPartialClaimAndCancel = pending.order
                    pendingPartialClaimAtMs = now
                    pendingCancelDecision = pending.decision
                    lastProgressAtMs = now
                    lastMessage = "Goods to claim on ${pending.order.itemName}; claiming before cancel"
                } else {
                    needsManageOrdersSweep = true
                    lastMessage = "Goods to claim before cancel"
                }
                return
            }
            is BazaarChatEvent.ClaimError -> {
                awaitingClaimCheck = null
                consecutiveClaimAttempts = 0
                if (lastClaimAttemptKey.isNotEmpty()) {
                    val skipMs = if (event.nothingToClaim) NOTHING_TO_CLAIM_SKIP_MS else CLAIM_ERROR_SKIP_MS
                    claimSkipUntilMs[lastClaimAttemptKey] = maxOf(claimSkipUntilMs[lastClaimAttemptKey] ?: 0L, now + skipMs)
                    lastClaimAttemptKey = ""
                }
                orderTxnWaitUntilMs = maxOf(orderTxnWaitUntilMs, now + 1_500L)
                lastProgressAtMs = maxOf(lastProgressAtMs, now)
                if (lastObservedScreen?.kind == BazaarScreenKind.MANAGE_ORDERS) {
                    needsManageOrdersReopen = true
                    forceManageOrdersRefresh = true
                }
                if (!event.nothingToClaim) {
                    onNotification("WARN", "Claim error: ${event.rawMessage}")
                } else {
                    onDiagnosticLog("INFO", "Claim skipped (nothing to claim): ${event.rawMessage}")
                }
                return
            }
            is BazaarChatEvent.MaxOrdersReached -> {
                val pending = pendingSubmitVerification
                if (pending != null) {
                    rollbackPendingSubmit(saveForLateRestore = false, now = now)
                    orderTracker.suppress(pending.side, pending.itemName, MISSING_ORDER_SUPPRESS_SEC, now)
                    if (pending.side == "SELL") {
                        confirmSellSuppressedUntilMs[pending.slug] = now + MISSING_ORDER_SUPPRESS_SEC * 1_000L
                    }
                }
                serverOrderLimit = event.limit
                maxOrdersHitUntilClear = true
                activeOrdersCount = maxOf(activeOrdersCount, event.limit)
                backoffUntilMs = maxOf(backoffUntilMs, now + cooldownBackoffMs)
                onDiagnosticLog("WARN", "Server rejected order: maximum of ${event.limit} Bazaar orders reached")
                val configuredTier = taxTierProvider()
                if (event.limit < configuredTier.maxBazaarOrderSlots && taxTierMismatchWarnedLimit != event.limit) {
                    taxTierMismatchWarnedLimit = event.limit
                    onNotification(
                        "WARN",
                        "Server max Bazaar orders is ${event.limit}, but Tax Tier is set to ${configuredTier.displayName} (${configuredTier.maxBazaarOrderSlots} slots) — update Bazaar Tax Tier in Settings!",
                    )
                }
                if (mode == AutomationMode.BUY_ORDER || mode == AutomationMode.SELL_OFFER) {
                    stop("Reached maximum of ${event.limit} Bazaar orders", closeScreen = true)
                } else if (mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) {
                    autoNextMode = AutomationMode.MANAGE_ORDERS
                    step = Step.OPEN_MANAGE
                    openedBzCommandSent = false
                    lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
                    lastMessage = "Max ${event.limit} Bazaar orders reached"
                }
                return
            }
            is BazaarChatEvent.ServerTooLaggy -> {
                onDiagnosticLog("WARN", "Bazaar lobby too laggy: ${event.rawMessage}")
                // Always release any active slow-cancel hold and goods-to-claim latch; in AUTO_FLIP/SELL_THEM_OFF
                // keep pendingCancelConfirmation marked for one-shot verification on the next loaded Manage Orders
                // screen (discarded immediately if the order is still live) so late Cancelled! chat can still match.
                pendingCancelConfirmation?.let { cancel ->
                    cancel.sawCancellingProgress = false
                    cancel.alreadyCancelledSeen = false
                    cancel.alreadyCancelledAtMs = 0L
                    cancel.blockedByGoodsToClaim = false
                    cancel.verifyOnceOnManageOrders = true
                }
                if (mode == AutomationMode.BUY_ORDER || mode == AutomationMode.SELL_OFFER || mode == AutomationMode.MANAGE_ORDERS) {
                    val pending = pendingSubmitVerification
                    if (pending != null && !pending.confirmedBySetup) {
                        rollbackPendingSubmit(saveForLateRestore = true, now = now)
                    }
                    stop("Bazaar server too laggy: ${event.rawMessage}", closeScreen = true)
                } else if (mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) {
                    if (!paused && !suppressServerSafetyProvider()) {
                        // Preserve pendingSubmitVerification and pendingCancelConfirmation for one-shot
                        // post-recovery Manage Orders verification (and late cancel chat during the pause).
                        pendingCancelOrder = null
                        pendingCancelDecision = null
                        awaitingClaimCheck = null
                        pendingPartialClaimAndCancel = null
                        pendingPartialClaimAtMs = 0L
                        pause("Bazaar lobby too laggy")
                        onServerTooLaggy?.invoke(event.rawMessage)
                    }
                }
                return
            }
            is BazaarChatEvent.OrderCooldown -> {
                val hadPendingSubmit = pendingSubmitVerification != null
                if (hadPendingSubmit) {
                    rollbackPendingSubmit(saveForLateRestore = false, now = now)
                }
                backoffUntilMs = maxOf(backoffUntilMs, now + event.waitMs)
                lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
                if (hadPendingSubmit && (mode == AutomationMode.BUY_ORDER || mode == AutomationMode.SELL_OFFER)) {
                    stop("Order cooldown (${(event.waitMs + 999L) / 1_000L}s): order not placed", closeScreen = true)
                } else if (hadPendingSubmit && (mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF)) {
                    autoNextMode = AutomationMode.MANAGE_ORDERS
                    step = Step.OPEN_MANAGE
                    openedBzCommandSent = false
                    lastMessage = "Order cooldown (${(event.waitMs + 999L) / 1_000L}s); rolled back"
                } else {
                    lastMessage = "Order cooldown (${(event.waitMs + 999L) / 1_000L}s); backing off"
                }
                onDiagnosticLog("INFO", lastMessage)
                return
            }
            is BazaarChatEvent.PriceRejected -> {
                val pending = pendingSubmitVerification
                if (pending != null) {
                    rollbackPendingSubmit(saveForLateRestore = false, now = now)
                    orderTracker.suppress(pending.side, pending.itemName, MISSING_ORDER_SUPPRESS_SEC, now)
                    if (pending.side == "SELL") {
                        confirmSellSuppressedUntilMs[pending.slug] = now + MISSING_ORDER_SUPPRESS_SEC * 1_000L
                    }
                    backoffUntilMs = maxOf(backoffUntilMs, now + cooldownBackoffMs)
                    onDiagnosticLog("WARN", "Server rejected order price (${event.rawMessage}) for ${pending.side} ${pending.itemName}; rolled back")
                    if (mode == AutomationMode.BUY_ORDER || mode == AutomationMode.SELL_OFFER) {
                        stop("Order price rejected: ${event.rawMessage}", closeScreen = true)
                    } else if (mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) {
                        autoNextMode = AutomationMode.MANAGE_ORDERS
                        step = Step.OPEN_MANAGE
                        openedBzCommandSent = false
                        lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
                        lastMessage = "Order price rejected for ${pending.itemName}; returning to Manage Orders"
                    }
                } else {
                    onDiagnosticLog("INFO", "Price rejection chat (no pending mod submit): ${event.rawMessage}")
                }
                return
            }
            BazaarChatEvent.DailyLimitReached -> {
                val today = utcDateString(now)
                dailyLimitHitUtcDate = today
                lastMessage = "Paused: Daily Bazaar limit reached"
                if (dailyLimitAlertSentUtcDate != today) {
                    dailyLimitAlertSentUtcDate = today
                    onNotification("ALERT", "Paused: Daily Bazaar limit reached")
                }
                return
            }
            is BazaarChatEvent.NotEnoughCoins -> {
                val pending = pendingSubmitVerification
                if (pending != null) {
                    rollbackPendingSubmit(saveForLateRestore = false, now = now)
                }
                if (mode == AutomationMode.BUY_ORDER || mode == AutomationMode.SELL_OFFER) {
                    stop("Server rejected order: ${event.rawMessage}", closeScreen = true)
                } else {
                    pendingChatSkipSide = pending?.side ?: "BUY"
                    pendingChatSkipReason = "Server rejected order: ${event.rawMessage}"
                    lastProgressAtMs = now
                }
                return
            }
        }
    }

    fun tick(screen: ClassifiedBazaarScreen?, signOpen: Boolean): AutomationAction {
        if (mode == AutomationMode.IDLE) {
            return AutomationAction.None
        }
        val now = clockMs()
        if (screen != null) {
            lastObservedScreen = screen
            nullScreenSinceMs = 0L
            lastSignActivityAtMs = 0L
            bzCommandSentAtMs = 0L
            bzRetryCount = 0
            if (screen.containerId != pendingNavClickContainerId) {
                clearPendingNavClick()
            }
            if (screen.kind == BazaarScreenKind.MANAGE_ORDERS || screen.kind == BazaarScreenKind.SEARCH_RESULTS) {
                navReopenCycles = 0
            }
            if (screen.kind != BazaarScreenKind.MANAGE_ORDERS) {
                needsManageOrdersReopen = false
                forceManageOrdersRefresh = false
                staleManageOrdersContainerId = null
                staleManageOrdersRefreshAtMs = 0L
            }
        } else {
            lastObservedScreen = null
            if (signOpen) {
                // While a search/quantity/price sign is open, controller passes screen=null;
                // never count sign entry time toward closed-screen /bz recovery.
                nullScreenSinceMs = 0L
                lastSignActivityAtMs = now
            } else if (nullScreenSinceMs == 0L) {
                nullScreenSinceMs = now
            }
            clearPendingNavClick()
            needsManageOrdersReopen = false
            forceManageOrdersRefresh = false
            staleManageOrdersContainerId = null
            staleManageOrdersRefreshAtMs = 0L
        }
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
            if (screen?.kind == BazaarScreenKind.MANAGE_ORDERS) {
                needsManageOrdersReopen = true
            }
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
            if (screen?.kind == BazaarScreenKind.MANAGE_ORDERS) {
                needsManageOrdersReopen = true
            }
        }
        if (orderTxnWaitUntilMs > 0L) {
            if (now < orderTxnWaitUntilMs) {
                lastProgressAtMs = maxOf(lastProgressAtMs, now)
                return AutomationAction.None
            }
            orderTxnWaitUntilMs = 0L
        }
        val minDelay = if (nextActionDelayMs > 0L) nextActionDelayMs else actionDelayMsProvider().coerceAtLeast(0L)
        if (lastActionAtMs != 0L && now - lastActionAtMs < minDelay) {
            return AutomationAction.None
        }
        if (now - lastProgressAtMs >= stuckTimeoutMs) {
            val screenDiag = if (screen != null) {
                " (screen=${screen.kind}, title='${screen.title}')"
            } else {
                " (screen=NONE)"
            }
            val reason = "Stuck timeout in $mode/$step$screenDiag"
            val isAutoMode = mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF
            val isPreSubmitNavStall = isAutoMode &&
                screen != null &&
                pendingSubmitVerification == null &&
                !submitSent &&
                !confirmClicked &&
                (autoNextMode == AutomationMode.BUY_ORDER || autoNextMode == AutomationMode.SELL_OFFER) &&
                (
                    step == Step.OPEN_BZ ||
                        step == Step.SEARCH_SIGN ||
                        step == Step.SELECT_PRODUCT ||
                        step == Step.MENU_STEP ||
                        step == Step.ITEM_OPEN_BUY ||
                        step == Step.ITEM_OPEN_SELL
                    )
            if (isPreSubmitNavStall) {
                val side = if (autoNextMode == AutomationMode.SELL_OFFER) "SELL" else "BUY"
                return handleConfirmFailure(side, reason, now)
            }
            val canHandOffToRecovery = isAutoMode &&
                (
                    screen != null ||
                        bzCommandSentAtMs > 0L ||
                        step == Step.OPEN_MANAGE ||
                        step == Step.OPEN_BZ ||
                        step == Step.INSPECT_MANAGE ||
                        step == Step.SELL_CONFIRM ||
                        step == Step.BUY_CONFIRM ||
                        pendingSubmitVerification?.needsManageVerify == true
                    )
            if (canHandOffToRecovery && onStuckMenuOpenRecovery?.invoke(reason) == true) {
                // Lobby is likely freezing/stalled (either /bz stopped opening or an open menu stopped responding).
                // Stay paused in AutoRecoveryManager instead of stopping to IDLE so `/warp home -> /hub`
                // runs cleanly while preserving any pending submit verification.
                pause(reason)
                return AutomationAction.None
            }
            onNotification("ALERT", reason)
            return stop(reason)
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
        if (pendingVerify != null && pendingVerify.confirmedBySetup) {
            return completeVerifiedSubmit(pendingVerify, now, screen)
        }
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
        clearTransientFlowState(clearIdleSession = false)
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
        val cmd = if (activeNavMode == BazaarNavigationMode.DIRECT_COMMAND) {
            step = Step.SELECT_PRODUCT
            "bz ${TextSanitizer.stripPrivateUseIcons(targetItemName)}"
        } else {
            "bz"
        }
        if (shouldReopenClosedScreen(now)) {
            openedBzCommandSent = false
        }
        if (!openedBzCommandSent) {
            openedBzCommandSent = true
            bzCommandSentAtMs = now
            bzRetryCount = 0
            return recordAction(now, sendCleanCommand(cmd), advanceProgress = navReopenCycles < MAX_NAV_REOPEN_CYCLES)
        }
        if (bzCommandSentAtMs > 0L && now - bzCommandSentAtMs >= BZ_RETRY_INTERVAL_MS && bzRetryCount < MAX_BZ_RETRIES) {
            bzRetryCount++
            bzCommandSentAtMs = now
            return recordAction(now, sendCleanCommand(cmd), advanceProgress = false)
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
            val searchSlot = screen.searchSlot ?: return AutomationAction.None
            step = Step.SEARCH_SIGN
            return clickNavigationSlotWithBackoff(now, screen, searchSlot, "Open Bazaar Search")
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
            val stopReason = "Stopped auto-flip after $consecutiveConfirmSkips consecutive confirm failures (last: $reason)"
            onNotification("ALERT", stopReason)
            return stop(stopReason, closeScreen = true)
        }
        submitSent = false
        confirmClicked = false
        pendingSubmitVerification = null
        openedBzCommandSent = false
        activeSellPartialRightClick = false
        targetCustomPrice = null
        expectedReferencePrice = null
        expectedExitSellPrice = null
        autoNextMode = AutomationMode.MANAGE_ORDERS
        step = Step.OPEN_MANAGE
        lastProgressAtMs = now
        lastMessage = "Skipped $targetItemName: $reason"
        return AutomationAction.CloseScreen
    }

    private fun matchesOrderSignature(
        order: ActiveOrderEntry,
        side: String,
        slug: String,
        quantity: Int,
        unitPrice: Double,
    ): Boolean {
        if (!order.side.equals(side, ignoreCase = true)) return false
        if (GuiBazaarMarketSource.normalizeItemId(order.itemName) != slug) return false
        if (quantity > 0 && order.orderAmount != quantity) return false
        val price = order.pricePerUnit ?: return false
        return abs(price - unitPrice) <= 0.11
    }

    private fun rollbackPendingSubmit(saveForLateRestore: Boolean, now: Long) {
        val rb = pendingSubmitVerification ?: return
        pendingSubmitVerification = null
        submitSent = false
        confirmClicked = false
        step = if (rb.side == "BUY") Step.BUY_CONFIRM else Step.SELL_CONFIRM
        activeOrdersCount = (activeOrdersCount - 1).coerceAtLeast(0)
        val prevCount = activeOrderCountsByItem[rb.slug] ?: 0
        if (prevCount <= 1) {
            activeOrderCountsByItem.remove(rb.slug)
        } else {
            activeOrderCountsByItem[rb.slug] = prevCount - 1
        }
        if (rb.side == "BUY") {
            val prevBuyCount = activeBuyOrderCountsByItem[rb.slug] ?: 0
            if (prevBuyCount <= 1) {
                activeBuyOrderCountsByItem.remove(rb.slug)
            } else {
                activeBuyOrderCountsByItem[rb.slug] = prevBuyCount - 1
            }
        } else if (rb.side == "SELL") {
            val prevSellCount = activeSellOrderCountsByItem[rb.slug] ?: 0
            if (prevSellCount <= 1) {
                activeSellOrderCountsByItem.remove(rb.slug)
            } else {
                activeSellOrderCountsByItem[rb.slug] = prevSellCount - 1
            }
        }
        if (rb.addedOrderCoins > 0.0) {
            val remainingCoins = (activeOrderCoinsByItem[rb.slug] ?: 0.0) - rb.addedOrderCoins
            if (remainingCoins <= 0.0) {
                activeOrderCoinsByItem.remove(rb.slug)
            } else {
                activeOrderCoinsByItem[rb.slug] = remainingCoins
            }
            if (rb.side == "BUY") {
                val remBuy = (activeBuyCoinsByItem[rb.slug] ?: 0.0) - rb.addedOrderCoins
                if (remBuy <= 0.0) activeBuyCoinsByItem.remove(rb.slug) else activeBuyCoinsByItem[rb.slug] = remBuy
            } else {
                val remSell = (activeSellCoinsByItem[rb.slug] ?: 0.0) - rb.addedOrderCoins
                if (remSell <= 0.0) activeSellCoinsByItem.remove(rb.slug) else activeSellCoinsByItem[rb.slug] = remSell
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
        if (rb.side == "SELL") {
            adjustActiveSellUnits(rb.slug, -rb.quantity.toLong())
        }
        publishOpenOrderCoins()
        orderTracker.restoreOrRemoveOrder(rb.side, rb.itemName, rb.previousTrackedOrder)
        orderJournal.recordRollback(rb.side, rb.itemName, rb.quantity, rb.unitPrice, now)
        if (rb.escapeLossCoins > 0.0) {
            releaseOneEscapeReservation(rb.slug, quantity = rb.quantity, unitPrice = rb.unitPrice, exactLoss = rb.escapeLossCoins)
        }
        if (rb.side == "BUY") {
            val idx = recentBuyPurseReservations.indexOfLast { it.slug == rb.slug }
            if (idx >= 0) recentBuyPurseReservations.removeAt(idx)
        }
        if (rb.recordedVolumeCoins > 0.0) {
            onTradeVolumeReverted(rb.recordedVolumeCoins)
        }
        if (saveForLateRestore) {
            rolledBackSubmits.removeAll { now - it.rolledBackAtMs > LATE_SETUP_RESTORE_WINDOW_MS }
            rb.rolledBackAtMs = now
            rolledBackSubmits.add(rb)
        }
    }

    private fun restoreLateRolledBackOrder(event: BazaarChatEvent.OrderSetup, slug: String, now: Long): Boolean {
        rolledBackSubmits.removeAll { now - it.rolledBackAtMs > LATE_SETUP_RESTORE_WINDOW_MS }
        val idx = rolledBackSubmits.indexOfFirst { rb ->
            rb.side == event.side &&
                rb.slug == slug &&
                (rb.quantity <= 0 || rb.quantity == event.quantity)
        }
        if (idx < 0) return false
        val rb = rolledBackSubmits.removeAt(idx)
        val qty = event.quantity.coerceAtLeast(rb.quantity).coerceAtLeast(1)
        val unitPrice = if (rb.unitPrice > 0.0) rb.unitPrice else (event.totalCoins / qty.toDouble())
        orderTracker.clearSuppression(rb.side, rb.itemName)
        if (rb.side == "SELL") {
            confirmSellSuppressedUntilMs.remove(rb.slug)
            consecutiveSellRollbackCountsBySlug.remove(rb.slug)
        }
        val restoreVol = if (rb.recordedVolumeCoins > 0.0) rb.recordedVolumeCoins else event.totalCoins
        orderTracker.recordOrderPlaced(
            side = rb.side,
            itemName = rb.itemName,
            expectedPrice = unitPrice,
            quantity = qty,
            nowMs = now,
            recordedVolumeCoins = restoreVol,
            recordedVolumeUtcDate = utcDateString(now),
        )
        orderJournal.recordPlaced(rb.side, rb.itemName, qty, unitPrice, now)
        activeOrdersCount++
        activeOrderItemIds.add(rb.slug)
        if (rb.side == "BUY") activeBuyItemIds.add(rb.slug) else activeSellItemIds.add(rb.slug)
        activeOrderCountsByItem[rb.slug] = (activeOrderCountsByItem[rb.slug] ?: 0) + 1
        if (rb.side == "BUY") {
            activeBuyOrderCountsByItem[rb.slug] = (activeBuyOrderCountsByItem[rb.slug] ?: 0) + 1
        } else if (rb.side == "SELL") {
            activeSellOrderCountsByItem[rb.slug] = (activeSellOrderCountsByItem[rb.slug] ?: 0) + 1
            adjustActiveSellUnits(rb.slug, qty.toLong())
        }
        val restoreCoins = if (rb.addedOrderCoins > 0.0) rb.addedOrderCoins else event.totalCoins
        if (restoreCoins > 0.0) {
            activeOrderCoinsByItem[rb.slug] = (activeOrderCoinsByItem[rb.slug] ?: 0.0) + restoreCoins
            if (rb.side == "BUY") {
                activeBuyCoinsByItem[rb.slug] = (activeBuyCoinsByItem[rb.slug] ?: 0.0) + restoreCoins
            } else {
                activeSellCoinsByItem[rb.slug] = (activeSellCoinsByItem[rb.slug] ?: 0.0) + restoreCoins
            }
        }
        publishOpenOrderCoins()
        if (rb.escapeLossCoins > 0.0) {
            activeEscapeReservationsBySlug.getOrPut(rb.slug) { ArrayList() }.add(
                EscapeReservation(
                    remainingQuantity = qty,
                    unitPrice = unitPrice,
                    remainingLossCoins = rb.escapeLossCoins,
                ),
            )
        }
        if (restoreVol > 0.0) {
            onTradeVolumeRecorded(restoreVol)
        }
        lastMessage = "Late setup confirmed ${rb.side} ${rb.itemName}; restored order"
        return true
    }

    private fun recordSellRollbackBackoffSec(slug: String, itemName: String, reason: String): Long {
        val count = (consecutiveSellRollbackCountsBySlug[slug] ?: 0) + 1
        consecutiveSellRollbackCountsBySlug[slug] = count
        val sec = when (count) {
            1 -> MISSING_ORDER_SUPPRESS_SEC // 2m
            2 -> 300L                       // 5m
            3 -> 900L                       // 15m
            else -> 1_800L                  // 30m
        }
        if (count >= 3) {
            onNotification(
                "WARN",
                "Repeated SELL rollback for $itemName (${count}x: $reason) — backing off ${sec / 60}m (check order slots or item eligibility)",
            )
        }
        return sec
    }

    private fun completeVerifiedSubmit(
        pending: PendingSubmitVerification,
        now: Long,
        screen: ClassifiedBazaarScreen?,
    ): AutomationAction {
        pendingSubmitVerification = null
        confirmClicked = false
        consecutiveConfirmSkips = 0
        if (pending.side == "SELL") {
            consecutiveSellRollbackCountsBySlug.remove(pending.slug)
        }
        if (mode == AutomationMode.BUY_ORDER || mode == AutomationMode.SELL_OFFER) {
            submitSent = false
            return finish("Verified ${pending.side.lowercase(Locale.ROOT)} order placed: ${pending.itemName}")
        }
        lastMessage = "Verified ${pending.side} ${pending.itemName} placed"
        return if (screen?.kind == BazaarScreenKind.MANAGE_ORDERS) {
            val visibleNow = screen.isManageOrdersLoaded && screen.activeOrders.count {
                matchesOrderSignature(it, pending.side, pending.slug, pending.quantity, pending.unitPrice)
            } > pending.preMatchingCount
            submitSent = false
            autoNextMode = AutomationMode.MANAGE_ORDERS
            if (!visibleNow) {
                // Stale Manage Orders frame opened before escrow finished — bounce to refresh
                // instead of scanning the stale snapshot and wiping activeOrderItemIds.
                val back = screen.goBackSlot
                step = Step.OPEN_MANAGE
                staleManageOrdersContainerId = screen.containerId
                staleManageOrdersRefreshAtMs = now
                forceManageOrdersRefresh = true
                if (back != null) {
                    recordAction(now, AutomationAction.ClickSlot(screen.containerId, back, reason = "Refresh stale Manage Orders after ${pending.side} setup"))
                } else {
                    openedBzCommandSent = false
                    recordAction(now, AutomationAction.CloseScreen)
                }
            } else {
                step = Step.INSPECT_MANAGE
                tickManageOrders(now, screen)
            }
        } else {
            completeSubFlow(lastMessage, screen)
        }
    }

    private fun tickVerifyPendingSubmit(
        now: Long,
        screen: ClassifiedBazaarScreen?,
        pending: PendingSubmitVerification,
    ): AutomationAction {
        if (pending.confirmedBySetup) {
            return completeVerifiedSubmit(pending, now, screen)
        }
        if (screen == null) {
            if (shouldReopenClosedScreen(now)) {
                openedBzCommandSent = false
            }
            if (!openedBzCommandSent) {
                openedBzCommandSent = true
                bzCommandSentAtMs = now
                bzRetryCount = 0
                return recordAction(now, sendCleanCommand("bz"), advanceProgress = navReopenCycles < MAX_NAV_REOPEN_CYCLES)
            }
            if (bzCommandSentAtMs > 0L && now - bzCommandSentAtMs >= BZ_RETRY_INTERVAL_MS && bzRetryCount < MAX_BZ_RETRIES) {
                bzRetryCount++
                bzCommandSentAtMs = now
                return recordAction(now, sendCleanCommand("bz"), advanceProgress = false)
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
                    clickNavigationSlotWithBackoff(now, screen, slot, "Verify pending ${pending.side} in Manage Orders")
                } else {
                    openedBzCommandSent = false
                    recordAction(now, AutomationAction.CloseScreen)
                }
            }
            BazaarScreenKind.MANAGE_ORDERS -> {
                if (!screen.isManageOrdersLoaded) {
                    return AutomationAction.None
                }
                val matchingCount = screen.activeOrders.count {
                    matchesOrderSignature(it, pending.side, pending.slug, pending.quantity, pending.unitPrice)
                }
                if (matchingCount > pending.preMatchingCount) {
                    return completeVerifiedSubmit(pending, now, screen)
                }
                if (pending.firstMissingAtMs == 0L) {
                    pending.firstMissingAtMs = now
                }
                if (now - pending.firstMissingAtMs < MISSING_VERIFY_SETTLE_MS) {
                    lastProgressAtMs = now
                    return AutomationAction.None
                }
                // Still missing after settle window -> roll back, suppress with exponential backoff on repeated SELL rollbacks.
                rollbackPendingSubmit(saveForLateRestore = true, now = now)
                val suppressSec = if (pending.side == "SELL") {
                    recordSellRollbackBackoffSec(pending.slug, pending.itemName, reason = "missing in Manage Orders")
                } else {
                    MISSING_ORDER_SUPPRESS_SEC
                }
                orderTracker.suppress(pending.side, pending.itemName, suppressSec, now)
                if (pending.side == "SELL") {
                    confirmSellSuppressedUntilMs[pending.slug] = now + suppressSec * 1_000L
                }
                if (mode == AutomationMode.BUY_ORDER || mode == AutomationMode.SELL_OFFER) {
                    return stop("Order ${pending.side} ${pending.itemName} missing in Manage Orders; rolled back", closeScreen = true)
                }
                autoNextMode = AutomationMode.MANAGE_ORDERS
                step = Step.INSPECT_MANAGE
                lastProgressAtMs = now
                lastMessage = "Order ${pending.side} ${pending.itemName} missing in Manage Orders; rolled back & suppressed ${suppressSec / 60}m"
                return tickManageOrders(now, screen)
            }
            else -> {
                openedBzCommandSent = false
                recordAction(now, AutomationAction.CloseScreen)
            }
        }
    }

    private fun handleSubmittedScreenClosed(now: Long, summary: String, currentScreen: ClassifiedBazaarScreen? = null): AutomationAction {
        val pending = pendingSubmitVerification
        if (pending != null && !pending.confirmedBySetup) {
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
                    buyQtyClickCount = 0
                    buyQtyFirstClickAtMs = 0L
                    buyQtyLastClickAtMs = 0L
                    step = Step.BUY_PICK_PRICE
                    recordAction(now, cleanSign(targetQuantity.toString(), "Enter buy quantity"))
                }
                Step.BUY_PRICE_SIGN -> {
                    buyPriceClickCount = 0
                    buyPriceFirstClickAtMs = 0L
                    buyPriceLastClickAtMs = 0L
                    val price = targetCustomPrice ?: return stop("Missing custom buy unit price")
                    step = Step.BUY_CONFIRM
                    recordAction(now, cleanSign(formatPriceForSign(price), "Enter buy unit price"))
                }
                else -> recordAction(now, AutomationAction.CloseScreen)
            }
        }

        if (screen == null) {
            if (submitSent) {
                return handleSubmittedScreenClosed(now, "Submitted buy order: ${targetQuantity}x $targetItemName")
            }
            return tickNavigationOpen(now)
        }

        if (screen.kind != BazaarScreenKind.BUY_ORDER_QTY) {
            buyQtyClickCount = 0
            buyQtyFirstClickAtMs = 0L
            buyQtyLastClickAtMs = 0L
        }
        if (screen.kind != BazaarScreenKind.BUY_ORDER_PRICE) {
            buyPriceClickCount = 0
            buyPriceFirstClickAtMs = 0L
            buyPriceLastClickAtMs = 0L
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
                val elapsedSinceFirst = if (buyQtyFirstClickAtMs > 0L) now - buyQtyFirstClickAtMs else 0L
                if (buyQtyClickCount >= MAX_BUY_QTY_CLICKS && elapsedSinceFirst >= BUY_CLICK_TIMEOUT_MS) {
                    buyQtyClickCount = 0
                    buyQtyFirstClickAtMs = 0L
                    buyQtyLastClickAtMs = 0L
                    return handleConfirmFailure(
                        "BUY",
                        "Buy quantity sign did not open after $MAX_BUY_QTY_CLICKS clicks for $targetItemName",
                        now,
                    )
                }
                if (buyQtyClickCount > 0 && now - buyQtyLastClickAtMs < BUY_CLICK_RECLICK_INTERVAL_MS) {
                    lastProgressAtMs = now
                    return AutomationAction.None
                }
                if (buyQtyClickCount == 0) {
                    buyQtyFirstClickAtMs = now
                }
                buyQtyLastClickAtMs = now
                buyQtyClickCount++
                step = Step.BUY_QTY_SIGN
                recordAction(
                    now,
                    AutomationAction.ClickSlot(screen.containerId, 16, reason = "Custom Amount"),
                    advanceProgress = buyQtyClickCount == 1,
                )
            }
            BazaarScreenKind.BUY_ORDER_PRICE -> {
                if (targetCustomPrice == null && screen.hasInsufficientCoins) {
                    buyPriceClickCount = 0
                    buyPriceFirstClickAtMs = 0L
                    buyPriceLastClickAtMs = 0L
                    return handleConfirmFailure(
                        "BUY",
                        "Not enough coins for ${targetQuantity}x $targetItemName",
                        now,
                    )
                }
                val elapsedSinceFirst = if (buyPriceFirstClickAtMs > 0L) now - buyPriceFirstClickAtMs else 0L
                if (buyPriceClickCount >= MAX_BUY_PRICE_CLICKS && elapsedSinceFirst >= BUY_CLICK_TIMEOUT_MS) {
                    buyPriceClickCount = 0
                    buyPriceFirstClickAtMs = 0L
                    buyPriceLastClickAtMs = 0L
                    return handleConfirmFailure(
                        "BUY",
                        "Buy price screen did not advance after $MAX_BUY_PRICE_CLICKS clicks for $targetItemName (likely insufficient coins)",
                        now,
                    )
                }
                if (buyPriceClickCount > 0 && now - buyPriceLastClickAtMs < BUY_CLICK_RECLICK_INTERVAL_MS) {
                    lastProgressAtMs = now
                    return AutomationAction.None
                }
                if (buyPriceClickCount == 0) {
                    buyPriceFirstClickAtMs = now
                }
                buyPriceLastClickAtMs = now
                buyPriceClickCount++
                if (targetCustomPrice != null) {
                    step = Step.BUY_PRICE_SIGN
                    recordAction(
                        now,
                        AutomationAction.ClickSlot(screen.containerId, 16, reason = "Custom Price"),
                        advanceProgress = buyPriceClickCount == 1,
                    )
                } else {
                    step = Step.BUY_CONFIRM
                    recordAction(
                        now,
                        AutomationAction.ClickSlot(screen.containerId, 12, reason = "Top Order +0.1"),
                        advanceProgress = buyPriceClickCount == 1,
                    )
                }
            }
            BazaarScreenKind.CONFIRM_BUY_ORDER -> {
                if (confirmClicked) {
                    val pending = pendingSubmitVerification
                    if (pending != null && pending.confirmedBySetup) {
                        return completeVerifiedSubmit(pending, now, screen)
                    }
                    if (screen.hasCooldownWarning) {
                        consecutiveCooldownWarnings++
                        val delayMs = if (consecutiveCooldownWarnings >= 2) ONE_MINUTE_COOLDOWN_BACKOFF_MS else cooldownBackoffMs
                        backoffUntilMs = now + delayMs
                        lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
                        pending?.needsManageVerify = true
                        openedBzCommandSent = false
                        lastMessage = "Unclear confirm (cooldown); verifying in Manage Orders after backoff"
                        onDiagnosticLog("INFO", "$lastMessage (${delayMs / 1_000L}s)")
                        return AutomationAction.None
                    }
                    if (pending != null && !pending.confirmedBySetup && now - pending.confirmClickedAtMs >= CONFIRM_WAIT_TIMEOUT_MS) {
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
                    onDiagnosticLog("INFO", "$lastMessage (${delayMs / 1_000L}s)")
                    return AutomationAction.None
                }
                if (screen.hasInsufficientCoins) {
                    return handleConfirmFailure("BUY", "Not enough coins for ${targetQuantity}x $targetItemName", now)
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
                val maxQtyLimit = maxOrderQtyForItem(targetItemName)
                if (targetQuantity > maxQtyLimit) {
                    return handleConfirmFailure("BUY", "Confirm buy failsafe: quantity $targetQuantity exceeds orderSizeLimit ($maxQtyLimit)", now)
                }
                val maxPrice = maxPricePerItemProvider().takeIf { it.isFinite() && it > 0.0 }
                if (maxPrice != null && confirmPrice > maxPrice) {
                    return handleConfirmFailure("BUY", "Confirm buy failsafe: unit price $confirmPrice exceeds maxPricePerItem ($maxPrice)", now)
                }
                val livePurse = livePurseProvider()
                val availablePurse = effectiveAvailablePurse(now)
                val effectiveBudget = availablePurse?.let { min(maxOrderBudgetProvider(), it) } ?: maxOrderBudgetProvider()
                val totalCost = confirmPrice * targetQuantity.toDouble()
                if (totalCost > effectiveBudget) {
                    val rawBudget = livePurse?.let { min(maxOrderBudgetProvider(), it) } ?: maxOrderBudgetProvider()
                    val budgetMsg = if (totalCost <= rawBudget && purseFloorReserveCoinsProvider() > 0.0) {
                        "Confirm buy failsafe: order cost $totalCost exceeds spendable purse above Purse Floor Reserve ($effectiveBudget)"
                    } else {
                        "Confirm buy failsafe: order cost $totalCost exceeds maxOrderBudgetCoins ($effectiveBudget)"
                    }
                    return handleConfirmFailure("BUY", budgetMsg, now)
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
                val preMatchCount = lastManageOrdersActiveOrders.count {
                    matchesOrderSignature(it, "BUY", buySlug, targetQuantity, confirmPrice)
                }
                val recordedVol = if (confirmPrice > 0.0 && targetQuantity > 0) totalCost else 0.0
                orderTracker.recordOrderPlaced(
                    side = "BUY",
                    itemName = targetItemName,
                    expectedPrice = confirmPrice,
                    quantity = targetQuantity,
                    nowMs = now,
                    recordedVolumeCoins = recordedVol,
                    recordedVolumeUtcDate = utcDateString(now),
                )
                if (recordedVol > 0.0) {
                    onTradeVolumeRecorded(recordedVol)
                }
                orderJournal.recordPlaced("BUY", targetItemName, targetQuantity, confirmPrice, now)
                reserveBuyPurse(buySlug, totalCost, livePurse, now)
                activeOrdersCount++
                activeOrderItemIds.add(buySlug)
                activeBuyItemIds.add(buySlug)
                activeOrderCountsByItem[buySlug] = (activeOrderCountsByItem[buySlug] ?: 0) + 1
                activeBuyOrderCountsByItem[buySlug] = (activeBuyOrderCountsByItem[buySlug] ?: 0) + 1
                activeOrderCoinsByItem[buySlug] = (activeOrderCoinsByItem[buySlug] ?: 0.0) + totalCost
                activeBuyCoinsByItem[buySlug] = (activeBuyCoinsByItem[buySlug] ?: 0.0) + totalCost
                publishOpenOrderCoins()
                pendingSubmitVerification = PendingSubmitVerification(
                    side = "BUY",
                    itemName = targetItemName,
                    slug = buySlug,
                    quantity = targetQuantity,
                    unitPrice = confirmPrice,
                    recordedVolumeCoins = recordedVol,
                    addedOrderCoins = totalCost,
                    wasInOrderIds = wasInOrderIds,
                    wasInSideIds = wasInBuyIds,
                    previousTrackedOrder = prevTracked,
                    preMatchingCount = preMatchCount,
                    confirmClickedAtMs = now,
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
                    customSellPriceSubmitted = true
                    customSellPriceAttempts++
                    customSellPriceClicks = 0
                    customSellPriceFirstClickAtMs = 0L
                    customSellPriceLastClickAtMs = 0L
                    step = Step.SELL_CONFIRM
                    recordAction(now, cleanSign(formatPriceForSign(price), "Enter sell unit price"))
                }
                else -> recordAction(now, AutomationAction.CloseScreen)
            }
        }

        if (screen == null) {
            if (submitSent) {
                return handleSubmittedScreenClosed(now, "Submitted sell offer: $targetItemName")
            }
            if (step == Step.SELL_CONFIRM && customSellPriceSubmitted) {
                // Wait cleanly for server to open Confirm Sell Offer (or reject back to price screen)
                // instead of prematurely sending /bz during sign->container transition lag.
                return AutomationAction.None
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
                val observedName = screen.itemName?.trim().orEmpty()
                if (observedName.isNotEmpty()) {
                    val obsSlug = GuiBazaarMarketSource.normalizeItemId(observedName)
                    val targetSlug = GuiBazaarMarketSource.normalizeItemId(targetItemName)
                    if (obsSlug.isNotEmpty() && targetSlug.isNotEmpty() && obsSlug != targetSlug && !targetSlug.startsWith(obsSlug)) {
                        return screen.goBackSlot?.let { backSlot ->
                            recordAction(now, AutomationAction.ClickSlot(screen.containerId, backSlot, reason = "Back from wrong item '$observedName'"))
                        } ?: run {
                            openedBzCommandSent = false
                            recordAction(now, AutomationAction.CloseScreen)
                        }
                    }
                }
                if (screen.createSellOfferUnavailable && EssenceItems.isEssenceItem(targetItemName)) {
                    val targetSlug = GuiBazaarMarketSource.normalizeItemId(targetItemName)
                    pendingSellItems.removeAll { GuiBazaarMarketSource.normalizeItemId(it.itemName) == targetSlug }
                    // Suppress briefly so leftover Essence with an open sell offer never enters a tight reopen loop.
                    confirmSellSuppressedUntilMs[targetSlug] = now + MISSING_ORDER_SUPPRESS_SEC * 1_000L
                    // Rely strictly on the live Manage Orders activeSellItemIds scan (never stale tracker records)
                    // so partial sell claims cannot block clearing an empty Essence position.
                    if (targetSlug !in activeSellItemIds) {
                        orderJournal.clearUnderwater(targetItemName, now, "position_cleared")
                        onPositionCleared?.invoke(targetItemName)
                    }
                    return completeSubFlow("No $targetItemName available to sell", screen)
                }
                // Intentional per owner: Essence sell offers list all Essence of this type in the player's pouch
                // (players who wish to keep personal Essence can exclude it via the blacklist).
                if (targetCustomPrice != null && customSellPriceAttempts >= 1) {
                    val slug = GuiBazaarMarketSource.normalizeItemId(targetItemName)
                    confirmSellSuppressedUntilMs[slug] = now + MISSING_ORDER_SUPPRESS_SEC * 1_000L
                    customSellPriceSubmitted = false
                    customSellPriceAttempts = 0
                    targetCustomPrice = null
                    expectedReferencePrice = null
                    return completeSubFlow("Custom sell price rejected back to item detail for $targetItemName; holding", screen)
                }
                customSellPriceSubmitted = false
                step = Step.SELL_PICK_PRICE
                val button = if (activeSellPartialRightClick) 1 else 0
                val label = if (activeSellPartialRightClick) "Create Sell Offer (partial right-click)" else "Create Sell Offer"
                recordAction(now, AutomationAction.ClickSlot(screen.containerId, 16, button = button, reason = label))
            }
            BazaarScreenKind.MANAGE_ORDERS -> {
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
                if (targetCustomPrice != null && !customSellPriceSubmitted) {
                    val elapsedSinceFirst = if (customSellPriceFirstClickAtMs > 0L) now - customSellPriceFirstClickAtMs else 0L
                    if (customSellPriceClicks >= MAX_CUSTOM_PRICE_CLICKS && elapsedSinceFirst >= CUSTOM_PRICE_SIGN_TIMEOUT_MS) {
                        val slug = GuiBazaarMarketSource.normalizeItemId(targetItemName)
                        confirmSellSuppressedUntilMs[slug] = now + MISSING_ORDER_SUPPRESS_SEC * 1_000L
                        customSellPriceClicks = 0
                        customSellPriceFirstClickAtMs = 0L
                        customSellPriceLastClickAtMs = 0L
                        customSellPriceAttempts = 0
                        targetCustomPrice = null
                        expectedReferencePrice = null
                        completeSubFlow("Custom sell price sign failed to open for $targetItemName; holding", screen)
                    } else if (customSellPriceClicks > 0 && now - customSellPriceLastClickAtMs < CUSTOM_PRICE_RECLICK_INTERVAL_MS) {
                        // Wait ~1s for a slow server sign packet before re-clicking Custom Price.
                        lastProgressAtMs = now
                        AutomationAction.None
                    } else {
                        if (customSellPriceClicks == 0) {
                            customSellPriceFirstClickAtMs = now
                        }
                        customSellPriceClicks++
                        customSellPriceLastClickAtMs = now
                        step = Step.SELL_PRICE_SIGN
                        recordAction(now, AutomationAction.ClickSlot(screen.containerId, 16, reason = "Custom Price"))
                    }
                } else if (customSellPriceSubmitted && targetCustomPrice != null) {
                    // Server refused our custom price (e.g. >1.5x best offer) and reopened the price screen:
                    // hold the item briefly instead of dumping it into the bait via Best Offer -0.1.
                    val slug = GuiBazaarMarketSource.normalizeItemId(targetItemName)
                    confirmSellSuppressedUntilMs[slug] = now + MISSING_ORDER_SUPPRESS_SEC * 1_000L
                    customSellPriceSubmitted = false
                    targetCustomPrice = null
                    expectedReferencePrice = null
                    completeSubFlow("Custom sell price rejected for $targetItemName; holding instead of selling into bait", screen)
                } else {
                    step = Step.SELL_CONFIRM
                    recordAction(now, AutomationAction.ClickSlot(screen.containerId, 12, reason = "Best Offer -0.1"))
                }
            }
            BazaarScreenKind.CONFIRM_SELL_OFFER -> {
                if (confirmClicked) {
                    val pending = pendingSubmitVerification
                    if (pending != null && pending.confirmedBySetup) {
                        return completeVerifiedSubmit(pending, now, screen)
                    }
                    if (screen.hasCooldownWarning) {
                        consecutiveCooldownWarnings++
                        val delayMs = if (consecutiveCooldownWarnings >= 2) ONE_MINUTE_COOLDOWN_BACKOFF_MS else cooldownBackoffMs
                        backoffUntilMs = now + delayMs
                        lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
                        pending?.needsManageVerify = true
                        openedBzCommandSent = false
                        lastMessage = "Unclear confirm (cooldown); verifying in Manage Orders after backoff"
                        onDiagnosticLog("INFO", "$lastMessage (${delayMs / 1_000L}s)")
                        return AutomationAction.None
                    }
                    if (pending != null && !pending.confirmedBySetup && now - pending.confirmClickedAtMs >= CONFIRM_WAIT_TIMEOUT_MS) {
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
                    onDiagnosticLog("INFO", "$lastMessage (${delayMs / 1_000L}s)")
                    return AutomationAction.None
                }
                consecutiveCooldownWarnings = 0
                verifyConfirmPriceReason(screen)?.let { reason ->
                    return handleConfirmFailure("SELL", reason, now)
                }
                val confirmPrice = screen.confirmUnitPrice ?: targetCustomPrice ?: 0.0
                val sellQty = screen.confirmQuantity ?: targetQuantity.takeIf { it > 0 } ?: 1
                if (confirmPrice > 0.0 && !checkStopLoss(targetItemName, confirmPrice, now, quantity = sellQty)) {
                    submitSent = false
                    return completeSubFlow("Stop-loss held $targetItemName")
                }
                val sellSlug = GuiBazaarMarketSource.normalizeItemId(targetItemName)
                val escapedLossCoins = if (confirmPrice > 0.0 && isBelowStopLossFloor(targetItemName, confirmPrice)) {
                    (estimateStopLossEscapeLoss(targetItemName, confirmPrice, sellQty) ?: 0.0).also { loss ->
                        if (loss > 0.0) {
                            activeEscapeReservationsBySlug.getOrPut(sellSlug) { ArrayList() }.add(
                                EscapeReservation(
                                    remainingQuantity = sellQty,
                                    unitPrice = confirmPrice,
                                    remainingLossCoins = loss,
                                ),
                            )
                        }
                    }
                } else {
                    0.0
                }
                val prevTracked = orderTracker.tracked("SELL", targetItemName)
                val wasInOrderIds = sellSlug in activeOrderItemIds
                val wasInSellIds = sellSlug in activeSellItemIds
                val preMatchCount = lastManageOrdersActiveOrders.count {
                    matchesOrderSignature(it, "SELL", sellSlug, sellQty, confirmPrice)
                }
                val recordedVol = if (confirmPrice > 0.0) confirmPrice * sellQty.toDouble() else 0.0
                orderTracker.recordOrderPlaced(
                    side = "SELL",
                    itemName = targetItemName,
                    expectedPrice = confirmPrice,
                    quantity = sellQty,
                    nowMs = now,
                    recordedVolumeCoins = recordedVol,
                    recordedVolumeUtcDate = utcDateString(now),
                )
                if (recordedVol > 0.0) {
                    onTradeVolumeRecorded(recordedVol)
                }
                orderJournal.recordPlaced("SELL", targetItemName, sellQty, confirmPrice, now)
                activeOrdersCount++
                activeOrderItemIds.add(sellSlug)
                activeSellItemIds.add(sellSlug)
                activeOrderCountsByItem[sellSlug] = (activeOrderCountsByItem[sellSlug] ?: 0) + 1
                activeSellOrderCountsByItem[sellSlug] = (activeSellOrderCountsByItem[sellSlug] ?: 0) + 1
                adjustActiveSellUnits(sellSlug, sellQty.toLong())
                if (recordedVol > 0.0) {
                    activeOrderCoinsByItem[sellSlug] = (activeOrderCoinsByItem[sellSlug] ?: 0.0) + recordedVol
                    activeSellCoinsByItem[sellSlug] = (activeSellCoinsByItem[sellSlug] ?: 0.0) + recordedVol
                }
                publishOpenOrderCoins()
                pendingSubmitVerification = PendingSubmitVerification(
                    side = "SELL",
                    itemName = targetItemName,
                    slug = sellSlug,
                    quantity = sellQty,
                    unitPrice = confirmPrice,
                    recordedVolumeCoins = recordedVol,
                    addedOrderCoins = recordedVol,
                    wasInOrderIds = wasInOrderIds,
                    wasInSideIds = wasInSellIds,
                    previousTrackedOrder = prevTracked,
                    preMatchingCount = preMatchCount,
                    confirmClickedAtMs = now,
                    escapeLossCoins = escapedLossCoins,
                )
                submitSent = true
                confirmClicked = true
                step = Step.AWAIT_SUBMIT
                recordAction(now, AutomationAction.ClickSlot(screen.containerId, 13, reason = "Confirm Sell Offer"))
            }
            else -> AutomationAction.None
        }
    }

    private fun isCancelInFlightHoldActive(cancel: PendingCancelConfirmation, now: Long): Boolean {
        if (cancel.blockedByGoodsToClaim) return false
        if (now - cancel.clickedAtMs >= CANCEL_CHAT_WAIT_TIMEOUT_MS) return false
        if (cancel.alreadyCancelledSeen) {
            return cancel.alreadyCancelledAtMs > 0L && now - cancel.alreadyCancelledAtMs < ALREADY_CANCELLED_WAIT_TIMEOUT_MS
        }
        return cancel.sawCancellingProgress
    }

    private fun countMatchingCancelOrders(orders: List<ActiveOrderEntry>, target: ActiveOrderEntry): Int {
        val slug = GuiBazaarMarketSource.normalizeItemId(target.itemName)
        val qty = target.orderAmount ?: 0
        val price = target.pricePerUnit
        return if (price != null && price.isFinite() && price > 0.0) {
            orders.count { matchesOrderSignature(it, target.side, slug, qty, price) }
        } else {
            orders.count {
                it.side.equals(target.side, ignoreCase = true) &&
                    GuiBazaarMarketSource.normalizeItemId(it.itemName) == slug &&
                    (qty <= 0 || it.orderAmount == qty)
            }
        }
    }

    private fun tickManageOrders(now: Long, screen: ClassifiedBazaarScreen?): AutomationAction {
        if (screen == null) {
            // While Hypixel acknowledged `[Bazaar] Cancelling order...` (or `AlreadyCancelled`),
            // hold briefly on screen==null so slow 3-5s cancel settlements never spam `/bz` mid-cancel.
            pendingCancelConfirmation?.let { cancel ->
                if (isCancelInFlightHoldActive(cancel, now)) {
                    lastProgressAtMs = maxOf(lastProgressAtMs, now)
                    return AutomationAction.None
                }
                if ((cancel.sawCancellingProgress || cancel.alreadyCancelledSeen) && !cancel.blockedByGoodsToClaim) {
                    cancel.sawCancellingProgress = false
                    cancel.alreadyCancelledSeen = false
                    cancel.alreadyCancelledAtMs = 0L
                    cancel.verifyOnceOnManageOrders = true
                    onDiagnosticLog(
                        "WARN",
                        "Slow cancel wait timed out on screen=NONE for ${cancel.order.side} ${cancel.order.itemName}; reopening Manage Orders to verify",
                    )
                }
            }
            // If an open Manage Orders screen closed unexpectedly (e.g. after a lagging claim error),
            // debounce by SCREEN_CLOSE_REOPEN_DEBOUNCE_MS so normal container swaps never re-send /bz,
            // then cleanly re-open /bz instead of hanging until stuck timeout.
            if (shouldReopenClosedScreen(now)) {
                openedBzCommandSent = false
            }
            if (!openedBzCommandSent) {
                openedBzCommandSent = true
                bzCommandSentAtMs = now
                bzRetryCount = 0
                return recordAction(now, sendCleanCommand("bz"), advanceProgress = navReopenCycles < MAX_NAV_REOPEN_CYCLES)
            }
            if (bzCommandSentAtMs > 0L && now - bzCommandSentAtMs >= BZ_RETRY_INTERVAL_MS && bzRetryCount < MAX_BZ_RETRIES) {
                bzRetryCount++
                bzCommandSentAtMs = now
                return recordAction(now, sendCleanCommand("bz"), advanceProgress = false)
            }
            return AutomationAction.None
        }

        return when (screen.kind) {
            BazaarScreenKind.MAIN_CATEGORY -> {
                val slot = screen.manageOrdersSlot ?: return AutomationAction.None
                step = Step.INSPECT_MANAGE
                clickNavigationSlotWithBackoff(now, screen, slot, "Open Manage Orders")
            }
            BazaarScreenKind.ITEM_DETAIL -> {
                val slot = screen.manageOrdersSlot ?: return AutomationAction.None
                step = Step.INSPECT_MANAGE
                clickNavigationSlotWithBackoff(now, screen, slot, "Open Manage Orders")
            }
            BazaarScreenKind.ORDER_OPTIONS -> {
                val order = pendingCancelOrder ?: pendingCancelConfirmation?.takeIf { it.blockedByGoodsToClaim }?.order
                if (order == null) {
                    pendingCancelConfirmation?.let { cancel ->
                        if (isCancelInFlightHoldActive(cancel, now)) {
                            lastProgressAtMs = maxOf(lastProgressAtMs, now)
                            return AutomationAction.None
                        }
                        if ((cancel.sawCancellingProgress || cancel.alreadyCancelledSeen) && !cancel.blockedByGoodsToClaim) {
                            cancel.sawCancellingProgress = false
                            cancel.alreadyCancelledSeen = false
                            cancel.alreadyCancelledAtMs = 0L
                            cancel.verifyOnceOnManageOrders = true
                            onDiagnosticLog(
                                "WARN",
                                "Slow cancel wait timed out on ORDER_OPTIONS for ${cancel.order.side} ${cancel.order.itemName}; returning to Manage Orders to verify",
                            )
                        }
                    }
                    return screen.goBackSlot?.let {
                        recordAction(now, AutomationAction.ClickSlot(screen.containerId, it, reason = "Back to Manage Orders"))
                    } ?: AutomationAction.None
                }
                // Partial-fill / goods-to-claim safety: always Collect/Claim before Cancel Order.
                // Clear pendingCancelConfirmation when claiming so an order that fully filled during cancel
                // is never misrecorded as CANCELLED once it disappears after the claim.
                if (screen.orderOptionCollectSlot != null) {
                    pendingCancelConfirmation = null
                    awaitingClaimCheck = AwaitingClaimCheck(
                        label = "collect ${order.side} ${order.itemName}",
                        side = order.side.uppercase(Locale.ROOT),
                        itemSlug = GuiBazaarMarketSource.normalizeItemId(order.itemName),
                        clickedAtMs = now,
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
                if (pendingCancelConfirmation?.blockedByGoodsToClaim == true) {
                    step = Step.INSPECT_MANAGE
                    return screen.goBackSlot?.let {
                        recordAction(now, AutomationAction.ClickSlot(screen.containerId, it, reason = "Back to Manage Orders to claim goods before cancel"))
                    } ?: AutomationAction.CloseScreen
                }
                if (screen.orderOptionCancelSlot != null) {
                    val decision = pendingCancelDecision
                    val trackedForCancel = orderTracker.tracked(order.side, order.itemName)
                    val preMatchCount = countMatchingCancelOrders(lastManageOrdersActiveOrders, order).coerceAtLeast(1)
                    pendingCancelOrder = null
                    pendingCancelDecision = null
                    pendingCancelConfirmation = PendingCancelConfirmation(
                        order = order,
                        decision = decision,
                        clickedAtMs = now,
                        preMatchingCount = preMatchCount,
                        trackedVolumeCoins = trackedForCancel?.recordedVolumeCoins ?: 0.0,
                        trackedVolumeUtcDate = trackedForCancel?.recordedVolumeUtcDate.orEmpty(),
                        trackedExpectedPrice = trackedForCancel?.expectedPrice ?: (order.pricePerUnit ?: 0.0),
                    )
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
                // Wait for the server to close/replace the stale containerId after clicking Go Back to refresh.
                if (staleManageOrdersContainerId != null) {
                    if (screen.containerId == staleManageOrdersContainerId) {
                        if (now - staleManageOrdersRefreshAtMs < CONFIRM_WAIT_TIMEOUT_MS) {
                            lastProgressAtMs = now
                            return AutomationAction.None
                        }
                        staleManageOrdersContainerId = null
                        staleManageOrdersRefreshAtMs = 0L
                        needsManageOrdersReopen = true
                    } else {
                        staleManageOrdersContainerId = null
                        staleManageOrdersRefreshAtMs = 0L
                        forceManageOrdersRefresh = false
                    }
                }
                // Hold while Hypixel explicitly acknowledged an in-flight cancel (`Cancelling order...` or
                // `Apparently, this order is already cancelled!`) and the cancelled order is still visible
                // on a stale Manage Orders screen, preventing premature double-cancel clicks.
                pendingCancelConfirmation?.let { cancel ->
                    val matchingCount = countMatchingCancelOrders(screen.activeOrders, cancel.order)
                    if (matchingCount >= cancel.preMatchingCount) {
                        if (isCancelInFlightHoldActive(cancel, now)) {
                            lastProgressAtMs = maxOf(lastProgressAtMs, now)
                            return AutomationAction.None
                        }
                        if ((cancel.sawCancellingProgress || cancel.alreadyCancelledSeen || now - cancel.clickedAtMs >= CANCEL_CHAT_WAIT_TIMEOUT_MS) &&
                            !cancel.blockedByGoodsToClaim &&
                            !cancel.verifyOnceOnManageOrders
                        ) {
                            cancel.sawCancellingProgress = false
                            cancel.alreadyCancelledSeen = false
                            cancel.alreadyCancelledAtMs = 0L
                            cancel.verifyOnceOnManageOrders = true
                            needsManageOrdersReopen = true
                            forceManageOrdersRefresh = true
                            onDiagnosticLog(
                                "WARN",
                                "Cancel confirmation timed out on MANAGE_ORDERS for ${cancel.order.side} ${cancel.order.itemName}; refreshing Manage Orders",
                            )
                        }
                    }
                }
                // Stale open Manage Orders screen does not live-update when an order fills or after idle waits:
                // if no filled order is visible yet, bounce Go Back -> Manage Orders (or reopen) for a fresh snapshot.
                if (needsManageOrdersReopen) {
                    needsManageOrdersReopen = false
                    val mustRefresh = forceManageOrdersRefresh
                    if (mustRefresh || (screen.activeOrders.none { it.isFilled } && (screen.activeOrders.isNotEmpty() || urgentFillPending))) {
                        val back = screen.goBackSlot
                        step = Step.OPEN_MANAGE
                        staleManageOrdersContainerId = screen.containerId
                        staleManageOrdersRefreshAtMs = now
                        return if (back != null) {
                            recordAction(now, AutomationAction.ClickSlot(screen.containerId, back, reason = "Refresh Manage Orders (Go Back)"))
                        } else {
                            openedBzCommandSent = false
                            recordAction(now, AutomationAction.CloseScreen)
                        }
                    }
                }
                val (_, hiddenTrackedOrders) = reconcileManageOrdersOrders(screen, now, updateFullState = true)
                val liveTrackerKeys = screen.activeOrders.mapTo(HashSet()) {
                    BazaarOrderTracker.keyFor(it.side, it.itemName)
                }
                val overflowSkipKeys = overflowProtectedKeys(screen, hiddenTrackedOrders)
                orderTracker.pruneMissingOrders(
                    liveKeys = liveTrackerKeys,
                    nowMs = now,
                    containerId = screen.containerId,
                    skipKeys = overflowSkipKeys,
                )

                // Proactively clear persisted underwater timers when live SELL prices recover above the
                // stop-loss floor, even if the resting SELL order has not triggered an outbid/stale cancel.
                if (!marketDataStaleProvider()) {
                    for (entry in screen.activeOrders) {
                        if (!entry.side.equals("SELL", ignoreCase = true)) continue
                        if (orderJournal.underwaterSinceMs(entry.itemName) == null) continue
                        val topSell = marketTopPriceProvider("SELL", entry.itemName)
                            ?.takeIf { it.isFinite() && it > 0.0 }
                            ?: continue
                        val projected = (topSell - 0.1).coerceAtLeast(0.1)
                        if (!isBelowStopLossFloor(entry.itemName, projected)) {
                            orderJournal.clearUnderwater(entry.itemName, now, "price_recovered")
                            stopLossHeldUntilMs.remove(GuiBazaarMarketSource.normalizeItemId(entry.itemName))
                        }
                    }
                }

                // Warn if a prior claim click finished without any [Bazaar] Claimed chat message (record nothing).
                checkAwaitingClaimChat(screen, now)

                // If a cancel was NOT blocked by goods-to-claim and the order disappeared from Manage Orders, finalize it.
                // If marked for one-shot verification (after ServerTooLaggy recovery or slow-cancel timeout refresh)
                // and the order is still present on this fresh Manage Orders screen, discard the stale confirmation
                // so a future fill or manual cancel is never misattributed to it.
                pendingCancelConfirmation?.let { cancel ->
                    val slug = GuiBazaarMarketSource.normalizeItemId(cancel.order.itemName)
                    val matchingCount = countMatchingCancelOrders(screen.activeOrders, cancel.order)
                    if (matchingCount < cancel.preMatchingCount) {
                        pendingCancelConfirmation = null
                        if (!cancel.volumeReverted && cancel.trackedVolumeCoins > 0.0) {
                            recentCancelledVolumes.removeAll { now - it.finalizedAtMs > 15_000L }
                            recentCancelledVolumes.add(
                                RecentCancelledVolume(
                                    side = cancel.order.side.uppercase(Locale.ROOT),
                                    slug = slug,
                                    unitPrice = cancel.order.pricePerUnit?.takeIf { it > 0.0 } ?: cancel.trackedExpectedPrice,
                                    recordedVolumeCoins = cancel.trackedVolumeCoins,
                                    recordedVolumeUtcDate = cancel.trackedVolumeUtcDate,
                                    finalizedAtMs = now,
                                ),
                            )
                        }
                        if (!cancel.blockedByGoodsToClaim) {
                            if (cancel.order.side.equals("SELL", ignoreCase = true)) {
                                val remainingQty = ((cancel.order.orderAmount ?: 0) - (cancel.order.filledAmount ?: 0)).coerceAtLeast(0)
                                recentScreenFinalizedCancels.removeAll { now - it.finalizedAtMs > 15_000L }
                                recentScreenFinalizedCancels.add(
                                    RecentScreenFinalizedCancel(
                                        side = "SELL",
                                        slug = slug,
                                        quantity = remainingQty,
                                        finalizedAtMs = now,
                                    ),
                                )
                            }
                            finalizeCancel(cancel.order, cancel.decision, now)
                        }
                    } else if (cancel.verifyOnceOnManageOrders && !cancel.blockedByGoodsToClaim) {
                        pendingCancelConfirmation = null
                    }
                }

                // Prune missing journal entries AFTER pendingCancelConfirmation finalizes, skipping any
                // orders with an in-flight cancel or claim so screen-before-chat never double-logs cancels
                // or wipes partial BUY claimedQuantity.
                val journalSkipKeys = HashSet<String>()
                pendingCancelConfirmation?.let {
                    journalSkipKeys.add(BazaarOrderTracker.keyFor(it.order.side, it.order.itemName))
                }
                awaitingClaimCheck?.let { aw ->
                    if (!aw.itemSlug.isNullOrEmpty()) {
                        journalSkipKeys.add("${aw.side.uppercase(Locale.ROOT)}:${aw.itemSlug.uppercase(Locale.ROOT)}")
                    }
                }
                journalSkipKeys.addAll(overflowSkipKeys)
                orderJournal.pruneMissingOrders(
                    liveKeys = liveTrackerKeys,
                    nowMs = now,
                    containerId = screen.containerId,
                    skipKeys = journalSkipKeys,
                )

                // Wait briefly after a SellCancelled chat if the refunded physical item's inventory packet hasn't landed yet,
                // preventing both AUTO_FLIP double-cancels and SELL_THEM_OFF premature completion.
                val recentCancelItem = recentSellCancelItemName
                if (recentCancelItem != null) {
                    if (inventoryHasItem(recentCancelItem) || now - recentSellCancelAtMs >= 650L) {
                        recentSellCancelItemName = null
                        recentSellCancelAtMs = 0L
                    } else {
                        lastProgressAtMs = now
                        return AutomationAction.None
                    }
                }

                // Claim goods first (partial fill or order that filled during cancel), then cancel whatever is left.
                val partialPending = pendingPartialClaimAndCancel
                if (partialPending != null) {
                    val partialSlug = GuiBazaarMarketSource.normalizeItemId(partialPending.itemName)
                    val matching = screen.activeOrders.firstOrNull {
                        it.side.equals(partialPending.side, ignoreCase = true) &&
                            GuiBazaarMarketSource.normalizeItemId(it.itemName) == partialSlug
                    }
                    val goodsBlocked = pendingCancelConfirmation?.blockedByGoodsToClaim == true
                    if (matching == null) {
                        pendingPartialClaimAndCancel = null
                        pendingCancelConfirmation = null
                        pendingCancelDecision = null
                    } else if (goodsBlocked) {
                        // Clear pendingCancelConfirmation on claim click: if the order fully filled and disappears
                        // after the claim, it must NOT be falsely finalized as CANCELLED. If a remainder stays,
                        // pendingPartialClaimAndCancel + pendingCancelDecision will reopen Order options cleanly.
                        pendingCancelConfirmation = null
                        pendingPartialClaimAtMs = now
                        lastClaimAttemptKey = BazaarOrderTracker.keyFor(matching.side, matching.itemName)
                        awaitingClaimCheck = AwaitingClaimCheck(
                            label = "claim goods before cancel (${matching.side} ${matching.itemName})",
                            side = matching.side.uppercase(Locale.ROOT),
                            itemSlug = partialSlug,
                            clickedAtMs = now,
                        )
                        return recordOrderTxnAction(
                            now,
                            AutomationAction.ClickSlot(
                                containerId = screen.containerId,
                                slotIndex = matching.slotIndex,
                                button = 0,
                                reason = "Claim goods before cancelling ${matching.side} ${matching.itemName}",
                            ),
                        )
                    } else if (!matching.hasClaimable && !matching.isFilled) {
                        pendingPartialClaimAndCancel = null
                        pendingCancelConfirmation = null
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
                        pendingCancelConfirmation = null
                    } else {
                        lastProgressAtMs = now
                        return AutomationAction.None
                    }
                }

                // Hold while Hypixel explicitly acknowledged an in-flight claim (`Claiming order(s)...`)
                // so slow 3-5s claim settlements never trigger a premature second click.
                val inFlightClaim = awaitingClaimCheck
                if (inFlightClaim != null &&
                    inFlightClaim.sawClaimingProgress &&
                    !inFlightClaim.receivedClaimChat &&
                    now - inFlightClaim.clickedAtMs < CLAIM_CHAT_WARN_TIMEOUT_MS
                ) {
                    lastProgressAtMs = maxOf(lastProgressAtMs, now)
                    return AutomationAction.None
                }

                // Multi-claim-to-sell pipelining: while already on Manage Orders, claim ALL ready filled
                // orders (always for SELL/Essence; for physical BUY orders when inventory headroom allows)
                // before exiting to list queued SELL offers back-to-back.
                claimSkipUntilMs.entries.removeAll { it.value <= now }
                val hasPendingSellReady = (mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) &&
                    hasActionableInventorySell(now)
                val freeSlotsNow = freeInventorySlotsProvider()
                val minSlotsForBuyClaim = if (hasPendingSellReady) 2 else 1
                val claimableFilled = screen.activeOrders.firstOrNull { order ->
                    val orderKey = BazaarOrderTracker.keyFor(order.side, order.itemName)
                    val skipped = (claimSkipUntilMs[orderKey] ?: 0L) > now
                    order.isFilled && !skipped && (
                        order.side.equals("SELL", ignoreCase = true) ||
                            EssenceItems.isEssenceItem(order.itemName) ||
                            freeSlotsNow >= minSlotsForBuyClaim
                        )
                }
                if (claimableFilled != null) {
                    val claimKey = BazaarOrderTracker.keyFor(claimableFilled.side, claimableFilled.itemName)
                    if (claimKey == lastClaimAttemptKey && consecutiveClaimAttempts >= MAX_CONSECUTIVE_CLAIM_ATTEMPTS) {
                        // A stuck claim must not starve queued sells forever: skip briefly and move on!
                        claimSkipUntilMs[claimKey] = now + STUCK_CLAIM_SKIP_MS
                        consecutiveClaimAttempts = 0
                        lastClaimAttemptKey = ""
                        onNotification("WARN", "Skipped stuck claim for ${claimableFilled.side} ${claimableFilled.itemName} after $MAX_CONSECUTIVE_CLAIM_ATTEMPTS attempts")
                    } else {
                        if (claimKey == lastClaimAttemptKey) {
                            consecutiveClaimAttempts++
                        } else {
                            lastClaimAttemptKey = claimKey
                            consecutiveClaimAttempts = 1
                        }
                        if (awaitingClaimCheck == null || awaitingClaimCheck?.itemSlug != GuiBazaarMarketSource.normalizeItemId(claimableFilled.itemName)) {
                            awaitingClaimCheck = AwaitingClaimCheck(
                                label = "claim filled ${claimableFilled.side} ${claimableFilled.itemName}",
                                side = claimableFilled.side.uppercase(Locale.ROOT),
                                itemSlug = GuiBazaarMarketSource.normalizeItemId(claimableFilled.itemName),
                                clickedAtMs = now,
                            )
                        }
                        return recordOrderTxnAction(
                            now,
                            AutomationAction.ClickSlot(
                                containerId = screen.containerId,
                                slotIndex = claimableFilled.slotIndex,
                                button = 0,
                                shift = false,
                                reason = "Claim filled ${claimableFilled.side} ${claimableFilled.itemName}",
                            ),
                        )
                    }
                }

                // Inventory-first priority: once ready filled orders are claimed (or inventory is tight),
                // sell all queued/held items back-to-back before new BUY orders or relists.
                if (hasPendingSellReady) {
                    if (screen.activeOrders.none { it.isFilled }) {
                        urgentFillPending = false
                        if (!screen.claimAllCoinsHasCoins) needsManageOrdersSweep = false
                    }
                    return completeSubFlow("Inventory-first sell ready", screen)
                }

                // If filled BUY orders remain unclaimable because inventory is full (0 free slots and nothing
                // sellable in inventory), NEVER let SELL_THEM_OFF finish early or AUTO_FLIP stall silently.
                val blockedFilledBuy = screen.activeOrders.firstOrNull {
                    it.isFilled && it.side.equals("BUY", ignoreCase = true) && !EssenceItems.isEssenceItem(it.itemName)
                }
                if (freeSlotsNow > 0) {
                    inventoryFullAlertSent = false
                }
                if (blockedFilledBuy != null && freeSlotsNow <= 0) {
                    urgentFillPending = true
                    backoffUntilMs = now + cooldownBackoffMs
                    lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
                    val msg = "Inventory full: cannot claim filled BUY ${blockedFilledBuy.itemName}"
                    lastMessage = msg
                    if (!inventoryFullAlertSent) {
                        inventoryFullAlertSent = true
                        onNotification("ALERT", msg)
                    }
                    return AutomationAction.None
                }

                // Immediate outbid BUY relist ("Go to item after cancel") once no filled orders remain.
                if (mode == AutomationMode.AUTO_FLIP && relistAfterCancel != null) {
                    if (screen.activeOrders.none { it.isFilled }) {
                        urgentFillPending = false
                        if (!screen.claimAllCoinsHasCoins) needsManageOrdersSweep = false
                    }
                    return completeSubFlow("Relisting cancelled outbid buy order", screen)
                }

                if (screen.claimAllCoinsHasCoins && screen.claimAllCoinsSlot != null) {
                    awaitingClaimCheck = AwaitingClaimCheck(
                        label = "Claim All Coins",
                        side = "SELL",
                        itemSlug = null,
                        clickedAtMs = now,
                    )
                    return recordOrderTxnAction(
                        now,
                        AutomationAction.ClickSlot(screen.containerId, screen.claimAllCoinsSlot, reason = "Claim All Coins"),
                    )
                }

                if (mode == AutomationMode.SELL_THEM_OFF) {
                    val openBuy = screen.activeOrders.firstOrNull { entry ->
                        !entry.isFilled &&
                            entry.side.equals("BUY", ignoreCase = true) &&
                            (!entry.hasClaimable || (claimSkipUntilMs[BazaarOrderTracker.keyFor(entry.side, entry.itemName)] ?: 0L) <= now)
                    }
                    if (openBuy != null) {
                        if (openBuy.hasClaimable) {
                            val claimKey = BazaarOrderTracker.keyFor(openBuy.side, openBuy.itemName)
                            lastClaimAttemptKey = claimKey
                            awaitingClaimCheck = AwaitingClaimCheck(
                                label = "sell-off partial claim BUY ${openBuy.itemName}",
                                side = "BUY",
                                itemSlug = GuiBazaarMarketSource.normalizeItemId(openBuy.itemName),
                                clickedAtMs = now,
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
                                reason = "Finish selling: cancel open BUY ${openBuy.itemName}",
                            ),
                        )
                    }
                    // No open BUY orders remain: if we already have actionable held inventory items to list,
                    // list them immediately; otherwise fall through to the SELL outbid/stale relist loop
                    // so open SELL offers keep getting relisted & claimed until all coins are back in purse!
                    if (hasActionableInventorySell(now)) {
                        needsManageOrdersSweep = false
                        urgentFillPending = false
                        return completeSubFlow("Finish selling: listing held items", screen)
                    }
                }

                // Early Partial BUY Fill Harvesting (opt-in): claim a stalled partially-filled BUY at most
                // once per order (enforced via persisted OrderJournal claimedQuantity == 0 so failed clicks
                // retry after a short backoff and stop/restart never resets the per-order harvest cap).
                if (mode == AutomationMode.AUTO_FLIP && earlyPartialBuyHarvestEnabledProvider()) {
                    harvestAttemptCooldownUntilMs.entries.removeAll { it.value <= now }
                    val tierMaxSlots = taxTierProvider().maxBazaarOrderSlots
                    val hasSpareOrderSlots = activeOrdersCount + 2 <= tierMaxSlots
                    val minHarvestCoins = partialHarvestMinCoinsProvider().coerceAtLeast(100_000.0)
                    if (hasSpareOrderSlots) {
                        val harvestCandidate = screen.activeOrders.firstOrNull { entry ->
                            if (entry.isFilled || !entry.hasClaimable || !entry.side.equals("BUY", ignoreCase = true)) {
                                return@firstOrNull false
                            }
                            if (isItemBlacklistedProvider(entry.itemName)) return@firstOrNull false
                            val slug = GuiBazaarMarketSource.normalizeItemId(entry.itemName)
                            if (slug in activeSellItemIds) return@firstOrNull false
                            val orderKey = BazaarOrderTracker.keyFor(entry.side, entry.itemName)
                            if ((claimSkipUntilMs[orderKey] ?: 0L) > now) return@firstOrNull false
                            if (!EssenceItems.isEssenceItem(entry.itemName) && freeSlotsNow < 3) return@firstOrNull false
                            val prog = orderJournal.activeOrderProgress("BUY", entry.itemName) ?: return@firstOrNull false
                            if (prog.claimedQuantity > 0) return@firstOrNull false
                            if ((harvestAttemptCooldownUntilMs[prog.orderId] ?: 0L) > now) return@firstOrNull false
                            if (now - prog.lastProgressAtMs < PARTIAL_HARVEST_IDLE_MS) return@firstOrNull false
                            val unclaimedUnits = ((entry.filledAmount ?: 0) - prog.claimedQuantity).coerceAtLeast(0)
                            val unitPrice = entry.pricePerUnit?.takeIf { it.isFinite() && it > 0.0 } ?: prog.unitPrice
                            val unclaimedCoins = unclaimedUnits.toDouble() * unitPrice
                            unclaimedUnits > 0 && unclaimedCoins >= minHarvestCoins
                        }
                        if (harvestCandidate != null) {
                            val prog = orderJournal.activeOrderProgress("BUY", harvestCandidate.itemName)
                            if (prog != null) {
                                harvestAttemptCooldownUntilMs[prog.orderId] = now + PARTIAL_HARVEST_RETRY_COOLDOWN_MS
                            }
                            lastClaimAttemptKey = BazaarOrderTracker.keyFor(harvestCandidate.side, harvestCandidate.itemName)
                            awaitingClaimCheck = AwaitingClaimCheck(
                                label = "early partial harvest BUY ${harvestCandidate.itemName}",
                                side = "BUY",
                                itemSlug = GuiBazaarMarketSource.normalizeItemId(harvestCandidate.itemName),
                                clickedAtMs = now,
                            )
                            return recordOrderTxnAction(
                                now,
                                AutomationAction.ClickSlot(
                                    containerId = screen.containerId,
                                    slotIndex = harvestCandidate.slotIndex,
                                    button = 0,
                                    reason = "Early harvest partial BUY ${harvestCandidate.itemName}",
                                ),
                            )
                        }
                    }
                }

                // Check volume-aware outbid relist (default 45s) and stale orders (default >= 300s).
                val staleData = marketDataStaleProvider()
                for (entry in screen.activeOrders) {
                    // In SELL_THEM_OFF (Finish Selling), open BUYs were already handled above; only manage SELL offers here.
                    if (mode == AutomationMode.SELL_THEM_OFF && !entry.side.equals("SELL", ignoreCase = true)) continue
                    // Never cancel an active SELL offer for a blacklisted/excluded item (e.g. Exclude Essence),
                    // since canSellItem would refuse to relist it and strand the items unsold.
                    if (entry.side.equals("SELL", ignoreCase = true) && isItemBlacklistedProvider(entry.itemName)) continue
                    if (orderTracker.isCancelSuppressed(entry.side, entry.itemName, now)) continue
                    val topPrice = if (staleData) null else marketTopPriceProvider(entry.side, entry.itemName)
                    val freshQuote = if (staleData) null else marketQuoteProvider(entry.itemName)
                    val outbidStatus = if (freshQuote != null) {
                        val evalOrder = TrackedOrder(
                            key = BazaarOrderTracker.keyFor(entry.side, entry.itemName),
                            side = entry.side.uppercase(Locale.ROOT),
                            itemName = entry.itemName,
                            expectedPrice = entry.pricePerUnit ?: orderTracker.tracked(entry.side, entry.itemName)?.expectedPrice ?: 0.0,
                            quantity = entry.orderAmount ?: 1,
                            placedAtEpochMs = now,
                        )
                        OrderOutbidDetector.evaluate(evalOrder, freshQuote)
                    } else {
                        null
                    }
                    val sideHourlyVol = if (entry.side.equals("BUY", ignoreCase = true)) {
                        freshQuote?.buyVolumePerHour
                    } else {
                        freshQuote?.sellVolumePerHour
                    }
                    val hasTiedSellWall = if (
                        entry.side.equals("SELL", ignoreCase = true) &&
                        freshQuote != null &&
                        entry.pricePerUnit != null &&
                        entry.pricePerUnit > 0.0
                    ) {
                        val remainingUnits = ((entry.orderAmount ?: 0) - (entry.filledAmount ?: 0)).coerceAtLeast(0).toLong()
                        freshQuote.sellOfferLevels.any { lvl ->
                            abs(lvl.pricePerUnit - entry.pricePerUnit) <= 0.05 &&
                                (lvl.orders > 1 || (remainingUnits > 0L && lvl.amount > remainingUnits))
                        }
                    } else {
                        false
                    }
                    val effectiveMarketTopForGuard = if (freshQuote != null) {
                        if (entry.side.equals("BUY", ignoreCase = true)) freshQuote.buyOrderPrice else freshQuote.sellOfferPrice
                    } else {
                        topPrice
                    }
                    val decision = orderTracker.shouldCancel(
                        entry = entry,
                        marketTopPrice = if (freshQuote != null && outbidStatus == null && entry.side.equals("SELL", ignoreCase = true)) {
                            effectiveMarketTopForGuard
                        } else if (freshQuote != null) {
                            null
                        } else {
                            topPrice
                        },
                        nowMs = now,
                        minOrderAgeBeforeCancelSec = minOrderAgeBeforeCancelSecProvider(),
                        outbidRelistCooldownSec = outbidRelistCooldownSecProvider(),
                        orderCancelMinutesPerMillion = orderCancelMinutesPerMillionProvider(),
                        outbidStatus = outbidStatus,
                        sideHourlyVolume = sideHourlyVol,
                        secondSellOfferPrice = freshQuote?.secondSellOfferPrice,
                        secondBuyOrderPrice = freshQuote?.secondBuyOrderPrice,
                        staleCancelMinutes = flipStyleProvider().staleCancelMinutes,
                        hasFreshQuote = !staleData && freshQuote != null,
                        quoteTimestampMs = freshQuote?.capturedAtEpochMs ?: 0L,
                        hasTiedSellWall = hasTiedSellWall,
                    )
                    if (decision != null) {
                        // When a fresher GUI overlay invalidated API level-2 depth on this side, defer SELL
                        // cancels (OUTBID & STALE) and BUY OUTBID cancels until the next API poll restores
                        // thin-bait depth checks (~15s).
                        if (freshQuote != null) {
                            val depthInvalidated = if (entry.side.equals("SELL", ignoreCase = true)) {
                                freshQuote.sellDepthInvalidatedByGui
                            } else {
                                decision == CancelDecision.OUTBID && freshQuote.buyDepthInvalidatedByGui
                            }
                            if (depthInvalidated) {
                                continue
                            }
                        }
                        // Free-slot guard before cancelling a physical SELL offer: cancelling a SELL refunds items
                        // to inventory, so never cancel if free slots cannot hold the unsold stacks (prevents /pickupstash overflow).
                        if (entry.side.equals("SELL", ignoreCase = true) && !EssenceItems.isEssenceItem(entry.itemName)) {
                            val unsoldQty = ((entry.orderAmount ?: 1) - (entry.filledAmount ?: 0)).coerceAtLeast(1)
                            val reqSlots = ItemStackLimits.requiredSlotsForQuantity(unsoldQty, entry.itemName)
                            if (reqSlots > 0 && freeSlotsNow < reqSlots) {
                                val skipSlug = GuiBazaarMarketSource.normalizeItemId(entry.itemName)
                                val lastLog = sellCancelSlotSkipLoggedAtMs[skipSlug] ?: 0L
                                if (now - lastLog >= 60_000L) {
                                    sellCancelSlotSkipLoggedAtMs[skipSlug] = now
                                    val projectedSell = (outbidStatus?.bestCompetitorPrice ?: topPrice)
                                        ?.takeIf { it.isFinite() && it > 0.0 }
                                        ?.let { (it - 0.1).coerceAtLeast(0.1) }
                                    val msg = "Skipped $decision cancel for SELL ${entry.itemName} (${unsoldQty}x needs $reqSlots free slots, only $freeSlotsNow free)"
                                    onDiagnosticLog("WARN", msg)
                                    val lastNotify = sellCancelSlotWarnNotifiedAtMs[skipSlug] ?: 0L
                                    if (projectedSell != null && isBelowStopLossFloor(entry.itemName, projectedSell)) {
                                        sellCancelSlotWarnNotifiedAtMs[skipSlug] = now
                                        onNotification("WARN", "$msg (underwater/stop-loss blocked by inventory)")
                                    } else if (now - lastNotify >= 300_000L) {
                                        sellCancelSlotWarnNotifiedAtMs[skipSlug] = now
                                        onNotification("WARN", "$msg — free inventory space so this SELL offer can relist")
                                    }
                                }
                                continue
                            }
                        }
                        // SELL cancel stop-loss guard (covers BOTH OUTBID and STALE):
                        // 1) Never cancel a resting SELL for STALE when market data is stale/unavailable.
                        // 2) Never pull a resting SELL if relisting at current market price would breach stop-loss!
                        if (entry.side.equals("SELL", ignoreCase = true)) {
                            val projectedSell = (outbidStatus?.bestCompetitorPrice ?: topPrice)
                                ?.takeIf { it.isFinite() && it > 0.0 }
                                ?.let { (it - 0.1).coerceAtLeast(0.1) }
                            if (decision == CancelDecision.STALE && projectedSell == null) {
                                continue
                            }
                            val bypassStopLoss = mode == AutomationMode.SELL_THEM_OFF && sellOffIgnoreStopLoss
                            if (projectedSell != null && !bypassStopLoss) {
                                if (isBelowStopLossFloor(entry.itemName, projectedSell)) {
                                    val remQty = ((entry.orderAmount ?: 1) - (entry.filledAmount ?: 0)).coerceAtLeast(1)
                                    val extraInvQty = inventoryItemCountProvider?.invoke(entry.itemName)?.coerceAtLeast(0) ?: 0
                                    val totalRelistQty = remQty + extraInvQty
                                    val bufferedSell = (projectedSell * TIMED_STOP_LOSS_CANCEL_PRICE_BUFFER).coerceAtLeast(0.1)
                                    val entrySlug = GuiBazaarMarketSource.normalizeItemId(entry.itemName)
                                    val orderReservedLoss = findMatchingEscapeReservationLoss(
                                        slug = entrySlug,
                                        quantity = remQty,
                                        unitPrice = entry.pricePerUnit ?: 0.0,
                                    )
                                    if (isTimedStopLossEscapeAllowed(
                                            itemName = entry.itemName,
                                            sellPrice = bufferedSell,
                                            quantity = totalRelistQty,
                                            now = now,
                                            excludedReservationCoins = orderReservedLoss,
                                        )
                                    ) {
                                        val heldMin = ((now - (orderJournal.underwaterSinceMs(entry.itemName) ?: now)) / 60_000L).coerceAtLeast(0L)
                                        onNotification(
                                            "WARN",
                                            "Timed stop-loss escape: cancelling underwater SELL ${entry.itemName} after ${heldMin}m at ${formatPriceForSign(projectedSell)}",
                                        )
                                    } else {
                                        orderJournal.recordStopLossHeld(
                                            itemName = entry.itemName,
                                            sellPrice = projectedSell,
                                            reason = "Kept resting SELL offer above stop-loss floor ($decision)",
                                            nowMs = now,
                                        )
                                        continue
                                    }
                                } else if (orderJournal.underwaterSinceMs(entry.itemName) != null) {
                                    orderJournal.clearUnderwater(entry.itemName, now, "price_recovered")
                                }
                            }
                        }
                        val quoteAgeMs = if (freshQuote != null && freshQuote.capturedAtEpochMs > 0L) {
                            (now - freshQuote.capturedAtEpochMs).coerceAtLeast(0L)
                        } else {
                            -1L
                        }
                        onDiagnosticLog(
                            "INFO",
                            "CancelDecision side=${entry.side} item=${entry.itemName} reason=$decision orderPx=${entry.pricePerUnit ?: 0.0} topPx=${outbidStatus?.bestCompetitorPrice ?: topPrice ?: 0.0} ordersAhead=${outbidStatus?.ordersAhead ?: 0} itemsAhead=${outbidStatus?.itemsAhead ?: 0} quoteAgeMs=$quoteAgeMs",
                        )
                        if (entry.hasClaimable) {
                            val claimKey = BazaarOrderTracker.keyFor(entry.side, entry.itemName)
                            if ((claimSkipUntilMs[claimKey] ?: 0L) > now) {
                                continue
                            }
                            // Claim partial items/coins directly via Left-click FIRST, then cancel the remaining order!
                            lastClaimAttemptKey = claimKey
                            awaitingClaimCheck = AwaitingClaimCheck(
                                label = "partial claim ${entry.side} ${entry.itemName}",
                                side = entry.side.uppercase(Locale.ROOT),
                                itemSlug = GuiBazaarMarketSource.normalizeItemId(entry.itemName),
                                clickedAtMs = now,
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

                if (screen.activeOrders.none { it.isFilled }) {
                    urgentFillPending = false
                    if (!screen.claimAllCoinsHasCoins) {
                        needsManageOrdersSweep = false
                    }
                }
                completeSubFlow("Managed orders ($activeOrdersCount active)", screen)
            }
            else -> {
                if (step == Step.OPEN_MANAGE) {
                    openedBzCommandSent = false
                    recordAction(now, AutomationAction.CloseScreen)
                } else {
                    AutomationAction.None
                }
            }
        }
    }

    private fun tickAutoFlip(now: Long, screen: ClassifiedBazaarScreen?, signOpen: Boolean): AutomationAction {
        val currentPhase = autoNextMode ?: AutomationMode.MANAGE_ORDERS
        return when (currentPhase) {
            AutomationMode.MANAGE_ORDERS -> {
                val action = tickManageOrders(now, screen)
                if (action is AutomationAction.None &&
                    screen?.kind == BazaarScreenKind.MANAGE_ORDERS &&
                    screen.isManageOrdersLoaded
                ) {
                    lastProgressAtMs = now
                }
                action
            }
            AutomationMode.BUY_ORDER -> tickBuyOrder(now, screen, signOpen)
            AutomationMode.SELL_OFFER -> tickSellOffer(now, screen, signOpen)
            else -> AutomationAction.None
        }
    }

    private fun canSellItem(itemName: String): Boolean {
        val cleanName = TextSanitizer.vanillaChatText(itemName)
        if (cleanName.isBlank()) return false
        if (isItemBlacklistedProvider(cleanName)) return false
        if (EssenceItems.isEssenceItem(cleanName)) return true
        return inventoryHasItem(cleanName)
    }

    private fun inventoryHasItem(itemName: String): Boolean {
        val cleanName = TextSanitizer.vanillaChatText(itemName)
        if (cleanName.isBlank()) return false
        inventoryItemCountProvider?.let { return it(cleanName) > 0 }
        val slug = GuiBazaarMarketSource.normalizeItemId(cleanName)
        val held = heldSellItemProvider()?.trim().orEmpty()
        if (held.isNotEmpty() && GuiBazaarMarketSource.normalizeItemId(held) == slug) return true
        val screen = lastObservedScreen
        return screen != null && BazaarScreenClassifier.findPlayerInventorySlot(screen, cleanName) != null
    }

    private fun finalizeCancel(
        order: ActiveOrderEntry,
        decision: CancelDecision?,
        now: Long,
        refundCoins: Double? = null,
    ) {
        val orderedQty = order.orderAmount ?: 0
        var effectiveFilledQty = order.filledAmount ?: 0
        if (effectiveFilledQty == 0 &&
            order.side.equals("BUY", ignoreCase = true) &&
            refundCoins != null &&
            orderedQty > 0 &&
            order.pricePerUnit != null &&
            order.pricePerUnit > 0.0
        ) {
            val expectedFullRefund = order.pricePerUnit * orderedQty.toDouble()
            if (refundCoins < expectedFullRefund * 0.99) {
                val missingCoins = (expectedFullRefund - refundCoins).coerceAtLeast(0.0)
                effectiveFilledQty = kotlin.math.round(missingCoins / order.pricePerUnit).toInt().coerceAtLeast(1)
            }
        }
        val liveTopForMove = marketTopPriceProvider(order.side, order.itemName)?.takeIf { it.isFinite() && it > 0.0 }
        val orderPx = order.pricePerUnit?.takeIf { it.isFinite() && it > 0.0 }
        val outbidMovePercent = if (decision == CancelDecision.OUTBID && liveTopForMove != null && orderPx != null) {
            val moveCoins = if (order.side.equals("BUY", ignoreCase = true)) {
                (liveTopForMove - orderPx).coerceAtLeast(0.0)
            } else {
                (orderPx - liveTopForMove).coerceAtLeast(0.0)
            }
            (moveCoins / orderPx) * 100.0
        } else {
            null
        }
        val quarantineReason = orderTracker.recordCancelled(
            side = order.side,
            itemName = order.itemName,
            cancelSuppressSec = cancelSuppressSecProvider(),
            nowMs = now,
            decision = decision,
            filledQuantity = effectiveFilledQty,
            orderedQuantity = orderedQty,
            outbidMovePercent = outbidMovePercent,
        )
        orderJournal.recordCancelled(
            side = order.side,
            itemName = order.itemName,
            orderedQuantity = orderedQty,
            filledQuantity = effectiveFilledQty,
            unitPrice = order.pricePerUnit ?: 0.0,
            reason = decision?.name ?: "CANCELLED",
            nowMs = now,
        )
        if (order.side.equals("SELL", ignoreCase = true)) {
            val unsoldQty = (orderedQty - effectiveFilledQty).coerceAtLeast(0)
            releaseOneEscapeReservation(
                slug = GuiBazaarMarketSource.normalizeItemId(order.itemName),
                quantity = if (unsoldQty > 0) unsoldQty else orderedQty,
                unitPrice = order.pricePerUnit ?: 0.0,
            )
        }
        if (quarantineReason != null) {
            onNotification("WARN", quarantineReason)
        }
        if (mode == AutomationMode.AUTO_FLIP &&
            decision == CancelDecision.OUTBID &&
            order.side.equals("BUY", ignoreCase = true) &&
            !orderTracker.isEntrySuppressed("BUY", order.itemName, now)
        ) {
            relistAfterCancel = RelistRequest(
                itemName = TextSanitizer.vanillaChatText(order.itemName),
                quantity = (order.orderAmount ?: 1).coerceIn(1, MAX_ORDER_QTY),
            )
        } else if ((mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF) &&
            order.side.equals("SELL", ignoreCase = true) &&
            canSellItem(order.itemName)
        ) {
            val unsoldQty = ((order.orderAmount ?: 1) - (order.filledAmount ?: 0)).coerceAtLeast(1)
            enqueuePendingSell(order.itemName, unsoldQty, usePartialRightClick = false, highPriority = true)
        }
        if (refundCoins != null) {
            lastMessage = "Cancelled ${order.side} ${order.itemName} (refunded $refundCoins coins)"
        }
    }

    private fun checkAwaitingClaimChat(screen: ClassifiedBazaarScreen, now: Long) {
        val check = awaitingClaimCheck ?: return
        if (check.receivedClaimChat) {
            awaitingClaimCheck = null
            return
        }
        val stillClaimable = if (check.itemSlug == null) {
            screen.claimAllCoinsHasCoins
        } else {
            screen.activeOrders.any {
                it.side.equals(check.side, ignoreCase = true) &&
                    GuiBazaarMarketSource.normalizeItemId(it.itemName) == check.itemSlug &&
                    (it.hasClaimable || it.isFilled)
            }
        }
        if (check.sawClaimingProgress) {
            if (now - check.clickedAtMs >= CLAIM_CHAT_WARN_TIMEOUT_MS) {
                onNotification("WARN", "No [Bazaar] Claimed message arrived after ${check.label}; recorded nothing")
                awaitingClaimCheck = null
            }
            return
        }
        if (!stillClaimable || now - check.clickedAtMs >= CLAIM_CHAT_WARN_TIMEOUT_MS) {
            onNotification("WARN", "No [Bazaar] Claimed message arrived after ${check.label}; recorded nothing")
            awaitingClaimCheck = null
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
        if (isItemBlacklistedProvider(cleanName)) return
        val slug = GuiBazaarMarketSource.normalizeItemId(cleanName)
        if (pendingSellItems.any { GuiBazaarMarketSource.normalizeItemId(it.itemName) == slug }) return
        val entry = PendingSellItem(cleanName, quantity.coerceAtLeast(1), usePartialRightClick)
        if (highPriority) {
            pendingSellItems.addFirst(entry)
        } else {
            pendingSellItems.addLast(entry)
        }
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

    private fun isBelowStopLossFloor(itemName: String, sellPrice: Double): Boolean {
        if (mode == AutomationMode.SELL_THEM_OFF && sellOffIgnoreStopLoss) return false
        val costBasis = itemCostBasisProvider(itemName) ?: return false
        if (!costBasis.isFinite() || costBasis <= 0.0 || !sellPrice.isFinite() || sellPrice <= 0.0) return false
        val taxRate = taxRateProvider().coerceIn(0.0, 1.0)
        val maxLossPct = maxRelistLossPercentProvider().coerceIn(0.0, 50.0)
        val netUnit = sellPrice * (1.0 - taxRate)
        val floorNetUnit = costBasis * (1.0 - maxLossPct / 100.0)
        return netUnit < floorNetUnit
    }

    private fun estimateStopLossEscapeLoss(itemName: String, sellPrice: Double, quantity: Int): Double? {
        val costBasis = itemCostBasisProvider(itemName) ?: return null
        if (!costBasis.isFinite() || costBasis <= 0.0 || !sellPrice.isFinite() || sellPrice <= 0.0) return null
        val taxRate = taxRateProvider().coerceIn(0.0, 1.0)
        val netUnit = sellPrice * (1.0 - taxRate)
        return (costBasis - netUnit).coerceAtLeast(0.0) * quantity.coerceAtLeast(1).toDouble()
    }

    private fun findMatchingEscapeReservationIndex(
        list: List<EscapeReservation>,
        quantity: Int,
        unitPrice: Double,
        exactLoss: Double? = null,
    ): Int {
        if (list.isEmpty()) return -1
        if (exactLoss != null) {
            val byExact = list.indexOfLast {
                abs(it.remainingLossCoins - exactLoss) <= 1.0 &&
                    (quantity <= 0 || it.remainingQuantity == quantity)
            }
            if (byExact >= 0) return byExact
        }
        if (unitPrice > 0.0 && quantity > 0) {
            val byPriceAndQty = list.indexOfFirst {
                abs(it.unitPrice - unitPrice) <= 0.11 && it.remainingQuantity == quantity
            }
            if (byPriceAndQty >= 0) return byPriceAndQty
        }
        if (unitPrice > 0.0) {
            val byPrice = list.indexOfFirst { abs(it.unitPrice - unitPrice) <= 0.11 }
            // When price is known and matches no escape reservation, do NOT drop a sibling escape order at another price.
            return byPrice
        }
        if (quantity > 0) {
            val byQty = list.indexOfFirst { it.remainingQuantity == quantity }
            if (byQty >= 0) return byQty
        }
        return 0
    }

    private fun findMatchingEscapeReservationLoss(slug: String, quantity: Int, unitPrice: Double): Double {
        val list = activeEscapeReservationsBySlug[slug] ?: return 0.0
        val idx = findMatchingEscapeReservationIndex(list, quantity, unitPrice)
        return if (idx >= 0) list[idx].remainingLossCoins else 0.0
    }

    private fun releaseOneEscapeReservation(
        slug: String,
        quantity: Int,
        unitPrice: Double,
        exactLoss: Double? = null,
    ) {
        val list = activeEscapeReservationsBySlug[slug] ?: return
        val idx = findMatchingEscapeReservationIndex(list, quantity, unitPrice, exactLoss)
        if (idx >= 0) {
            list.removeAt(idx)
        }
        if (list.isEmpty()) {
            activeEscapeReservationsBySlug.remove(slug)
        }
    }

    private fun isTimedStopLossEscapeAllowed(
        itemName: String,
        sellPrice: Double,
        quantity: Int,
        now: Long,
        excludedReservationCoins: Double = 0.0,
    ): Boolean {
        val escapeMinutes = timedStopLossEscapeMinutesProvider()
        if (escapeMinutes <= 0) return false
        val since = orderJournal.underwaterSinceMs(itemName) ?: return false
        if (now - since < escapeMinutes.toLong() * 60_000L) return false
        val costBasis = itemCostBasisProvider(itemName) ?: return false
        if (!costBasis.isFinite() || costBasis <= 0.0 || !sellPrice.isFinite() || sellPrice <= 0.0) return false
        val taxRate = taxRateProvider().coerceIn(0.0, 1.0)
        val netUnit = sellPrice * (1.0 - taxRate)
        val maxLossPct = maxRelistLossPercentProvider().coerceIn(0.0, 50.0)
        val hardFloorPct = maxOf(maxLossPct, TIMED_STOP_LOSS_HARD_FLOOR_PERCENT)
        val hardFloorNetUnit = costBasis * (1.0 - hardFloorPct / 100.0)
        if (netUnit < hardFloorNetUnit) return false
        val estLoss = (costBasis - netUnit).coerceAtLeast(0.0) * quantity.coerceAtLeast(1).toDouble()
        val cap = maxSessionStopLossCoinsProvider().coerceAtLeast(0.0)
        val committed = (sessionStopLossEscapeSpent() - excludedReservationCoins.coerceAtLeast(0.0)).coerceAtLeast(0.0)
        return cap > 0.0 && committed + estLoss <= cap
    }

    private fun checkStopLoss(itemName: String, sellPrice: Double, now: Long, quantity: Int = 1): Boolean {
        if (!isBelowStopLossFloor(itemName, sellPrice)) {
            if (orderJournal.underwaterSinceMs(itemName) != null) {
                orderJournal.clearUnderwater(itemName, now, "price_recovered")
            }
            return true
        }
        if (isTimedStopLossEscapeAllowed(itemName, sellPrice, quantity, now)) {
            val heldMin = ((now - (orderJournal.underwaterSinceMs(itemName) ?: now)) / 60_000L).coerceAtLeast(0L)
            val estLoss = estimateStopLossEscapeLoss(itemName, sellPrice, quantity) ?: 0.0
            val msg = "Timed stop-loss escape allowed for $itemName after ${heldMin}m (est. loss ${formatPriceForSign(estLoss)})"
            lastMessage = msg
            onNotification("WARN", msg)
            return true
        }
        val costBasis = itemCostBasisProvider(itemName) ?: return true
        val maxLossPct = maxRelistLossPercentProvider().coerceIn(0.0, 50.0)
        val slug = GuiBazaarMarketSource.normalizeItemId(itemName)
        stopLossHeldUntilMs[slug] = now + STOP_LOSS_HOLD_MS
        val msg = "Stop-loss held $itemName: sell ${formatPriceForSign(sellPrice)} >${maxLossPct}% below cost ${formatPriceForSign(costBasis)}"
        lastMessage = msg
        orderJournal.recordStopLossHeld(itemName, sellPrice, msg, now)
        onNotification("WARN", msg)
        return false
    }

    private fun heldPositionCoinsFor(slug: String): Double {
        if (slug.isEmpty()) return 0.0
        val map = heldLedgerPositionsProvider()
        val value = map[slug] ?: map[slug.uppercase(Locale.ROOT)] ?: return 0.0
        return if (value.isFinite() && value > 0.0) value else 0.0
    }

    /**
     * Unlisted held ledger coins for `slug` (subtracts active SELL offer coins already counted in
     * `activeOrderCoinsByItem` so active SELL stock is never double-counted in exposure caps).
     */
    private fun unlistedHeldCoinsFor(slug: String): Double =
        (heldPositionCoinsFor(slug) - (activeSellCoinsByItem[slug] ?: 0.0)).coerceAtLeast(0.0)

    /**
     * Prevents averaging down into held ledger positions (e.g. underwater items still in inventory
     * after a restart) while ignoring negligible rounding dust (<50k & profitable).
     */
    private fun isBlockedByHeldPosition(itemName: String, slug: String, effectiveBudget: Double, now: Long): Boolean {
        val heldCoins = heldPositionCoinsFor(slug)
        if (heldCoins <= 0.0) return false
        if (isStopLossHeld(itemName, now)) return true
        val costBasis = itemCostBasisProvider(itemName)?.takeIf { it.isFinite() && it > 0.0 }
        val liveSell = if (!marketDataStaleProvider()) {
            marketTopPriceProvider("SELL", itemName)?.takeIf { it.isFinite() && it > 0.0 }
        } else {
            null
        }
        val taxRate = taxRateProvider().coerceIn(0.0, 1.0)
        if (costBasis != null && liveSell != null && liveSell * (1.0 - taxRate) < costBasis) {
            // Underwater held inventory — never average down regardless of position size!
            return true
        }
        val meaningfulThreshold = min(50_000.0, (effectiveBudget * 0.05).coerceAtLeast(1_000.0))
        return heldCoins >= meaningfulThreshold
    }

    private fun effectiveExposureCapital(livePurse: Double?): Double? {
        val validPurse = livePurse?.takeIf { it.isFinite() && it > 0.0 }
        val validPortfolio = portfolioCapitalProvider()?.takeIf { it.isFinite() && it > 0.0 }
        return when {
            validPortfolio != null && validPurse != null -> maxOf(validPortfolio, validPurse)
            validPortfolio != null -> validPortfolio
            else -> validPurse
        }
    }

    /**
     * Protects Sell Offers from thin level-1 bait undercuts using the exact same shared
     * [BazaarOrderTracker.isThinSellBait] rule used for outbid cancellation, so placement and
     * cancel monitoring always agree.
     */
    private fun computeSafeSellCustomPrice(quote: BazaarQuote?, costBasis: Double? = null): Double? {
        if (quote == null) return null
        val topSell = quote.sellOfferPrice
        val secondSell = quote.secondSellOfferPrice ?: return null
        val topUnits = quote.topSellLevelUnits ?: return null
        var target = min(secondSell - 0.1, topSell * 1.45)
        if (costBasis != null && costBasis.isFinite() && costBasis > 0.0) {
            target = min(target, costBasis * 1.50)
        }
        if (target <= topSell * 1.01) return null
        val safeTarget = target.coerceAtLeast(0.1)
        if (!BazaarOrderTracker.isThinSellBait(
                topSellPrice = topSell,
                secondSellPrice = secondSell,
                unitsAhead = topUnits,
                sellVolumePerHour = quote.sellVolumePerHour,
                referenceSellPrice = safeTarget,
            )
        ) {
            return null
        }
        return safeTarget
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
        val exposureCapBase = effectiveExposureCapital(livePurse)
        if (exposureCapBase != null && newOrderCost > 0.0) {
            val maxPct = maxSingleItemPursePercentProvider().coerceIn(5.0, 100.0)
            val maxCoins = exposureCapBase * (maxPct / 100.0)
            val existingCoins = (activeOrderCoinsByItem[slug] ?: 0.0) + unlistedHeldCoinsFor(slug)
            if (existingCoins + newOrderCost > maxCoins) {
                return "Single-item exposure cap: ${itemName} exceeds ${maxPct}% of portfolio"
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

    private fun currentHeldSellCandidates(): List<String> {
        val multi = heldSellItemsProvider?.invoke()
        if (multi != null) {
            return multi.map { it.trim() }.filter { it.isNotEmpty() }
        }
        val single = heldSellItemProvider()?.trim().orEmpty()
        return if (single.isNotEmpty()) listOf(single) else emptyList()
    }

    private fun isPendingOrHeldItemSellableNow(
        itemName: String,
        quantity: Int,
        now: Long,
        staleData: Boolean,
    ): Boolean {
        val quote = if (staleData) null else marketQuoteProvider(itemName)
        if (quote?.sellDepthInvalidatedByGui == true) return false
        val safeSellPrice = if (staleData) null else computeSafeSellCustomPrice(quote, itemCostBasisProvider(itemName))
        val topSell = if (staleData) null else marketTopPriceProvider("SELL", itemName)?.takeIf { it > 0.0 }
        val effectiveTargetSell = safeSellPrice ?: topSell?.let { (it - 0.1).coerceAtLeast(0.1) }
        if (effectiveTargetSell == null) return true
        return !isBelowStopLossFloor(itemName, effectiveTargetSell) ||
            isTimedStopLossEscapeAllowed(itemName, effectiveTargetSell, quantity.coerceAtLeast(1), now)
    }

    private fun hasDeferredDepthInventorySell(now: Long): Boolean {
        val srvLimit = serverOrderLimit
        if (srvLimit != null && activeOrdersCount >= srvLimit) return false
        val staleData = marketDataStaleProvider()
        if (staleData) return false
        if (pendingSellItems.any {
                canSellItem(it.itemName) &&
                    !isStopLossHeld(it.itemName, now) &&
                    !isConfirmSellSuppressed(it.itemName, now) &&
                    marketQuoteProvider(it.itemName)?.sellDepthInvalidatedByGui == true
            }
        ) {
            return true
        }
        for (held in currentHeldSellCandidates()) {
            val slug = GuiBazaarMarketSource.normalizeItemId(held)
            if (slug !in activeSellItemIds &&
                !isStopLossHeld(held, now) &&
                !isConfirmSellSuppressed(held, now) &&
                !isItemBlacklistedProvider(held) &&
                marketQuoteProvider(held)?.sellDepthInvalidatedByGui == true
            ) {
                return true
            }
        }
        return false
    }

    private fun hasActionableInventorySell(now: Long): Boolean {
        val srvLimit = serverOrderLimit
        if (srvLimit != null && activeOrdersCount >= srvLimit) return false
        val staleData = marketDataStaleProvider()
        if (pendingSellItems.any {
                canSellItem(it.itemName) &&
                    !isStopLossHeld(it.itemName, now) &&
                    !isConfirmSellSuppressed(it.itemName, now) &&
                    isPendingOrHeldItemSellableNow(it.itemName, it.quantity, now, staleData)
            }
        ) {
            return true
        }
        for (held in currentHeldSellCandidates()) {
            val slug = GuiBazaarMarketSource.normalizeItemId(held)
            if (slug !in activeSellItemIds &&
                !isStopLossHeld(held, now) &&
                !isConfirmSellSuppressed(held, now) &&
                !isItemBlacklistedProvider(held)
            ) {
                val heldQty = inventoryItemCountProvider?.invoke(held)?.coerceAtLeast(1) ?: 1
                if (isPendingOrHeldItemSellableNow(held, heldQty, now, staleData)) {
                    return true
                }
            }
        }
        return false
    }

    private fun pollNextActionablePendingSell(now: Long): PendingSellItem? {
        val count = pendingSellItems.size
        repeat(count) {
            val item = pendingSellItems.removeFirst()
            if (!canSellItem(item.itemName)) {
                // Item is not actually in inventory -> drop instead of queueing a phantom sell.
                return@repeat
            }
            if (isStopLossHeld(item.itemName, now) || isConfirmSellSuppressed(item.itemName, now)) {
                pendingSellItems.addLast(item)
            } else {
                val staleData = marketDataStaleProvider()
                val quote = if (staleData) null else marketQuoteProvider(item.itemName)
                if (quote?.sellDepthInvalidatedByGui == true) {
                    // Wait one API poll (~15s) for level-2 bait depth before listing a new SELL offer.
                    pendingSellItems.addLast(item)
                    return@repeat
                }
                val costBasis = itemCostBasisProvider(item.itemName)
                val safeSellPrice = if (staleData) null else computeSafeSellCustomPrice(quote, costBasis)
                val topSell = if (staleData) null else marketTopPriceProvider("SELL", item.itemName)?.takeIf { it > 0.0 }
                val effectiveTargetSell = safeSellPrice ?: topSell?.let { (it - 0.1).coerceAtLeast(0.1) }
                if (effectiveTargetSell != null && !checkStopLoss(item.itemName, effectiveTargetSell, now, quantity = item.quantity.coerceAtLeast(1))) {
                    pendingSellItems.addLast(item)
                } else {
                    return item
                }
            }
        }
        return null
    }

    private fun effectiveMaxOrdersForNewBuy(now: Long): Int {
        val portfolio = effectiveExposureCapital(livePurseProvider())
        val budgetFraction = budgetFractionOfPurseProvider().coerceIn(0.01, 1.0)
        val maxOrderBudget = maxOrderBudgetProvider()
        val targetOrderBudget = if (portfolio != null) min(maxOrderBudget, portfolio * budgetFraction) else maxOrderBudget
        val scaled = DynamicSlotScaler.effectiveMaxTotalOrdersForNewBuy(
            taxTier = taxTierProvider(),
            configuredMaxOrders = maxActiveOrdersProvider(),
            dynamicEnabled = dynamicSlotScalingEnabledProvider(),
            activeBuyCount = activeOrdersCount,
            activeSellCount = 0,
            spendablePurse = effectiveAvailablePurse(now),
            targetOrderBudgetCoins = targetOrderBudget,
        )
        val srvLimit = serverOrderLimit
        return if (srvLimit != null) {
            val srvBuyCap = (srvLimit - DynamicSlotScaler.reservedSellHeadroomForLimit(srvLimit)).coerceAtLeast(1)
            minOf(scaled, srvBuyCap)
        } else {
            scaled
        }
    }

    private fun sweepIntervalMs(): Long =
        maxOf(15_000L, outbidRelistCooldownSecProvider().coerceAtLeast(0L) * 1_000L)

    private fun shouldSweepManageOrders(now: Long): Boolean =
        urgentFillPending ||
            needsManageOrdersSweep ||
            activeOrdersCount >= effectiveMaxOrdersForNewBuy(now) ||
            lastManageOrdersSweepMs == 0L ||
            (now - lastManageOrdersSweepMs) >= sweepIntervalMs()

    private fun tryStartNextInventorySell(now: Long, currentScreen: ClassifiedBazaarScreen?): AutomationAction? {
        val srvLimit = serverOrderLimit
        if (srvLimit != null && activeOrdersCount >= srvLimit) return null
        val staleData = marketDataStaleProvider()
        pollNextActionablePendingSell(now)?.let { pending ->
            val safeSellPrice = if (staleData) null else computeSafeSellCustomPrice(marketQuoteProvider(pending.itemName), itemCostBasisProvider(pending.itemName))
            targetItemName = pending.itemName
            targetQuantity = pending.quantity
            targetCustomPrice = safeSellPrice
            customSellPriceSubmitted = false
            customSellPriceAttempts = 0
            customSellPriceClicks = 0
            customSellPriceFirstClickAtMs = 0L
            customSellPriceLastClickAtMs = 0L
            expectedReferencePrice = safeSellPrice ?: if (staleData) {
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

        for (heldItem in currentHeldSellCandidates()) {
            val heldSlug = GuiBazaarMarketSource.normalizeItemId(heldItem)
            val alreadySelling = heldSlug in activeSellItemIds
            val heldByStopLoss = isStopLossHeld(heldItem, now)
            val suppressedSell = isConfirmSellSuppressed(heldItem, now)
            if (!alreadySelling && !heldByStopLoss && !suppressedSell && !isItemBlacklistedProvider(heldItem)) {
                val heldQuote = if (staleData) null else marketQuoteProvider(heldItem)
                if (heldQuote?.sellDepthInvalidatedByGui == true) {
                    continue
                }
                val safeSellPrice = if (staleData) null else computeSafeSellCustomPrice(heldQuote, itemCostBasisProvider(heldItem))
                val topSell = if (staleData) null else marketTopPriceProvider("SELL", heldItem)?.takeIf { it > 0.0 }
                val effectiveTargetSell = safeSellPrice ?: topSell?.let { (it - 0.1).coerceAtLeast(0.1) }
                val heldQty = inventoryItemCountProvider?.invoke(heldItem)?.coerceAtLeast(1) ?: 1
                val allowedByStopLoss = effectiveTargetSell == null || checkStopLoss(heldItem, effectiveTargetSell, now, quantity = heldQty)
                if (allowedByStopLoss) {
                    targetItemName = TextSanitizer.vanillaChatText(heldItem)
                    targetQuantity = 0
                    targetCustomPrice = safeSellPrice
                    customSellPriceSubmitted = false
                    customSellPriceAttempts = 0
                    customSellPriceClicks = 0
                    customSellPriceFirstClickAtMs = 0L
                    customSellPriceLastClickAtMs = 0L
                    expectedReferencePrice = effectiveTargetSell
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
                        if (currentScreen.kind == BazaarScreenKind.MANAGE_ORDERS && currentScreen.goBackSlot != null) {
                            step = Step.ITEM_OPEN_SELL
                            return recordAction(
                                now,
                                AutomationAction.ClickSlot(
                                    currentScreen.containerId,
                                    currentScreen.goBackSlot,
                                    button = 0,
                                    reason = "Go back to Bazaar to sell $targetItemName",
                                ),
                            )
                        }
                        return AutomationAction.CloseScreen
                    }
                    return tickNavigationOpen(now)
                }
            }
        }
        return null
    }

    private fun computeReservedBuySlots(now: Long): Int {
        val fromManage = lastManageOrdersActiveOrders
            .filter { it.side.equals("BUY", ignoreCase = true) && !EssenceItems.isEssenceItem(it.itemName) }
            .sumOf { order ->
                // Reserve 100% of claimable filled units (already waiting to land in inventory) plus a
                // bounded 50% share (max 6 stacks/order) of unfilled units so concurrent physical BUYs
                // aren't starved while still preventing multi-order overflow into /pickupstash.
                val ordAmt = (order.orderAmount ?: 0).coerceAtLeast(0)
                val fillAmt = (order.filledAmount ?: 0).coerceAtLeast(0)
                val unfilledUnits = (ordAmt - fillAmt).coerceAtLeast(0)
                val claimableUnits = when {
                    order.claimableItemsCount != null -> order.claimableItemsCount.coerceAtLeast(0)
                    order.hasClaimable || order.isFilled -> fillAmt.takeIf { it > 0 } ?: ordAmt
                    else -> 0
                }
                val claimableSlots = ItemStackLimits.requiredSlotsForQuantity(claimableUnits, order.itemName)
                val unfilledSlots = ItemStackLimits.requiredSlotsForQuantity(unfilledUnits, order.itemName)
                val unfilledReserved = minOf((unfilledSlots + 1) / 2, 6)
                claimableSlots + unfilledReserved
            }
        val fromRecentChained = recentConfirmedPlacements
            .filter {
                now - it.confirmedAtMs < RECENT_PLACEMENT_GRACE_MS &&
                    it.side.equals("BUY", ignoreCase = true) &&
                    !EssenceItems.isEssenceItem(it.slug, it.slug) &&
                    lastManageOrdersActiveOrders.none { live -> placementMatchesActiveOrder(it, live) }
            }
            .sumOf {
                val slots = ItemStackLimits.requiredSlotsForQuantity(it.quantity, it.slug, it.slug)
                minOf((slots + 1) / 2, 6)
            }
        return fromManage + fromRecentChained
    }

    private fun candidateRejectionReason(
        candidate: FlipCandidate,
        excludedIds: Set<String>,
        effectiveBudget: Double,
        configuredMaxOrderBudget: Double,
        availablePurse: Double?,
        remainingDaily: Double,
        exposureCapital: Double?,
        maxPrice: Double?,
        livePurse: Double?,
        reservedBuySlots: Int,
        now: Long,
        ignoreQuarantine: Boolean = false,
    ): String? {
        if (!itemQuoteFreshProvider(candidate.displayName)) return "Stale item quote"
        if (!baselineReadyProvider(candidate)) return "Waiting for 7d baseline"
        if (maxPrice != null && candidate.entryBuyPrice > maxPrice) return "Max item price cap"
        val slug = GuiBazaarMarketSource.normalizeItemId(candidate.displayName)
        if (isBlockedByHeldPosition(candidate.displayName, slug, effectiveBudget, now)) return "Held inventory position"
        if (pendingSellItems.any { GuiBazaarMarketSource.normalizeItemId(it.itemName) == slug }) return "Pending sell item"
        if (candidate.itemId in excludedIds || slug in excludedIds) {
            return "Max orders/item (${maxActiveOrdersPerItemProvider().coerceIn(1, 5)})"
        }
        if (!ignoreQuarantine) {
            if (orderTracker.isQuarantined(candidate.displayName, now)) return "Quarantined"
            if (orderTracker.isSuppressed("BUY", candidate.displayName, now)) return "Cancel cooldown"
        }
        val candMaxQtyLimit = maxOrderQtyForItem(candidate.displayName, candidate.itemId)
        val safeInvCap = ItemStackLimits.maxSafeBuyUnitsForFreeSlots(
            freeSlots = freeInventorySlotsProvider(),
            itemName = candidate.displayName,
            itemId = candidate.itemId,
            reservedSlotsForPendingBuys = reservedBuySlots,
        )
        if (safeInvCap <= 0) return "Inventory slot headroom"
        val remainingExposure = if (exposureCapital != null) {
            val maxPct = maxSingleItemPursePercentProvider().coerceIn(5.0, 100.0)
            val existingCoins = (activeOrderCoinsByItem[slug] ?: 0.0) + unlistedHeldCoinsFor(slug)
            (exposureCapital * (maxPct / 100.0) - existingCoins).coerceAtLeast(0.0)
        } else {
            Double.POSITIVE_INFINITY
        }
        val candCapCoins = minOf(effectiveBudget, remainingDaily, remainingExposure)
        val qty = sizedQtyWithHeadroom(
            requestedQty = minOf(candidate.recommendedQuantity.coerceIn(1, candMaxQtyLimit), safeInvCap),
            unitPrice = candidate.entryBuyPrice,
            capCoins = candCapCoins,
        )
        if (qty <= 0) {
            return when {
                remainingExposure < min(effectiveBudget, remainingDaily) ->
                    "Single-item exposure (${maxSingleItemPursePercentProvider().toInt()}%)"
                remainingDaily < effectiveBudget -> "Daily limit"
                availablePurse != null && availablePurse < configuredMaxOrderBudget -> "Spendable purse"
                else -> "Max order budget"
            }
        }
        val estCost = candidate.entryBuyPrice * qty
        if (estCost > remainingDaily) return "Daily limit"
        if (estCost > effectiveBudget) {
            return if (availablePurse != null && availablePurse < configuredMaxOrderBudget) "Spendable purse"
            else "Max order budget"
        }
        if (checkSingleItemExposure(candidate.displayName, estCost, livePurse) != null) {
            return "Single-item exposure (${maxSingleItemPursePercentProvider().toInt()}%)"
        }
        return null
    }

    private fun isCandidateBuyable(
        candidate: FlipCandidate,
        excludedIds: Set<String>,
        effectiveBudget: Double,
        remainingDaily: Double,
        exposureCapital: Double?,
        maxPrice: Double?,
        livePurse: Double?,
        reservedBuySlots: Int,
        now: Long,
    ): Boolean = candidateRejectionReason(
        candidate = candidate,
        excludedIds = excludedIds,
        effectiveBudget = effectiveBudget,
        configuredMaxOrderBudget = maxOrderBudgetProvider(),
        availablePurse = null,
        remainingDaily = remainingDaily,
        exposureCapital = exposureCapital,
        maxPrice = maxPrice,
        livePurse = livePurse,
        reservedBuySlots = reservedBuySlots,
        now = now,
    ) == null

    private fun tryStartNextBuyOrder(now: Long, currentScreen: ClassifiedBazaarScreen?): AutomationAction? {
        if (urgentFillPending) {
            lastBuyCapitalLimiter = "Claiming filled BUY"
            return null
        }
        if (marketDataStaleProvider()) {
            lastBuyCapitalLimiter = "Market data stale"
            lastMessage = "Paused: market data stale"
            return null
        }
        if (lastManageOrdersGridOverflowed) {
            lastBuyCapitalLimiter = "Manage Orders grid full (4 rows)"
            return null
        }
        val maxOrders = effectiveMaxOrdersForNewBuy(now)
        if (activeOrdersCount >= maxOrders) {
            lastBuyCapitalLimiter = "Order slots ($activeOrdersCount/$maxOrders)"
            return null
        }
        val remainingDaily = dailyLimitRemainingProvider()
        if (isDailyLimitChatActive(now) || remainingDaily <= 0.0) {
            lastBuyCapitalLimiter = "Daily limit"
            lastMessage = "Daily Bazaar limit reached"
            return null
        }
        val livePurse = livePurseProvider()
        if (requireLivePurseProvider() && livePurse == null) {
            lastBuyCapitalLimiter = "No live purse"
            lastMessage = "Paused: live scoreboard purse unavailable"
            return null
        }

        val availablePurse = effectiveAvailablePurse(now)
        val configuredMaxOrderBudget = maxOrderBudgetProvider()
        val effectiveBudget = availablePurse?.let { min(configuredMaxOrderBudget, it) } ?: configuredMaxOrderBudget
        val exposureCapital = effectiveExposureCapital(livePurse)
        val maxPrice = maxPricePerItemProvider().takeIf { it.isFinite() && it > 0.0 }
        val reservedBuySlots = computeReservedBuySlots(now)
        val excludedIds = LinkedHashSet<String>(activeOrderItemIds)
        for (pending in pendingSellItems) {
            excludedIds.add(GuiBazaarMarketSource.normalizeItemId(pending.itemName))
        }
        val candidates = autoPortfolioProvider?.invoke(excludedIds).orEmpty()
        var firstRejectionReason: String? = null
        var usableCount = 0
        val quarantinedSlugs = LinkedHashSet<String>()
        val releasableQuarantinedSlugs = LinkedHashSet<String>()
        var next: FlipCandidate? = null
        for (candidate in candidates) {
            val reason = candidateRejectionReason(
                candidate = candidate,
                excludedIds = excludedIds,
                effectiveBudget = effectiveBudget,
                configuredMaxOrderBudget = configuredMaxOrderBudget,
                availablePurse = availablePurse,
                remainingDaily = remainingDaily,
                exposureCapital = exposureCapital,
                maxPrice = maxPrice,
                livePurse = livePurse,
                reservedBuySlots = reservedBuySlots,
                now = now,
            )
            if (reason == null) {
                usableCount++
                if (next == null) next = candidate
            } else {
                if (reason == "Quarantined") {
                    val slug = GuiBazaarMarketSource.normalizeItemId(candidate.displayName)
                    quarantinedSlugs.add(slug)
                    // Only consider releasing a quarantined candidate if it passes every non-quarantine check
                    // (inventory slots, spendable purse, budget, exposure, daily limit) so starvation relief
                    // never wipes quarantines for unaffordable or inventory-blocked items!
                    val nonQuarantineReason = candidateRejectionReason(
                        candidate = candidate,
                        excludedIds = excludedIds,
                        effectiveBudget = effectiveBudget,
                        configuredMaxOrderBudget = configuredMaxOrderBudget,
                        availablePurse = availablePurse,
                        remainingDaily = remainingDaily,
                        exposureCapital = exposureCapital,
                        maxPrice = maxPrice,
                        livePurse = livePurse,
                        reservedBuySlots = reservedBuySlots,
                        now = now,
                        ignoreQuarantine = true,
                    )
                    if (nonQuarantineReason == null) {
                        releasableQuarantinedSlugs.add(slug)
                    }
                }
                if (firstRejectionReason == null) {
                    firstRejectionReason = reason
                }
            }
        }
        // Starvation relief valve: if slots are idle and 0 candidates are usable ONLY because
        // otherwise-buyable passing flips are quarantined, release the earliest-expiring eligible quarantine.
        if (next == null && releasableQuarantinedSlugs.isNotEmpty() && activeOrdersCount < maxOrders) {
            val releasedName = orderTracker.releaseEarliestQuarantineForStarvation(releasableQuarantinedSlugs, now)
            if (releasedName != null) {
                val releasedSlug = GuiBazaarMarketSource.normalizeItemId(releasedName)
                quarantinedSlugs.remove(releasedSlug)
                val rechecked = candidates.firstOrNull { cand ->
                    GuiBazaarMarketSource.normalizeItemId(cand.displayName) == releasedSlug &&
                        candidateRejectionReason(
                            candidate = cand,
                            excludedIds = excludedIds,
                            effectiveBudget = effectiveBudget,
                            configuredMaxOrderBudget = configuredMaxOrderBudget,
                            availablePurse = availablePurse,
                            remainingDaily = remainingDaily,
                            exposureCapital = exposureCapital,
                            maxPrice = maxPrice,
                            livePurse = livePurse,
                            reservedBuySlots = reservedBuySlots,
                            now = now,
                        ) == null
                }
                if (rechecked != null) {
                    next = rechecked
                    usableCount = 1
                    onDiagnosticLog(
                        "INFO",
                        "Starvation relief: released quarantined '$releasedName' to backfill idle BUY slot ($activeOrdersCount/$maxOrders)",
                    )
                }
            }
        }
        lastUsableCandidateCount = usableCount
        lastQuarantinedCandidateCount = quarantinedSlugs.size
        if (next == null) {
            if (candidates.isEmpty()) {
                lastBuyCapitalLimiter = "No passing flips"
            } else {
                val freeNow = freeInventorySlotsProvider()
                val allPhysicalBlockedBySlots = reservedBuySlots > 0 && candidates.all { cand ->
                    ItemStackLimits.maxSafeBuyUnitsForFreeSlots(freeNow, cand.displayName, cand.itemId, reservedSlotsForPendingBuys = reservedBuySlots) <= 0
                }
                if (allPhysicalBlockedBySlots) {
                    lastBuyCapitalLimiter = "Inventory slot headroom"
                    lastMessage = "Waiting for free inventory slots ($reservedBuySlots reserved, $freeNow free)"
                    if (now - lastInvReserveLogAtMs >= 60_000L) {
                        lastInvReserveLogAtMs = now
                        onDiagnosticLog("INFO", "Paused new physical BUYs: $reservedBuySlots slots reserved for open BUYs ($freeNow free)")
                    }
                } else {
                    lastBuyCapitalLimiter = if (quarantinedSlugs.isNotEmpty() && firstRejectionReason == "Quarantined") {
                        "Quarantined: ${quarantinedSlugs.size}"
                    } else {
                        firstRejectionReason
                            ?: candidates.first().sizingLimiter.ifBlank { "No buyable flips" }
                    }
                    if (now - lastStarvationLogAtMs >= 60_000L) {
                        lastStarvationLogAtMs = now
                        onDiagnosticLog(
                            "INFO",
                            "0/${candidates.size} passing flips buyable (quarantined=${quarantinedSlugs.size}, slots=$activeOrdersCount/$maxOrders, limiter=$lastBuyCapitalLimiter)",
                        )
                    }
                }
            }
            return null
        }

        val maxQtyLimit = maxOrderQtyForItem(next.displayName, next.itemId)
        val safeInvCap = ItemStackLimits.maxSafeBuyUnitsForFreeSlots(
            freeSlots = freeInventorySlotsProvider(),
            itemName = next.displayName,
            itemId = next.itemId,
            reservedSlotsForPendingBuys = reservedBuySlots,
        )
        val invCappedQty = minOf(maxQtyLimit, next.recommendedQuantity.coerceAtLeast(0), safeInvCap)
        val budgetHeadroomQty = sizedQtyWithHeadroom(invCappedQty, next.entryBuyPrice, effectiveBudget)
        val dailyCapQty = sizedQtyWithHeadroom(invCappedQty, next.entryBuyPrice, remainingDaily)
        val exposureHeadroomQty = if (exposureCapital != null) {
            val maxPct = maxSingleItemPursePercentProvider().coerceIn(5.0, 100.0)
            val slug = GuiBazaarMarketSource.normalizeItemId(next.displayName)
            val existingCoins = (activeOrderCoinsByItem[slug] ?: 0.0) + unlistedHeldCoinsFor(slug)
            val remainingExposure = (exposureCapital * (maxPct / 100.0) - existingCoins).coerceAtLeast(0.0)
            sizedQtyWithHeadroom(invCappedQty, next.entryBuyPrice, remainingExposure)
        } else {
            invCappedQty
        }
        val cappedQty = minOf(invCappedQty, budgetHeadroomQty, dailyCapQty, exposureHeadroomQty)
        val orderCost = next.entryBuyPrice * cappedQty
        lastBuyCapitalLimiter = when {
            exposureHeadroomQty < minOf(invCappedQty, budgetHeadroomQty, dailyCapQty) ->
                "Single-item exposure (${maxSingleItemPursePercentProvider().toInt()}%)"
            dailyCapQty < minOf(invCappedQty, budgetHeadroomQty) -> "Daily limit"
            budgetHeadroomQty < invCappedQty ->
                if (availablePurse != null && availablePurse < configuredMaxOrderBudget) "Spendable purse"
                else "Max order budget"
            safeInvCap < next.recommendedQuantity -> "Inventory slot headroom"
            else -> next.sizingLimiter.ifBlank { "Liquidity / flow" }
        }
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
            lastBuyCapitalLimiter = "Daily limit"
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
        }
        lastProgressAtMs = now
        submitSent = false
        confirmClicked = false
        openedBzCommandSent = false
        pendingCancelOrder = null
        pendingCancelDecision = null
        activeSellPartialRightClick = false
        customSellPriceSubmitted = false
        customSellPriceAttempts = 0
        customSellPriceClicks = 0
        customSellPriceFirstClickAtMs = 0L
        customSellPriceLastClickAtMs = 0L
        buyPriceClickCount = 0
        buyPriceFirstClickAtMs = 0L
        buyPriceLastClickAtMs = 0L
        buyQtyClickCount = 0
        buyQtyFirstClickAtMs = 0L
        buyQtyLastClickAtMs = 0L
        expectedExitSellPrice = null
        lastMessage = summary

        if (autoNextMode == AutomationMode.MANAGE_ORDERS) {
            if (pendingPartialClaimAndCancel != null) {
                return AutomationAction.None
            }

            // 1-2. Inventory-First Priority Queue (pending claims/refunds + live held flip items).
            tryStartNextInventorySell(now, currentScreen)?.let { return it }
            if (mode == AutomationMode.SELL_THEM_OFF) {
                val hasUnclaimedFilledBuy = lastManageOrdersActiveOrders.any {
                    it.isFilled && it.side.equals("BUY", ignoreCase = true)
                }
                if (hasUnclaimedFilledBuy) {
                    backoffUntilMs = now + cooldownBackoffMs
                    lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
                    lastMessage = "Sell-off waiting for unclaimed filled BUY order(s)"
                    return AutomationAction.None
                }
                val srvLimit = serverOrderLimit
                val hasPendingOrHeldSell = pendingSellItems.any { canSellItem(it.itemName) } ||
                    !heldSellItemProvider()?.trim().isNullOrEmpty()
                if (srvLimit != null && activeOrdersCount >= srvLimit && hasPendingOrHeldSell) {
                    backoffUntilMs = now + cooldownBackoffMs
                    lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
                    lastMessage = "Sell-off waiting for open Bazaar order slot ($activeOrdersCount/$srvLimit)"
                    return AutomationAction.None
                }
                val openNonBlacklistedSells = lastManageOrdersActiveOrders.filter {
                    it.side.equals("SELL", ignoreCase = true) && !isItemBlacklistedProvider(it.itemName)
                }
                val hasOpenBuy = lastManageOrdersActiveOrders.any { it.side.equals("BUY", ignoreCase = true) }
                val hasCoinsToClaim = currentScreen?.claimAllCoinsHasCoins == true
                val hasDeferredSellItem = hasActionableInventorySell(now) || hasDeferredDepthInventorySell(now)
                val hasRecentPendingPlacement = recentConfirmedPlacements.any { now - it.confirmedAtMs < RECENT_PLACEMENT_GRACE_MS }
                val hasConfirmSuppressed = confirmSellSuppressedUntilMs.values.any { it > now }
                if (hasConfirmSuppressed && openNonBlacklistedSells.isEmpty() && !hasOpenBuy && !hasCoinsToClaim && !hasDeferredSellItem) {
                    val nextExpiry = confirmSellSuppressedUntilMs.values.filter { it > now }.minOrNull()
                    val cappedExpiry = minOf(nextExpiry ?: (now + cooldownBackoffMs), now + 30_000L)
                    backoffUntilMs = maxOf(now + 1_000L, cappedExpiry)
                    lastProgressAtMs = maxOf(lastProgressAtMs, backoffUntilMs)
                    lastMessage = "Finish selling: waiting for confirm-suppressed item to retry"
                    return AutomationAction.None
                }
                if (openNonBlacklistedSells.isNotEmpty() || hasOpenBuy || hasCoinsToClaim || hasDeferredSellItem || hasRecentPendingPlacement || hasConfirmSuppressed) {
                    val underwaterCount = if (sellOffIgnoreStopLoss) {
                        0
                    } else {
                        openNonBlacklistedSells.count { orderJournal.underwaterSinceMs(it.itemName) != null }
                    }
                    val waitMs = if (thinkPauseEnabledProvider()) {
                        nextThinkPauseMs().coerceAtLeast(1_000L)
                    } else {
                        cooldownBackoffMs.coerceAtLeast(1_000L)
                    }
                    thinkUntilMs = now + waitMs
                    lastProgressAtMs = maxOf(lastProgressAtMs, thinkUntilMs)
                    lastMessage = when {
                        hasCoinsToClaim -> "Finish selling: claiming remaining coins to purse"
                        openNonBlacklistedSells.isNotEmpty() && underwaterCount > 0 ->
                            "Finish selling: managing ${openNonBlacklistedSells.size} open SELL offer(s) ($underwaterCount held by stop-loss)"
                        openNonBlacklistedSells.isNotEmpty() ->
                            "Finish selling: managing ${openNonBlacklistedSells.size} open SELL offer(s)"
                        hasOpenBuy -> "Finish selling: clearing remaining BUY order(s)"
                        hasRecentPendingPlacement -> "Finish selling: waiting for newly placed SELL offer to appear"
                        else -> "Finish selling: waiting for fresh market depth to list held item(s)"
                    }
                    return AutomationAction.None
                }
                val hasStopLossHeld = stopLossHeldUntilMs.values.any { it > now } ||
                    pendingSellItems.any { isStopLossHeld(it.itemName, now) }
                return if (hasStopLossHeld) {
                    finish("$FINISH_SELLING_COMPLETE_PREFIX (held by stop-loss)")
                } else {
                    finish("$FINISH_SELLING_COMPLETE_PREFIX — all coins claimed to purse")
                }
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
                        !orderTracker.isEntrySuppressed("BUY", req.itemName, now) &&
                        !isDailyLimitChatActive(now) &&
                        remainingDaily > 0.0 &&
                        (!requireLivePurseProvider() || livePurse != null)
                    if (canRelist) {
                        val reqSlug = GuiBazaarMarketSource.normalizeItemId(req.itemName)
                        val excludedIds = LinkedHashSet<String>(activeOrderItemIds)
                        for (pending in pendingSellItems) {
                            excludedIds.add(GuiBazaarMarketSource.normalizeItemId(pending.itemName))
                        }
                        val availablePurse = effectiveAvailablePurse(now)
                        val effectiveBudget = availablePurse?.let { min(maxOrderBudgetProvider(), it) } ?: maxOrderBudgetProvider()
                        val exposureCapital = effectiveExposureCapital(livePurse)
                        val maxPrice = maxPricePerItemProvider().takeIf { it.isFinite() && it > 0.0 }
                        val reservedBuySlots = computeReservedBuySlots(now)
                        val portfolio = autoPortfolioProvider?.invoke(excludedIds).orEmpty()
                        val refreshed = portfolio.firstOrNull { cand ->
                            cand.itemId.equals(reqSlug, ignoreCase = true) ||
                                GuiBazaarMarketSource.normalizeItemId(cand.displayName) == reqSlug
                        }
                        val bestAlternative = portfolio.firstOrNull { cand ->
                            val candSlug = GuiBazaarMarketSource.normalizeItemId(cand.displayName)
                            candSlug != reqSlug && isCandidateBuyable(
                                candidate = cand,
                                excludedIds = excludedIds,
                                effectiveBudget = effectiveBudget,
                                remainingDaily = remainingDaily,
                                exposureCapital = exposureCapital,
                                maxPrice = maxPrice,
                                livePurse = livePurse,
                                reservedBuySlots = reservedBuySlots,
                                now = now,
                            )
                        }
                        val beatenByBetterAlternative = refreshed != null &&
                            bestAlternative != null &&
                            refreshed.score > 0.0 &&
                            bestAlternative.score > refreshed.score * 1.10
                        if (beatenByBetterAlternative) {
                            lastMessage = "Skipped relist of ${req.itemName}: rotating to stronger flip ${bestAlternative.displayName}"
                        } else if (refreshed != null &&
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
                                if (isBlockedByHeldPosition(refreshed.displayName, reqSlug, effectiveBudget, now)) {
                                    lastMessage = "Skipped relist of ${req.itemName}: already holding inventory position"
                                } else {
                                    val maxQtyLimit = maxOrderQtyForItem(refreshed.displayName, refreshed.itemId)
                                    val safeInvCap = ItemStackLimits.maxSafeBuyUnitsForFreeSlots(
                                        freeSlots = freeInventorySlotsProvider(),
                                        itemName = refreshed.displayName,
                                        itemId = refreshed.itemId,
                                        reservedSlotsForPendingBuys = reservedBuySlots,
                                    )
                                    val invCap = minOf(min(req.quantity, refreshed.recommendedQuantity), safeInvCap)
                                    val budgetCap = sizedQtyWithHeadroom(invCap, effectiveEntryBuy, effectiveBudget)
                                    val dailyCap = sizedQtyWithHeadroom(invCap, effectiveEntryBuy, remainingDaily)
                                    val exposureCap = if (exposureCapital != null) {
                                        val maxPct = maxSingleItemPursePercentProvider().coerceIn(5.0, 100.0)
                                        val existingCoins = (activeOrderCoinsByItem[reqSlug] ?: 0.0) + unlistedHeldCoinsFor(reqSlug)
                                        val remainingExposure = (exposureCapital * (maxPct / 100.0) - existingCoins).coerceAtLeast(0.0)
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
                                    lastMessage = "Skipped relist of ${req.itemName}: flip no longer passes profit/budget checks"
                                }
                            } else {
                                lastMessage = "Skipped relist of ${req.itemName}: flip no longer passes profit/budget checks"
                            }
                        } else {
                            lastMessage = "Skipped relist of ${req.itemName}: flip no longer passes profit/budget checks"
                        }
                    } else if (staleData) {
                        lastMessage = "Paused: market data stale"
                    }
                }
            }

            // 4. Place new BUY order when slots/purse/exposure/freshness allow (blocked while urgent buy fill awaits claim).
            val maxOrders = effectiveMaxOrdersForNewBuy(now)
            if (urgentFillPending) {
                lastBuyCapitalLimiter = "Claiming filled BUY"
            } else if (lastManageOrdersGridOverflowed) {
                lastBuyCapitalLimiter = "Manage Orders grid full (4 rows)"
            } else if (activeOrdersCount >= maxOrders) {
                lastBuyCapitalLimiter = "Order slots ($activeOrdersCount/$maxOrders)"
            } else {
                if (marketDataStaleProvider()) {
                    lastBuyCapitalLimiter = "Market data stale"
                    lastMessage = "Paused: market data stale"
                    backoffUntilMs = now + cooldownBackoffMs
                    return AutomationAction.None
                }
                if (isDailyLimitChatActive(now) || dailyLimitRemainingProvider() <= 0.0) {
                    val today = utcDateString(now)
                    lastBuyCapitalLimiter = "Daily limit"
                    lastMessage = "Daily Bazaar limit reached"
                    if (dailyLimitAlertSentUtcDate != today) {
                        dailyLimitAlertSentUtcDate = today
                        onNotification("ALERT", "Paused: Daily Bazaar limit reached")
                    }
                    backoffUntilMs = now + cooldownBackoffMs
                    return AutomationAction.None
                }
                if (requireLivePurseProvider() && livePurseProvider() == null) {
                    lastBuyCapitalLimiter = "No live purse"
                    lastMessage = "Paused: live scoreboard purse unavailable"
                    backoffUntilMs = now + cooldownBackoffMs
                    return AutomationAction.None
                }
                tryStartNextBuyOrder(now, currentScreen)?.let { return it }
            }

            // 5. Idle-only Natural AFK Break (optional) or THINKING pause (no pending sells, claims, cancels, or queued orders).
            val naturalBreakMs = humanizedPacer.pollBreakDurationMs(now, naturalBreaksEnabledProvider())
            if (naturalBreakMs > 0L) {
                thinkUntilMs = now + naturalBreakMs
                lastProgressAtMs = maxOf(lastProgressAtMs, thinkUntilMs)
                lastMessage = "Natural break (${(naturalBreakMs + 999L) / 1_000L}s)"
                return AutomationAction.None
            }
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
        clearTransientFlowState(clearIdleSession = true)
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
        if (action is AutomationAction.TypeSignAndSubmit) {
            nullScreenSinceMs = 0L
            lastSignActivityAtMs = now
        }
        nextActionDelayMs = humanizedPacer.jitteredDelayMs(
            baseDelayMs = actionDelayMsProvider(),
            flipSpeed = flipSpeedProvider(),
            enabled = humanizedPacingEnabledProvider(),
        )
        if (advanceProgress) {
            lastProgressAtMs = now
        }
        return action
    }
}
