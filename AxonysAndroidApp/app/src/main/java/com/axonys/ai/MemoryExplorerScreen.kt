package com.axonys.ai

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import com.axonys.ai.ui.components.AxonysCaption
import com.axonys.ai.ui.components.AxonysCard
import com.axonys.ai.ui.components.AxonysDialog
import com.axonys.ai.ui.components.AxonysEmptyState
import com.axonys.ai.ui.components.AxonysPrimaryButton
import com.axonys.ai.ui.components.AxonysRadii
import com.axonys.ai.ui.components.AxonysSegment
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysStatusChip
import com.axonys.ai.ui.components.AxonysTone
import kotlinx.coroutines.launch

/**
 * Refonte — explorateur de mémoire 100 % système : fini les emojis
 * (🧠❌📱🗑️), les gris codés en dur (cassés en sombre) et les rayons ad hoc.
 * Logique inchangée (cache hors ligne, suppression explicite).
 */
@Composable
fun MemoryExplorerScreen(
    currentUserId: String,
    repository: AxonysRepository,
    onDismiss: () -> Unit,
    onDeleteFact: suspend (String) -> Boolean
) {
    val context = LocalContext.current
    var memories by remember { mutableStateOf<List<MemoryFact>>(emptyList()) }
    var preferences by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var declaredProfile by remember { mutableStateOf<Map<String, Any>>(emptyMap()) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf(false) }
    var loadAttempt by remember { mutableIntStateOf(0) }
    var deletingFact by remember { mutableStateOf<String?>(null) }
    var deleteError by remember { mutableStateOf(false) }
    var lastFailedDelete by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    var selectedTab by remember { mutableStateOf(0) } // 0: Faits, 1: Préférences, 2: Déclaré par toi
    val scope = rememberCoroutineScope()

    var isOfflineMode by remember { mutableStateOf(false) }

    LaunchedEffect(currentUserId, loadAttempt) {
        isLoading = true
        loadError = false
        isOfflineMode = false
        val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivityManager.activeNetwork
        val capabilities = network?.let(connectivityManager::getNetworkCapabilities)
        val hasValidatedInternet = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

        val prefs = PrefsManager.getEncryptedPrefs(context)
        val gson = com.google.gson.Gson()

        if (!hasValidatedInternet) {
            isOfflineMode = true
            val cachedFactsJson = prefs.getString("cached_facts_$currentUserId", null)
            val cachedPrefsJson = prefs.getString("cached_prefs_$currentUserId", null)
            if (cachedFactsJson != null) {
                try {
                    memories = gson.fromJson(cachedFactsJson, object : com.google.gson.reflect.TypeToken<List<MemoryFact>>() {}.type)
                } catch (e: Exception) { Log.e("MemoryExplorer", "Error parsing cached facts: ${e.message}") }
            }
            if (cachedPrefsJson != null) {
                try {
                    preferences = gson.fromJson(cachedPrefsJson, object : com.google.gson.reflect.TypeToken<Map<String, String>>() {}.type)
                } catch (e: Exception) { Log.e("MemoryExplorer", "Error parsing cached prefs: ${e.message}") }
            }
            val cachedDeclaredJson = prefs.getString("cached_declared_$currentUserId", null)
            if (cachedDeclaredJson != null) {
                try {
                    declaredProfile = gson.fromJson(cachedDeclaredJson, object : com.google.gson.reflect.TypeToken<Map<String, Any>>() {}.type) ?: emptyMap()
                } catch (e: Exception) { Log.e("MemoryExplorer", "Error parsing cached declared profile: ${e.message}") }
            }
            isLoading = false
            if (memories.isEmpty() && preferences.isEmpty() && declaredProfile.isEmpty()) {
                loadError = true
            }
            return@LaunchedEffect
        }

        try {
            val responseFacts = repository.getMemory(currentUserId)
            memories = responseFacts.facts
            val responsePrefs = repository.getPreferences(currentUserId)
            preferences = responsePrefs.preferences

            prefs.edit()
                .putString("cached_facts_$currentUserId", gson.toJson(memories))
                .putString("cached_prefs_$currentUserId", gson.toJson(preferences))
                .apply()

            // Charger la fiche déclarée (profil Board, owner-scoped via jeton).
            try {
                val identityToken = AuthManager.getFreshIdentityToken(context)
                if (identityToken != null) {
                    val declared = repository.getDeclaredProfile(identityToken)
                    val rawProfile = declared["profile"] as? Map<*, *> ?: emptyMap<Any, Any>()
                    declaredProfile = rawProfile.entries
                        .mapNotNull { (rawKey, rawValue) ->
                            (rawKey as? String)?.let { key -> key to (rawValue ?: "") }
                        }
                        .toMap()
                    prefs.edit()
                        .putString("cached_declared_$currentUserId", gson.toJson(declaredProfile))
                        .apply()
                }
            } catch (e: Exception) {
                Log.w("MemoryExplorer", "Failed to load declared profile: ${e.message}")
            }
        } catch (e: Exception) {
            Log.e("MemoryExplorer", "Error: ${e.message}")
            val cachedFactsJson = prefs.getString("cached_facts_$currentUserId", null)
            val cachedPrefsJson = prefs.getString("cached_prefs_$currentUserId", null)
            if (cachedFactsJson != null) {
                try {
                    memories = gson.fromJson(cachedFactsJson, object : com.google.gson.reflect.TypeToken<List<MemoryFact>>() {}.type)
                    isOfflineMode = true
                } catch (e2: Exception) { Log.e("MemoryExplorer", "Cache parse error: ${e2.message}") }
            }
            if (cachedPrefsJson != null) {
                try {
                    preferences = gson.fromJson(cachedPrefsJson, object : com.google.gson.reflect.TypeToken<Map<String, String>>() {}.type)
                    isOfflineMode = true
                } catch (e2: Exception) { Log.e("MemoryExplorer", "Cache parse error: ${e2.message}") }
            }
            if (memories.isEmpty() && preferences.isEmpty() && declaredProfile.isEmpty()) {
                loadError = true
            }
        } finally {
            isLoading = false
        }
    }

    // Suppression en deux temps (destructive = confirmation explicite).
    confirmDelete?.let { fact ->
        AxonysDialog(
            title = "Oublier ce fait ?",
            message = "Axonys ne l’utilisera plus. Irréversible.",
            confirmLabel = "Oublier",
            onConfirm = {
                confirmDelete = null
                if (deletingFact == null) {
                    deletingFact = fact
                    deleteError = false
                    scope.launch {
                        try {
                            if (onDeleteFact(fact)) {
                                memories = memories.filter { it.fact != fact }
                                lastFailedDelete = null
                            } else {
                                deleteError = true
                                lastFailedDelete = fact
                            }
                        } catch (e: Exception) {
                            Log.e("MemoryExplorer", "Delete error: ${e.message}")
                            deleteError = true
                            lastFailedDelete = fact
                        } finally {
                            deletingFact = null
                        }
                    }
                }
            },
            dismissLabel = "Garder",
            onDismiss = { confirmDelete = null },
            danger = true
        )
    }

    Box(
        modifier = Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.8f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.9f).fillMaxHeight(0.8f)
                .clickable(onClick = {}),
            shape = RoundedCornerShape(AxonysRadii.dialog),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = AxonysSpacing.xs
        ) {
            Column(modifier = Modifier.padding(AxonysSpacing.xl)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Mémoire",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Fermer",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                AxonysCaption(text = "Ce que Axonys a retenu sur vous. Un fait s’oublie explicitement, jamais par tap anodin.")
                Spacer(modifier = Modifier.height(AxonysSpacing.sm))

                if (isOfflineMode) {
                    AxonysStatusChip(text = "Hors-ligne : données en cache", tone = AxonysTone.Warning)
                    Spacer(modifier = Modifier.height(AxonysSpacing.sm))
                }

                if (deleteError) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "La suppression a échoué. Réessayez.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                deleteError = false
                                lastFailedDelete?.let { confirmDelete = it }
                            },
                            enabled = lastFailedDelete != null
                        ) { Text("Réessayer") }
                    }
                    Spacer(modifier = Modifier.height(AxonysSpacing.xs))
                }

                if (isLoading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                } else if (loadError) {
                    AxonysEmptyState(
                        title = "Mémoire inaccessible",
                        subtitle = "Aucune donnée locale ni connexion. Réessaie.",
                        actionLabel = "Réessayer",
                        onAction = { loadAttempt++ }
                    )
                } else {
                    AxonysSegment(
                        options = listOf("Faits", "Préférences", "Déclaré par toi"),
                        selected = selectedTab,
                        onSelect = { selectedTab = it }
                    )
                    Spacer(modifier = Modifier.height(AxonysSpacing.sm))

                    if (selectedTab == 0) {
                        if (memories.isEmpty()) {
                            AxonysEmptyState(
                                title = "Rien mémorisé",
                                subtitle = "Axonys n’a pas encore retenu de faits."
                            )
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                                itemsIndexed(memories, key = { index, item -> "$index:${item.fact}" }) { _, item ->
                                    MemoryFactRow(
                                        item = item,
                                        deleting = deletingFact == item.fact,
                                        deleteEnabled = deletingFact == null,
                                        onDelete = { confirmDelete = item.fact }
                                    )
                                }
                            }
                        }
                    } else if (selectedTab == 1) {
                        if (preferences.isEmpty()) {
                            AxonysEmptyState(
                                title = "Aucune préférence",
                                subtitle = "Dis à Axonys comment tu aimes travailler."
                            )
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                                items(preferences.toList(), key = { it.first }) { entry ->
                                    MemoryPrefRow(key = entry.first, value = entry.second)
                                }
                            }
                        }
                    } else {
                        // Onglet "Déclaré par toi"
                        if (declaredProfile.isEmpty()) {
                            AxonysEmptyState(
                                title = "Fiche non renseignée",
                                subtitle = "Remplis ton onboarding pour créer ta fiche déclarée."
                            )
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                                items(declaredProfile.entries.toList(), key = { it.key }) { entry ->
                                    DeclaredProfileRow(
                                        label = onboardingQuestionLabel(entry.key),
                                        value = entry.value
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Ligne de fait pure : texte, date discrète, oubli en deux temps. */
@Composable
fun MemoryFactRow(
    item: MemoryFact,
    deleting: Boolean,
    deleteEnabled: Boolean,
    onDelete: () -> Unit
) {
    AxonysCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(item.fact, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                item.timestamp?.split(" ")?.firstOrNull()?.takeIf { it.isNotBlank() }?.let {
                    AxonysCaption(text = it)
                }
            }
            IconButton(
                onClick = onDelete,
                enabled = deleteEnabled && !deleting
            ) {
                if (deleting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(AxonysSpacing.lg),
                        strokeWidth = AxonysSpacing.xs,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Oublier ce fait",
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}

/** Ligne de préférence pure : clé discrète, valeur en avant. */
@Composable
fun MemoryPrefRow(key: String, value: String) {
    AxonysCard {
        Column {
            AxonysCaption(text = key)
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Ligne de fiche déclarée : libellé lisible + valeur, style similaire aux faits. */
@Composable
fun DeclaredProfileRow(label: String, value: Any) {
    AxonysCard {
        Column {
            AxonysCaption(text = label)
            Text(
                when (value) {
                    is List<*> -> value.joinToString(", ")
                    is Map<*, *> -> value.entries.joinToString(", ") { "${it.key}=${it.value}" }
                    else -> value.toString()
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
