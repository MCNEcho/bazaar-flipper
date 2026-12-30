package com.bazaarflipper.client

import com.bazaarflipper.config.BazaarNavigationMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets

class SignSearchCapTest {
    private fun loadAllRouteDisplayNames(): List<String> {
        val stream = javaClass.classLoader.getResourceAsStream("bazaar_routes.json")
        requireNotNull(stream) { "Missing bazaar_routes.json on classpath" }
        val raw = stream.use { it.readBytes().toString(StandardCharsets.UTF_8) }
        val root = Json.parseToJsonElement(raw).jsonObject
        return root.values.map { it.jsonArray.last().jsonPrimitive.content }
    }

    @Test
    fun `long real Bazaar item names produce smart sign-safe distinctive queries`() {
        val samples = listOf(
            "Enchanted Cooked Tropical Fish",
            "Acacia Minion XII Upgrade Stone",
            "Uncommon Fighting Booster Upgrade",
            "Enchanted Glistering Melon Slice",
            "Enchanted Lapis Lazuli Block",
            "Box of Epic Bait",
            "Box of Rare Bait",
            "Crystal Fragment",
        )
        for (name in samples) {
            val query = TextSanitizer.buildSignSearchQuery(name)
            assertTrue(query.isNotBlank(), "Blank query for '$name'")
            assertTrue(query.length <= TextSanitizer.MAX_SIGN_CHARS, "Too long '$query' (${query.length}) for '$name'")
            assertTrue(
                TextSanitizer.estimateVanillaPixelWidth(query) <= TextSanitizer.MAX_SIGN_WIDTH_PX,
                "Too wide '$query' (${TextSanitizer.estimateVanillaPixelWidth(query)}px) for '$name'",
            )
            assertTrue(
                name.contains(query, ignoreCase = true),
                "Query '$query' is not a substring of '$name'",
            )
        }
        assertEquals("Tropical Fish", TextSanitizer.buildSignSearchQuery("Enchanted Cooked Tropical Fish"))
        assertEquals("Acacia Minion", TextSanitizer.buildSignSearchQuery("Acacia Minion XII Upgrade Stone"))
        assertEquals("Fighting", TextSanitizer.buildSignSearchQuery("Uncommon Fighting Booster Upgrade"))
        assertEquals("Lapis Lazuli", TextSanitizer.buildSignSearchQuery("Enchanted Lapis Lazuli Block"))
    }

    @Test
    fun `all 1317 items in bazaar_routes json fit sign limits and shortened queries land on page 1`() {
        val names = loadAllRouteDisplayNames()
        assertEquals(1_317, names.size)

        var worstShortenedMatches = 0
        var worstShortenedPair = ""
        for (name in names) {
            val query = TextSanitizer.buildSignSearchQuery(name)
            assertTrue(query.length in 1..TextSanitizer.MAX_SIGN_CHARS, "Invalid length for '$name' -> '$query'")
            assertTrue(
                TextSanitizer.estimateVanillaPixelWidth(query) <= TextSanitizer.MAX_SIGN_WIDTH_PX,
                "Exceeds 90px for '$name' -> '$query' (${TextSanitizer.estimateVanillaPixelWidth(query)}px)",
            )
            assertTrue(name.contains(query, ignoreCase = true), "'$query' does not match '$name'")

            if (query != name) {
                val matchCount = names.count { it.contains(query, ignoreCase = true) }
                if (matchCount > worstShortenedMatches) {
                    worstShortenedMatches = matchCount
                    worstShortenedPair = "$name -> $query"
                }
                assertTrue(
                    matchCount <= 28,
                    "Shortened query '$query' for '$name' matched $matchCount items (> 28 page-1 limit)",
                )
            }
        }
        println("SignSearchCapTest: verified ${names.size} items; worst shortened match count = $worstShortenedMatches ($worstShortenedPair)")
    }

    @Test
    fun `formatSignPrice never uses scientific notation and always fits 15 chars`() {
        assertEquals("0", TextSanitizer.formatSignPrice(0.0))
        assertEquals("0", TextSanitizer.formatSignPrice(-5.0))
        assertEquals("0", TextSanitizer.formatSignPrice(Double.NaN))
        assertEquals("0.1", TextSanitizer.formatSignPrice(0.1))
        assertEquals("435.3", TextSanitizer.formatSignPrice(435.25))
        assertEquals("246999995", TextSanitizer.formatSignPrice(246_999_995.0))
        assertFalse(TextSanitizer.formatSignPrice(246_999_995.0).contains('E', ignoreCase = true))
        val huge = TextSanitizer.formatSignPrice(123_456_789_012_345_678.0)
        assertTrue(huge.length <= TextSanitizer.MAX_SIGN_CHARS)
        assertFalse(huge.contains('E', ignoreCase = true))
    }

    @Test
    fun `BazaarAutomationEngine sends short sign query while clicking exact full product tile`() {
        val longName = "Enchanted Cooked Tropical Fish"
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            navigationModeProvider = { BazaarNavigationMode.SEARCH_SIGN },
        )

        val mainScreen = ClassifiedBazaarScreen(
            kind = BazaarScreenKind.MAIN_CATEGORY,
            title = "Bazaar ➜ Oddities",
            containerId = 1,
            containerSlotCount = 54,
            viewMode = BazaarViewMode.ADVANCED,
            viewModeToggleSlot = null,
            settingsSlot = 52,
            searchSlot = 45,
            manageOrdersSlot = 50,
            goBackSlot = null,
            nextPageSlot = null,
            claimAllCoinsSlot = null,
            claimAllCoinsHasCoins = false,
            confirmUnitPrice = null,
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = null,
            hasCooldownWarning = false,
            warningCountdownActive = false,
            warningReadyToConfirm = false,
            activeOrders = emptyList(),
            itemName = null,
            slots = emptyList(),
        )
        val searchResults = mainScreen.copy(
            kind = BazaarScreenKind.PRODUCT_LIST,
            title = "Search Results",
            containerId = 2,
            slots = listOf(
                CapturedSlot(10, 10, false, "minecraft:tropical_fish", 1, "Tropical Fish", listOf("Buy price: 10 coins")),
                CapturedSlot(11, 11, false, "minecraft:cooked_cod", 1, longName, listOf("Buy price: 3,999,997 coins")),
            ),
        )

        assertEquals(null, engine.startBuyOrder(longName, 2, 2_780_002.0))
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 200L
        assertEquals(45, (engine.tick(mainScreen, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 200L
        val signAction = engine.tick(null, true) as AutomationAction.TypeSignAndSubmit
        assertEquals("Tropical Fish", signAction.text)
        assertTrue(signAction.text.length <= TextSanitizer.MAX_SIGN_CHARS)

        // Must still match FULL targetItemName (slot 11), NOT partial "Tropical Fish" (slot 10)!
        nowMs += 200L
        val tileClick = engine.tick(searchResults, false) as AutomationAction.ClickSlot
        assertEquals(11, tileClick.slotIndex)
    }
}
