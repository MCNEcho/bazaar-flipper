package com.bazaarflipper.market

object GardenMutations {
    val ALL_SLUGS: Set<String> = setOf(
        // All 39 Bazaar-tradable Garden/Greenhouse mutations (024-farming-garden.json slot 15)
        "VEILSHROOM",
        "ASHWREATH",
        "SHELLFRUIT",
        "DUSKBLOOM",
        "SHADEVINE",
        "CHORUS_FRUIT",
        "CREAMBLOOM",
        "LONELILY",
        "CHLORONITE",
        "WITHERBLOOM",
        "MAGIC_JELLYBEAN",
        "CINDERSHADE",
        "PLANTBOY_ADVANCE",
        "CHEESEBITE",
        "SCOURROOT",
        "STARTLEVINE",
        "CHOCONUT",
        "THUNDERLING",
        "DO_NOT_EAT_SHROOM",
        "CHOCOBERRY",
        "PUFFERCLOUD",
        "BLASTBERRY",
        "ALL_IN_ALOE",
        "GLASSCORN",
        "STOPLIGHT_PETAL",
        "THORNSHADE",
        "FLESHTRAP",
        "NOCTILUME",
        "ZOMBUD",
        "PHANTOMLEAF",
        "COALROOT",
        "DUSTGRAIN",
        "GODSEED",
        "SNOOZLING",
        "SOGGYBUD",
        "GLOOMGOURD",
        "TURTLELLINI",
        "TIMESTALK",
        "DEVOURER",
        // 40th mutation (Co-op Soulbound)
        "JERRYFLOWER",
    )

    fun isGardenMutation(itemId: String, displayName: String = ""): Boolean {
        val idSlug = GuiBazaarMarketSource.normalizeItemId(itemId)
        if (idSlug in ALL_SLUGS) return true
        if (displayName.isNotBlank()) {
            val nameSlug = GuiBazaarMarketSource.normalizeItemId(displayName)
            if (nameSlug in ALL_SLUGS) return true
        }
        return false
    }
}
