package com.axonys.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.axonys.ai.ui.components.AxonysCard
import com.axonys.ai.ui.components.AxonysCaption
import com.axonys.ai.ui.components.AxonysDangerTextButton
import com.axonys.ai.ui.components.AxonysPrimaryButton
import com.axonys.ai.ui.components.AxonysScreenTitle

data class DeclaredProfileUi(
    val onboardingStatus: String,
    val currentStep: Int,
    val profile: Map<String, Any>,
    val profileRevision: Int,
    val createdAt: String?,
    val updatedAt: String?,
    val completedAt: String?,
)

/**
 * Ecran de la fiche declaree (profil Board) : provenance, date d'edition,
 * boutons Modifier / Supprimer / Continuer. Distincte du profil observe (Memoire explorer).
 *
 * Ce composable est pur : l'appelant fournit les donnees et les callbacks.
 */
@Composable
fun ProfileSummaryScreen(
    profile: DeclaredProfileUi,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
    onContinue: () -> Unit,
    isLoading: Boolean = false,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AxonysScreenTitle(
            title = "Ta fiche Axonys",
            subtitle = "Infos déclarées par toi, modifiables à tout moment."
        )

        Spacer(modifier = Modifier.height(8.dp))

        AxonysCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Statut",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = when (profile.onboardingStatus) {
                            "completed" -> "Terminée"
                            "in_progress" -> "En cours"
                            "skipped" -> "Passée"
                            "not_started" -> "Pas encore commencée"
                            else -> profile.onboardingStatus.replaceFirstChar { it.uppercase() }
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (profile.profile.isNotEmpty()) {
                    Text(
                        text = "Ce que tu as déclaré",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    profile.profile.entries.forEach { (key, value) ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = onboardingQuestionLabel(key),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = formatDeclaredValue(value, key),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                } else {
                    Text(
                        text = "Aucune information déclarée pour le moment.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Provenance / dates
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Provenance : déclaré par toi lors de l'onboarding.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    profile.createdAt?.let {
                        Text(
                            text = "Créé le : $it",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    profile.updatedAt?.let {
                        Text(
                            text = "Modifié le : $it (révision ${profile.profileRevision})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    profile.completedAt?.let {
                        Text(
                            text = "Termine le : $it",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onBack) {
                Text(text = "Retour")
            }
            AxonysPrimaryButton(
                text = "Modifier la fiche",
                onClick = { onEdit() },
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Bouton Continuer vers l'app (visible si onboarding termine ou pour avancer)
        AxonysPrimaryButton(
            text = "Continuer vers l'application",
            onClick = { onContinue() },
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth()
        )

        if (profile.onboardingStatus == "completed") {
            AxonysDangerTextButton(
                text = "Supprimer ma fiche",
                onClick = { onDelete() },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Valeur déclarée lisible (v17/Y3) : jamais de dump brut type Map/List Gson,
 *  et les codes d'options deviennent leurs libellés humains. */
private fun formatDeclaredValue(value: Any?, questionId: String? = null): String = when (value) {
    null -> "—"
    is Boolean -> if (value) "Oui" else "Non"
    is List<*> -> value.joinToString(", ") { formatDeclaredValue(it, questionId) }
    is Map<*, *> -> value.entries.joinToString(", ") { (key, nested) ->
        "${onboardingQuestionLabel(key.toString())} : ${formatDeclaredValue(nested)}"
    }
    is String -> if (questionId != null) optionLabelFor(questionId, value) else value
    is Number -> if (value.toDouble() % 1.0 == 0.0) {
        value.toLong().toString()
    } else {
        value.toString()
    }
    else -> value.toString()
}
