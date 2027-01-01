package com.bazaarflipper.config

import kotlinx.serialization.Serializable

@Serializable
enum class BazaarTaxTier(
    val displayName: String,
    val taxPercent: Double,
    val taxRate: Double,
    val maxBazaarOrderSlots: Int,
) {
    NONE("No Upgrade", 1.25, 0.0125, 14),
    TIER_1("First Upgrade", 1.125, 0.01125, 21),
    TIER_2("Second Upgrade", 1.0, 0.0100, 28),
}

@Serializable
enum class MarketSourceMode {
    COFLNET,
    HYBRID,
    API,
    GUI,
}

@Serializable
enum class BazaarNavigationMode {
    DIRECT_COMMAND,
    MENU_TRAVERSAL,
    SEARCH_SIGN,
}

@Serializable
enum class FlipSortBy(val label: String) {
    SCORE("Score"),
    PROFIT_PER_ITEM("Net/u"),
    MARGIN_PERCENT("ROI%"),
    EST_PROFIT_PER_HOUR("Est./h"),
    VOLUME("Vol/h"),
    COMPETITION_FILL("Fill"),
}

@Serializable
enum class FlipStyle(
    val displayName: String,
    val maxSellFillMinutes: Double,
    val maxRoundTripMinutes: Double,
    val minSellToBuyRatio: Double,
    val outbidRelistCooldownSec: Long,
    val staleCancelMinutes: Double,
    val minOrderAgeBeforeCancelSec: Long,
) {
    ACTIVE(
        displayName = "Active (Short-Term)",
        maxSellFillMinutes = 25.0,
        maxRoundTripMinutes = 45.0,
        minSellToBuyRatio = 0.25,
        outbidRelistCooldownSec = 45L,
        staleCancelMinutes = 5.0,
        minOrderAgeBeforeCancelSec = 300L,
    ),
    PASSIVE(
        displayName = "Passive (Long-Term)",
        maxSellFillMinutes = 240.0,
        maxRoundTripMinutes = 480.0,
        minSellToBuyRatio = 0.10,
        outbidRelistCooldownSec = 300L,
        staleCancelMinutes = 45.0,
        minOrderAgeBeforeCancelSec = 900L,
    ),
}

@Serializable
enum class FlipSpeed(
    val displayName: String,
    val clickDelayMinMs: Long,
    val clickDelayMaxMs: Long,
    val thinkPauseMinMs: Long,
    val thinkPauseMaxMs: Long,
    val actionDelayMs: Long,
) {
    LEGIT(
        displayName = "Slow (Legit)",
        clickDelayMinMs = 460L,
        clickDelayMaxMs = 620L,
        thinkPauseMinMs = 2_000L,
        thinkPauseMaxMs = 4_000L,
        actionDelayMs = 540L,
    ),
    NORMAL(
        displayName = "Normal",
        clickDelayMinMs = 340L,
        clickDelayMaxMs = 480L,
        thinkPauseMinMs = 2_000L,
        thinkPauseMaxMs = 4_000L,
        actionDelayMs = 410L,
    ),
    MACH_FUCK(
        displayName = "Blatant (Mach Fuck)",
        clickDelayMinMs = 80L,
        clickDelayMaxMs = 140L,
        thinkPauseMinMs = 2_000L,
        thinkPauseMaxMs = 4_000L,
        actionDelayMs = 110L,
    ),
}

data class ModConfig(
    val bazaarFlipperUpgrade: BazaarTaxTier = BazaarTaxTier.NONE,
    val developerMode: Boolean = false,
    val updateCheckEnabled: Boolean = true,
    val flipStyle: FlipStyle = FlipStyle.ACTIVE,
    val flipSpeed: FlipSpeed = FlipSpeed.NORMAL,
    val minMarginCoins: Double = 100.0,
    val minMarginPercent: Double = 0.5,
    val minHourlyVolume: Double = 15.0,
    val preferKnownVolume: Boolean = true,
    val estimatedFillShare: Double = 0.15,
    val minEstimatedProfitPerHour: Double = 100_000.0,
    val minEstimatedTotalProfitCoins: Double = 0.0,
    val maxOrderBudgetCoins: Double = 50_000_000.0,
    val budgetFractionOfPurse: Double = 0.20,
    val pinnedItemScoreBoost: Double = 1.5,
    val maxSpreadRatio: Double = 1.35,
    val minOrderCount: Int = 1,
    val applyUndercut: Boolean = true,
    val requireVerifiedBazaarCatalog: Boolean = true,
    val excludeGardenMutations: Boolean = true,
    val excludeEssence: Boolean = false,
    val excludeShards: Boolean = true,
    val excludeUnstackables: Boolean = false,
    val excludeEnchantedBooks: Boolean = false,
    val maxResults: Int = 20,
    val maxPricePerItem: Double = 0.0,
    val orderSizeLimit: Int = 71_680,
    val allowedCategories: Set<String> = emptySet(),
    val pinnedItems: Set<String> = emptySet(),
    val favoritesOnly: Boolean = false,
    val blacklistedItems: Set<String> = emptySet(),
    val manipulationWarningEnabled: Boolean = true,
    val manipulationDeviationPercent: Double = 12.0,
    val manipulationMinVolume: Double = 25.0,
    val excludeManipulatedFlips: Boolean = true,
    val spikeRejectionEnabled: Boolean = true,
    val maxSpikeAbove7dMedianPercent: Double = 20.0,
    val sortBy: FlipSortBy = FlipSortBy.SCORE,
    val sortAscending: Boolean = false,
    val marketSourceMode: MarketSourceMode = MarketSourceMode.HYBRID,
    val bazaarNavigationMode: BazaarNavigationMode = BazaarNavigationMode.SEARCH_SIGN,
    val coflnetApiBaseUrl: String = "https://sky.coflnet.com",
    val coflnetSessionToken: String = "",
    val coflnetPollIntervalSec: Int = 60,
    val coflnetBatchSize: Int = 10,
    val apiBaseUrl: String = "https://api.hypixel.net",
    val apiKey: String = "",
    val bazaarApiPollIntervalSec: Int = 15,
    val maxActiveOrders: Int = 8,
    val dynamicSlotScalingEnabled: Boolean = false,
    val earlyPartialBuyHarvestEnabled: Boolean = false,
    val partialHarvestMinCoins: Double = 2_000_000.0,
    val timedStopLossEscapeMinutes: Int = 0,
    val maxSessionStopLossCoins: Double = 5_000_000.0,
    val sessionAutoUnwindMinutes: Int = 0,
    val sessionProfitTargetCoins: Double = 0.0,
    val sessionDailyLimitStopPercent: Double = 0.0,
    val autoRecoveryEnabled: Boolean = true,
    val autoRecoveryDelaySec: Int = 45,
    val autoRecoveryMaxRetries: Int = 3,
    val discordWebhookAlertsEnabled: Boolean = false,
    val discordHourlySummaryEnabled: Boolean = false,
    val requireLivePurseForAutoBuy: Boolean = true,
    val confirmPriceTolerancePercent: Double = 10.0,
    val minOrderAgeBeforeCancelSec: Long = 300L,
    val outbidRelistCooldownSec: Long = 45L,
    val orderCancelMinutesPerMillion: Double = 15.0,
    val cancelSuppressSec: Long = 30L,
    val actionDelayMs: Long = FlipSpeed.NORMAL.actionDelayMs,
    val thinkPauseEnabled: Boolean = true,
    val backgroundRunAndUngrabMouse: Boolean = true,
    val autoNoRenderWhileFlipping: Boolean = false,
    val noRenderFpsCap: Int = 10,
    val alertOnAutomationPause: Boolean = true,
    val humanizedPacingEnabled: Boolean = true,
    val naturalBreaksEnabled: Boolean = false,
    val dailyBazaarLimitCoins: Double = 15_000_000_000.0,
    val maxRelistLossPercent: Double = 5.0,
    val maxActiveOrdersPerItem: Int = 1,
    val maxSingleItemPursePercent: Double = 25.0,
    val purseFloorReserveCoins: Double = 0.0,
    val hudEnabled: Boolean = true,
    val hudX: Int = 8,
    val hudY: Int = 8,
    val debugLogging: Boolean = true,
) {
    val effectiveTaxRate: Double
        get() = bazaarFlipperUpgrade.taxRate

    val effectiveMaxActiveOrders: Int
        get() = maxActiveOrders.coerceIn(1, bazaarFlipperUpgrade.maxBazaarOrderSlots)

    val effectiveActionDelayMs: Long
        get() = if (developerMode) actionDelayMs else flipSpeed.actionDelayMs
}
