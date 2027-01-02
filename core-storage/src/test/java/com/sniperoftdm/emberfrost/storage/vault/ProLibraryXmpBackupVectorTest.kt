package com.sniperoftdm.emberfrost.storage.vault

import com.sniperoftdm.emberfrost.storage.export.CatalogBackupManager
import com.sniperoftdm.emberfrost.storage.export.StudioProExportOptions
import com.sniperoftdm.emberfrost.storage.xmp.ProcessingProvenanceType
import com.sniperoftdm.emberfrost.storage.xmp.XmpSidecarCodec
import com.sniperoftdm.emberfrost.storage.xmp.XmpSidecarMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class ProLibraryXmpBackupVectorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun xmpSidecarCodec_roundTripsMetadataAndProvenanceCleanly() {
        val meta = XmpSidecarMetadata(
            rating = 5,
            pickFlag = "PICK",
            colorLabel = "Blue",
            title = "Alpine Sunset & Glow",
            caption = "Shot on EmberFrost RAW16",
            hierarchicalKeywords = listOf("Nature > Mountains > Sunset", "Travel > Alps"),
            processingType = ProcessingProvenanceType.AI_ENHANCED,
            aiModelIds = listOf("nafnet-sidd-w32-int8", "depth-anything-v2-small-int8")
        )
        val xml = XmpSidecarCodec.encodeXmpXml(meta, includeProvenance = true)
        val decoded = XmpSidecarCodec.decodeXmpXml(xml)

        assertEquals(5, decoded.rating)
        assertEquals("PICK", decoded.pickFlag)
        assertEquals("Blue", decoded.colorLabel)
        assertEquals("Alpine Sunset & Glow", decoded.title)
        assertEquals(ProcessingProvenanceType.AI_ENHANCED, decoded.processingType)
        assertEquals(2, decoded.aiModelIds.size)
        assertTrue(decoded.hierarchicalKeywords.contains("Nature > Mountains > Sunset"))

        // Provenance opt-out omits EmberFrost:ProcessingType
        val strippedXml = XmpSidecarCodec.encodeXmpXml(meta, includeProvenance = false)
        assertEquals(ProcessingProvenanceType.COMPUTATIONAL, XmpSidecarCodec.decodeXmpXml(strippedXml).processingType)
    }

    @Test
    fun smartAlbums_structuredSearch_andHierarchicalKeywords_matchAccurately() {
        val e1 = VaultMediaEntry(
            id = "p1", source = VaultMediaSource.SCENE_PACKET, displayName = "IMG_001.dng",
            uriOrPath = "/p1.jpg", capturedEpochMs = 1L, widthPx = 4000, heightPx = 3000,
            iso = 1600, hasRawDng = true
        )
        val e2 = VaultMediaEntry(
            id = "p2", source = VaultMediaSource.SYSTEM_GALLERY, displayName = "IMG_002.jpg",
            uriOrPath = "/p2.jpg", capturedEpochMs = 2L, widthPx = 4000, heightPx = 3000,
            iso = 100, hasRawDng = false
        )
        val catalog = ProLibraryCatalogDatabase(
            metadataByMediaId = mapOf(
                "p1" to PhotoLibraryMetadata(
                    mediaId = "p1", rating = 5, flag = CullFlag.PICK,
                    colorLabel = PhotoColorLabel.BLUE,
                    hierarchicalKeywords = setOf("Nature > Mountains > Sunset")
                ),
                "p2" to PhotoLibraryMetadata(mediaId = "p2", rating = 2, flag = CullFlag.REJECT)
            )
        )

        val res = StructuredLibrarySearchEngine.filterEntries(
            entries = listOf(e1, e2),
            catalog = catalog,
            rawQuery = "rating:>3 flag:pick iso:>800 format:raw color:blue keyword:mountains"
        )
        assertEquals(listOf("p1"), res.map { it.id })
    }

    @Test
    fun vectorStore_searches10kEmbeddingsFastAndPersistsCleanly() {
        val file = tempFolder.newFile("vectors.bin")
        val dim = 64
        val store = VaultEmbeddingStore(file, embeddingDim = dim)
        val items = (0 until 10_000).map { i ->
            val v = FloatArray(dim)
            v[i % dim] = 1f
            if (i == 7777) {
                v.fill(0f)
                v[3] = 0.98f
                v[9] = 0.19f
            }
            "img_$i" to v
        }
        store.bulkLoadNormalized(items)
        val query = FloatArray(dim).also { it[3] = 0.98f; it[9] = 0.19f }

        val t0 = System.nanoTime()
        val hits = store.searchTopK(query, topK = 5)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L

        assertEquals("img_7777", hits.first().mediaId)
        assertTrue("Expected < 250ms JVM fallback, got ${elapsedMs}ms", elapsedMs < 250L)

        // Small persistence round-trip
        val persistStore = VaultEmbeddingStore(tempFolder.newFile("small.bin"), embeddingDim = 8)
        persistStore.upsertEmbedding("a", FloatArray(8) { if (it == 0) 1f else 0f })
        persistStore.upsertEmbedding("b", FloatArray(8) { if (it == 1) 1f else 0f })
        persistStore.saveToDisk()
        val reloaded = VaultEmbeddingStore(File(persistStore.let { file.parentFile }, "small.bin"), embeddingDim = 8)
        assertEquals(2, reloaded.size)
    }

    @Test
    fun catalogBackupArchive_exportsAndRestoresAllRecipesAndXmp() {
        val srcDir = tempFolder.newFolder("src_data")
        File(srcDir, "catalog.json").writeText("{\"albums\":[\"Alps\"]}")
        File(srcDir, "scenes/s1").mkdirs()
        File(srcDir, "scenes/s1/recipe.json").writeText("{\"exposureEv\":0.5}")
        File(srcDir, "scenes/s1/photo.xmp").writeText("<xmp/>")

        val buf = ByteArrayOutputStream()
        val exported = CatalogBackupManager.exportCatalogArchive(srcDir, buf)
        assertEquals(3, exported.filesArchived)

        val dstDir = tempFolder.newFolder("restored_data")
        val restored = CatalogBackupManager.importCatalogArchive(ByteArrayInputStream(buf.toByteArray()), dstDir)
        assertEquals(3, restored.filesArchived)
        assertTrue(File(dstDir, "scenes/s1/recipe.json").exists())
        assertTrue(File(dstDir, "scenes/s1/photo.xmp").exists())

        val opts = StudioProExportOptions(maxLongEdgePx = 2048)
        assertEquals(2048 to 1536, opts.computeOutputDimensions(4000, 3000))
    }
}
