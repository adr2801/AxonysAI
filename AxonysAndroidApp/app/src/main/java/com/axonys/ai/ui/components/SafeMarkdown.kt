package com.axonys.ai.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.parser.Parser

internal data class MarkdownTable(val rows: List<List<String>>)

/** Segments non ambigus : les tableaux sont rendus par Compose, le reste par CommonMark. */
internal sealed interface MarkdownSegment {
    data class Text(val value: String) : MarkdownSegment
    data class Table(val value: MarkdownTable) : MarkdownSegment
}

internal fun renderSafeMarkdown(source: String): AnnotatedString {
    val document = Parser.builder().build().parse(normalizeTablesMarkdown(source.take(20_000)))
    return trimTrailingBlankLines(buildAnnotatedString { appendBlocks(document) })
}

internal fun splitMarkdownTables(source: String): List<MarkdownSegment> {
    val lines = source.split('\n')
    val result = mutableListOf<MarkdownSegment>()
    val text = StringBuilder()
    var index = 0
    var inFence = false

    fun flushText() {
        if (text.isNotEmpty()) {
            result += MarkdownSegment.Text(text.toString())
            text.clear()
        }
    }

    while (index < lines.size) {
        val line = lines[index]
        val trimmed = line.trim()
        if (trimmed.startsWith("```")) {
            inFence = !inFence
            text.append(line).append('\n')
            index++
            continue
        }
        if (!inFence && trimmed.startsWith("|") && index + 1 < lines.size &&
            isTableDelimiter(lines[index + 1])
        ) {
            flushText()
            val rows = mutableListOf<List<String>>()
            rows += splitTableRow(line)
            var end = index + 2
            while (end < lines.size && lines[end].trim().startsWith("|")) {
                rows += splitTableRow(lines[end])
                end++
            }
            result += MarkdownSegment.Table(MarkdownTable(rows))
            index = end
            continue
        }
        text.append(line)
        if (index < lines.lastIndex) text.append('\n')
        index++
    }
    flushText()
    return result.ifEmpty { listOf(MarkdownSegment.Text(source)) }
}

/**
 * Retire les lignes vides finales (« écart » sous les bulles courtes) en
 * conservant styles et annotations : on tronque chaque plage à la nouvelle fin.
 */
internal fun trimTrailingBlankLines(rendered: AnnotatedString): AnnotatedString {
    val trimmed = rendered.text.trimEnd()
    if (trimmed.length == rendered.text.length) return rendered
    val end = trimmed.length
    return buildAnnotatedString {
        append(trimmed)
        rendered.spanStyles.forEach { range ->
            if (range.start < end) addStyle(range.item, range.start, minOf(range.end, end))
        }
        rendered.paragraphStyles.forEach { range ->
            if (range.start < end) addStyle(range.item, range.start, minOf(range.end, end))
        }
        rendered.getStringAnnotations(0, rendered.length).forEach { annotation ->
            if (annotation.start < end) {
                addStringAnnotation(
                    annotation.tag, annotation.item,
                    annotation.start, minOf(annotation.end, end)
                )
            }
        }
    }
}

private val tableDelimiterCell = Regex("^:?-{1,}:?$")

/**
 * Tableaux GitHub Flavored Markdown → bloc de code monospace aligné.
 * Sans l'extension tables de commonmark (non embarquée) : on transforme
 * `| a | b |` + ligne `|---|---|` en texte à colonnes calibrées, rendu par
 * le bloc de code existant. Respecte les clôtures ``` (jamais de
 * transformation dans le code) ; texte sans tableau inchangé au caractère près.
 */
internal fun normalizeTablesMarkdown(source: String): String {
    val lines = source.split('\n')
    val out = StringBuilder()
    var index = 0
    var inFence = false
    while (index < lines.size) {
        val line = lines[index]
        val trimmed = line.trim()
        if (trimmed.startsWith("```")) {
            inFence = !inFence
            out.append(line).append('\n')
            index++
            continue
        }
        if (!inFence && trimmed.startsWith("|") && index + 1 < lines.size &&
            isTableDelimiter(lines[index + 1])
        ) {
            val rows = mutableListOf<List<String>>()
            rows += splitTableRow(line)
            var end = index + 2
            while (end < lines.size && lines[end].trim().startsWith("|")) {
                rows += splitTableRow(lines[end])
                end++
            }
            out.append("```\n")
            out.append(renderAlignedTable(rows))
            out.append("```\n")
            index = end
            continue
        }
        out.append(line).append('\n')
        index++
    }
    // Retire le seul '\n' final ajouté (ou pas) pour rester byte-identique sinon.
    if (out.endsWith("\n") && !source.endsWith("\n")) out.deleteCharAt(out.length - 1)
    return out.toString()
}

private fun isTableDelimiter(line: String): Boolean {
    val cells = splitTableRow(line)
    return cells.size >= 1 && cells.all { tableDelimiterCell.matches(it.trim()) }
}

private fun splitTableRow(line: String): List<String> {
    var content = line.trim()
    if (content.startsWith("|")) content = content.drop(1)
    if (content.endsWith("|")) content = content.dropLast(1)
    return content.split("|").map { it.trim() }
}

private fun renderAlignedTable(rows: List<List<String>>): String {
    if (rows.isEmpty()) return ""
    val width = rows.maxOf { it.size }
    val normalized = rows.map { row -> row + List(maxOf(0, width - row.size)) { "" } }
    val colWidths = (0 until width).map { col -> normalized.maxOf { it[col].length } }
    return normalized.joinToString("\n") { row ->
        row.mapIndexed { col, cell -> cell.padEnd(colWidths[col]) }.joinToString("  ").trimEnd()
    } + "\n"
}

private fun AnnotatedString.Builder.appendBlocks(parent: Node) {
    var child = parent.firstChild
    while (child != null) {
        when (child) {
            is Paragraph -> {
                appendInlineChildren(child)
                append("\n\n")
            }
            is Heading -> {
                val size = when (child.level) {
                    1 -> 22
                    2 -> 20
                    else -> 18
                }
                pushStyle(SpanStyle(fontSize = size.sp, fontWeight = FontWeight.Bold))
                appendInlineChildren(child)
                pop()
                append("\n\n")
            }
            is BulletList -> appendList(child, ordered = false)
            is OrderedList -> appendList(child, ordered = true)
            is ListItem -> appendBlocks(child)
            is BlockQuote -> {
                append("\u201c")
                appendBlocks(child)
                append("\u201d\n")
            }
            is FencedCodeBlock -> appendCode(child.literal)
            is IndentedCodeBlock -> appendCode(child.literal)
            is HtmlBlock -> {
                append(child.literal)
                append("\n\n")
            }
            else -> appendBlocks(child)
        }
        child = child.next
    }
}

private fun AnnotatedString.Builder.appendList(list: Node, ordered: Boolean) {
    var item = list.firstChild
    var number = 1
    while (item != null) {
        if (item is ListItem) {
            append(if (ordered) "$number. " else "\u2022 ")
            appendBlocks(item)
            number += 1
        }
        item = item.next
    }
    append('\n')
}

private fun AnnotatedString.Builder.appendCode(code: String) {
    pushStyle(SpanStyle(fontFamily = FontFamily.Monospace))
    append(code.trimEnd())
    pop()
    append("\n\n")
}

private fun AnnotatedString.Builder.appendInlineChildren(parent: Node) {
    var child = parent.firstChild
    while (child != null) {
        when (child) {
            is Text -> append(child.literal)
            is Code -> {
                pushStyle(SpanStyle(fontFamily = FontFamily.Monospace))
                append(child.literal)
                pop()
            }
            is Emphasis -> {
                pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                appendInlineChildren(child)
                pop()
            }
            is StrongEmphasis -> {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                appendInlineChildren(child)
                pop()
            }
            is Link -> {
                val start = length
                appendInlineChildren(child)
                val end = length
                if (child.destination.startsWith("https://", ignoreCase = true) && end > start) {
                    addStyle(SpanStyle(textDecoration = TextDecoration.Underline), start, end)
                    addStringAnnotation("url", child.destination, start, end)
                }
            }
            is SoftLineBreak -> append(' ')
            is HardLineBreak -> append('\n')
            is HtmlInline -> append(child.literal)
            else -> appendInlineChildren(child)
        }
        child = child.next
    }
}
