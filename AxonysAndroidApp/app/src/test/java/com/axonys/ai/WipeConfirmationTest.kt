package com.axonys.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WipeConfirmationTest {
    @Test fun exactWordEnablesWipe() {
        // Phase 8 : la politique promet « double confirmation + saisie
        // SUPPRIMER » — seul le mot exact (espaces extrêmes tolérés) arme
        // le bouton destructif.
        assertTrue(wipeTextMatches("SUPPRIMER"))
        assertTrue(wipeTextMatches("  SUPPRIMER  "))
    }

    @Test fun anythingElseKeepsWipeDisabled() {
        assertFalse(wipeTextMatches(""))
        assertFalse(wipeTextMatches("supprimer"))
        assertFalse(wipeTextMatches("SUPPRIMER."))
        assertFalse(wipeTextMatches("SUPPRIMER tout"))
        assertFalse(wipeTextMatches("SUPPRIME"))
    }
}
