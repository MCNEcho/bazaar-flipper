package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarClientController
import com.bazaarflipper.client.BazaarOrderTracker
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.CancelDecision
import com.bazaarflipper.client.CapturedSlot
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.ObservedFillTiming
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.engine.FilterRejectionReason
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.engine.UnstackableItems
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.profit.RealizedProfitLedger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class Phase2UxAnalyticsAndControlsTest {
    @TempDir
    lateinit var tempDir: Path

    private fun fixturesRoot(): Path {
        val resource = javaClass.classLoader.getResource("fixtures/bazaar-captures")
        if (resource != null && resource.protocol == "file") {
            return Paths.get(resource.toURI())
        }
        return Paths.get("src/test/resources/fixtures/bazaar-captures")
    }

    private fun loadClassified(relativePath: String): ClassifiedBazaarScreen {
        val dump = ScreenCaptureCodec.fromJson(
            Files.readString(fixturesRoot().resolve(relativePath), StandardCharsets.UTF_8),
        )
        return BazaarScreenClassifier.classify(dump)
    }

    @Test
    fun `1 one-click Simple Mode exclusion toggles block Essence, Enchanted Books, and Unstackables cleanly`() {
        assertTrue(UnstackableItems.isEnchantedBook("Ultimate Wise 5", "ENCHANTMENT_ULTIMATE_WISE_5"))
        assertTrue(UnstackableItems.isEnchantedBook("Hot Potato Book", "HOT_POTATO_BOOK"))
        assertFalse(UnstackableItems.isEnchantedBook("Recombobulator 3000", "RECOMBOBULATOR_3000"))
        assertTrue(UnstackableItems.isUnstackableItem("Recombobulator 3000", "RECOMBOBULATOR_3000"))

        val essence = BazaarQuote("ESSENCE_WITHER", "Wither Essence", 2_000.0, 2_200.0, 5_000.0, 5_000.0, 10, 10)
        val book = BazaarQuote("ENCHANTMENT_ULTIMATE_WISE_5", "Ultimate Wise 5", 2_000_000.0, 2_200_000.0, 100.0, 100.0, 10, 10)
        val recomb = BazaarQuote("RECOMBOBULATOR_3000", "Recombobulator 3000", 8_000_000.0, 8_400_000.0, 200.0, 200.0, 10, 10)
        val diamond = BazaarQuote("ENCHANTED_DIAMOND", "Enchanted Diamond", 1_200.0, 1_400.0, 5_000.0, 5_000.0, 10, 10)
        val snap = MarketSnapshot("test", 10_000L, listOf(essence, book, recomb, diamond).associateBy { it.itemId })
        val baseCfg = ModConfig(requireVerifiedBazaarCatalog = false, minEstimatedProfitPerHour = 1_000.0)

        val allPass = FlipScorer.analyzeFlips(snap, baseCfg)
        assertEquals(setOf("ESSENCE_WITHER", "ENCHANTMENT_ULTIMATE_WISE_5", "RECOMBOBULATOR_3000", "ENCHANTED_DIAMOND"), allPass.passingCandidates.map { it.itemId }.toSet())

        val noEssence = FlipScorer.analyzeFlips(snap, baseCfg.copy(excludeEssence = true))
        assertFalse("ESSENCE_WITHER" in noEssence.passingCandidates.map { it.itemId })
        assertEquals(FilterRejectionReason.EXCLUDED_ESSENCE, noEssence.rejectedQuotes.single { it.quote.itemId == "ESSENCE_WITHER" }.primaryReason)

        val noBooks = FlipScorer.analyzeFlips(snap, baseCfg.copy(excludeEnchantedBooks = true))
        assertFalse("ENCHANTMENT_ULTIMATE_WISE_5" in noBooks.passingCandidates.map { it.itemId })
        assertTrue("RECOMBOBULATOR_3000" in noBooks.passingCandidates.map { it.itemId })
        assertEquals(FilterRejectionReason.EXCLUDED_ENCHANTED_BOOK, noBooks.rejectedQuotes.single { it.quote.itemId == "ENCHANTMENT_ULTIMATE_WISE_5" }.primaryReason)

        val noUnstack = FlipScorer.analyzeFlips(snap, baseCfg.copy(excludeUnstackables = true))
        assertFalse("RECOMBOBULATOR_3000" in noUnstack.passingCandidates.map { it.itemId })
        assertFalse("ENCHANTMENT_ULTIMATE_WISE_5" in noUnstack.passingCandidates.map { it.itemId })
        assertTrue("ENCHANTED_DIAMOND" in noUnstack.passingCandidates.map { it.itemId })
        assertTrue("ESSENCE_WITHER" in noUnstack.passingCandidates.map { it.itemId })

        // Attribute Shards (Hunting Box) are blocked when excludeShards=true while non-attribute shard materials stay tradable
        assertTrue(com.bazaarflipper.engine.ShardItems.isShardItem("Crow Shard", "SHARD_CROW"))
        assertTrue(com.bazaarflipper.engine.ShardItems.isShardItem("Abyssal Lanternfish Shard", "ABYSSAL_LANTERNFISH_SHARD"))
        assertTrue(com.bazaarflipper.engine.ShardItems.isShardItem("Crow Shard"))
        assertFalse(com.bazaarflipper.engine.ShardItems.isShardItem("Prismarine Shard", "PRISMARINE_SHARD"))
        assertFalse(com.bazaarflipper.engine.ShardItems.isShardItem("Enchanted Prismarine Shard", "ENCHANTED_PRISMARINE_SHARD"))
        assertFalse(com.bazaarflipper.engine.ShardItems.isShardItem("Spooky Shard", "SPOOKY_SHARD"))
        assertFalse(com.bazaarflipper.engine.ShardItems.isShardItem("Glacite Shard", "GLACITE_SHARD"))
        assertFalse(com.bazaarflipper.engine.ShardItems.isShardItem("Meteor Shard", "METEOR_SHARD"))
        assertFalse(com.bazaarflipper.engine.ShardItems.isShardItem("Thunder Shards", "THUNDER_SHARDS"))

        val crowShard = BazaarQuote("SHARD_CROW", "Crow Shard", 150_000.0, 175_000.0, 300.0, 300.0, 10, 10)
        val prismarineShard = BazaarQuote("ENCHANTED_PRISMARINE_SHARD", "Enchanted Prismarine Shard", 1_500.0, 1_800.0, 2_000.0, 2_000.0, 10, 10)
        val shardSnap = MarketSnapshot("test", 10_000L, listOf(crowShard, prismarineShard).associateBy { it.itemId })

        val shardsExcluded = FlipScorer.analyzeFlips(shardSnap, baseCfg.copy(excludeShards = true))
        assertFalse("SHARD_CROW" in shardsExcluded.passingCandidates.map { it.itemId })
        assertTrue("ENCHANTED_PRISMARINE_SHARD" in shardsExcluded.passingCandidates.map { it.itemId })
        assertEquals(FilterRejectionReason.EXCLUDED_SHARD, shardsExcluded.rejectedQuotes.single { it.quote.itemId == "SHARD_CROW" }.primaryReason)

        val shardsAllowed = FlipScorer.analyzeFlips(shardSnap, baseCfg.copy(excludeShards = false))
        assertTrue("SHARD_CROW" in shardsAllowed.passingCandidates.map { it.itemId })
        assertTrue("ENCHANTED_PRISMARINE_SHARD" in shardsAllowed.passingCandidates.map { it.itemId })
    }

    @Test
    fun `2 force sell-off bypasses stop-loss, while unclaimed filled BUY prevents premature sell-off completion, and slow observed fill never hard-rejects healthy flip`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val invWheat = CapturedSlot(60, 24, true, "minecraft:hay_block", 10, "Enchanted Wheat", emptyList())

        var nowMs = 1_000L
        // Normal sell-off holds crashed item via stop-loss
        val normalSellOff = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            heldSellItemProvider = { "Enchanted Wheat" },
            inventoryItemCountProvider = { 10 },
            itemCostBasisProvider = { 1_000.0 },
            marketTopPriceProvider = { _, _ -> 800.0 }, // -20% below cost -> stop-loss holds!
            maxRelistLossPercentProvider = { 5.0 },
        )
        normalSellOff.startSellThemOff(ignoreStopLoss = false)
        normalSellOff.tick(null, false)
        nowMs += 100L
        val normalResult = normalSellOff.tick(ordersBase.copy(activeOrders = emptyList(), playerInventorySlots = listOf(invWheat)), false)
        assertTrue(normalResult is AutomationAction.Completed && normalResult.summary.contains("stop-loss", ignoreCase = true))

        // Force sell-off bypasses stop-loss and immediately clicks inventory slot 60 to sell!
        val forceSellOff = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            heldSellItemProvider = { "Enchanted Wheat" },
            inventoryItemCountProvider = { 10 },
            itemCostBasisProvider = { 1_000.0 },
            marketTopPriceProvider = { _, _ -> 800.0 },
            maxRelistLossPercentProvider = { 5.0 },
        )
        forceSellOff.startSellThemOff(ignoreStopLoss = true)
        forceSellOff.tick(null, false)
        nowMs += 100L
        val forceClick = forceSellOff.tick(ordersBase.copy(activeOrders = emptyList(), playerInventorySlots = listOf(invWheat)), false) as AutomationAction.ClickSlot
        assertEquals(60, forceClick.slotIndex)

        // Phase 1 follow-up A: skipped stuck claim must NOT let SELL_THEM_OFF finish early with unclaimed filled BUY!
        val filledBuy = ActiveOrderEntry(20, "BUY", "Griffin Feather", 5, 5, 120_000.0, true, "BUY Griffin Feather", listOf("Filled: 5/5 100%!"), hasClaimable = true)
        val stuckSellOff = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            freeInventorySlotsProvider = { 10 },
            inventoryItemCountProvider = { 0 },
        )
        stuckSellOff.startSellThemOff()
        stuckSellOff.tick(null, false)
        repeat(BazaarAutomationEngine.MAX_CONSECUTIVE_CLAIM_ATTEMPTS) {
            nowMs += 1_200L
            assertEquals(20, (stuckSellOff.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false) as AutomationAction.ClickSlot).slotIndex)
        }
        nowMs += 1_200L
        val afterSkip = stuckSellOff.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false)
        assertFalse(afterSkip is AutomationAction.Completed, "Sell-off must wait instead of completing while filled BUY remains unclaimed")
        assertTrue(stuckSellOff.lastMessage.contains("unclaimed filled BUY", ignoreCase = true))

        // Phase 1 follow-up C: slow observed fill calibration lowers Est./h without hard-rejecting BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR!
        val quote = BazaarQuote("RECOMBOBULATOR_3000", "Recombobulator 3000", 8_000_000.0, 8_250_000.0, 60.0, 60.0, 10, 10)
        val cfg = ModConfig(minEstimatedProfitPerHour = 100_000.0)
        val rawPass = FlipScorer.evaluateQuote(quote, cfg, livePurse = 100_000_000.0)
        assertNotNull(rawPass)
        val slowObsPass = FlipScorer.evaluateQuote(
            quote,
            cfg,
            livePurse = 100_000_000.0,
            observedFillMinutesByItem = mapOf("RECOMBOBULATOR_3000" to ObservedFillTiming(180.0, 3, 180.0, 3)),
        )
        assertNotNull(slowObsPass, "Slow observed claim timing must NOT hard-reject a flip whose raw Est./h passes")
    }

    @Test
    fun `3 session analytics summary, v8 to v9 migration, and Coflnet priority hints work cleanly`() {
        var nowMs = 1_000_000L
        val tracker = BazaarOrderTracker(clockMs = { nowMs })
        tracker.recordOrderPlaced("BUY", "Recombobulator 3000", 8_000_000.0, 1, nowMs)
        nowMs += 60_000L
        tracker.recordOrderFilled("BUY", "Recombobulator 3000", nowMs)
        tracker.recordOrderPlaced("SELL", "Soulflow", 500.0, 10, nowMs)
        tracker.recordCancelled("SELL", "Soulflow", 30L, nowMs, CancelDecision.OUTBID)

        val summary = tracker.sessionSummary()
        assertEquals(1, summary.totalFills)
        assertEquals(1, summary.totalOutbidCancels)
        assertEquals(0, summary.totalStaleCancels)
        assertEquals(60.0, summary.avgFillSeconds!!, 1e-6)

        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        ledger.recordBuyFill("Recombobulator 3000", 1, 8_000_000.0, nowMs)
        ledger.recordSellFill("Recombobulator 3000", 1, 8_400_000.0, 0.01, nowMs + 1_000L)
        val perf = ledger.itemPerformance(nowMs + 2_000L).getValue("RECOMBOBULATOR_3000")
        assertEquals(1, perf.winCount)
        assertTrue(perf.totalRealizedProfit > 300_000.0)

        // Coflnet priority hints add, ignore blank strings (never UNKNOWN_ITEM), and expire cleanly
        BazaarClientController.onCoflnetPlaceOrder("   ", isBuyOrder = true, nowMs = nowMs)
        assertFalse("UNKNOWN_ITEM" in BazaarClientController.activeCoflnetHintSlugs(nowMs + 1_000L))
        BazaarClientController.onCoflnetPlaceOrder("Recombobulator 3000", isBuyOrder = true, nowMs = nowMs)
        assertTrue("RECOMBOBULATOR_3000" in BazaarClientController.activeCoflnetHintSlugs(nowMs + 1_000L))
        assertFalse("RECOMBOBULATOR_3000" in BazaarClientController.activeCoflnetHintSlugs(nowMs + 180_000L))

        // Claude PR #19 #3: monotonic sessionSummary keeps outbids even after SAME item fills & after 25m expiry!
        tracker.recordOrderPlaced("BUY", "Soulflow", 500.0, 10, nowMs)
        nowMs += 30_000L
        tracker.recordOrderFilled("BUY", "Soulflow", nowMs) // decrements scoring counter, MUST NOT decrement session total!
        nowMs += BazaarOrderTracker.SESSION_FEEDBACK_DECAY_MS + 60_000L
        tracker.recordOrderPlaced("BUY", "Soulflow", 500.0, 10, nowMs)
        nowMs += 10_000L
        tracker.recordOrderFilled("BUY", "Soulflow", nowMs) // triggers resetExpiredStats on scoring bucket!
        val monoSummary = tracker.sessionSummary()
        assertEquals(3, monoSummary.totalFills)
        assertEquals(1, monoSummary.totalOutbidCancels)

        // Claude PR #19 #1: daily limit, full inventory, reboot pause, and stuck timeout emit ALERT notifications once!
        val alerts = ArrayList<Pair<String, String>>()
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val filledBuy = ActiveOrderEntry(20, "BUY", "Griffin Feather", 5, 5, 120_000.0, true, "BUY Griffin Feather", listOf("Filled: 5/5 100%!"), hasClaimable = true)
        var t = 1_000L
        val alertEngine = BazaarAutomationEngine(
            clockMs = { t },
            actionDelayMsProvider = { 50L },
            freeInventorySlotsProvider = { 0 },
            inventoryItemCountProvider = { 0 },
            onNotification = { lvl, msg -> alerts.add(lvl to msg) },
        )
        alertEngine.startAutoFlipPortfolio { emptyList() }
        alertEngine.tick(null, false)
        t += 100L
        // Full inventory alert fires ONCE (not twice on repeat tick)
        alertEngine.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false)
        t += 5_000L
        alertEngine.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false)
        assertEquals(1, alerts.count { it.first == "ALERT" && it.second.contains("Inventory full") })
        // Daily limit chat emits ALERT once
        alertEngine.onChatMessage("[Bazaar] You have reached the daily Bazaar limit!")
        alertEngine.onChatMessage("[Bazaar] You have reached the daily Bazaar limit!")
        assertEquals(1, alerts.count { it.first == "ALERT" && it.second.contains("Daily Bazaar limit") })
        // Server reboot emits ALERT
        alertEngine.onChatMessage("[Important] This server will restart soon!")
        assertEquals(1, alerts.count { it.first == "ALERT" && it.second.contains("restart", ignoreCase = true) })

        // Claude PR #19 #4: blacklisted/excluded SELL offer (e.g. Exclude Essence) is NEVER cancelled on outbid/stale!
        var tEss = 1_000L
        val essenceSell = ActiveOrderEntry(21, "SELL", "Wither Essence", 100, 0, 2_000.0, false, "SELL Wither Essence", emptyList())
        val essEngine = BazaarAutomationEngine(
            clockMs = { tEss },
            actionDelayMsProvider = { 50L },
            isItemBlacklistedProvider = { name -> name.contains("Essence", ignoreCase = true) },
            marketTopPriceProvider = { _, _ -> 1_500.0 }, // heavily outbid
            minOrderAgeBeforeCancelSecProvider = { 10L },
            outbidRelistCooldownSecProvider = { 10L },
        )
        essEngine.orderTracker.recordOrderPlaced("SELL", "Wither Essence", 2_000.0, 100, tEss)
        tEss += 600_000L // both outbid AND stale!
        essEngine.startAutoFlipPortfolio { emptyList() }
        essEngine.tick(null, false)
        tEss += 100L
        val essAct = essEngine.tick(ordersBase.copy(activeOrders = listOf(essenceSell)), false)
        assertFalse(
            essAct is AutomationAction.ClickSlot && essAct.slotIndex == 21,
            "Excluded/blacklisted SELL offer must NOT be cancelled and stranded unsold, got: $essAct",
        )

        // v8 -> v9 config migration backfills exclusions + alertOnAutomationPause and backs up .v8.bak
        val path = ConfigStore.defaultPath(tempDir.resolve("v8"))
        Files.createDirectories(path.parent)
        Files.writeString(
            path,
            """
            {
              "schemaVersion": 8,
              "general": { "bazaarFlipperUpgrade": "TIER_1", "developerMode": false },
              "filters": { "excludeGardenMutations": true },
              "orders": { "maxActiveOrders": 8 }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val store = ConfigStore(path)
        val loaded = store.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loaded.schemaVersion)
        assertFalse(loaded.filters.excludeEssence)
        assertTrue(loaded.filters.excludeShards)
        assertFalse(loaded.filters.excludeUnstackables)
        assertFalse(loaded.filters.excludeEnchantedBooks)
        assertTrue(loaded.orders.alertOnAutomationPause)
        assertTrue(Files.exists(path.resolveSibling("config.json.v8.bak")))
        store.close()

        // v14 -> v15 config migration backfills excludeShards=true while preserving existing settings
        val pathV14 = ConfigStore.defaultPath(tempDir.resolve("v14"))
        Files.createDirectories(pathV14.parent)
        Files.writeString(
            pathV14,
            """
            {
              "schemaVersion": 14,
              "filters": { "excludeEssence": true }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val storeV14 = ConfigStore(pathV14)
        val loadedV14 = storeV14.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loadedV14.schemaVersion)
        assertTrue(loadedV14.filters.excludeEssence)
        assertTrue(loadedV14.filters.excludeShards)
        storeV14.close()
    }
}
