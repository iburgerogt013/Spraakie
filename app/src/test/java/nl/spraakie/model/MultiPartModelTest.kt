package nl.spraakie.model

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nl.spraakie.SpraakieApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MultiPartModelTest {
    private val app get() = ApplicationProvider.getApplicationContext<SpraakieApp>()
    private val spec = ModelCatalog.speakerModels.single()

    @Test
    fun speakerModelIsInstalledOnlyWithAllItsFiles() {
        val manager = ModelManager(app.filesDir, CoroutineScope(Dispatchers.Unconfined))
        val main = manager.fileFor(spec)
        val part = manager.partFile(spec.parts.single())

        main.writeText("x")
        manager.refresh()
        assertNull("main file alone is not enough", manager.installedFile(spec.id))
        assertFalse(manager.states.value[spec.id] is ModelState.Installed)

        part.writeText("x")
        manager.refresh()
        assertNotNull(manager.installedFile(spec.id))
        assertTrue(manager.states.value[spec.id] is ModelState.Installed)

        manager.delete(spec)
        assertFalse(main.exists())
        assertFalse(part.exists())
        assertEquals(ModelState.NotInstalled, manager.states.value[spec.id])
    }

    @Test
    fun catalogEntryIsConsistent() {
        assertEquals(ModelKind.SPEAKER, spec.kind)
        assertEquals(ModelCatalog.speakerModelId, spec.id)
        assertEquals(spec.sizeBytes + spec.parts.sumOf { it.sizeBytes }, spec.totalBytes)
        for (sha in listOf(spec.sha256!!) + spec.parts.map { it.sha256 }) assertEquals(64, sha.length)
        assertTrue(spec.url!!.startsWith("https://huggingface.co/"))
        assertTrue(spec.parts.all { it.url.startsWith("https://huggingface.co/") })
        assertTrue(File(spec.fileName).name == spec.fileName)
    }
}
