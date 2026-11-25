package com.axonys.ai

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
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
import com.axonys.ai.ui.components.AxonysPrimaryButton
import com.axonys.ai.ui.components.AxonysScreenTitle

data class OnboardingPermission(
    val id: String,
    val label: String,
    val why: String,
    val mandatory: Boolean,
    var granted: Boolean = false,
)

/**
 * Ecran des permissions foreground (projet Board).
 *
 * Une carte par permission avec justification, etat actuel et bouton "Activer"
 * qui ouvre le pop-up systeme Android (notifications, localisation, etc.).
 * Les permissions optionnelles peuvent etre refusees sans bloquer ; les
 * permissions obligatoires doivent etre accordees pour activer le bouton
 * "Continuer".
 *
 * L'appelant fournit l'activite pour enregistrer le lanceur de permissions.
 */
@Composable
fun PermissionsScreen(
    activity: ComponentActivity,
    permissions: List<OnboardingPermission>,
    onPermissionStatusChanged: (String, Boolean) -> Unit,
    onContinue: () -> Unit,
    onSkipOptional: () -> Unit,
    isLoading: Boolean = false,
) {
    val mandatoryGranted = permissions.filter { it.mandatory }.all { it.granted }

    // Lanceur de pop-up systeme Android pour une ou plusieurs permissions.
    val requestPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        // La map retournee est AndroidPermission -> Boolean. On la ramene aux
        // ids Board pour mettre a jour le bon etat.
        // On filtre les permissions qui ont un equivalent Android (pas OAuth).
        val androidToBoard = permissions
            .filter { androidPermissionOf(it.id) != null }
            .associateBy { androidPermissionOf(it.id)!! }
        granted.entries.forEach { (androidPerm, isGranted) ->
            androidToBoard[androidPerm]?.id?.let { boardId ->
                onPermissionStatusChanged(boardId, isGranted)
            }
        }
    }

    // Demande d'ouverture du pop-up systeme pour une permission donnee.
    fun requestSystemPermission(permissionId: String) {
        val perm = androidPermissionOf(permissionId)
        if (perm != null) {
            requestPermissionLauncher.launch(arrayOf(perm))
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AxonysScreenTitle(
                title = "Permissions",
                subtitle = "Axonys a besoin de certains acces pour fonctionner."
            )

            Spacer(modifier = Modifier.height(8.dp))
        }

        items(permissions, key = { it.id }) { permission ->
            AxonysCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = permission.label,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (permission.mandatory) "Obligatoire" else "Optionnel",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (permission.mandatory) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = {
                            requestSystemPermission(permission.id)
                        }) {
                            Text(
                                text = if (permission.granted) "Accordé" else "Activer",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (permission.granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = permission.why,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onSkipOptional) {
                    Text(text = "Passer les optionnelles")
                }
                AxonysPrimaryButton(
                    text = if (mandatoryGranted) "Continuer" else "Accordez les permissions obligatoires",
                    onClick = { onContinue() },
                    enabled = mandatoryGranted && !isLoading,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }

            if (!mandatoryGranted) {
                Spacer(modifier = Modifier.height(8.dp))
                AxonysCaption(
                    text = "Les permissions obligatoires sont requises pour acceder a l'application."
                )
            }
        }
    }
}

/** Mappe un identifiant de permission Board vers une permission Android. */
private fun androidPermissionOf(permissionId: String): String? = when (permissionId) {
    "notifications" -> Manifest.permission.POST_NOTIFICATIONS
    "location_foreground" -> Manifest.permission.ACCESS_FINE_LOCATION
    "google_identity", "calendar_read" -> null // passent par OAuth, pas par permission Android
    else -> null
}

/** Liste par défaut des permissions de l'onboarding Board. */
fun defaultOnboardingPermissions(): List<OnboardingPermission> {
    return listOf(
        OnboardingPermission(
            id = "notifications",
            label = "Notifications",
            why = "Briefings, rappels et heures calmes.",
            mandatory = true,
        ),
        OnboardingPermission(
            id = "google_identity",
            label = "Compte Google",
            why = "Lier votre fiche à votre compte pour la reprise multi-appareils.",
            mandatory = true,
        ),
        OnboardingPermission(
            id = "location_foreground",
            label = "Localisation en premier plan",
            why = "Briefing contextuel (météo, trajets) si vous l'activez.",
            mandatory = false,
        ),
        OnboardingPermission(
            id = "calendar_read",
            label = "Agenda (lecture)",
            why = "Préparation de journée (demandée après le récapitulatif, accès séparé).",
            mandatory = false,
        ),
    )
}
