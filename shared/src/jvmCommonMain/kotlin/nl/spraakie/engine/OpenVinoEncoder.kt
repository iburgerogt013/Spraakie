package nl.spraakie.engine

import java.io.File

/**
 * The ONNX version of a whisper model's audio encoder, which OpenVINO runs on the NPU of Intel Core
 * Ultra processors. Kept next to the model, named after the model without its quantisation:
 * ggml-small-q5_1.bin → ggml-small-encoder-openvino.onnx. Spraakie hands it to whisper.cpp when the
 * NPU is on; with the NPU off it is simply not used.
 */
object OpenVinoEncoder {
    private val quantSuffix = Regex("-q\\d_\\d$")

    fun fileFor(model: File): File {
        val base = model.name.substringBeforeLast('.').replace(quantSuffix, "")
        return File(model.absoluteFile.parentFile, "$base-encoder-openvino.onnx")
    }

    fun isInstalled(model: File): Boolean = fileFor(model).isFile

    fun delete(model: File) {
        fileFor(model).delete()
    }
}
