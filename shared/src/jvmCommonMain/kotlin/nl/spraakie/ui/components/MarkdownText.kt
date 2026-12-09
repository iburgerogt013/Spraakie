package nl.spraakie.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/** Renders the small Markdown subset that summaries use: headings, bullets, checklists and bold. */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { MarkdownLite.parse(text) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownLite.Block.Heading -> Text(
                    inline(block.text),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 6.dp),
                )
                is MarkdownLite.Block.Bullet -> Row(verticalAlignment = Alignment.Top) {
                    Text("•", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(inline(block.text), style = MaterialTheme.typography.bodyLarge)
                }
                is MarkdownLite.Block.Check -> Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        Icons.Rounded.CheckBoxOutlineBlank,
                        null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp).padding(top = 2.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(inline(block.text), style = MaterialTheme.typography.bodyLarge)
                }
                is MarkdownLite.Block.Paragraph -> Text(inline(block.text), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

private fun inline(text: String): AnnotatedString = buildAnnotatedString {
    var rest = text
    while (rest.isNotEmpty()) {
        val start = rest.indexOf("**")
        val end = if (start >= 0) rest.indexOf("**", start + 2) else -1
        if (start < 0 || end < 0) {
            append(rest)
            break
        }
        append(rest.substring(0, start))
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(rest.substring(start + 2, end)) }
        rest = rest.substring(end + 2)
    }
}

/** Parser kept free of Android dependencies so it can be unit tested. */
object MarkdownLite {
    sealed interface Block {
        data class Heading(val text: String) : Block
        data class Bullet(val text: String) : Block
        data class Check(val text: String) : Block
        data class Paragraph(val text: String) : Block
    }

    private val check = Regex("^[-*•]\\s*\\[[ xX]?]\\s*(.*)$")
    private val bullet = Regex("^(?:[-*•]|\\d+[.)])\\s+(.*)$")
    private val heading = Regex("^#{1,6}\\s+(.*)$")

    fun parse(text: String): List<Block> = text.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { line ->
            check.matchEntire(line)?.let { return@map Block.Check(it.groupValues[1]) }
            heading.matchEntire(line)?.let { return@map Block.Heading(it.groupValues[1].trim('*', ' ')) }
            bullet.matchEntire(line)?.let { return@map Block.Bullet(it.groupValues[1]) }
            Block.Paragraph(line)
        }

    /** Plain text version for copying and sharing. */
    fun toPlainText(text: String): String = parse(text).joinToString("\n") { block ->
        when (block) {
            is Block.Heading -> "\n" + block.text.uppercase()
            is Block.Bullet -> "• " + block.text
            is Block.Check -> "☐ " + block.text
            is Block.Paragraph -> block.text
        }.replace("**", "")
    }.trim()
}
