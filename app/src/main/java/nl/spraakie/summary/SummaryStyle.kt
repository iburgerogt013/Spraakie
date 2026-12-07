package nl.spraakie.summary

/** The ways a transcript can be summarised. Labels are shown in the app. */
enum class SummaryStyle(
    val label: String,
    val description: String,
    val instruction: String,
    val maxTokens: Int,
    /** Whether the basic method (without an AI model) can produce this style. */
    val basicSupported: Boolean,
) {
    SHORT(
        label = "Kort",
        description = "De kern in 2–3 zinnen",
        instruction = "Vat de transcriptie samen in maximaal drie zinnen lopende tekst.",
        maxTokens = 220,
        basicSupported = true,
    ),
    BULLETS(
        label = "Kernpunten",
        description = "De belangrijkste punten als lijst",
        instruction = "Geef de belangrijkste punten als een lijst met opsommingstekens (\"- \"). " +
            "Maximaal 7 punten, elk punt één korte zin.",
        maxTokens = 420,
        basicSupported = true,
    ),
    ACTIONS(
        label = "Actiepunten",
        description = "Taken, afspraken en deadlines",
        instruction = "Haal alle actiepunten, taken, afspraken en deadlines uit de transcriptie. " +
            "Geef alleen een checklist: elke regel begint met \"- [ ] \", gevolgd door wie wat doet en wanneer " +
            "(als dat genoemd wordt). Gewone feiten of mededelingen zijn geen actiepunten. " +
            "Bevat de tekst helemaal geen taken of afspraken, schrijf dan alleen: Geen actiepunten gevonden.",
        maxTokens = 420,
        basicSupported = true,
    ),
    MINUTES(
        label = "Notulen",
        description = "Onderwerpen, besluiten en acties",
        instruction = "Maak beknopte notulen met precies deze Markdown-kopjes: \"## Onderwerpen\", " +
            "\"## Besluiten\" en \"## Actiepunten\". Gebruik onder elk kopje opsommingstekens (\"- \"). " +
            "Laat een kopje weg als er niets onder valt.",
        maxTokens = 650,
        basicSupported = true,
    ),
    SIMPLE(
        label = "Eenvoudige taal",
        description = "Uitgelegd op B1-niveau",
        instruction = "Leg de inhoud uit in eenvoudige taal (taalniveau B1): korte zinnen, gewone woorden, " +
            "geen moeilijke termen. Gebruik maximaal zes zinnen.",
        maxTokens = 320,
        basicSupported = false,
    ),
    DETAILED(
        label = "Uitgebreid",
        description = "Per onderwerp, met details",
        instruction = "Schrijf een uitgebreide samenvatting. Begin met een korte titel als kopje (\"## \"), " +
            "schrijf daarna per onderwerp een alinea. Behoud belangrijke details zoals namen, getallen en data.",
        maxTokens = 900,
        basicSupported = false,
    ),
    CUSTOM(
        label = "Eigen opdracht",
        description = "Jij bepaalt wat er moet gebeuren",
        instruction = "",
        maxTokens = 700,
        basicSupported = false,
    );

    companion object {
        fun fromName(name: String?): SummaryStyle = entries.firstOrNull { it.name == name } ?: BULLETS
    }
}
