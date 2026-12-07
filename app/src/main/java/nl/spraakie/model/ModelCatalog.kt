package nl.spraakie.model

enum class ModelKind { SPEECH, LANGUAGE }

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
)

object ModelCatalog {
    private const val WHISPER = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/"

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
        ),
        ModelSpec(
            id = "whisper-base",
            kind = ModelKind.SPEECH,
            name = "Whisper Base",
            description = "Snel met redelijke nauwkeurigheid. Goed voor oudere telefoons.",
            fileName = "ggml-base-q5_1.bin",
            sizeBytes = 59_707_625,
            url = WHISPER + "ggml-base-q5_1.bin",
            sha256 = "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898",
            source = "OpenAI Whisper via whisper.cpp",
            license = "MIT",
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
        ),
        ModelSpec(
            id = "whisper-large-v3-turbo",
            kind = ModelKind.SPEECH,
            name = "Whisper Large v3 Turbo",
            description = "Hoogste nauwkeurigheid. Vraagt een krachtige telefoon en is trager.",
            fileName = "ggml-large-v3-turbo-q5_0.bin",
            sizeBytes = 574_041_195,
            url = WHISPER + "ggml-large-v3-turbo-q5_0.bin",
            sha256 = "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2",
            source = "OpenAI Whisper via whisper.cpp",
            license = "MIT",
        ),
    )

    val languageModels = listOf(
        ModelSpec(
            id = "gemma-3-1b",
            kind = ModelKind.LANGUAGE,
            name = "Gemma 3 1B",
            description = "Compact en snel, met goed Nederlands. Aanbevolen voor de meeste telefoons.",
            fileName = "gemma-3-1b-it-Q4_K_M.gguf",
            sizeBytes = 806_058_272,
            url = "https://huggingface.co/unsloth/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf",
            sha256 = "8270790f3ab69fdfe860b7b64008d9a19986d8df7e407bb018184caa08798ebd",
            source = "Google Gemma 3",
            license = "Gemma-gebruiksvoorwaarden",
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
            chatTemplate = "llama3",
        ),
        ModelSpec(
            id = "gemma-3-4b",
            kind = ModelKind.LANGUAGE,
            name = "Gemma 3 4B",
            description = "Beste kwaliteit samenvattingen. Alleen voor krachtige telefoons (6 GB+).",
            fileName = "gemma-3-4b-it-Q4_K_M.gguf",
            sizeBytes = 2_489_894_016,
            url = "https://huggingface.co/unsloth/gemma-3-4b-it-GGUF/resolve/main/gemma-3-4b-it-Q4_K_M.gguf",
            sha256 = "04a43a22e8d2003deda5acc262f68ec1005fa76c735a9962a8c77042a74a7d19",
            source = "Google Gemma 3",
            license = "Gemma-gebruiksvoorwaarden",
            chatTemplate = "gemma",
        ),
    )

    val all: List<ModelSpec> = speechModels + languageModels

    fun byKind(kind: ModelKind) = if (kind == ModelKind.SPEECH) speechModels else languageModels

    val defaultSpeechModelId = "whisper-small"
    val defaultLanguageModelId = "gemma-3-1b"
}
