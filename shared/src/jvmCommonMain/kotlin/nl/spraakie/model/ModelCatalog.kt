package nl.spraakie.model

enum class ModelKind { SPEECH, LANGUAGE, SPEAKER }

/** An extra file that is downloaded together with a model (e.g. a second network). */
data class ModelPart(
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
)

/**
 * A model the app can use. Catalog models are downloaded once from Hugging Face and verified
 * with SHA-256; after that they run fully offline. Imported models have no url.
 */
data class ModelSpec(
    val id: String,
    val kind: ModelKind,
    val name: String,
    val description: String,
    val fileName: String,
    val sizeBytes: Long,
    val url: String? = null,
    val sha256: String? = null,
    val source: String? = null,
    val license: String? = null,
    val recommended: Boolean = false,
    /** Built-in llama.cpp chat template name; empty = use the template stored in the model. */
    val chatTemplate: String = "",
    /** Text appended after the assistant turn starts, e.g. to switch off "thinking". */
    val assistantPrefix: String = "",
    val imported: Boolean = false,
    /** Extra files that belong to this model; it is installed only when all of them are present. */
    val parts: List<ModelPart> = emptyList(),
    /** Attribution the model's licence asks to show (e.g. "Built with Llama"). */
    val notice: String? = null,
    /**
     * Optional Core ML version of a whisper model's encoder (a zipped .mlmodelc folder), for the
     * Neural Engine of Macs with an Apple chip. Downloaded only when the user asks for it.
     */
    val coreMlEncoder: ModelPart? = null,
    /**
     * Optional ONNX version of a whisper model's encoder, for the NPU of Intel Core Ultra processors
     * (OpenVINO, Windows and Linux). Downloaded only when the user asks for it.
     */
    val openVinoEncoder: ModelPart? = null,
) {
    /** The encoder for [kind] of NPU, when this model has one. */
    fun npuEncoder(kind: NpuEncoderKind): ModelPart? = when (kind) {
        NpuEncoderKind.CORE_ML -> coreMlEncoder
        NpuEncoderKind.OPEN_VINO -> openVinoEncoder
    }

    /** Download size of the model including its extra parts. */
    val totalBytes: Long get() = sizeBytes + parts.sumOf { it.sizeBytes }
}

/** The kinds of NPU that run a speech model's encoder from a separate download. */
enum class NpuEncoderKind {
    /** Core ML: the Neural Engine of Macs with an Apple chip. */
    CORE_ML,

    /** OpenVINO: the NPU of Intel Core Ultra processors (Windows, Linux). */
    OPEN_VINO,
}

/** Attribution texts required or requested by model licences; shown with the model and on the About screen. */
object ModelNotices {
    const val GEMMA = "Gemma is provided under and subject to the Gemma Terms of Use found at ai.google.dev/gemma/terms."
    const val LLAMA = "Built with Llama. Llama 3.2 is licensed under the Llama 3.2 Community License, " +
        "Copyright © Meta Platforms, Inc. All Rights Reserved."
    const val SPEAKERS = "pyannote segmentation 3.0 © CNRS (MIT). TitaNet Small © NVIDIA (CC BY 4.0), " +
        "omgezet naar ONNX door het sherpa-onnx-project."
}

object ModelCatalog {
    private const val WHISPER = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/"

    private fun coreMl(model: String, sizeBytes: Long, sha256: String) = ModelPart(
        fileName = "$model-encoder.mlmodelc.zip",
        url = WHISPER + "$model-encoder.mlmodelc.zip",
        sizeBytes = sizeBytes,
        sha256 = sha256,
    )

    // The encoders exported to ONNX (fp16 weights) by Hugging Face's onnx-community, at a fixed revision.
    private fun openVino(repo: String, revision: String, model: String, sizeBytes: Long, sha256: String) = ModelPart(
        fileName = "$model-encoder-openvino.onnx",
        url = "https://huggingface.co/onnx-community/$repo/resolve/$revision/onnx/encoder_model_fp16.onnx",
        sizeBytes = sizeBytes,
        sha256 = sha256,
    )

    val speechModels = listOf(
        ModelSpec(
            id = "whisper-tiny",
            kind = ModelKind.SPEECH,
            name = "Whisper Tiny",
            description = "Razendsnel en klein. Prima voor korte, duidelijke memo's.",
            fileName = "ggml-tiny-q5_1.bin",
            sizeBytes = 32_152_673,
            url = WHISPER + "ggml-tiny-q5_1.bin",
            sha256 = "818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7",
            source = "OpenAI Whisper via whisper.cpp",
            license = "MIT",
            coreMlEncoder = coreMl("ggml-tiny", 15_037_446, "c88cbd2648e1f5415092bcf5256add463a0f19943e6938f46e8d4ffdebd47739"),
            openVinoEncoder = openVino(
                "whisper-tiny", "ff4177021cc41f7db950912b73ea4fdf7d01d8e7", "ggml-tiny",
                16_519_192, "fc4bf9f3fadc450b128c3ef0711a4e61a55797447b6a700abe7fb97d9f549518",
            ),
        ),
        ModelSpec(
            id = "whisper-base",
            kind = ModelKind.SPEECH,
            name = "Whisper Base",
            description = "Snel met redelijke nauwkeurigheid. Goed voor oudere telefoons en computers.",
            fileName = "ggml-base-q5_1.bin",
            sizeBytes = 59_707_625,
            url = WHISPER + "ggml-base-q5_1.bin",
            sha256 = "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898",
            source = "OpenAI Whisper via whisper.cpp",
            license = "MIT",
            coreMlEncoder = coreMl("ggml-base", 37_922_638, "7e6ab77041942572f239b5b602f8aaa1c3ed29d73e3d8f20abea03a773541089"),
            openVinoEncoder = openVino(
                "whisper-base", "27a07b4b52b3a4c5886134bb4320e93e1a4bbc7c", "ggml-base",
                41_332_612, "ffba51b20185377c1b89362b1128148d0132de936a32b200af973da2a11a5369",
            ),
        ),
        ModelSpec(
            id = "whisper-small",
            kind = ModelKind.SPEECH,
            name = "Whisper Small",
            description = "Beste balans tussen snelheid en kwaliteit voor Nederlands.",
            fileName = "ggml-small-q5_1.bin",
            sizeBytes = 190_085_487,
            url = WHISPER + "ggml-small-q5_1.bin",
            sha256 = "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb",
            source = "OpenAI Whisper via whisper.cpp",
            license = "MIT",
            recommended = true,
            coreMlEncoder = coreMl("ggml-small", 163_083_239, "de43fb9fed471e95c19e60ae67575c2bf09e8fb607016da171b06ddad313988b"),
            openVinoEncoder = openVino(
                "whisper-small", "36050c46d777d46dc4b5f43f6d90574fc38f8732", "ggml-small",
                176_607_756, "5549cd8666ff4b694ceb128bfa48b95bdcceec29075cf2c2212f90002cc058de",
            ),
        ),
        ModelSpec(
            id = "whisper-large-v3-turbo",
            kind = ModelKind.SPEECH,
            name = "Whisper Large v3 Turbo",
            description = "Hoogste nauwkeurigheid. Vraagt een krachtig apparaat en is trager.",
            fileName = "ggml-large-v3-turbo-q5_0.bin",
            sizeBytes = 574_041_195,
            url = WHISPER + "ggml-large-v3-turbo-q5_0.bin",
            sha256 = "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2",
            source = "OpenAI Whisper via whisper.cpp",
            license = "MIT",
            coreMlEncoder = coreMl("ggml-large-v3-turbo", 1_173_393_014, "84bedfe895bd7b5de6e8e89a0803dfc5addf8c0c5bc4c937451716bf7cf7988a"),
            openVinoEncoder = openVino(
                "whisper-large-v3-turbo", "360ebcde2559d60bb474678be3c1de9ef347d01a", "ggml-large-v3-turbo",
                1_274_342_603, "fdadc70836e6b028fd5e580417c312208dad073d2d01e509e2d127c1373399d8",
            ),
        ),
    )

    val languageModels = listOf(
        ModelSpec(
            id = "gemma-3-1b",
            kind = ModelKind.LANGUAGE,
            name = "Gemma 3 1B",
            description = "Compact en snel, met goed Nederlands. Aanbevolen voor de meeste apparaten.",
            fileName = "gemma-3-1b-it-Q4_K_M.gguf",
            sizeBytes = 806_058_272,
            url = "https://huggingface.co/unsloth/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf",
            sha256 = "8270790f3ab69fdfe860b7b64008d9a19986d8df7e407bb018184caa08798ebd",
            source = "Google Gemma 3",
            license = "Gemma-gebruiksvoorwaarden",
            notice = ModelNotices.GEMMA,
            recommended = true,
            chatTemplate = "gemma",
        ),
        ModelSpec(
            id = "qwen3.5-2b",
            kind = ModelKind.LANGUAGE,
            name = "Qwen 3.5 2B",
            description = "Sterk in het volgen van instructies, zoals notulen en actiepunten.",
            fileName = "Qwen3.5-2B-Q4_K_M.gguf",
            sizeBytes = 1_280_835_840,
            url = "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf",
            sha256 = "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223",
            source = "Alibaba Qwen 3.5",
            license = "Apache 2.0",
            chatTemplate = "chatml",
            assistantPrefix = "<think>\n\n</think>\n\n",
        ),
        ModelSpec(
            id = "llama-3.2-3b",
            kind = ModelKind.LANGUAGE,
            name = "Llama 3.2 3B",
            description = "Groter model met uitgebreidere samenvattingen. Vraagt 4 GB+ werkgeheugen.",
            fileName = "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            sizeBytes = 2_019_377_696,
            url = "https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            sha256 = "6c1a2b41161032677be168d354123594c0e6e67d2b9227c84f296ad037c728ff",
            source = "Meta Llama 3.2",
            license = "Llama 3.2 Community License",
            notice = ModelNotices.LLAMA,
            chatTemplate = "llama3",
        ),
        ModelSpec(
            id = "gemma-3-4b",
            kind = ModelKind.LANGUAGE,
            name = "Gemma 3 4B",
            description = "Beste kwaliteit samenvattingen. Alleen voor krachtige apparaten (6 GB+ werkgeheugen).",
            fileName = "gemma-3-4b-it-Q4_K_M.gguf",
            sizeBytes = 2_489_894_016,
            url = "https://huggingface.co/unsloth/gemma-3-4b-it-GGUF/resolve/main/gemma-3-4b-it-Q4_K_M.gguf",
            sha256 = "04a43a22e8d2003deda5acc262f68ec1005fa76c735a9962a8c77042a74a7d19",
            source = "Google Gemma 3",
            license = "Gemma-gebruiksvoorwaarden",
            notice = ModelNotices.GEMMA,
            chatTemplate = "gemma",
        ),
    )

    private const val SHERPA = "https://huggingface.co/csukuangfj/"

    /**
     * Speaker diarization ("who spoke when"): pyannote segmentation 3.0 finds the speech turns,
     * NVIDIA NeMo TitaNet Small turns each turn into a voice fingerprint. Both via sherpa-onnx.
     * Chosen after testing on Dutch, English and Chinese multi-speaker recordings.
     */
    val speakerModels = listOf(
        ModelSpec(
            id = "speakers-titanet-small",
            kind = ModelKind.SPEAKER,
            name = "Sprekerherkenning",
            description = "Herkent wie er praat en zet Spreker 1, Spreker 2, … in de tekst. Werkt in elke taal.",
            fileName = "nemo_en_titanet_small.onnx",
            sizeBytes = 40_257_283,
            url = SHERPA + "speaker-embedding-models/resolve/main/nemo_en_titanet_small.onnx",
            sha256 = "ad4a1802485d8b34c722d2a9d04249662f2ece5d28a7a039063ca22f515a789e",
            source = "pyannote segmentation 3.0 en NVIDIA NeMo TitaNet Small via sherpa-onnx",
            license = "MIT en CC BY 4.0",
            notice = ModelNotices.SPEAKERS,
            parts = listOf(
                ModelPart(
                    fileName = "pyannote-segmentation-3.0-int8.onnx",
                    url = SHERPA + "sherpa-onnx-pyannote-segmentation-3-0/resolve/main/model.int8.onnx",
                    sizeBytes = 1_540_506,
                    sha256 = "d582f4b4c6b48205de7e0643c57df0df5615a3c176189be3fc461e9d18827b5d",
                ),
            ),
        ),
    )

    val all: List<ModelSpec> = speechModels + languageModels + speakerModels

    fun byKind(kind: ModelKind) = when (kind) {
        ModelKind.SPEECH -> speechModels
        ModelKind.LANGUAGE -> languageModels
        ModelKind.SPEAKER -> speakerModels
    }

    val speakerModelId = "speakers-titanet-small"

    val defaultSpeechModelId = "whisper-small"
    val defaultLanguageModelId = "gemma-3-1b"
}
