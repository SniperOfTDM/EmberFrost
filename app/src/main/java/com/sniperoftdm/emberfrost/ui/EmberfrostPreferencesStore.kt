package com.sniperoftdm.emberfrost.ui

import android.content.Context
import com.sniperoftdm.emberfrost.root.RootTurboSettings
import com.sniperoftdm.emberfrost.storage.export.ExportFormat

data class EmberfrostUserPrefs(
    val defaultSimpleMode: Boolean = true,
    val gridLinesEnabled: Boolean = false,
    val horizonTickEnabled: Boolean = true,
    val leftHandedErgonomics: Boolean = false,
    val defaultCinemaHudPro: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val defaultExportFormat: ExportFormat = ExportFormat.JPEG_C2PA,
    val publishExportsToGallery: Boolean = true,
    val embedC2paIntegrityProof: Boolean = true,
    val probeVendorCapabilities: Boolean = false,
    val enableVendorHighFps: Boolean = false,
    val rootSettings: RootTurboSettings = RootTurboSettings()
)

/**
 * Local offline SharedPreferences persistence for ergonomics, HUD defaults, hybrid export preferences,
 * and strictly opt-in Root Turbo toggles (all root write flags default to false).
 */
class EmberfrostPreferencesStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): EmberfrostUserPrefs {
        val formatName = prefs.getString(KEY_EXPORT_FORMAT, ExportFormat.JPEG_C2PA.name)
        val format = runCatching { ExportFormat.valueOf(formatName ?: "") }
            .getOrDefault(ExportFormat.JPEG_C2PA)

        return EmberfrostUserPrefs(
            defaultSimpleMode = prefs.getBoolean(KEY_DEFAULT_SIMPLE_MODE, true),
            gridLinesEnabled = prefs.getBoolean(KEY_GRID_LINES, false),
            horizonTickEnabled = prefs.getBoolean(KEY_HORIZON_TICK, true),
            leftHandedErgonomics = prefs.getBoolean(KEY_LEFT_HANDED, false),
            defaultCinemaHudPro = prefs.getBoolean(KEY_DEFAULT_HUD_PRO, false),
            hapticsEnabled = prefs.getBoolean(KEY_HAPTICS, true),
            defaultExportFormat = format,
            publishExportsToGallery = prefs.getBoolean(KEY_PUBLISH_GALLERY, true),
            embedC2paIntegrityProof = prefs.getBoolean(KEY_EMBED_C2PA, true),
            probeVendorCapabilities = prefs.getBoolean(KEY_PROBE_VENDOR_CAPS, false),
            enableVendorHighFps = prefs.getBoolean(KEY_ENABLE_VENDOR_HFPS, false),
            rootSettings = RootTurboSettings(
                masterOptInEnabled = prefs.getBoolean(KEY_ROOT_MASTER, false),
                enableDdrFactoryPinningR1 = prefs.getBoolean(KEY_ROOT_DDR_R1, false),
                enableAuxLensResetpropR2 = prefs.getBoolean(KEY_ROOT_AUX_R2, false),
                enableActiveCaptureFifoR3 = prefs.getBoolean(KEY_ROOT_FIFO_R3, false),
                enableReadOnlyTelemetryStripR7 = prefs.getBoolean(KEY_ROOT_TELEMETRY_R7, true)
            )
        )
    }

    fun save(state: EmberfrostUserPrefs) {
        prefs.edit()
            .putBoolean(KEY_DEFAULT_SIMPLE_MODE, state.defaultSimpleMode)
            .putBoolean(KEY_GRID_LINES, state.gridLinesEnabled)
            .putBoolean(KEY_HORIZON_TICK, state.horizonTickEnabled)
            .putBoolean(KEY_LEFT_HANDED, state.leftHandedErgonomics)
            .putBoolean(KEY_DEFAULT_HUD_PRO, state.defaultCinemaHudPro)
            .putBoolean(KEY_HAPTICS, state.hapticsEnabled)
            .putString(KEY_EXPORT_FORMAT, state.defaultExportFormat.name)
            .putBoolean(KEY_PUBLISH_GALLERY, state.publishExportsToGallery)
            .putBoolean(KEY_EMBED_C2PA, state.embedC2paIntegrityProof)
            .putBoolean(KEY_PROBE_VENDOR_CAPS, state.probeVendorCapabilities)
            .putBoolean(KEY_ENABLE_VENDOR_HFPS, state.enableVendorHighFps)
            .putBoolean(KEY_ROOT_MASTER, state.rootSettings.masterOptInEnabled)
            .putBoolean(KEY_ROOT_DDR_R1, state.rootSettings.enableDdrFactoryPinningR1)
            .putBoolean(KEY_ROOT_AUX_R2, state.rootSettings.enableAuxLensResetpropR2)
            .putBoolean(KEY_ROOT_FIFO_R3, state.rootSettings.enableActiveCaptureFifoR3)
            .putBoolean(KEY_ROOT_TELEMETRY_R7, state.rootSettings.enableReadOnlyTelemetryStripR7)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "emberfrost_user_prefs"
        private const val KEY_DEFAULT_SIMPLE_MODE = "default_simple_mode"
        private const val KEY_GRID_LINES = "grid_lines_enabled"
        private const val KEY_HORIZON_TICK = "horizon_tick_enabled"
        private const val KEY_LEFT_HANDED = "left_handed"
        private const val KEY_DEFAULT_HUD_PRO = "default_hud_pro"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_EXPORT_FORMAT = "export_format"
        private const val KEY_PUBLISH_GALLERY = "publish_gallery"
        private const val KEY_EMBED_C2PA = "embed_c2pa"
        private const val KEY_PROBE_VENDOR_CAPS = "probe_vendor_caps"
        private const val KEY_ENABLE_VENDOR_HFPS = "enable_vendor_hfps"
        private const val KEY_ROOT_MASTER = "root_master_optin"
        private const val KEY_ROOT_DDR_R1 = "root_ddr_r1"
        private const val KEY_ROOT_AUX_R2 = "root_aux_r2"
        private const val KEY_ROOT_FIFO_R3 = "root_fifo_r3"
        private const val KEY_ROOT_TELEMETRY_R7 = "root_telemetry_r7"
    }
}
