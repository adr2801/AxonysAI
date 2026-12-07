package com.axonys.ai.ui.components

import android.util.Base64
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun CodeBlock(code: String, color: Color, language: String? = null) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboard.current as? ClipboardManager ?: return@CodeBlock
    Surface(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), shape = RoundedCornerShape(12.dp), color = Color(0xFF1E1E1E), border = BorderStroke(0.5.dp, color.copy(alpha = 0.3f))) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(language ?: "Code", fontSize = 10.sp, color = color.copy(alpha = 0.7f), fontWeight = FontWeight.Bold)
                IconButton(onClick = { kotlinx.coroutines.GlobalScope.launch(Dispatchers.Main) { clipboard.setText(AnnotatedString(code.trim())) } }, modifier = Modifier.size(24.dp)) { Text("📋", fontSize = 12.sp) }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Box(modifier = Modifier.horizontalScroll(rememberScrollState())) { Text(text = code.trim(), color = Color(0xFFCE9178), fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp) }
        }
    }
}

private data class MessagePart(val content: String, val language: String? = null, val isCode: Boolean = false)

private fun parseMessageParts(text: String): List<MessagePart> {
    val codeBlockPattern = Regex("```([^\\r\\n]*)\\r?\\n([\\s\\S]*?)```")
    val parts = mutableListOf<MessagePart>()
    var cursor = 0

    codeBlockPattern.findAll(text).forEach { match ->
        if (match.range.first > cursor) {
            parts += MessagePart(text.substring(cursor, match.range.first))
        }
        parts += MessagePart(match.groupValues[2], match.groupValues[1].trim().ifBlank { null }, isCode = true)
        cursor = match.range.last + 1
    }

    if (cursor < text.length) {
        parts += MessagePart(text.substring(cursor))
    }
    return parts.ifEmpty { listOf(MessagePart(text)) }
}

@Composable
fun FormattedMessage(
    text: String,
    isUser: Boolean,
    color: Color,
    imageResult: String? = null,
    // Marge intérieure du texte : resserrée en bas pour les bulles
    // utilisateur (fini l'écart sous le message), minimale en plein écran IA.
    innerPadding: PaddingValues = PaddingValues(16.dp),
    // Appui long : remonte au parent (menu Copier/Supprimer). Text seul ne
    // mange pas le geste, contrairement à ClickableText qui l'avalait.
    onLongPress: (() -> Unit)? = null
) {
    val parts = remember(text) { parseMessageParts(text) }
    Column {
        parts.forEach { part ->
            if (!part.isCode) {
                if (part.content.isNotBlank()) MarkdownText(part.content, Modifier.padding(innerPadding), color, onLongPress)
            } else {
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    CodeBlock(code = part.content, color = MaterialTheme.colorScheme.primary, language = part.language)
                }
            }
        }
        imageResult?.let { base64 ->
            // Décodage via Coil (thread IO + sous-échantillonnage + cache),
            // jamais de Bitmap pleine résolution sur le thread UI. Refus net
            // au-delà de 8 Mo décodés : pas d'OOM sur image LLM géante.
            val imageBytes = remember(base64) {
                try {
                    Base64.decode(base64, Base64.DEFAULT)
                        .takeIf { it.size <= 8 * 1024 * 1024 }
                } catch (e: Exception) { null }
            }
            if (imageBytes != null) {
                Box(modifier = Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White)) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(imageBytes)
                            .size(1200)
                            .crossfade(false)
                            .build(),
                        contentDescription = "Graphique généré",
                        modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                        contentScale = ContentScale.Fit
                    )
                }
            }
        }
    }
}

@Composable
internal fun MarkdownText(
    text: String,
    modifier: Modifier,
    color: Color,
    onLongPress: (() -> Unit)? = null
) {
    val uriHandler = LocalUriHandler.current
    val segments = remember(text) { splitMarkdownTables(text) }
    Column(modifier = modifier) {
        segments.forEach { segment ->
            when (segment) {
                is MarkdownSegment.Text -> MarkdownTextSegment(segment.value, color, onLongPress)
                is MarkdownSegment.Table -> MarkdownTableView(segment.value, color)
            }
        }
    }
}

@Composable
internal fun WebDigestReaderDialog(
    title: String,
    body: String,
    sourceUrls: List<String>,
    onDismiss: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val sources = sourceUrls.filter { it.startsWith("https://", ignoreCase = true) }.distinct()

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.9f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(12.dp))
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MarkdownText(
                        text = body,
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (sources.isNotEmpty()) {
                        Text("Sources", style = MaterialTheme.typography.titleSmall)
                        sources.forEachIndexed { index, url ->
                            TextButton(onClick = { uriHandler.openUri(url) }) {
                                Text("Ouvrir la source ${index + 1}")
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("Fermer") }
                }
            }
        }
    }
}

@Composable
private fun MarkdownTextSegment(text: String, color: Color, onLongPress: (() -> Unit)?) {
    val uriHandler = LocalUriHandler.current
    val rendered = remember(text) { renderSafeMarkdown(text) }
    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = rendered,
        modifier = Modifier.pointerInput(rendered, onLongPress) {
            detectTapGestures(
                onTap = { offset ->
                    layoutResult?.let { layout ->
                        val index = layout.getOffsetForPosition(offset)
                        rendered.getStringAnnotations("url", index, index)
                            .firstOrNull()
                            ?.item
                            ?.let { url -> runCatching { uriHandler.openUri(url) } }
                    }
                },
                onLongPress = { onLongPress?.invoke() }
            )
        },
        style = MaterialTheme.typography.bodyLarge.copy(color = color, lineHeight = 24.sp),
        onTextLayout = { layoutResult = it }
    )
}

@Composable
private fun MarkdownTableView(table: MarkdownTable, color: Color) {
    if (table.rows.isEmpty()) return
    val columnCount = table.rows.maxOf { it.size }
    val rows = table.rows.map { it + List(columnCount - it.size) { "" } }
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            .horizontalScroll(rememberScrollState())
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)))
    ) {
        rows.forEachIndexed { rowIndex, row ->
            Row(
                modifier = Modifier.background(
                    if (rowIndex == 0) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                    else Color.Transparent
                )
            ) {
                row.forEach { cell ->
                    Text(
                        text = cell,
                        color = color,
                        fontWeight = if (rowIndex == 0) FontWeight.SemiBold else FontWeight.Normal,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.widthIn(min = 92.dp, max = 280.dp)
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
            }
            if (rowIndex < rows.lastIndex) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            }
        }
    }
}

@Composable
fun TypewriterText(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, onComplete: () -> Unit = {}) {
    var displayedText by remember { mutableStateOf("") }
    LaunchedEffect(text) {
        displayedText = ""
        if (text.length <= 800) {
            text.forEachIndexed { index, _ ->
                ensureActive()
                displayedText = text.substring(0, index + 1)
                delay(15.milliseconds)
            }
        } else {
            // Message long : blocs de 200 caractères, jamais 2 minutes
            // d'animation ; onComplete (markAsRead) n'est plus retardé.
            var shown = 0
            while (shown < text.length) {
                ensureActive()
                shown = (shown + 200).coerceAtMost(text.length)
                displayedText = text.substring(0, shown)
                delay(15.milliseconds)
            }
        }
        onComplete()
    }
    Text(text = displayedText, modifier = modifier, color = color, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal)
}
