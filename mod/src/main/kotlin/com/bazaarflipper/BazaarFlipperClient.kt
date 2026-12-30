package com.bazaarflipper

import com.bazaarflipper.client.BazaarClientController
import com.bazaarflipper.client.ScreenCaptureController
import com.bazaarflipper.client.TextSanitizer
import com.bazaarflipper.config.ConfigManager
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.market.CoflnetBazaarSource
import com.bazaarflipper.market.CoflnetWebSocketClient
import com.bazaarflipper.market.CoflnetWsEvent
import com.bazaarflipper.market.GuiBazaarMarketSource
import com.bazaarflipper.market.HybridMarketSource
import com.bazaarflipper.market.HypixelAuctionApiSource
import com.bazaarflipper.market.HypixelBazaarApiSource
import com.bazaarflipper.telemetry.ModTelemetry
import com.bazaarflipper.ui.ContainerOverlayController
import com.bazaarflipper.ui.FlipHudOverlay
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean

object BazaarFlipperClient : ClientModInitializer {
    const val MOD_ID = "bazaar_flipper"
    const val FALLBACK_VERSION = "0.1.0-beta.1"

    @Volatile
    var modVersion: String = FALLBACK_VERSION
        private set

    @Volatile
    var appConfig: AppConfig = AppConfig()
        private set

    @Volatile
    var config: ModConfig = ModConfig()
        private set

    private lateinit var configPath: Path
    private var configStore: ConfigStore? = null
    private var coflnetSource: CoflnetBazaarSource? = null
    private var coflnetWsClient: CoflnetWebSocketClient? = null
    private var bazaarApiSource: HypixelBazaarApiSource? = null
    private var auctionApiSource: HypixelAuctionApiSource? = null
    private val shutdownRan = AtomicBoolean(false)

    fun updateConfig(newConfig: ModConfig) {
        val updated = AppConfig.fromLegacyModConfig(newConfig, appConfig)
        appConfig = updated
        config = updated.toLegacyModConfig()
        configStore?.update { updated }
    }

    fun previewAppConfig(newAppConfig: AppConfig) {
        val validated = newAppConfig.validated().config
        appConfig = validated
        config = validated.toLegacyModConfig()
    }

    fun commitAppConfig(newAppConfig: AppConfig) {
        val prev = config
        val validated = newAppConfig.validated().config
        appConfig = validated
        config = validated.toLegacyModConfig()
        configStore?.saveNow(validated)
        reconfigureLiveServices(prev)
    }

    fun consumePendingConfigNotice(): String? = configStore?.consumePendingNotice()

    fun onConfigUpdated(newConfig: ModConfig) {
        val prev = config
        val updated = AppConfig.fromLegacyModConfig(newConfig, appConfig)
        appConfig = updated
        config = updated.toLegacyModConfig()
        configStore?.saveNow(updated)
        reconfigureLiveServices(prev)
    }

    private fun reconfigureLiveServices(prev: ModConfig) {

        if (config.marketSourceMode == MarketSourceMode.COFLNET) {
            coflnetSource?.start()
            if (config.coflnetSessionToken.isBlank()) {
                coflnetWsClient?.stop()
            } else if (prev.coflnetSessionToken != config.coflnetSessionToken || prev.marketSourceMode != MarketSourceMode.COFLNET) {
                coflnetWsClient?.stop()
                coflnetWsClient?.start()
            }
        } else {
            coflnetSource?.stop()
            coflnetWsClient?.stop()
        }

        if (config.marketSourceMode != MarketSourceMode.GUI) {
            bazaarApiSource?.start()
            bazaarApiSource?.requestRefresh()
        } else {
            bazaarApiSource?.stop()
        }

        if (config.auctionApiEnabled) {
            auctionApiSource?.start()
            if (!prev.auctionApiEnabled || prev.apiBaseUrl != config.apiBaseUrl) {
                auctionApiSource?.requestRefresh()
            }
        } else {
            auctionApiSource?.stop()
        }

        ModTelemetry.info(
            "config",
            "Reconfigured live services (src=${config.marketSourceMode}, nav=${config.bazaarNavigationMode}, ah=${config.auctionApiEnabled}, ws=${config.coflnetSessionToken.isNotBlank()}, debug=${config.debugLogging})",
        )
    }

    private fun logFromSource(category: String, level: String, msg: String) {
        when (level) {
            "DEBUG" -> ModTelemetry.debug(category, msg)
            "WARN" -> ModTelemetry.warn(category, msg)
            "ERROR" -> ModTelemetry.error(category, msg)
            else -> ModTelemetry.info(category, msg)
        }
    }

    private fun shutdownAll() {
        if (!shutdownRan.compareAndSet(false, true)) return
        BazaarClientController.shutdown()
        coflnetWsClient?.stop()
        coflnetSource?.stop()
        bazaarApiSource?.stop()
        auctionApiSource?.stop()
        configStore?.close()
        ModTelemetry.info("shutdown", "Clean shutdown complete for $MOD_ID v$modVersion")
    }

    override fun onInitializeClient() {
        val loader = FabricLoader.getInstance()
        modVersion = loader.getModContainer(MOD_ID)
            .map { it.metadata.version.friendlyString }
            .orElse(FALLBACK_VERSION)

        val configDir = loader.configDir
        configPath = ConfigManager.defaultPath(configDir)
        val store = ConfigManager.store(configPath)
        configStore = store
        appConfig = store.load()
        config = appConfig.toLegacyModConfig()

        ModTelemetry.init(configDir) { config.debugLogging }
        for (warning in store.lastWarnings) {
            ModTelemetry.warn("config", warning)
        }

        val guiSource = GuiBazaarMarketSource()
        val coflnet = CoflnetBazaarSource(
            configProvider = { config },
            onSnapshot = { BazaarClientController.recomputeAnalysis() },
            onLog = { level, msg -> logFromSource("coflnet", level, msg) },
        )
        val wsClient = CoflnetWebSocketClient(
            playerNameProvider = {
                Minecraft.getInstance().user?.name ?: "player"
            },
            modVersion = modVersion,
            sessionTokenProvider = { config.coflnetSessionToken },
            onEvent = { event ->
                when (event) {
                    is CoflnetWsEvent.LoggedIn -> ModTelemetry.info("coflnet-ws", "loggedIn verified=${event.verified}")
                    is CoflnetWsEvent.WriteToChat -> ModTelemetry.info("coflnet-ws", TextSanitizer.vanillaChatText(event.message))
                    is CoflnetWsEvent.PlaceOrder -> ModTelemetry.info(
                        "coflnet-ws",
                        "Recommendation ${event.type}: ${if (event.recommendation.isBuyOrder) "BUY" else "SELL"} ${event.recommendation.amount}x ${event.recommendation.itemName} @ ${event.recommendation.pricePerUnit}",
                    )
                    is CoflnetWsEvent.CancelOrder -> ModTelemetry.info(
                        "coflnet-ws",
                        "Cancel recommendation: ${event.recommendation.itemName}",
                    )
                    is CoflnetWsEvent.Ping -> Unit
                    is CoflnetWsEvent.Unknown -> ModTelemetry.debug("coflnet-ws", "Unknown frame type='${event.type}'")
                }
            },
            onLog = { level, msg -> logFromSource("coflnet-ws", level, msg) },
        )
        val bzApi = HypixelBazaarApiSource(
            configProvider = { config },
            onSnapshot = { BazaarClientController.recomputeAnalysis() },
            onLog = { level, msg -> logFromSource("bazaar-api", level, msg) },
        )
        val ahApi = HypixelAuctionApiSource(
            configProvider = { config },
            onLog = { level, msg -> logFromSource("auction-api", level, msg) },
        )
        val hybridSource = HybridMarketSource(
            apiSource = bzApi,
            guiSource = guiSource,
            modeProvider = { config.marketSourceMode },
            coflnetSource = coflnet,
        )

        coflnetSource = coflnet
        coflnetWsClient = wsClient
        bazaarApiSource = bzApi
        auctionApiSource = ahApi

        val capturesDir = configDir.resolve(MOD_ID).resolve("captures")
        val ledgerPath = com.bazaarflipper.profit.RealizedProfitLedger.defaultPath(configDir)
        ScreenCaptureController.init(capturesDir)
        BazaarClientController.register(
            configPath = configPath,
            guiSource = guiSource,
            bazaarApiSource = bzApi,
            auctionApiSource = ahApi,
            hybridSource = hybridSource,
            coflnetSource = coflnet,
            profitLedgerPath = ledgerPath,
        )
        FlipHudOverlay.register()
        ContainerOverlayController.register()

        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            BazaarClientController.onDisconnect()
        }
        ClientLifecycleEvents.CLIENT_STOPPING.register { _ ->
            shutdownAll()
        }
        Runtime.getRuntime().addShutdownHook(
            Thread({ shutdownAll() }, "bzflip-shutdown")
        )

        if (config.marketSourceMode == MarketSourceMode.COFLNET) {
            coflnet.start()
            if (config.coflnetSessionToken.isNotBlank()) {
                wsClient.start()
            }
        }
        if (config.marketSourceMode != MarketSourceMode.GUI) {
            bzApi.start()
        }
        if (config.auctionApiEnabled) {
            ahApi.start()
        }

        ModTelemetry.info(
            "init",
            "Initialized $MOD_ID v$modVersion (schema=${appConfig.schemaVersion}, src=${config.marketSourceMode}, nav=${config.bazaarNavigationMode}, tax=${config.bazaarFlipperUpgrade}, requirePurse=${config.requireLivePurseForAutoBuy})",
        )
    }
}
