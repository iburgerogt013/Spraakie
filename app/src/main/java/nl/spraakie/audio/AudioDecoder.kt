package nl.spraakie.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/**
 * Decodes any audio file Android can play (m4a, mp3, ogg, wav, ...) into 16 kHz mono PCM,
 * entirely on the device with the platform's own codecs.
 */
object AudioDecoder {

    suspend fun decodeToPcm16(context: Context, uri: Uri, output: File, onProgress: (Float) -> Unit = {}) =
        withContext(Dispatchers.IO) {
            val extractor = MediaExtractor()
            extractor.setDataSource(context, uri, null)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: run {
                extractor.release()
                error("Dit bestand bevat geen audio.")
            }
            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatPcm = false
            val resampler = Resampler(AudioRecorder.SAMPLE_RATE)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            try {
                BufferedOutputStream(FileOutputStream(output)).use { out ->
                    while (!outputDone) {
                        coroutineContext.ensureActive()
                        if (!inputDone) {
                            val inIndex = codec.dequeueInputBuffer(10_000)
                            if (inIndex >= 0) {
                                val buf = codec.getInputBuffer(inIndex)!!
                                val size = extractor.readSampleData(buf, 0)
                                if (size < 0) {
                                    codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                                    if (durationUs > 0) onProgress((extractor.sampleTime.toFloat() / durationUs).coerceIn(0f, 1f))
                                    extractor.advance()
                                }
                            }
                        }
                        val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                        when {
                            outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                val f = codec.outputFormat
                                sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                    f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                            }
                            outIndex >= 0 -> {
                                val buf = codec.getOutputBuffer(outIndex)!!
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                val ordered = buf.order(ByteOrder.nativeOrder())
                                val mono: FloatArray
                                if (floatPcm) {
                                    val floats = ordered.asFloatBuffer()
                                    val frames = floats.remaining() / channels
                                    mono = FloatArray(frames) { i ->
                                        var acc = 0f
                                        for (c in 0 until channels) acc += floats.get(i * channels + c)
                                        acc / channels * Short.MAX_VALUE
                                    }
                                } else {
                                    val shorts = ordered.asShortBuffer()
                                    val frames = shorts.remaining() / channels
                                    mono = FloatArray(frames) { i ->
                                        var acc = 0f
                                        for (c in 0 until channels) acc += shorts.get(i * channels + c)
                                        acc / channels
                                    }
                                }
                                codec.releaseOutputBuffer(outIndex, false)
                                resampler.process(mono, sampleRate) { s -> out.writeShortLe(s) }
                                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                            }
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
                extractor.release()
            }
            onProgress(1f)
        }

    private fun java.io.OutputStream.writeShortLe(value: Short) {
        val v = value.toInt()
        write(v and 0xFF)
        write((v shr 8) and 0xFF)
    }

    /** Streaming linear-interpolation resampler (input mono floats in short range). */
    internal class Resampler(private val targetRate: Int) {
        private var position = 0.0 // position in input samples, relative to current block
        private var previous = 0f
        private var hasPrevious = false

        fun process(input: FloatArray, sourceRate: Int, emit: (Short) -> Unit) {
            if (input.isEmpty()) return
            val step = sourceRate.toDouble() / targetRate
            // Virtual sample array: [previous, input...] when a previous sample exists.
            val offset = if (hasPrevious) 1 else 0
            val length = input.size + offset
            fun sample(i: Int): Float = if (offset == 1 && i == 0) previous else input[i - offset]
            while (position + 1 < length) {
                val i = position.toInt()
                val frac = (position - i).toFloat()
                val value = sample(i) * (1 - frac) + sample(i + 1) * frac
                emit(value.coerceIn(Short.MIN_VALUE.toFloat(), Short.MAX_VALUE.toFloat()).toInt().toShort())
                position += step
            }
            position -= (length - 1)
            previous = input.last()
            hasPrevious = true
        }
    }
}
