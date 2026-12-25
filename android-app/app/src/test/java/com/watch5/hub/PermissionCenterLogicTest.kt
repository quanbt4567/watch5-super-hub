package com.watch5.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionCenterLogicTest {

    @Test
    fun android12AndBelowDoNotRequireRestrictedSettingsStep() {
        assertFalse(PermissionCenter.requiresRestrictedSettingsStep(32))
        assertFalse(PermissionCenter.requiresRestrictedSettingsStep(26))
        assertTrue(
            PermissionCenter.isRestrictedSettingsStepSatisfied(
                sdkInt = 32,
                hasNotificationListener = false,
                confirmedByUser = false
            )
        )
        assertEquals(
            PermissionCenter.RestrictedGateAction.OPEN_LISTENER_DIRECTLY,
            PermissionCenter.decideNotificationListenerGateAction(
                sdkInt = 32,
                hasNotificationListener = false,
                visitedAppInfo = false,
                confirmedByUser = false
            )
        )
    }

    @Test
    fun android13PlusRequiresOpeningAppInfoBeforeNotificationListener() {
        assertTrue(PermissionCenter.requiresRestrictedSettingsStep(33))
        assertTrue(PermissionCenter.requiresRestrictedSettingsStep(35))
        assertFalse(
            PermissionCenter.isRestrictedSettingsStepSatisfied(
                sdkInt = 34,
                hasNotificationListener = false,
                confirmedByUser = false
            )
        )
        assertEquals(
            PermissionCenter.RestrictedGateAction.OPEN_APP_INFO_FIRST,
            PermissionCenter.decideNotificationListenerGateAction(
                sdkInt = 34,
                hasNotificationListener = false,
                visitedAppInfo = false,
                confirmedByUser = false
            )
        )
    }

    @Test
    fun visitingAppInfoAdvancesToConfirmationBeforeOpeningListener() {
        assertFalse(
            PermissionCenter.isRestrictedSettingsStepSatisfied(
                sdkInt = 34,
                hasNotificationListener = false,
                confirmedByUser = false
            )
        )
        assertEquals(
            PermissionCenter.RestrictedGateAction.CONFIRM_THEN_OPEN_LISTENER,
            PermissionCenter.decideNotificationListenerGateAction(
                sdkInt = 34,
                hasNotificationListener = false,
                visitedAppInfo = true,
                confirmedByUser = false
            )
        )
    }

    @Test
    fun confirmingRestrictedSettingsUnlocksDirectListenerOpen() {
        assertTrue(
            PermissionCenter.isRestrictedSettingsStepSatisfied(
                sdkInt = 35,
                hasNotificationListener = false,
                confirmedByUser = true
            )
        )
        assertEquals(
            PermissionCenter.RestrictedGateAction.OPEN_LISTENER_DIRECTLY,
            PermissionCenter.decideNotificationListenerGateAction(
                sdkInt = 35,
                hasNotificationListener = false,
                visitedAppInfo = true,
                confirmedByUser = true
            )
        )
    }

    @Test
    fun existingNotificationListenerGrantBypassesRestrictedSettingsGate() {
        assertTrue(
            PermissionCenter.isRestrictedSettingsStepSatisfied(
                sdkInt = 35,
                hasNotificationListener = true,
                confirmedByUser = false
            )
        )
        assertEquals(
            PermissionCenter.RestrictedGateAction.OPEN_LISTENER_DIRECTLY,
            PermissionCenter.decideNotificationListenerGateAction(
                sdkInt = 35,
                hasNotificationListener = true,
                visitedAppInfo = false,
                confirmedByUser = false
            )
        )
    }

    @Test
    fun buildAdbUnlockCommands_containsAppOpsAndNotificationListenerGrant() {
        val cmds = PermissionCenter.buildAdbUnlockCommands("com.watch5.hub")
        assertTrue(cmds.contains("adb shell appops set com.watch5.hub ACCESS_RESTRICTED_SETTINGS allow"))
        assertTrue(cmds.contains("adb shell cmd notification allow_listener com.watch5.hub/com.watch5.hub.MusicNotificationListener"))
    }
}
