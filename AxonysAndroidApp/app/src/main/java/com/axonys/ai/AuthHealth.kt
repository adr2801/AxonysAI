package com.axonys.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Santé de l'authentification API : 401 systématiques => le jeton stocké est
 * mort, il faut le jeter et forcer une reconnexion au lieu de le rejouer.
 * Alimenté par l'intercepteur HTTP (tous les clients Axonys), consommé par le
 * ViewModel (purge + bannière). Aucun jeton n'est journalisé ici.
 * Seuls les 401 émis avec un Bearer comptent : sans jeton envoyé, il n'y a
 * rien à purger et la bannière ne doit pas se déclencher.
 */
object AuthHealth {
    const val CONSECUTIVE_401_THRESHOLD = 3

    private val consecutive401 = AtomicInteger(0)
    private val _reauthRequired = MutableStateFlow(false)
    val reauthRequired: StateFlow<Boolean> = _reauthRequired.asStateFlow()

    fun record(statusCode: Int, path: String?, authenticated: Boolean = true) {
        if (path?.startsWith("/v1/public/") == true) return
        // 401 sans Bearer envoyé (silent sign-in en échec, hors ligne Google) :
        // ce n'est pas un jeton mort, ne pas l'imputer au compteur — sinon la
        // bannière « session expirée » revient en boucle sans rien à purger.
        if (!authenticated) return
        if (statusCode != 401) {
            if (statusCode in 200..399) consecutive401.set(0)
            return
        }
        if (consecutive401.incrementAndGet() >= CONSECUTIVE_401_THRESHOLD) {
            _reauthRequired.value = true
        }
    }

    fun acknowledge() {
        consecutive401.set(0)
        _reauthRequired.value = false
    }
}
