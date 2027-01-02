package com.sniperoftdm.emberfrost.storage.xmp

import kotlinx.serialization.Serializable

@Serializable
enum class ProcessingProvenanceType {
    COMPUTATIONAL,
    AI_ENHANCED,
    AI_INPAINTED
}

/**
 * Standard IPTC/XMP metadata + EmberFrost provenance sidecar model.
 *
 * Honest scope: Reads/writes standard XMP metadata (rating, pick flag, color label,
 * hierarchical keywords, title, caption, provenance) and darktable-compatible metadata fields.
 * Adobe Lightroom proprietary crs: develop sliders are NOT cleanly round-tripped; only
 * best-effort read-only import of basic Exposure2012 / Temperature is supported.
 */
@Serializable
data class XmpSidecarMetadata(
    val rating: Int = 0, // 0..5
    val pickFlag: String = "UNFLAGGED", // PICK | REJECT | UNFLAGGED
    val colorLabel: String = "",
    val title: String = "",
    val caption: String = "",
    val hierarchicalKeywords: List<String> = emptyList(),
    val processingType: ProcessingProvenanceType = ProcessingProvenanceType.COMPUTATIONAL,
    val aiModelIds: List<String> = emptyList(),
    val importedCrsExposureEv: Float? = null,
    val importedCrsTemperatureK: Int? = null
)

object XmpSidecarCodec {

    fun encodeXmpXml(meta: XmpSidecarMetadata, includeProvenance: Boolean = true): String {
        val safeRating = meta.rating.coerceIn(0, 5)
        val flatKeywords = meta.hierarchicalKeywords
            .flatMap { it.split('>').map(String::trim) }
            .filter { it.isNotBlank() }
            .distinct()

        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="EmberFrost Studio">""")
            appendLine(""" <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">""")
            appendLine("""  <rdf:Description rdf:about="" """)
            appendLine("""    xmlns:xmp="http://ns.adobe.com/xap/1.0/" """)
            appendLine("""    xmlns:dc="http://purl.org/dc/elements/1.1/" """)
            appendLine("""    xmlns:lr="http://ns.adobe.com/lightroom/1.0/" """)
            appendLine("""    xmlns:darktable="http://darktable.sf.net/" """)
            appendLine("""    xmlns:EmberFrost="https://github.com/SniperOfTDM/EmberFrost/ns/1.0/" """)
            appendLine("""    xmp:Rating="$safeRating" """)
            if (meta.colorLabel.isNotBlank()) {
                appendLine("""    xmp:Label="${escapeXml(meta.colorLabel)}" """)
            }
            appendLine("""    EmberFrost:PickFlag="${escapeXml(meta.pickFlag)}" """)
            if (includeProvenance) {
                appendLine("""    EmberFrost:ProcessingType="${meta.processingType.name}" """)
                if (meta.aiModelIds.isNotEmpty()) {
                    appendLine("""    EmberFrost:ModelIds="${escapeXml(meta.aiModelIds.joinToString(","))}" """)
                }
            }
            appendLine("""    darktable:xmp_version="5">""")

            if (meta.title.isNotBlank()) {
                appendLine("""   <dc:title><rdf:Alt><rdf:li xml:lang="x-default">${escapeXml(meta.title)}</rdf:li></rdf:Alt></dc:title>""")
            }
            if (meta.caption.isNotBlank()) {
                appendLine("""   <dc:description><rdf:Alt><rdf:li xml:lang="x-default">${escapeXml(meta.caption)}</rdf:li></rdf:Alt></dc:description>""")
            }
            if (flatKeywords.isNotEmpty()) {
                appendLine("""   <dc:subject><rdf:Bag>""")
                for (kw in flatKeywords) {
                    appendLine("""    <rdf:li>${escapeXml(kw)}</rdf:li>""")
                }
                appendLine("""   </rdf:Bag></dc:subject>""")
            }
            if (meta.hierarchicalKeywords.isNotEmpty()) {
                appendLine("""   <lr:hierarchicalSubject><rdf:Bag>""")
                for (hkw in meta.hierarchicalKeywords) {
                    val pipeForm = hkw.split('>').joinToString("|") { it.trim() }
                    appendLine("""    <rdf:li>${escapeXml(pipeForm)}</rdf:li>""")
                }
                appendLine("""   </rdf:Bag></lr:hierarchicalSubject>""")
            }

            appendLine("""  </rdf:Description>""")
            appendLine(""" </rdf:RDF>""")
            appendLine("""</x:xmpmeta>""")
        }
    }

    fun decodeXmpXml(xml: String): XmpSidecarMetadata {
        val rating = extractAttr(xml, "xmp:Rating")?.toIntOrNull()?.coerceIn(0, 5) ?: 0
        val label = extractAttr(xml, "xmp:Label").orEmpty()
        val pickFlag = extractAttr(xml, "EmberFrost:PickFlag") ?: "UNFLAGGED"
        val procType = extractAttr(xml, "EmberFrost:ProcessingType")
            ?.let { runCatching { ProcessingProvenanceType.valueOf(it) }.getOrNull() }
            ?: ProcessingProvenanceType.COMPUTATIONAL
        val modelIds = extractAttr(xml, "EmberFrost:ModelIds")
            ?.split(",")
            ?.map(String::trim)
            ?.filter(String::isNotBlank)
            ?: emptyList()

        val title = extractTagContent(xml, "dc:title")
        val caption = extractTagContent(xml, "dc:description")

        val hierRaw = extractBagItems(xml, "lr:hierarchicalSubject")
        val hierarchical = if (hierRaw.isNotEmpty()) {
            hierRaw.map { it.split('|').joinToString(" > ") { part -> part.trim() } }
        } else {
            extractBagItems(xml, "dc:subject")
        }

        // Best-effort read-only import of basic crs: fields (never claimed as clean round-trip)
        val crsEv = extractAttr(xml, "crs:Exposure2012")?.toFloatOrNull()?.coerceIn(-4f, 4f)
        val crsTemp = extractAttr(xml, "crs:Temperature")?.toIntOrNull()?.coerceIn(2000, 11000)

        return XmpSidecarMetadata(
            rating = rating,
            pickFlag = pickFlag,
            colorLabel = label,
            title = title,
            caption = caption,
            hierarchicalKeywords = hierarchical,
            processingType = procType,
            aiModelIds = modelIds,
            importedCrsExposureEv = crsEv,
            importedCrsTemperatureK = crsTemp
        )
    }

    private fun extractAttr(xml: String, attrName: String): String? {
        val regex = Regex("""$attrName\s*=\s*"([^"]*)"""")
        return regex.find(xml)?.groupValues?.getOrNull(1)?.let(::unescapeXml)
    }

    private fun extractTagContent(xml: String, parentTag: String): String {
        val block = Regex("""<$parentTag>([\s\S]*?)</$parentTag>""").find(xml)?.groupValues?.getOrNull(1) ?: return ""
        val li = Regex("""<rdf:li[^>]*>([\s\S]*?)</rdf:li>""").find(block)?.groupValues?.getOrNull(1) ?: return ""
        return unescapeXml(li.trim())
    }

    private fun extractBagItems(xml: String, parentTag: String): List<String> {
        val block = Regex("""<$parentTag>([\s\S]*?)</$parentTag>""").find(xml)?.groupValues?.getOrNull(1) ?: return emptyList()
        return Regex("""<rdf:li[^>]*>([\s\S]*?)</rdf:li>""")
            .findAll(block)
            .map { unescapeXml(it.groupValues[1].trim()) }
            .filter { it.isNotBlank() }
            .toList()
    }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun unescapeXml(s: String): String = s
        .replace("&apos;", "'")
        .replace("&quot;", "\"")
        .replace("&gt;", ">")
        .replace("&lt;", "<")
        .replace("&amp;", "&")
}
