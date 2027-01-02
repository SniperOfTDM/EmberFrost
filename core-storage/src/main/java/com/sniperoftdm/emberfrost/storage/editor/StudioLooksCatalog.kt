package com.sniperoftdm.emberfrost.storage.editor

import kotlinx.serialization.Serializable

@Serializable
enum class LookFamily(val displayName: String) {
    SLIDE_CHROME("Slide Chrome"),
    CLASSIC_NEGATIVE("Classic Negative"),
    CINEMA_STOCK("Cinema Stock"),
    MONOCHROME_PRINT("Monochrome Print"),
    PORTRAIT_STUDIO("Portrait Studio"),
    LANDSCAPE_VIVID("Landscape Vivid"),
    NIGHT_NEON("Night & Urban"),
    CREATIVE_VINTAGE("Creative & Vintage")
}

@Serializable
data class StudioLookPreset(
    val id: String,
    val name: String,
    val family: LookFamily,
    val exposureEv: Float = 0f,
    val contrast: Float = 1.0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val whites: Float = 0f,
    val blacks: Float = 0f,
    val tempShiftK: Int = 0,
    val tintShift: Float = 0f,
    val vibrance: Float = 0f,
    val saturation: Float = 0f,
    val clarity: Float = 0f,
    val dehaze: Float = 0f,
    val shadowWarmthA: Float = 0f,
    val shadowWarmthB: Float = 0f,
    val highlightWarmthA: Float = 0f,
    val highlightWarmthB: Float = 0f,
    val grainAmount: Float = 0f,
    val vignetteAmount: Float = 0f,
    val halation: Float = 0f,
    val monochrome: Boolean = false
)

/**
 * 88 original brand-free film & camera color-science looks across 8 families (11 per family),
 * supporting 0% - 200% continuous intensity scaling.
 */
object StudioLooksCatalog {

    val ALL_LOOKS: List<StudioLookPreset> = buildList {
        // 1. Slide Chrome (11)
        val slideNames = listOf(
            "Alpen Chrome 50", "Velvet Chrome 100", "Provia Neutral", "Amber Slide 200",
            "Cobalt Transp 64", "Glacier Chrome", "Desert Chrome", "Botanical Slide",
            "Crisp Daylight 100", "Deep Sky Chrome", "Warm Sunset Slide"
        )
        slideNames.forEachIndexed { i, name ->
            add(
                StudioLookPreset(
                    id = "slide_${i + 1}",
                    name = name,
                    family = LookFamily.SLIDE_CHROME,
                    contrast = 1.06f + (i % 4) * 0.03f,
                    highlights = -0.10f - (i % 3) * 0.05f,
                    blacks = -0.05f - (i % 3) * 0.04f,
                    tempShiftK = -200 + (i % 5) * 140,
                    vibrance = 0.16f + (i % 4) * 0.06f,
                    saturation = 0.06f + (i % 3) * 0.03f,
                    clarity = 0.08f + (i % 3) * 0.04f,
                    highlightWarmthB = 0.015f * ((i % 3) - 1)
                )
            )
        }

        // 2. Classic Negative (11)
        val negNames = listOf(
            "Gold Negative 200", "Portra Soft 160", "Portra Warm 400", "Summer Negative 400",
            "Superia Green 400", "Pastel Print 160", "Matte Negative 800", "Coastal Negative",
            "Autumn Amber 200", "Clean Color 100", "Muted Editorial 400"
        )
        negNames.forEachIndexed { i, name ->
            add(
                StudioLookPreset(
                    id = "neg_${i + 1}",
                    name = name,
                    family = LookFamily.CLASSIC_NEGATIVE,
                    contrast = 0.96f + (i % 4) * 0.03f,
                    highlights = -0.18f,
                    shadows = 0.14f + (i % 3) * 0.05f,
                    blacks = 0.04f * (i % 2),
                    tempShiftK = 150 + (i % 4) * 150,
                    tintShift = if (i % 3 == 0) 0.04f else -0.03f,
                    vibrance = 0.08f,
                    saturation = -0.04f + (i % 3) * 0.04f,
                    shadowWarmthB = 0.02f - (i % 3) * 0.015f,
                    grainAmount = 0.18f + (i % 3) * 0.06f
                )
            )
        }

        // 3. Cinema Stock (11)
        val cineNames = listOf(
            "Tungsten 800T", "Daylight 250D", "Vision 500T", "Teal & Ember",
            "Anamorphic Amber", "Nordic Cold Cut", "Blockbuster Contrast", "Bleach Bypass",
            "Indie Halation", "Golden Reel 50D", "Neo-Noir Cyan"
        )
        cineNames.forEachIndexed { i, name ->
            add(
                StudioLookPreset(
                    id = "cine_${i + 1}",
                    name = name,
                    family = LookFamily.CINEMA_STOCK,
                    contrast = 1.08f + (i % 4) * 0.04f,
                    highlights = -0.22f,
                    shadows = 0.08f,
                    tempShiftK = if (i % 2 == 0) -450 else 350,
                    vibrance = 0.10f,
                    saturation = -0.08f + (i % 3) * 0.05f,
                    shadowWarmthB = -0.035f,
                    highlightWarmthA = 0.02f,
                    highlightWarmthB = 0.03f,
                    halation = 0.25f + (i % 3) * 0.12f,
                    grainAmount = 0.22f,
                    vignetteAmount = -0.18f
                )
            )
        }

        // 4. Monochrome Print (11)
        val bwNames = listOf(
            "Silver Gelatin 400", "Tri-Grain Push 1600", "Selenium Split", "Acros Deep Shadow",
            "High-Key Editorial", "Street Punch B&W", "Platinum Matte", "Infrared Sky B&W",
            "Carbon Print", "Soft Portrait Mono", "Noir Contrast B&W"
        )
        bwNames.forEachIndexed { i, name ->
            add(
                StudioLookPreset(
                    id = "bw_${i + 1}",
                    name = name,
                    family = LookFamily.MONOCHROME_PRINT,
                    contrast = 1.08f + (i % 5) * 0.06f,
                    highlights = -0.10f + (i % 3) * 0.08f,
                    shadows = -0.06f + (i % 4) * 0.07f,
                    clarity = 0.15f + (i % 3) * 0.08f,
                    grainAmount = 0.20f + (i % 4) * 0.10f,
                    vignetteAmount = -0.15f - (i % 3) * 0.08f,
                    monochrome = true
                )
            )
        }

        // 5. Portrait Studio (11)
        val portNames = listOf(
            "Natural Skin Glow", "Warm Window Light", "Editorial Matte", "Creamy Studio",
            "Golden Backlight", "High Fashion Clean", "Soft Porcelain", "Bronze Sun",
            "Candid Documentary", "True-Tone Studio", "Dreamy Silk"
        )
        portNames.forEachIndexed { i, name ->
            add(
                StudioLookPreset(
                    id = "port_${i + 1}",
                    name = name,
                    family = LookFamily.PORTRAIT_STUDIO,
                    exposureEv = 0.10f,
                    contrast = 0.97f + (i % 3) * 0.03f,
                    highlights = -0.15f,
                    shadows = 0.18f,
                    tempShiftK = 180 + (i % 4) * 90,
                    vibrance = 0.06f,
                    saturation = -0.04f,
                    clarity = -0.06f + (i % 3) * 0.04f,
                    highlightWarmthB = 0.02f
                )
            )
        }

        // 6. Landscape Vivid (11)
        val landNames = listOf(
            "Crisp Vista", "Golden Hour Peak", "Blue Hour Serenity", "Lush Emerald Forest",
            "Deep Alpine Sky", "Red Rock Canyon", "Mist & Mountain", "Coastal Clarity",
            "Storm Drama", "Meadow Daylight", "Polar Dawn"
        )
        landNames.forEachIndexed { i, name ->
            add(
                StudioLookPreset(
                    id = "land_${i + 1}",
                    name = name,
                    family = LookFamily.LANDSCAPE_VIVID,
                    contrast = 1.07f + (i % 3) * 0.04f,
                    highlights = -0.28f,
                    shadows = 0.22f,
                    tempShiftK = -250 + (i % 5) * 180,
                    vibrance = 0.22f + (i % 3) * 0.06f,
                    clarity = 0.18f + (i % 3) * 0.06f,
                    dehaze = 0.18f + (i % 4) * 0.08f
                )
            )
        }

        // 7. Night & Urban (11)
        val nightNames = listOf(
            "Cyber Frost Night", "Tokyo Rain Glow", "Sodium Street Warm", "Midnight Cobalt",
            "Subway Chrome", "Astro Deep Space", "Neon Magenta", "Rainy Asphalt",
            "Late Diner Amber", "City Skyline Crisp", "Low-Light Clean"
        )
        nightNames.forEachIndexed { i, name ->
            add(
                StudioLookPreset(
                    id = "night_${i + 1}",
                    name = name,
                    family = LookFamily.NIGHT_NEON,
                    contrast = 1.12f,
                    highlights = -0.30f,
                    shadows = 0.16f,
                    tempShiftK = -500 + (i % 4) * 260,
                    vibrance = 0.18f,
                    clarity = 0.16f,
                    dehaze = 0.15f,
                    shadowWarmthB = -0.04f,
                    highlightWarmthA = 0.025f,
                    halation = 0.30f
                )
            )
        }

        // 8. Creative & Vintage (11)
        val vintNames = listOf(
            "Instant Frame 70s", "Faded Matte Print", "Sun-Bleached 80s", "Warm Sepia Echo",
            "Cross-Process Emerald", "Retro Cafe", "Lomo Vignette", "Dusty Attic",
            "Polar Pastel", "Amber Leak", "Analog Sunset"
        )
        vintNames.forEachIndexed { i, name ->
            add(
                StudioLookPreset(
                    id = "vint_${i + 1}",
                    name = name,
                    family = LookFamily.CREATIVE_VINTAGE,
                    contrast = 0.94f + (i % 4) * 0.04f,
                    highlights = -0.14f,
                    shadows = 0.18f,
                    blacks = 0.10f,
                    tempShiftK = 280 + (i % 4) * 140,
                    saturation = -0.14f + (i % 3) * 0.08f,
                    shadowWarmthB = 0.035f,
                    grainAmount = 0.32f,
                    vignetteAmount = -0.26f
                )
            )
        }
    }

    fun findById(id: String?): StudioLookPreset? = ALL_LOOKS.firstOrNull { it.id == id }
}
