package nl.spraakie.audio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import nl.spraakie.engine.NativeRuntime
import nl.spraakie.platform.DesktopOs
import nl.spraakie.platform.FilePickedFile
import nl.spraakie.platform.PickedFile
import nl.spraakie.platform.Platform
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** JNI surface of native/audio_decode.cpp (desktop builds of libspraakie only). */
internal object NativeAudioDecoder {
    fun interface ProgressCallback {
        /** Returns false to stop decoding. */
        fun onProgress(fraction: Float): Boolean
    }

    /** 0 ok, 1 unsupported format, 2 I/O error, 3 cancelled. */
    external fun nativeDecode(input: String, output: String, callback: ProgressCallback): Int
}

/**
 * Decodes audio files on the desktop to 16 kHz mono PCM16: miniaudio (WAV, MP3, FLAC, Ogg Vorbis)
 * and the system decoders (m4a/AAC and more) on Windows and macOS; ffmpeg on Linux when installed;
 * Java Sound (AIFF, AU) as the last resort.
 */
object DesktopAudioDecoder {
    suspend fun decodeToPcm16(platform: Platform, source: PickedFile, output: File, onProgress: (Float) -> Unit) =
        withContext(Dispatchers.IO) {
            val file = (source as? FilePickedFile)?.file
            if (file != null) {
                NativeRuntime.ensureLoaded(platform)
                val job = coroutineContext.job
                val rc = NativeAudioDecoder.nativeDecode(file.absolutePath, output.absolutePath) { fraction ->
                    onProgress(fraction)
                    job.isActive
                }
                coroutineContext.ensureActive()
                when (rc) {
                    0 -> return@withContext
                    2 -> error("Het audiobestand kon niet worden gelezen of opgeslagen.")
                    3 -> return@withContext
                }
                if (DesktopOs.current == DesktopOs.LINUX && decodeWithFfmpeg(file, output)) {
                    onProgress(1f)
                    return@withContext
                }
            }
            try {
                JavaSoundDecoder.decodeToPcm16(source, output, onProgress)
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException(
                    if (DesktopOs.current == DesktopOs.LINUX) {
                        "Dit audioformaat kan Spraakie niet lezen. Installeer ffmpeg voor m4a en andere formaten, " +
                            "of gebruik WAV, MP3, FLAC of OGG."
                    } else {
                        "Dit audioformaat kan Spraakie niet lezen. Gebruik WAV, MP3, M4A, FLAC of OGG."
                    },
                )
            }
        }

    /** Uses ffmpeg from the PATH, if present (common on Linux). */
    private fun decodeWithFfmpeg(input: File, output: File): Boolean = runCatching {
        val process = ProcessBuilder(
            "ffmpeg", "-nostdin", "-v", "error", "-y", "-i", input.absolutePath,
            "-vn", "-ac", "1", "-ar", Pcm.SAMPLE_RATE.toString(), "-f", "s16le", output.absolutePath,
        ).redirectErrorStream(true).start()
        process.inputStream.readAllBytes()
        process.waitFor(30, TimeUnit.MINUTES) && process.exitValue() == 0 && output.length() > 0
    }.getOrDefault(false)
}
