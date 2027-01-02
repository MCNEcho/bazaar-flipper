package com.bazaarflipper.client

import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.scores.DisplaySlot
import net.minecraft.world.scores.PlayerTeam

object ScoreboardPurseReader {
    private val PURSE_LINE_REGEX = Regex("""(?:Purse|Piggy)\s*:\s*([0-9,]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)

    fun parsePurseFromLines(lines: List<String>): Double? {
        for (rawLine in lines) {
            val cleaned = TextSanitizer.vanillaChatText(rawLine)
            val match = PURSE_LINE_REGEX.find(cleaned) ?: continue
            val value = match.groupValues[1].replace(",", "").toDoubleOrNull()
            if (value != null && value.isFinite() && value >= 0.0) {
                return value
            }
        }
        return null
    }

    fun hasSidebarObjective(client: Minecraft): Boolean {
        val sb = client.level?.scoreboard ?: return false
        return sb.getDisplayObjective(DisplaySlot.SIDEBAR) != null
    }

    fun readLivePurse(client: Minecraft): Double? {
        val sb = client.level?.scoreboard ?: return null
        val obj = sb.getDisplayObjective(DisplaySlot.SIDEBAR) ?: return null
        val lines = ArrayList<String>()
        for (entry in sb.listPlayerScores(obj)) {
            val team = sb.getPlayersTeam(entry.owner())
            val line = PlayerTeam.formatNameForTeam(team, Component.literal(entry.owner())).string
            lines.add(line)
        }
        return parsePurseFromLines(lines)
    }

    fun countFreeMainInventorySlots(client: Minecraft): Int {
        val player = client.player ?: return 0
        val inv = player.inventory
        return (0 until Inventory.INVENTORY_SIZE).count { inv.getItem(it).isEmpty }
    }
}
