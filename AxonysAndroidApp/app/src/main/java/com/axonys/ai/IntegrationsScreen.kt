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
import com.axonys.ai.ui.components.AxonysDialog
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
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
    onReconnect: () -> Unit = {}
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

    var showAddForm by remember { mutableStateOf(false) }
    var newServerName by remember { mutableStateOf("") }
    var newServerUrl by remember { mutableStateOf("") }
    var newServerTools by remember { mutableStateOf("") }
    var addingServer by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        appScope.launch {
            try {
                val caps = repository.getCapabilities(identityToken)
                capabilities = caps
                val ints = repository.getIntegrations(identityToken)
                integrations = ints.integrations
                val cat = repository.getIntegrationCatalog(identityToken)
                catalog = cat.catalog
            } catch (e: IOException) {
                screenErr = "Réseau indisponible : ${e.message}"
            } catch (e: HttpException) {
                screenErr = "Erreur serveur : ${e.code()}"
            } catch (e: Exception) {
                Log.e("IntegrationsScreen", "Unexpected error loading integrations", e)
                screenErr = "Erreur inattendue"
            } finally {
                loading = false
            }
        }
    }

    fun refresh() {
        loading = true
        appScope.launch {
            try {
                val caps = repository.getCapabilities(identityToken)
                capabilities = caps
                val ints = repository.getIntegrations(identityToken)
                integrations = ints.integrations
            } catch (e: IOException) {
                screenErr = "Réseau indisponible : ${e.message}"
            } catch (e: HttpException) {
                screenErr = "Erreur serveur : ${e.code()}"
            } catch (e: Exception) {
                Log.e("IntegrationsScreen", "Unexpected error refreshing integrations", e)
                screenErr = "Erreur inattendue"
            } finally {
                loading = false
            }
        }
    }

    val workspaceConnected = capabilities?.workspaceConnected ?: false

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
                Text(text = "✕", style = MaterialTheme.typography.labelLarge)
            }
        }
        Text(
            text = "Vos connexions aux services externes. Chaque connexion est isolée par compte et peut être révoquée à tout moment.",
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
            val isAuthError = errMsg.contains("401") || errMsg.contains("expired") || errMsg.contains("Token")
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                Column(
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (isAuthError) "Votre session a expiré." else "Impossible de charger les connecteurs : $errMsg",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isAuthError) Color(0xFFB3261E) else Color(0xFFE1E1E1),
                        modifier = Modifier.padding(16.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    if (isAuthError) {
                        Button(onClick = { onReconnect() }) {
                            Text("Se reconnecter")
                        }
                    } else {
                        Button(onClick = { refresh() }) {
                            Text("Actualiser")
                        }
                    }
                }
            }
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
                                authType = "oauth",
                                toolCount = 3,
                                connected = true,
                                workerEnabled = false,
                                actionRequired = false,
                                iconResId = null
                            ),
                            onConnect = { },
                            onRevoke = { revokeConfirmServerId = "google_workspace" },
                            onEnableWorker = { },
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
                                authType = "oauth",
                                toolCount = 3,
                                connected = false,
                                workerEnabled = false,
                                actionRequired = true,
                                iconResId = null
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
                            isLoading = false
                        )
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
                            appScope.launch {
                                try {
                                    val tools = item.catalogEntry?.get("tools")?.let { it as? List<*> }?.map { it.toString() } ?: emptyList()
                                    repository.setMcpWorkerConsent(identityToken, item.id, tools)
                                    loading = true
                                    val ints = repository.getIntegrations(identityToken)
                                    integrations = ints.integrations
                                    loading = false
                                } catch (e: IOException) {
                                    screenErr = "Réseau indisponible : ${e.message}"
                                    loading = false
                                } catch (e: HttpException) {
                                    screenErr = "Erreur serveur : ${e.code()}"
                                    loading = false
                                } catch (e: Exception) {
                                    Log.e("IntegrationsScreen", "Unexpected error enabling worker consent", e)
                                    screenErr = "Erreur inattendue"
                                    loading = false
                                }
                            }
                        },
                        isLoading = false
                    )
                }

                val declaredIds = integrations.map { it.id }.toSet()
                val availableCatalog = catalog.filter { it.id !in declaredIds }
                if (availableCatalog.isNotEmpty()) {
                    item {
                        Text(
                            text = "Catalogue disponible",
                            style = MaterialTheme.typography.titleMedium.copy(
                                color = Color(0xFF666666)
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
                                authType = if (entry.oauthRequired) "oauth" else "none",
                                toolCount = entry.tools.size,
                                connected = false,
                                workerEnabled = false,
                                actionRequired = true,
                                iconResId = null,
                                catalogEntry = entry.tools.associateWith { it to true }
                            ),
                            onConnect = {
                                newServerName = entry.name
                                newServerUrl = ""
                                newServerTools = entry.tools.joinToString(",")
                                showAddForm = true
                            },
                            onRevoke = { },
                            onEnableWorker = { },
                            isLoading = false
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
                            },
                            onSubmit = { name, url, tools ->
                                showAddForm = false
                                newServerName = ""
                                newServerUrl = ""
                                newServerTools = ""
                                addingServer = true
                                appScope.launch {
                                    try {
                                        repository.registerMcpServer(identityToken, name, url, tools)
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
                            onNameChange = { newServerName = it },
                            onUrlChange = { newServerUrl = it },
                            onToolsChange = { newServerTools = it },
                        )
                    }
                }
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
                onDismiss = { revokeConfirmServerId = null }
            )
        }
    }
}

@Composable
private fun AddServerForm(
    onCancel: () -> Unit,
    onSubmit: (String, String, List<String>) -> Unit,
    isAdding: Boolean,
    initialName: String,
    initialUrl: String,
    initialTools: String,
    onNameChange: (String) -> Unit,
    onUrlChange: (String) -> Unit,
    onToolsChange: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var url by remember { mutableStateOf(initialUrl) }
    var tools by remember { mutableStateOf(initialTools) }

    LaunchedEffect(initialName, initialUrl, initialTools) {
        name = initialName
        url = initialUrl
        tools = initialTools
    }

    val trimmedName = name.trim()
    val trimmedUrl = url.trim()
    val trimmedTools = tools.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    val formValid = trimmedName.isNotEmpty() && trimmedUrl.isNotEmpty() && trimmedTools.isNotEmpty()

    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF5F5F5))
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
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    onClick = { onCancel() },
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    Text("Annuler")
                }
                Button(
                    onClick = { onSubmit(trimmedName, trimmedUrl, trimmedTools) },
                    enabled = !isAdding && formValid,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isAdding) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp))
                    } else {
                        Text("Déclarer")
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
    isLoading: Boolean
) {
    val connected = item.connected
    val statusColor = when (item.status) {
        "connected" -> Color(0xFFE8F5E9).copy(alpha = 0.15f)
        "paused" -> Color(0xFFF3E5F5).copy(alpha = 0.15f)
        "error" -> Color(0xFFFFEBEE).copy(alpha = 0.15f)
        else -> Color(0xFFF5F5F5).copy(alpha = 0.15f)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .clickable { onConnect() },
        colors = CardDefaults.cardColors(containerColor = statusColor.copy(alpha = 0.15f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier.size(32.dp)
                        .background(Color(0xFFF5F5F5), CircleShape),
                    contentAlignment = androidx.compose.ui.Alignment.Center
                ) {
                    Text(
                        text = item.name.first().uppercase().toString(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1C1B1F)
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
                            color = Color(0xFF6200EE)
                        )
                    )
                }
                Text(
                    text = integrationAuthTypeLabel(item.authType),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = Color(0xFF666666)
                    ),
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "${item.toolCount} outil${if (item.toolCount > 1) "s" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
            }

            item.lastCallAt?.let { lastCall ->
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        imageVector = Icons.Default.AccessTime,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = Color(0xFF666666)
                    )
                    Text(
                        text = "Dernier accès : $lastCall",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }

            item.lastError?.let { lastError ->
                Spacer(modifier = Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        imageVector = Icons.Default.Error,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = Color(0xFFB3261E)
                    )
                    Text(
                        text = "Dernière erreur : $lastError",
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = Color(0xFFB3261E)
                        ),
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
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
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text("Activer worker")
                    }
                }
            }
        }
    }
}
