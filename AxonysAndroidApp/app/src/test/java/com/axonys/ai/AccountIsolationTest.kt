package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0 isolation entre comptes (contrôle v19) : jeton de génération
 * propriétaire capturé au départ d'une opération, revérifié avant
 * application — et contrôle propriétaire au flush de la file d'envoi.
 */
class AccountIsolationTest {

    @Test
    fun sameOwnerSameGenerationIsCurrent() {
        val stamp = AccountStamp("compte-a", 3)
        assertTrue(isCurrentAccountStamp(stamp, "compte-a", 3))
        assertTrue(canFlushPendingForOwner(stamp, "compte-a", 3))
    }

    @Test
    fun generationBumpInvalidatesEvenForRememberedOwner() {
        // Déconnexion puis même seau local mémorisé : le propriétaire relu
        // est encore A, seul le jeton (génération incrémentée) protège.
        val stamp = AccountStamp("compte-a", 3)
        assertFalse(isCurrentAccountStamp(stamp, "compte-a", 4))
        assertFalse(canFlushPendingForOwner(stamp, "compte-a", 4))
    }

    @Test
    fun ownerChangeInvalidatesStampAndFlush() {
        val stamp = AccountStamp("compte-a", 3)
        assertFalse(isCurrentAccountStamp(stamp, "compte-b", 3))
        assertFalse(canFlushPendingForOwner(stamp, "compte-b", 4))
    }

    @Test
    fun anonymousStampDoesNotBecomeCurrentForConnectedAccount() {
        val stamp = AccountStamp("user_default", 0)
        assertFalse(isCurrentAccountStamp(stamp, "compte-a", 0))
    }

    @Test
    fun resultatDeGenerationNonAppliqueApresChangementDeCompte() {
        // Phase 5 (contrôle v21) : A lance une génération, B prend la main
        // pendant l'appel (même propriétaire relu ou autre) — le résultat de
        // A ne doit jamais être appliqué.
        val stamp = AccountStamp("compte-a", 3)
        var applied: String? = null
        val accepted = applyIfCurrentAccount(
            stamp, "compte-b", 3, "avatar-de-a"
        ) { applied = it }
        assertFalse(accepted)
        assertEquals(null, applied)

        // Déconnexion/reconnexion A (génération incrémentée) : même propriétaire,
        // résultat en vol de l'ancienne session refusé aussi.
        val afterLogout = applyIfCurrentAccount(
            stamp, "compte-a", 4, "avatar-de-a"
        ) { applied = it }
        assertFalse(afterLogout)
        assertEquals(null, applied)
    }

    @Test
    fun resultatDeGenerationAppliqueQuandLeCompteEstInchange() {
        val stamp = AccountStamp("compte-a", 3)
        var applied: String? = null
        val accepted = applyIfCurrentAccount(
            stamp, "compte-a", 3, "avatar-de-a"
        ) { applied = it }
        assertTrue(accepted)
        assertEquals("avatar-de-a", applied)
    }
}
