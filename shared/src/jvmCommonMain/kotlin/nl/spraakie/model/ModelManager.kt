package nl.spraakie.model

import kotlinx.coroutines.CoroutineScope
import nl.spraakie.platform.PickedFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.spraakie.engine.CoreMlEncoder
import nl.spraakie.engine.OpenVinoEncoder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

sealed interface ModelState {
    data object NotInstalled : ModelState
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : ModelState {
        val fraction: Float get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }
    data object Verifying : ModelState
    data class Installed(val file: File) : ModelState
    data class Failed(val message: String) : ModelState
}

/**
 * Keeps track of model files in app-private storage. The only network traffic in the whole app
 * happens here, and only when the user explicitly taps "Download".
 *
 * @param npuEncoder which NPU version of the speech models this device can use (Core ML on a Mac,
 *   OpenVINO on Windows and Linux); its downloads are managed by [downloadEncoder] and friends.
 */
class ModelManager(
    dataDir: File,
    private val scope: CoroutineScope,
    val npuEncoder: NpuEncoderKind = NpuEncoderKind.CORE_ML,
) {
    private val root = File(dataDir, "models").apply { mkdirs() }
    private val importDirs = ModelKind.entries.associateWith { kind ->
        File(root, "imported/${kind.name.lowercase()}").apply { mkdirs() }
    }

    private val _states = MutableStateFlow<Map<String, ModelState>>(emptyMap())
    val states: StateFlow<Map<String, ModelState>> = _states.asStateFlow()

    private val _imported = MutableStateFlow<List<ModelSpec>>(emptyList())
    val imported: StateFlow<List<ModelSpec>> = _imported.asStateFlow()

    private val jobs = mutableMapOf<String, Job>()

    init {
        refresh()
    }

    fun refresh() {
        _imported.value = ModelKind.entries.flatMap { kind ->
            importDirs.getValue(kind).listFiles().orEmpty()
                .filter { it.isFile && !it.name.endsWith(".part") }
                .sortedBy { it.name.lowercase() }
                .map { importedSpec(kind, it) }
        }
        _states.update { current ->
            fun state(key: String, installed: File?): ModelState {
                val existing = current[key]
                return when {
                    existing is ModelState.Downloading || existing is ModelState.Verifying -> existing
                    installed != null -> ModelState.Installed(installed)
                    existing is ModelState.Failed -> existing
                    else -> ModelState.NotInstalled
                }
            }
            val all = ModelCatalog.all + _imported.value
            all.associate { spec -> spec.id to state(spec.id, fileFor(spec).takeIf { allFilesPresent(spec) }) } +
                all.filter { it.npuEncoder(npuEncoder) != null }.associate { spec ->
                    encoderKey(spec) to state(encoderKey(spec), installedEncoder(spec))
                }
        }
    }

    fun spec(id: String?): ModelSpec? = id?.let { wanted ->
        ModelCatalog.all.firstOrNull { it.id == wanted } ?: _imported.value.firstOrNull { it.id == wanted }
    }

    fun allModels(kind: ModelKind): List<ModelSpec> = ModelCatalog.byKind(kind) + _imported.value.filter { it.kind == kind }

    fun installedFile(id: String?): File? {
        val spec = spec(id) ?: return null
        return fileFor(spec).takeIf { allFilesPresent(spec) }
    }

    /** Location of an extra file of a multi-file model (see [ModelSpec.parts]). */
    fun partFile(part: ModelPart): File = File(root, part.fileName)

    private fun allFilesPresent(spec: ModelSpec): Boolean =
        fileFor(spec).exists() && spec.parts.all { partFile(it).exists() }

    fun isInstalled(id: String?): Boolean = installedFile(id) != null

    fun installed(kind: ModelKind): List<ModelSpec> = allModels(kind).filter { isInstalled(it.id) }

    fun fileFor(spec: ModelSpec): File =
        if (spec.imported) File(importDirs.getValue(spec.kind), spec.fileName) else File(root, spec.fileName)

    fun download(spec: ModelSpec) {
        val url = spec.url ?: return
        if (jobs[spec.id]?.isActive == true) return
        jobs[spec.id] = scope.launch {
            setState(spec.id, ModelState.Downloading(0, spec.totalBytes))
            try {
                // Extra parts first: the model only counts as installed once its main file exists too.
                var done = 0L
                for (part in spec.parts) {
                    if (!partFile(part).exists()) {
                        downloadFile(spec.id, partFile(part), part.url, part.sizeBytes, part.sha256, done, spec.totalBytes)
                    }
                    done += part.sizeBytes
                }
                downloadFile(spec.id, fileFor(spec), url, spec.sizeBytes, spec.sha256, done, spec.totalBytes)
                setState(spec.id, ModelState.Installed(fileFor(spec)))
            } catch (e: kotlinx.coroutines.CancellationException) {
                setState(spec.id, ModelState.NotInstalled)
                throw e
            } catch (e: Exception) {
                setState(spec.id, ModelState.Failed(e.message ?: "Download mislukt"))
            }
        }
    }

    /** Key in [states] of a model's optional NPU encoder (Core ML on a Mac, OpenVINO elsewhere). */
    fun encoderKey(spec: ModelSpec): String = spec.id + "#npu"

    /** The NPU encoder of a speech model for this device, as downloaded. */
    fun encoderPart(spec: ModelSpec): ModelPart? = spec.npuEncoder(npuEncoder)

    private fun installedEncoder(spec: ModelSpec): File? {
        val model = fileFor(spec)
        return when (npuEncoder) {
            NpuEncoderKind.CORE_ML -> CoreMlEncoder.dirFor(model).takeIf { CoreMlEncoder.isInstalled(model) }
            NpuEncoderKind.OPEN_VINO -> OpenVinoEncoder.fileFor(model).takeIf { it.isFile }
        }
    }

    /**
     * Downloads the NPU encoder of a speech model, checks it and puts it next to the model, where
     * whisper.cpp finds it: Core ML encoders come zipped and are unpacked, OpenVINO's are one file.
     */
    fun downloadEncoder(spec: ModelSpec) {
        val part = encoderPart(spec) ?: return
        val key = encoderKey(spec)
        if (jobs[key]?.isActive == true) return
        jobs[key] = scope.launch {
            setState(key, ModelState.Downloading(0, part.sizeBytes))
            try {
                val target = when (npuEncoder) {
                    NpuEncoderKind.CORE_ML -> {
                        val zip = partFile(part)
                        downloadFile(key, zip, part.url, part.sizeBytes, part.sha256, 0, part.sizeBytes)
                        setState(key, ModelState.Verifying)
                        val target = CoreMlEncoder.dirFor(fileFor(spec))
                        withContext(Dispatchers.IO) { unpackFolder(zip, target) }
                        zip.delete()
                        target
                    }
                    NpuEncoderKind.OPEN_VINO -> {
                        val target = OpenVinoEncoder.fileFor(fileFor(spec))
                        downloadFile(key, target, part.url, part.sizeBytes, part.sha256, 0, part.sizeBytes)
                        target
                    }
                }
                setState(key, ModelState.Installed(target))
            } catch (e: kotlinx.coroutines.CancellationException) {
                setState(key, ModelState.NotInstalled)
                throw e
            } catch (e: Exception) {
                setState(key, ModelState.Failed(e.message ?: "Download mislukt"))
            }
        }
    }

    fun cancelEncoderDownload(spec: ModelSpec) {
        jobs.remove(encoderKey(spec))?.cancel()
        setState(encoderKey(spec), ModelState.NotInstalled)
    }

    fun deleteEncoder(spec: ModelSpec) {
        jobs.remove(encoderKey(spec))?.cancel()
        val model = fileFor(spec)
        CoreMlEncoder.delete(model)
        OpenVinoEncoder.delete(model)
        spec.coreMlEncoder?.let { File(root, it.fileName + ".part").delete() }
        File(OpenVinoEncoder.fileFor(model).path + ".part").delete()
        setState(encoderKey(spec), ModelState.NotInstalled)
    }

    /**
     * Unpacks a zip that holds one folder named like [target] (e.g. ggml-small-encoder.mlmodelc/…)
     * into [target]. Entries outside that folder are refused.
     */
    internal fun unpackFolder(zip: File, target: File) {
        val temp = File(target.parentFile, target.name + ".tmp").apply { deleteRecursively(); mkdirs() }
        val tempRoot = temp.canonicalPath + File.separator
        try {
            ZipInputStream(FileInputStream(zip).buffered()).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    val name = entry.name.replace('\\', '/')
                    if (name.startsWith("__MACOSX/")) continue
                    if (name != target.name + "/" && !name.startsWith(target.name + "/")) {
                        throw IOException("Onverwacht bestand in de download: $name")
                    }
                    val out = File(temp, name)
                    if (!out.canonicalPath.startsWith(tempRoot)) throw IOException("Ongeldig pad in de download: $name")
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile.mkdirs()
                        FileOutputStream(out).use { input.copyTo(it, 1 shl 16) }
                    }
                }
            }
            val unpacked = File(temp, target.name)
            if (!unpacked.isDirectory) throw IOException("De download bevat geen ${target.name}.")
            target.deleteRecursively()
            File(target.path + ".off").deleteRecursively()
            if (!unpacked.renameTo(target)) throw IOException("Opslaan van de Neural Engine-versie is mislukt.")
        } finally {
            temp.deleteRecursively()
        }
    }

    fun cancelDownload(spec: ModelSpec) {
        jobs.remove(spec.id)?.cancel()
        setState(spec.id, ModelState.NotInstalled)
    }

    fun delete(spec: ModelSpec) {
        jobs.remove(spec.id)?.cancel()
        fileFor(spec).delete()
        File(root, spec.fileName + ".part").delete()
        for (part in spec.parts) {
            partFile(part).delete()
            File(root, part.fileName + ".part").delete()
        }
        if (spec.coreMlEncoder != null || spec.openVinoEncoder != null) deleteEncoder(spec)
        refresh()
        setState(spec.id, ModelState.NotInstalled)
    }

    /** Copies a model file the user picked (e.g. a .gguf or ggml .bin) into app storage. */
    suspend fun import(kind: ModelKind, source: PickedFile): ModelSpec = withContext(Dispatchers.IO) {
        val name = source.name ?: "model-${System.currentTimeMillis()}"
        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val expected = if (kind == ModelKind.LANGUAGE) ".gguf" else ".bin"
        require(safeName.endsWith(expected, ignoreCase = true)) {
            if (kind == ModelKind.LANGUAGE) "Kies een .gguf-bestand (llama.cpp-formaat)."
            else "Kies een whisper.cpp-model (.bin, ggml-formaat)."
        }
        val target = File(importDirs.getValue(kind), safeName)
        val part = File(target.path + ".part")
        source.open().use { input ->
            FileOutputStream(part).use { out -> input.copyTo(out, 1 shl 20) }
        }
        if (!part.renameTo(target)) throw IOException("Opslaan van het model is mislukt.")
        refresh()
        importedSpec(kind, target)
    }

    private fun importedSpec(kind: ModelKind, file: File) = ModelSpec(
        id = "imported-${kind.name.lowercase()}-${file.name}",
        kind = kind,
        name = file.nameWithoutExtension,
        description = "Zelf geïmporteerd model",
        fileName = file.name,
        sizeBytes = file.length(),
        imported = true,
    )

    private fun setState(id: String, state: ModelState) {
        _states.update { it + (id to state) }
    }

    /**
     * Downloads one file with resume support and SHA-256 verification. [progressBase] and
     * [progressTotal] place this file's progress within the whole model (for multi-file models).
     */
    private suspend fun downloadFile(
        modelId: String,
        target: File,
        url: String,
        sizeBytes: Long,
        sha256: String?,
        progressBase: Long,
        progressTotal: Long,
    ) = withContext(Dispatchers.IO) {
        val part = File(target.path + ".part")
        val digest = MessageDigest.getInstance("SHA-256")

        // Resume a previous partial download: hash what we already have first.
        var downloaded = if (part.exists()) part.length() else 0L
        if (downloaded > sizeBytes) {
            part.delete()
            downloaded = 0
        }
        if (downloaded > 0) {
            FileInputStream(part).use { input ->
                val buf = ByteArray(1 shl 20)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
        }

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Spraakie-Android")
            if (downloaded > 0) setRequestProperty("Range", "bytes=$downloaded-")
        }
        try {
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_OK && downloaded > 0) {
                // Server ignored the range request: start over.
                downloaded = 0
                digest.reset()
                part.delete()
            } else if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                throw IOException("Server antwoordde met HTTP $code")
            }
            connection.inputStream.use { input ->
                FileOutputStream(part, downloaded > 0).use { out ->
                    val buf = ByteArray(1 shl 16)
                    var lastReport = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        downloaded += n
                        if (downloaded - lastReport > 512 * 1024) {
                            lastReport = downloaded
                            setState(modelId, ModelState.Downloading(progressBase + downloaded, progressTotal))
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }

        setState(modelId, ModelState.Verifying)
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (sha256 != null && !actual.equals(sha256, ignoreCase = true)) {
            part.delete()
            throw IOException("Controle mislukt: het bestand is beschadigd. Probeer opnieuw.")
        }
        if (!part.renameTo(target)) throw IOException("Opslaan van het model is mislukt.")
    }
}
