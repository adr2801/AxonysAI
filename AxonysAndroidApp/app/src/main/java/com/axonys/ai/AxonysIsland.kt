package com.axonys.ai

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Paint
import android.os.Build
import android.os.PowerManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

enum class IslandState {
    IDLE,
    THINKING,
    NOTIFICATION,
    XR_MODE
}

@Composable
fun AxonysIsland(
    state: IslandState,
    message: String? = null,
    xrMode: Int = 0,
    isComplex: Boolean = false,
    isStealth: Boolean = false,
    pulseRate: Float = 1.0f,
    glowIntensity: Float = 0.5f,
    onIslandClick: (() -> Unit)? = null,
    onDrag: ((dx: Float, dy: Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val viewConfig = LocalViewConfiguration.current
    val powerManager = remember { context.getSystemService(Context.POWER_SERVICE) as PowerManager }
    var isScreenOn by remember { mutableStateOf(powerManager.isInteractive) }

    DisposableEffect(powerManager) {
        val screenStateReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_ON -> isScreenOn = true
                    Intent.ACTION_SCREEN_OFF -> isScreenOn = false
                }
            }
        }
        val intentFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(screenStateReceiver, intentFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(screenStateReceiver, intentFilter)
        }
        onDispose { context.unregisterReceiver(screenStateReceiver) }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    
    // Durée d'un battement de coeur indexée sur pulseRate
    val pulseDuration = (1200 / pulseRate).toInt().coerceIn(400, 3000)

    // Animation de pulsation pour la "vie" interne
    val pulseAlpha by if (isScreenOn) {
        infiniteTransition.animateFloat(
            initialValue = if (isStealth) 0.1f else 0.2f,
            targetValue = if (isStealth) 0.3f else 0.8f,
            animationSpec = infiniteRepeatable(
                animation = tween(pulseDuration, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "alpha"
        )
    } else {
        remember { mutableStateOf(0.5f) }
    }

    // Lueur radiale dynamique
    val glowRadius by animateFloatAsState(
        targetValue = 100f + (glowIntensity * 200f),
        label = "glow"
    )

    val width by animateDpAsState(
        targetValue = when (state) {
            IslandState.IDLE -> 140.dp
            IslandState.THINKING -> 200.dp
            IslandState.NOTIFICATION -> 300.dp
            IslandState.XR_MODE -> 180.dp
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "width"
    )

    val islandColor = when {
        isStealth -> Color(0xFF1A0000)
        state == IslandState.XR_MODE -> if (xrMode == 2) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        state == IslandState.THINKING -> if (isComplex) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
        state == IslandState.NOTIFICATION -> MaterialTheme.colorScheme.surfaceVariant
        else -> Color.Black
    }

    val contentColor = if (isStealth) Color(0xFFFF5252) else Color.White

    Box(
        modifier = modifier
            .wrapContentSize()
            .padding(top = 8.dp, start = 12.dp, end = 12.dp, bottom = 8.dp)
            .pointerInput(onIslandClick, onDrag) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var totalDragX = 0f
                    var totalDragY = 0f
                    var isDragging = false
                    val touchSlop = viewConfig.touchSlop

                    drag(down.id) { change ->
                        val dragAmount = change.positionChange()
                        totalDragX += dragAmount.x
                        totalDragY += dragAmount.y

                        if (!isDragging && (kotlin.math.abs(totalDragX) > touchSlop || kotlin.math.abs(totalDragY) > touchSlop)) {
                            isDragging = true
                        }

                        if (isDragging) {
                            change.consume()
                            onDrag?.invoke(dragAmount.x, dragAmount.y)
                        }
                    }

                    if (!isDragging) {
                        onIslandClick?.invoke()
                    }
                }
            },
        contentAlignment = Alignment.TopCenter
    ) {
        Surface(
            modifier = Modifier
                .width(width)
                .height(38.dp)
                .shadow(12.dp, RoundedCornerShape(24.dp))
                .clip(RoundedCornerShape(24.dp)),
            color = islandColor,
        ) {
            Box(contentAlignment = Alignment.Center) {
                // Animation de "vie" interne (lueur douce)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(contentColor.copy(alpha = 0.2f * pulseAlpha), Color.Transparent),
                                radius = glowRadius
                            )
                        )
                )

                AnimatedContent(
                    targetState = state,
                    transitionSpec = {
                        (fadeIn() + scaleIn()).togetherWith(fadeOut() + scaleOut())
                    },
                    label = "content"
                ) { targetState ->
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        when (targetState) {
                            IslandState.IDLE -> {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(contentColor.copy(alpha = pulseAlpha))
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text("AXONYS", color = contentColor, fontWeight = FontWeight.Black, fontSize = 11.sp, letterSpacing = 2.sp)
                            }
                            IslandState.THINKING -> {
                                ThinkingDots(color = contentColor)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    if (isComplex) "CLOUD" else "LOCAL", 
                                    color = contentColor, 
                                    fontWeight = FontWeight.Bold, 
                                    fontSize = 10.sp,
                                    letterSpacing = 1.sp
                                )
                            }
                            IslandState.NOTIFICATION -> {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = if (isStealth) contentColor else Color(0xFFFFD700), modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(message ?: "", color = contentColor, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            }
                            IslandState.XR_MODE -> {
                                Text("XR $xrMode", color = contentColor, fontWeight = FontWeight.Black, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ThinkingDots(color: Color) {
    val infiniteTransition = rememberInfiniteTransition(label = "dots")
    val dotScales = List(3) { i ->
        infiniteTransition.animateFloat(
            initialValue = 0.2f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(600, delayMillis = i * 150),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dot$i"
        )
    }

    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        dotScales.forEach { scale ->
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = scale.value))
            )
        }
    }
}
