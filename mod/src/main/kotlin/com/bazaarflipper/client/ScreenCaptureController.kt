package com.bazaarflipper.client

import com.mojang.brigadier.Command
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.Slot
import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.file.Path
import java.time.Instant

object ScreenCaptureController {
    private val logger = LoggerFactory.getLogger("bazaar_flipper")
    private val session = ScreenCaptureSession()

    private var registered = false
    private lateinit var capturesDir: Path

    fun init(capturesDir: Path) {
        this.capturesDir = capturesDir
        if (registered) {
            return
        }
        registered = true
        ClientTickEvents.END_CLIENT_TICK.register(::onEndTick)
    }

    fun captureCommandNode(): LiteralArgumentBuilder<FabricClientCommandSource> =
        ClientCommands.literal("capture")
            .then(
                ClientCommands.literal("start")
                    .executes { ctx -> startSession(ctx.source) }
            )
            .then(
                ClientCommands.literal("stop")
                    .executes { ctx -> stopSession(ctx.source) }
            )

    private fun startSession(source: FabricClientCommandSource): Int {
        val result = session.start()
        val msg = if (result.replacedActiveSession) {
            "[BazaarFlipper] Capture restarted (5m): ${result.sessionDirName} (prev: ${result.previousSavedCount} saved)"
        } else {
            "[BazaarFlipper] Capture started (5m): ${result.sessionDirName}"
        }
        source.sendFeedback(Component.literal(msg))
        logger.info(
            "Started capture session {} (replaced={}, previousSavedCount={})",
            result.sessionDirName,
            result.replacedActiveSession,
            result.previousSavedCount,
        )
        return Command.SINGLE_SUCCESS
    }

    private fun stopSession(source: FabricClientCommandSource): Int {
        val result = session.stop()
        val msg = if (result.wasActive) {
            "[BazaarFlipper] Capture stopped: ${result.savedCount} saved (${result.sessionDirName})"
        } else {
            "[BazaarFlipper] No capture session is active."
        }
        source.sendFeedback(Component.literal(msg))
        logger.info(
            "Stopped capture session (wasActive={}, dir={}, savedCount={})",
            result.wasActive,
            result.sessionDirName,
            result.savedCount,
        )
        return Command.SINGLE_SUCCESS
    }

    private fun onEndTick(client: net.minecraft.client.Minecraft) {
        if (!session.isActive) {
            return
        }

        val player = client.player
        val screen = if (player != null) client.gui.screen() else null
        val containerScreen = if (
            player != null &&
            screen is AbstractContainerScreen<*> &&
            screen.menu !== player.inventoryMenu
        ) {
            screen
        } else {
            null
        }

        val observed = if (player != null && containerScreen != null) {
            observeScreen(containerScreen, player)
        } else {
            null
        }

        when (val result = session.tick(observed)) {
            SessionTickResult.Idle, SessionTickResult.Waiting -> Unit
            is SessionTickResult.SkippedDuplicate -> {
                logger.debug("Skipped duplicate screen capture (title='{}')", result.title)
            }
            is SessionTickResult.Expired -> {
                logger.info(
                    "Capture session {} expired after 5m ({} files saved)",
                    result.sessionDirName,
                    result.savedCount,
                )
                player?.sendSystemMessage(
                    Component.literal(
                        "[BazaarFlipper] Capture expired (5m): ${result.savedCount} saved (${result.sessionDirName})"
                    )
                )
            }
            is SessionTickResult.ShouldSave -> {
                if (player != null && containerScreen != null) {
                    writeDump(containerScreen, containerScreen.menu, player, result.target)
                } else {
                    session.rollbackSave(result.target)
                }
            }
        }
    }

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

    private fun observeScreen(
        screen: AbstractContainerScreen<*>,
        player: LocalPlayer,
    ): ObservedScreen {
        val menu = screen.menu
        val containerSlotCount = menu.slots.count { it.container !== player.inventory }
        val containerSlots = readNonEmptySlots(menu, player, includePlayerInventory = false)
        return ObservedScreen(
            containerId = menu.containerId,
            title = screen.title.string,
            containerSlotCount = containerSlotCount,
            containerSlots = containerSlots,
        )
    }

    private fun writeDump(
        screen: AbstractContainerScreen<*>,
        menu: AbstractContainerMenu,
        player: LocalPlayer,
        target: CaptureSaveTarget,
    ) {
        val now = Instant.now()
        val allNonEmptySlots = readNonEmptySlots(menu, player, includePlayerInventory = true)
        val dump = ScreenCaptureDump(
            capturedAtUtc = now.toString(),
            label = ScreenCaptureCodec.sanitizeTitle(target.fingerprint.title),
            title = target.fingerprint.title,
            screenClass = screen.javaClass.name,
            containerId = menu.containerId,
            totalSlots = menu.slots.size,
            containerSlotCount = target.fingerprint.containerSlotCount,
            slots = allNonEmptySlots,
        )

        val outputPath = capturesDir.resolve(target.sessionDirName).resolve(target.filename)
        try {
            ScreenCaptureCodec.writeToPath(outputPath, dump)
            logger.info(
                "Saved {}/{} (title='{}', slots={}/{})",
                target.sessionDirName,
                target.filename,
                dump.title,
                dump.slots.size,
                dump.totalSlots,
            )
            player.sendSystemMessage(
                Component.literal("[BazaarFlipper] Saved ${target.filename} (${dump.slots.size} slots)")
            )
        } catch (ex: IOException) {
            session.rollbackSave(target)
            logger.error("Failed to write screen capture to {}", outputPath, ex)
            player.sendSystemMessage(
                Component.literal("[BazaarFlipper] Capture failed: ${ex.message ?: ex.javaClass.simpleName}")
            )
        }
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
