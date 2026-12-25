package com.axonys.ai.ui.components

import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Documents légaux affichés **dans l'app** (viewer intégré plein écran),
 * jamais dans le navigateur externe (contrôle v11 : le libellé « plein
 * écran » ne doit plus ouvrir Chrome). URLs publiques fixes, aucun JS.
 */
enum class LegalDocument(
    val url: String,
    val title: String,
    val assetFile: String,
    /** Version affichée à l'écran ; doit rester celle de l'asset embarqué
     *  (verrouillé par LegalDocumentTest contre le HTML réellement lu). */
    val version: String,
    val updatedLabel: String,
) {
    PRIVACY("https://axonysai.free.fr/privacy.html", "Politique de confidentialité", "privacy.html", "2.4", "15 décembre 2026"),
    TERMS("https://axonysai.free.fr/terms.html", "Conditions générales d'utilisation", "terms.html", "1.1", "11 décembre 2026"),
}

/**
 * Navigation restreinte (contrôle v13) : le WebView légal ne charge que
 * l'asset embarqué du document affiché et, en repli, son URL officielle
 * exacte. Tout lien (versions EN, externe, autre asset) est annulé.
 */
fun legalUrlAllowed(url: String?, document: LegalDocument): Boolean =
    url == "file:///android_asset/legal/${document.assetFile}" || url == document.url

@Composable
fun LegalDocumentScreen(document: LegalDocument, onClose: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(AxonysSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, modifier = Modifier.padding(AxonysSpacing.xs)) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Retour",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Column {
                Text(
                    text = document.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Version ${document.version} · ${document.updatedLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    // Hors ligne d'abord (assets embarqués v12) ; si l'asset
                    // est illisible, repli unique sur la page distante.
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean = !legalUrlAllowed(request.url.toString(), document)

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            if (request.isForMainFrame &&
                                request.url.toString().startsWith("file:///android_asset/") &&
                                view.url != document.url
                            ) {
                                view.loadUrl(document.url)
                            }
                        }
                    }
                    settings.javaScriptEnabled = false
                    settings.domStorageEnabled = false
                    loadUrl("file:///android_asset/legal/${document.assetFile}")
                }
            },
        )
    }
}
