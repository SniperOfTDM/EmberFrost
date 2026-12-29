package com.sniperoftdm.emberfrost.storage.packet

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AtomicFileWriterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writeBytesAtomic_replacesExistingFileAndLeavesNoTempArtifacts() {
        val dir = tempFolder.newFolder("atomic")
        val target = File(dir, "manifest.json")

        AtomicFileWriter.writeUtf8Atomic(target, """{"v":1}""")
        assertEquals("""{"v":1}""", target.readText(Charsets.UTF_8))

        val payload = ByteArray(1024) { (it and 0xFF).toByte() }
        AtomicFileWriter.writeBytesAtomic(target, payload)
        assertArrayEquals(payload, target.readBytes())

        val leftoverTmp = dir.listFiles()?.filter { it.name.endsWith(AtomicFileWriter.TEMP_SUFFIX) }.orEmpty()
        assertTrue("No .tmp files should remain", leftoverTmp.isEmpty())
    }

    @Test
    fun staleTempCleaner_removesOrphanTmpFilesAndDirectoriesOnly() {
        val root = tempFolder.newFolder("cleaner")
        val keep = File(root, "manifest.json").apply { writeText("ok") }
        val staleFile = File(root, "manifest.json.123.tmp").apply { writeText("partial") }
        val staleDir = File(root, "scene_abc.456.tmp").apply {
            mkdirs()
            File(this, "partial.bin").writeText("half")
        }

        val removed = StaleTempCleaner.cleanDirectory(root, maxAgeMillis = 0L)
        assertEquals(2, removed)
        assertTrue(keep.exists())
        assertFalse(staleFile.exists())
        assertFalse(staleDir.exists())
    }
}
