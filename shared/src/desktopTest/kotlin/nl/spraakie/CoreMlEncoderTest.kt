package nl.spraakie

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nl.spraakie.engine.CoreMlEncoder
import nl.spraakie.model.ModelCatalog
import nl.spraakie.model.ModelManager
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreMlEncoderTest {
    private val dir = Files.createTempDirectory("coreml").toFile()

    @Test
    fun encoderIsNamedAsWhisperLooksForIt() {
        assertEquals("ggml-small-encoder.mlmodelc", CoreMlEncoder.dirFor(File(dir, "ggml-small-q5_1.bin")).name)
        assertEquals("ggml-large-v3-turbo-encoder.mlmodelc", CoreMlEncoder.dirFor(File(dir, "ggml-large-v3-turbo-q5_0.bin")).name)
        assertEquals("ggml-base.en-encoder.mlmodelc", CoreMlEncoder.dirFor(File(dir, "ggml-base.en.bin")).name)
        // Every catalog encoder unpacks to the folder whisper looks for next to its model.
        ModelCatalog.speechModels.forEach { spec ->
            val part = spec.coreMlEncoder!!
            assertEquals(part.fileName.removeSuffix(".zip"), CoreMlEncoder.dirFor(File(dir, spec.fileName)).name)
            assertTrue(part.url.startsWith("https://huggingface.co/") && part.sha256.length == 64)
        }
    }

    @Test
    fun switchingOffHidesTheEncoderFromWhisper() {
        val model = File(dir, "ggml-tiny-q5_1.bin").apply { writeText("model") }
        assertFalse(CoreMlEncoder.isInstalled(model))
        CoreMlEncoder.dirFor(model).mkdirs()
        CoreMlEncoder.setActive(model, false)
        assertFalse(CoreMlEncoder.dirFor(model).exists())
        assertTrue(CoreMlEncoder.isInstalled(model))
        CoreMlEncoder.setActive(model, true)
        assertTrue(CoreMlEncoder.dirFor(model).isDirectory)
        CoreMlEncoder.delete(model)
        assertFalse(CoreMlEncoder.isInstalled(model))
    }

    @Test
    fun unpacksTheEncoderFolderAndRefusesOtherPaths() {
        val manager = ModelManager(dir, CoroutineScope(Dispatchers.Unconfined))
        val target = File(dir, "ggml-tiny-encoder.mlmodelc")

        val good = zip("good.zip", "ggml-tiny-encoder.mlmodelc/model.mil", "ggml-tiny-encoder.mlmodelc/weights/weight.bin")
        manager.unpackFolder(good, target)
        assertEquals("ggml-tiny-encoder.mlmodelc/weights/weight.bin", File(target, "weights/weight.bin").readText())

        val evil = zip("evil.zip", "ggml-tiny-encoder.mlmodelc/model.mil", "ggml-tiny-encoder.mlmodelc/../../escaped")
        assertThrows(IOException::class.java) { manager.unpackFolder(evil, File(dir, "other/ggml-tiny-encoder.mlmodelc").apply { parentFile.mkdirs() }) }
        assertFalse(File(dir, "escaped").exists())

        val wrong = zip("wrong.zip", "something-else/model.mil")
        assertThrows(IOException::class.java) { manager.unpackFolder(wrong, File(dir, "x/ggml-tiny-encoder.mlmodelc").apply { parentFile.mkdirs() }) }
    }

    private fun zip(name: String, vararg entries: String): File {
        val file = File(dir, name)
        ZipOutputStream(FileOutputStream(file)).use { out ->
            for (e in entries) {
                out.putNextEntry(ZipEntry(e))
                out.write(e.toByteArray())
                out.closeEntry()
            }
        }
        return file
    }
}
