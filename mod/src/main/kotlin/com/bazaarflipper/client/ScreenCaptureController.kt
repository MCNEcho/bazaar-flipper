package com.bazaarflipper.client

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.Slot
import java.time.Instant

data class ScreenFingerprint(
    val title: String,
    val containerSlotCount: Int,
    val containerSlots: List<CapturedSlot>,
)

object ScreenCaptureController {
    internal fun snapshotContainerDump(
        screen: AbstractContainerScreen<*>,
        player: LocalPlayer,
    ): ScreenCaptureDump {
        val menu = screen.menu
        val now = Instant.now()
        val title = screen.title.string
        val allNonEmptySlots = readNonEmptySlots(menu, player, includePlayerInventory = true)
        val containerSlotCount = menu.slots.count { it.container !== player.inventory }
        return ScreenCaptureDump(
            capturedAtUtc = now.toString(),
            label = ScreenCaptureCodec.sanitizeTitle(title),
            title = title,
            screenClass = screen.javaClass.name,
            containerId = menu.containerId,
            totalSlots = menu.slots.size,
            containerSlotCount = containerSlotCount,
            slots = allNonEmptySlots,
        )
    }

    private fun readNonEmptySlots(
        menu: AbstractContainerMenu,
        player: LocalPlayer,
        includePlayerInventory: Boolean,
    ): List<CapturedSlot> {
        val playerInventory = player.inventory
        val result = ArrayList<CapturedSlot>()
        for (slot in menu.slots) {
            val inPlayerInventory = slot.container === playerInventory
            if (!includePlayerInventory && inPlayerInventory) {
                continue
            }
            if (!slot.hasItem()) {
                continue
            }
            val stack = slot.item
            if (stack.isEmpty) {
                continue
            }
            result.add(toCapturedSlot(slot, inPlayerInventory))
        }
        return result
    }

    private fun toCapturedSlot(slot: Slot, inPlayerInventory: Boolean): CapturedSlot {
        val stack = slot.item
        val itemId = BuiltInRegistries.ITEM.getKey(stack.item).toString()
        val loreLines = stack.get(DataComponents.LORE)
            ?.lines()
            ?.map { it.string }
            ?: emptyList()
        return CapturedSlot(
            slotIndex = slot.index,
            containerSlot = slot.containerSlot,
            inPlayerInventory = inPlayerInventory,
            itemId = itemId,
            count = stack.count,
            displayName = stack.hoverName.string,
            lore = loreLines,
        )
    }
}
