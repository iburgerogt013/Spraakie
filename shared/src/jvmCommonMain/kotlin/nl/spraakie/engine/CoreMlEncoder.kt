package nl.spraakie.engine

import java.io.File

/**
 * The Core ML version of a whisper model's audio encoder, which runs on the Neural Engine of Macs
 * with an Apple chip. whisper.cpp uses it automatically when it sits next to the model, named after
 * the model without its quantisation: ggml-small-q5_1.bin → ggml-small-encoder.mlmodelc.
 * Switching the Neural Engine off renames the folder, so whisper no longer finds it.
 */
object CoreMlEncoder {
    private val quantSuffix = Regex("-q\\d_\\d$")

    /** The folder whisper.cpp looks for next to [model]. */
    fun dirFor(model: File): File {
        val base = model.name.substringBeforeLast('.').replace(quantSuffix, "")
        return File(model.absoluteFile.parentFile, "$base-encoder.mlmodelc")
    }

    /** Where the encoder is kept while the Neural Engine is switched off. */
    fun disabledDirFor(model: File): File = File(dirFor(model).path + ".off")

    fun isInstalled(model: File): Boolean = dirFor(model).isDirectory || disabledDirFor(model).isDirectory

    /** Makes whisper find (active) or not find the encoder of [model] when it next loads the model. */
    fun setActive(model: File, active: Boolean) {
        val on = dirFor(model)
        val off = disabledDirFor(model)
        if (active && !on.exists() && off.isDirectory) off.renameTo(on)
        if (!active && on.isDirectory && !off.exists()) on.renameTo(off)
    }

    fun delete(model: File) {
        dirFor(model).deleteRecursively()
        disabledDirFor(model).deleteRecursively()
    }
}
