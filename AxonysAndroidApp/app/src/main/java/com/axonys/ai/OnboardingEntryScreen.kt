package com.axonys.ai

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.axonys.ai.ui.components.AxonysCard
import com.axonys.ai.ui.components.AxonysCaption
import com.axonys.ai.ui.components.AxonysPrimaryButton
import com.axonys.ai.ui.components.AxonysScreenTitle

enum class OnboardingStep {
    WELCOME, QUESTIONS, PERMISSIONS, SUMMARY, DONE
}

/**
 * Point d'entree de l'onboarding Board (projet Board, tranche B7).
 *
 * Encapsule le parcours :
 *   WELCOME  -> choisir Commencer / Plus tard / Connexion identite seule
 *   QUESTIONS -> questionnaire une question par ecran (OnboardingScreen)
 *   PERMISSIONS -> permissions foreground avec pop-ups systeme (PermissionsScreen)
 *   SUMMARY -> fiche declaree, provenance, modifier/supprimer (ProfileSummaryScreen)
 *   DONE -> ouverture de l'app
 *
 * L'appelant fournit les callbacks API (chargement, enregistrement reponses,
 * permissions, profil). Ce composable est pur quant au design ; les appels
 * reseau sont delegues a l'appelant (MainActivity) qui branche AxonysRepository.
 */
@Composable
fun OnboardingEntryScreen(
    activity: ComponentActivity,
    onComplete: () -> Unit,
    onSkipForever: () -> Unit,
    onSignInIdentityOnly: () -> Unit,
    onSignInWorkspace: () -> Unit,
    onLoadState: () -> Unit,
    onSaveAnswer: (String, Any?) -> Unit,
    onSavePermission: (String, String) -> Unit,
    onPermissionStatusChanged: (String, Boolean) -> Unit,
    onSaveProfile: (Map<String, String>) -> Unit,
    onDeleteProfile: () -> Unit,
    currentState: OnboardingUiState,
    onboardingQuestions: List<Triple<String, String, String>>,
    isLoading: Boolean = false,
    isGoogleConnected: Boolean = false,
    hasWorkspaceScopes: Boolean = false,
) {
    var step by remember { mutableStateOf(currentState.step) }
    // Mode edition : rouvre le questionnaire depuis la premiere question.
    var editMode by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            when (step) {
                OnboardingStep.WELCOME -> {
                    WelcomeOnboardingScreen(
                        onStart = { step = OnboardingStep.QUESTIONS },
                        onSkip = onSkipForever,
                        onSignInIdentityOnly = onSignInIdentityOnly,
                        onSignInWorkspace = onSignInWorkspace,
                        isGoogleConnected = isGoogleConnected,
                        hasWorkspaceScopes = hasWorkspaceScopes,
                    )
                }
                OnboardingStep.QUESTIONS -> {
                    var localIndex by remember(editMode) {
                        mutableIntStateOf(if (editMode) 0 else currentState.questionIndex)
                    }
                    LaunchedEffect(currentState.questionIndex) {
                        if (currentState.questionIndex > localIndex) localIndex = currentState.questionIndex
                    }
                    val questionIndex = localIndex.coerceIn(0, onboardingQuestions.lastIndex)
                    val (qId, qLabel, qWhy) = onboardingQuestions[questionIndex]
                    val currentAnswer = if (editMode) currentState.profileUi.profile[qId] else null
                    OnboardingScreen(
                        questionId = qId,
                        questionLabel = qLabel,
                        questionWhy = qWhy,
                        questionType = questionTypeFor(qId),
                        options = optionsFor(qId),
                        optionLabel = { optionLabelFor(qId, it) },
                        maxItems = if (qId == "q_objectifs") 3 else null,
                        currentAnswer = currentAnswer,
                        stepIndex = questionIndex,
                        totalSteps = onboardingQuestions.size,
                        onAnswer = { reponse ->
                            onSaveAnswer(qId, reponse)
                            if (questionIndex + 1 < onboardingQuestions.size) {
                                localIndex = questionIndex + 1
                            } else {
                                step = OnboardingStep.PERMISSIONS
                            }
                        },
                        onSkip = {
                            if (questionIndex + 1 < onboardingQuestions.size) {
                                localIndex = questionIndex + 1
                            } else {
                                step = OnboardingStep.PERMISSIONS
                            }
                        },
                        onBack = {
                            if (questionIndex > 0) localIndex = questionIndex - 1 else step = OnboardingStep.WELCOME
                        },
                        onNext = { step = OnboardingStep.PERMISSIONS },
                        isLoading = isLoading,
                        isLastStep = questionIndex + 1 == onboardingQuestions.size,
                    )
                }
                OnboardingStep.PERMISSIONS -> {
                    PermissionsScreen(
                        activity = activity,
                        permissions = currentState.permissions,
                        onPermissionStatusChanged = { permissionId, granted ->
                            val statut = if (granted) "granted" else "denied"
                            onSavePermission(permissionId, statut)
                            onPermissionStatusChanged(permissionId, granted)
                        },
                        onContinue = { step = OnboardingStep.SUMMARY },
                        onSkipOptional = { step = OnboardingStep.SUMMARY },
                        isLoading = isLoading,
                    )
                }
                OnboardingStep.SUMMARY -> {
                    ProfileSummaryScreen(
                        profile = currentState.profileUi,
                        onEdit = {
                            editMode = true
                            step = OnboardingStep.QUESTIONS
                        },
                        onDelete = onDeleteProfile,
                        onBack = { step = OnboardingStep.PERMISSIONS },
                        onContinue = { step = OnboardingStep.DONE },
                        isLoading = isLoading,
                    )
                }
                OnboardingStep.DONE -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "Onboarding terminé. Bienvenue dans Axonys.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        TextButton(onClick = { onComplete() }) {
                            Text(text = "Ouvrir l'application")
                        }
                    }
                }
            }
        }
    }
}

/** Etat de l'onboarding transporte par l'appelant (MainActivity / ViewModel). */
data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val questionId: String = "",
    val questionLabel: String = "",
    val questionWhy: String = "",
    val questionIndex: Int = 0,
    val totalQuestions: Int = 9,
    val permissions: List<OnboardingPermission> = defaultOnboardingPermissions(),
    val profileUi: DeclaredProfileUi = DeclaredProfileUi(
        onboardingStatus = "not_started",
        currentStep = 0,
        profile = emptyMap(),
        profileRevision = 0,
        createdAt = null,
        updatedAt = null,
        completedAt = null,
    ),
)

/** Écran d'accueil de l'onboarding : choix Commencer / Plus tard / Identité seule. */
@Composable
private fun WelcomeOnboardingScreen(
    onStart: () -> Unit,
    onSkip: () -> Unit,
    onSignInIdentityOnly: () -> Unit,
    onSignInWorkspace: () -> Unit,
    isGoogleConnected: Boolean = false,
    hasWorkspaceScopes: Boolean = false,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top
        ) {
            Text(
                text = "Bienvenue dans Axonys",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "Créons votre fiche en quelques questions (7 à 8). Vous pouvez passer à tout moment.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(32.dp))
            if (!isGoogleConnected) {
                TextButton(onClick = onSignInIdentityOnly) {
                    Text(text = "Lier mon compte Google (identité seulement)")
                }
                Spacer(modifier = Modifier.height(12.dp))
            } else if (!hasWorkspaceScopes) {
                AxonysPrimaryButton(
                    text = "Activer Google Workspace (Gmail, Agenda)",
                    onClick = onSignInWorkspace,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
            TextButton(onClick = onStart) {
                Text(text = "Commencer l'onboarding")
            }
            Spacer(modifier = Modifier.height(12.dp))
            TextButton(onClick = onSkip) {
                Text(text = "Plus tard")
            }
            // Espace en bas pour que le dernier bouton ne soit pas collé au bord
            Spacer(modifier = Modifier.height(48.dp))
        }
    }
}

/** Type de question selon l'identifiant (miroir du catalogue backend). */
private fun questionTypeFor(id: String): String = when (id) {
    "q_fuseau", "q_usage_context", "q_ton" -> "single"
    "q_objectifs" -> "multi"
    "q_availability", "q_quiet_hours" -> "range"
    "q_briefing" -> "time"
    else -> "text"
}

/** Options brutes (valeurs envoyées au backend) des questions à choix. */
private fun optionsFor(id: String): List<String> = when (id) {
    "q_fuseau" -> listOf(
        "UTC-12", "UTC-11", "UTC-10", "UTC-9:30", "UTC-9", "UTC-8",
        "UTC-7", "UTC-6", "UTC-5", "UTC-4", "UTC-3:30", "UTC-3",
        "UTC-2", "UTC-1", "UTC", "UTC+1", "UTC+2", "UTC+3",
        "UTC+3:30", "UTC+4", "UTC+4:30", "UTC+5", "UTC+5:30",
        "UTC+5:45", "UTC+6", "UTC+6:30", "UTC+7", "UTC+8",
        "UTC+9", "UTC+9:30", "UTC+10", "UTC+10:30", "UTC+11",
        "UTC+12", "UTC+12:45", "UTC+13", "UTC+14",
        "Europe/Paris", "Europe/London", "America/New_York", "America/Los_Angeles",
        "America/Chicago", "America/Denver", "Asia/Tokyo", "Asia/Shanghai",
        "Asia/Singapore", "Australia/Sydney", "Pacific/Auckland"
    )
    "q_usage_context" -> listOf(
        "etudiant", "independant", "equipe_projet", "direction_manager",
        "perso_uniquement", "autre"
    )
    "q_objectifs" -> listOf(
        "mieux_sorganiser", "reduc_stress", "avancer_projets",
        "equilibrer_pro_perso", "ameliore_concentration", "gerer_emails",
        "preparer_reunions", "suivre_habitudes", "apprendre", "coder", "autre"
    )
    "q_ton" -> listOf("sobre", "bienveillant", "analytique", "concis", "informel")
    else -> emptyList()
}

/** Libellé lisible d'une option, sans changer la valeur envoyée au backend. */
private fun optionLabelFor(id: String, value: String): String = when (id) {
    "q_usage_context" -> when (value) {
        "etudiant" -> "Étudiant"
        "independant" -> "Indépendant"
        "equipe_projet" -> "Équipe projet"
        "direction_manager" -> "Direction / management"
        "perso_uniquement" -> "Personnel uniquement"
        else -> "Autre"
    }
    "q_objectifs" -> when (value) {
        "mieux_sorganiser" -> "Mieux m'organiser"
        "reduc_stress" -> "Réduire mon stress"
        "avancer_projets" -> "Avancer mes projets"
        "equilibrer_pro_perso" -> "Équilibrer pro / perso"
        "ameliore_concentration" -> "Améliorer ma concentration"
        "gerer_emails" -> "Gérer mes emails"
        "preparer_reunions" -> "Préparer mes réunions"
        "suivre_habitudes" -> "Suivre mes habitudes"
        "apprendre" -> "Apprendre"
        "coder" -> "Coder"
        else -> "Autre"
    }
    "q_ton" -> when (value) {
        "sobre" -> "Sobre"
        "bienveillant" -> "Bienveillant"
        "analytique" -> "Analytique"
        "concis" -> "Concis"
        else -> "Informel"
    }
    else -> value
}

/** Libellé français d'une question à partir de son identifiant. */
fun onboardingQuestionLabel(questionId: String): String =
    defaultOnboardingQuestions().firstOrNull { it.first == questionId }?.second ?: questionId

/** Catalogue de questions d'onboarding versionné (miroir du backend user_profile.py). */
fun defaultOnboardingQuestions(): List<Triple<String, String, String>> = listOf(
    Triple("q_display_name", "Comment veux-tu qu'on t'appelle ?", "Pour personnaliser le ton des réponses et les briefings."),
    Triple("q_fuseau", "Quel est ton fuseau horaire ?", "Indispensable pour les briefings, rappels et heures calmes."),
    Triple("q_usage_context", "Dans quel contexte utilises-tu Axonys ?", "Pour adapter les suggestions et le ton selon ton activité."),
    Triple("q_objectifs", "Quels sont tes 1 à 3 objectifs actuels ?", "Axonys garde ces objectifs en tête sans créer de tâches automatiques."),
    Triple("q_availability", "Quelles sont tes heures de disponibilité habituelles ?", "Pour les briefings, rappels et planification intelligente."),
    Triple("q_quiet_hours", "Quelles sont tes heures calmes (pas de notifications) ?", "Axonys ne t'enverra aucune notification sur ce créneau."),
    Triple("q_briefing", "À quelle heure souhaites-tu recevoir ton briefing ?", "Pour recevoir un résumé matinal adapté à ton rythme."),
    Triple("q_ton", "Quel ton préfères-tu pour les réponses d'Axonys ?", "Adapte le style à tes attentes : direct, bienveillant, analytique..."),
    Triple("q_anti", "Que ne souhaites-tu pas qu'Axonys te propose ?", "Ces anti-préférences sont respectées dans les propositions (ex: 'pas de pub', 'pas de relance commerciale')."),
    )
