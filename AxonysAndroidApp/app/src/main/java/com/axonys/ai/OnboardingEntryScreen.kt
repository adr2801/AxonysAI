package com.axonys.ai

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import java.util.TimeZone
import com.axonys.ai.ui.components.AvatarPresenceState
import com.axonys.ai.ui.components.AxonysAvatar
import com.axonys.ai.ui.components.AxonysCard
import com.axonys.ai.ui.components.LegalDocument
import com.axonys.ai.ui.components.LegalDocumentScreen
import com.axonys.ai.ui.components.AxonysCaption
import com.axonys.ai.ui.components.AxonysPrimaryButton
import com.axonys.ai.ui.components.AxonysScreenTitle

enum class OnboardingStep {
    WELCOME, QUESTIONS, PERMISSIONS, SUMMARY, IDENTITY, DONE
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
    googleDisplayName: String? = null,
    // Phase 0 (plan ambitieux) : reprise locale réelle, erreurs visibles.
    localAnswers: Map<String, Any?> = emptyMap(),
    initialQuestionIndex: Int = 0,
    saveError: String? = null,
    onRetrySave: (() -> Unit)? = null,
    initialEditMode: Boolean = false,
    onSoftSkip: (() -> Unit)? = null,
    onIndexChanged: ((Int) -> Unit)? = null,
    // Étape Identité optionnelle (après la première valeur) : valeurs
    // courantes pré-remplies + application en un geste côté appelant.
    identityName: String = "Axonys",
    identityAvatarPreset: String = "nova",
    identityThemeMode: String = "system",
    onApplyOnboardingIdentity: (String, String, String) -> Unit = { _, _, _ -> },
) {
    var step by remember {
        mutableStateOf(
            if (initialEditMode) OnboardingStep.QUESTIONS else currentState.step
        )
    }
    // Mode edition : rouvre le questionnaire depuis la premiere question.
    var editMode by remember { mutableStateOf(initialEditMode) }
    // Valeur d'abord (audit v10) : connecter une source depuis l'accueil
    // mène directement dans l'app ; le questionnaire reste éditable ensuite.
    var enteredViaSource by remember { mutableStateOf(false) }
    var wasWorkspaceConnected by remember { mutableStateOf(hasWorkspaceScopes) }
    LaunchedEffect(hasWorkspaceScopes) {
        if (hasWorkspaceScopes && !wasWorkspaceConnected && step == OnboardingStep.WELCOME) {
            enteredViaSource = true
            step = OnboardingStep.DONE
        }
        wasWorkspaceConnected = hasWorkspaceScopes
    }
    // Geste retour toujours actif (Play/XR 25/12) : le retour système
    // recule d'une étape dans l'onboarding au lieu de quitter l'app ;
    // sur WELCOME (et DONE), le retour système par défaut ferme proprement.
    // Les questions ont leur propre retour ci-dessous (question précédente),
    // miroir du bouton Retour de l'écran.
    BackHandler(enabled = step == OnboardingStep.PERMISSIONS ||
        step == OnboardingStep.SUMMARY ||
        step == OnboardingStep.IDENTITY) {
        step = when (step) {
            OnboardingStep.SUMMARY -> OnboardingStep.PERMISSIONS
            OnboardingStep.IDENTITY -> OnboardingStep.SUMMARY
            else -> OnboardingStep.QUESTIONS
        }
    }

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
                        onSkip = onSoftSkip ?: onSkipForever,
                        onSignInIdentityOnly = onSignInIdentityOnly,
                        onSignInWorkspace = onSignInWorkspace,
                        isGoogleConnected = isGoogleConnected,
                        hasWorkspaceScopes = hasWorkspaceScopes,
                    )
                }
                OnboardingStep.QUESTIONS -> {
                    var localIndex by remember(editMode) {
                        mutableIntStateOf(
                            if (editMode) 0 else maxOf(currentState.questionIndex, initialQuestionIndex)
                        )
                    }
                    LaunchedEffect(localIndex) { onIndexChanged?.invoke(localIndex) }
                    LaunchedEffect(currentState.questionIndex) {
                        if (currentState.questionIndex > localIndex) localIndex = currentState.questionIndex
                    }
                    val questionIndex = localIndex.coerceIn(0, onboardingQuestions.lastIndex)
                    // Retour système = même geste que le bouton Retour affiché.
                    BackHandler {
                        if (questionIndex > 0) localIndex = questionIndex - 1 else step = OnboardingStep.WELCOME
                    }
                    val (qId, qLabel, qWhy) = onboardingQuestions[questionIndex]
                    // Fuseau pré-rempli depuis l'appareil (audit v10 : zéro
                    // question friction, jamais d'offset fixe faux l'été).
                    val currentAnswer = if (editMode) {
                        currentState.profileUi.profile[qId]
                    } else if (qId == "q_fuseau") {
                        TimeZone.getDefault().id
                    } else if (qId == "q_display_name") {
                        // Déjà connu via le compte Google : pré-rempli, un tap confirme.
                        googleDisplayName?.takeIf { it.isNotBlank() }
                            ?: localAnswers[qId]
                    } else {
                        // Réponse déjà donnée (reprise) : pré-remplie, jamais effacée.
                        localAnswers[qId]
                    }
                    saveError?.let { message ->
                        OnboardingSaveErrorBanner(message, onRetrySave)
                    }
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
                    // Récapitulatif TOUJOURS fusionné (v17/Y3) : fiche serveur
                    // + réponses locales (brouillon déconnecté et réponses de
                    // cette session), locales gagnantes car non encore
                    // synchronisées. Déconnecté, le récap ne dépend donc plus
                    // d'un chargement serveur qui n'aura jamais lieu.
                    val mergedProfile = remember(currentState.profileUi, localAnswers) {
                        val localProfile = localAnswers.entries
                            .filter { it.value != null }
                            .associate { it.key to (it.value ?: "") }
                        currentState.profileUi.copy(
                            profile = currentState.profileUi.profile + localProfile
                        )
                    }
                    Column(modifier = Modifier.fillMaxSize()) {
                        saveError?.let { message ->
                            OnboardingSaveErrorBanner(message, onRetrySave)
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            ProfileSummaryScreen(
                                profile = mergedProfile,
                                onEdit = {
                                    editMode = true
                                    step = OnboardingStep.QUESTIONS
                                },
                                onDelete = onDeleteProfile,
                                onBack = { step = OnboardingStep.PERMISSIONS },
                                // Première valeur créée : étape identité
                                // optionnelle ensuite. En réédition du profil,
                                // retour direct à la fin (pas de re-proposition).
                                onContinue = {
                                    step = if (initialEditMode) {
                                        OnboardingStep.DONE
                                    } else {
                                        OnboardingStep.IDENTITY
                                    }
                                },
                                isLoading = isLoading,
                            )
                        }
                    }
                }
                OnboardingStep.IDENTITY -> {
                    // Étape identité optionnelle de 30 secondes, après la
                    // première valeur : reportable sans perte (« Plus tard »),
                    // toujours modifiable ensuite dans l'onglet Identité.
                    var nameDraft by remember { mutableStateOf(identityName) }
                    var presetDraft by remember { mutableStateOf(identityAvatarPreset) }
                    var themeDraft by remember { mutableStateOf(identityThemeMode) }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "Personnalise ton assistant",
                            style = MaterialTheme.typography.titleLarge
                        )
                        AxonysCaption(
                            text = "Nom, avatar et thème — 30 secondes, " +
                                "modifiables à tout moment dans l'onglet Identité."
                        )
                        OutlinedTextField(
                            value = nameDraft,
                            onValueChange = { nameDraft = it.take(24) },
                            label = { Text("Nom de ton assistant") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Avatar", style = MaterialTheme.typography.labelLarge)
                        listOf(
                            "nova" to "Nova", "bibo" to "Bibo",
                            "zephyr" to "Zéphyr", "miette" to "Miette",
                            "felix" to "Félix", "brume" to "Brume"
                        ).chunked(3).forEach { rowPresets ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                rowPresets.forEach { (preset, label) ->
                                    val selected = presetDraft == preset
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable {
                                                val previousLabel = com.axonys.ai.ui.components.IDENTITY_CHOICE_PRESETS
                                                    .firstOrNull { it.first == presetDraft }?.second
                                                if (nameDraft == previousLabel || nameDraft == "Axonys") nameDraft = label
                                                presetDraft = preset
                                                // Thème assorti à l'avatar (S3) : proposé
                                                // automatiquement, ajustable juste après.
                                                themeDraft = when (preset) {
                                                    "bibo" -> "turquoise"
                                                    "zephyr" -> "blue"
                                                    "miette" -> "green"
                                                    "felix" -> "rose"
                                                    "brume" -> "violet"
                                                    else -> "violet"
                                                }
                                            }
                                            .padding(4.dp)
                                    ) {
                                        com.axonys.ai.ui.components.ChoiceAvatar(
                                            preset = preset,
                                            selected = selected,
                                            size = if (selected) 64.dp else 52.dp
                                        )
                                        Text(
                                            label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        Text("Thème", style = MaterialTheme.typography.labelLarge)
                        ThemeMode.entries.chunked(4).forEach { rowModes ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                rowModes.forEach { mode ->
                                    FilterChip(
                                        selected = themeDraft == mode.name.lowercase(),
                                        onClick = {
                                            themeDraft = mode.name.lowercase()
                                        },
                                        label = { Text(mode.label, maxLines = 1) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        AxonysPrimaryButton(
                            text = "Appliquer et continuer",
                            onClick = {
                                onApplyOnboardingIdentity(
                                    nameDraft.trim().ifBlank { identityName },
                                    presetDraft,
                                    themeDraft
                                )
                                step = OnboardingStep.DONE
                            }
                        )
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TextButton(
                                onClick = { step = OnboardingStep.SUMMARY },
                                modifier = Modifier.height(48.dp)
                            ) { Text("Retour") }
                            TextButton(
                                onClick = { step = OnboardingStep.DONE },
                                modifier = Modifier.height(48.dp)
                            ) { Text("Passer cette étape") }
                        }
                    }
                }
                OnboardingStep.DONE -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        // Échec de fin d'inscription visible ici aussi (Y3) :
                        // l'écran ne se ferme pas sur un échec silencieux.
                        saveError?.let { message ->
                            OnboardingSaveErrorBanner(message, onRetrySave)
                        }
                        Text(
                            text = if (enteredViaSource) {
                                "Workspace connecté. Bienvenue dans Axonys — ton questionnaire reste modifiable depuis les Réglages."
                            } else {
                                "Onboarding terminé. Bienvenue dans Axonys."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 32.dp)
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

/** Bandeau d'erreur de sauvegarde onboarding, avec Réessayer si disponible. */
@Composable
private fun OnboardingSaveErrorBanner(message: String, onRetrySave: (() -> Unit)?) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
        if (onRetrySave != null) {
            TextButton(onClick = onRetrySave) { Text("Réessayer") }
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
                // Valeur d'abord (audit UI v14) : l'app d'abord, le questionnaire
                // déclaratif ensuite — jamais l'inverse. Tutoiement partout.
                // Play/XR route B (25/12) : cette version est l'application
                // mobile seule — aucun mode lunettes n'est inclus ni à
                // chercher ; le retour du téléphone sert à revenir en
                // arrière (deux appuis sur l'accueil pour quitter).
                text = "Axonys s'utilise ici, sur ton téléphone : tout se fait dans cette application — " +
                    "discuter, suivre tes propositions et tes suivis, ajuster tes réglages. " +
                    "Le bouton retour du téléphone sert à revenir en arrière. " +
                    "Découvre d'abord Axonys : tes propositions arrivent dès l'accueil. " +
                    "Le questionnaire (7 questions) reste modifiable à tout moment depuis les Réglages.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(32.dp))
            AxonysPrimaryButton(
                text = "Découvrir Axonys d'abord",
                onClick = onSkip,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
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
                Text(text = "Répondre au questionnaire d'abord")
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
    "q_fuseau" -> (listOf(TimeZone.getDefault().id) + listOf(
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
    )).distinct()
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
internal fun optionLabelFor(id: String, value: String): String = when (id) {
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
    // q_fuseau retirée (audit v10) : déductible de l'appareil, envoyée par la
    // synchronisation des réglages — jamais une question friction.
    Triple("q_usage_context", "Dans quel contexte utilises-tu Axonys ?", "Pour adapter les suggestions et le ton selon ton activité."),
    Triple("q_objectifs", "Quels sont tes 1 à 3 objectifs actuels ?", "Axonys garde ces objectifs en tête sans créer de tâches automatiques."),
    Triple("q_availability", "Quelles sont tes heures de disponibilité habituelles ?", "Pour les briefings, rappels et planification intelligente."),
    Triple("q_quiet_hours", "Quelles sont tes heures calmes (pas de notifications) ?", "Axonys ne t'enverra aucune notification sur ce créneau."),
    Triple("q_briefing", "À quelle heure souhaites-tu recevoir ton briefing ?", "Pour recevoir un résumé matinal adapté à ton rythme."),
    Triple("q_ton", "Quel ton préfères-tu pour les réponses d'Axonys ?", "Adapte le style à tes attentes : direct, bienveillant, analytique..."),
    Triple("q_anti", "Que ne souhaites-tu pas qu'Axonys te propose ?", "Ces anti-préférences sont respectées dans les propositions (ex: 'pas de pub', 'pas de relance commerciale')."),
    )

/**
 * Écran d'acceptation légale versionnée, avant l'entrée dans le service.
 * Consentements séparés, jamais pré-cochés : le service (requis), la
 * publicité et la capture de notifications (optionnels, refus sans blocage).
 * Le refus sort proprement sans créer de compte ni collecter de données.
 */
@Composable
fun LegalAcceptanceScreen(
    onAccept: (service: Boolean, advertising: Boolean, notifications: Boolean) -> Unit,
    onRefuse: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var serviceChoice by remember { mutableStateOf(false) }
    var advertisingChoice by remember { mutableStateOf(false) }
    var notificationsChoice by remember { mutableStateOf(false) }

    // Textes légaux lus dans l'app (viewer intégré plein écran), jamais le
    // navigateur externe (contrôle v11).
    var legalDocument by remember { mutableStateOf<LegalDocument?>(null) }

    fun openLegalPage(document: LegalDocument) {
        legalDocument = document
    }

    @Composable
    fun consentRow(
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        title: String,
        detail: String
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
        ) {
            androidx.compose.material3.Checkbox(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.size(48.dp)
            )
            Column(modifier = Modifier.weight(1f).padding(top = 10.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    val currentLegal = legalDocument
    if (currentLegal != null) {
        LegalDocumentScreen(currentLegal) { legalDocument = null }
    } else {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        verticalArrangement = Arrangement.Top
    ) {
        Text(
            text = "Confidentialité et conditions",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Version $LEGAL_ACCEPTANCE_VERSION — 15 décembre 2026. " +
                "Lis les textes complets avant d'accepter :",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            // Premier écran vu en revue Play (route B mobile seule, 25/12) :
            // dire en une phrase où se trouve l'expérience — ici, sur le
            // téléphone — pour qu'aucun reviewer ne cherche un mode absent.
            text = "Axonys est une application mobile : après acceptation, tu arrives " +
                "directement dans l'application sur ce téléphone. Le bouton retour " +
                "permet de revenir en arrière ou de quitter.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
        TextButton(onClick = { openLegalPage(LegalDocument.PRIVACY) }) {
            Text("Politique de confidentialité (plein écran)")
        }
        TextButton(onClick = { openLegalPage(LegalDocument.TERMS) }) {
            Text("Conditions générales d'utilisation (plein écran)")
        }
        Spacer(modifier = Modifier.height(16.dp))
        consentRow(
            checked = serviceChoice,
            onCheckedChange = { serviceChoice = it },
            title = "Compte et service Axonys",
            detail = "Traitement nécessaire au service : compte, contenus que tu confies, " +
                "documents joints, mémoire et réglages. Requis pour entrer."
        )
        consentRow(
            checked = advertisingChoice,
            onCheckedChange = { advertisingChoice = it },
            title = "Publicité (AdMob)",
            detail = "Publicités personnalisées via Google AdMob. Optionnel : " +
                "le refus ne bloque pas le service et reste révocable."
        )
        consentRow(
            checked = notificationsChoice,
            onCheckedChange = { notificationsChoice = it },
            title = "Capture de notifications",
            detail = "Lecture des notifications d'autres applications, uniquement " +
                "si tu actives ensuite cette fonction. Optionnel."
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Aucun envoi automatique sans confirmation exacte : Axonys prépare, " +
                "tu confirmes le contenu précis avant tout envoi à l'extérieur.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(24.dp))
        AxonysPrimaryButton(
            text = "Accepter et continuer",
            onClick = { onAccept(serviceChoice, advertisingChoice, notificationsChoice) },
            enabled = serviceChoice,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        TextButton(onClick = onRefuse, modifier = Modifier.fillMaxWidth()) {
            Text("Refuser et quitter")
        }
        Spacer(modifier = Modifier.height(48.dp))
    }
    }
}
