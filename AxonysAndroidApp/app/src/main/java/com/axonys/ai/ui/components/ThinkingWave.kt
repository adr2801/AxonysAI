package com.axonys.ai.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.axonys.ai.IdentityProfileItem
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Refonte — orbe d'attente signature : halo respirant + 3 satellites en
 * orbite (couleur du fil + secondaire + tertiaire : la couleur revient
 * dans l'app). Rapide quand un outil tourne / écoute / lecture.
 * Localisé (56 dp) : zéro plein écran animé, batterie préservée.
 */
@Composable
fun AxonysPulseOrb(
    threadColor: Color,
    fast: Boolean = false,
    modifier: Modifier = Modifier,
    // Phase 9 (§12) : figée quand l'utilisateur a coupé les animations
    // système (défaut lu du réglage ; paramétrable pour les captures).
    reduceMotion: Boolean = rememberReduceMotion()
) {
    val duration = if (fast) 550 else 1300
    val transition = rememberInfiniteTransition(label = "pulse")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(duration, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit"
    )
    val breath by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(duration, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath"
    )
    val satelliteColors = listOf(
        threadColor,
        AxonysColors.Emerald,
        AxonysColors.Amber
    )
    val frozenPhase = if (reduceMotion) 0f else phase
    val frozenBreath = if (reduceMotion) 1f else breath
    Canvas(modifier = modifier.fillMaxWidth().height(56.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(threadColor.copy(alpha = 0.35f), Color.Transparent),
                center = center,
                radius = 52f * frozenBreath
            ),
            radius = 52f * frozenBreath,
            center = center
        )
        val orbitX = 34f
        val orbitY = 14f
        satelliteColors.forEachIndexed { index, color ->
            val angle = frozenPhase + index * 2f * PI.toFloat() / 3f
            drawCircle(
                color = color,
                radius = 7f,
                center = Offset(
                    center.x + cos(angle) * orbitX,
                    center.y + sin(angle) * orbitY
                )
            )
        }
        drawCircle(color = threadColor, radius = 9f * frozenBreath, center = center)
    }
}

/** Indicateur de chargement unique du chat : l'orbe 56dp + ligne de statut.
 *  TalkBack : TODO - liveRegion=Polite + role=ProgressBar pour l'orbe
 *  (API Modifier.semantics instable sur Compose 1.12, à réactiver plus tard). */
@Composable
fun AxonysThinkingIndicator(
    status: String?,
    color: Color,
    fast: Boolean = false,
    identity: IdentityProfileItem? = null,
    avatarBytes: ByteArray? = null,
    avatarPresence: AvatarPresenceState = AvatarPresenceState.THINKING,
    // Phase 1 : écran voix en grand (96 dp) quand l'assistant écoute ou parle.
    size: androidx.compose.ui.unit.Dp = 56.dp
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Phase 1 : l'avatar incarné remplace l'orbe quand l'identité du
        // compte est connue (état animé par la présence réelle).
        if (identity != null) {
            AxonysAvatar(
                identity = identity,
                presence = avatarPresence,
                size = size,
                bitmapBytes = avatarBytes
            )
        } else {
            AxonysPulseOrb(threadColor = color, fast = fast)
        }
        status?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
                    .padding(bottom = 8.dp)
            )
        }
    }
}

/** Libellé convivial d'outil en cours : jamais d'identifiant technique brut
 *  ("workspace.prepare_gmail_draft.v1") à l'écran. Inconnu = neutre. */
fun friendlyToolLabel(tool: String): String = when {
    "prepare_gmail_draft" in tool -> "Brouillon Gmail"
    "send_draft" in tool || "gmail.send" in tool -> "Envoi Gmail"
    "calendar" in tool -> "Agenda"
    "code.exec" in tool || "sandboxed_compute" in tool -> "Calcul"
    "web" in tool || "digest" in tool -> "Recherche web"
    "mcp" in tool -> "Connecteur"
    "brows" in tool -> "Navigateur"
    "task" in tool -> "Tâches"
    else -> "Outil"
}
