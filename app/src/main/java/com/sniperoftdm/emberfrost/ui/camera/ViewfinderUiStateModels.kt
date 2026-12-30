package com.sniperoftdm.emberfrost.ui.camera

import com.sniperoftdm.emberfrost.camera.EmberfrostCaptureMode
import com.sniperoftdm.emberfrost.camera.ExposurePriorityMode
import com.sniperoftdm.emberfrost.camera.ManualCameraControlState
import com.sniperoftdm.emberfrost.camera.VideoExposureControlState
import com.sniperoftdm.emberfrost.gl.AnamorphicDesqueeze
import com.sniperoftdm.emberfrost.video.BitratePreset
import com.sniperoftdm.emberfrost.video.EffectiveVideoCapabilities
import com.sniperoftdm.emberfrost.video.VideoCodecOption
import com.sniperoftdm.emberfrost.video.VideoHdrMode
import com.sniperoftdm.emberfrost.video.VideoRecordTransportState
import com.sniperoftdm.emberfrost.video.VideoRecordingConfig
import com.sniperoftdm.emberfrost.video.VideoResolutionPreset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

/**
 * Top-level viewfinder complexity layer.
 * Simple Mode is ON by default on first launch; Studio Mode exposes full manual controls.
 */
enum class ViewfinderExperienceMode(val label: String) {
    SIMPLE("Simple"),
    STUDIO("Studio")
}

/**
 * Three-family mode carousel replacing the 7-tab overflowing strip.
 */
enum class CaptureModeFamily(val label: String) {
    PHOTO("Photo"),
    VIDEO("Video"),
    STUDIO("Studio")
}

enum class PhotoSubMode(
    val label: String,
    val badge: String?,
    val captureMode: EmberfrostCaptureMode
) {
    AUTO("Auto", null, EmberfrostCaptureMode.HDR_M1),
    HDR("HDR", "HDR", EmberfrostCaptureMode.HDR_M1),
    NIGHT("Night", "Night", EmberfrostCaptureMode.NIGHT_N6)
}

enum class VideoSubMode(
    val label: String,
    val badge: String?,
    val isVideoRecorder: Boolean,
    val captureMode: EmberfrostCaptureMode?
) {
    STANDARD("Standard", null, true, null),
    V_ND("Virtual ND", "V-ND", false, EmberfrostCaptureMode.VIRTUAL_ND_N3),
    V_GND("Virtual GND", "V-GND", false, EmberfrostCaptureMode.VIRTUAL_GND_N1),
    FOCUS("Focus Stack", "Focus", false, EmberfrostCaptureMode.FOCUS_STACK_N2)
}

enum class StudioSubMode(
    val label: String,
    val badge: String,
    val isVideoRecorder: Boolean,
    val captureMode: EmberfrostCaptureMode?
) {
    PRO_BAYER("Pro RAW", "PRO", false, EmberfrostCaptureMode.PRO_BAYER_P4),
    HDR("HDR Merge", "HDR", false, EmberfrostCaptureMode.HDR_M1),
    NIGHT("Night Stack", "Night", false, EmberfrostCaptureMode.NIGHT_N6),
    FOCUS("Focus Stack", "Focus", false, EmberfrostCaptureMode.FOCUS_STACK_N2),
    V_ND("Virtual ND", "V-ND", false, EmberfrostCaptureMode.VIRTUAL_ND_N3),
    V_GND("Virtual GND", "V-GND", false, EmberfrostCaptureMode.VIRTUAL_GND_N1),
    VIDEO("Cinema Video", "Video", true, null)
}

enum class StudioTelemetryField(val label: String, val contentDescription: String) {
    ISO("ISO", "Adjust ISO sensitivity"),
    SHUTTER("Shutter", "Adjust shutter speed"),
    EV("EV", "Adjust exposure compensation"),
    WB("WB", "Adjust white balance"),
    FOCUS("Focus", "Adjust focus mode and distance"),
    AE_LOCK("AE/AF Lock", "Toggle auto exposure and focus lock")
}

enum class StudioBottomDrawerTab(val label: String) {
    MONITOR("Monitor"),
    FORMAT("Format"),
    DIAGNOSTICS("Diagnostics")
}

enum class StudioVideoSummaryGroup(val label: String) {
    FORMAT("Format"),
    COLOR("Color"),
    STABILIZATION("Stab"),
    ANAMORPHIC("Anamorphic")
}

enum class ViewfinderSheetTarget {
    NONE,
    ISO,
    SHUTTER,
    EV,
    WB,
    FOCUS,
    LENS,
    FORMAT,
    SIMPLE_VIDEO,
    STUDIO_VIDEO_FORMAT,
    STUDIO_VIDEO_COLOR,
    STUDIO_VIDEO_STAB,
    STUDIO_VIDEO_ANAMORPHIC,
    PHOTO_SUBMODES,
    VIDEO_SUBMODES,
    STUDIO_SUBMODES
}

enum class ManualOverrideKind {
    ISO,
    SHUTTER,
    EV,
    WB,
    FOCUS
}

data class ActiveOverrideChip(
    val kind: ManualOverrideKind,
    val label: String,
    val clearDescription: String
)

data class InteractiveUiItemSpec(
    val id: String,
    val label: String,
    val contentDescription: String,
    val minTouchTargetDp: Int = ViewfinderAccessibilitySpec.MIN_SIMPLE_TAP_TARGET_DP,
    val estimatedWidthDp: Int = 72
)

data class ViewfinderUiState(
    val experienceMode: ViewfinderExperienceMode = ViewfinderExperienceMode.SIMPLE,
    val activeFamily: CaptureModeFamily = CaptureModeFamily.PHOTO,
    val lastNonStudioFamily: CaptureModeFamily = CaptureModeFamily.PHOTO,
    val photoSubMode: PhotoSubMode = PhotoSubMode.AUTO,
    val videoSubMode: VideoSubMode = VideoSubMode.STANDARD,
    val studioSubMode: StudioSubMode = StudioSubMode.PRO_BAYER,
    val studioHudHidden: Boolean = false,
    val studioDrawerOpen: Boolean = false,
    val studioDrawerTab: StudioBottomDrawerTab = StudioBottomDrawerTab.MONITOR,
    val activeSheet: ViewfinderSheetTarget = ViewfinderSheetTarget.NONE,
    val gridEnabled: Boolean = false,
    val horizonTickEnabled: Boolean = true,
    val showStorageCountdownToggle: Boolean = false
) {
    val isSimpleMode: Boolean get() = experienceMode == ViewfinderExperienceMode.SIMPLE
    val isStudioMode: Boolean get() = experienceMode == ViewfinderExperienceMode.STUDIO

    val isVideoRecordingFamilyActive: Boolean
        get() = when (activeFamily) {
            CaptureModeFamily.VIDEO -> videoSubMode.isVideoRecorder
            CaptureModeFamily.STUDIO -> studioSubMode.isVideoRecorder
            CaptureModeFamily.PHOTO -> false
        }

    val activeCaptureMode: EmberfrostCaptureMode
        get() = when (activeFamily) {
            CaptureModeFamily.PHOTO -> photoSubMode.captureMode
            CaptureModeFamily.VIDEO -> videoSubMode.captureMode ?: EmberfrostCaptureMode.HDR_M1
            CaptureModeFamily.STUDIO -> studioSubMode.captureMode ?: EmberfrostCaptureMode.PRO_BAYER_P4
        }

    fun subBadgeFor(family: CaptureModeFamily): String? = when (family) {
        CaptureModeFamily.PHOTO -> photoSubMode.badge
        CaptureModeFamily.VIDEO -> videoSubMode.badge
        CaptureModeFamily.STUDIO -> if (activeFamily == CaptureModeFamily.STUDIO) studioSubMode.badge else null
    }
}

data class SimpleModeLayoutDescriptor(
    val topBarItems: List<InteractiveUiItemSpec>,
    val thumbZoneItems: List<InteractiveUiItemSpec>,
    val modeFamilyPills: List<InteractiveUiItemSpec>,
    val showTimecode: Boolean,
    val showMicMeters: Boolean,
    val showHardwareStats: Boolean,
    val showHorizonTick: Boolean,
    val showGrid: Boolean,
    val showCinemaDeck: Boolean
)

data class StudioModeLayoutDescriptor(
    val telemetryItems: List<InteractiveUiItemSpec>,
    val hasPermanentSixPillManualRow: Boolean,
    val activeOverrideChips: List<ActiveOverrideChip>,
    val showResetAllChip: Boolean,
    val cinemaSummaryChips: List<InteractiveUiItemSpec>,
    val isPermanent25ChipCinemaGrid: Boolean,
    val drawerTabs: List<StudioBottomDrawerTab>,
    val hudCollapsed: Boolean
)

data class CinemaModeHudDescriptor(
    val isRecordingActive: Boolean,
    val showRecTally: Boolean,
    val showTimecode: Boolean,
    val showVuMeters: Boolean,
    val showStorageCountdown: Boolean,
    val showPauseAndMarker: Boolean,
    val showCompactVideoState: Boolean
)

data class ModeFamilyLayoutDescriptor(
    val families: List<CaptureModeFamily>,
    val photoSubModes: List<PhotoSubMode>,
    val videoSubModes: List<VideoSubMode>,
    val studioSubModes: List<StudioSubMode>,
    val activeSubBadge: String?,
    val fitsWithoutClippingAt360dp: Boolean
)

/**
 * Consumer-facing friendly copy for Simple and Studio viewfinders.
 */
object ViewfinderFriendlyLabels {

    fun whiteBalanceLabel(manualKelvin: Int?): String =
        if (manualKelvin == null) "WB Auto" else "WB ${manualKelvin}K"

    fun focusLabel(
        manualFocusDiopters: Float?,
        infinityLockEnabled: Boolean
    ): String = when {
        infinityLockEnabled -> "Focus: ∞"
        manualFocusDiopters != null -> {
            val meters = if (manualFocusDiopters <= 0.05f) null else (1.0f / manualFocusDiopters)
            if (meters == null) "Focus: ∞" else String.format(Locale.US, "Focus: Manual %.1fm", meters)
        }
        else -> "Focus: Auto"
    }

    fun shortFocusChip(
        manualFocusDiopters: Float?,
        infinityLockEnabled: Boolean
    ): String = when {
        infinityLockEnabled -> "Focus ∞"
        manualFocusDiopters != null -> {
            if (manualFocusDiopters <= 0.05f) "MF ∞"
            else String.format(Locale.US, "MF %.1fm", 1.0f / manualFocusDiopters)
        }
        else -> "Focus: Auto"
    }

    fun evLabel(evCompensationSteps: Int): String =
        String.format(Locale.US, "EV %+.1f", evCompensationSteps / 3.0)

    fun shutterLabel(exposureNs: Long): String {
        if (exposureNs <= 0L) return "1/100s"
        return if (exposureNs >= 500_000_000L) {
            String.format(Locale.US, "%.1fs", exposureNs / 1_000_000_000.0)
        } else {
            val denom = (1_000_000_000L / exposureNs).coerceAtLeast(1L)
            "1/${denom}s"
        }
    }

    fun autoSceneLabel(lightBandName: String): String {
        val clean = lightBandName
            .substringBefore('_')
            .lowercase(Locale.US)
            .replaceFirstChar { it.uppercase(Locale.US) }
        return "Auto scene · $clean"
    }

    fun simpleVideoSummaryLabel(config: VideoRecordingConfig): String {
        val colorShort = when (config.hdrMode) {
            VideoHdrMode.SDR_8BIT -> "SDR"
            VideoHdrMode.HLG10 -> "HLG10"
            VideoHdrMode.HDR10 -> "HDR10"
        }
        return "${config.codec.label} · ${config.resolution.label} · ${config.fps}fps · $colorShort"
    }

    fun defaultSimpleVideoConfig(): VideoRecordingConfig = VideoRecordingConfig(
        codec = VideoCodecOption.HEVC,
        resolution = VideoResolutionPreset.UHD_4K,
        fps = 30,
        hdrMode = VideoHdrMode.SDR_8BIT,
        bitratePreset = BitratePreset.MEDIUM
    )

    /**
     * Plain-language consumer names for internal spec codes across Darkroom, Vault, Astro, and Settings
     * so users never have to decode raw M1/M2/N1/P1/A1 labels.
     */
    fun plainNameForSpecCode(code: String): String = when (code.trim().uppercase(Locale.US)) {
        "M1" -> "HDR Merge"
        "M2" -> "3D Color Looks"
        "M3" -> "Lens Bokeh & Relight"
        "M4" -> "Natural Detail"
        "N1" -> "Sky Graduated ND"
        "N2" -> "Focus Stacking"
        "N3" -> "Motion Blur ND"
        "N4" -> "Dehaze & Glare Reduce"
        "N5" -> "Highlight Roll-Off"
        "N6" -> "Night Stack"
        "N7" -> "Sun & Astro Compass"
        "P1" -> "Photo Integrity Proof"
        "P4" -> "Pro RAW Multi-Frame"
        "A1" -> "Offline AI Critique"
        "A2" -> "Background Darkroom"
        "A3" -> "Memory Tier Guard"
        "A4" -> "Linear HDR Packet"
        "Q1" -> "Export & Gallery"
        "Q3" -> "Root Safety Audit"
        "R1" -> "DDR Frequency Pinning"
        "R2" -> "Aux Lens Whitelist"
        "R3" -> "Capture Thread Priority"
        "R4" -> "Thermal Monitor"
        "R7" -> "Hardware Telemetry"
        else -> code
    }

    fun darkroomMentorHeading(): String = "${plainNameForSpecCode("A1")} (Gemma 4 E2B)"
    fun vaultIntegrityHeading(): String = "${plainNameForSpecCode("P1")} Verifier"
    fun astroRadarHeading(): String = "${plainNameForSpecCode("N7")} Radar"
    fun settingsExportHeading(): String = "${plainNameForSpecCode("Q1")} Publishing"
    fun settingsRootAuditHeading(): String = "${plainNameForSpecCode("Q3")} & Transparency"
}

/**
 * Pure state transitions & layout descriptors used by both Compose UI and unit tests.
 */
object ViewfinderStateReducer {

    const val SWIPE_GESTURE_THRESHOLD_DP = 48f

    fun initialFirstLaunchState(): ViewfinderUiState = ViewfinderUiState(
        experienceMode = ViewfinderExperienceMode.SIMPLE,
        activeFamily = CaptureModeFamily.PHOTO,
        lastNonStudioFamily = CaptureModeFamily.PHOTO,
        photoSubMode = PhotoSubMode.AUTO,
        videoSubMode = VideoSubMode.STANDARD,
        studioSubMode = StudioSubMode.PRO_BAYER,
        studioHudHidden = false,
        studioDrawerOpen = false,
        gridEnabled = false,
        horizonTickEnabled = true
    )

    fun selectFamily(state: ViewfinderUiState, family: CaptureModeFamily): ViewfinderUiState {
        return when (family) {
            CaptureModeFamily.STUDIO -> state.copy(
                experienceMode = ViewfinderExperienceMode.STUDIO,
                activeFamily = CaptureModeFamily.STUDIO,
                studioHudHidden = false,
                activeSheet = if (state.activeFamily == CaptureModeFamily.STUDIO) {
                    if (state.activeSheet == ViewfinderSheetTarget.STUDIO_SUBMODES) ViewfinderSheetTarget.NONE
                    else ViewfinderSheetTarget.STUDIO_SUBMODES
                } else ViewfinderSheetTarget.NONE
            )
            CaptureModeFamily.PHOTO -> state.copy(
                experienceMode = ViewfinderExperienceMode.SIMPLE,
                activeFamily = CaptureModeFamily.PHOTO,
                lastNonStudioFamily = CaptureModeFamily.PHOTO,
                studioHudHidden = false,
                studioDrawerOpen = false,
                activeSheet = ViewfinderSheetTarget.NONE
            )
            CaptureModeFamily.VIDEO -> state.copy(
                experienceMode = ViewfinderExperienceMode.SIMPLE,
                activeFamily = CaptureModeFamily.VIDEO,
                lastNonStudioFamily = CaptureModeFamily.VIDEO,
                studioHudHidden = false,
                studioDrawerOpen = false,
                activeSheet = ViewfinderSheetTarget.NONE
            )
        }
    }

    fun toggleExperienceMode(state: ViewfinderUiState): ViewfinderUiState {
        return if (state.isSimpleMode) {
            state.copy(
                experienceMode = ViewfinderExperienceMode.STUDIO,
                activeFamily = CaptureModeFamily.STUDIO,
                studioHudHidden = false,
                activeSheet = ViewfinderSheetTarget.NONE
            )
        } else {
            val targetFamily = state.lastNonStudioFamily
            state.copy(
                experienceMode = ViewfinderExperienceMode.SIMPLE,
                activeFamily = targetFamily,
                studioHudHidden = false,
                studioDrawerOpen = false,
                activeSheet = ViewfinderSheetTarget.NONE
            )
        }
    }

    /**
     * Blackmagic-pattern vertical swipe gesture:
     * - Swipe down >= 48dp in Studio expanded -> hides Studio HUD
     * - Swipe down >= 48dp again while Studio HUD hidden -> returns to Simple Mode
     * - Swipe up >= 48dp -> enters / expands Studio HUD
     */
    fun onVerticalSwipe(state: ViewfinderUiState, deltaDp: Float): ViewfinderUiState {
        if (abs(deltaDp) < SWIPE_GESTURE_THRESHOLD_DP) return state
        return if (deltaDp > 0f) {
            // Swipe down
            when {
                state.isStudioMode && !state.studioHudHidden -> state.copy(
                    studioHudHidden = true,
                    studioDrawerOpen = false,
                    activeSheet = ViewfinderSheetTarget.NONE
                )
                state.isStudioMode && state.studioHudHidden -> state.copy(
                    experienceMode = ViewfinderExperienceMode.SIMPLE,
                    activeFamily = state.lastNonStudioFamily,
                    studioHudHidden = false,
                    studioDrawerOpen = false,
                    activeSheet = ViewfinderSheetTarget.NONE
                )
                else -> state.copy(activeSheet = ViewfinderSheetTarget.NONE)
            }
        } else {
            // Swipe up
            when {
                state.isSimpleMode -> state.copy(
                    experienceMode = ViewfinderExperienceMode.STUDIO,
                    activeFamily = CaptureModeFamily.STUDIO,
                    studioHudHidden = false,
                    activeSheet = ViewfinderSheetTarget.NONE
                )
                state.studioHudHidden -> state.copy(
                    studioHudHidden = false
                )
                else -> state.copy(studioDrawerOpen = true)
            }
        }
    }

    fun onTapTelemetryField(state: ViewfinderUiState, field: StudioTelemetryField): ViewfinderUiState {
        val target = when (field) {
            StudioTelemetryField.ISO -> ViewfinderSheetTarget.ISO
            StudioTelemetryField.SHUTTER -> ViewfinderSheetTarget.SHUTTER
            StudioTelemetryField.EV -> ViewfinderSheetTarget.EV
            StudioTelemetryField.WB -> ViewfinderSheetTarget.WB
            StudioTelemetryField.FOCUS -> ViewfinderSheetTarget.FOCUS
            StudioTelemetryField.AE_LOCK -> ViewfinderSheetTarget.NONE
        }
        return state.copy(
            activeSheet = if (state.activeSheet == target) ViewfinderSheetTarget.NONE else target
        )
    }

    fun buildActiveOverrideChips(
        manualControl: ManualCameraControlState
    ): List<ActiveOverrideChip> = buildList {
        manualControl.manualIso?.let { iso ->
            add(ActiveOverrideChip(ManualOverrideKind.ISO, "ISO $iso ✕", "Reset ISO to Auto"))
        }
        manualControl.manualExposureNs?.let { exp ->
            val label = ViewfinderFriendlyLabels.shutterLabel(exp)
            add(ActiveOverrideChip(ManualOverrideKind.SHUTTER, "$label ✕", "Reset shutter speed to Auto"))
        }
        if (manualControl.evCompensationSteps != 0) {
            val ev = ViewfinderFriendlyLabels.evLabel(manualControl.evCompensationSteps)
            add(ActiveOverrideChip(ManualOverrideKind.EV, "$ev ✕", "Reset exposure compensation to 0"))
        }
        manualControl.manualKelvin?.let { k ->
            add(ActiveOverrideChip(ManualOverrideKind.WB, "WB ${k}K ✕", "Reset white balance to Auto"))
        }
        if (manualControl.infinityLockEnabled || manualControl.manualFocusDiopters != null) {
            val label = ViewfinderFriendlyLabels.shortFocusChip(
                manualControl.manualFocusDiopters,
                manualControl.infinityLockEnabled
            )
            add(ActiveOverrideChip(ManualOverrideKind.FOCUS, "$label ✕", "Reset focus to Auto"))
        }
    }

    fun clearOverride(
        manualControl: ManualCameraControlState,
        kind: ManualOverrideKind
    ): ManualCameraControlState = when (kind) {
        ManualOverrideKind.ISO -> manualControl.copy(
            manualIso = null,
            exposureMode = if (manualControl.manualExposureNs != null) ExposurePriorityMode.SHUTTER_PRIORITY else ExposurePriorityMode.AUTO
        )
        ManualOverrideKind.SHUTTER -> manualControl.copy(
            manualExposureNs = null,
            shutterAngleDeg = null,
            exposureMode = if (manualControl.manualIso != null) ExposurePriorityMode.ISO_PRIORITY else ExposurePriorityMode.AUTO
        )
        ManualOverrideKind.EV -> manualControl.copy(evCompensationSteps = 0)
        ManualOverrideKind.WB -> manualControl.copy(manualKelvin = null, manualTint = 0f)
        ManualOverrideKind.FOCUS -> manualControl.copy(manualFocusDiopters = null, infinityLockEnabled = false)
    }

    fun resetAllOverrides(manualControl: ManualCameraControlState): ManualCameraControlState =
        manualControl.copy(
            exposureMode = ExposurePriorityMode.AUTO,
            manualIso = null,
            manualExposureNs = null,
            shutterAngleDeg = null,
            evCompensationSteps = 0,
            manualKelvin = null,
            manualTint = 0f,
            manualFocusDiopters = null,
            infinityLockEnabled = false,
            aeLocked = false
        )

    fun buildSimpleModeDescriptor(
        state: ViewfinderUiState,
        manualControl: ManualCameraControlState,
        videoConfig: VideoRecordingConfig,
        lensLabel: String,
        rollDeg: Double
    ): SimpleModeLayoutDescriptor {
        val hasManualOverride = manualControl.manualIso != null ||
            manualControl.manualExposureNs != null ||
            manualControl.manualKelvin != null ||
            manualControl.manualFocusDiopters != null ||
            manualControl.infinityLockEnabled

        val topBar = listOf(
            InteractiveUiItemSpec(
                id = "top_auto",
                label = if (hasManualOverride) "MANUAL" else "AUTO",
                contentDescription = if (hasManualOverride) "Manual overrides active, tap for Studio controls" else "Auto mode, tap for Studio controls",
                estimatedWidthDp = 76
            ),
            InteractiveUiItemSpec(
                id = "top_lens",
                label = lensLabel,
                contentDescription = "Current lens $lensLabel, tap to pick lens",
                estimatedWidthDp = 64
            ),
            InteractiveUiItemSpec(
                id = "top_settings",
                label = "Settings",
                contentDescription = "Open camera settings",
                estimatedWidthDp = 48
            )
        )

        val thumbItems = if (state.activeFamily == CaptureModeFamily.VIDEO && state.videoSubMode.isVideoRecorder) {
            listOf(
                InteractiveUiItemSpec(
                    id = "simple_video_summary",
                    label = ViewfinderFriendlyLabels.simpleVideoSummaryLabel(videoConfig),
                    contentDescription = "Video format settings: ${ViewfinderFriendlyLabels.simpleVideoSummaryLabel(videoConfig)}",
                    estimatedWidthDp = 220
                )
            )
        } else {
            val evOrIsoLabel = manualControl.manualIso?.let { "ISO $it" }
                ?: ViewfinderFriendlyLabels.evLabel(manualControl.evCompensationSteps)
            listOf(
                InteractiveUiItemSpec(
                    id = "simple_ev",
                    label = evOrIsoLabel,
                    contentDescription = "Adjust exposure: $evOrIsoLabel",
                    estimatedWidthDp = 92
                ),
                InteractiveUiItemSpec(
                    id = "simple_af",
                    label = ViewfinderFriendlyLabels.shortFocusChip(
                        manualControl.manualFocusDiopters,
                        manualControl.infinityLockEnabled
                    ),
                    contentDescription = ViewfinderFriendlyLabels.focusLabel(
                        manualControl.manualFocusDiopters,
                        manualControl.infinityLockEnabled
                    ),
                    estimatedWidthDp = 104
                ),
                InteractiveUiItemSpec(
                    id = "simple_wb",
                    label = ViewfinderFriendlyLabels.whiteBalanceLabel(manualControl.manualKelvin),
                    contentDescription = "White balance: ${ViewfinderFriendlyLabels.whiteBalanceLabel(manualControl.manualKelvin)}",
                    estimatedWidthDp = 92
                )
            )
        }

        val modePills = CaptureModeFamily.entries.map { fam ->
            InteractiveUiItemSpec(
                id = "mode_${fam.name.lowercase(Locale.US)}",
                label = fam.label,
                contentDescription = "${fam.label} mode",
                estimatedWidthDp = 88
            )
        }

        return SimpleModeLayoutDescriptor(
            topBarItems = topBar,
            thumbZoneItems = thumbItems,
            modeFamilyPills = modePills,
            showTimecode = false,
            showMicMeters = false,
            showHardwareStats = false,
            showHorizonTick = state.horizonTickEnabled && abs(rollDeg) > 2.0,
            showGrid = state.gridEnabled,
            showCinemaDeck = false
        )
    }

    fun buildStudioModeDescriptor(
        state: ViewfinderUiState,
        manualControl: ManualCameraControlState,
        lastIso: Int,
        lastExposureNs: Long,
        videoConfig: VideoRecordingConfig,
        videoControl: VideoExposureControlState,
        desqueeze: AnamorphicDesqueeze
    ): StudioModeLayoutDescriptor {
        val displayIso = manualControl.manualIso ?: lastIso
        val displayShutter = ViewfinderFriendlyLabels.shutterLabel(manualControl.manualExposureNs ?: lastExposureNs)
        val displayEv = String.format(Locale.US, "%+.1f EV", manualControl.evCompensationSteps / 3.0)
        val displayWb = ViewfinderFriendlyLabels.whiteBalanceLabel(manualControl.manualKelvin)
        val displayFocus = ViewfinderFriendlyLabels.shortFocusChip(
            manualControl.manualFocusDiopters,
            manualControl.infinityLockEnabled
        )

        val telemetryItems = listOf(
            InteractiveUiItemSpec("tel_iso", "ISO $displayIso", "Adjust ISO sensitivity, currently $displayIso", estimatedWidthDp = 72),
            InteractiveUiItemSpec("tel_shutter", displayShutter, "Adjust shutter speed, currently $displayShutter", estimatedWidthDp = 64),
            InteractiveUiItemSpec("tel_ev", displayEv, "Adjust exposure compensation, currently $displayEv", estimatedWidthDp = 68),
            InteractiveUiItemSpec("tel_wb", displayWb, "Adjust white balance, currently $displayWb", estimatedWidthDp = 72),
            InteractiveUiItemSpec("tel_focus", displayFocus, "Adjust focus, currently $displayFocus", estimatedWidthDp = 82)
        )

        val overrides = buildActiveOverrideChips(manualControl)

        val summaryChips = listOf(
            InteractiveUiItemSpec(
                id = "vid_format",
                label = "Format: ${videoConfig.codec.label} · ${videoConfig.resolution.label} · ${videoConfig.fps}fps",
                contentDescription = "Video format settings",
                estimatedWidthDp = 170
            ),
            InteractiveUiItemSpec(
                id = "vid_color",
                label = "Color: ${videoConfig.hdrMode.label}",
                contentDescription = "Video color profile settings",
                estimatedWidthDp = 118
            ),
            InteractiveUiItemSpec(
                id = "vid_stab",
                label = "Stab: ${videoControl.stabilizationMode.label}",
                contentDescription = "Video stabilization settings",
                estimatedWidthDp = 112
            ),
            InteractiveUiItemSpec(
                id = "vid_anam",
                label = "Anamorphic: ${desqueeze.label}",
                contentDescription = "Anamorphic desqueeze settings",
                estimatedWidthDp = 118
            )
        )

        return StudioModeLayoutDescriptor(
            telemetryItems = telemetryItems,
            hasPermanentSixPillManualRow = false,
            activeOverrideChips = overrides,
            showResetAllChip = overrides.isNotEmpty() || manualControl.aeLocked,
            cinemaSummaryChips = summaryChips,
            isPermanent25ChipCinemaGrid = false,
            drawerTabs = StudioBottomDrawerTab.entries,
            hudCollapsed = state.studioHudHidden
        )
    }

    fun buildCinemaHudDescriptor(
        transportState: VideoRecordTransportState,
        storageFreeFraction: Float,
        showStorageCountdownToggle: Boolean,
        hudHidden: Boolean
    ): CinemaModeHudDescriptor {
        val active = transportState == VideoRecordTransportState.RECORDING ||
            transportState == VideoRecordTransportState.PAUSED
        return CinemaModeHudDescriptor(
            isRecordingActive = active,
            showRecTally = active,
            showTimecode = active,
            showVuMeters = active && !hudHidden,
            showStorageCountdown = active && !hudHidden && (storageFreeFraction < 0.20f || showStorageCountdownToggle),
            showPauseAndMarker = active && !hudHidden,
            showCompactVideoState = !active
        )
    }

    fun buildModeFamilyDescriptor(state: ViewfinderUiState): ModeFamilyLayoutDescriptor {
        val familyPillWidths = listOf(88, 88, 88)
        val fits = ViewfinderAccessibilitySpec.rowFitsWithinWidth(
            itemWidthsDp = familyPillWidths,
            spacingDp = 8,
            horizontalPaddingDp = 24,
            viewportWidthDp = 360
        )
        return ModeFamilyLayoutDescriptor(
            families = CaptureModeFamily.entries,
            photoSubModes = PhotoSubMode.entries,
            videoSubModes = VideoSubMode.entries,
            studioSubModes = StudioSubMode.entries,
            activeSubBadge = state.subBadgeFor(state.activeFamily),
            fitsWithoutClippingAt360dp = fits
        )
    }
}

/**
 * Accessibility & bounds verification helpers (WCAG 2.1 contrast >= 4.5:1, 48dp touch targets,
 * non-clipping FlowRow/LazyRow layout math).
 */
object ViewfinderAccessibilitySpec {

    const val MIN_SIMPLE_TAP_TARGET_DP = 48
    const val MIN_CONTRAST_RATIO = 4.5

    fun rowFitsWithinWidth(
        itemWidthsDp: List<Int>,
        spacingDp: Int,
        horizontalPaddingDp: Int,
        viewportWidthDp: Int
    ): Boolean {
        if (itemWidthsDp.isEmpty()) return true
        val total = horizontalPaddingDp + itemWidthsDp.sum() + spacingDp * (itemWidthsDp.size - 1)
        return total <= viewportWidthDp
    }

    /**
     * Simulates FlowRow wrapping and verifies every item fits within viewportWidthDp without clipping.
     */
    fun flowRowHasNoClippedItems(
        itemWidthsDp: List<Int>,
        spacingDp: Int,
        horizontalPaddingDp: Int,
        viewportWidthDp: Int
    ): Boolean {
        val available = viewportWidthDp - horizontalPaddingDp
        return itemWidthsDp.all { it <= available }
    }

    /**
     * Computes WCAG 2.1 contrast ratio between two ARGB colors (0xAARRGGBB).
     */
    fun contrastRatio(foregroundArgb: Long, backgroundArgb: Long): Double {
        val l1 = relativeLuminance(foregroundArgb)
        val l2 = relativeLuminance(backgroundArgb)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(argb: Long): Double {
        val r = linearize(((argb shr 16) and 0xFF) / 255.0)
        val g = linearize(((argb shr 8) and 0xFF) / 255.0)
        val b = linearize((argb and 0xFF) / 255.0)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun linearize(c: Double): Double =
        if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
}
