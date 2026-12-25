package com.axonys.ai

import com.axonys.ai.ui.components.LegalDocument
import com.axonys.ai.ui.components.legalUrlAllowed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LegalDocumentTest {
    @Test fun legalDocumentsPointToInAppHttpsPages() {
        // Contrôle v11 : les textes légaux s'ouvrent dans l'app (viewer
        // intégré), jamais dans le navigateur externe.
        assertEquals("https://axonysai.free.fr/privacy.html", LegalDocument.PRIVACY.url)
        assertEquals("https://axonysai.free.fr/terms.html", LegalDocument.TERMS.url)
        assertTrue(LegalDocument.PRIVACY.title.isNotBlank())
        assertTrue(LegalDocument.TERMS.title.isNotBlank())
        assertTrue(LegalDocument.values().all { it.url.startsWith("https://") })
    }

    @Test fun legalVersionsMatchEmbeddedOfflineAssets() {
        // Phase 8 : la version affichée à l'écran est celle du texte
        // embarqué lu hors ligne. Un bump dans l'enum sans régénérer
        // l'asset (ou l'inverse) casse ce test, pas la confiance de
        // l'utilisateur dans un texte périmé présenté comme actuel.
        val candidates = listOf(
            File("src/main/assets/legal"),
            File("AxonysAndroidApp/app/src/main/assets/legal"),
            File("app/src/main/assets/legal"),
        )
        val legalDir = candidates.firstOrNull { it.isDirectory }
        assertTrue("répertoire légal introuvable : ${candidates.first().absolutePath}", legalDir != null)
        for (document in LegalDocument.entries) {
            val asset = File(legalDir, document.assetFile)
            assertTrue("asset légal manquant : ${asset.name}", asset.isFile)
            val html = asset.readText()
            assertTrue(
                "${document.assetFile} doit annoncer la version ${document.version} de l'enum",
                html.contains("Version ${document.version}"),
            )
            assertTrue(
                "${document.assetFile} doit annoncer la date ${document.updatedLabel} de l'enum",
                html.contains(document.updatedLabel),
            )
        }
    }

    @Test fun legalWebViewNavigationIsRestrictedToOwnDocument() {
        // Contrôle v13 : seul l'asset du document affiché et son repli
        // officiel exact sont chargeables ; liens EN/externes annulés.
        assertTrue(legalUrlAllowed("file:///android_asset/legal/privacy.html", LegalDocument.PRIVACY))
        assertTrue(legalUrlAllowed(LegalDocument.PRIVACY.url, LegalDocument.PRIVACY))
        assertFalse(legalUrlAllowed("file:///android_asset/legal/privacy-en.html", LegalDocument.PRIVACY))
        assertFalse(legalUrlAllowed("file:///android_asset/legal/terms.html", LegalDocument.PRIVACY))
        assertFalse(legalUrlAllowed("https://axonysai.free.fr/privacy-en.html", LegalDocument.PRIVACY))
        assertFalse(legalUrlAllowed("https://example.com/phishing", LegalDocument.PRIVACY))
        assertFalse(legalUrlAllowed(null, LegalDocument.PRIVACY))
    }
}
