package nl.spraakie

import nl.spraakie.ui.components.MarkdownLite
import nl.spraakie.ui.components.MarkdownLite.Block
import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownLiteTest {
    @Test
    fun `parses headings bullets checks and paragraphs`() {
        val blocks = MarkdownLite.parse(
            """
            ## Onderwerpen
            - Website
            * Planning
            1. Eerste
            - [ ] Teksten aanleveren
            - [x] Klaar
            Losse zin.
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                Block.Heading("Onderwerpen"),
                Block.Bullet("Website"),
                Block.Bullet("Planning"),
                Block.Bullet("Eerste"),
                Block.Check("Teksten aanleveren"),
                Block.Check("Klaar"),
                Block.Paragraph("Losse zin."),
            ),
            blocks,
        )
    }

    @Test
    fun `plain text for sharing`() {
        assertEquals(
            "BESLUITEN\n• Live in maart",
            MarkdownLite.toPlainText("## Besluiten\n- Live in **maart**"),
        )
        assertEquals("☐ Bellen", MarkdownLite.toPlainText("- [ ] Bellen"))
    }
}
