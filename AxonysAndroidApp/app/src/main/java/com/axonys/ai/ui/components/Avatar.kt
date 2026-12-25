package com.axonys.ai.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.Settings
import android.util.Log
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import kotlinx.coroutines.delay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.axonys.ai.IdentityProfileItem
import kotlin.math.cos
import kotlin.math.sin

/** Palette d'un avatar prédéfini : corps, accent, accessoire. */
private data class PresetPalette(val body: Color, val bodyDark: Color, val accent: Color)

private fun presetPalette(preset: String): PresetPalette = when (preset) {
    "bibo" -> PresetPalette(Color(0xFF14B8A6), Color(0xFF0F766E), Color(0xFF99F6E4))
    "zephyr" -> PresetPalette(Color(0xFF3B82F6), Color(0xFF1D4ED8), Color(0xFFBFDBFE))
    "miette" -> PresetPalette(Color(0xFFF59E0B), Color(0xFFB45309), Color(0xFF22C55E))
    "felix" -> PresetPalette(Color(0xFFEA580C), Color(0xFF9A3412), Color(0xFFFFEDD5))
    "brume" -> PresetPalette(Color(0xFF7C3AED), Color(0xFF5B21B6), Color(0xFFEDE9FE))
    else -> PresetPalette(Color(0xFF8B5CF6), Color(0xFF6D28D9), Color(0xFFDDD6FE)) // nova
}

private fun presenceRingColor(presence: AvatarPresenceState, fallback: Color): Color =
    when (presence) {
        AvatarPresenceState.ERROR -> Color(0xFFEF4444)
        AvatarPresenceState.WAITING_DECISION -> Color(0xFFF59E0B)
        AvatarPresenceState.LISTENING -> Color(0xFFEF4444)
        AvatarPresenceState.ACTION -> Color(0xFF8B5CF6)
        AvatarPresenceState.THINKING -> fallback
        AvatarPresenceState.SPEAKING -> Color(0xFF10B981)
        AvatarPresenceState.PAUSED -> Color(0xFF6B7280)
        AvatarPresenceState.OBSERVATION -> Color(0xFF14B8A6)
        AvatarPresenceState.IDLE -> fallback.copy(alpha = 0.55f)
    }

/**
 * Échantillonne le bitmap sur une grille bornée (au plus ~24×24 lectures)
 * et applique [isVisuallyEmptyAvatarPixels] : une vraie image d'avatar a
 * des pixels variés, une image ratée est transparente ou unie.
 */
internal fun Bitmap.isVisuallyEmptyAvatar(): Boolean {
    if (width <= 0 || height <= 0) return true
    val stepX = maxOf(1, width / 24)
    val stepY = maxOf(1, height / 24)
    val pixels = mutableListOf<Int>()
    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            pixels += getPixel(x, y)
            x += stepX
        }
        y += stepY
    }
    return isVisuallyEmptyAvatarPixels(pixels.toIntArray())
}

/**
 * Décode un asset à la taille d'affichage (phase 2 du contrôle v21) : une
 * pastille de 40 dp n'a pas besoin des 512×512 source, et une grille de
 * presets ne doit pas multiplier les bitmaps pleine résolution.
 */
private fun decodeAssetAtSize(
    context: android.content.Context,
    assetPath: String,
    targetPx: Int
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = avatarDecodeSampleSize(
            maxOf(bounds.outWidth, bounds.outHeight), targetPx
        )
    }
    return context.assets.open(assetPath).use {
        BitmapFactory.decodeStream(it, null, options)
    }
}

/** Même décodage borné pour une image générée reçue en octets. */
internal fun decodeBytesAtSize(bytes: ByteArray, targetPx: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = avatarDecodeSampleSize(
            maxOf(bounds.outWidth, bounds.outHeight), targetPx
        )
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

/** Cache borné des images publiques embarquées, partagé entre les surfaces. */
private object PresetMediaCache {
    val images = object : android.util.LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private var names: Pair<List<String>, List<String>>? = null
    private var previews: Set<String>? = null
    @Synchronized fun assetNames(context: android.content.Context): Pair<List<String>, List<String>> {
        return names ?: (context.assets.list("presets").orEmpty().toList() to
            context.assets.list("videos").orEmpty().toList()).also { names = it }
    }
    @Synchronized fun previewNames(context: android.content.Context): Set<String> {
        return previews ?: context.assets.list("videos/preview").orEmpty().toSet().also { previews = it }
    }
}

private data class PresetMedia(val image: Bitmap?, val video: String?)

/** Paliers de décodage stables pendant les changements de taille animés. */
internal fun avatarDecodeBucket(targetPx: Int): Int =
    listOf(64, 128, 256, 512, 1024).firstOrNull { it >= targetPx } ?: targetPx

@Composable
private fun rememberPresetMedia(preset: String, kind: String, targetPx: Int, enabled: Boolean): PresetMedia {
    val context = LocalContext.current.applicationContext
    return key(preset, kind, targetPx, enabled) {
        val media by produceState(PresetMedia(null, null)) {
            if (enabled) {
                value = withContext(Dispatchers.IO) {
                    runCatching {
                        val (stills, videos) = PresetMediaCache.assetNames(context)
                        val file = presetStillAssetFor(preset, kind, stills)
                        val cacheKey = "$file:$targetPx"
                        val image = if (file == null) null else {
                            PresetMediaCache.images.get(cacheKey) ?: decodeAssetAtSize(
                                context, "presets/$file", targetPx
                            )?.takeUnless { it.isVisuallyEmptyAvatar() }?.also {
                                PresetMediaCache.images.put(cacheKey, it)
                            }
                        }
                        val video = if (image != null) {
                            presetVideoAssetFor(preset, kind, videos)
                                ?: if (kind == "observation" && file == "$preset.jpg") {
                                    presetVideoAssetFor(preset, "idle", videos)
                                } else null
                        } else null
                        val playable = if (video != null && targetPx <= 512 &&
                            video in PresetMediaCache.previewNames(context)) "preview/$video" else video
                        PresetMedia(image, playable)
                    }.getOrDefault(PresetMedia(null, null))
                }
            }
        }
        media
    }
}

/**
 * Avatar de l'assistant : image générée du compte si elle est chargée, sinon
 * personnage prédéfini dessiné (6 silhouettes), toujours animé par l'état de
 * présence (yeux, bouche, satellites en réflexion/action). C'est la surface
 * « avatar comme chez Muse » d'Axonys, sans asset extérieur.
 */
@Composable
fun AxonysAvatar(
    identity: IdentityProfileItem?,
    presence: AvatarPresenceState,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    bitmapBytes: ByteArray? = null,
    // Grille de choix : un seul candidat sélectionné joue sa boucle, les
    // autres restent en image fixe animée (un décodeur par grille, pas six).
    allowVideo: Boolean = true
) {
    val preset = identity?.avatar_preset?.takeIf { it.isNotBlank() } ?: "nova"
    val palette = presetPalette(preset)
    val ringColor = presenceRingColor(presence, MaterialTheme.colorScheme.primary)
    // Phase 1 : animations système réduites = avatar figé. Lecture
    // partagée depuis la Phase 9 (helper unique du design system).
    val reduceMotion = rememberReduceMotion()
    val animated = !reduceMotion && (presence == AvatarPresenceState.THINKING ||
        presence == AvatarPresenceState.ACTION ||
        presence == AvatarPresenceState.SPEAKING ||
        presence == AvatarPresenceState.LISTENING ||
        presence == AvatarPresenceState.WAITING_DECISION ||
        presence == AvatarPresenceState.ERROR)
    val transition = rememberInfiniteTransition(label = "avatar")
    val phase by transition.animateFloat(
        0f,
        (2f * Math.PI).toFloat(),
        infiniteRepeatable(
            androidx.compose.animation.core.tween(
                if (animated) 1600 else 6000,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )
    val phaseValue = if (reduceMotion) 0f else phase
    val pulse by transition.animateFloat(
        1f,
        if (presence == AvatarPresenceState.SPEAKING) 1.05f else 1.02f,
        infiniteRepeatable(
            androidx.compose.animation.core.tween(700),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    // Décodage borné à la taille réellement affichée (phase 2) : une image
    // générée 1024 px dans une pastille de 28 dp ne doit pas occuper 4 Mo.
    val targetPx = avatarDecodeBucket(with(LocalDensity.current) { size.roundToPx() })
    val decoded = key(bitmapBytes, targetPx) {
        produceState<Pair<Boolean, Bitmap?>>(false to null) {
            value = true to withContext(Dispatchers.IO) {
                bitmapBytes?.let { runCatching { decodeBytesAtSize(it, targetPx) }.getOrNull() }
            }
        }.value
    }
    val decodedBitmap = decoded.second
    // Phase 0 : une image décodée mais visuellement vide (transparente ou
    // bloc uni) ne doit jamais masquer le prédéfini en silence.
    val bitmap = remember(decodedBitmap) {
        decodedBitmap
            ?.takeUnless { it.isVisuallyEmptyAvatar() }
            ?.asImageBitmap()
    }
    val generatedUnusable = bitmapBytes != null && decoded.first && bitmap == null
    // Boucle vidéo du preset (assets/videos, générée une fois, 720×720,
    // 30 img/s, ~0,05 $ le clip 720p) : idle = repos, working = travail de
    // fond. Fichiers versionnés `{preset}-{état}-v{N}.mp4` (jamais écrasés,
    // la version la plus haute gagne) ; absente = image fixe + animations
    // code ci-dessous (repli documenté du prompt avatar ultra précis).
    val videoKind = presetVideoKindFor(presence)
    // Garde de taille (phase 2) : aucun décodeur sous 40 dp, et la grille
    // de choix ne joue que le candidat sélectionné.
    val videoAllowed = allowVideo && avatarVideoAllowedForSize(size.value)
    // Presets IA embarqués (lot avatar v20+) : personnages finis générés
    // une fois, livrés dans l'APK. Priorité d'affichage : image générée du
    // compte, puis preset IA, puis dessin Canvas en repli technique.
    val media = rememberPresetMedia(preset, videoKind, targetPx, bitmapBytes == null || generatedUnusable)
    val presetBitmap = remember(media.image) { media.image?.asImageBitmap() }
    val videoAsset = media.video.takeIf { videoAllowed }
    Box(
        modifier = modifier
            .size(size)
            .semantics {
                // Phase 7 : TalkBack complet — nom de l'assistant et
                // état de présence sont tous les deux annoncés.
                val name = identity?.displayName?.takeIf { it.isNotBlank() } ?: "Axonys"
                contentDescription = if (generatedUnusable) {
                    avatarGeneratedFallbackLabel(presence)
                } else {
                    "$name : ${avatarPresenceLabel(presence, name)}"
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val displayScale = if (animated) pulse else 1f
        val shownBitmap = bitmap ?: presetBitmap
        if (bitmapBytes != null && !decoded.first) {
            // Une teinte douce occupe la place pendant le décodage, sans barre tournante.
            Box(Modifier.matchParentSize().clip(CircleShape).background(palette.bodyDark.copy(alpha = 0.3f)))
        } else if (videoAsset != null) {
            // L'image fixe reste dessous : si le décodeur ou la surface
            // échoue, on voit le personnage et non un cercle vide.
            if (shownBitmap != null) {
                Image(
                    bitmap = shownBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize().clip(CircleShape)
                )
            }
            // Un seul décodeur actif par avatar, l'image reste visible jusqu'à la première frame.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(CircleShape)
                    .border(2.dp, ringColor, CircleShape)
            ) {
                key(videoAsset) {
                    LoopingPresetVideo(
                        assetPath = "videos/$videoAsset",
                        reduceMotion = reduceMotion || presence == AvatarPresenceState.PAUSED,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        } else if (shownBitmap != null) {
            // Animations d'état en boucle sur image (lot avatar v20+) : le
            // mouvement REJOUE tant que l'état dure — bob rythmé au travail
            // (ACTION), balancement en attente, secousse courte en erreur,
            // silence visuel en pause (désaturation). Phase figée (sin 0)
            // quand les animations système sont réduites.
            val bobPx = with(androidx.compose.ui.platform.LocalDensity.current) {
                val amplitude = when (presence) {
                    AvatarPresenceState.ACTION -> size.value * 0.045f
                    AvatarPresenceState.SPEAKING -> size.value * 0.022f
                    AvatarPresenceState.WAITING_DECISION -> size.value * 0.03f
                    AvatarPresenceState.THINKING -> size.value * 0.02f
                    AvatarPresenceState.LISTENING -> size.value * 0.015f
                    else -> 0f
                }
                val frequency = when (presence) {
                    AvatarPresenceState.ACTION -> 3f
                    AvatarPresenceState.SPEAKING -> 2f
                    else -> 1f
                }
                (sin(phaseValue * frequency) * amplitude).dp.toPx()
            }
            val rockDegrees = when (presence) {
                AvatarPresenceState.ACTION -> sin(phaseValue * 2f) * 2.5f
                AvatarPresenceState.THINKING -> sin(phaseValue) * 2f
                AvatarPresenceState.WAITING_DECISION -> sin(phaseValue) * 3f
                AvatarPresenceState.ERROR -> sin(phaseValue * 6f) * 1.2f
                else -> 0f
            }
            Image(
                bitmap = shownBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = if (presence == AvatarPresenceState.PAUSED) {
                    ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.15f) })
                } else {
                    null
                },
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = displayScale
                        scaleY = displayScale
                        translationY = bobPx
                        rotationZ = rockDegrees
                    }
                    .clip(CircleShape)
                    .border(2.dp, ringColor, CircleShape)
            )
            // Satellites en orbite sur image aussi (réflexion/action) :
            // même langage que le dessin Canvas, par-dessus le cercle.
            if (!reduceMotion &&
                (presence == AvatarPresenceState.THINKING ||
                    presence == AvatarPresenceState.ACTION)) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val w = this.size.width
                    val h = this.size.height
                    val cx = w / 2f
                    val cy = h * 0.54f
                    val orbitR = w * 0.30f * 1.55f
                    listOf(palette.body, Color(0xFF10B981), Color(0xFFF59E0B))
                        .forEachIndexed { index, color ->
                            val angle = phaseValue + index * 2f * Math.PI.toFloat() / 3f
                            drawCircle(
                                color = color.copy(alpha = 0.9f),
                                radius = w * 0.045f,
                                center = Offset(cx + orbitR * cos(angle), cy + orbitR * 0.55f * sin(angle))
                            )
                        }
                }
            }
        } else {
            Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .scale(displayScale)
            ) {
                val w = this.size.width
                val h = this.size.height
                val cx = w / 2f
                val cy = h * 0.54f
                val r = w * 0.30f
                // Satellites en réflexion/action : trois points en orbite.
                if (presence == AvatarPresenceState.THINKING ||
                    presence == AvatarPresenceState.ACTION) {
                    val orbitR = r * 1.55f
                    listOf(palette.body, Color(0xFF10B981), Color(0xFFF59E0B))
                        .forEachIndexed { index, color ->
                            val angle = phaseValue + index * 2f * Math.PI.toFloat() / 3f
                            drawCircle(
                                color = color.copy(alpha = 0.9f),
                                radius = w * 0.045f,
                                center = Offset(cx + orbitR * cos(angle), cy + orbitR * 0.55f * sin(angle))
                            )
                        }
                }
                // Corps selon le prédéfini.
                when (preset) {
                    "bibo" -> {
                        // Petit robot : corps arrondi + antenne.
                        drawRoundRect(
                            color = palette.body,
                            topLeft = Offset(cx - r * 0.95f, cy - r * 0.80f),
                            size = Size(r * 1.9f, r * 1.65f),
                            cornerRadius = CornerRadius(r * 0.55f, r * 0.55f)
                        )
                        drawLine(
                            color = palette.bodyDark,
                            start = Offset(cx, cy - r * 0.80f),
                            end = Offset(cx, cy - r * 1.25f),
                            strokeWidth = w * 0.045f
                        )
                        drawCircle(palette.accent, w * 0.075f, Offset(cx, cy - r * 1.32f))
                        // Écouteurs latéraux + lumière de poitrine.
                        listOf(-1f, 1f).forEach { side ->
                            drawRoundRect(
                                color = palette.accent,
                                topLeft = Offset(cx + side * r * 0.82f, cy - r * 0.22f),
                                size = Size(r * 0.26f, r * 0.44f),
                                cornerRadius = CornerRadius(r * 0.12f, r * 0.12f)
                            )
                        }
                        drawCircle(palette.accent, r * 0.13f, Offset(cx, cy + r * 0.52f))
                    }
                    "zephyr" -> {
                        // Goutte d'eau + feuille.
                        val drop = Path().apply {
                            moveTo(cx, cy - r * 1.25f)
                            cubicTo(cx + r * 0.85f, cy - r * 0.15f, cx + r * 0.95f, cy + r * 0.45f, cx, cy + r * 0.95f)
                            cubicTo(cx - r * 0.95f, cy + r * 0.45f, cx - r * 0.85f, cy - r * 0.15f, cx, cy - r * 1.25f)
                            close()
                        }
                        drawPath(drop, palette.body)
                        drawOval(
                            color = palette.accent,
                            topLeft = Offset(cx + r * 0.35f, cy - r * 1.45f),
                            size = Size(r * 0.55f, r * 0.30f)
                        )
                        // Reflet dans la goutte.
                        drawOval(
                            color = Color.White.copy(alpha = 0.28f),
                            topLeft = Offset(cx - r * 0.38f, cy - r * 0.42f),
                            size = Size(r * 0.34f, r * 0.52f)
                        )
                    }
                    "miette" -> {
                        // Pot en terre cuite sous la plante.
                        val pot = Path().apply {
                            moveTo(cx - r * 0.72f, cy + r * 0.52f)
                            lineTo(cx + r * 0.72f, cy + r * 0.52f)
                            lineTo(cx + r * 0.54f, cy + r * 1.28f)
                            lineTo(cx - r * 0.54f, cy + r * 1.28f)
                            close()
                        }
                        drawPath(pot, Color(0xFFC2622D))
                        drawCircle(palette.body, r, Offset(cx, cy))
                        // Pousse : tige + deux feuilles.
                        drawLine(
                            color = palette.accent,
                            start = Offset(cx, cy - r * 0.95f),
                            end = Offset(cx, cy - r * 1.30f),
                            strokeWidth = w * 0.04f
                        )
                        drawOval(
                            color = palette.accent,
                            topLeft = Offset(cx - r * 0.55f, cy - r * 1.45f),
                            size = Size(r * 0.5f, r * 0.28f)
                        )
                        drawOval(
                            color = palette.accent,
                            topLeft = Offset(cx + r * 0.05f, cy - r * 1.55f),
                            size = Size(r * 0.5f, r * 0.28f)
                        )
                    }
                    "felix" -> {
                        // Chat roux : oreilles triangulaires + tête ronde +
                        // moustaches (le visage standard se pose au centre).
                        val ear = Path().apply {
                            moveTo(cx - r * 0.95f, cy - r * 0.45f)
                            lineTo(cx - r * 0.75f, cy - r * 1.35f)
                            lineTo(cx - r * 0.15f, cy - r * 0.70f)
                            close()
                        }
                        drawPath(ear, palette.body)
                        val earR = Path().apply {
                            moveTo(cx + r * 0.95f, cy - r * 0.45f)
                            lineTo(cx + r * 0.75f, cy - r * 1.35f)
                            lineTo(cx + r * 0.15f, cy - r * 0.70f)
                            close()
                        }
                        drawPath(earR, palette.body)
                        // Intérieur d'oreilles rose.
                        listOf(-1f, 1f).forEach { side ->
                            val innerEar = Path().apply {
                                moveTo(cx + side * r * 0.82f, cy - r * 0.72f)
                                lineTo(cx + side * r * 0.58f, cy - r * 1.12f)
                                lineTo(cx + side * r * 0.42f, cy - r * 0.78f)
                                close()
                            }
                            drawPath(innerEar, Color(0xFFF9A8D4))
                        }
                        drawCircle(palette.body, r, Offset(cx, cy))
                        // Petit nez rose (le museau reste dessiné par le visage).
                        drawOval(
                            color = Color(0xFFF472B6),
                            topLeft = Offset(cx - r * 0.09f, cy + r * 0.18f),
                            size = Size(r * 0.18f, r * 0.12f)
                        )
                        // Moustaches : traits fins de part et d'autre du museau.
                        listOf(-1f, 1f).forEach { side ->
                            drawLine(
                                palette.accent.copy(alpha = 0.9f),
                                Offset(cx + side * r * 0.45f, cy + r * 0.30f),
                                Offset(cx + side * r * 1.15f, cy + r * 0.22f),
                                strokeWidth = w * 0.03f
                            )
                            drawLine(
                                palette.accent.copy(alpha = 0.9f),
                                Offset(cx + side * r * 0.45f, cy + r * 0.48f),
                                Offset(cx + side * r * 1.12f, cy + r * 0.55f),
                                strokeWidth = w * 0.03f
                            )
                        }
                    }
                    "brume" -> {
                        // Petit fantôme violet : dôme + jupe ondulée.
                        drawCircle(palette.body, r * 0.85f, Offset(cx, cy - r * 0.25f))
                        drawRect(
                            color = palette.body,
                            topLeft = Offset(cx - r * 0.85f, cy - r * 0.25f),
                            size = Size(r * 1.7f, r * 1.05f)
                        )
                        listOf(-0.57f, 0f, 0.57f).forEach { dx ->
                            drawCircle(
                                palette.body,
                                r * 0.30f,
                                Offset(cx + dx * r, cy + r * 0.80f)
                            )
                        }
                        // Petites étoiles autour du dôme.
                        drawCircle(palette.accent, r * 0.10f, Offset(cx - r * 1.18f, cy - r * 0.95f))
                        drawCircle(palette.accent, r * 0.07f, Offset(cx + r * 1.22f, cy - r * 0.55f))
                    }
                    else -> {
                        // nova : sphère + anneau incliné.
                        drawCircle(palette.body, r, Offset(cx, cy))
                        rotate(-18f, pivot = Offset(cx, cy)) {
                            drawOval(
                                color = palette.accent.copy(alpha = 0.85f),
                                style = Stroke(width = w * 0.035f),
                                topLeft = Offset(cx - r * 1.35f, cy - r * 0.38f),
                                size = Size(r * 2.7f, r * 0.76f)
                            )
                        }
                    }
                }
                // Reflet doux des corps ronds (sphère, tête, plante, robot).
                if (preset != "zephyr" && preset != "brume") {
                    drawOval(
                        color = Color.White.copy(alpha = 0.18f),
                        topLeft = Offset(cx - r * 0.52f, cy - r * 0.62f),
                        size = Size(r * 0.58f, r * 0.32f)
                    )
                }
                // Visage selon l'état de présence.
                val eyeY = cy - r * 0.08f
                val eyeDx = r * 0.36f
                val eyeR = when (presence) {
                    AvatarPresenceState.LISTENING -> r * 0.13f
                    else -> r * 0.095f
                }
                val pupilShift = when (presence) {
                    AvatarPresenceState.THINKING -> Offset(r * 0.07f, -r * 0.07f)
                    AvatarPresenceState.ACTION -> Offset(r * 0.05f, r * 0.03f)
                    else -> Offset.Zero
                }
                if (presence == AvatarPresenceState.ERROR) {
                    listOf(-eyeDx, eyeDx).forEach { dx ->
                        val c = Offset(cx + dx, eyeY)
                        drawLine(Color.White, Offset(c.x - eyeR, c.y - eyeR), Offset(c.x + eyeR, c.y + eyeR), strokeWidth = w * 0.035f)
                        drawLine(Color.White, Offset(c.x + eyeR, c.y - eyeR), Offset(c.x - eyeR, c.y + eyeR), strokeWidth = w * 0.035f)
                    }
                } else if (presence == AvatarPresenceState.PAUSED) {
                    listOf(-eyeDx, eyeDx).forEach { dx ->
                        drawLine(
                            Color.White,
                            Offset(cx + dx - eyeR, eyeY),
                            Offset(cx + dx + eyeR, eyeY),
                            strokeWidth = w * 0.04f
                        )
                    }
                } else {
                    listOf(-eyeDx, eyeDx).forEach { dx ->
                        drawCircle(Color.White, eyeR * 1.5f, Offset(cx + dx, eyeY))
                        drawCircle(
                            Color(0xFF1F2937),
                            eyeR * 0.72f,
                            Offset(cx + dx + pupilShift.x, eyeY + pupilShift.y)
                        )
                    }
                }
                // Bouche / sourire selon l'état.
                val mouthY = cy + r * 0.42f
                when (presence) {
                    AvatarPresenceState.SPEAKING -> drawOval(
                        color = Color(0xFF7C2D12),
                        topLeft = Offset(cx - r * 0.16f, mouthY - r * 0.10f),
                        size = Size(r * 0.32f, r * 0.24f)
                    )
                    AvatarPresenceState.LISTENING -> drawCircle(
                        color = Color(0xFF7C2D12), radius = r * 0.10f, center = Offset(cx, mouthY)
                    )
                    AvatarPresenceState.PAUSED, AvatarPresenceState.ERROR -> drawLine(
                        Color.White.copy(alpha = 0.85f),
                        Offset(cx - r * 0.18f, mouthY),
                        Offset(cx + r * 0.18f, mouthY),
                        strokeWidth = w * 0.03f
                    )
                    else -> drawArc(
                        color = Color.White.copy(alpha = 0.9f),
                        startAngle = 15f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(cx - r * 0.30f, mouthY - r * 0.28f),
                        size = Size(r * 0.60f, r * 0.45f),
                        style = Stroke(width = w * 0.035f)
                    )
                }
                // Joues (sauf erreur/pause).
                if (presence != AvatarPresenceState.ERROR &&
                    presence != AvatarPresenceState.PAUSED) {
                    drawCircle(Color(0xFFF9A8D4).copy(alpha = 0.55f), r * 0.16f, Offset(cx - eyeDx - r * 0.30f, cy + r * 0.28f))
                    drawCircle(Color(0xFFF9A8D4).copy(alpha = 0.55f), r * 0.16f, Offset(cx + eyeDx + r * 0.30f, cy + r * 0.28f))
                }
            }
        }
        // Anneau d'état (image générée ou preset IA) ou halo discret (Canvas).
        if (shownBitmap != null || presence == AvatarPresenceState.ERROR) {
            Box(
                Modifier
                    .matchParentSize()
                    .border(2.dp, ringColor, CircleShape)
                    .background(Color.Transparent)
            )
        }
    }
}

/**
 * Boucle vidéo locale d'un preset (assets/videos) : muette, répétée,
 * recadrée en plein cercle. Animations réduites = première image figée
 * (joueur en pause après préparation). Libérée en sortie de composition.
 */
/**
 * Décodeurs logiciels d'abord (`c2.android.*`, `OMX.google.*`).
 *
 * Les micro-boucles sont minuscules (720×720, 30 img/s) : le logiciel suffit
 * largement, et il évite les décodeurs constructeur défaillants — sur
 * l'émulateur API 37, les codecs « goldfish » échouent au transport de
 * buffers (`registerSender / BufferPool`) alors que `c2.android.vp9.decoder`
 * fonctionne.
 */
private fun softwareFirstSelector(): MediaCodecSelector = MediaCodecSelector { mimeType, secure, tunneled ->
    MediaCodecUtil.getDecoderInfos(mimeType, secure, tunneled)
        .sortedBy { info ->
            if (info.name.startsWith("c2.android.") ||
                info.name.startsWith("OMX.google.")) 0 else 1
        }
}

@Composable
private fun LoopingPresetVideo(
    assetPath: String,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val player = remember(assetPath) {
        val renderers = DefaultRenderersFactory(context.applicationContext)
            .setMediaCodecSelector(softwareFirstSelector())
        ExoPlayer.Builder(context.applicationContext, renderers).build().apply {
            setMediaItem(MediaItem.fromUri("asset:///$assetPath"))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            playWhenReady = !reduceMotion
            // Une boucle absente ou illisible ne doit pas laisser un cercle
            // vide : l'image fixe reste dessous, et la cause est tracée.
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Log.w("AxonysAvatar", "boucle $assetPath illisible : ${error.errorCodeName}")
                }
            })
            prepare()
        }
    }
    // TextureView et non SurfaceView (celle de PlayerView) : une SurfaceView
    // perce un trou dans la hiérarchie et sort du clip circulaire — la
    // pastille s'affichait noire sur l'émulateur. La TextureView se dessine
    // dans la vue ; le cercle vient du clip Compose, pas d'un outline de vue
    // (calculé avant la mise en page, il pouvait vider entièrement le rendu).
    val textureView = remember(assetPath) {
        TextureView(context).apply { isOpaque = false }
    }
    var firstFrame by remember(assetPath) { mutableStateOf(false) }
    val videoOpacity by animateFloatAsState(
        targetValue = if (firstFrame) 1f else 0f,
        animationSpec = tween(if (reduceMotion) 0 else 180),
        label = "apparitionVideo"
    )
    // Arrière-plan : un clip ne continue jamais à décoder hors écran. Les
    // listes paresseuses libèrent déjà les items sortis de composition ;
    // cet observateur couvre l'app mise en arrière-plan (verrouillage,
    // changement d'app), et relance la boucle au retour.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player, reduceMotion) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!reduceMotion) player.play()
                Lifecycle.Event.ON_STOP -> player.pause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(player, textureView) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { firstFrame = true }
        }
        player.addListener(listener)
        player.setVideoTextureView(textureView)
        onDispose {
            player.removeListener(listener)
            player.clearVideoTextureView(textureView)
            player.release()
        }
    }
    Box(modifier) {
        AndroidView(factory = { textureView }, modifier = Modifier.fillMaxSize().alpha(videoOpacity))
        if (!firstFrame) {
            // Le portrait reste visible pendant la préparation du décodeur.
            // Un halo respirant remplace l'indicateur tournant.
            val halo = if (reduceMotion) 0.35f else {
                val transition = rememberInfiniteTransition(label = "attenteAvatar")
                val opacity by transition.animateFloat(
                    0.18f, 0.65f,
                    infiniteRepeatable(tween(850), RepeatMode.Reverse),
                    label = "halo"
                )
                opacity
            }
            Box(Modifier.fillMaxSize().border(2.dp, Color.White.copy(alpha = halo), CircleShape))
        }
    }
}

/**
 * Avatar PROPOSÉ au choix : même cercle que l'en-tête et les images
 * générées (clip circulaire + anneau d'état), mais vivant — les états se
 * succèdent en douceur (écoute, réflexion, parole, attente) pour montrer
 * le personnage avant de le choisir. Animations réduites = repos fixe.
 * Aucune génération réseau : le dessin Canvas du preset suffit ici.
 */
@Composable
fun ChoiceAvatar(
    preset: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp
) {
    val reduceMotion = rememberReduceMotion()
    val tickState = remember(preset) { mutableIntStateOf(0) }
    LaunchedEffect(preset, reduceMotion) {
        if (!reduceMotion) {
            while (true) {
                delay(2800)
                tickState.intValue++
            }
        }
    }
    // Phase 7 (plan v21) : le candidat sélectionné montre sa pose « travail »
    // (ACTION → working), les autres cyclent les états de démo.
    val presence = if (selected) {
        AvatarPresenceState.ACTION
    } else {
        choiceDemoPresence(preset, tickState.intValue, reduceMotion)
    }
    val ring = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        presenceRingColor(presence, MaterialTheme.colorScheme.primary).copy(alpha = 0.55f)
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(if (selected) 2.5.dp else 1.5.dp, ring, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        AxonysAvatar(
            identity = IdentityProfileItem(avatar_preset = preset),
            presence = presence,
            size = size,
            bitmapBytes = null,
            // Grille : un seul décodeur pour le candidat retenu ; les autres
            // cercles gardent l'image fixe et le cycle d'anneau.
            allowVideo = selected
        )
    }
}
