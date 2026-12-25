package com.axonys.ai.ui.components

import android.content.ContentValues
import android.content.Context
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.provider.MediaStore
import android.graphics.pdf.PdfRenderer
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.core.content.FileProvider
import com.axonys.ai.GeneratedFile
import com.axonys.ai.parseGeneratedFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlinx.coroutines.withContext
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.window.DialogProperties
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
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, color.copy(alpha = 0.3f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(language ?: "Code", fontSize = 10.sp, color = color.copy(alpha = 0.7f), fontWeight = FontWeight.Bold)
                IconButton(onClick = { kotlinx.coroutines.GlobalScope.launch(Dispatchers.Main) { clipboard.setText(AnnotatedString(code.trim())) } }, modifier = Modifier.size(24.dp)) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = "Copier le code",
                        tint = color.copy(alpha = 0.7f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Box(modifier = Modifier.horizontalScroll(rememberScrollState())) { Text(text = code.trim(), color = MaterialTheme.colorScheme.onSurface, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp) }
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
    fileResult: String? = null,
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
        fileResult?.let { GeneratedFileCard(it, color) }
    }
}

private fun parseCsvRows(text: String): List<List<String>> {
    val delimiter = if ((text.lineSequence().firstOrNull() ?: "").count { it == ';' } >
        (text.lineSequence().firstOrNull() ?: "").count { it == ',' }
    ) ';' else ','
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val field = StringBuilder()
    var inQuotes = false
    var index = 0
    fun endField() {
        row.add(field.toString())
        field.clear()
    }
    fun endRow() {
        endField()
        rows.add(row)
        row = mutableListOf()
    }
    while (index < text.length) {
        val ch = text[index]
        if (inQuotes) {
            if (ch == '"') {
                if (index + 1 < text.length && text[index + 1] == '"') {
                    field.append('"')
                    index++
                } else {
                    inQuotes = false
                }
            } else {
                field.append(ch)
            }
        } else when (ch) {
            '"' -> if (field.isEmpty()) inQuotes = true else field.append(ch)
            delimiter -> endField()
            '\n' -> endRow()
            '\r' -> if (index + 1 >= text.length || text[index + 1] != '\n') endRow()
            else -> field.append(ch)
        }
        index++
    }
    if (field.isNotEmpty() || row.isNotEmpty()) endRow()
    return rows.filter { cells -> cells.any { it.isNotBlank() } }
}

private fun parseXlsxRows(bytes: ByteArray): List<List<String>> {
    var sharedStrings: List<String> = emptyList()
    var sheetXml: String? = null
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        var entry = zip.nextEntry
        while (entry != null) {
            val content = zip.readBytes().toString(Charsets.UTF_8)
            when (entry.name) {
                "xl/sharedStrings.xml" -> sharedStrings =
                    Regex("<t[^>]*>([^<]*)</t>").findAll(content)
                        .map { unescapeXml(it.groupValues[1]) }.toList()
                "xl/worksheets/sheet1.xml" -> sheetXml = content
            }
            entry = zip.nextEntry
        }
    }
    val sheet = sheetXml ?: return emptyList()
    return Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet).map { rowMatch: MatchResult ->
        Regex("<c([^>]*)>(.*?)</c>", RegexOption.DOT_MATCHES_ALL).findAll(rowMatch.groupValues[1])
            .map { cellMatch: MatchResult ->
                val attrs = cellMatch.groupValues[1]
                val body = cellMatch.groupValues[2]
                val valueMatch = Regex("<v>([^<]*)</v>").find(body)
                    ?: Regex("<t[^>]*>([^<]*)</t>").find(body)
                val raw = valueMatch?.groupValues?.get(1)?.let { unescapeXml(it) } ?: ""
                when {
                    attrs.contains("t=\"s\"") ->
                        raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: raw
                    attrs.contains("s=\"1\"") -> excelSerialToIsoDate(raw) ?: raw
                    else -> raw
                }
            }.toList()
    }.toList()
}

private fun unescapeXml(value: String): String = value
    .replace("&lt;", "<").replace("&gt;", ">")
    .replace("&quot;", "\"").replace("&apos;", "'")
    .replace("&amp;", "&")

private fun excelSerialToIsoDate(raw: String): String? {
    val serial = raw.toDoubleOrNull() ?: return null
    val epoch = java.time.LocalDate.of(1899, 12, 30)
    return epoch.plusDays(serial.toLong()).toString()
}

private fun downloadToDownloads(
    context: android.content.Context,
    file: GeneratedFile,
    payload: ByteArray
): Boolean {
    val resolver = context.contentResolver
    val existing = mutableSetOf<String>()
    resolver.query(
        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null
    )?.use { cursor ->
        val nameIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
        while (cursor.moveToNext()) {
            if (nameIndex >= 0) cursor.getString(nameIndex)?.let { existing.add(it) }
        }
    }
    var displayName = file.filename
    if (displayName in existing) {
        val base = file.filename.substringBeforeLast('.', file.filename)
        val ext = file.filename.substringAfterLast('.', "")
        var counter = 1
        do {
            displayName = if (ext.isBlank()) "$base ($counter)" else "$base ($counter).$ext"
            counter++
        } while (displayName in existing)
    }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, file.contentType)
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
    val written: Boolean = runCatching {
        val stream = resolver.openOutputStream(uri) ?: return false
        stream.use { it.write(payload) }
        true
    }.getOrDefault(false)
    if (!written) return false
    val doneValues = ContentValues().apply {
        put(MediaStore.MediaColumns.IS_PENDING, 0)
    }
    resolver.update(uri, doneValues, null, null)
    return true
}

/**
 * Grille des options d'avatar générées dans la conversation (Phase 1) :
 * quatre miniatures, un tap active immédiatement l'option touchée — même
 * geste explicite que l'onglet Identité (recette 15/12 : passer par le
 * tour de chat suivant perdait l'identifiant, les résultats d'outils
 * n'étant pas persistés dans l'historique).
 */
@Composable
internal fun AvatarOptionsCard(
    avatarOptionsJson: String,
    bytesById: Map<String, ByteArray>,
    onLoadOption: (String) -> Unit,
    onChoose: (Int, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val ids = remember(avatarOptionsJson) {
        runCatching {
            com.google.gson.Gson().fromJson(
                avatarOptionsJson,
                object : com.google.gson.reflect.TypeToken<List<String>>() {}.type
            ) as List<String>
        }.getOrNull().orEmpty().filter { it.isNotBlank() }.take(4)
    }
    if (ids.isEmpty()) return
    LaunchedEffect(ids) { ids.forEach(onLoadOption) }
    var selected by remember(avatarOptionsJson) { mutableIntStateOf(-1) }
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            "Voici tes options — touche celle que tu préfères.",
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(Modifier.height(8.dp))
        ids.chunked(2).forEachIndexed { rowIndex, rowIds ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                rowIds.forEachIndexed { colIndex, artifactId ->
                    val index = rowIndex * 2 + colIndex
                    val bytes = bytesById[artifactId]
                    Column(modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .border(
                                    if (selected == index) 2.dp else 1.dp,
                                    if (selected == index) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    selected = index
                                    onChoose(index, artifactId)
                                }
                                .semantics {
                                    contentDescription = "Choisir l'avatar option ${index + 1}"
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (bytes != null) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(bytes)
                                        .size(600)
                                        .crossfade(false)
                                        .build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Text(
                                    "Option ${index + 1}",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Option ${index + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )
                    }
                }
                repeat(2 - rowIds.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * Texte d'un DOCX généré pour l'aperçu dans l'app (Phase 2) : lit
 * `word/document.xml` dans le zip, borné en taille (anti zip-bomb),
 * paragraphes `w:p` en lignes, entités XML décodées. Null si illisible.
 */
internal fun extractDocxText(bytes: ByteArray, maxXmlBytes: Int = 2_000_000): String? {
    if (bytes.isEmpty() || maxXmlBytes <= 0) return null
    return runCatching {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            var xml: String? = null
            while (entry != null && xml == null) {
                if (entry.name == "word/document.xml") {
                    val buffer = ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = zip.read(chunk)
                        if (read < 0) break
                        total += read
                        if (total > maxXmlBytes) return@runCatching null
                        buffer.write(chunk, 0, read)
                    }
                    xml = buffer.toString(Charsets.UTF_8.name())
                }
                entry = zip.nextEntry
            }
            xml?.let { docxXmlToText(it) }
        }
    }.getOrNull()
}

private fun docxXmlToText(xml: String): String {
    val withBreaks = xml
        .replace("</w:p>", "\n")
        .replace("<w:tab/>", " ")
        .replace("<w:tab />", " ")
        .replace("<w:br/>", "\n")
        .replace("<w:br />", "\n")
    val noTags = withBreaks.replace(Regex("<[^>]+>"), "")
    val decoded = noTags
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
    return decoded.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
}

@Composable
internal fun GeneratedFileCard(fileResultJson: String, color: Color) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var retryKey by remember(fileResultJson) { mutableIntStateOf(0) }
    val file = remember(fileResultJson, retryKey) { parseGeneratedFile(fileResultJson) }

    if (file == null) {
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .fillMaxWidth()
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        "Fichier illisible",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Text(
                        "L’artefact reçu est invalide ou trop volumineux pour être affiché.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { retryKey++ },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Réessayer") }
                }
            }
        }
        return
    }

    var bytes by remember(fileResultJson, retryKey) { mutableStateOf<ByteArray?>(null) }
    var decodeFinished by remember(fileResultJson, retryKey) { mutableStateOf(false) }
    var showViewer by remember(fileResultJson) { mutableStateOf(false) }
    var pdfBitmap by remember(fileResultJson) {
        mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    }
    var pdfPage by remember(fileResultJson) { mutableIntStateOf(0) }
    var pdfPageCount by remember(fileResultJson) { mutableIntStateOf(0) }
    var pdfFailed by remember(fileResultJson) { mutableStateOf(false) }

    LaunchedEffect(fileResultJson, retryKey) {
        val decoded = withContext(Dispatchers.IO) {
            try {
                Base64.decode(file.dataB64, Base64.DEFAULT)
                    .takeIf { it.size == file.sizeBytes }
            } catch (e: Exception) {
                null
            }
        }
        bytes = decoded
        decodeFinished = true
    }

    fun digestOf(): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(fileResultJson.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
        .take(16)

    fun writeCacheFile(payload: ByteArray): File {
        val rootDir = File(context.cacheDir, "generated_files").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
        rootDir.listFiles()?.forEach { entry ->
            if (entry.lastModified() < cutoff) entry.deleteRecursively()
        }
        val dir = File(rootDir, digestOf()).apply { mkdirs() }
        return File(dir, file.filename).apply { writeBytes(payload) }
    }

    var pendingDownloadBytes by remember { mutableStateOf<ByteArray?>(null) }
    // Retour inline des actions fichier (audit UI v14) : fini les Toasts
    // éphémères sans action — erreur visible avec Réessayer sur la carte.
    var actionNotice by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var lastFailedAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    // Holder du lanceur « choisir un emplacement » : permet au téléchargement
    // direct (déclaré plus bas) et à son Réessayer de le relancer sans cycle.
    var pickerLauncher by remember {
        mutableStateOf<androidx.activity.result.ActivityResultLauncher<String>?>(null)
    }
    // Sans ActivityResultRegistryOwner (snapshots Paparazzi hors activité),
    // pas de launcher : le repli « choisir un emplacement » est simplement
    // indisponible, le téléchargement direct reste la voie normale.
    val createDocumentLauncher =
        if (LocalActivityResultRegistryOwner.current != null) {
            rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val payload = pendingDownloadBytes
        pendingDownloadBytes = null
        if (uri != null && payload != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(payload) }
                    true
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    if (ok) {
                        actionNotice = "Fichier téléchargé."
                        actionError = null
                        lastFailedAction = null
                    } else {
                        actionError = "Téléchargement impossible."
                        lastFailedAction = {
                            pendingDownloadBytes = payload
                            pickerLauncher?.launch(file.filename)
                        }
                    }
                }
            }
        }
        }
        } else {
            null
        }
    LaunchedEffect(createDocumentLauncher) { pickerLauncher = createDocumentLauncher }

    fun downloadDirectly(payload: ByteArray) {
        scope.launch(Dispatchers.IO) {
            val ok = runCatching {
                downloadToDownloads(context, file, payload)
            }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                if (ok) {
                    actionNotice = "Téléchargé dans Téléchargements · ${file.filename}"
                    actionError = null
                    lastFailedAction = null
                } else if (pickerLauncher != null) {
                    pendingDownloadBytes = payload
                    pickerLauncher?.launch(file.filename)
                } else {
                    actionError = "Téléchargement impossible ici."
                    lastFailedAction = { downloadDirectly(payload) }
                }
            }
        }
    }

    fun shareDirectly(payload: ByteArray) {
        scope.launch(Dispatchers.IO) {
            try {
                val out = writeCacheFile(payload)
                val uri = FileProvider.getUriForFile(
                    context, "${context.packageName}.fileprovider", out
                )
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = file.contentType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newUri(context.contentResolver, "Fichier généré", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                withContext(Dispatchers.Main) {
                    context.startActivity(Intent.createChooser(send, "Envoyer le fichier"))
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    actionError = "Impossible de partager ce fichier."
                    lastFailedAction = { shareDirectly(payload) }
                }
            }
        }
    }

    fun openDirectly(payload: ByteArray) {
        scope.launch(Dispatchers.IO) {
            try {
                val out = writeCacheFile(payload)
                val uri = FileProvider.getUriForFile(
                    context, "${context.packageName}.fileprovider", out
                )
                val view = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, file.contentType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                withContext(Dispatchers.Main) {
                    context.startActivity(Intent.createChooser(view, "Ouvrir avec"))
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    actionError = "Aucune application pour ouvrir ce fichier."
                    lastFailedAction = { openDirectly(payload) }
                }
            }
        }
    }

    LaunchedEffect(fileResultJson, showViewer, bytes, pdfPage, retryKey) {
        val currentBytes = bytes
        if (showViewer && file.extension == "pdf" && currentBytes != null) {
            val rendered = withContext(Dispatchers.IO) {
                try {
                    val dir = File(File(context.cacheDir, "generated_files"), digestOf())
                        .apply { mkdirs() }
                    val pdfFile = File(dir, "preview.pdf")
                    pdfFile.writeBytes(currentBytes)
                    ParcelFileDescriptor.open(
                        pdfFile, ParcelFileDescriptor.MODE_READ_ONLY
                    ).use { fd ->
                        PdfRenderer(fd).use { renderer ->
                            val count = renderer.pageCount
                            val pageIndex = pdfPage.coerceIn(0, (count - 1).coerceAtLeast(0))
                            if (count > 0) {
                                renderer.openPage(pageIndex).use { page ->
                                    val width = 900
                                    val height = (page.height * width / page.width).coerceAtLeast(1)
                                    val bitmap = Bitmap.createBitmap(
                                        width, height, Bitmap.Config.ARGB_8888
                                    )
                                    page.render(
                                        bitmap, null, null,
                                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                                    )
                                    bitmap.asImageBitmap() to count
                                }
                            } else {
                                null
                            }
                        }
                    }
                } catch (e: Exception) {
                    null
                }
            }
            if (rendered != null) {
                pdfBitmap = rendered.first
                pdfPageCount = rendered.second
                pdfFailed = false
            } else {
                pdfFailed = true
            }
        }
    }

    val loadError = decodeFinished && bytes == null
    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = when {
                            file.isImage -> Icons.Filled.Image
                            file.isText -> Icons.Filled.Description
                            else -> Icons.Filled.Code
                        },
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(file.filename, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Text(
                            // Type et taille lisibles (audit UI v14) plutôt que
                            // le MIME et l'octet machine.
                            "${file.extension.uppercase()} · " + when {
                                file.sizeBytes >= 1024 * 1024 ->
                                    "%.1f Mo".format(file.sizeBytes / 1024.0 / 1024.0)
                                file.sizeBytes >= 1024 ->
                                    "%.1f Ko".format(file.sizeBytes / 1024.0)
                                else -> "${file.sizeBytes} o"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (loadError) {
                    Text(
                        "Ce fichier n’a pas pu être lu (contenu invalide).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { retryKey++; pdfFailed = false; pdfBitmap = null },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("Réessayer") }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { showViewer = true },
                            
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Consulter")
                        }
                        Button(
                            onClick = { bytes?.let { downloadDirectly(it) } },
                            
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Télécharger") }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { bytes?.let { openDirectly(it) } },
                            
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Ouvrir") }
                        OutlinedButton(
                            onClick = { bytes?.let { shareDirectly(it) } },
                            
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Partager")
                        }
                    }
                    if (actionError != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            actionError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        if (lastFailedAction != null) {
                            TextButton(
                                onClick = {
                                    actionError = null
                                    lastFailedAction?.invoke()
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Réessayer") }
                        }
                    } else if (actionNotice != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            actionNotice!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showViewer) {
        Dialog(
            onDismissRequest = { showViewer = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            file.filename,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { showViewer = false },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("Fermer") }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        val previewBytes = bytes
                        when {
                            loadError -> Column {
                                Text(
                                    "Aperçu impossible : contenu invalide.",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { retryKey++; pdfFailed = false; pdfBitmap = null },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) { Text("Réessayer") }
                            }
                            previewBytes == null -> Text(
                                "Chargement du fichier…",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            file.extension == "pdf" -> {
                                if (pdfFailed) {
                                    Column {
                                        Text(
                                            "PDF illisible ou corrompu.",
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        OutlinedButton(
                                            onClick = { pdfFailed = false; pdfBitmap = null; retryKey++ },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) { Text("Réessayer") }
                                    }
                                } else if (pdfBitmap != null) {
                                    ZoomableBitmap(pdfBitmap!!, "Page du PDF")
                                } else {
                                    Text(
                                        "Rendu de la page en cours…",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                            file.isImage && file.extension != "svg" -> {
                                var zoomScale by remember(fileResultJson) { mutableFloatStateOf(1f) }
                                var zoomOffset by remember(fileResultJson) {
                                    mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
                                }
                                val transformState = rememberTransformableState { zoomChange, panChange, _ ->
                                    zoomScale = (zoomScale * zoomChange).coerceIn(1f, 5f)
                                    zoomOffset += panChange
                                }
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(previewBytes)
                                        .size(1200)
                                        .crossfade(false)
                                        .build(),
                                    contentDescription = "Aperçu du fichier",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .transformable(transformState)
                                        .graphicsLayer {
                                            scaleX = zoomScale
                                            scaleY = zoomScale
                                            translationX = zoomOffset.x
                                            translationY = zoomOffset.y
                                        },
                                    contentScale = ContentScale.Fit
                                )
                            }
                            file.extension == "xlsx" -> GeneratedTablePreview(previewBytes, isXlsx = true)
                            file.extension == "csv" -> GeneratedTablePreview(previewBytes, isXlsx = false)
                            file.extension == "md" -> Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            ) {
                                MarkdownText(
                                    String(previewBytes, Charsets.UTF_8).take(100_000),
                                    Modifier,
                                    color
                                )
                            }
                            file.extension == "docx" -> {
                                val docxText = remember(previewBytes) { extractDocxText(previewBytes) }
                                if (docxText.isNullOrBlank()) {
                                    Text(
                                        "Aperçu du texte impossible pour ce document — " +
                                            "utilise Ouvrir ou Partager pour l’ouvrir dans une autre application.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                } else {
                                    SelectionContainer {
                                        Text(
                                            text = docxText.take(100_000),
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                                        )
                                    }
                                }
                            }
                            file.isText || file.extension == "svg" -> SelectionContainer {
                                Text(
                                    text = String(previewBytes, Charsets.UTF_8).take(100_000),
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                                )
                            }
                            else -> Text(
                                "Aperçu non disponible pour ce type de fichier — " +
                                    "utilise Ouvrir ou Partager pour l’ouvrir dans une autre application.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    if (file.extension == "pdf" && pdfPageCount > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                        ) {
                            OutlinedButton(
                                onClick = { pdfPage = (pdfPage - 1).coerceAtLeast(0) },
                                enabled = pdfPage > 0,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Précédente") }
                            Text(
                                "Page ${pdfPage + 1} / $pdfPageCount",
                                style = MaterialTheme.typography.labelLarge
                            )
                            OutlinedButton(
                                onClick = { pdfPage = (pdfPage + 1).coerceAtMost(pdfPageCount - 1) },
                                enabled = pdfPage < pdfPageCount - 1,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Suivante") }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(16.dp)
                    ) {
                        Button(
                            onClick = { bytes?.let { downloadDirectly(it) } },
                            enabled = bytes != null,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Télécharger") }
                        OutlinedButton(
                            onClick = { bytes?.let { openDirectly(it) } },
                            enabled = bytes != null,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Ouvrir") }
                        OutlinedButton(
                            onClick = { bytes?.let { shareDirectly(it) } },
                            enabled = bytes != null,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Partager") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableBitmap(bitmap: androidx.compose.ui.graphics.ImageBitmap, description: String) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val state = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 5f)
        offset += panChange
    }
    Image(
        bitmap = bitmap,
        contentDescription = description,
        modifier = Modifier
            .fillMaxWidth()
            .transformable(state)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        contentScale = ContentScale.Fit
    )
}

@Composable
private fun GeneratedTablePreview(bytes: ByteArray, isXlsx: Boolean) {
    var rows by remember(bytes, isXlsx) { mutableStateOf<List<List<String>>?>(null) }
    var failed by remember(bytes, isXlsx) { mutableStateOf(false) }
    LaunchedEffect(bytes, isXlsx) {
        val parsed = withContext(Dispatchers.IO) {
            runCatching {
                if (isXlsx) parseXlsxRows(bytes)
                else parseCsvRows(String(bytes, Charsets.UTF_8))
            }.getOrNull()
        }
        rows = parsed
        failed = parsed == null
    }
    when {
        failed -> Text(
            "Tableau illisible.",
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium
        )
        rows == null -> Text("Chargement du tableau…", style = MaterialTheme.typography.bodyMedium)
        rows!!.isEmpty() -> Text("Tableau vide.", style = MaterialTheme.typography.bodyMedium)
        else -> {
            val allRows = rows!!
            val horizontalScroll = rememberScrollState()
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Column(Modifier.horizontalScroll(horizontalScroll)) {
                    allRows.take(200).forEachIndexed { rowIndex, row ->
                        Row {
                            row.take(12).forEach { cell ->
                                Box(
                                    modifier = Modifier
                                        .widthIn(min = 96.dp, max = 240.dp)
                                        .background(
                                            if (rowIndex == 0) {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            } else {
                                                MaterialTheme.colorScheme.surface
                                            }
                                        )
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                        .padding(8.dp)
                                ) {
                                    Text(
                                        cell,
                                        style = if (rowIndex == 0) {
                                            MaterialTheme.typography.labelLarge
                                        } else {
                                            MaterialTheme.typography.bodySmall
                                        },
                                        maxLines = 3
                                    )
                                }
                            }
                        }
                    }
                }
                if (allRows.size > 200) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "… ${allRows.size - 200} ligne(s) supplémentaire(s) non affichée(s).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
