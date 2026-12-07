package com.axonys.ai.ui.components

import android.graphics.Color as AndroidColor
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AxonysModeSelector(selectedMode: String?, onModeSelected: (String?) -> Unit, modes: List<Map<String, String>>, onAddMode: () -> Unit) {
    LazyRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        item { ModeChip(name = "Standard", icon = "🤖", isSelected = selectedMode == null, onClick = { onModeSelected(null) }) }
        items(modes) { mode ->
            val name = mode["name"] ?: ""
            ModeChip(name = name, icon = mode["icon"] ?: "💎", color = Color(AndroidColor.parseColor(mode["color"] ?: "#4285F4")), isSelected = selectedMode == name, onClick = { onModeSelected(name) })
        }
        item { Surface(onClick = onAddMode, shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(36.dp)) { Box(contentAlignment = Alignment.Center) { Text("+", fontSize = 20.sp, fontWeight = FontWeight.Bold) } } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateModeDialog(onDismiss: () -> Unit, onCreate: (String, String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }; var instruction by remember { mutableStateOf("") }; var icon by remember { mutableStateOf("💎") }; var color by remember { mutableStateOf("#4285F4") }
    val icons = listOf("💎", "🤖", "🧠", "⚡", "🎯", "🔬", "💡", "🛠️")
    val colors = listOf("Bleu", "Rouge", "Vert", "Jaune", "Violet", "Rose", "Cyan", "Orange")
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Créer une nouvelle Gem (Mode)") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nom du mode") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = instruction, onValueChange = { instruction = it }, label = { Text("Instructions système") }, placeholder = { Text("Ex: Tu es un expert en cuisine...") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Icône", fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(icons) { candidate ->
                            Surface(
                                onClick = { icon = candidate },
                                modifier = Modifier.size(36.dp),
                                shape = CircleShape,
                                color = if (icon == candidate) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                border = if (icon == candidate) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
                            ) {
                                Box(contentAlignment = Alignment.Center) { Text(candidate, fontSize = 18.sp) }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Couleur", fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(colors) { cName ->
                            val hex = when (cName) { "Bleu" -> "#4285F4"; "Rouge" -> "#EA4335"; "Vert" -> "#34A853"; "Jaune" -> "#FBBC04"; "Violet" -> "#A142F4"; "Rose" -> "#FF69B4"; "Cyan" -> "#00FFFF"; "Orange" -> "#FF8C00"; else -> "#4285F4" }
                            Surface(onClick = { color = hex }, modifier = Modifier.size(32.dp), shape = CircleShape, color = Color(AndroidColor.parseColor(hex)), border = if (color == hex) BorderStroke(2.dp, Color.Black) else null) {}
                        }
                    }
                }
            }
        }
    }, confirmButton = { Button(onClick = { onCreate(name, instruction, icon, color) }, enabled = name.isNotBlank() && instruction.isNotBlank()) { Text("Créer") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModeChip(name: String, icon: String, color: Color = MaterialTheme.colorScheme.primary, isSelected: Boolean, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (isSelected) 1.05f else 1f)
    Surface(onClick = onClick, modifier = Modifier.padding(vertical = 4.dp).graphicsLayer(scaleX = scale, scaleY = scale), shape = RoundedCornerShape(16.dp), color = if (isSelected) color.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)) {
        Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(icon, fontSize = 16.sp, modifier = Modifier.padding(end = 8.dp))
            Text(name, fontSize = 13.sp, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium, color = if (isSelected) color else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
        }
    }
}
