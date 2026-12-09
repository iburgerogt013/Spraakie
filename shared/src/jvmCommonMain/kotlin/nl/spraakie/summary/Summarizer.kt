package nl.spraakie.summary

import nl.spraakie.engine.GenerationResult
import nl.spraakie.engine.LlamaEngine
import nl.spraakie.model.ModelManager
import nl.spraakie.model.ModelSpec

sealed interface SummaryEngine {
    val displayName: String

    data class Ai(val spec: ModelSpec) : SummaryEngine {
        override val displayName: String get() = spec.name
    }

    data object Basic : SummaryEngine {
        override val displayName = "Basis (zonder AI)"
    }
}

data class SummaryProgress(
    val stage: String,
    val text: String = "",
    val step: Int = 1,
    val steps: Int = 1,
)

sealed interface SummaryOutcome {
    data class Success(val text: String, val tokensPerSecond: Double?) : SummaryOutcome
    data object Cancelled : SummaryOutcome
    data class Failed(val message: String) : SummaryOutcome
}

/** Produces summaries on the device, with a local language model or the basic method. */
class Summarizer(private val llama: LlamaEngine, private val models: ModelManager) {

    suspend fun summarize(
        transcript: String,
        style: SummaryStyle,
        engine: SummaryEngine,
        customInstruction: String?,
        summaryLanguage: String,
        threads: Int,
        onProgress: (SummaryProgress) -> Unit,
    ): SummaryOutcome = summarize(transcript, emptyList(), style, engine, customInstruction, summaryLanguage, threads, onProgress)

    /** [speakers]: names used as paragraph labels in the transcript (empty when not recognised). */
    suspend fun summarize(
        transcript: String,
        speakers: List<String>,
        style: SummaryStyle,
        engine: SummaryEngine,
        customInstruction: String?,
        summaryLanguage: String,
        threads: Int,
        onProgress: (SummaryProgress) -> Unit,
    ): SummaryOutcome {
        if (transcript.isBlank()) return SummaryOutcome.Failed("Er is nog geen tekst om samen te vatten.")
        return when (engine) {
            SummaryEngine.Basic -> {
                if (!style.basicSupported) {
                    SummaryOutcome.Failed("\"${style.label}\" heeft een AI-model nodig.")
                } else {
                    onProgress(SummaryProgress("Samenvatten op je apparaat…"))
                    SummaryOutcome.Success(BasicSummarizer.summarize(transcript, style), null)
                }
            }
            is SummaryEngine.Ai -> summarizeWithModel(
                transcript, speakers, style, engine.spec, customInstruction, summaryLanguage, threads, onProgress,
            )
        }
    }

    private suspend fun summarizeWithModel(
        transcript: String,
        speakers: List<String>,
        style: SummaryStyle,
        spec: ModelSpec,
        customInstruction: String?,
        summaryLanguage: String,
        threads: Int,
        onProgress: (SummaryProgress) -> Unit,
    ): SummaryOutcome {
        val file = models.installedFile(spec.id)
            ?: return SummaryOutcome.Failed("${spec.name} is nog niet gedownload.")
        val instruction = if (style == SummaryStyle.CUSTOM) {
            customInstruction?.takeIf { it.isNotBlank() }
                ?: return SummaryOutcome.Failed("Schrijf eerst wat Spraakie met de tekst moet doen.")
        } else {
            style.instruction
        }
        val contextSize = if (spec.sizeBytes < 1_500_000_000L) 8192 else 4096
        onProgress(SummaryProgress("${spec.name} laden…"))

        val outcome = llama.withModel(file, contextSize, threads) { session ->
            val promptOverhead = 450
            val budget = session.contextSize - style.maxTokens - promptOverhead
            val totalTokens = session.countTokens(transcript).coerceAtLeast(1)

            var source = transcript
            var isCombined = false
            if (totalTokens > budget) {
                // Too long for one pass: summarise parts first, then summarise the parts.
                val charsPerToken = transcript.length.toDouble() / totalTokens
                val partMaxTokens = 380
                val partBudget = session.contextSize - partMaxTokens - promptOverhead
                val chunks = TextTools.chunk(transcript, (partBudget * charsPerToken * 0.9).toInt())
                val partials = mutableListOf<String>()
                for ((index, chunk) in chunks.withIndex()) {
                    val stage = "Deel ${index + 1} van ${chunks.size} samenvatten…"
                    onProgress(SummaryProgress(stage, step = index + 1, steps = chunks.size + 1))
                    val result = session.generate(
                        system = systemPrompt(),
                        user = userPrompt(PART_INSTRUCTION, chunk, summaryLanguage, isCombined = false, speakers = speakers),
                        template = spec.chatTemplate,
                        assistantPrefix = spec.assistantPrefix,
                        maxTokens = partMaxTokens,
                        temperature = 0.2f,
                    ) { text ->
                        onProgress(SummaryProgress(stage, TextTools.cleanModelOutput(text), index + 1, chunks.size + 1))
                    }
                    when (result) {
                        is GenerationResult.Success -> partials += TextTools.cleanModelOutput(result.text)
                        is GenerationResult.Cancelled -> return@withModel SummaryOutcome.Cancelled
                        GenerationResult.PromptTooLong -> return@withModel SummaryOutcome.Failed("De tekst is te lang voor dit model.")
                        is GenerationResult.Failed -> return@withModel SummaryOutcome.Failed(result.message)
                    }
                }
                source = partials.mapIndexed { i, p -> "Deel ${i + 1}:\n$p" }.joinToString("\n\n")
                isCombined = true
                val combinedTokens = session.countTokens(source)
                if (combinedTokens > budget) {
                    source = source.take((budget * charsPerToken * 0.9).toInt())
                }
            }

            val steps = if (isCombined) -1 else 1
            val stage = "Wordt lokaal gegenereerd…"
            val result = session.generate(
                system = systemPrompt(),
                user = userPrompt(instruction, source, summaryLanguage, isCombined, speakers),
                template = spec.chatTemplate,
                assistantPrefix = spec.assistantPrefix,
                maxTokens = style.maxTokens,
                temperature = if (style == SummaryStyle.CUSTOM) 0.5f else 0.2f,
            ) { text ->
                onProgress(SummaryProgress(stage, TextTools.cleanModelOutput(text), if (steps < 0) 0 else 1, steps))
            }
            when (result) {
                is GenerationResult.Success -> {
                    val text = TextTools.cleanModelOutput(result.text)
                    if (text.isBlank()) SummaryOutcome.Failed("Het model gaf geen antwoord. Probeer een andere stijl of model.")
                    else SummaryOutcome.Success(text, result.tokensPerSecond)
                }
                is GenerationResult.Cancelled -> SummaryOutcome.Cancelled
                GenerationResult.PromptTooLong -> SummaryOutcome.Failed("De tekst is te lang voor dit model.")
                is GenerationResult.Failed -> SummaryOutcome.Failed(result.message)
            }
        }
        return outcome ?: SummaryOutcome.Failed(
            "${spec.name} kon niet worden geladen. Mogelijk heeft je apparaat te weinig werkgeheugen; probeer een kleiner model.",
        )
    }

    companion object {
        private const val PART_INSTRUCTION =
            "Dit is een deel van een langere transcriptie. Vat dit deel samen in kernpunten met opsommingstekens. " +
                "Behoud namen, getallen, besluiten, afspraken en actiepunten."

        fun systemPrompt() =
            "Je bent een nauwkeurige assistent die transcripties van gesproken tekst verwerkt. " +
                "Gebruik alleen informatie uit de tekst en verzin niets. Neem namen, getallen, bedragen en data " +
                "letterlijk over. Met \"ik\" en \"wij\" in de transcriptie worden de sprekers bedoeld, niet jij. " +
                "De transcriptie is automatisch gemaakt en kan herkenningsfouten bevatten; interpreteer die verstandig. " +
                "Geef direct het resultaat, zonder inleiding of afsluiting."

        fun userPrompt(
            instruction: String,
            text: String,
            summaryLanguage: String,
            isCombined: Boolean,
            speakers: List<String> = emptyList(),
        ): String {
            val language = if (summaryLanguage == "same") {
                "Schrijf in dezelfde taal als de tekst."
            } else {
                "Schrijf in het Nederlands."
            }
            val label = if (isCombined) {
                "Hieronder staan samenvattingen van opeenvolgende delen van één lange transcriptie. Behandel ze als één geheel."
            } else {
                "Transcriptie:"
            }
            // Tested with Gemma 3 1B and Qwen3.5 2B: explaining that "ik" is the current speaker makes
            // the models attribute statements and tasks to the right person.
            val speakerNote = if (speakers.isNotEmpty()) {
                "\nDe tekst is een gesprek. Elke alinea is één beurt en begint met de naam van wie er praat, " +
                    "gevolgd door een dubbele punt. \"Ik\" in een beurt is de persoon die op dat moment praat. " +
                    "Gebruik die namen om aan te geven wie iets zegt, besluit of gaat doen."
            } else {
                ""
            }
            return "$instruction\n$language$speakerNote\n\n$label\n\"\"\"\n$text\n\"\"\""
        }
    }
}
