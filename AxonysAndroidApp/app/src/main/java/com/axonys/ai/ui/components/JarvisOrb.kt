package com.axonys.ai.ui.components

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.remember

@Composable
fun AxonysOrb(
    isThinking: Boolean = true,
    isToolRunning: Boolean = false,
    isModelLoading: Boolean = false,
    isModelLaunching: Boolean = false,
    isListening: Boolean = false,
    isSpeaking: Boolean = false,
    toolName: String? = null,
    baseColor: Color = MaterialTheme.colorScheme.primary,
    moodColor: Color = Color.Transparent
) {
    val infiniteTransition = rememberInfiniteTransition()
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f, targetValue = 1.2f,
        animationSpec = infiniteRepeatable(animation = tween(1500, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse)
    )
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(animation = tween(if (isToolRunning) 2000 else 8000, easing = LinearEasing), repeatMode = RepeatMode.Restart)
    )
    val orbColor = when {
        isListening -> Color.Red
        isSpeaking -> Color(0xFFE91E63)
        isModelLoading -> Color(0xFF00BCD4)
        isModelLaunching -> Color(0xFF4CAF50)
        isToolRunning -> Color(0xFFFF9800)
        else -> baseColor
    }

    val cachedPath = remember { Path() }
    val cachedNativePaint = remember { 
        Paint().apply {
            style = Paint.Style.FILL
            isAntiAlias = true
        }
    }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.Start) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(140.dp)) {
            if (moodColor != Color.Transparent) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(brush = Brush.radialGradient(colors = listOf(moodColor.copy(alpha = 0.35f), Color.Transparent), center = center, radius = size.width / 2))
                }
            }
            Canvas(modifier = Modifier.size(90.dp * pulseScale)) {
                drawCircle(brush = Brush.radialGradient(colors = listOf(orbColor.copy(alpha = 0.3f), Color.Transparent), center = center, radius = size.width / 1.2f))
            }
            Canvas(modifier = Modifier.size(80.dp).graphicsLayer(rotationZ = -rotation * 0.5f)) {
                drawCircle(color = orbColor.copy(alpha = 0.2f), style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))))
            }
            Canvas(modifier = Modifier.size(72.dp).graphicsLayer(rotationZ = rotation * 1.2f)) {
                drawArc(color = orbColor.copy(alpha = 0.5f), startAngle = 0f, sweepAngle = 90f, useCenter = false, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                drawArc(color = orbColor.copy(alpha = 0.5f), startAngle = 180f, sweepAngle = 90f, useCenter = false, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            }
            Canvas(modifier = Modifier.size(45.dp).graphicsLayer(rotationZ = rotation * 0.3f)) {
                cachedPath.reset()
                val radius = size.width / 2
                for (i in 0..360 step 30) {
                    val angle = Math.toRadians(i.toDouble())
                    val variation = if (isThinking || isModelLoading || isModelLaunching) Math.sin(angle * 4 + (rotation / 15).toDouble()) * 4 else 0.0
                    val r = radius + variation
                    val x = center.x + (r * Math.cos(angle)).toFloat()
                    val y = center.y + (r * Math.sin(angle)).toFloat()
                    if (i == 0) cachedPath.moveTo(x, y) else cachedPath.lineTo(x, y)
                }
                cachedPath.close()

                val shader = RadialGradient(
                    center.x, center.y, radius, 
                    intArrayOf(Color.White.copy(alpha = 0.9f).toArgb(), orbColor.toArgb(), orbColor.copy(alpha = 0.8f).toArgb()), 
                    floatArrayOf(0f, 0.6f, 1f), 
                    Shader.TileMode.CLAMP
                )
                cachedNativePaint.shader = shader
                cachedNativePaint.setShadowLayer(30f, 0f, 0f, orbColor.toArgb())

                drawContext.canvas.nativeCanvas.drawPath(cachedPath, cachedNativePaint)
            }
            if (isThinking || isToolRunning || isModelLaunching) {
                repeat(8) { i ->
                    val particleRotation = (rotation * (1f + i * 0.1f)) % 360f
                    Box(modifier = Modifier.graphicsLayer { rotationZ = particleRotation + (i * 45); translationX = (50.dp + (i * 2).dp).toPx() }.size(2.dp + (i % 3).dp).background(orbColor.copy(alpha = 0.6f), CircleShape))
                }
            }
            if (isListening) Box(modifier = Modifier.size(10.dp).align(Alignment.BottomCenter).offset(y = 20.dp).background(Color.Red, CircleShape).animateContentSize())
            if (isToolRunning) CircularProgressIndicator(modifier = Modifier.size(65.dp), color = Color(0xFFFF9800), strokeWidth = 3.dp)
        }
        val statusText = when {
            isModelLoading -> if (!isThinking && !isModelLaunching) "Chargement du modèle..." else "Optimisation du modèle..."
            isModelLaunching -> "Lancement du modèle..."
            isToolRunning && toolName != null -> "Axonys utilise : $toolName"
            isThinking -> "Axonys réfléchit..."
            else -> null
        }
        statusText?.let { Text(it, fontSize = 12.sp, color = orbColor, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp)) }
    }
}
