package com.bazaarflipper.ui.screens

import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.MarketSourceMode
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AboutDebugRedactionTest {
    @Test
    fun `debug info omits secrets, usernames, server addresses, and local file paths`() {
        val secretUser = "NotchSecretPlayer"
        val secretIp = "192.168.42.99:25565"
        val secretHost = "play.private-clone.example:25565"
        val secretCoflnet = "coflnet-super-secret-sid-987654"
        val secretApiKey = "hypixel-api-key-abcdef123456"
        val secretWinPath = """C:\Users\gavin\.minecraft\config\bazaar_flipper\config.json"""
        val secretUnixPath = "/home/gavin/.minecraft/config/bazaar_flipper/config.json"

        val report = AboutDebugInfo.build(
            DebugInfoInput(
                modVersion = "0.1.0-beta.1",
                minecraftVersion = "26.3",
                loaderVersion = "0.20.1",
                javaVersion = "25",
                schemaVersion = 3,
                marketSourceMode = MarketSourceMode.HYBRID,
                navigationMode = BazaarNavigationMode.SEARCH_SIGN,
                taxTier = BazaarTaxTier.NONE,
                themeId = "dark",
                maxActiveOrders = 14,
                bazaarQuoteCount = 1217,
                auctionListingCount = 500,
                passingFlipCount = 118,
                hasCoflnetToken = true,
                hasApiKey = true,
                sensitiveValues = listOf(secretUser, secretIp, secretHost, secretCoflnet, secretApiKey, secretWinPath, secretUnixPath),
            ),
        )

        assertTrue(report.contains("mod_version: 0.1.0-beta.1"))
        assertTrue(report.contains("minecraft_version: 26.3"))
        assertTrue(report.contains("config_schema: 3"))
        assertTrue(report.contains("coflnet_token: configured"))
        assertTrue(report.contains("api_key: configured"))

        for (forbidden in listOf(secretUser, secretIp, secretHost, secretCoflnet, secretApiKey, secretWinPath, secretUnixPath)) {
            assertFalse(report.contains(forbidden, ignoreCase = true), "Leaked sensitive string: $forbidden")
        }

        // Defense-in-depth sanitizer also strips leaked patterns directly.
        val scrubbed = AboutDebugInfo.sanitize(
            "user=$secretUser addr=$secretIp host=$secretHost token=$secretCoflnet path=$secretWinPath unix=$secretUnixPath",
            sensitiveValues = listOf(secretUser, secretCoflnet),
        )
        for (forbidden in listOf(secretUser, secretIp, secretHost, secretCoflnet, secretWinPath, secretUnixPath)) {
            assertFalse(scrubbed.contains(forbidden, ignoreCase = true), "Sanitizer leaked: $forbidden")
        }
    }
}
