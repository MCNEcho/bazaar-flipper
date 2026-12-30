package com.bazaarflipper.market

import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.engine.FilterRejectionReason
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.ui.compat.McScreenAdapter
import com.mojang.blaze3d.platform.InputConstants
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BazaarCatalogAndGardenExclusionTest {
    @Test
    fun `McScreenAdapter normalizes MC 26_3 SDL mouse button IDs to widget conventions`() {
        assertEquals(0, McScreenAdapter.normalizeMouseButton(InputConstants.MOUSE_BUTTON_LEFT))   // 1 -> 0
        assertEquals(1, McScreenAdapter.normalizeMouseButton(InputConstants.MOUSE_BUTTON_RIGHT))  // 3 -> 1
        assertEquals(2, McScreenAdapter.normalizeMouseButton(InputConstants.MOUSE_BUTTON_MIDDLE)) // 2 -> 2
        assertEquals(4, McScreenAdapter.normalizeMouseButton(4))
    }

    @Test
    fun `all 40 Garden Mutations are excluded while VEILSHROOM_BUNCH and non-mutation Garden items pass`() {
        assertEquals(40, GardenMutations.ALL_SLUGS.size)
        val cfg = ModConfig()
        assertTrue(cfg.excludeGardenMutations)
        assertTrue(cfg.requireVerifiedBazaarCatalog)

        for (slug in GardenMutations.ALL_SLUGS) {
            assertTrue(GardenMutations.isGardenMutation(slug, slug), "Expected $slug to be classified as Garden Mutation")
            val q = BazaarQuote(slug, slug, 100_000.0, 120_000.0, 500.0, 500.0, 10, 10)
            val analysis = FlipScorer.analyzeFlips(MarketSnapshot("test", 1L, mapOf(slug to q)), cfg)
            assertTrue(analysis.rankedCandidates.isEmpty(), "Expected $slug to be rejected")
            assertEquals(FilterRejectionReason.EXCLUDED_GARDEN_MUTATION, analysis.rejectedQuotes.single().primaryReason)
        }

        // Hyphenated display name check
        assertTrue(GardenMutations.isGardenMutation("UNKNOWN", "Do-not-eat-shroom"))
        assertTrue(GardenMutations.isGardenMutation("DO_NOT_EAT_SHROOM", "Do Not Eat Shroom"))
        assertTrue(GardenMutations.isGardenMutation("ALL_IN_ALOE", "All In Aloe"))
        assertTrue(GardenMutations.isGardenMutation("JERRYFLOWER", "Jerryflower"))

        // VEILSHROOM_BUNCH must NOT be excluded!
        assertFalse(GardenMutations.isGardenMutation("VEILSHROOM_BUNCH", "Veilshroom Bunch"))
        val bunch = BazaarQuote("VEILSHROOM_BUNCH", "Veilshroom Bunch", 100_000.0, 120_000.0, 500.0, 500.0, 10, 10)
        assertNotNull(FlipScorer.evaluateQuote(bunch, cfg))

        // Non-mutation Garden items & Gemstones added to bazaar_routes.json resolve cleanly and are allowed
        for ((id, expectedName) in mapOf(
            "CROPIE" to "Cropie",
            "COMPOST" to "Compost",
            "FINE_FLOUR" to "Fine Flour",
            "VERMIN_VAPORIZER_CHIP" to "Vermin Vaporizer Chip",
            "ROUGH_RUBY_GEMSTONE" to "Rough Ruby Gemstone",
        )) {
            assertFalse(GardenMutations.isGardenMutation(id, expectedName))
            val resolved = BazaarCatalogResolver.resolve(id)
            assertNotNull(resolved, "Expected $id in verified /bz catalog")
            assertEquals(expectedName, resolved!!.displayName)
        }
    }

    @Test
    fun `BazaarCatalogResolver maps legacy Hypixel IDs and prefix inversions to exact bz display names`() {
        val expectedMappings = mapOf(
            "INK_SACK:3" to ("COCOA_BEANS" to "Cocoa Beans"),
            "INK_SACK:4" to ("LAPIS_LAZULI" to "Lapis Lazuli"),
            "CARROT_ITEM" to ("CARROT" to "Carrot"),
            "POTATO_ITEM" to ("POTATO" to "Potato"),
            "NETHER_STALK" to ("NETHER_WART" to "Nether Wart"),
            "RAW_FISH:1" to ("RAW_SALMON" to "Raw Salmon"),
            "RAW_FISH:3" to ("PUFFERFISH" to "Pufferfish"),
            "LOG:1" to ("SPRUCE_LOG" to "Spruce Log"),
            "LOG:2" to ("BIRCH_LOG" to "Birch Log"),
            "LOG:3" to ("JUNGLE_LOG" to "Jungle Log"),
            "LOG_2" to ("ACACIA_LOG" to "Acacia Log"),
            "LOG_2:1" to ("DARK_OAK_LOG" to "Dark Oak Log"),
            "HUGE_MUSHROOM_1" to ("BROWN_MUSHROOM_BLOCK" to "Brown Mushroom Block"),
            "HUGE_MUSHROOM_2" to ("RED_MUSHROOM_BLOCK" to "Red Mushroom Block"),
            "MELON" to ("MELON_SLICE" to "Melon Slice"),
            "MELON_BLOCK" to ("MELON" to "Melon"),
            "WATER_LILY" to ("LILY_PAD" to "Lily Pad"),
            "PORK" to ("RAW_PORKCHOP" to "Raw Porkchop"),
            "SULPHUR" to ("GUNPOWDER" to "Gunpowder"),
            "SLIME_BALL" to ("SLIMEBALL" to "Slimeball"),
            "ENDER_STONE" to ("END_STONE" to "End Stone"),
            "SNOW_BALL" to ("SNOWBALL" to "Snowball"),
            "ENCHANTED_GOLD" to ("ENCHANTED_GOLD_INGOT" to "Enchanted Gold Ingot"),
            "SHARD_CROW" to ("CROW_SHARD" to "Crow Shard"),
            "ESSENCE_WITHER" to ("WITHER_ESSENCE" to "Wither Essence"),
            "ENCHANTMENT_ULTIMATE_ONE_FOR_ALL_1" to ("ONE_FOR_ALL_1" to "One For All 1"),
            "ENCHANTMENT_ABSORB_1" to ("ABSORB_1" to "Absorb 1"),
            "ROUGH_RUBY_GEM" to ("ROUGH_RUBY_GEMSTONE" to "Rough Ruby Gemstone"),
            "AGATHAS_COUPON" to ("AGATHAS_COUPON" to "Agatha's Coupon"),
        )
        for ((apiId, expected) in expectedMappings) {
            val resolved = BazaarCatalogResolver.resolve(apiId)
            assertNotNull(resolved, "Failed to resolve $apiId")
            assertEquals(expected.first, resolved!!.itemId, "Wrong canonical itemId for $apiId")
            assertEquals(expected.second, resolved.displayName, "Wrong /bz displayName for $apiId")
        }

        // Unknown / non-/bz API product rejected by resolver & FlipScorer
        assertNull(BazaarCatalogResolver.resolve("FAKE_UNMAPPED_ITEM_999"))
        val fakeQuote = BazaarQuote("FAKE_UNMAPPED_ITEM_999", "Fake Unmapped Item 999", 10_000.0, 12_000.0, 500.0, 500.0, 10, 10)
        val analysis = FlipScorer.analyzeFlips(MarketSnapshot("api", 1L, mapOf(fakeQuote.itemId to fakeQuote)), ModConfig())
        assertTrue(analysis.rankedCandidates.isEmpty())
        assertEquals(FilterRejectionReason.NOT_IN_BAZAAR_CATALOG, analysis.rejectedQuotes.single().primaryReason)
    }

    @Test
    fun `BazaarAutomationEngine refuses Garden Mutations and unverified items while allowing Veilshroom Bunch`() {
        val engine = BazaarAutomationEngine(livePurseProvider = { 10_000_000.0 })
        assertNotNull(engine.startBuyOrder("Veilshroom", 10, 100.0))
        assertNotNull(engine.startBuyOrder("Do-not-eat-shroom", 10, 100.0))
        assertNotNull(engine.startBuyOrder("Jerryflower", 10, 100.0))
        assertNotNull(engine.startBuyOrder("Fake Unmapped Item 999", 10, 100.0))
        assertNull(engine.startBuyOrder("Veilshroom Bunch", 10, 100.0))
    }
}
