package com.axonys.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import com.axonys.ai.ui.components.AxonysCaption
import com.axonys.ai.ui.components.AxonysDialog
import com.axonys.ai.ui.components.AxonysErrorState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import android.content.Intent
import android.net.Uri
import android.util.Log
import retrofit2.HttpException
import java.io.IOException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IntegrationsScreen(
    identityToken: String,
    onClose: () -> Unit = {},
    onNavigateToPage: (Int) -> Unit = {},
    onReconnect: () -> Unit = {},
    identityTokenLoading: Boolean = false,
    loadData: Boolean = true,
    refreshSignal: Int = 0
) {
    val context = LocalContext.current
    val appScope = remember { CoroutineScope(Job() + Dispatchers.Main) }
    val repository = remember { AxonysRepository() }

    var capabilities by remember { mutableStateOf<CapabilitiesResponse?>(null) }
    var integrations by remember { mutableStateOf<List<IntegrationItem>>(emptyList()) }
    var catalog by remember { mutableStateOf<List<IntegrationCatalogEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var screenErr: String? by remember { mutableStateOf(null) }
    var revokeConfirmServerId by remember { mutableStateOf<String?>(null) }
    var workerConsentServerId by remember { mutableStateOf<String?>(null) }
    var workerConsentTools by remember { mutableStateOf<Set<String>>(emptySet()) }
    var serverActionLoadingId by remember { mutableStateOf<String?>(null) }
    // Phase 6 : accès Google réellement accordés + quarantaine e-mail niveau 0.
    var googleStatus by remember { mutableStateOf<GoogleOAuthStatusResponse?>(null) }
    var quarantine by remember { mutableStateOf<List<EmailQuarantineItem>>(emptyList()) }
    var quarantineBusyId by remember { mutableStateOf<String?>(null) }
    var quarantineNotice by remember { mutableStateOf<String?>(null) }

    var showAddForm by remember { mutableStateOf(false) }
    var newServerName by remember { mutableStateOf("") }
    var newServerUrl by remember { mutableStateOf("") }
    var newServerTools by remember { mutableStateOf("") }
    var newServerBearer by remember { mutableStateOf("") }
    var newServerOauthRequired by remember { mutableStateOf(false) }
    var addingServer by remember { mutableStateOf(false) }

    LaunchedEffect(identityToken, identityTokenLoading, loadData, refreshSignal) {
        if (!loadData) {
            loading = false
            screenErr = null
            return@LaunchedEffect
        }
        if (identityTokenLoading) {
            loading = true
            screenErr = null
            return@LaunchedEffect
        }
        if (!AuthManager.isPlausibleJwt(identityToken) || AuthManager.isExpiredJwt(identityToken)) {
            loading = false
            screenErr = "AUTH_REQUIRED"
            return@LaunchedEffect
        }

        loading = true
        screenErr = null
        try {
            val caps = repository.getCapabilities(identityToken)
            capabilities = caps
            val ints = repository.getIntegrations(identityToken)
            integrations = ints.integrations
            val cat = repository.getIntegrationCatalog(identityToken)
            catalog = cat.catalog
            googleStatus = runCatching { repository.getGoogleOAuthStatus(identityToken) }.getOrNull()
            quarantine = runCatching { repository.getEmailQuarantine(identityToken).quarantine }
                .getOrDefault(emptyList())
        } catch (e: IOException) {
            screenErr = "Réseau indisponible : ${e.message}"
        } catch (e: HttpException) {
            screenErr = if (e.code() == 401) "AUTH_REQUIRED" else "Erreur serveur : ${e.code()}"
        } catch (e: Exception) {
            Log.e("IntegrationsScreen", "Unexpected error loading integrations", e)
            screenErr = "Erreur inattendue"
        } finally {
            loading = false
        }
    }

    fun refresh() {
        if (identityTokenLoading) {
            loading = true
            return
        }
        if (!AuthManager.isPlausibleJwt(identityToken) || AuthManager.isExpiredJwt(identityToken)) {
            screenErr = "AUTH_REQUIRED"
            loading = false
            return
        }
        loading = true
        screenErr = null
        appScope.launch {
            try {
                val caps = repository.getCapabilities(identityToken)
                capabilities = caps
                val ints = repository.getIntegrations(identityToken)
                integrations = ints.integrations
                googleStatus = runCatching { repository.getGoogleOAuthStatus(identityToken) }.getOrNull()
                quarantine = runCatching { repository.getEmailQuarantine(identityToken).quarantine }
                    .getOrDefault(emptyList())
            } catch (e: IOException) {
                screenErr = "Réseau indisponible : ${e.message}"
            } catch (e: HttpException) {
                screenErr = if (e.code() == 401) "AUTH_REQUIRED" else "Erreur serveur : ${e.code()}"
            } catch (e: Exception) {
                Log.e("IntegrationsScreen", "Unexpected error refreshing integrations", e)
                screenErr = "Erreur inattendue"
            } finally {
                loading = false
            }
        }
    }

    val workspaceConnected = capabilities?.workspace_connected ?: false

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Connecteurs",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.weight(1f).padding(bottom = 8.dp)
            )
            IconButton(
                onClick = { onClose() },
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Fermer",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text(
            text = "Tes connexions aux services externes. Chaque connexion est isolée par compte et peut être révoquée à tout moment.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(bottom = 16.dp)
        )

        if (loading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else if (screenErr != null) {
            val errMsg = screenErr!!
            val isAuthError = errMsg == "AUTH_REQUIRED" || errMsg.contains("401") || errMsg.contains("expired") || errMsg.contains("Token")
            // Phase 9 (§12) : état erreur partagé, cause humaine — jamais
            // le code/message serveur brut à l'écran.
            AxonysErrorState(
                message = if (isAuthError) {
                    "Ta session a expiré."
                } else {
                    "Impossible de charger les connecteurs. Vérifie ta connexion, puis réessaie."
                },
                actionLabel = if (isAuthError) "Se reconnecter" else "Réessayer",
                onAction = if (isAuthError) ({ onReconnect() }) else ({ refresh() })
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                if (workspaceConnected) {
                    item {
                        IntegrationCard(
                            item = IntegrationItem(
                                id = "google_workspace",
                                kind = "workspace",
                                name = "Google Workspace",
                                status = "connected",
                                auth_type = "oauth",
                                tool_count = 3,
                                connected = true,
                                worker_enabled = false,
                                action_required = false,
                                icon_res_id = null
                            ),
                            onConnect = { },
                            onRevoke = { revokeConfirmServerId = "google_workspace" },
                            onEnableWorker = { },
                            onToggleStatus = { },
                            isLoading = false
                        )
                    }
                } else {
                    item {
                        IntegrationCard(
                            item = IntegrationItem(
                                id = "google_workspace",
                                kind = "workspace",
                                name = "Google Workspace",
                                status = "pending",
                                auth_type = "oauth",
                                tool_count = 3,
                                connected = false,
                                worker_enabled = false,
                                action_required = true,
                                icon_res_id = null
                            ),
                            onConnect = {
                                appScope.launch {
                                    try {
                                        val url = repository.startGoogleOAuth(identityToken)
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(url.authorization_url)))
                                    } catch (e: IOException) {
                                        screenErr = "Réseau indisponible : ${e.message}"
                                    } catch (e: HttpException) {
                                        screenErr = "Erreur serveur : ${e.code()}"
                                    } catch (e: Exception) {
                                        Log.e("IntegrationsScreen", "Unexpected error starting Google OAuth", e)
                                        screenErr = "Erreur inattendue"
                                    }
                                }
                            },
                            onRevoke = { },
                            onEnableWorker = { },
                            onToggleStatus = { },
                            isLoading = false
                        )
                    }
                }

                // Accès Google réellement accordés (Phase 6) : lecture seule
                // par défaut, écriture seulement si le scope a été accordé.
                val grantedLines = buildList {
                    googleStatus?.sources?.get("gmail")?.let { source ->
                        if (source.granted) add(
                            "Gmail : lecture" +
                                if (source.can_compose) " + brouillons et envoi confirmé" else ""
                        )
                    }
                    googleStatus?.sources?.get("calendar")?.let { source ->
                        if (source.granted) add(
                            "Agenda : lecture" + if (source.can_write) " + écriture" else ""
                        )
                    }
                    googleStatus?.sources?.get("drive")?.let { source ->
                        if (source.granted) add("Drive : lecture")
                    }
                }
                if (grantedLines.isNotEmpty()) {
                    item {
                        Column(modifier = Modifier.padding(top = 8.dp)) {
                            Text(
                                "Accès accordés",
                                style = MaterialTheme.typography.titleSmall
                            )
                            grantedLines.forEach { line ->
                                Text(
                                    "• $line",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                items(integrations) { item ->
                    IntegrationCard(
                        item = item,
                        onConnect = {
                            appScope.launch {
                                try {
                                    val url = repository.startMcpOAuth(identityToken, item.id)
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(url.authorization_url)))
                                } catch (e: IOException) {
                                    screenErr = "Réseau indisponible : ${e.message}"
                                } catch (e: HttpException) {
                                    screenErr = "Erreur serveur : ${e.code()}"
                                } catch (e: Exception) {
                                    Log.e("IntegrationsScreen", "Unexpected error starting MCP OAuth", e)
                                    screenErr = "Erreur inattendue"
                                }
                            }
                        },
                        onRevoke = { revokeConfirmServerId = item.id },
                        onEnableWorker = {
                            workerConsentServerId = item.id
                            workerConsentTools = integrationToolNames(item).toSet()
                        },
                        onToggleStatus = {
                            appScope.launch {
                                val nextStatus = if (item.status == "paused") "active" else "paused"
                                serverActionLoadingId = item.id
                                try {
                                    repository.setMcpServerStatus(identityToken, item.id, nextStatus)
                                    refresh()
                                } catch (e: IOException) {
                                    screenErr = "Réseau indisponible : ${e.message}"
                                } catch (e: HttpException) {
                                    screenErr = "Erreur serveur : ${e.code()}"
                                } catch (e: Exception) {
                                    Log.e("IntegrationsScreen", "Unexpected error changing MCP status", e)
                                    screenErr = "Erreur inattendue"
                                } finally {
                                    serverActionLoadingId = null
                                }
                            }
                        },
                        isLoading = serverActionLoadingId == item.id,
                        mcpWorkerEnabled = capabilities?.mcp_worker_enabled == true
                    )
                }

                // Quarantaine e-mail niveau 0 (Phase 6) : libérable en
                // proposition Décisions ou jetable, jamais silencieuse.
                if (quarantine.isNotEmpty()) {
                    item {
                        Column(modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)) {
                            Text(
                                "E-mails en quarantaine",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                            AxonysCaption(
                                text = "Copies reçues mises de côté (authentification ou " +
                                    "contenu douteux). Libère pour en faire une proposition " +
                                    "en Décisions, ou jette définitivement."
                            )
                        }
                    }
                    items(quarantine, key = { it.id }) { row ->
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            Text(
                                row.subject.ifBlank { "(sans objet)" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2
                            )
                            Text(
                                listOfNotNull(
                                    row.from_address.takeIf { it.isNotBlank() },
                                    row.reason.takeIf { it.isNotBlank() },
                                    row.attachment_names.takeIf { it.isNotEmpty() }
                                        ?.joinToString(", ")
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                            row.body_excerpt?.takeIf { it.isNotBlank() }?.let { excerpt ->
                                Text(
                                    excerpt,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    onClick = {
                                        quarantineBusyId = row.id
                                        appScope.launch {
                                            try {
                                                repository.releaseEmailQuarantine(identityToken, row.id)
                                                quarantine = quarantine.filter { it.id != row.id }
                                                quarantineNotice =
                                                    "Copie libérée : proposition ajoutée à Décider."
                                            } catch (e: Exception) {
                                                quarantineNotice =
                                                    "Libération impossible pour le moment. Réessaie."
                                            } finally {
                                                quarantineBusyId = null
                                            }
                                        }
                                    },
                                    enabled = quarantineBusyId == null,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) { Text("Libérer") }
                                TextButton(
                                    onClick = {
                                        quarantineBusyId = row.id
                                        appScope.launch {
                                            try {
                                                repository.discardEmailQuarantine(identityToken, row.id)
                                                quarantine = quarantine.filter { it.id != row.id }
                                                quarantineNotice = "Copie jetée définitivement."
                                            } catch (e: Exception) {
                                                quarantineNotice =
                                                    "Suppression impossible pour le moment. Réessaie."
                                            } finally {
                                                quarantineBusyId = null
                                            }
                                        }
                                    },
                                    enabled = quarantineBusyId == null,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) { Text("Jeter") }
                            }
                        }
                    }
                    quarantineNotice?.let { notice ->
                        item {
                            Text(
                                notice,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                    }
                }

                val availableCatalog = availableCatalogEntries(
                    catalog, integrations.map { it.name }, workspaceConnected
                )
                if (availableCatalog.isNotEmpty()) {
                    item {
                        Text(
                            text = "Catalogue disponible",
                            style = MaterialTheme.typography.titleMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                        )
                    }
                    items(availableCatalog) { entry ->
                        IntegrationCard(
                            item = IntegrationItem(
                                id = entry.id,
                                kind = entry.kind,
                                name = entry.name,
                                status = "pending",
                                auth_type = if (entry.oauth_required) "oauth" else "none",
                                tool_count = entry.tools.size,
                                connected = false,
                                worker_enabled = false,
                                action_required = true,
                                icon_res_id = null,
                                catalog_entry = entry.tools.associateWith { it to true }
                            ),
                            onConnect = {
                                newServerName = entry.name
                                newServerUrl = entry.url
                                newServerTools = entry.tools.joinToString(",")
                                newServerBearer = ""
                                newServerOauthRequired = entry.oauth_required
                                showAddForm = true
                            },
                            onRevoke = { },
                            onEnableWorker = { },
                            onToggleStatus = { },
                            isLoading = false,
                            description = entry.description
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedButton(
                        onClick = {
                            newServerName = ""
                            newServerUrl = ""
                            newServerTools = ""
                            newServerBearer = ""
                            newServerOauthRequired = false
                            showAddForm = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Déclarer un nouveau serveur MCP")
                    }
                }

                if (showAddForm) {
                    item {
                        AddServerForm(
                            onCancel = {
                                showAddForm = false
                                newServerName = ""
                                newServerUrl = ""
                                newServerTools = ""
                                newServerBearer = ""
                            },
                            onSubmit = { name, url, tools, bearer ->
                                showAddForm = false
                                newServerName = ""
                                newServerUrl = ""
                                newServerTools = ""
                                newServerBearer = ""
                                addingServer = true
                                appScope.launch {
                                    try {
                                        // 1) Déclarer le serveur (idempotent) puis récupérer son id.
                                        val registered = repository.registerMcpServer(identityToken, name, url, tools)
                                        val newId = registered.server.id
                                        // 2) Finaliser l'auth selon le connecteur.
                                        when {
                                            newServerOauthRequired -> {
                                                val oauth = repository.startMcpOAuth(identityToken, newId)
                                                if (oauth.authorization_url.isNotBlank()) {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW, Uri.parse(oauth.authorization_url)))
                                                } else {
                                                    screenErr = "OAuth indisponible pour ce serveur (réglage opérateur)."
                                                }
                                            }
                                            bearer.isNotBlank() -> {
                                                repository.setMcpServerAuth(identityToken, newId, bearer)
                                            }
                                            // Aucune auth requise : serveur déclaré et actif, rien à poser.
                                        }
                                        refresh()
                                    } catch (e: IOException) {
                                        screenErr = "Réseau indisponible : ${e.message}"
                                    } catch (e: HttpException) {
                                        screenErr = "Erreur serveur : ${e.code()}"
                                    } catch (e: Exception) {
                                        Log.e("IntegrationsScreen", "Unexpected error registering MCP server", e)
                                        screenErr = "Erreur inattendue"
                                    } finally {
                                        addingServer = false
                                    }
                                }
                            },
                            isAdding = addingServer,
                            initialName = newServerName,
                            initialUrl = newServerUrl,
                            initialTools = newServerTools,
                            initialBearer = newServerBearer,
                            oauthRequired = newServerOauthRequired,
                            onNameChange = { newServerName = it },
                            onUrlChange = { newServerUrl = it },
                            onToolsChange = { newServerTools = it },
                            onBearerChange = { newServerBearer = it },
                        )
                    }
                }
            }
        }

        workerConsentServerId?.let { serverId ->
            val item = integrations.firstOrNull { it.id == serverId }
            val availableTools = item?.let(::integrationToolNames).orEmpty()
            if (item?.worker_enabled == true) {
                AxonysDialog(
                    title = "Révoquer l’accès worker ?",
                    message = "Le worker ne pourra plus lire ce connecteur en arrière-plan. La connexion OAuth ou Bearer reste intacte.",
                    confirmLabel = "Révoquer worker",
                    onConfirm = {
                        workerConsentServerId = null
                        appScope.launch {
                            try {
                                repository.revokeMcpWorkerConsent(identityToken, serverId)
                                refresh()
                            } catch (e: IOException) {
                                screenErr = "Réseau indisponible : ${e.message}"
                            } catch (e: HttpException) {
                                screenErr = "Erreur serveur : ${e.code()}"
                            } catch (e: Exception) {
                                Log.e("IntegrationsScreen", "Unexpected error revoking worker consent", e)
                                screenErr = "Erreur inattendue"
                            }
                        }
                    },
                    dismissLabel = "Annuler",
                    onDismiss = { workerConsentServerId = null }
                )
            } else {
                AlertDialog(
                    onDismissRequest = { workerConsentServerId = null },
                    title = { Text("Autoriser les lectures en arrière-plan ?") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Choisis uniquement les outils dont le worker a besoin. Aucun outil d’écriture ne sera autorisé.")
                            availableTools.forEach { tool ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = tool in workerConsentTools,
                                        onCheckedChange = { checked ->
                                            workerConsentTools = if (checked) {
                                                workerConsentTools + tool
                                            } else {
                                                workerConsentTools - tool
                                            }
                                        }
                                    )
                                    Text(tool)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = workerConsentTools.isNotEmpty()
                                && capabilities?.mcp_worker_enabled == true,
                            onClick = {
                                val tools = workerConsentTools.toList()
                                workerConsentServerId = null
                                appScope.launch {
                                    try {
                                        repository.setMcpWorkerConsent(identityToken, serverId, tools)
                                        refresh()
                                    } catch (e: IOException) {
                                        screenErr = "Réseau indisponible : ${e.message}"
                                    } catch (e: HttpException) {
                                        screenErr = "Erreur serveur : ${e.code()}"
                                    } catch (e: Exception) {
                                        Log.e("IntegrationsScreen", "Unexpected error enabling worker consent", e)
                                        screenErr = "Erreur inattendue"
                                    }
                                }
                            }
                        ) { Text("Autoriser") }
                    },
                    dismissButton = {
                        TextButton(onClick = { workerConsentServerId = null }) {
                            Text("Annuler")
                        }
                    }
                )
            }
        }

        revokeConfirmServerId?.let { serverId ->
            AxonysDialog(
                title = "Révoquer ce connecteur ?",
                message = "La connexion sera supprimée et les appels de fond arrêtés. Cette action est irréversible.",
                confirmLabel = "Révoquer",
                onConfirm = {
                    revokeConfirmServerId = null
                    appScope.launch {
                        try {
                            if (serverId == "google_workspace") {
                                repository.disconnectGoogleOAuth(identityToken)
                            } else {
                                runCatching {
                                    repository.revokeMcpWorkerConsent(identityToken, serverId)
                                }
                                repository.clearMcpServerAuth(identityToken, serverId)
                            }
                            refresh()
                        } catch (e: IOException) {
                            screenErr = "Réseau indisponible : ${e.message}"
                        } catch (e: HttpException) {
                            screenErr = "Erreur serveur : ${e.code()}"
                        } catch (e: Exception) {
                            Log.e("IntegrationsScreen", "Unexpected error revoking worker consent", e)
                            screenErr = "Erreur inattendue"
                        }
                    }
                },
                dismissLabel = "Annuler",
                onDismiss = { revokeConfirmServerId = null }
            )
        }
    }
}

private fun integrationToolNames(item: IntegrationItem): List<String> {
    val catalogTools = item.catalog_entry?.get("tools")
    val tools = when (catalogTools) {
        is List<*> -> catalogTools.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }
        is Map<*, *> -> catalogTools.keys.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }
        else -> item.catalog_entry?.keys
            ?.mapNotNull { it.trim().takeIf(String::isNotBlank) }
            .orEmpty()
    }
    return tools.distinct()
}

@Composable
private fun AddServerForm(
    onCancel: () -> Unit,
    onSubmit: (String, String, List<String>, String) -> Unit,
    isAdding: Boolean,
    initialName: String,
    initialUrl: String,
    initialTools: String,
    initialBearer: String,
    oauthRequired: Boolean,
    onNameChange: (String) -> Unit,
    onUrlChange: (String) -> Unit,
    onToolsChange: (String) -> Unit,
    onBearerChange: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var url by remember { mutableStateOf(initialUrl) }
    var tools by remember { mutableStateOf(initialTools) }
    var bearer by remember { mutableStateOf(initialBearer) }

    LaunchedEffect(initialName, initialUrl, initialTools, initialBearer) {
        name = initialName
        url = initialUrl
        tools = initialTools
        bearer = initialBearer
    }

    val trimmedName = name.trim()
    val trimmedUrl = url.trim()
    val trimmedTools = tools.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    // OAuth : la clé n'est pas requise (redirection navigateur). Sinon, clé optionnelle.
    val formValid = trimmedName.isNotEmpty() && trimmedUrl.isNotEmpty() && trimmedTools.isNotEmpty()

    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Déclarer un nouveau serveur MCP",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            OutlinedTextField(
                value = name,
                onValueChange = { onNameChange(it); name = it },
                label = { Text("Nom du serveur") },
                placeholder = { Text("ex. Sentry") },
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            )

            OutlinedTextField(
                value = url,
                onValueChange = { onUrlChange(it); url = it },
                label = { Text("URL du serveur MCP (https)") },
                placeholder = { Text("https://mcp.sentry.dev/mcp") },
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            )

            OutlinedTextField(
                value = tools,
                onValueChange = { onToolsChange(it); tools = it },
                label = { Text("Outils de lecture (séparés par des virgules)") },
                placeholder = { Text("list-issues, get-event") },
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            )

            if (oauthRequired) {
                AxonysCaption(
                    text = "Ce connecteur utilise une connexion navigateur (OAuth) : la redirection s'ouvrira après déclaration.",
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            } else {
                OutlinedTextField(
                    value = bearer,
                    onValueChange = { onBearerChange(it); bearer = it },
                    label = { Text("Clé d'accès (Bearer, optionnel)") },
                    placeholder = { Text("Laisser vide si le serveur est en libre accès") },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    onClick = { onCancel() },
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    Text("Annuler")
                }
                Button(
                    onClick = { onSubmit(trimmedName, trimmedUrl, trimmedTools, bearer.trim()) },
                    enabled = !isAdding && formValid,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isAdding) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp))
                    } else {
                        Text(if (oauthRequired) "Déclarer et connecter" else "Déclarer")
                    }
                }
            }
        }
    }
}

@Composable
private fun IntegrationCard(
    item: IntegrationItem,
    onConnect: () -> Unit,
    onRevoke: () -> Unit,
    onEnableWorker: () -> Unit,
    onToggleStatus: () -> Unit,
    isLoading: Boolean,
    mcpWorkerEnabled: Boolean = false,
    description: String? = null
) {
    val connected = item.connected
    val statusColor = when (item.status) {
        "connected" -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
        "paused" -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f)
        "error" -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.3f)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .clickable { onConnect() },
        colors = CardDefaults.cardColors(containerColor = statusColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier.size(32.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow, CircleShape),
                    contentAlignment = androidx.compose.ui.Alignment.Center
                ) {
                    Text(
                        text = item.name.first().uppercase().toString(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                    Text(
                        text = integrationStatusLabel(item.status),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.primary
                        )
                    )
                }
                Text(
                    text = integrationAuthTypeLabel(item.auth_type),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "${item.tool_count} outil${if (item.tool_count > 1) "s" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
            }
            description?.takeIf { it.isNotBlank() }?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            item.last_call_at?.let { lastCall ->
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        imageVector = Icons.Default.AccessTime,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Dernier accès : ${TaskDeadlineCodec.display(lastCall)}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }

            item.last_error?.let { lastError ->
                Spacer(modifier = Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        imageVector = Icons.Default.Error,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "Le dernier appel à ce service a échoué.",
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }

            if (item.action_required) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Action requise : reconnecter ou accorder les droits nécessaires.",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.error
                    )
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                if (connected) {
                    FilledTonalButton(
                        onClick = { onRevoke() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Révoquer")
                    }
                } else {
                    OutlinedButton(
                        onClick = { onConnect() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Connecter")
                    }
                }

                if (connected) {
                    OutlinedButton(
                        onClick = { onEnableWorker() },
                        enabled = mcpWorkerEnabled,
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text(
                            if (!mcpWorkerEnabled) "Worker indisponible"
                            else if (item.worker_enabled) "Worker actif"
                            else "Activer worker"
                        )
                    }
                }
            }
            if (connected && item.kind == "mcp") {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onToggleStatus,
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp))
                    } else {
                        Text(if (item.status == "paused") "Reprendre le connecteur" else "Mettre en pause")
                    }
                }
            }
        }
    }
}
