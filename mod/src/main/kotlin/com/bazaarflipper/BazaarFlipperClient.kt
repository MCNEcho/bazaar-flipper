package com.bazaarflipper

import com.bazaarflipper.client.BazaarClientController
import com.bazaarflipper.client.NoRenderController
import com.bazaarflipper.client.TextSanitizer
import com.bazaarflipper.config.ChangelogCatalog
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.market.CoflnetBazaarSource
import com.bazaarflipper.market.CoflnetWebSocketClient
import com.bazaarflipper.market.CoflnetWsEvent
import com.bazaarflipper.market.GuiBazaarMarketSource
import com.bazaarflipper.market.HybridMarketSource
import com.bazaarflipper.market.HypixelBazaarApiSource
import com.bazaarflipper.telemetry.ModTelemetry
import com.bazaarflipper.ui.ContainerOverlayController
import com.bazaarflipper.ui.FlipHudOverlay
import com.bazaarflipper.ui.NoRenderOverlay
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean

object BazaarFlipperClient : ClientModInitializer {
    const val MOD_ID = "bazaar_flipper"
    const val FALLBACK_VERSION = "0.4.1-beta.2"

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
    private val shutdownRan = AtomicBoolean(false)

    fun configDirPath(): Path =
        if (::configPath.isInitialized && configPath.parent != null) {
            configPath.parent
        } else {
            runCatching { FabricLoader.getInstance().configDir.resolve(MOD_ID) }
                .getOrElse { Path.of("config", MOD_ID) }
        }

    fun reloadConfig(): ModConfig {
        val store = configStore ?: ConfigStore(configPath).also { configStore = it }
        val prev = config
        val loaded = store.load()
        val baselined = applyFreshInstallBaselineIfClean(store, loaded)
        appConfig = baselined
        config = baselined.toLegacyModConfig()
        reconfigureLiveServices(prev)
        return config
    }

    private fun applyFreshInstallBaselineIfClean(store: ConfigStore, loaded: AppConfig): AppConfig {
        val baselined = ChangelogCatalog.applyFreshInstallBaseline(loaded, modVersion)
        if (baselined !== loaded && store.lastWarnings.isEmpty()) {
            store.saveNow(baselined)
        }
        return baselined
    }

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

    /**
     * Persists a non-trading metadata flag (such as changelog seen/notified version) on top of the
     * last persisted [ConfigStore.current] snapshot without flushing any unsaved Settings preview
     * draft to disk or triggering [reconfigureLiveServices].
     */
    fun persistMetadataUpdate(transform: (AppConfig) -> AppConfig): Boolean {
        val before = appConfig
        val store = configStore
        val updatedLive = if (store != null) {
            store.persistMetadataOnCommitted(before, transform)
        } else {
            transform(before).validated().config
        }
        val changed = updatedLive != before
        if (changed) {
            appConfig = updatedLive
            config = updatedLive.toLegacyModConfig()
        }
        return changed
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

        ModTelemetry.info(
            "config",
            "Reconfigured live services (src=${config.marketSourceMode}, nav=${config.bazaarNavigationMode}, ws=${config.coflnetSessionToken.isNotBlank()}, debug=${config.debugLogging})",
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
        configStore?.close()
        ModTelemetry.info("shutdown", "Clean shutdown complete for $MOD_ID v$modVersion")
    }

    override fun onInitializeClient() {
        val loader = FabricLoader.getInstance()
        modVersion = loader.getModContainer(MOD_ID)
            .map { it.metadata.version.friendlyString }
            .orElse(FALLBACK_VERSION)

        val configDir = loader.configDir
        configPath = ConfigStore.defaultPath(configDir)
        val store = ConfigStore(configPath)
        configStore = store
        val loaded = store.load()
        appConfig = applyFreshInstallBaselineIfClean(store, loaded)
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
                    is CoflnetWsEvent.PlaceOrder -> {
                        val hintItem = event.recommendation.itemTag?.takeIf { it.isNotBlank() } ?: event.recommendation.itemName
                        ModTelemetry.info(
                            "coflnet-ws",
                            "Recommendation ${event.type}: ${if (event.recommendation.isBuyOrder) "BUY" else "SELL"} ${event.recommendation.amount}x $hintItem @ ${event.recommendation.pricePerUnit}",
                        )
                        BazaarClientController.onCoflnetPlaceOrder(
                            itemName = hintItem,
                            isBuyOrder = event.recommendation.isBuyOrder,
                        )
                    }
                    is CoflnetWsEvent.CancelOrder -> {
                        val hintItem = event.recommendation.itemTag?.takeIf { it.isNotBlank() } ?: event.recommendation.itemName
                        ModTelemetry.info(
                            "coflnet-ws",
                            "Cancel recommendation: $hintItem",
                        )
                        BazaarClientController.onCoflnetCancelOrder(hintItem)
                    }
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
        val hybridSource = HybridMarketSource(
            apiSource = bzApi,
            guiSource = guiSource,
            modeProvider = { config.marketSourceMode },
            coflnetSource = coflnet,
        )

        coflnetSource = coflnet
        coflnetWsClient = wsClient
        bazaarApiSource = bzApi

        val ledgerPath = com.bazaarflipper.profit.RealizedProfitLedger.defaultPath(configDir)
        BazaarClientController.register(
            configPath = configPath,
            guiSource = guiSource,
            bazaarApiSource = bzApi,
            hybridSource = hybridSource,
            coflnetSource = coflnet,
            profitLedgerPath = ledgerPath,
        )
        NoRenderOverlay.register()
        FlipHudOverlay.register()
        ContainerOverlayController.register()

        ClientPlayConnectionEvents.DISCONNECT.register { _, client ->
            NoRenderController.onDisconnectOrShutdown(client)
            BazaarClientController.onDisconnect()
        }
        ClientLifecycleEvents.CLIENT_STOPPING.register { client ->
            NoRenderController.onDisconnectOrShutdown(client)
            com.bazaarflipper.ui.theme.ThemeImageManager.releaseActiveTexture()
            com.bazaarflipper.ui.theme.ClientFontManager.releaseCustomFont()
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

        ModTelemetry.info(
            "init",
            "Initialized $MOD_ID v$modVersion (schema=${appConfig.schemaVersion}, src=${config.marketSourceMode}, nav=${config.bazaarNavigationMode}, tax=${config.bazaarFlipperUpgrade}, requirePurse=${config.requireLivePurseForAutoBuy})",
        )
    }
}
