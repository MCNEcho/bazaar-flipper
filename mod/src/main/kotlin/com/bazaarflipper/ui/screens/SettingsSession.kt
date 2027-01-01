package com.bazaarflipper.ui.screens

import com.bazaarflipper.config.definitions.SettingCategory
import com.bazaarflipper.config.definitions.SettingRegistry
import com.bazaarflipper.config.definitions.SettingSpec
import com.bazaarflipper.config.model.AppConfig

data class LayoutRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
) {
    val right: Int get() = x + width
    val bottom: Int get() = y + height
}

data class SettingsLayout(
    val screenWidth: Int,
    val screenHeight: Int,
    val panel: LayoutRect,
    val header: LayoutRect,
    val footer: LayoutRect,
    val sidebar: LayoutRect,
    val center: LayoutRect,
    val details: LayoutRect?,
    val showDetailsPanel: Boolean,
    val compactSidebar: Boolean,
) {
    companion object {
        const val DETAILS_COLLAPSE_WIDTH = 540

        fun compute(
            width: Int,
            height: Int,
            detailsRequested: Boolean = true,
        ): SettingsLayout {
            val w = width.coerceAtLeast(320)
            val h = height.coerceAtLeast(240)
            val modalW = if (w <= 420) w - 8 else (w * 0.72).toInt().coerceIn(minOf(w - 16, 460), 640)
            val modalH = if (h <= 280) h - 8 else (h * 0.76).toInt().coerceIn(minOf(h - 16, 250), 390)
            val panelX = (w - modalW) / 2
            val panelY = (h - modalH) / 2
            val panel = LayoutRect(panelX, panelY, modalW, modalH)

            val pad = if (modalW < 420) 4 else 6
            val gap = if (modalW < 420) 4 else 6
            val headerH = if (modalH < 260) 26 else 30
            val footerH = if (modalH < 260) 26 else 28

            val header = LayoutRect(panel.x + pad, panel.y + pad, (panel.width - pad * 2).coerceAtLeast(1), headerH)
            val footerY = (panel.bottom - pad - footerH).coerceAtLeast(header.bottom + 4)
            val footer = LayoutRect(panel.x + pad, footerY, (panel.width - pad * 2).coerceAtLeast(1), footerH)

            val bodyY = header.bottom + gap
            val bodyH = (footer.y - gap - bodyY).coerceAtLeast(64)

            val compactSidebar = modalW < 500
            val sidebarW = when {
                modalW < 380 -> 72
                modalW < 500 -> 88
                else -> 112
            }
            val sidebar = LayoutRect(panel.x + pad, bodyY, sidebarW, bodyH)

            val showDetails = detailsRequested && modalW >= DETAILS_COLLAPSE_WIDTH
            val detailsW = if (showDetails) (modalW * 0.27).toInt().coerceIn(146, 178) else 0
            val centerX = sidebar.right + gap
            val reservedRight = if (showDetails) detailsW + gap else 0
            val centerW = (panel.right - pad - centerX - reservedRight).coerceAtLeast(120)
            val center = LayoutRect(centerX, bodyY, centerW, bodyH)

            val details = if (showDetails) {
                LayoutRect(center.right + gap, bodyY, detailsW, bodyH)
            } else {
                null
            }

            return SettingsLayout(
                screenWidth = w,
                screenHeight = h,
                panel = panel,
                header = header,
                footer = footer,
                sidebar = sidebar,
                center = center,
                details = details,
                showDetailsPanel = showDetails,
                compactSidebar = compactSidebar,
            )
        }
    }
}

class SettingsSession(
    val initialConfig: AppConfig,
    private val maxUndoDepth: Int = DEFAULT_MAX_UNDO_DEPTH,
    private val onPreview: (AppConfig) -> Unit = {},
) {
    var currentConfig: AppConfig = initialConfig.validated().config
        private set

    private val undoStack = ArrayDeque<AppConfig>()
    private val redoStack = ArrayDeque<AppConfig>()

    var committed: Boolean = false
        private set

    val isDirty: Boolean
        get() = currentConfig != initialConfig

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    val undoCount: Int
        get() = undoStack.size

    val redoCount: Int
        get() = redoStack.size

    fun apply(transform: (AppConfig) -> AppConfig): AppConfig {
        val next = transform(currentConfig).validated().config
        if (next == currentConfig) return currentConfig

        undoStack.addLast(currentConfig)
        while (undoStack.size > maxUndoDepth.coerceAtLeast(1)) {
            undoStack.removeFirst()
        }
        redoStack.clear()
        committed = false
        currentConfig = next
        onPreview(currentConfig)
        return currentConfig
    }

    fun <T> setValue(spec: SettingSpec<T>, value: T): AppConfig =
        apply { spec.setter(it, value) }

    fun undo(): AppConfig? {
        val previous = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(currentConfig)
        committed = false
        currentConfig = previous
        onPreview(currentConfig)
        return currentConfig
    }

    fun redo(): AppConfig? {
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(currentConfig)
        committed = false
        currentConfig = next
        onPreview(currentConfig)
        return currentConfig
    }

    fun <T> resetSetting(spec: SettingSpec<T>): AppConfig =
        apply { spec.reset(it) }

    fun resetCategory(category: SettingCategory): AppConfig =
        apply { SettingRegistry.resetCategory(it, category) }

    fun resetAll(): AppConfig =
        apply { AppConfig() }

    fun isModifiedFromDefault(spec: SettingSpec<*>): Boolean =
        spec.isModified(currentConfig)

    fun isDirtyFromInitial(spec: SettingSpec<*>): Boolean =
        spec.getter(currentConfig) != spec.getter(initialConfig)

    fun categoryHasChanges(category: SettingCategory): Boolean =
        SettingRegistry.byCategory(category).any { it.isModified(currentConfig) }

    fun categoryHasUnsavedChanges(category: SettingCategory): Boolean =
        SettingRegistry.byCategory(category).any { isDirtyFromInitial(it) }

    fun visibleSpecs(category: SettingCategory): List<SettingSpec<*>> =
        SettingRegistry.byCategory(category).filter {
            it.visibleWhen(currentConfig) && (currentConfig.general.developerMode || !it.advancedOnly)
        }

    fun search(query: String, resolver: (String) -> String = { it }): List<SettingSpec<*>> =
        SettingRegistry.search(query, resolver).filter { it.visibleWhen(currentConfig) }

    fun commit(): AppConfig {
        committed = true
        return currentConfig.validated().config
    }

    /** Reverts unsaved preview edits if closed without committing; returns true if a revert occurred. */
    fun revertIfUncommitted(): Boolean {
        if (committed || !isDirty) return false
        revert()
        return true
    }

    fun revert(): AppConfig {
        val target = initialConfig.validated().config
        undoStack.clear()
        redoStack.clear()
        committed = false
        currentConfig = target
        onPreview(target)
        return target
    }

    companion object {
        const val DEFAULT_MAX_UNDO_DEPTH = 100
    }
}
