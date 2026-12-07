package com.axonys.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalContextSyncPolicyTest {

    @Test
    fun localCalendarRelayRequiresSeparateCloudConsentAndAndroidPermission() {
        assertFalse(LocalContextSync.canRelay(explicitCloudConsent = false, calendarPermissionGranted = true))
        assertFalse(LocalContextSync.canRelay(explicitCloudConsent = true, calendarPermissionGranted = false))
        assertTrue(LocalContextSync.canRelay(explicitCloudConsent = true, calendarPermissionGranted = true))
    }
}
