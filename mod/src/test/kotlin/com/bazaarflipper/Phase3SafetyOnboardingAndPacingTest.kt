package com.bazaarflipper

import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.HumanizedPacer
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.client.ServerSafetyDetector
import com.bazaarflipper.config.FlipSpeed
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class Phase3SafetyOnboardingAndPacingTest {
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
    fun `1 HumanizedPacer bounds Gaussian jitter strictly by FlipSpeed, respects disabled mode, and handles extreme sigma`() {
        val lowPacer = HumanizedPacer(gaussianRng = { -10.0 }) // clamped to -2 sigma => 1 - spread
        val highPacer = HumanizedPacer(gaussianRng = { 10.0 }) // clamped to +2 sigma => 1 + spread
        val nanPacer = HumanizedPacer(gaussianRng = { Double.NaN })

        assertEquals(540L, lowPacer.jitteredDelayMs(540L, FlipSpeed.LEGIT, enabled = false))
        assertEquals(443L, lowPacer.jitteredDelayMs(540L, FlipSpeed.LEGIT, enabled = true)) // 540 * 0.82
        assertEquals(637L, highPacer.jitteredDelayMs(540L, FlipSpeed.LEGIT, enabled = true)) // 540 * 1.18

        assertEquals(349L, lowPacer.jitteredDelayMs(410L, FlipSpeed.NORMAL, enabled = true)) // 410 * 0.85 = 348.5
        assertEquals(471L, highPacer.jitteredDelayMs(410L, FlipSpeed.NORMAL, enabled = true)) // 410 * 1.15 = 471.4999...

        assertEquals(101L, lowPacer.jitteredDelayMs(110L, FlipSpeed.MACH_FUCK, enabled = true)) // 110 * 0.92
        assertEquals(119L, highPacer.jitteredDelayMs(110L, FlipSpeed.MACH_FUCK, enabled = true)) // 110 * 1.08

        assertEquals(410L, nanPacer.jitteredDelayMs(410L, FlipSpeed.NORMAL, enabled = true))
    }

    @Test
    fun `2 Natural AFK breaks pause cleanly only when idle and wake immediately on OrderFilled`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val pacer = HumanizedPacer(
            gaussianRng = { 0.0 },
            uniformRng = { 0.5 },
            minWorkIntervalMs = 5_000L,
            maxWorkIntervalMs = 5_000L,
            minBreakDurationMs = 50_000L,
            maxBreakDurationMs = 50_000L,
        )

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            thinkPauseEnabledProvider = { true },
            thinkPauseRangeMsProvider = { 6_000L..6_000L },
            humanizedPacingEnabledProvider = { true },
            flipSpeedProvider = { FlipSpeed.NORMAL },
            naturalBreaksEnabledProvider = { true },
            humanizedPacer = pacer,
        )
        engine.startAutoFlipPortfolio { emptyList() }
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)

        // First idle Manage Orders sweep enters normal 6s THINKING pause (work interval 5s hasn't elapsed yet).
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(ordersEmpty, false))
        assertTrue(engine.status().thinkRemainingSec in 5..6)

        // Wait out the 6s think pause (now past the 5s work interval) -> next idle sweep enters 50s Natural break!
        nowMs += 6_100L
        assertEquals(AutomationAction.None, engine.tick(ordersEmpty, false))
        assertTrue(engine.lastMessage.contains("Natural break", ignoreCase = true), "Got: ${engine.lastMessage}")
        assertTrue(engine.status().thinkRemainingSec in 45..50)

        // OrderFilled chat wakes the engine out of the natural break immediately!
        engine.onChatMessage("[Bazaar] Your Buy Order for 160x Cobblestone was filled!")
        assertEquals(0, engine.status().thinkRemainingSec)
    }

    @Test
    fun `2b Natural break clears immediately on mode switch (Sell-Off) and Coflnet outbid, and survives full 90s without stuck timeout`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val pacer = HumanizedPacer(
            gaussianRng = { 0.0 },
            uniformRng = { 0.5 },
            minWorkIntervalMs = 5_000L,
            maxWorkIntervalMs = 5_000L,
            minBreakDurationMs = 90_000L,
            maxBreakDurationMs = 90_000L,
        )

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            thinkPauseEnabledProvider = { true },
            thinkPauseRangeMsProvider = { 6_000L..6_000L },
            humanizedPacingEnabledProvider = { true },
            flipSpeedProvider = { FlipSpeed.NORMAL },
            naturalBreaksEnabledProvider = { true },
            humanizedPacer = pacer,
        )
        engine.startAutoFlipPortfolio { emptyList() }
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(ordersEmpty, false))
        nowMs += 6_100L
        assertEquals(AutomationAction.None, engine.tick(ordersEmpty, false))
        assertTrue(engine.lastMessage.contains("Natural break", ignoreCase = true))
        assertTrue(engine.status().thinkRemainingSec in 85..90)

        // Advance 80s in 10s chunks (> 15s stuckTimeoutMs): engine must stay alive cleanly during the full break.
        repeat(8) {
            nowMs += 10_000L
            assertEquals(AutomationAction.None, engine.tick(ordersEmpty, false))
            assertTrue(engine.isRunning(), "Engine must not hit stuck timeout during a 90s natural break")
        }

        // Switching to Sell-Off mid-break MUST clear thinkUntilMs immediately and send /bz on the next tick!
        engine.startSellThemOff()
        assertEquals(0, engine.status().thinkRemainingSec)
        nowMs += 100L
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)

        // Also verify notifyBackgroundOutbid() wakes a natural break immediately.
        engine.startAutoFlipPortfolio { emptyList() }
        nowMs += 100L
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(ordersEmpty, false))
        nowMs += 6_100L
        assertEquals(AutomationAction.None, engine.tick(ordersEmpty, false))
        assertTrue(engine.status().thinkRemainingSec in 85..90)
        engine.notifyBackgroundOutbid()
        assertEquals(0, engine.status().thinkRemainingSec)
    }

    @Test
    fun `3 ServerSafetyDetector catches SkyBlock hub kicks, warps, pool errors, and throttles while ignoring player and NPC chat`() {
        val triggers = listOf(
            "Warping...",
            "Sending you to mini123A!",
            "A kick occurred in your connection, so you were put in the SkyBlock Lobby!",
            "You were kicked while joining that server!",
            "Cannot join SkyBlock for a moment!",
            "There was a problem joining SkyBlock, try again in a moment!",
            "Connection throttled! Please wait a moment.",
            "Dynamic pool error: try again shortly.",
            "Server closed",
        )
        for (line in triggers) {
            assertNotNull(ServerSafetyDetector.detectPauseReason(line), "Expected safety pause for: $line")
        }

        // Player chat (including SkyBlock level + emblem formats) and multi-word [NPC] dialogue MUST be ignored!
        val ignored = listOf(
            "[MVP+] TrollPlayer: Warping... server closed!",
            "Party > Friend: Sending you to lobby",
            "[287] ♲ [MVP+] Bob: warping...",
            "[287] ♲ Bob: server closed?",
            "[NPC] Fear Mongerer: Sending you to the hub",
            "Random info line mentioning warping... in the middle",
        )
        for (line in ignored) {
            assertNull(ServerSafetyDetector.detectPauseReason(line), "Expected chat/non-safety line to be ignored: $line")
        }
    }

    @Test
    fun `4 fresh install shows quickSetupShown=false, while v9 to v10 upgrade sets quickSetupShown=true with v9 backup`() {
        val fresh = AppConfig()
        assertFalse(fresh.general.quickSetupShown)
        assertTrue(fresh.orders.humanizedPacingEnabled)
        assertFalse(fresh.orders.naturalBreaksEnabled)

        val path = ConfigStore.defaultPath(tempDir.resolve("v9"))
        Files.createDirectories(path.parent)
        Files.writeString(
            path,
            """
            {
              "schemaVersion": 9,
              "general": { "bazaarFlipperUpgrade": "TIER_2", "developerMode": false },
              "orders": { "maxActiveOrders": 8, "alertOnAutomationPause": true }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val store = ConfigStore(path)
        val loaded = store.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loaded.schemaVersion)
        assertTrue(loaded.general.quickSetupShown, "Existing v9 users must not be nagged by first-run Quick Setup")
        assertTrue(loaded.orders.humanizedPacingEnabled)
        assertFalse(loaded.orders.naturalBreaksEnabled)
        assertTrue(Files.exists(path.resolveSibling("config.json.v9.bak")))
        store.close()

        // Multi-hop v7 -> v8 -> v9 -> v10 upgrade chain also preserves quickSetupShown = true!
        val v7Path = ConfigStore.defaultPath(tempDir.resolve("v7"))
        Files.createDirectories(v7Path.parent)
        Files.writeString(
            v7Path,
            """
            {
              "schemaVersion": 7,
              "general": { "bazaarFlipperUpgrade": "TIER_1" },
              "orders": { "maxActiveOrders": 6 }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val v7Store = ConfigStore(v7Path)
        val loadedV7 = v7Store.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loadedV7.schemaVersion)
        assertTrue(loadedV7.general.quickSetupShown, "Multi-hop v7->v10 users must not be nagged by first-run Quick Setup")
        assertTrue(Files.exists(v7Path.resolveSibling("config.json.v7.bak")))
        v7Store.close()
    }
}
