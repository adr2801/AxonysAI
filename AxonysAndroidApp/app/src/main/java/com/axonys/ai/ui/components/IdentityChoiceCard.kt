package com.axonys.ai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.axonys.ai.IdentityProfileItem

/**
 * Carte « donne-moi un nom et un visage » dans le fil (Phase 1) : choix en
 * un tap, application immédiate partout via le callback (synchronisation du
 * compte gérée par le ViewModel), « Plus tard » sans perte et sans blocage.
 */
@Composable
fun IdentityChoiceCard(
    onChoose: (name: String, preset: String, themeMode: String) -> Unit,
    onLater: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedPreset by remember { mutableStateOf("nova") }
    var nameDraft by remember { mutableStateOf("Nova") }
    val (themeKey, themeLabel) = assortedThemeForPreset(selectedPreset)
    AxonysCard(modifier = modifier.fillMaxWidth()) {
        Text(
            "Moi c'est Axonys pour l'instant. Tu veux me donner un nom et un visage ?",
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(Modifier.height(AxonysSpacing.sm))
        IDENTITY_CHOICE_PRESETS.chunked(3).forEach { rowPresets ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm),
                modifier = Modifier.fillMaxWidth()
            ) {
                rowPresets.forEach { (preset, label) ->
                    val selected = selectedPreset == preset
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                }
                            )
                            .border(
                                if (selected) 2.dp else 1.dp,
                                if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                val previousLabel = IDENTITY_CHOICE_PRESETS.firstOrNull {
                                    it.first == selectedPreset
                                }?.second
                                if (nameDraft == previousLabel) nameDraft = label
                                selectedPreset = preset
                            }
                            .semantics {
                                contentDescription = "Choisir l'avatar $label"
                            }
                            .padding(8.dp)
                    ) {
                        ChoiceAvatar(
                            preset = preset,
                            selected = selected,
                            size = 52.dp
                        )
                        Text(label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Spacer(Modifier.height(AxonysSpacing.sm))
        }
        OutlinedTextField(
            value = nameDraft,
            onValueChange = { nameDraft = it.take(24) },
            label = { Text("Son nom") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(AxonysSpacing.xs))
        AxonysCaption(text = "Thème assorti proposé : $themeLabel")
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            TextButton(
                onClick = onLater,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Plus tard") }
            TextButton(
                onClick = {
                    val clean = nameDraft.trim()
                    if (clean.isNotBlank()) onChoose(clean, selectedPreset, themeKey)
                },
                enabled = nameDraft.trim().isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("C'est toi") }
        }
    }
}
