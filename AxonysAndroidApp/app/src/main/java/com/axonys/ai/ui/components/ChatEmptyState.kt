package com.axonys.ai.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.axonys.ai.IdentityProfileItem
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** État vide du fil Discussion : avatar/nom de l'assistant (phase 4 du plan
 *  v21) ou orbe de repli sans identité, phrase et 3-4 chips de suggestion. */
@Composable
fun ChatEmptyState(
    threadColor: Color,
    onSuggestionClick: (String) -> Unit = {},
    identity: IdentityProfileItem? = null,
    avatarBytes: ByteArray? = null
) {
    val suggestions = listOf(
        "Qu'est-ce que je peux faire pour toi ?",
        "Montre-moi mes priorités",
        "Quelles sont mes veilles actives ?",
        "Aide-moi à planifier ma semaine"
    )
    val assistantName = identity?.displayName?.trim()?.takeIf { it.isNotEmpty() } ?: "Axonys"

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (identity != null) {
            // Phase 4 : l'assistant incarné (avatar + nom) remplace l'orbe
            // générique dans le fil vide ; 56 dp ≥ 40 dp, vidéo autorisée.
            AxonysAvatar(
                identity = identity,
                presence = AvatarPresenceState.IDLE,
                size = 56.dp,
                bitmapBytes = avatarBytes
            )
        } else {
        // Orbe 56dp - motif orbe/satellites (Phase 4 Identité)
        Box(
            modifier = Modifier
                .size(56.dp)
                .padding(AxonysSpacing.xl)
        ) {
            // Phase 9 (§12) : orbites figées si animations système coupées.
            val reduceMotion = rememberReduceMotion()
            // Satellites orbitants
            val rotation = animateFloatAsState(
                targetValue = 360f,
                animationSpec = infiniteRepeatable(animation = tween(8000, easing = LinearEasing), repeatMode = RepeatMode.Restart),
                label = "rotation"
            )
            val frozenRotation = if (reduceMotion) 0f else rotation.value
            val pulseValue = animateFloatAsState(
                targetValue = 1f,
                animationSpec = infiniteRepeatable(animation = tween(2000, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse),
                label = "pulse"
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val orbitRadius = 28.dp.toPx()
                // Satellites (3 points)
                repeat(3) { i ->
                    val angle = (frozenRotation + i * 120f) * PI / 180f
                    val x = center.x + (orbitRadius * cos(angle)).toFloat()
                    val y = center.y + (orbitRadius * sin(angle)).toFloat()
                    drawCircle(
                        color = threadColor.copy(alpha = 0.6f),
                        radius = 4.dp.toPx(),
                        center = Offset(x, y)
                    )
                }
                // Orbe central pulsant
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(threadColor.copy(alpha = 0.3f * 0.8f), Color.Transparent),
                        center = center,
                        radius = size.width / 2f
                    )
                )
                drawCircle(
                    color = threadColor.copy(alpha = 0.8f),
                    radius = 12.dp.toPx()
                )
            }
        }
        }

        Spacer(modifier = Modifier.height(AxonysSpacing.lg))

        // Phrase d'accueil (nom de l'assistant personnalisé)
        Text(
            text = "Bonjour, je suis $assistantName. Comment puis-je t'aider aujourd'hui ?",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(AxonysSpacing.sm))

        Text(
            text = "Pose-moi une question, donne-moi une tâche ou choisis une suggestion ci-dessous.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2
        )

        Spacer(modifier = Modifier.height(AxonysSpacing.xl))

        // 3-4 chips de suggestion (≥ 48dp) - Phase 4 Identité
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
        ) {
            suggestions.forEach { suggestion ->
                FilledTonalButton(
                    onClick = { onSuggestionClick(suggestion) },
                    modifier = Modifier.widthIn(min = 280.dp).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Text(suggestion, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}