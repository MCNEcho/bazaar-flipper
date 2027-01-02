package com.bazaarflipper.client

import com.bazaarflipper.BazaarFlipperClient
import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.config.ChangelogCatalog
import com.bazaarflipper.config.FancyMenuWarning
import com.bazaarflipper.config.FancyMenuWarningGate
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.config.RiskAgreement
import com.bazaarflipper.config.RiskAgreementGate
import com.bazaarflipper.engine.EssenceItems
import com.bazaarflipper.config.storage.SecretsStore
import com.bazaarflipper.engine.FilterRejectionReason
import com.bazaarflipper.engine.FlipAnalysis
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.engine.HourlyProfitPrediction
import com.bazaarflipper.engine.ProfitEstimator
import com.bazaarflipper.engine.UnstackableItems
import com.bazaarflipper.market.BaselineFetchTarget
import com.bazaarflipper.market.CoflnetBazaarSource
import com.bazaarflipper.market.GuiBazaarMarketSource
import com.bazaarflipper.market.HistoricalPriceBaselineCache
import com.bazaarflipper.market.HybridMarketSource
import com.bazaarflipper.market.HypixelBazaarApiSource
import com.bazaarflipper.market.MarketPulseTracker
import com.bazaarflipper.profit.CsvExportResult
import com.bazaarflipper.profit.ProfitCsvExporter
import com.bazaarflipper.profit.RealizedProfitLedger
import com.bazaarflipper.telemetry.DiscordWebhookNotifier
import com.bazaarflipper.telemetry.GitHubUpdateChecker
import com.bazaarflipper.telemetry.ModTelemetry
import com.bazaarflipper.telemetry.SupportBundleExporter
import com.bazaarflipper.telemetry.SupportBundleInput
import com.bazaarflipper.telemetry.SupportBundleResult
import com.bazaarflipper.config.model.HudLayoutConfig
import com.bazaarflipper.ui.FlipHudOverlay
import com.bazaarflipper.ui.compat.CornerStyle
import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.compat.McScreenAdapter
import com.bazaarflipper.ui.screens.ChangelogScreen
import com.bazaarflipper.ui.screens.FancyMenuWarningScreen
import com.bazaarflipper.ui.screens.HudEditorScreen
import com.bazaarflipper.ui.screens.ModernSettingsScreen
import com.bazaarflipper.ui.screens.RiskAgreementScreen
import com.bazaarflipper.ui.screens.ThemeEditorScreen
import com.bazaarflipper.ui.theme.ThemeManager
import com.bazaarflipper.ui.theme.ThemePalette
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.market.MarketSnapshot
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.InputQuirks
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ContainerInput
import java.nio.file.Path
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference

object BazaarClientController {
    private const val GUI_SETTLE_TICKS = 2

    private val analysisRef = AtomicReference<FlipAnalysis?>(null)

    private lateinit var configPath: Path
    private var ledgerPath: Path? = null
    private var themeManager: ThemeManager = ThemeManager()
    private lateinit var guiSource: GuiBazaarMarketSource
    private lateinit var bazaarApiSource: HypixelBazaarApiSource
    private var coflnetSource: CoflnetBazaarSource? = null
    private lateinit var hybridSource: HybridMarketSource

    val profitLedger = RealizedProfitLedger()
    val marketPulseTracker = MarketPulseTracker()
    val secretsStore = SecretsStore()
    val autoUnwindGuard = SessionAutoUnwindGuard()
    val autoRecovery = AutoRecoveryManager()
    val anomalyDetector = LimboAndAnomalyDetector()
    val historicalBaselines = HistoricalPriceBaselineCache(
        onLog = { level, msg ->
            if (level == "WARN" || level == "ERROR") ModTelemetry.warn("history", msg)
            else ModTelemetry.debug("history", msg)
        },
    )
    val discordWebhook = DiscordWebhookNotifier(
        webhookUrlProvider = { secretsStore.discordWebhookUrl() },
        alertsEnabledProvider = { BazaarFlipperClient.config.discordWebhookAlertsEnabled },
        hourlySummaryEnabledProvider = { BazaarFlipperClient.config.discordHourlySummaryEnabled },
        modVersionProvider = { BazaarFlipperClient.modVersion },
        onLog = { level, msg ->
            if (level == "WARN" || level == "ERROR") ModTelemetry.warn("webhook", msg)
            else ModTelemetry.debug("webhook", msg)
        },
    )
    val updateChecker = GitHubUpdateChecker(
        currentVersionProvider = { BazaarFlipperClient.modVersion },
        enabledProvider = { BazaarFlipperClient.config.updateCheckEnabled },
        onLog = { level, msg ->
            if (level == "INFO") ModTelemetry.info("update", msg)
            else ModTelemetry.debug("update", msg)
        },
    )

    @Volatile
    private var lastHourlyWebhookAtMs: Long = 0L

    @Volatile
    private var transferPauseStartedAtMs: Long = 0L

    private const val HOURLY_WEBHOOK_INTERVAL_MS = 3_600_000L
    private const val WORLD_TRANSFER_GRACE_MS = 10_000L

    @Volatile
    private var lastProcessedApiUpdatedMs: Long = 0L

    @Volatile
    private var outdatedOrdersRef: List<OutbidStatus> = emptyList()

    private val lastOutbidAlertMap = LinkedHashMap<String, Pair<Double, Long>>()
    private val outbidAlertLock = Any()
    private val pendingChatAlerts = ConcurrentLinkedQueue<String>()
    private val coflnetPriorityHints = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val COFLNET_HINT_TTL_MS = 120_000L
    private const val PAUSE_ALERT_SOUND_COOLDOWN_MS = 10_000L

    @Volatile
    private var lastPauseAlertSoundAtMs: Long = 0L

    @Volatile
    private var pendingPauseAlertSound: Boolean = false

    @Volatile
    private var pendingCoflnetOutbidWake: Boolean = false

    @Volatile
    private var pendingBackgroundOutbidWake: Boolean = false

    private var wasInWorld: Boolean = false

    @Volatile
    private var welcomeHintShownThisSession: Boolean = false

    @Volatile
    private var changelogHintShownThisSession: Boolean = false

    private lateinit var toggleHudKey: KeyMapping
    private lateinit var emergencyStopKey: KeyMapping
    private lateinit var openSettingsKey: KeyMapping
    private lateinit var toggleFlippingKey: KeyMapping
    private lateinit var pauseFlippingKey: KeyMapping
    private lateinit var openHudEditorKey: KeyMapping
    private lateinit var toggleNoRenderKey: KeyMapping

    private var registered = false

    @Volatile
    private var pendingOpenSettings = false

    @Volatile
    private var pendingOpenHudEditor = false

    @Volatile
    private var pendingOpenRiskAgreement = false

    @Volatile
    private var pendingOpenFancyMenuWarning = false

    @Volatile
    private var pendingOpenChangelog = false

    @Volatile
    private var pendingCloseScreenForLagHop = false

    @Volatile
    private var autoRecoveryOffHintSent = false

    private val riskAgreementGate = RiskAgreementGate()
    private val fancyMenuWarningGate = FancyMenuWarningGate()

    @Volatile
    private var cachedLivePurse: Double? = null

    @Volatile
    private var cachedFreeSlots: Int = UnstackableItems.MAIN_INVENTORY_SIZE

    @Volatile
    private var cachedHeldSellItems: List<String> = emptyList()

    private var savedPauseOnLostFocus: Boolean? = null
    private var lastFeedFingerprint: ScreenFingerprint? = null
    private var lastIngestedFingerprint: ScreenFingerprint? = null
    private var settleTicks = 0

    val automation: BazaarAutomationEngine = BazaarAutomationEngine(
        actionDelayMsProvider = { BazaarFlipperClient.config.effectiveActionDelayMs },
        maxOrderBudgetProvider = { BazaarFlipperClient.config.maxOrderBudgetCoins },
        maxActiveOrdersProvider = { BazaarFlipperClient.config.effectiveMaxActiveOrders },
        navigationModeProvider = { BazaarFlipperClient.config.bazaarNavigationMode },
        livePurseProvider = { cachedLivePurse },
        portfolioCapitalProvider = { totalPortfolioCapital() },
        requireLivePurseProvider = { BazaarFlipperClient.config.requireLivePurseForAutoBuy },
        requireVerifiedBazaarCatalogProvider = { BazaarFlipperClient.config.requireVerifiedBazaarCatalog },
        excludeGardenMutationsProvider = { BazaarFlipperClient.config.excludeGardenMutations },
        freeInventorySlotsProvider = { cachedFreeSlots },
        confirmTolerancePercentProvider = { BazaarFlipperClient.config.confirmPriceTolerancePercent },
        minOrderAgeBeforeCancelSecProvider = { BazaarFlipperClient.config.minOrderAgeBeforeCancelSec },
        outbidRelistCooldownSecProvider = { BazaarFlipperClient.config.outbidRelistCooldownSec },
        thinkPauseEnabledProvider = { BazaarFlipperClient.config.thinkPauseEnabled },
        thinkPauseRangeMsProvider = {
            val s = BazaarFlipperClient.config.flipSpeed
            s.thinkPauseMinMs..s.thinkPauseMaxMs
        },
        humanizedPacingEnabledProvider = { BazaarFlipperClient.config.humanizedPacingEnabled },
        flipSpeedProvider = { BazaarFlipperClient.config.flipSpeed },
        flipStyleProvider = { BazaarFlipperClient.config.flipStyle },
        naturalBreaksEnabledProvider = { BazaarFlipperClient.config.naturalBreaksEnabled },
        purseFloorReserveCoinsProvider = { BazaarFlipperClient.config.purseFloorReserveCoins },
        heldLedgerPositionsProvider = { profitLedger.heldPositionCosts() },
        orderCancelMinutesPerMillionProvider = { BazaarFlipperClient.config.orderCancelMinutesPerMillion },
        cancelSuppressSecProvider = { BazaarFlipperClient.config.cancelSuppressSec },
        marketTopPriceProvider = { side, itemName ->
            val staleThreshold = BazaarFlipperClient.appConfig.dataSource.staleDataThresholdSec
            val q = if (::hybridSource.isInitialized) {
                hybridSource.latestFreshQuote(itemName, staleThresholdSec = staleThreshold)
            } else {
                null
            }
            if (q == null) null else if (side.equals("BUY", ignoreCase = true)) q.buyOrderPrice else q.sellOfferPrice
        },
        marketQuoteProvider = { itemName ->
            val staleThreshold = BazaarFlipperClient.appConfig.dataSource.staleDataThresholdSec
            if (::hybridSource.isInitialized) {
                hybridSource.latestFreshQuote(itemName, staleThresholdSec = staleThreshold)
            } else {
                null
            }
        },
        heldSellItemProvider = { cachedHeldSellItems.firstOrNull() },
        heldSellItemsProvider = { cachedHeldSellItems },
        dailyLimitRemainingProvider = {
            profitLedger.dailyLimitRemainingCoins(BazaarFlipperClient.config.dailyBazaarLimitCoins)
        },
        taxRateProvider = { BazaarFlipperClient.config.effectiveTaxRate },
        taxTierProvider = { BazaarFlipperClient.config.bazaarFlipperUpgrade },
        budgetFractionOfPurseProvider = { BazaarFlipperClient.config.budgetFractionOfPurse },
        dynamicSlotScalingEnabledProvider = { BazaarFlipperClient.config.dynamicSlotScalingEnabled },
        earlyPartialBuyHarvestEnabledProvider = { BazaarFlipperClient.config.earlyPartialBuyHarvestEnabled },
        partialHarvestMinCoinsProvider = { BazaarFlipperClient.config.partialHarvestMinCoins },
        timedStopLossEscapeMinutesProvider = { BazaarFlipperClient.config.timedStopLossEscapeMinutes },
        maxSessionStopLossCoinsProvider = { BazaarFlipperClient.config.maxSessionStopLossCoins },
        baselineReadyProvider = { candidate ->
            val cfg = BazaarFlipperClient.config
            if (!cfg.spikeRejectionEnabled) {
                true
            } else if (historicalBaselines.hasBaselineOrExhausted(candidate.itemId)) {
                true
            } else {
                historicalBaselines.requestRefreshTargets(
                    targets = listOf(
                        BaselineFetchTarget(
                            canonicalId = candidate.itemId,
                            coflnetTag = candidate.rawProductId ?: candidate.itemId,
                        ),
                    ),
                    coflnetBaseUrl = cfg.coflnetApiBaseUrl,
                    onUpdated = { recomputeAnalysis() },
                )
                false
            }
        },
        suppressServerSafetyProvider = { autoRecovery.isSuppressingSafetyPauses() },
        onServerSafetyPause = { reason ->
            val cfg = BazaarFlipperClient.config
            val nowSafetyMs = System.currentTimeMillis()
            if (AutoRecoveryManager.isRecoverableSafetyPause(reason)) {
                anomalyDetector.onExpectedServerWarp(nowSafetyMs)
            }
            val isLimbo = AutoRecoveryManager.isLimboReason(reason)
            if (isLimbo) {
                ModTelemetry.warn("safety", "Limbo detected ($reason)")
                if (cfg.alertOnAutomationPause) {
                    if (nowSafetyMs - lastPauseAlertSoundAtMs >= PAUSE_ALERT_SOUND_COOLDOWN_MS) {
                        lastPauseAlertSoundAtMs = nowSafetyMs
                        pendingPauseAlertSound = true
                    }
                }
            }
            when (
                val act = autoRecovery.onSafetyPause(
                    reason = reason,
                    enabled = cfg.autoRecoveryEnabled,
                    delaySec = cfg.autoRecoveryDelaySec,
                    maxRetries = cfg.autoRecoveryMaxRetries,
                )
            ) {
                is RecoveryAction.Scheduled -> {
                    transferPauseStartedAtMs = 0L
                    val msg = if (isLimbo) {
                        "Limbo detected — running /prototype -> /play skyblock -> /warp home in ${act.waitSeconds}s (attempt ${act.attempt}/${act.maxRetries})"
                    } else {
                        "Auto-recovery scheduled in ${act.waitSeconds}s (attempt ${act.attempt}/${act.maxRetries}) after: ${act.reason}"
                    }
                    if (isLimbo) ModTelemetry.warn("recovery", msg) else ModTelemetry.info("recovery", msg)
                    pendingChatAlerts.add(msg)
                    discordWebhook.notifyAutoRecovery(
                        if (isLimbo) "Limbo Recovery Scheduled" else "Scheduled",
                        msg,
                        isError = false,
                    )
                }
                is RecoveryAction.GiveUp -> {
                    transferPauseStartedAtMs = 0L
                    ModTelemetry.warn("recovery", act.reason)
                    pendingChatAlerts.add(act.reason)
                    if (cfg.alertOnAutomationPause) {
                        val soundNow = System.currentTimeMillis()
                        if (soundNow - lastPauseAlertSoundAtMs >= PAUSE_ALERT_SOUND_COOLDOWN_MS) {
                            lastPauseAlertSoundAtMs = soundNow
                            pendingPauseAlertSound = true
                        }
                    }
                    discordWebhook.notifyAutoRecovery("Gave Up", act.reason, isError = true)
                }
                else -> {
                    if (!cfg.autoRecoveryEnabled && AutoRecoveryManager.isRecoverableSafetyPause(reason) && !autoRecoveryOffHintSent) {
                        autoRecoveryOffHintSent = true
                        pendingChatAlerts.add(
                            "Auto-Recovery is OFF — enable it in Settings -> Orders & Profit -> Unattended to auto-resume after reboots/kicks, or press [P] to resume.",
                        )
                    }
                }
            }
        },
        onServerTooLaggy = { reason ->
            val cfg = BazaarFlipperClient.config
            pendingCloseScreenForLagHop = true
            when (
                val act = autoRecovery.onServerTooLaggy(
                    reason = reason,
                    enabled = cfg.autoRecoveryEnabled,
                    maxRetries = cfg.autoRecoveryMaxRetries,
                )
            ) {
                is RecoveryAction.Scheduled -> {
                    transferPauseStartedAtMs = 0L
                    anomalyDetector.onExpectedServerWarp(System.currentTimeMillis())
                    val msg = "Bazaar lobby too laggy — warping /warp home -> /hub in ${act.waitSeconds}s (attempt ${act.attempt}/${act.maxRetries})"
                    ModTelemetry.warn("recovery", msg)
                    pendingChatAlerts.add(msg)
                    discordWebhook.notifyAutoRecovery("Lag Lobby-Hop", msg, isError = false)
                }
                is RecoveryAction.GiveUp -> {
                    transferPauseStartedAtMs = 0L
                    ModTelemetry.warn("recovery", act.reason)
                    pendingChatAlerts.add(act.reason)
                    if (cfg.alertOnAutomationPause) {
                        val soundNow = System.currentTimeMillis()
                        if (soundNow - lastPauseAlertSoundAtMs >= PAUSE_ALERT_SOUND_COOLDOWN_MS) {
                            lastPauseAlertSoundAtMs = soundNow
                            pendingPauseAlertSound = true
                        }
                    }
                    discordWebhook.notifyAutoRecovery("Gave Up", act.reason, isError = true)
                }
                else -> {
                    if (!cfg.autoRecoveryEnabled && !autoRecoveryOffHintSent) {
                        autoRecoveryOffHintSent = true
                        val offMsg = "Bazaar lobby is too laggy (Auto-Recovery is OFF) — switch lobbies manually and press [P] to resume, or enable Auto-Recovery in Settings."
                        pendingChatAlerts.add(offMsg)
                        if (cfg.alertOnAutomationPause) {
                            val soundNow = System.currentTimeMillis()
                            if (soundNow - lastPauseAlertSoundAtMs >= PAUSE_ALERT_SOUND_COOLDOWN_MS) {
                                lastPauseAlertSoundAtMs = soundNow
                                pendingPauseAlertSound = true
                            }
                        }
                        val profitSnap = profitLedger.snapshot(cfg.dailyBazaarLimitCoins)
                        discordWebhook.notifyAlertPause(
                            reason = offMsg,
                            activeOrders = automation.activeOrdersCount,
                            sessionProfitText = formatSignedCompact(profitSnap.sessionRealizedProfit),
                        )
                    }
                }
            }
        },
        onStuckMenuOpenRecovery = { reason ->
            val cfg = BazaarFlipperClient.config
            when (
                val act = autoRecovery.onServerTooLaggy(
                    reason = reason,
                    enabled = cfg.autoRecoveryEnabled,
                    maxRetries = cfg.autoRecoveryMaxRetries,
                )
            ) {
                is RecoveryAction.Scheduled -> {
                    transferPauseStartedAtMs = 0L
                    pendingCloseScreenForLagHop = true
                    anomalyDetector.onExpectedServerWarp(System.currentTimeMillis())
                    val msg = "Bazaar menu unresponsive ($reason) — warping /warp home -> /hub in ${act.waitSeconds}s (attempt ${act.attempt}/${act.maxRetries})"
                    ModTelemetry.warn("recovery", msg)
                    pendingChatAlerts.add(msg)
                    discordWebhook.notifyAutoRecovery("Frozen Lobby Recovery", msg, isError = false)
                    true
                }
                is RecoveryAction.GiveUp -> {
                    transferPauseStartedAtMs = 0L
                    ModTelemetry.warn("recovery", act.reason)
                    pendingChatAlerts.add(act.reason)
                    discordWebhook.notifyAutoRecovery("Gave Up", act.reason, isError = true)
                    false
                }
                else -> false
            }
        },
        maxRelistLossPercentProvider = { BazaarFlipperClient.config.maxRelistLossPercent },
        maxActiveOrdersPerItemProvider = { BazaarFlipperClient.config.maxActiveOrdersPerItem },
        maxSingleItemPursePercentProvider = { BazaarFlipperClient.config.maxSingleItemPursePercent },
        maxPricePerItemProvider = { BazaarFlipperClient.config.maxPricePerItem },
        orderSizeLimitProvider = { BazaarFlipperClient.config.orderSizeLimit },
        marketDataStaleProvider = {
            if (!::hybridSource.isInitialized) {
                true
            } else {
                hybridSource.isMarketDataStale(
                    staleThresholdSec = BazaarFlipperClient.appConfig.dataSource.staleDataThresholdSec,
                )
            }
        },
        itemQuoteFreshProvider = { itemName ->
            if (!::hybridSource.isInitialized) {
                false
            } else {
                hybridSource.latestFreshQuote(
                    itemName = itemName,
                    staleThresholdSec = BazaarFlipperClient.appConfig.dataSource.staleDataThresholdSec,
                ) != null
            }
        },
        itemCostBasisProvider = { name -> profitLedger.positionFor(name)?.averageUnitCost },
        isItemBlacklistedProvider = { name -> isItemBlacklisted(name) },
        inventoryItemCountProvider = { name -> countInventoryItems(Minecraft.getInstance(), name) },
        onNotification = { level, msg ->
            when (level) {
                "ALERT" -> {
                    ModTelemetry.warn("auto", msg)
                    val cfg = BazaarFlipperClient.config
                    if (cfg.alertOnAutomationPause) {
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastPauseAlertSoundAtMs >= PAUSE_ALERT_SOUND_COOLDOWN_MS) {
                            lastPauseAlertSoundAtMs = nowMs
                            pendingPauseAlertSound = true
                        }
                    }
                    val profitSnap = profitLedger.snapshot(cfg.dailyBazaarLimitCoins)
                    discordWebhook.notifyAlertPause(
                        reason = msg,
                        activeOrders = automation.activeOrdersCount,
                        sessionProfitText = formatSignedCompact(profitSnap.sessionRealizedProfit),
                    )
                }
                "WARN", "ERROR" -> ModTelemetry.warn("auto", msg)
                else -> ModTelemetry.info("auto", msg)
            }
            Minecraft.getInstance().player?.sendSystemMessage(Component.literal("[BazaarFlipper] $msg"))
        },
        onDiagnosticLog = { level, msg ->
            when (level) {
                "WARN", "ERROR" -> ModTelemetry.warn("auto", msg)
                "DEBUG" -> ModTelemetry.debug("auto", msg)
                else -> ModTelemetry.info("auto", msg)
            }
        },
        onTradeVolumeRecorded = { coins ->
            profitLedger.recordTradeVolume(coins)
            saveLedgerQuietly()
        },
        onTradeVolumeReverted = { coins ->
            profitLedger.revertTradeVolume(coins)
            saveLedgerQuietly()
        },
        onOrderClaimed = { side, itemName, qty, totalCoins, unitPrice ->
            if (side.equals("BUY", ignoreCase = true)) {
                profitLedger.recordBuyFillWithTotalCoins(itemName, qty, totalCoins, countDailyVolume = false)
            } else {
                profitLedger.recordSellFillNetProceeds(
                    itemName = itemName,
                    quantity = qty,
                    netProceedsCoins = totalCoins,
                    grossUnitPrice = unitPrice,
                    taxRate = BazaarFlipperClient.config.effectiveTaxRate,
                    countDailyVolume = false,
                )
            }
            saveLedgerQuietly()
            recomputeAnalysis()
        },
        onInstantSold = { itemName, qty, totalCoins ->
            profitLedger.recordInstantSell(
                itemName = itemName,
                quantity = qty,
                totalCoins = totalCoins,
                countDailyVolume = true,
                activeEscrowedSellQty = automation.activeEscrowedSellQuantity(itemName),
            )
            saveLedgerQuietly()
            recomputeAnalysis()
        },
        onPositionCleared = { itemName ->
            if (profitLedger.clearPosition(itemName)) {
                saveLedgerQuietly()
            }
        },
    )

    fun latestAnalysis(): FlipAnalysis? = analysisRef.get()

    fun latestPrediction(): HourlyProfitPrediction {
        val cfg = BazaarFlipperClient.config
        val candidates = analysisRef.get()?.passingCandidates.orEmpty()
        return ProfitEstimator.predict(
            candidates = candidates,
            config = cfg,
            livePurse = cachedLivePurse,
            dailyLimitRemainingCoins = profitLedger.dailyLimitRemainingCoins(BazaarFlipperClient.config.dailyBazaarLimitCoins),
            freeInventorySlots = cachedFreeSlots,
        )
    }

    fun freeInventorySlots(): Int = cachedFreeSlots

    fun activeThemePalette(): ThemePalette =
        themeManager.resolveActive(
            themeId = BazaarFlipperClient.appConfig.appearance.themeId,
            backgroundOpacity = BazaarFlipperClient.appConfig.appearance.backgroundOpacity,
        )

    fun isPaused(): Boolean = automation.isPaused()

    fun requestOpenSettings() {
        pendingOpenSettings = true
    }

    fun requestOpenHudEditor() {
        pendingOpenHudEditor = true
    }

    fun toggleFlippingFromAnyScreen(client: Minecraft) {
        toggleFlipping(client)
    }

    fun togglePauseFromAnyScreen(client: Minecraft) {
        if (!automation.isRunning()) return
        // Pressing P during active auto-recovery cancels recovery and keeps flipping safely user-paused.
        if (autoRecovery.isActive()) {
            autoRecovery.reset(clearAttempts = true)
            anomalyDetector.resetForPauseOrResume()
            transferPauseStartedAtMs = 0L
            automation.markUserPaused("Auto-recovery cancelled by user")
            val msg = "Auto-recovery cancelled (flipping remains paused; press P again to resume)."
            ModTelemetry.info("recovery", msg)
            client.player?.sendSystemMessage(Component.literal("[BazaarFlipper] $msg"))
            return
        }
        val nowPaused = automation.togglePause()
        anomalyDetector.resetForPauseOrResume()
        if (!nowPaused) {
            autoRecovery.reset(clearAttempts = true)
            autoRecoveryOffHintSent = false
            transferPauseStartedAtMs = 0L
        }
        val msg = if (nowPaused) "Flipping paused (orders kept open)." else "Flipping resumed."
        if (nowPaused) profitLedger.onAutoFlipStopped() else profitLedger.onAutoFlipStarted()
        ModTelemetry.info("auto", msg)
        client.player?.sendSystemMessage(Component.literal("[BazaarFlipper] $msg"))
    }

    fun emergencyStopFromAnyScreen(client: Minecraft) {
        autoRecovery.reset(clearAttempts = true)
        anomalyDetector.reset()
        transferPauseStartedAtMs = 0L
        autoUnwindGuard.onStoppedOrUnwindStarted()
        profitLedger.onAutoFlipStopped()
        val aborted = automation.stop("Emergency stop")
        saveLedgerQuietly()
        ModTelemetry.warn("auto", aborted.reason)
        client.player?.sendSystemMessage(Component.literal("[BazaarFlipper] ${aborted.reason}"))
    }

    internal enum class ContainerKeyAction {
        EMERGENCY_STOP,
        TOGGLE_FLIPPING,
        TOGGLE_PAUSE,
        TOGGLE_NO_RENDER,
        NONE,
    }

    internal fun resolveContainerKeyAction(
        matchesEmergencyStop: Boolean,
        matchesToggleFlipping: Boolean,
        matchesPauseFlipping: Boolean,
        matchesToggleNoRender: Boolean = false,
    ): ContainerKeyAction = when {
        matchesEmergencyStop -> ContainerKeyAction.EMERGENCY_STOP
        matchesToggleFlipping -> ContainerKeyAction.TOGGLE_FLIPPING
        matchesPauseFlipping -> ContainerKeyAction.TOGGLE_PAUSE
        matchesToggleNoRender -> ContainerKeyAction.TOGGLE_NO_RENDER
        else -> ContainerKeyAction.NONE
    }

    fun handleContainerKeyEvent(client: Minecraft, event: KeyEvent): Boolean {
        if (!registered) return false
        return when (
            resolveContainerKeyAction(
                matchesEmergencyStop = emergencyStopKey.matches(event),
                matchesToggleFlipping = toggleFlippingKey.matches(event),
                matchesPauseFlipping = pauseFlippingKey.matches(event),
                matchesToggleNoRender = toggleNoRenderKey.matches(event),
            )
        ) {
            ContainerKeyAction.EMERGENCY_STOP -> {
                emergencyStopFromAnyScreen(client)
                true
            }
            ContainerKeyAction.TOGGLE_FLIPPING -> {
                toggleFlippingFromAnyScreen(client)
                true
            }
            ContainerKeyAction.TOGGLE_PAUSE -> {
                togglePauseFromAnyScreen(client)
                true
            }
            ContainerKeyAction.TOGGLE_NO_RENDER -> {
                toggleNoRenderFromAnyScreen(client)
                true
            }
            ContainerKeyAction.NONE -> false
        }
    }

    private fun noRenderStatusFeedback(enabled: Boolean): String {
        val activeNow = NoRenderStateMachine.isClientRunningForNoRender(automation.mode, automation.isPaused())
        return when {
            !enabled -> "[BazaarFlipper] No-Render AFK mode disabled."
            activeNow -> "[BazaarFlipper] No-Render AFK mode enabled."
            else -> "[BazaarFlipper] No-Render AFK mode armed (will activate while flipping is running)."
        }
    }

    fun toggleNoRenderFromAnyScreen(client: Minecraft): Boolean {
        val cfg = BazaarFlipperClient.config
        val enabled = NoRenderController.toggleManual(
            client = client,
            automationMode = automation.mode,
            automationPaused = automation.isPaused(),
            autoEnableSetting = cfg.autoNoRenderWhileFlipping,
            fpsCap = cfg.noRenderFpsCap,
        )
        client.player?.sendSystemMessage(Component.literal(noRenderStatusFeedback(enabled)))
        return enabled
    }

    fun setNoRenderFromUi(enabled: Boolean): Boolean {
        val cfg = BazaarFlipperClient.config
        val client = runCatching { Minecraft.getInstance() }.getOrNull()
        val next = NoRenderController.setManual(
            enabled = enabled,
            client = client,
            automationMode = automation.mode,
            automationPaused = automation.isPaused(),
            autoEnableSetting = cfg.autoNoRenderWhileFlipping,
            fpsCap = cfg.noRenderFpsCap,
        )
        client?.player?.sendSystemMessage(Component.literal(noRenderStatusFeedback(next)))
        return next
    }

    fun noRenderKeyDisplayName(): String? {
        if (!registered || !::toggleNoRenderKey.isInitialized || toggleNoRenderKey.isUnbound) return null
        return toggleNoRenderKey.translatedKeyMessage.string.takeIf { it.isNotBlank() }
    }

    internal fun resolveSignKeyAction(
        matchesEmergencyStop: Boolean,
        isAutomationRunning: Boolean,
    ): ContainerKeyAction =
        if (matchesEmergencyStop && isAutomationRunning) ContainerKeyAction.EMERGENCY_STOP else ContainerKeyAction.NONE

    fun handleSignKeyEvent(client: Minecraft, event: KeyEvent): Boolean {
        if (!registered) return false
        return when (
            resolveSignKeyAction(
                matchesEmergencyStop = emergencyStopKey.matches(event),
                isAutomationRunning = automation.isRunning() && !automation.isPaused(),
            )
        ) {
            ContainerKeyAction.EMERGENCY_STOP -> {
                emergencyStopFromAnyScreen(client)
                true
            }
            else -> false
        }
    }

    internal fun restorePauseOnLostFocus(client: Minecraft?) {
        val original = savedPauseOnLostFocus ?: return
        savedPauseOnLostFocus = null
        client?.options?.pauseOnLostFocus = original
    }

    private fun syncBackgroundAndMouseState(client: Minecraft) {
        val shouldUnlock = ((automation.isRunning() && !automation.isPaused()) || autoRecovery.isActive() || transferPauseStartedAtMs > 0L) &&
            BazaarFlipperClient.config.backgroundRunAndUngrabMouse
        if (shouldUnlock) {
            if (savedPauseOnLostFocus == null) {
                savedPauseOnLostFocus = client.options.pauseOnLostFocus
            }
            if (client.options.pauseOnLostFocus) {
                client.options.pauseOnLostFocus = false
            }
            if (client.gui.screen() == null && client.mouseHandler.isMouseGrabbed) {
                client.mouseHandler.releaseMouse()
            }
        } else {
            restorePauseOnLostFocus(client)
        }
    }

    fun latestSnapshot(): MarketSnapshot? =
        if (::hybridSource.isInitialized) hybridSource.latestSnapshot() else null

    fun livePurse(): Double? = cachedLivePurse

    data class CapitalUtilizationSnapshot(
        val deployedCoins: Double,
        val totalPortfolioCoins: Double,
        val utilizationPercent: Double,
        val bindingLimiter: String,
    )

    fun totalPortfolioCapital(): Double? {
        val purse = cachedLivePurse?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        // Use only live verified Manage Orders coins (published @Volatile) so stale phantom ledger
        // positions can never inflate order sizing or race with the HTTP poller thread.
        val openOrders = automation.activeOpenOrderCoins().coerceAtLeast(0.0)
        return purse + openOrders
    }

    /**
     * Computes live deployed capital (active BUY + SELL order value + unlisted held inventory)
     * vs. total portfolio capital alongside the engine-reported binding cap for the HUD.
     */
    fun capitalUtilizationSnapshot(): CapitalUtilizationSnapshot? {
        val purse = cachedLivePurse?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val deployed = (automation.activeOpenOrderCoins().coerceAtLeast(0.0) +
            automation.unlistedHeldInventoryCoins().coerceAtLeast(0.0))
        val total = purse + deployed
        val pct = if (total > 0.0) ((deployed / total) * 100.0).coerceIn(0.0, 100.0) else 0.0
        val limiter = automation.lastCapitalLimiter().ifBlank {
            latestAnalysis()?.passingCandidates?.firstOrNull()?.sizingLimiter.orEmpty()
                .ifBlank { latestPrediction().limitingFactor }
        }
        return CapitalUtilizationSnapshot(
            deployedCoins = deployed,
            totalPortfolioCoins = total,
            utilizationPercent = pct,
            bindingLimiter = limiter,
        )
    }

    fun bazaarCount(): Int =
        if (::hybridSource.isInitialized) hybridSource.latestSnapshot()?.quotes?.size ?: 0 else 0

    fun outdatedOrders(): List<OutbidStatus> = outdatedOrdersRef

    fun secondsUntilNextApiSync(): Int =
        if (::bazaarApiSource.isInitialized) bazaarApiSource.secondsUntilNextApiSync() else 0

    private fun saveLedgerQuietly() {
        val path = ledgerPath ?: return
        profitLedger.saveAsync(path) { ex ->
            ModTelemetry.warn("profit", "Failed to persist profit ledger: ${ex.message}")
        }
    }

    fun onCoflnetPlaceOrder(itemName: String, isBuyOrder: Boolean, nowMs: Long = System.currentTimeMillis()) {
        val trimmed = itemName.trim()
        if (trimmed.isEmpty()) return
        val slug = GuiBazaarMarketSource.normalizeItemId(trimmed)
        if (slug.isEmpty() || slug == "UNKNOWN_ITEM") return
        if (isBuyOrder) {
            coflnetPriorityHints[slug] = nowMs + COFLNET_HINT_TTL_MS
            recomputeAnalysis()
        }
    }

    fun onCoflnetCancelOrder(itemName: String) {
        val trimmed = itemName.trim()
        if (trimmed.isEmpty()) return
        val slug = GuiBazaarMarketSource.normalizeItemId(trimmed)
        if (slug.isEmpty() || slug == "UNKNOWN_ITEM") return
        coflnetPriorityHints.remove(slug)
        val isTracked = automation.orderTracker.allTrackedOrders().any {
            GuiBazaarMarketSource.normalizeItemId(it.itemName) == slug
        }
        if (isTracked) {
            pendingCoflnetOutbidWake = true
            ModTelemetry.info("coflnet-ws", "Queued Manage Orders outbid check from Coflnet cancel hint for $trimmed")
        }
    }

    fun activeCoflnetHintSlugs(nowMs: Long = System.currentTimeMillis()): Set<String> {
        coflnetPriorityHints.entries.removeIf { it.value <= nowMs }
        return coflnetPriorityHints.keys.toSet()
    }

    fun startOrStopFlippingFromUi() {
        val client = runCatching { Minecraft.getInstance() }.getOrNull() ?: return
        toggleFlipping(client)
    }

    fun togglePauseFromUi() {
        val client = runCatching { Minecraft.getInstance() }.getOrNull() ?: return
        togglePauseFromAnyScreen(client)
    }

    fun startSellOffFromUi(ignoreStopLoss: Boolean = false) {
        val label = if (ignoreStopLoss) "Force Finish Selling" else "Finish Selling"
        requireRiskAgreementOrPrompt(label) {
            markQuickSetupShownIfNeeded()
            autoRecovery.reset(clearAttempts = true)
            anomalyDetector.reset()
            transferPauseStartedAtMs = 0L
            autoUnwindGuard.onStoppedOrUnwindStarted()
            profitLedger.onAutoFlipStopped()
            automation.startSellThemOff(ignoreStopLoss = ignoreStopLoss)
            ModTelemetry.info("auto", "Started finish-selling unwind flow from UI (force=$ignoreStopLoss)")
            runCatching { Minecraft.getInstance() }.getOrNull()?.player?.sendSystemMessage(
                Component.literal(
                    if (ignoreStopLoss) "[BazaarFlipper] Force Finish Selling started (stop-loss bypassed): unlisting BUYs and finishing all SELLs to purse."
                    else "[BazaarFlipper] Finish Selling started: unlisting BUY orders and finishing SELL offers until all coins return to purse.",
                ),
            )
        }
    }

    fun isRiskAgreementAccepted(): Boolean =
        RiskAgreement.isAccepted(BazaarFlipperClient.appConfig)

    fun markChangelogSeenNow() {
        val changed = BazaarFlipperClient.persistMetadataUpdate {
            ChangelogCatalog.markSeen(it, BazaarFlipperClient.modVersion)
        }
        if (changed) {
            ModTelemetry.info("ui", "Marked changelog seen for v${BazaarFlipperClient.modVersion}")
        }
    }

    fun acceptRiskAgreementNow() {
        val resumed = riskAgreementGate.onUserAccepted {
            val updated = RiskAgreement.markAccepted(BazaarFlipperClient.appConfig)
            BazaarFlipperClient.commitAppConfig(updated)
        }
        ModTelemetry.info(
            "legal",
            "Accepted Disclaimer & Risk Agreement v${RiskAgreement.CURRENT_VERSION} (resumedPending=$resumed)",
        )
    }

    fun declineRiskAgreementNow() {
        val declinedLabel = riskAgreementGate.onUserDeclined()
        if (declinedLabel != null) {
            ModTelemetry.info("legal", "Declined Disclaimer & Risk Agreement; cancelled '$declinedLabel'")
            runCatching { Minecraft.getInstance() }.getOrNull()?.player?.sendSystemMessage(
                Component.literal("[BazaarFlipper] Disclaimer declined — $declinedLabel was not started."),
            )
        }
    }

    fun isSkyblockerLoaded(): Boolean =
        runCatching { net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("skyblocker") }
            .getOrDefault(false)

    fun continuePastFancyMenuWarning(dontShowAgain: Boolean) {
        val resumed = fancyMenuWarningGate.onUserContinued(dontShowAgain) {
            BazaarFlipperClient.persistMetadataUpdate { FancyMenuWarning.markDismissed(it) }
        }
        ModTelemetry.info(
            "ui",
            "Acknowledged Fancy Bazaar Menu compatibility warning (dontShowAgain=$dontShowAgain, skyblocker=${isSkyblockerLoaded()}, resumedPending=$resumed)",
        )
    }

    fun cancelFancyMenuWarning() {
        val cancelledLabel = fancyMenuWarningGate.onUserCancelled()
        if (cancelledLabel != null) {
            ModTelemetry.info("ui", "Cancelled Fancy Bazaar Menu warning; '$cancelledLabel' was not started")
        }
    }

    private fun requireRiskAgreementOrPrompt(actionLabel: String, action: () -> Unit): Boolean =
        riskAgreementGate.requireAcceptedOrQueue(
            isAccepted = ::isRiskAgreementAccepted,
            actionLabel = actionLabel,
            onPromptOpen = { pendingOpenRiskAgreement = true },
            action = {
                fancyMenuWarningGate.requireAcknowledgedOrQueue(
                    shouldPrompt = { FancyMenuWarning.shouldShow(BazaarFlipperClient.appConfig) },
                    actionLabel = actionLabel,
                    onPromptOpen = { pendingOpenFancyMenuWarning = true },
                    action = action,
                )
            },
        )

    fun onDisconnect() {
        riskAgreementGate.onUserDeclined()
        fancyMenuWarningGate.onUserCancelled()
        pendingOpenRiskAgreement = false
        pendingOpenFancyMenuWarning = false
        pendingCloseScreenForLagHop = false
        autoRecoveryOffHintSent = false
        restorePauseOnLostFocus(runCatching { Minecraft.getInstance() }.getOrNull())
        val wasRunning = automation.isRunning()
        val openOrders = automation.activeOrdersCount
        autoRecovery.reset(clearAttempts = true)
        anomalyDetector.reset()
        transferPauseStartedAtMs = 0L
        autoUnwindGuard.onStoppedOrUnwindStarted()
        profitLedger.onAutoFlipStopped()
        if (wasRunning) {
            val profitSnap = profitLedger.snapshot(BazaarFlipperClient.config.dailyBazaarLimitCoins)
            discordWebhook.notifyAlertPause(
                reason = "Disconnected from server — automation stopped",
                activeOrders = openOrders,
                sessionProfitText = formatSignedCompact(profitSnap.sessionRealizedProfit),
            )
            val aborted = automation.stop("Disconnected")
            ModTelemetry.info("lifecycle", aborted.reason)
        }
        automation.onServerDisconnect()
        saveLedgerQuietly()
        cachedLivePurse = null
        cachedFreeSlots = 0
        cachedHeldSellItems = emptyList()
        lastFeedFingerprint = null
        lastIngestedFingerprint = null
        settleTicks = 0
        outdatedOrdersRef = emptyList()
        lastProcessedApiUpdatedMs = 0L
        synchronized(outbidAlertLock) { lastOutbidAlertMap.clear() }
    }

    fun shutdown() {
        onDisconnect()
        profitLedger.flushAndSaveSync(ledgerPath) { ex ->
            ModTelemetry.warn("profit", "Failed to persist profit ledger on shutdown: ${ex.message}")
        }
        automation.orderJournal.flushAndShutdown()
        historicalBaselines.shutdown()
        discordWebhook.shutdown()
        updateChecker.shutdown()
    }

    fun register(
        configPath: Path,
        guiSource: GuiBazaarMarketSource,
        bazaarApiSource: HypixelBazaarApiSource,
        hybridSource: HybridMarketSource,
        coflnetSource: CoflnetBazaarSource? = null,
        profitLedgerPath: Path? = null,
    ) {
        this.configPath = configPath
        this.ledgerPath = profitLedgerPath ?: configPath.resolveSibling("profit_ledger.json")
        this.ledgerPath?.let { path ->
            profitLedger.load(path)
            profitLedger.lastLoadWarning?.let { ModTelemetry.warn("profit", it) }
        }
        automation.orderJournal.attach(configPath.resolveSibling("order_journal.jsonl"))
        automation.seedEscrowFromJournal()
        historicalBaselines.attachAndLoad(configPath.resolveSibling("price_baselines_cache.json"))
        secretsStore.attachAndLoad(configPath.resolveSibling("secrets.json"))
        updateChecker.checkAsyncOnce()
        val customThemesPath = configPath.resolveSibling("custom_themes.json")
        this.themeManager = ThemeManager(ThemeEditorScreen.loadCustomThemes(customThemesPath))
        this.guiSource = guiSource
        this.bazaarApiSource = bazaarApiSource
        this.coflnetSource = coflnetSource
        this.hybridSource = hybridSource

        if (registered) return
        registered = true

        toggleHudKey = KeyMappingHelper.registerKeyMapping(
            KeyMapping(
                "key.bazaar_flipper.toggle_hud",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_H,
                KeyMapping.Category.MISC,
            )
        )
        emergencyStopKey = KeyMappingHelper.registerKeyMapping(
            KeyMapping(
                "key.bazaar_flipper.emergency_stop",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_K,
                KeyMapping.Category.MISC,
            )
        )
        openSettingsKey = KeyMappingHelper.registerKeyMapping(
            KeyMapping(
                "key.bazaar_flipper.open_settings",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_B,
                KeyMapping.Category.MISC,
            )
        )
        toggleFlippingKey = KeyMappingHelper.registerKeyMapping(
            KeyMapping(
                "key.bazaar_flipper.toggle_flipping",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_G,
                KeyMapping.Category.MISC,
            )
        )
        pauseFlippingKey = KeyMappingHelper.registerKeyMapping(
            KeyMapping(
                "key.bazaar_flipper.pause_flipping",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_P,
                KeyMapping.Category.MISC,
            )
        )
        openHudEditorKey = KeyMappingHelper.registerKeyMapping(
            KeyMapping(
                "key.bazaar_flipper.open_hud_editor",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.value,
                KeyMapping.Category.MISC,
            )
        )
        toggleNoRenderKey = KeyMappingHelper.registerKeyMapping(
            KeyMapping(
                "key.bazaar_flipper.toggle_no_render",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.value,
                KeyMapping.Category.MISC,
            )
        )

        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(buildRootCommand())
        }

        ClientReceiveMessageEvents.GAME.register { message, overlay ->
            if (!overlay) {
                val text = TextSanitizer.vanillaChatText(message.string)
                if (BazaarChatParser.shouldForwardToEngine(text)) {
                    ModTelemetry.info("chat", text)
                    automation.onChatMessage(text)
                }
            }
        }

        ClientTickEvents.END_CLIENT_TICK.register(::onEndTick)
    }

    fun recomputeAnalysis() {
        if (!::hybridSource.isInitialized) return
        val snapshot = hybridSource.latestSnapshot() ?: run {
            analysisRef.set(null)
            return
        }
        val apiTs = snapshot.apiLastUpdatedEpochMs
        val isFreshApiTick = apiTs > 0L && apiTs > lastProcessedApiUpdatedMs
        if (isFreshApiTick) {
            lastProcessedApiUpdatedMs = apiTs
            marketPulseTracker.recordSnapshot(snapshot)
            evaluateBackgroundOutbids(snapshot)
        } else if (apiTs == 0L) {
            marketPulseTracker.recordSnapshot(snapshot)
        }
        val effectiveCfg = BazaarFlipperClient.config
        val baseSessionMultipliers = automation.orderTracker.sessionItemScoreMultipliers()
        val sessionMultipliers = if (effectiveCfg.marketSourceMode == MarketSourceMode.COFLNET) {
            val hints = activeCoflnetHintSlugs()
            if (hints.isEmpty()) {
                baseSessionMultipliers
            } else {
                val merged = LinkedHashMap<String, Double>(baseSessionMultipliers)
                for (slug in hints) {
                    val cur = merged[slug] ?: 1.0
                    val boosted = (cur * 1.15).coerceAtMost(1.50)
                    merged[slug] = boosted
                    merged[slug.lowercase(Locale.ROOT)] = boosted
                }
                merged
            }
        } else {
            baseSessionMultipliers
        }
        val realizedMultipliers = profitLedger.itemProfitScoreMultipliers()
        val observedFillMin = automation.orderTracker.observedFillMinutesByItem()
        val activeBaselines = if (effectiveCfg.spikeRejectionEnabled) {
            historicalBaselines.snapshotActiveBaselines()
        } else {
            emptyMap()
        }
        val analysis = FlipScorer.analyzeFlips(
            snapshot,
            effectiveCfg,
            livePurse = cachedLivePurse,
            freeInventorySlots = cachedFreeSlots.takeIf { it >= 0 },
            sessionSlowItemPenalties = sessionMultipliers,
            marketPulses = marketPulseTracker.allPulses(),
            portfolioCapitalCoins = totalPortfolioCapital(),
            realizedProfitMultipliers = realizedMultipliers,
            observedFillMinutesByItem = observedFillMin,
            historicalBaselines = activeBaselines,
        )
        analysisRef.set(analysis)
        if (effectiveCfg.spikeRejectionEnabled) {
            val activeIds = automation.activeOrderItemIdsSnapshot()
            val targets = ArrayList<BaselineFetchTarget>()
            val seen = HashSet<String>()
            // 1. Prioritize actionable passing candidates (skipping items already in open orders so
            //    17-24 open slots never crowd out lower-ranked buy candidates).
            for (cand in analysis.passingCandidates) {
                if (cand.itemId in activeIds || !seen.add(cand.itemId)) continue
                targets.add(BaselineFetchTarget(cand.itemId, cand.rawProductId ?: cand.itemId))
                if (targets.size >= 30) break
            }
            // 2. Also refresh any previously rejected OVERHEATED_SPIKE items whose 4h baseline went stale.
            for (rej in analysis.rejectedQuotes) {
                if (FilterRejectionReason.OVERHEATED_SPIKE !in rej.allReasons) continue
                val id = rej.quote.itemId
                if (!seen.add(id)) continue
                targets.add(BaselineFetchTarget(id, rej.quote.rawProductId ?: id))
            }
            if (targets.isNotEmpty()) {
                historicalBaselines.requestRefreshTargets(
                    targets = targets,
                    coflnetBaseUrl = effectiveCfg.coflnetApiBaseUrl,
                    onUpdated = { recomputeAnalysis() },
                )
            }
        }
    }

    private fun evaluateBackgroundOutbids(snapshot: MarketSnapshot) {
        val tracked = automation.orderTracker.allTrackedOrders()
        if (tracked.isEmpty()) {
            outdatedOrdersRef = emptyList()
            synchronized(outbidAlertLock) { lastOutbidAlertMap.clear() }
            return
        }
        val nowMs = System.currentTimeMillis()
        val detected = ArrayList<OutbidStatus>()
        val activeOutbidKeys = HashSet<String>(tracked.size)
        val engineActive = automation.isRunning() && !automation.isPaused()
        var anyNewAlert = false
        for (order in tracked) {
            val slug = GuiBazaarMarketSource.normalizeItemId(order.itemName)
            val quote = snapshot.quotes[slug] ?: snapshot.quotes.values.firstOrNull {
                it.displayName.equals(order.itemName, ignoreCase = true)
            } ?: continue
            val status = OrderOutbidDetector.evaluate(order, quote) ?: continue
            detected.add(status)
            activeOutbidKeys.add(order.key)
            val msg = status.formatAlert()
            if (engineActive) {
                val stateChanged = synchronized(outbidAlertLock) {
                    val prev = lastOutbidAlertMap[order.key]
                    val unchangedPrice = prev != null &&
                        kotlin.math.abs(prev.first - status.bestCompetitorPrice) < 0.05
                    if (!unchangedPrice) {
                        lastOutbidAlertMap[order.key] = status.bestCompetitorPrice to nowMs
                        true
                    } else {
                        false
                    }
                }
                if (stateChanged) {
                    anyNewAlert = true
                    ModTelemetry.warn("outbid", msg)
                    pendingChatAlerts.add(msg)
                } else {
                    ModTelemetry.debug("outbid", msg)
                }
            } else {
                ModTelemetry.debug("outbid", msg)
            }
        }
        synchronized(outbidAlertLock) {
            lastOutbidAlertMap.keys.retainAll(activeOutbidKeys)
        }
        outdatedOrdersRef = detected
        if (anyNewAlert && engineActive) {
            pendingBackgroundOutbidWake = true
        }
    }

    private fun buildRootCommand() = ClientCommands.literal("bzflip")
        .then(
            ClientCommands.literal("status")
                .executes { ctx -> cmdStatus(ctx.source) }
        )
        .then(
            ClientCommands.literal("top")
                .executes { ctx -> cmdTop(ctx.source, 10) }
                .then(
                    ClientCommands.argument("count", IntegerArgumentType.integer(1, 50))
                        .executes { ctx -> cmdTop(ctx.source, IntegerArgumentType.getInteger(ctx, "count")) }
                )
        )
        .then(
            ClientCommands.literal("hud")
                .executes { ctx ->
                    val enabled = toggleHud()
                    ctx.source.sendFeedback(Component.literal("[BazaarFlipper] ${formatHudToggleFeedback(enabled)}"))
                    Command.SINGLE_SUCCESS
                }
                .then(
                    ClientCommands.literal("edit")
                        .executes { _ ->
                            pendingOpenHudEditor = true
                            Command.SINGLE_SUCCESS
                        }
                )
                .then(
                    ClientCommands.literal("reset")
                        .executes { ctx ->
                            val updated = BazaarFlipperClient.appConfig.copy(hud = HudLayoutConfig())
                            BazaarFlipperClient.commitAppConfig(updated)
                            FlipHudOverlay.resetCircuitBreaker()
                            ctx.source.sendFeedback(Component.literal("[BazaarFlipper] HUD layout reset to defaults."))
                            Command.SINGLE_SUCCESS
                        }
                )
        )
        .then(
            ClientCommands.literal("norender")
                .executes { ctx ->
                    val cfg = BazaarFlipperClient.config
                    val enabled = NoRenderController.toggleManual(
                        client = runCatching { Minecraft.getInstance() }.getOrNull(),
                        automationMode = automation.mode,
                        automationPaused = automation.isPaused(),
                        autoEnableSetting = cfg.autoNoRenderWhileFlipping,
                        fpsCap = cfg.noRenderFpsCap,
                    )
                    ctx.source.sendFeedback(Component.literal(noRenderStatusFeedback(enabled)))
                    Command.SINGLE_SUCCESS
                }
                .then(
                    ClientCommands.literal("on")
                        .executes { ctx ->
                            val cfg = BazaarFlipperClient.config
                            val enabled = NoRenderController.setManual(
                                enabled = true,
                                client = runCatching { Minecraft.getInstance() }.getOrNull(),
                                automationMode = automation.mode,
                                automationPaused = automation.isPaused(),
                                autoEnableSetting = cfg.autoNoRenderWhileFlipping,
                                fpsCap = cfg.noRenderFpsCap,
                            )
                            ctx.source.sendFeedback(Component.literal(noRenderStatusFeedback(enabled)))
                            Command.SINGLE_SUCCESS
                        }
                )
                .then(
                    ClientCommands.literal("off")
                        .executes { ctx ->
                            val cfg = BazaarFlipperClient.config
                            NoRenderController.setManual(
                                enabled = false,
                                client = runCatching { Minecraft.getInstance() }.getOrNull(),
                                automationMode = automation.mode,
                                automationPaused = automation.isPaused(),
                                autoEnableSetting = cfg.autoNoRenderWhileFlipping,
                                fpsCap = cfg.noRenderFpsCap,
                            )
                            ctx.source.sendFeedback(Component.literal(noRenderStatusFeedback(false)))
                            Command.SINGLE_SUCCESS
                        }
                )
        )
        .then(
            ClientCommands.literal("support")
                .executes { ctx -> cmdExportSupportBundle(ctx.source) }
        )
        .then(
            ClientCommands.literal("exportlogs")
                .executes { ctx -> cmdExportSupportBundle(ctx.source) }
        )
        .then(
            ClientCommands.literal("reload")
                .executes { ctx -> cmdReload(ctx.source) }
        )
        .then(
            ClientCommands.literal("settings")
                .executes { _ ->
                    pendingOpenSettings = true
                    Command.SINGLE_SUCCESS
                }
        )
        .then(
            ClientCommands.literal("config")
                .executes { _ ->
                    pendingOpenSettings = true
                    Command.SINGLE_SUCCESS
                }
        )
        .then(
            ClientCommands.literal("gui")
                .executes { _ ->
                    pendingOpenSettings = true
                    Command.SINGLE_SUCCESS
                }
        )
        .then(
            ClientCommands.literal("menu")
                .executes { _ ->
                    pendingOpenSettings = true
                    Command.SINGLE_SUCCESS
                }
        )
        .then(
            ClientCommands.literal("disclaimer")
                .executes { ctx ->
                    pendingOpenRiskAgreement = true
                    ctx.source.sendFeedback(Component.literal("[BazaarFlipper] Opening Disclaimer & Risk Agreement..."))
                    Command.SINGLE_SUCCESS
                }
        )
        .then(
            ClientCommands.literal("changelog")
                .executes { _ ->
                    pendingOpenChangelog = true
                    Command.SINGLE_SUCCESS
                }
        )
        .then(
            ClientCommands.literal("whatsnew")
                .executes { _ ->
                    pendingOpenChangelog = true
                    Command.SINGLE_SUCCESS
                }
        )
        .then(
            ClientCommands.literal("api")
                .then(
                    ClientCommands.literal("refresh")
                        .executes { ctx -> cmdApiRefresh(ctx.source) }
                )
        )
        .then(
            ClientCommands.literal("nav")
                .then(ClientCommands.literal("direct").executes { ctx -> cmdSetNav(ctx.source, BazaarNavigationMode.DIRECT_COMMAND) })
                .then(ClientCommands.literal("menu").executes { ctx -> cmdSetNav(ctx.source, BazaarNavigationMode.MENU_TRAVERSAL) })
                .then(ClientCommands.literal("search").executes { ctx -> cmdSetNav(ctx.source, BazaarNavigationMode.SEARCH_SIGN) })
        )
        .then(
            ClientCommands.literal("source")
                .then(ClientCommands.literal("coflnet").executes { ctx -> cmdSetSource(ctx.source, MarketSourceMode.COFLNET) })
                .then(ClientCommands.literal("hybrid").executes { ctx -> cmdSetSource(ctx.source, MarketSourceMode.HYBRID) })
                .then(ClientCommands.literal("api").executes { ctx -> cmdSetSource(ctx.source, MarketSourceMode.API) })
                .then(ClientCommands.literal("gui").executes { ctx -> cmdSetSource(ctx.source, MarketSourceMode.GUI) })
        )
        .then(
            ClientCommands.literal("auto")
                .then(
                    ClientCommands.literal("start")
                        .executes { ctx -> cmdAutoStart(ctx.source, null) }
                        .then(
                            ClientCommands.argument("minutes", IntegerArgumentType.integer(1, 1_440))
                                .executes { ctx -> cmdAutoStart(ctx.source, IntegerArgumentType.getInteger(ctx, "minutes")) }
                        )
                )
                .then(
                    ClientCommands.literal("stop")
                        .executes { ctx -> cmdAutoStop(ctx.source) }
                )
        )
        .then(
            ClientCommands.literal("webhook")
                .then(
                    ClientCommands.literal("status")
                        .executes { ctx -> cmdWebhookStatus(ctx.source) }
                )
                .then(
                    ClientCommands.literal("test")
                        .executes { ctx -> cmdWebhookTest(ctx.source) }
                )
                .then(
                    ClientCommands.literal("clear")
                        .executes { ctx -> cmdWebhookClear(ctx.source) }
                )
                .then(
                    ClientCommands.literal("paste")
                        .executes { ctx -> cmdWebhookPaste(ctx.source) }
                )
                .then(
                    ClientCommands.literal("set")
                        .executes { ctx -> cmdWebhookSetHint(ctx.source) }
                )
        )
        .then(
            ClientCommands.literal("finish")
                .executes { ctx -> cmdSellOff(ctx.source, ignoreStopLoss = false) }
                .then(
                    ClientCommands.literal("force")
                        .executes { ctx -> cmdSellOff(ctx.source, ignoreStopLoss = true) }
                )
        )
        .then(
            ClientCommands.literal("selloff")
                .executes { ctx -> cmdSellOff(ctx.source, ignoreStopLoss = false) }
                .then(
                    ClientCommands.literal("force")
                        .executes { ctx -> cmdSellOff(ctx.source, ignoreStopLoss = true) }
                )
        )
        .then(
            ClientCommands.literal("stats")
                .executes { ctx -> cmdStats(ctx.source) }
                .then(
                    ClientCommands.literal("items")
                        .executes { ctx -> cmdStatsItems(ctx.source) }
                )
                .then(
                    ClientCommands.literal("history")
                        .executes { ctx -> cmdStatsHistory(ctx.source) }
                )
                .then(
                    ClientCommands.literal("export")
                        .executes { ctx -> cmdStatsExport(ctx.source) }
                )
                .then(
                    ClientCommands.literal("reset")
                        .executes { ctx -> cmdProfitReset(ctx.source) }
                )
        )
        .then(
            ClientCommands.literal("resetprofit")
                .executes { ctx -> cmdProfitReset(ctx.source) }
        )
        .then(
            ClientCommands.literal("quarantine")
                .executes { ctx -> cmdQuarantineList(ctx.source) }
        )
        .then(
            ClientCommands.literal("unquarantine")
                .then(
                    ClientCommands.argument("item", StringArgumentType.greedyString())
                        .executes { ctx -> cmdUnquarantine(ctx.source, StringArgumentType.getString(ctx, "item")) }
                )
        )
        .then(
            ClientCommands.literal("limit")
                .then(
                    ClientCommands.literal("clear")
                        .executes { ctx -> cmdClearDailyLimit(ctx.source) }
                )
        )
        .then(
            ClientCommands.literal("profit")
                .executes { ctx -> cmdProfitStatus(ctx.source) }
                .then(
                    ClientCommands.literal("reset")
                        .executes { ctx -> cmdProfitReset(ctx.source) }
                )
                .then(
                    ClientCommands.literal("clearpositions")
                        .executes { ctx -> cmdProfitClearPositions(ctx.source) }
                )
        )
        .then(
            ClientCommands.literal("pin")
                .then(
                    ClientCommands.argument("item", StringArgumentType.greedyString())
                        .executes { ctx -> cmdPinFlip(ctx.source, StringArgumentType.getString(ctx, "item")) }
                )
        )
        .then(
            ClientCommands.literal("unpin")
                .then(
                    ClientCommands.argument("item", StringArgumentType.greedyString())
                        .executes { ctx -> cmdUnpinFlip(ctx.source, StringArgumentType.getString(ctx, "item")) }
                )
        )
        .then(
            ClientCommands.literal("disable")
                .then(
                    ClientCommands.argument("item", StringArgumentType.greedyString())
                        .executes { ctx -> cmdDisableFlip(ctx.source, StringArgumentType.getString(ctx, "item")) }
                )
        )
        .then(
            ClientCommands.literal("enable")
                .then(
                    ClientCommands.argument("item", StringArgumentType.greedyString())
                        .executes { ctx -> cmdEnableFlip(ctx.source, StringArgumentType.getString(ctx, "item")) }
                )
        )
        .then(
            ClientCommands.literal("order")
                .then(
                    ClientCommands.literal("buy")
                        .then(
                            ClientCommands.argument("qty", StringArgumentType.word())
                                .then(
                                    ClientCommands.argument("item", StringArgumentType.greedyString())
                                        .executes { ctx ->
                                            val rawQty = StringArgumentType.getString(ctx, "qty")
                                            val qty = TextSanitizer.parseCompactInt(rawQty)
                                            if (qty == null || qty !in 1..BazaarAutomationEngine.MAX_ORDER_QTY) {
                                                ctx.source.sendError(
                                                    Component.literal("[BazaarFlipper] Invalid quantity '$rawQty' (use 1..${BazaarAutomationEngine.MAX_ORDER_QTY}, supports k/m).")
                                                )
                                                return@executes Command.SINGLE_SUCCESS
                                            }
                                            val item = StringArgumentType.getString(ctx, "item")
                                            cmdOrderBuy(ctx.source, qty, item)
                                        }
                                )
                        )
                )
                .then(
                    ClientCommands.literal("sell")
                        .then(
                            ClientCommands.argument("item", StringArgumentType.greedyString())
                                .executes { ctx ->
                                    val item = StringArgumentType.getString(ctx, "item")
                                    cmdOrderSell(ctx.source, item)
                                }
                        )
                )
                .then(
                    ClientCommands.literal("manage")
                        .executes { ctx -> cmdOrderManage(ctx.source) }
                )
        )

    private fun cmdStatus(source: FabricClientCommandSource): Int {
        val cfg = BazaarFlipperClient.config
        val analysis = analysisRef.get()
        val auto = automation.status()
        val profit = profitLedger.snapshot(cfg.dailyBazaarLimitCoins)
        val pred = latestPrediction()
        val purseText = cachedLivePurse?.let { formatCompact(it) } ?: "?"
        val msg = buildString {
            append("[BazaarFlipper] src=").append(cfg.marketSourceMode)
            append(" | nav=").append(cfg.bazaarNavigationMode)
            append(" | style=").append(cfg.flipStyle)
            append(" | speed=").append(cfg.flipSpeed)
            append(" | purse=").append(purseText)
            append(" | tax=").append(cfg.bazaarFlipperUpgrade).append(" (").append(cfg.bazaarFlipperUpgrade.taxPercent).append("%)")
            append(" | BZ=").append(bazaarCount())
            append(" | flips=").append(analysis?.knownPassedCount ?: 0)
            append(" | needsVol=").append(analysis?.needsVolume?.size ?: 0)
            append(" | freeSlots=").append(cachedFreeSlots)
            if (cachedFreeSlots <= 0) append(" (Inventory full)")
            append(" | auto=").append(auto.mode).append('/').append(auto.step)
            if (auto.paused) append(" | PAUSED")
            if (auto.marketDataStale) append(" | STALE_DATA")
            if (auto.thinkRemainingSec > 0) append(" | think=").append(auto.thinkRemainingSec).append('s')
            if (auto.cooldownRemainingSec > 0) append(" | cooldown=").append(auto.cooldownRemainingSec).append('s')
            if (auto.dailyLimitPaused) append(" | DAILY_LIMIT_REACHED")
            append(" | orders=").append(auto.activeOrdersCount)
            append(" | est=").append(formatCompact(pred.conservativeCoinsPerHour)).append('-').append(formatCompact(pred.optimisticCoinsPerHour)).append("/h (").append(pred.limitingFactor).append(')')
            append(" | profit=").append(formatCompact(profit.sessionRealizedProfit))
            append(" (").append(formatCompact(profit.realizedProfitPerHour)).append("/h)")
            append(" | daily=").append(formatCompact(profit.dailyVolumeUsedCoins)).append('/').append(formatCompact(cfg.dailyBazaarLimitCoins))
            append(" | tied=").append(formatCompact(profit.coinsTiedUp))
        }
        source.sendFeedback(Component.literal(msg))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdTop(source: FabricClientCommandSource, count: Int): Int {
        val analysis = analysisRef.get()
        if (analysis == null || analysis.passingCandidates.isEmpty()) {
            source.sendFeedback(
                Component.literal("[BazaarFlipper] No known-volume flips yet (needsVol=${analysis?.needsVolume?.size ?: 0}).")
            )
            return Command.SINGLE_SUCCESS
        }
        val slice = analysis.passingCandidates.take(count)
        source.sendFeedback(
            Component.literal(
                "[BazaarFlipper] Top ${slice.size} known-volume flips (pool=${analysis.knownPassedCount}, needsVol=${analysis.needsVolume.size}):"
            )
        )
        slice.forEachIndexed { idx, c ->
            val estHr = c.estimatedProfitPerHour?.let { formatCompact(it) } ?: "N/A"
            val line = String.format(
                Locale.US,
                "%d. %s | net=%s | ROI=%.1f%% | vol=%.0f/h | est=%s/h",
                idx + 1,
                c.displayName,
                formatCompact(c.netProfitPerUnit),
                c.netMarginPercent,
                c.effectiveHourlyVolume ?: 0.0,
                estHr,
            )
            source.sendFeedback(Component.literal(line))
        }
        return Command.SINGLE_SUCCESS
    }

    fun exportSupportBundle(
        draftConfigForRedaction: AppConfig? = null,
        openFolder: Boolean = true,
    ): Result<SupportBundleResult> {
        if (!::configPath.isInitialized) {
            return Result.failure(IllegalStateException("Config path not initialized yet"))
        }
        val liveCfg = BazaarFlipperClient.appConfig
        val mcVer = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("minecraft")
            .map { it.metadata.version.friendlyString }.orElse("26.3")
        val loaderVer = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("fabricloader")
            .map { it.metadata.version.friendlyString }.orElse("unknown")
        val client = runCatching { Minecraft.getInstance() }.getOrNull()
        val exactSecrets = listOfNotNull(
            liveCfg.dataSource.apiKey,
            liveCfg.dataSource.coflnetSessionToken,
            draftConfigForRedaction?.dataSource?.apiKey,
            draftConfigForRedaction?.dataSource?.coflnetSessionToken,
            secretsStore.discordWebhookUrl(),
            configPath.parent?.toString(),
        )
        val identifiers = listOfNotNull(client?.user?.name)
        val hosts = listOfNotNull(client?.currentServer?.ip)
        val analysis = latestAnalysis()
        val quarantined = automation.orderTracker.activeQuarantinedItems().map { q ->
            "${q.displayName} (${q.remainingSeconds}s left, ${q.reason})"
        }
        val rejectionCounts = analysis?.primaryRemovalCounts
            ?.entries
            ?.associate { (k, v) -> k.name to v }
            .orEmpty()
        val input = SupportBundleInput(
            modConfigDir = configPath.parent,
            appConfig = liveCfg,
            modVersion = BazaarFlipperClient.modVersion,
            minecraftVersion = mcVer,
            loaderVersion = loaderVer,
            javaVersion = System.getProperty("java.version") ?: "25",
            bazaarQuoteCount = bazaarCount(),
            passingFlipCount = analysis?.knownPassedCount ?: 0,
            usableFlipCount = automation.lastUsableCandidateCount,
            buyCapitalLimiter = automation.lastBuyCapitalLimiter,
            quarantinedItems = quarantined,
            filterRejectionCounts = rejectionCounts,
            activeOrdersCount = automation.activeOrdersCount,
            freeInventorySlots = freeInventorySlots(),
            noRenderActive = NoRenderController.isRequested(),
            hasDiscordWebhook = secretsStore.hasDiscordWebhook(),
            sensitiveValues = exactSecrets,
            identifierValues = identifiers,
            hostValues = hosts,
        )
        return runCatching {
            val result = SupportBundleExporter.export(input)
            if (openFolder) {
                try {
                    McGuiCompat.openPath(result.outputDir)
                } catch (ex: Throwable) {
                    ModTelemetry.warn("support", "Support bundle exported but failed to open folder: ${ex.message}")
                }
            }
            ModTelemetry.info(
                "support",
                "Exported redacted support bundle ${result.bundlePath.fileName} (${result.includedEntries.size} files, warns=${result.warnCount}, errors=${result.errorCount})",
            )
            result
        }
    }

    private fun cmdExportSupportBundle(source: FabricClientCommandSource): Int {
        val outcome = exportSupportBundle(openFolder = true)
        outcome.onSuccess { res ->
            source.sendFeedback(
                Component.literal(
                    "[BazaarFlipper] Exported redacted support bundle: ${res.bundlePath.fileName} " +
                        "(${res.includedEntries.size} files; opened support-bundles folder; secrets.json excluded).",
                ),
            )
        }.onFailure { ex ->
            source.sendFeedback(
                Component.literal("[BazaarFlipper] Failed to export support bundle: ${ex.message ?: "unknown error"}"),
            )
        }
        return Command.SINGLE_SUCCESS
    }

    private fun cmdReload(source: FabricClientCommandSource): Int {
        val loaded = BazaarFlipperClient.reloadConfig()
        recomputeAnalysis()
        ModTelemetry.info("config", "Reloaded config.json (src=${loaded.marketSourceMode}, nav=${loaded.bazaarNavigationMode}, tax=${loaded.bazaarFlipperUpgrade})")
        source.sendFeedback(
            Component.literal("[BazaarFlipper] Config reloaded (src=${loaded.marketSourceMode}, nav=${loaded.bazaarNavigationMode}).")
        )
        return Command.SINGLE_SUCCESS
    }

    private fun cmdSetNav(source: FabricClientCommandSource, mode: BazaarNavigationMode): Int {
        val cur = BazaarFlipperClient.appConfig
        BazaarFlipperClient.commitAppConfig(cur.copy(orders = cur.orders.copy(bazaarNavigationMode = mode)))
        ModTelemetry.info("config", "Navigation mode set to $mode")
        source.sendFeedback(Component.literal("[BazaarFlipper] Navigation mode -> $mode"))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdSetSource(source: FabricClientCommandSource, mode: MarketSourceMode): Int {
        val cur = BazaarFlipperClient.appConfig
        BazaarFlipperClient.commitAppConfig(cur.copy(dataSource = cur.dataSource.copy(marketSourceMode = mode)))
        if (mode == MarketSourceMode.COFLNET) {
            coflnetSource?.requestRefresh()
        }
        recomputeAnalysis()
        ModTelemetry.info("config", "Market source mode set to $mode")
        source.sendFeedback(Component.literal("[BazaarFlipper] Market source -> $mode"))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdApiRefresh(source: FabricClientCommandSource): Int {
        coflnetSource?.requestRefresh()
        bazaarApiSource.requestRefresh()
        ModTelemetry.info("api", "Manual API refresh requested (Coflnet + Bazaar)")
        source.sendFeedback(Component.literal("[BazaarFlipper] Refreshing Coflnet + Bazaar APIs..."))
        return Command.SINGLE_SUCCESS
    }

    private fun beginAutoFlipRun(runMaxMinutesOverride: Int? = null) {
        val now = System.currentTimeMillis()
        val cfg = BazaarFlipperClient.config
        autoRecovery.reset(clearAttempts = true)
        anomalyDetector.reset()
        val clearedQuarantines = automation.orderTracker.clearAllQuarantines(now)
        if (clearedQuarantines > 0) {
            ModTelemetry.info("auto", "Cleared $clearedQuarantines active quarantine(s) on fresh Auto-Flip start")
        }
        autoRecoveryOffHintSent = false
        transferPauseStartedAtMs = 0L
        profitLedger.onAutoFlipStarted()
        val baselineProfit = profitLedger.snapshot(cfg.dailyBazaarLimitCoins).sessionRealizedProfit
        autoUnwindGuard.onAutoFlipStarted(
            currentRealizedProfitCoins = baselineProfit,
            nowMs = now,
            runMaxMinutesOverride = runMaxMinutesOverride,
        )
        lastHourlyWebhookAtMs = now
        automation.startAutoFlipPortfolio { excluded ->
            analysisRef.get()?.passingCandidates?.filter { it.itemId !in excluded }.orEmpty()
        }
    }

    private fun cmdAutoStart(source: FabricClientCommandSource, minutesOverride: Int? = null): Int {
        val label = if (minutesOverride != null) "Auto-Flip (${minutesOverride}m)" else "Auto-Flip"
        val started = requireRiskAgreementOrPrompt(label) {
            markQuickSetupShownIfNeeded()
            beginAutoFlipRun(runMaxMinutesOverride = minutesOverride)
            val suffix = minutesOverride?.let { " (auto-unwind in ${it}m)" }.orEmpty()
            ModTelemetry.info("auto", "Started diversified auto-flip loop (maxActiveOrders=${BazaarFlipperClient.config.effectiveMaxActiveOrders})$suffix")
            runCatching { Minecraft.getInstance() }.getOrNull()?.player?.sendSystemMessage(
                Component.literal("[BazaarFlipper] Auto-flip started$suffix. Press G/K or /bzflip auto stop to halt."),
            )
        }
        if (!started) {
            source.sendFeedback(Component.literal("[BazaarFlipper] Please review and accept the Disclaimer & Risk Agreement to start automation."))
        }
        return Command.SINGLE_SUCCESS
    }

    private fun cmdAutoStop(source: FabricClientCommandSource): Int {
        autoRecovery.reset(clearAttempts = true)
        anomalyDetector.reset()
        transferPauseStartedAtMs = 0L
        autoUnwindGuard.onStoppedOrUnwindStarted()
        profitLedger.onAutoFlipStopped()
        val aborted = automation.stop("Stopped via /bzflip auto stop")
        saveLedgerQuietly()
        ModTelemetry.warn("auto", aborted.reason)
        source.sendFeedback(Component.literal("[BazaarFlipper] ${aborted.reason}"))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdWebhookStatus(source: FabricClientCommandSource): Int {
        val cfg = BazaarFlipperClient.config
        val urlText = if (secretsStore.hasDiscordWebhook()) {
            SecretsStore.maskWebhookUrl(secretsStore.discordWebhookUrl())
        } else {
            "not configured"
        }
        source.sendFeedback(
            Component.literal(
                "[BazaarFlipper] Discord Webhook: $urlText | alerts=${if (cfg.discordWebhookAlertsEnabled) "ON" else "OFF"} | hourly=${if (cfg.discordHourlySummaryEnabled) "ON" else "OFF"}",
            ),
        )
        return Command.SINGLE_SUCCESS
    }

    private fun cmdWebhookSetHint(source: FabricClientCommandSource): Int {
        pendingOpenSettings = true
        source.sendFeedback(
            Component.literal(
                "[BazaarFlipper] Opening Settings -> Orders & Profit to paste your Discord webhook privately (or copy it to clipboard and run /bzflip webhook paste — never type webhook URLs in chat).",
            ),
        )
        return Command.SINGLE_SUCCESS
    }

    private fun cmdWebhookPaste(source: FabricClientCommandSource): Int {
        val rawUrl = com.bazaarflipper.ui.compat.McGuiCompat.getClipboard()
        if (rawUrl.isBlank()) {
            source.sendError(Component.literal("[BazaarFlipper] Clipboard is empty. Copy your Discord webhook URL first, then run /bzflip webhook paste."))
            return Command.SINGLE_SUCCESS
        }
        val err = secretsStore.setDiscordWebhookUrl(rawUrl)
        if (err != null) {
            source.sendError(Component.literal("[BazaarFlipper] $err"))
            return Command.SINGLE_SUCCESS
        }
        ModTelemetry.info("webhook", "Updated Discord webhook URL in secrets.json from clipboard")
        source.sendFeedback(Component.literal("[BazaarFlipper] Saved Discord webhook URL from clipboard to secrets.json."))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdWebhookClear(source: FabricClientCommandSource): Int {
        val err = secretsStore.clearDiscordWebhookUrl()
        if (err != null) {
            source.sendError(Component.literal("[BazaarFlipper] $err"))
            return Command.SINGLE_SUCCESS
        }
        ModTelemetry.info("webhook", "Cleared Discord webhook URL from secrets.json")
        source.sendFeedback(Component.literal("[BazaarFlipper] Cleared Discord webhook URL from secrets.json."))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdWebhookTest(source: FabricClientCommandSource): Int {
        source.sendFeedback(Component.literal("[BazaarFlipper] Sending test Discord webhook..."))
        discordWebhook.sendTestWebhook { _, msg ->
            pendingChatAlerts.add(msg)
        }
        return Command.SINGLE_SUCCESS
    }

    private fun cmdSellOff(source: FabricClientCommandSource, ignoreStopLoss: Boolean = false): Int {
        val label = if (ignoreStopLoss) "Force Finish Selling" else "Finish Selling"
        val started = requireRiskAgreementOrPrompt(label) {
            markQuickSetupShownIfNeeded()
            autoRecovery.reset(clearAttempts = true)
            anomalyDetector.reset()
            transferPauseStartedAtMs = 0L
            autoUnwindGuard.onStoppedOrUnwindStarted()
            profitLedger.onAutoFlipStopped()
            automation.startSellThemOff(ignoreStopLoss = ignoreStopLoss)
            ModTelemetry.info("auto", "Started finish-selling unwind flow (force=$ignoreStopLoss)")
            runCatching { Minecraft.getInstance() }.getOrNull()?.player?.sendSystemMessage(
                Component.literal(
                    if (ignoreStopLoss) "[BazaarFlipper] Force Finish Selling: unlisting BUY orders & finishing all SELLs to purse (stop-loss bypassed)..."
                    else "[BazaarFlipper] Finish Selling: unlisting BUY orders & finishing SELL offers until all coins return to purse...",
                ),
            )
        }
        if (!started) {
            source.sendFeedback(Component.literal("[BazaarFlipper] Please review and accept the Disclaimer & Risk Agreement to start automation."))
        }
        return Command.SINGLE_SUCCESS
    }

    fun exportProfitCsvNow(): Result<CsvExportResult> = runCatching {
        val dir = if (::configPath.isInitialized) {
            ProfitCsvExporter.defaultExportsDir(configPath.parent)
        } else {
            ProfitCsvExporter.defaultExportsDir(Path.of("config", "bazaar_flipper"))
        }
        ProfitCsvExporter.export(profitLedger, dir)
    }

    private fun cmdStatsItems(source: FabricClientCommandSource): Int {
        val rows = profitLedger.itemPnLReport()
        if (rows.isEmpty()) {
            source.sendFeedback(Component.literal("[BazaarFlipper] No realized item P&L recorded yet."))
            return Command.SINGLE_SUCCESS
        }
        val winners = rows.filter { it.totalRealizedProfit > 0.0 }.take(5)
        val losers = rows.filter { it.totalRealizedProfit < 0.0 }.sortedBy { it.totalRealizedProfit }.take(3)
        source.sendFeedback(Component.literal("[BazaarFlipper] Per-Item P&L (${rows.size} items):"))
        if (winners.isNotEmpty()) {
            source.sendFeedback(Component.literal("  Top Winners:"))
            for ((i, r) in winners.withIndex()) {
                val eff = r.profitPer100MVolume?.let { " | ${formatSignedCompact(it)}/100M" }.orEmpty()
                source.sendFeedback(
                    Component.literal(
                        String.format(
                            Locale.US,
                            "   %d. %s: %s (%d trades, %.0f%% win%s)",
                            i + 1,
                            r.displayName,
                            formatSignedCompact(r.totalRealizedProfit),
                            r.tradeCount,
                            r.winRatePercent,
                            eff,
                        ),
                    ),
                )
            }
        }
        if (losers.isNotEmpty()) {
            source.sendFeedback(Component.literal("  Worst Losers:"))
            for ((i, r) in losers.withIndex()) {
                val eff = r.profitPer100MVolume?.let { " | ${formatSignedCompact(it)}/100M" }.orEmpty()
                source.sendFeedback(
                    Component.literal(
                        String.format(
                            Locale.US,
                            "   %d. %s: %s (%d trades%s)",
                            i + 1,
                            r.displayName,
                            formatSignedCompact(r.totalRealizedProfit),
                            r.tradeCount,
                            eff,
                        ),
                    ),
                )
            }
        }
        return Command.SINGLE_SUCCESS
    }

    private fun cmdStatsHistory(source: FabricClientCommandSource): Int {
        val totals = profitLedger.multiDayTotals()
        fun effLabel(profit: Double, vol: Double): String =
            if (vol >= 1_000_000.0) " (${formatSignedCompact(profit / (vol / 100_000_000.0))}/100M)" else ""
        source.sendFeedback(
            Component.literal(
                "[BazaarFlipper] History: Today ${formatSignedCompact(totals.todayProfit)}${effLabel(totals.todayProfit, totals.todayVolume)} | " +
                    "7d ${formatSignedCompact(totals.last7dProfit)}${effLabel(totals.last7dProfit, totals.last7dVolume)} | " +
                    "All-Time ${formatSignedCompact(totals.allTimeProfit)} (${totals.allTimeTrades} trades)",
            ),
        )
        val days = profitLedger.dailyHistorySnapshot(maxDays = 7)
        for (d in days) {
            val eff = d.profitPer100MVolume?.let { " | ${formatSignedCompact(it)}/100M" }.orEmpty()
            source.sendFeedback(
                Component.literal(
                    "  ${d.utcDate}: ${formatSignedCompact(d.realizedProfitCoins)} | vol ${formatCompact(d.volumeCoins)}$eff | ${d.tradeCount} trades (${d.winCount}W/${d.lossCount}L)",
                ),
            )
        }
        return Command.SINGLE_SUCCESS
    }

    private fun cmdStatsExport(source: FabricClientCommandSource): Int {
        exportProfitCsvNow()
            .onSuccess { res ->
                ModTelemetry.info("profit", "Exported CSVs: ${res.tradesPath.fileName} (${res.tradeRowCount} rows), ${res.dailyPath.fileName} (${res.dailyRowCount} days)")
                source.sendFeedback(
                    Component.literal(
                        "[BazaarFlipper] Exported ${res.tradeRowCount} trades & ${res.dailyRowCount} daily summaries to ${res.tradesPath.parent.fileName}/${res.tradesPath.fileName}",
                    ),
                )
            }
            .onFailure { ex ->
                source.sendError(Component.literal("[BazaarFlipper] CSV export failed: ${ex.message}"))
            }
        return Command.SINGLE_SUCCESS
    }

    private fun cmdQuarantineList(source: FabricClientCommandSource): Int {
        val items = automation.orderTracker.activeQuarantinedItems()
        if (items.isEmpty()) {
            source.sendFeedback(Component.literal("[BazaarFlipper] No items are currently quarantined."))
            return Command.SINGLE_SUCCESS
        }
        source.sendFeedback(Component.literal("[BazaarFlipper] Quarantined items (${items.size}):"))
        for (q in items) {
            val mins = q.remainingSeconds / 60L
            val secs = q.remainingSeconds % 60L
            source.sendFeedback(
                Component.literal("  - ${q.displayName} (${mins}m ${secs}s left): ${q.reason} — /bzflip unquarantine ${q.displayName}"),
            )
        }
        return Command.SINGLE_SUCCESS
    }

    private fun cmdUnquarantine(source: FabricClientCommandSource, itemRaw: String): Int {
        val clean = TextSanitizer.vanillaChatText(itemRaw).trim()
        if (clean.isEmpty()) {
            source.sendError(Component.literal("[BazaarFlipper] Usage: /bzflip unquarantine <item>"))
            return Command.SINGLE_SUCCESS
        }
        val removed = automation.orderTracker.unquarantineItem(clean)
        if (!removed) {
            source.sendFeedback(Component.literal("[BazaarFlipper] '$clean' is not currently quarantined."))
            return Command.SINGLE_SUCCESS
        }
        recomputeAnalysis()
        ModTelemetry.info("orders", "Unquarantined '$clean'")
        source.sendFeedback(Component.literal("[BazaarFlipper] Released '$clean' from quarantine."))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdStats(source: FabricClientCommandSource): Int {
        val cfg = BazaarFlipperClient.config
        val snap = profitLedger.snapshot(cfg.dailyBazaarLimitCoins)
        val summary = automation.orderTracker.sessionSummary()
        val perf = profitLedger.itemPerformance().values
        val avgFillLabel = summary.avgFillSeconds?.let { String.format(Locale.US, "%.0fs", it) } ?: "n/a"
        val header = buildString {
            append("[BazaarFlipper] Stats: session=").append(formatSignedCompact(snap.sessionRealizedProfit))
            append(" (").append(formatSignedCompact(snap.realizedProfitPerHour)).append("/h)")
            append(" | runtime=").append(FlipHudOverlay.formatDuration(snap.activeRunSeconds))
            append(" | 24h=").append(formatSignedCompact(snap.last24hRealizedProfit))
            append(" | fills=").append(summary.totalFills)
            append(" | outbids=").append(summary.totalOutbidCancels)
            append(" | stales=").append(summary.totalStaleCancels)
            append(" | avgFill=").append(avgFillLabel)
        }
        source.sendFeedback(Component.literal(header))
        val topWinners = perf.filter { it.totalRealizedProfit > 0.0 }
            .sortedByDescending { it.totalRealizedProfit }
            .take(3)
        if (topWinners.isNotEmpty()) {
            val winnersText = topWinners.joinToString(" | ") {
                "${it.displayName} ${formatSignedCompact(it.totalRealizedProfit)} (${it.tradeCount}t)"
            }
            source.sendFeedback(Component.literal("[BazaarFlipper] Top earners (24h): $winnersText"))
        }
        val topLosers = perf.filter { it.totalRealizedProfit < 0.0 }
            .sortedBy { it.totalRealizedProfit }
            .take(3)
        if (topLosers.isNotEmpty()) {
            val losersText = topLosers.joinToString(" | ") {
                "${it.displayName} ${formatSignedCompact(it.totalRealizedProfit)} (${it.tradeCount}t)"
            }
            source.sendFeedback(Component.literal("[BazaarFlipper] Losing items (24h): $losersText — use /bzflip disable <item>"))
        }
        return Command.SINGLE_SUCCESS
    }

    private fun cmdClearDailyLimit(source: FabricClientCommandSource): Int {
        automation.clearDailyLimitBlock()
        ModTelemetry.info("auto", "Cleared daily Bazaar limit block via /bzflip limit clear")
        source.sendFeedback(Component.literal("[BazaarFlipper] Daily Bazaar limit block cleared."))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdProfitStatus(source: FabricClientCommandSource): Int {
        val cfg = BazaarFlipperClient.config
        val snap = profitLedger.snapshot(cfg.dailyBazaarLimitCoins)
        val openPositions = profitLedger.openPositionCount()
        val msg = buildString {
            append("[BazaarFlipper] Profit: session=").append(formatSignedCompact(snap.sessionRealizedProfit))
            append(" (").append(formatSignedCompact(snap.realizedProfitPerHour)).append("/h)")
            append(" | runtime=").append(FlipHudOverlay.formatDuration(snap.activeRunSeconds))
            append(" | 24h=").append(formatSignedCompact(snap.last24hRealizedProfit))
            append(" | all=").append(formatSignedCompact(snap.allTimeRealizedProfit))
            append(" | tied=").append(formatCompact(snap.coinsTiedUp))
            append(" (").append(openPositions).append(" pos)")
            append(" | daily=").append(formatCompact(snap.dailyVolumeUsedCoins)).append('/').append(formatCompact(cfg.dailyBazaarLimitCoins))
        }
        source.sendFeedback(Component.literal(msg))
        return Command.SINGLE_SUCCESS
    }

    fun resetSessionProfit(): String {
        profitLedger.startNewSession()
        autoUnwindGuard.resyncProfitBaseline(0.0)
        automation.orderTracker.resetSessionSummary()
        if (automation.mode == AutomationMode.AUTO_FLIP && !automation.isPaused()) {
            profitLedger.onAutoFlipStarted()
        }
        saveLedgerQuietly()
        ModTelemetry.info("profit", "Reset session profit stats & runtime timer (preserved open positions)")
        return "Reset session profit & runtime timer (open positions preserved; use /bzflip profit clearpositions to clear stale positions)."
    }

    fun resetSessionProfitFromUi() {
        val msg = resetSessionProfit()
        runCatching { Minecraft.getInstance() }.getOrNull()?.player?.sendSystemMessage(
            Component.literal("[BazaarFlipper] $msg"),
        )
    }

    private fun cmdProfitReset(source: FabricClientCommandSource): Int {
        val msg = resetSessionProfit()
        source.sendFeedback(Component.literal("[BazaarFlipper] $msg"))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdProfitClearPositions(source: FabricClientCommandSource): Int {
        val cleared = profitLedger.clearAllPositions()
        automation.orderJournal.clearAllUnderwater(reason = "positions_cleared")
        saveLedgerQuietly()
        ModTelemetry.info("profit", "Cleared $cleared open positions from profit ledger")
        source.sendFeedback(Component.literal("[BazaarFlipper] Cleared $cleared open positions from profit ledger."))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdPinFlip(source: FabricClientCommandSource, rawItem: String): Int {
        val clean = TextSanitizer.vanillaChatText(rawItem).trim()
        val slug = GuiBazaarMarketSource.normalizeItemId(clean)
        if (slug.isBlank()) {
            source.sendError(Component.literal("[BazaarFlipper] Usage: /bzflip pin <item>"))
            return Command.SINGLE_SUCCESS
        }
        val current = BazaarFlipperClient.appConfig
        val nextPinned = current.flipTable.pinnedItems.toMutableSet().apply { add(slug) }
        val updated = current.copy(flipTable = current.flipTable.copy(pinnedItems = nextPinned))
        BazaarFlipperClient.commitAppConfig(updated)
        recomputeAnalysis()
        ModTelemetry.info("filters", "Pinned preferred flip '$clean' ($slug)")
        source.sendFeedback(Component.literal("[BazaarFlipper] Pinned '$clean' (${updated.filters.pinnedItemScoreBoost}x score boost)."))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdUnpinFlip(source: FabricClientCommandSource, rawItem: String): Int {
        val clean = TextSanitizer.vanillaChatText(rawItem).trim()
        val slug = GuiBazaarMarketSource.normalizeItemId(clean)
        if (slug.isBlank()) {
            source.sendError(Component.literal("[BazaarFlipper] Usage: /bzflip unpin <item>"))
            return Command.SINGLE_SUCCESS
        }
        val current = BazaarFlipperClient.appConfig
        val nextPinned = current.flipTable.pinnedItems.filterTo(LinkedHashSet()) {
            GuiBazaarMarketSource.normalizeItemId(it) != slug && !it.equals(clean, ignoreCase = true)
        }
        if (nextPinned.size == current.flipTable.pinnedItems.size) {
            source.sendFeedback(Component.literal("[BazaarFlipper] '$clean' is not currently pinned."))
            return Command.SINGLE_SUCCESS
        }
        val updated = current.copy(flipTable = current.flipTable.copy(pinnedItems = nextPinned))
        BazaarFlipperClient.commitAppConfig(updated)
        recomputeAnalysis()
        ModTelemetry.info("filters", "Unpinned flip '$clean' ($slug)")
        source.sendFeedback(Component.literal("[BazaarFlipper] Unpinned '$clean'."))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdDisableFlip(source: FabricClientCommandSource, rawItem: String): Int {
        val clean = TextSanitizer.vanillaChatText(rawItem).trim()
        val slug = GuiBazaarMarketSource.normalizeItemId(clean)
        if (slug.isBlank()) {
            source.sendError(Component.literal("[BazaarFlipper] Usage: /bzflip disable <item>"))
            return Command.SINGLE_SUCCESS
        }
        val current = BazaarFlipperClient.appConfig
        val nextBlacklist = current.filters.blacklist.toMutableSet().apply { add(slug) }
        val updated = current.copy(filters = current.filters.copy(blacklist = nextBlacklist))
        BazaarFlipperClient.commitAppConfig(updated)
        recomputeAnalysis()
        ModTelemetry.info("filters", "Disabled flip '$clean' ($slug)")
        source.sendFeedback(Component.literal("[BazaarFlipper] Disabled flip '$clean' ($slug)."))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdEnableFlip(source: FabricClientCommandSource, rawItem: String): Int {
        val clean = TextSanitizer.vanillaChatText(rawItem).trim()
        val slug = GuiBazaarMarketSource.normalizeItemId(clean)
        if (slug.isBlank()) {
            source.sendError(Component.literal("[BazaarFlipper] Usage: /bzflip enable <item>"))
            return Command.SINGLE_SUCCESS
        }
        val current = BazaarFlipperClient.appConfig
        val nextBlacklist = current.filters.blacklist.filterTo(LinkedHashSet()) {
            GuiBazaarMarketSource.normalizeItemId(it) != slug && !it.equals(clean, ignoreCase = true)
        }
        if (nextBlacklist.size == current.filters.blacklist.size) {
            source.sendFeedback(Component.literal("[BazaarFlipper] '$clean' is not currently disabled."))
            return Command.SINGLE_SUCCESS
        }
        val updated = current.copy(filters = current.filters.copy(blacklist = nextBlacklist))
        BazaarFlipperClient.commitAppConfig(updated)
        recomputeAnalysis()
        ModTelemetry.info("filters", "Re-enabled flip '$clean' ($slug)")
        source.sendFeedback(Component.literal("[BazaarFlipper] Re-enabled flip '$clean' ($slug)."))
        return Command.SINGLE_SUCCESS
    }

    private fun cmdOrderBuy(source: FabricClientCommandSource, qty: Int, item: String): Int {
        val cleanItem = TextSanitizer.vanillaChatText(item)
        val started = requireRiskAgreementOrPrompt("Buy Order (${qty}x $cleanItem)") {
            val err = automation.startBuyOrder(item, qty, customUnitPrice = null)
            val player = runCatching { Minecraft.getInstance() }.getOrNull()?.player
            if (err != null) {
                player?.sendSystemMessage(Component.literal("[BazaarFlipper] $err"))
            } else {
                ModTelemetry.info("auto", "Started buy order flow: ${qty}x $item")
                player?.sendSystemMessage(Component.literal("[BazaarFlipper] Starting buy order: ${qty}x $cleanItem"))
            }
        }
        if (!started) {
            source.sendFeedback(Component.literal("[BazaarFlipper] Please review and accept the Disclaimer & Risk Agreement to start automation."))
        }
        return Command.SINGLE_SUCCESS
    }

    private fun cmdOrderSell(source: FabricClientCommandSource, item: String): Int {
        val cleanItem = TextSanitizer.vanillaChatText(item)
        val started = requireRiskAgreementOrPrompt("Sell Offer ($cleanItem)") {
            val err = automation.startSellOffer(item, customUnitPrice = null)
            val player = runCatching { Minecraft.getInstance() }.getOrNull()?.player
            if (err != null) {
                player?.sendSystemMessage(Component.literal("[BazaarFlipper] $err"))
            } else {
                ModTelemetry.info("auto", "Started sell offer flow: $item")
                player?.sendSystemMessage(Component.literal("[BazaarFlipper] Starting sell offer: $cleanItem"))
            }
        }
        if (!started) {
            source.sendFeedback(Component.literal("[BazaarFlipper] Please review and accept the Disclaimer & Risk Agreement to start automation."))
        }
        return Command.SINGLE_SUCCESS
    }

    private fun cmdOrderManage(source: FabricClientCommandSource): Int {
        val started = requireRiskAgreementOrPrompt("Manage Orders") {
            automation.startManageOrders()
            ModTelemetry.info("auto", "Started manage orders flow")
            runCatching { Minecraft.getInstance() }.getOrNull()?.player?.sendSystemMessage(
                Component.literal("[BazaarFlipper] Opening Manage Orders to claim filled items/coins..."),
            )
        }
        if (!started) {
            source.sendFeedback(Component.literal("[BazaarFlipper] Please review and accept the Disclaimer & Risk Agreement to start automation."))
        }
        return Command.SINGLE_SUCCESS
    }

    fun applyUpdatedConfig(newConfig: com.bazaarflipper.config.ModConfig) {
        BazaarFlipperClient.onConfigUpdated(newConfig)
        recomputeAnalysis()
        ModTelemetry.info(
            "config",
            "Saved & applied settings (src=${newConfig.marketSourceMode}, nav=${newConfig.bazaarNavigationMode}, tax=${newConfig.bazaarFlipperUpgrade})",
        )
    }

    fun allKeybindings(): List<KeyMapping> {
        if (!registered) return emptyList()
        return listOf(
            openSettingsKey,
            toggleFlippingKey,
            pauseFlippingKey,
            emergencyStopKey,
            toggleHudKey,
            openHudEditorKey,
            toggleNoRenderKey,
        )
    }

    fun findKeyConflicts(mapping: KeyMapping, client: Minecraft = Minecraft.getInstance()): List<String> {
        if (mapping.isUnbound) return emptyList()
        return client.options.keyMappings
            .filter { other -> other !== mapping && !other.isUnbound && other.same(mapping) }
            .map { it.name }
    }

    private fun markQuickSetupShownIfNeeded() {
        val current = BazaarFlipperClient.appConfig
        if (!current.general.quickSetupShown) {
            BazaarFlipperClient.commitAppConfig(
                current.copy(general = current.general.copy(quickSetupShown = true)),
            )
        }
    }

    private fun toggleFlipping(client: Minecraft) {
        if (automation.isRunning()) {
            autoRecovery.reset(clearAttempts = true)
            anomalyDetector.reset()
            transferPauseStartedAtMs = 0L
            autoUnwindGuard.onStoppedOrUnwindStarted()
            profitLedger.onAutoFlipStopped()
            val aborted = automation.stop("Flipping paused (key G)")
            saveLedgerQuietly()
            ModTelemetry.info("auto", aborted.reason)
            client.player?.sendSystemMessage(Component.literal("[BazaarFlipper] ${aborted.reason}"))
        } else {
            requireRiskAgreementOrPrompt("Auto-Flip") {
                markQuickSetupShownIfNeeded()
                beginAutoFlipRun(runMaxMinutesOverride = null)
                ModTelemetry.info("auto", "Started diversified auto-flip loop (key G)")
                client.player?.sendSystemMessage(
                    Component.literal("[BazaarFlipper] Auto-flip started (key G). Press G/K to stop."),
                )
            }
        }
    }

    private fun toggleHud(): Boolean {
        val cur = BazaarFlipperClient.appConfig
        val nextEnabled = !cur.hud.enabled
        BazaarFlipperClient.commitAppConfig(cur.copy(hud = cur.hud.copy(enabled = nextEnabled)))
        return nextEnabled
    }

    fun shouldHoldEngineForUserScreen(screen: Screen?): Boolean =
        screen is McScreenAdapter || screen is ChatScreen

    private fun formatHudToggleFeedback(enabled: Boolean): String =
        if (!enabled) {
            "HUD disabled."
        } else if (BazaarFlipperClient.appConfig.hud.hideWhenIdle && !automation.isRunning()) {
            "HUD enabled (hidden while idle — will appear when flipping starts)."
        } else {
            "HUD enabled."
        }

    private fun onEndTick(client: Minecraft) {
        while (toggleHudKey.consumeClick()) {
            val enabled = toggleHud()
            client.player?.sendSystemMessage(
                Component.literal("[BazaarFlipper] ${formatHudToggleFeedback(enabled)}")
            )
        }
        while (emergencyStopKey.consumeClick()) {
            autoRecovery.reset(clearAttempts = true)
            anomalyDetector.reset()
            transferPauseStartedAtMs = 0L
            autoUnwindGuard.onStoppedOrUnwindStarted()
            profitLedger.onAutoFlipStopped()
            val aborted = automation.stop("Emergency stop (key K)")
            saveLedgerQuietly()
            ModTelemetry.warn("auto", aborted.reason)
            client.player?.sendSystemMessage(Component.literal("[BazaarFlipper] ${aborted.reason}"))
        }
        while (toggleFlippingKey.consumeClick()) {
            toggleFlipping(client)
        }
        while (pauseFlippingKey.consumeClick()) {
            togglePauseFromAnyScreen(client)
        }
        while (openHudEditorKey.consumeClick()) {
            pendingOpenHudEditor = true
        }
        while (toggleNoRenderKey.consumeClick()) {
            toggleNoRenderFromAnyScreen(client)
        }
        while (openSettingsKey.consumeClick()) {
            pendingOpenSettings = true
        }
        val liveCfgForNoRender = BazaarFlipperClient.config
        NoRenderController.tick(
            client = client,
            automationMode = automation.mode,
            automationPaused = automation.isPaused(),
            autoEnableSetting = liveCfgForNoRender.autoNoRenderWhileFlipping,
            fpsCap = liveCfgForNoRender.noRenderFpsCap,
        )
        if (pendingOpenRiskAgreement) {
            pendingOpenRiskAgreement = false
            val appCfg = BazaarFlipperClient.appConfig
            val cs = if (appCfg.appearance.roundedCorners) CornerStyle.ROUNDED else CornerStyle.SQUARE
            client.gui.setScreen(
                RiskAgreementScreen(
                    parent = client.gui.screen(),
                    alreadyAccepted = RiskAgreement.isAccepted(appCfg),
                    statusText = RiskAgreement.formatAcceptedStatus(appCfg),
                    pendingActionLabel = riskAgreementGate.pendingActionLabel,
                    paletteProvider = ::activeThemePalette,
                    cornerStyle = cs,
                    reducedMotion = appCfg.appearance.reduceMotion,
                    onAccept = ::acceptRiskAgreementNow,
                    onDecline = ::declineRiskAgreementNow,
                ),
            )
            return
        }
        if (pendingOpenFancyMenuWarning) {
            pendingOpenFancyMenuWarning = false
            val appCfg = BazaarFlipperClient.appConfig
            val cs = if (appCfg.appearance.roundedCorners) CornerStyle.ROUNDED else CornerStyle.SQUARE
            client.gui.setScreen(
                FancyMenuWarningScreen(
                    parent = client.gui.screen(),
                    pendingActionLabel = fancyMenuWarningGate.pendingActionLabel,
                    skyblockerDetected = isSkyblockerLoaded(),
                    paletteProvider = ::activeThemePalette,
                    cornerStyle = cs,
                    reducedMotion = appCfg.appearance.reduceMotion,
                    onContinue = ::continuePastFancyMenuWarning,
                    onCancel = ::cancelFancyMenuWarning,
                ),
            )
            return
        }
        if (pendingOpenChangelog) {
            pendingOpenChangelog = false
            val appCfg = BazaarFlipperClient.appConfig
            val cs = if (appCfg.appearance.roundedCorners) CornerStyle.ROUNDED else CornerStyle.SQUARE
            client.gui.setScreen(
                ChangelogScreen(
                    parent = client.gui.screen(),
                    currentVersion = BazaarFlipperClient.modVersion,
                    paletteProvider = ::activeThemePalette,
                    cornerStyle = cs,
                    reducedMotion = appCfg.appearance.reduceMotion,
                    onMarkSeen = ::markChangelogSeenNow,
                ),
            )
            return
        }
        if (pendingOpenHudEditor) {
            pendingOpenHudEditor = false
            val appCfg = BazaarFlipperClient.appConfig
            val cs = if (appCfg.appearance.roundedCorners) CornerStyle.ROUNDED else CornerStyle.SQUARE
            client.gui.setScreen(
                HudEditorScreen(
                    parent = client.gui.screen(),
                    initialLayout = appCfg.hud,
                    paletteProvider = ::activeThemePalette,
                    cornerStyle = cs,
                    reducedMotion = appCfg.appearance.reduceMotion,
                    onCommit = { updatedHud ->
                        BazaarFlipperClient.commitAppConfig(BazaarFlipperClient.appConfig.copy(hud = updatedHud))
                        client.player?.sendSystemMessage(Component.literal("[BazaarFlipper] HUD layout saved."))
                    },
                )
            )
            return
        }
        if (pendingOpenSettings) {
            pendingOpenSettings = false
            client.gui.setScreen(
                ModernSettingsScreen(
                    parent = client.gui.screen(),
                    initialAppConfig = BazaarFlipperClient.appConfig,
                    configDir = configPath.parent,
                    themeManager = themeManager,
                    onPreview = { preview ->
                        val live = BazaarFlipperClient.appConfig
                        BazaarFlipperClient.previewAppConfig(
                            FancyMenuWarning.preserveDismissed(
                                ChangelogCatalog.preserveState(
                                    RiskAgreement.preserveAcceptance(preview, live),
                                    live,
                                ),
                                live,
                            ),
                        )
                        recomputeAnalysis()
                    },
                    onCommit = { updated ->
                        val live = BazaarFlipperClient.appConfig
                        val preserved = FancyMenuWarning.preserveDismissed(
                            ChangelogCatalog.preserveState(
                                RiskAgreement.preserveAcceptance(updated, live),
                                live,
                            ),
                            live,
                        )
                        BazaarFlipperClient.commitAppConfig(preserved)
                        recomputeAnalysis()
                        ModTelemetry.info(
                            "config",
                            "Saved & applied settings (schema=${preserved.schemaVersion}, theme=${preserved.appearance.themeId}, src=${preserved.dataSource.marketSourceMode}, nav=${preserved.orders.bazaarNavigationMode})",
                        )
                        client.player?.sendSystemMessage(Component.literal("[BazaarFlipper] Settings saved & applied."))
                    },
                    onRevert = { original ->
                        val live = BazaarFlipperClient.appConfig
                        val reverted = FancyMenuWarning.preserveDismissed(
                            ChangelogCatalog.preserveState(
                                RiskAgreement.preserveAcceptance(original, live),
                                live,
                            ),
                            live,
                        )
                        if (reverted.general.riskAgreementAcceptedVersion != original.general.riskAgreementAcceptedVersion) {
                            // User accepted Risk Agreement from About (which saved previewed edits to disk),
                            // then chose Discard -> persist the reverted settings while preserving acceptance!
                            BazaarFlipperClient.commitAppConfig(reverted)
                        } else {
                            // Changelog seen/notified flags were persisted directly onto ConfigStore.current
                            // without flushing unsaved drafts, so reverting memory preview is sufficient.
                            BazaarFlipperClient.previewAppConfig(reverted)
                        }
                        recomputeAnalysis()
                    },
                )
            )
            return
        }

        val player = client.player
        val level = client.level
        if (player == null || level == null) {
            // Preserve active auto-recovery, user-paused runs across warps, AND brief Hypixel
            // server reconfigurations (where client.player/level go null before Limbo/kick chat);
            // real connection closes are handled by ClientPlayConnectionEvents.DISCONNECT.
            if (autoRecovery.isActive() || automation.isPaused()) {
                return
            }
            val cfg = BazaarFlipperClient.config
            val recoverableMode = automation.mode == AutomationMode.AUTO_FLIP || automation.mode == AutomationMode.SELL_THEM_OFF
            if (cfg.autoRecoveryEnabled && recoverableMode) {
                if (transferPauseStartedAtMs == 0L) {
                    transferPauseStartedAtMs = System.currentTimeMillis()
                    automation.pause("World switch detected (awaiting server status)")
                    ModTelemetry.info("recovery", "Paused active ${automation.mode} during server transfer; waiting for server status")
                }
                return
            }
            if (wasInWorld) {
                wasInWorld = false
                onDisconnect()
            }
            return
        }
        wasInWorld = true
        if (transferPauseStartedAtMs > 0L) {
            val nowTransfer = System.currentTimeMillis()
            if (autoRecovery.isActive() || !automation.isPaused()) {
                transferPauseStartedAtMs = 0L
            } else if (nowTransfer - transferPauseStartedAtMs >= WORLD_TRANSFER_GRACE_MS) {
                transferPauseStartedAtMs = 0L
                val existingSafetyReason = automation.status().lastMessage
                    .takeIf { it.startsWith("Server safety auto-pause", ignoreCase = true) }
                val msg = if (existingSafetyReason != null) {
                    "Paused after world transfer ($existingSafetyReason)"
                } else {
                    "Unexpected world transfer/teleport detected without a server reboot or kick message — automation paused"
                }
                if (existingSafetyReason == null) {
                    automation.pauseForSafetyAnomaly(msg)
                }
                emitSafetyAnomalyAlert(player, msg, playSound = true, sendWebhook = true)
            }
        }

        BazaarFlipperClient.consumePendingConfigNotice()?.let { notice ->
            ModTelemetry.info("config", notice)
            player.sendSystemMessage(Component.literal("[BazaarFlipper] $notice"))
        }
        updateChecker.consumePendingNotice()?.let { notice ->
            player.sendSystemMessage(Component.literal(notice))
        }
        if (!welcomeHintShownThisSession && !BazaarFlipperClient.appConfig.general.quickSetupShown) {
            welcomeHintShownThisSession = true
            player.sendSystemMessage(
                Component.literal("[BazaarFlipper] Quick Setup: press [B] to pick your Profit Preset, Tax Tier & Flip Speed, then press [G] to start!"),
            )
        }
        if (!changelogHintShownThisSession &&
            ChangelogCatalog.shouldShowUpgradeChatNotice(BazaarFlipperClient.appConfig, BazaarFlipperClient.modVersion)
        ) {
            changelogHintShownThisSession = true
            BazaarFlipperClient.persistMetadataUpdate {
                ChangelogCatalog.markNotified(it, BazaarFlipperClient.modVersion)
            }
            player.sendSystemMessage(
                Component.literal(
                    "[BazaarFlipper] Updated to v${BazaarFlipperClient.modVersion}! Run /bzflip changelog or open Settings -> About -> What's New.",
                ),
            )
        }

        if (pendingPauseAlertSound) {
            pendingPauseAlertSound = false
            com.bazaarflipper.ui.compat.McGuiCompat.playAlertSound()
        }
        if (pendingCoflnetOutbidWake) {
            pendingCoflnetOutbidWake = false
            if (automation.isRunning()) {
                automation.notifyBackgroundOutbid()
            }
        }
        if (pendingBackgroundOutbidWake) {
            pendingBackgroundOutbidWake = false
            if (automation.isRunning()) {
                automation.notifyBackgroundOutbid()
            }
        }

        while (true) {
            val alert = pendingChatAlerts.poll() ?: break
            player.sendSystemMessage(Component.literal("[BazaarFlipper] $alert"))
        }

        cachedLivePurse = ScoreboardPurseReader.readLivePurse(client)
        cachedFreeSlots = ScoreboardPurseReader.countFreeMainInventorySlots(client)
        cachedHeldSellItems = findHeldFlipItemNames(player.inventory)

        val liveCfg = BazaarFlipperClient.config
        val nowMs = System.currentTimeMillis()

        if (pendingCloseScreenForLagHop) {
            pendingCloseScreenForLagHop = false
            anomalyDetector.onModScreenAction(nowMs)
            if (client.gui.screen() != null) {
                player.closeContainer()
            }
        }
        when (
            val recAction = autoRecovery.tick(
                livePurse = cachedLivePurse,
                hasPlayer = true,
                delaySec = liveCfg.autoRecoveryDelaySec,
                maxRetries = liveCfg.autoRecoveryMaxRetries,
                nowMs = nowMs,
            )
        ) {
            RecoveryAction.None -> Unit
            is RecoveryAction.Scheduled -> {
                val msg = "Auto-recovery retry scheduled in ${recAction.waitSeconds}s (attempt ${recAction.attempt}/${recAction.maxRetries})"
                ModTelemetry.info("recovery", msg)
                player.sendSystemMessage(Component.literal("[BazaarFlipper] $msg"))
                discordWebhook.notifyAutoRecovery("Retrying", msg, isError = false)
            }
            is RecoveryAction.SendCommand -> {
                val cleanCmd = TextSanitizer.vanillaChatText(recAction.command)
                anomalyDetector.onExpectedServerWarp(nowMs)
                ModTelemetry.info("recovery", "Command: /$cleanCmd (${recAction.reason})")
                player.sendSystemMessage(Component.literal("[BazaarFlipper] ${recAction.reason}"))
                player.connection.sendCommand(cleanCmd)
            }
            is RecoveryAction.ResumeFlipping -> {
                transferPauseStartedAtMs = 0L
                anomalyDetector.resetForPauseOrResume()
                ModTelemetry.info("recovery", recAction.summary)
                player.sendSystemMessage(Component.literal("[BazaarFlipper] ${recAction.summary}"))
                discordWebhook.notifyAutoRecovery("Resumed", recAction.summary, isError = false)
                if (automation.isRunning() && automation.isPaused()) {
                    automation.resumeFromRecovery()
                    if (automation.mode == AutomationMode.AUTO_FLIP) {
                        profitLedger.onAutoFlipStarted()
                    }
                }
            }
            is RecoveryAction.GiveUp -> {
                ModTelemetry.warn("recovery", recAction.reason)
                player.sendSystemMessage(Component.literal("[BazaarFlipper] ${recAction.reason}"))
                discordWebhook.notifyAutoRecovery("Gave Up", recAction.reason, isError = true)
            }
        }

        if (automation.mode == AutomationMode.AUTO_FLIP && !automation.isPaused()) {
            profitLedger.onAutoFlipStarted()
            val profitSnap = profitLedger.snapshot(liveCfg.dailyBazaarLimitCoins)
            val unwind = autoUnwindGuard.evaluate(
                currentRealizedProfitCoins = profitSnap.sessionRealizedProfit,
                dailyVolumeUsedCoins = profitSnap.dailyVolumeUsedCoins,
                dailyLimitCoins = liveCfg.dailyBazaarLimitCoins,
                configMaxMinutes = liveCfg.sessionAutoUnwindMinutes,
                configProfitTargetCoins = liveCfg.sessionProfitTargetCoins,
                configDailyLimitPercent = liveCfg.sessionDailyLimitStopPercent,
                nowMs = nowMs,
            )
            if (unwind != null) {
                val msg = "Auto-unwind triggered: ${unwind.reason} — starting Finish Selling"
                ModTelemetry.info("auto", msg)
                player.sendSystemMessage(Component.literal("[BazaarFlipper] $msg"))
                discordWebhook.notifyAutoUnwindTriggered(
                    reason = unwind.reason,
                    sessionProfitText = formatSignedCompact(profitSnap.sessionRealizedProfit),
                    dailyUsedText = String.format(Locale.US, "%.1f%% (%s)", unwind.dailyUsedPercent, formatCompact(profitSnap.dailyVolumeUsedCoins)),
                )
                profitLedger.onAutoFlipStopped()
                automation.startSellThemOff(ignoreStopLoss = false)
            } else if (
                liveCfg.discordHourlySummaryEnabled &&
                lastHourlyWebhookAtMs > 0L &&
                nowMs - lastHourlyWebhookAtMs >= HOURLY_WEBHOOK_INTERVAL_MS
            ) {
                lastHourlyWebhookAtMs = nowMs
                val summary = automation.orderTracker.sessionSummary()
                val profitPer100M = if (profitSnap.sessionVolumeCoins >= 1_000_000.0) {
                    formatSignedCompact(profitSnap.sessionRealizedProfit / (profitSnap.sessionVolumeCoins / 100_000_000.0))
                } else {
                    "n/a"
                }
                discordWebhook.notifyHourlySummary(
                    sessionProfitText = formatSignedCompact(profitSnap.sessionRealizedProfit),
                    profitPerHourText = "${formatSignedCompact(profitSnap.realizedProfitPerHour)}/h",
                    dailyVolumeText = "${formatCompact(profitSnap.dailyVolumeUsedCoins)} / ${formatCompact(liveCfg.dailyBazaarLimitCoins)}",
                    profitPer100MText = profitPer100M,
                    activeOrders = automation.activeOrdersCount,
                    fillsCount = summary.totalFills,
                )
            }
        } else {
            profitLedger.onAutoFlipStopped()
        }
        profitLedger.setOpenBuyOrderCoins(automation.activeBuyOrderCoins())

        syncBackgroundAndMouseState(client)

        val screen = client.gui.screen()

        var classified: ClassifiedBazaarScreen? = null
        var signOpen = false

        if (screen is AbstractSignEditScreen) {
            signOpen = true
        } else if (screen is AbstractContainerScreen<*> && screen.menu !== player.inventoryMenu) {
            val dump = ScreenCaptureController.snapshotContainerDump(screen, player)
            val parsed = BazaarScreenClassifier.classify(dump)
            classified = parsed
            if (parsed.kind == BazaarScreenKind.MANAGE_ORDERS && parsed.isManageOrdersLoaded) {
                automation.observeManageOrdersScreen(parsed)
            }
            if (parsed.kind != BazaarScreenKind.NON_BAZAAR) {
                maybeIngestGuiScreen(dump, parsed)
            }
        } else {
            lastFeedFingerprint = null
            settleTicks = 0
        }

        val hasSidebarObjective = ScoreboardPurseReader.hasSidebarObjective(client)
        val isActivelyFlipping = automation.isRunning() && !automation.isPaused() && !autoRecovery.isActive()
        val awaitingTransferStatus = transferPauseStartedAtMs > 0L && automation.isPaused() && !autoRecovery.isActive()
        val anomalies = anomalyDetector.observeTick(
            nowMs = nowMs,
            isActivelyFlipping = isActivelyFlipping,
            awaitingTransferStatus = awaitingTransferStatus,
            x = player.x,
            y = player.y,
            z = player.z,
            dimensionKey = level.dimension().toString(),
            hasSidebarObjective = hasSidebarObjective,
            livePurse = cachedLivePurse,
            isBazaarContainerOpen = classified != null && classified.kind != BazaarScreenKind.NON_BAZAAR,
            bazaarScreenTitle = classified?.title,
            isAnyScreenOpen = screen != null,
            isUserOverlayScreenOpen = shouldHoldEngineForUserScreen(screen),
        )
        for (anomaly in anomalies) {
            handleSafetyAnomaly(player, liveCfg, nowMs, anomaly)
        }

        if (!automation.isRunning()) {
            return
        }

        if (shouldHoldEngineForUserScreen(screen)) {
            automation.touchProgress()
            return
        }

        if (automation.isPaused()) {
            return
        }

        if (automation.isUrgentFillPending() && !automation.isPaused() &&
            (automation.mode == AutomationMode.AUTO_FLIP || automation.mode == AutomationMode.SELL_THEM_OFF)
        ) {
            automation.triggerUrgentManageSweep()
        }

        val action = automation.tick(classified, signOpen)
        executeAction(client, screen, action)
    }

    private fun emitSafetyAnomalyAlert(
        player: net.minecraft.client.player.LocalPlayer?,
        reason: String,
        playSound: Boolean = true,
        sendWebhook: Boolean = true,
    ) {
        ModTelemetry.warn("safety", reason)
        val cfg = BazaarFlipperClient.config
        if (playSound && cfg.alertOnAutomationPause) {
            val soundNow = System.currentTimeMillis()
            if (soundNow - lastPauseAlertSoundAtMs >= PAUSE_ALERT_SOUND_COOLDOWN_MS) {
                lastPauseAlertSoundAtMs = soundNow
                pendingPauseAlertSound = true
            }
        }
        if (player != null) {
            player.sendSystemMessage(Component.literal("[BazaarFlipper] ALERT: $reason"))
        } else {
            pendingChatAlerts.add("ALERT: $reason")
        }
        if (sendWebhook) {
            val profitSnap = profitLedger.snapshot(cfg.dailyBazaarLimitCoins)
            discordWebhook.notifyAlertPause(
                reason = reason,
                activeOrders = automation.activeOrdersCount,
                sessionProfitText = formatSignedCompact(profitSnap.sessionRealizedProfit),
            )
        }
    }

    private fun handleSafetyAnomaly(
        player: net.minecraft.client.player.LocalPlayer,
        cfg: com.bazaarflipper.config.ModConfig,
        nowMs: Long,
        anomaly: AnomalyEvent,
    ) {
        when (anomaly) {
            is AnomalyEvent.SilentLimboDetected -> {
                transferPauseStartedAtMs = 0L
                val secs = (anomaly.missingSidebarDurationMs / 1_000L).coerceAtLeast(1L)
                val reason = "Limbo detected (SkyBlock scoreboard missing for ${secs}s)"
                automation.clearSafetyAnomalyLatch()
                if (automation.isRunning() && !automation.isPaused()) {
                    automation.pause(reason)
                    profitLedger.onAutoFlipStopped()
                }
                emitSafetyAnomalyAlert(player, reason, playSound = true, sendWebhook = true)
                val recoverableMode = automation.mode == AutomationMode.AUTO_FLIP || automation.mode == AutomationMode.SELL_THEM_OFF
                if (cfg.autoRecoveryEnabled && recoverableMode) {
                    when (
                        val act = autoRecovery.onSilentLimboDetected(
                            reason = reason,
                            enabled = true,
                            delaySec = cfg.autoRecoveryDelaySec,
                            maxRetries = cfg.autoRecoveryMaxRetries,
                            nowMs = nowMs,
                        )
                    ) {
                        is RecoveryAction.Scheduled -> {
                            val msg = "Limbo detected — running /prototype -> /play skyblock -> /warp home in ${act.waitSeconds}s (attempt ${act.attempt}/${act.maxRetries})"
                            ModTelemetry.warn("recovery", msg)
                            player.sendSystemMessage(Component.literal("[BazaarFlipper] $msg"))
                            discordWebhook.notifyAutoRecovery("Limbo Recovery Scheduled", msg, isError = false)
                        }
                        is RecoveryAction.GiveUp -> {
                            ModTelemetry.warn("recovery", act.reason)
                            player.sendSystemMessage(Component.literal("[BazaarFlipper] ${act.reason}"))
                            discordWebhook.notifyAutoRecovery("Gave Up", act.reason, isError = true)
                        }
                        else -> Unit
                    }
                }
            }
            is AnomalyEvent.UnexpectedTeleport -> {
                val distText = String.format(Locale.US, "%.1f", anomaly.distanceBlocks)
                val reason = if (anomaly.dimensionChanged) {
                    "Unexpected dimension switch/teleport (${anomaly.fromDimension} -> ${anomaly.toDimension}, ${distText} blocks) without a server reboot — automation paused"
                } else {
                    "Unexpected player teleport (${distText} blocks from ${anomaly.fromX.toInt()},${anomaly.fromY.toInt()},${anomaly.fromZ.toInt()} to ${anomaly.toX.toInt()},${anomaly.toY.toInt()},${anomaly.toZ.toInt()}) without a server reboot — automation paused"
                }
                if (automation.isRunning()) {
                    automation.pauseForSafetyAnomaly(reason)
                    profitLedger.onAutoFlipStopped()
                }
                anomalyDetector.resetForPauseOrResume(clearPostTeleportWatch = false)
                emitSafetyAnomalyAlert(player, reason, playSound = true, sendWebhook = true)
            }
            is AnomalyEvent.UnexpectedMenuClose -> {
                if (anomaly.shouldPause) {
                    val reason = "Bazaar menu '${anomaly.screenTitle}' closed unexpectedly (${anomaly.recentCount}x in 60s without mod action or reboot) — automation paused"
                    if (automation.isRunning()) {
                        automation.pauseForSafetyAnomaly(reason)
                        profitLedger.onAutoFlipStopped()
                    }
                    anomalyDetector.resetForPauseOrResume(clearPostTeleportWatch = true)
                    emitSafetyAnomalyAlert(player, reason, playSound = true, sendWebhook = true)
                } else {
                    val reason = "Bazaar menu '${anomaly.screenTitle}' closed unexpectedly (no mod action or server reboot) — monitoring"
                    emitSafetyAnomalyAlert(player, reason, playSound = false, sendWebhook = false)
                    discordWebhook.notifyAutoRecovery("Safety Warning", reason, isError = true)
                }
            }
        }
    }

    private fun maybeIngestGuiScreen(dump: ScreenCaptureDump, classified: ClassifiedBazaarScreen) {
        val containerSlots = classified.slots
        val fp = ScreenFingerprint(
            title = classified.title,
            containerSlotCount = classified.containerSlotCount,
            containerSlots = containerSlots.sortedBy { it.slotIndex },
        )
        if (fp != lastFeedFingerprint) {
            lastFeedFingerprint = fp
            settleTicks = 0
            return
        }
        if (fp == lastIngestedFingerprint) {
            return
        }
        settleTicks++
        if (settleTicks < GUI_SETTLE_TICKS) {
            return
        }
        lastIngestedFingerprint = fp
        val quotes = guiSource.ingest(dump)
        if (quotes.isNotEmpty()) {
            recomputeAnalysis()
            ModTelemetry.debug("gui", "Ingested ${quotes.size} quotes from '${classified.title}' (${classified.kind}/${classified.viewMode})")
        }
    }

    private fun executeAction(
        client: Minecraft,
        screen: net.minecraft.client.gui.screens.Screen?,
        action: AutomationAction,
    ) {
        val player = client.player ?: return
        when (action) {
            AutomationAction.None -> Unit
            is AutomationAction.SendCommand -> {
                val clean = TextSanitizer.vanillaChatText(action.command)
                anomalyDetector.onModScreenAction(System.currentTimeMillis())
                ModTelemetry.info("auto", "Command: /$clean")
                player.connection.sendCommand(clean)
            }
            is AutomationAction.ClickSlot -> {
                val input = if (action.shift) ContainerInput.QUICK_MOVE else ContainerInput.PICKUP
                anomalyDetector.onModScreenAction(System.currentTimeMillis())
                ModTelemetry.info("auto", "Click slot=${action.slotIndex} btn=${action.button} shift=${action.shift} (${action.reason})")
                client.gameMode?.handleContainerInput(action.containerId, action.slotIndex, action.button, input, player)
            }
            is AutomationAction.TypeSignAndSubmit -> {
                if (screen is AbstractSignEditScreen) {
                    anomalyDetector.onModScreenAction(System.currentTimeMillis())
                    val cleaned = TextSanitizer.vanillaChatText(action.text)
                    var safe = TextSanitizer.truncateToSignLimit(cleaned)
                    while (safe.isNotEmpty() && client.font.width(safe) > TextSanitizer.MAX_SIGN_WIDTH_PX) {
                        safe = safe.dropLast(1).trimEnd()
                    }
                    if (safe != cleaned) {
                        ModTelemetry.warn(
                            "auto",
                            "Sign text defensively truncated from '$cleaned' to '$safe' (fontWidth=${client.font.width(safe)}px)",
                        )
                    }
                    ModTelemetry.info("auto", "Sign input: '$safe' (${action.reason})")
                    // Verified MC 26.3 SDL line-0 clear before typing.
                    screen.keyPressed(
                        KeyEvent(InputConstants.KEY_A, InputConstants.KEYCODE_A, InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER)
                    )
                    screen.keyPressed(
                        KeyEvent(InputConstants.KEY_BACKSPACE, InputConstants.KEYCODE_BACKSPACE, 0)
                    )
                    for (ch in safe) {
                        screen.charTyped(CharacterEvent(ch.code))
                    }
                    screen.onClose()
                }
            }
            AutomationAction.CloseScreen -> {
                anomalyDetector.onModScreenAction(System.currentTimeMillis())
                ModTelemetry.debug("auto", "Closing container screen")
                player.closeContainer()
            }
            is AutomationAction.Completed -> {
                ModTelemetry.info("auto", "Completed: ${action.summary}")
                player.sendSystemMessage(Component.literal("[BazaarFlipper] ${action.summary}"))
                if (action.summary.startsWith(BazaarAutomationEngine.FINISH_SELLING_COMPLETE_PREFIX, ignoreCase = true) ||
                    action.summary.startsWith("Sell-off complete", ignoreCase = true)
                ) {
                    val profitSnap = profitLedger.snapshot(BazaarFlipperClient.config.dailyBazaarLimitCoins)
                    discordWebhook.notifySellOffComplete(
                        summary = action.summary,
                        sessionProfitText = formatSignedCompact(profitSnap.sessionRealizedProfit),
                        heldByStopLoss = action.summary.contains("stop-loss", ignoreCase = true),
                    )
                }
            }
            is AutomationAction.Aborted -> {
                ModTelemetry.warn("auto", "Aborted: ${action.reason}")
                if (action.closeScreen) {
                    anomalyDetector.onModScreenAction(System.currentTimeMillis())
                    player.closeContainer()
                }
                player.sendSystemMessage(Component.literal("[BazaarFlipper] ${action.reason}"))
            }
        }
    }

    private fun isItemBlacklisted(itemName: String): Boolean {
        val cfg = BazaarFlipperClient.config
        if (cfg.excludeEssence && EssenceItems.isEssenceItem(itemName)) return true
        val bl = cfg.blacklistedItems
        if (bl.isEmpty()) return false
        val slug = GuiBazaarMarketSource.normalizeItemId(itemName)
        return bl.any { GuiBazaarMarketSource.normalizeItemId(it) == slug || it.equals(itemName, ignoreCase = true) }
    }

    private fun findHeldFlipItemNames(inv: Inventory): List<String> {
        val activeSells = automation.activeSellItemIds()
        val heldIds = profitLedger.heldItemNames()
            .map { GuiBazaarMarketSource.normalizeItemId(it) to it }
            .filter { (slug, name) ->
                slug !in activeSells &&
                    !automation.isSellTemporarilyBlocked(name) &&
                    !isItemBlacklisted(name)
            }
            .toMap()
        if (heldIds.isEmpty()) return emptyList()
        val found = ArrayList<String>(heldIds.size)
        val seenSlugs = HashSet<String>(heldIds.size)
        for (i in 0 until Inventory.INVENTORY_SIZE) {
            val stack = inv.getItem(i)
            if (stack.isEmpty) continue
            val cleanName = TextSanitizer.vanillaChatText(stack.hoverName.string)
            val slug = GuiBazaarMarketSource.normalizeItemId(cleanName)
            val matched = heldIds[slug]
            if (matched != null && seenSlugs.add(slug)) {
                found.add(matched)
            }
        }
        // Essence lives in the virtual Essence pouch rather than player inventory slots.
        for ((slug, name) in heldIds) {
            if (EssenceItems.isEssenceItem(name, slug) && seenSlugs.add(slug)) {
                found.add(name)
            }
        }
        return found
    }

    private fun countInventoryItems(client: Minecraft, itemName: String): Int {
        val inv = client.player?.inventory ?: return 0
        val targetSlug = GuiBazaarMarketSource.normalizeItemId(itemName)
        var total = 0
        for (i in 0 until Inventory.INVENTORY_SIZE) {
            val stack = inv.getItem(i)
            if (stack.isEmpty) continue
            val cleanName = TextSanitizer.vanillaChatText(stack.hoverName.string)
            if (GuiBazaarMarketSource.normalizeItemId(cleanName) == targetSlug) {
                total += stack.count
            }
        }
        return total
    }

    internal fun formatCompact(value: Double): String {
        val abs = kotlin.math.abs(value)
        return when {
            abs >= 1_000_000_000.0 -> String.format(Locale.US, "%.1fB", value / 1_000_000_000.0)
            abs >= 1_000_000.0 -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
            abs >= 1_000.0 -> String.format(Locale.US, "%.1fk", value / 1_000.0)
            else -> String.format(Locale.US, "%.0f", value)
        }
    }

    internal fun formatSignedCompact(value: Double): String {
        val prefix = if (value > 0.0) "+" else ""
        return prefix + formatCompact(value)
    }
}
