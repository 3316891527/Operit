package com.ai.assistance.operit.ui.features.support.demo.presentation

import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.permissions.AndroidPermissionLevel
import com.ai.assistance.operit.core.tools.permissions.PermissionCapabilities
import com.ai.assistance.operit.ui.features.support.demo.components.badge
import com.ai.assistance.operit.ui.features.support.demo.permissions.SystemPermissionStatus
import com.ai.assistance.operit.ui.features.support.demo.state.DevicePermissionStatus
import com.ai.assistance.operit.ui.features.support.demo.state.PermissionGrantState
import com.ai.assistance.operit.ui.features.support.demo.state.RootPermissionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionGrantPresentationTest {
    @Test
    fun rootModeOnlyShowsRootInTheServiceSection() {
        val adminServices = listOf(PermissionService.ACCESSIBILITY, PermissionService.SHIZUKU)
        assertEquals(adminServices, visiblePermissionServices(AndroidPermissionLevel.STANDARD))
        assertEquals(adminServices, visiblePermissionServices(AndroidPermissionLevel.ADMIN))
        assertEquals(listOf(PermissionService.ROOT), visiblePermissionServices(AndroidPermissionLevel.ROOT))
    }

    @Test
    fun selectingRootOnARootedDeviceDoesNotGrantRootPermissions() {
        val state = PermissionGrantState(root = RootPermissionStatus(rooted = true, granted = false))
        val capabilities = state.capabilities(AndroidPermissionLevel.ROOT)

        assertEquals(R.string.status_not_granted, PermissionService.ROOT.badge(state).label)
        assertTrue(PermissionAbility.entries.filter(PermissionAbility::needsEnhancedMode).none {
            it.isReady(capabilities)
        })
        assertEquals(4, state.readyAbilityCount(capabilities))
    }

    @Test
    fun rootGrantIsSufficientForEnhancedAbilities() {
        val state = PermissionGrantState(root = RootPermissionStatus(rooted = true, granted = true))
        val capabilities = state.capabilities(AndroidPermissionLevel.ROOT)

        assertEquals(R.string.status_granted, PermissionService.ROOT.badge(state).label)
        assertTrue(PermissionAbility.entries.filter(PermissionAbility::needsEnhancedMode).all {
            it.isReady(capabilities)
        })
        assertTrue(PermissionAbility.entries.none { it.name == "OVERLAY" })
        assertEquals(8, state.readyAbilityCount(capabilities))
        assertFalse(PermissionAbility.APP_DATA.isReady(state.capabilities(AndroidPermissionLevel.ADMIN)))
    }

    @Test
    fun missingEnhancedAbilitiesLinkOnlyToRootInRootMode() {
        val capabilities = PermissionCapabilities(AndroidPermissionLevel.ROOT)
        val target = listOf(PermissionSheet.Service(PermissionService.ROOT))

        PermissionAbility.entries.filter(PermissionAbility::needsEnhancedMode).forEach { ability ->
            assertEquals(target, ability.setupTargets(capabilities))
        }
    }

    @Test
    fun grantedAdminCapabilitiesRemainVisibleInRootMode() {
        val capabilities = PermissionCapabilities(
            mode = AndroidPermissionLevel.ROOT,
            shizukuRunning = true,
            shizukuGranted = true,
            accessibilityAvailable = true,
        )

        assertTrue(PermissionAbility.SCREEN_INPUT.isReady(capabilities))
        assertTrue(PermissionAbility.ANDROID_DATA.isReady(capabilities))
        assertTrue(PermissionAbility.SYSTEM_GRANTS.isReady(capabilities))
        assertFalse(PermissionAbility.APP_DATA.isReady(capabilities))
    }

    @Test
    fun administratorRoutesDependOnWhichServiceCanProvideTheAbility() {
        val admin = PermissionCapabilities(AndroidPermissionLevel.ADMIN)
        val standard = PermissionCapabilities(AndroidPermissionLevel.STANDARD)
        val shizuku = PermissionSheet.Service(PermissionService.SHIZUKU)
        val accessibility = PermissionSheet.Service(PermissionService.ACCESSIBILITY)

        assertEquals(listOf(PermissionSheet.Mode), PermissionAbility.SCREEN_INPUT.setupTargets(standard))
        assertEquals(listOf(accessibility, shizuku), PermissionAbility.SCREEN_INPUT.setupTargets(admin))
        assertEquals(listOf(shizuku), PermissionAbility.ANDROID_DATA.setupTargets(admin))
        assertEquals(listOf(PermissionSheet.Mode), PermissionAbility.APP_DATA.setupTargets(admin))
    }

    @Test
    fun appListUsesTheSameGrantedLabelAsOtherBasicPermissions() {
        val device = DevicePermissionStatus(
            storage = true,
            overlay = false,
            battery = false,
            location = false,
            system = SystemPermissionStatus(appList = true),
            accessibilityInstalled = false,
            accessibilityEnabled = false,
            accessibilityUpdate = null,
            shizukuInstalled = false,
            shizukuRunning = false,
            shizukuGranted = false,
            shizukuUpdate = null,
        )
        val state = PermissionGrantState(device = device)

        assertEquals(R.string.status_granted, BasicPermission.APP_LIST.badge(state).label)
        assertEquals(BasicPermission.STORAGE.badge(state), BasicPermission.APP_LIST.badge(state))
        assertEquals(R.string.status_not_granted, BasicPermission.DIRECTORY.badge(state).label)
        val granted = state.copy(device = device.copy(readableTrees = listOf("Android")))
        assertEquals(R.string.status_granted, BasicPermission.DIRECTORY.badge(granted).label)
        assertFalse(PermissionAbility.ANDROID_DATA.isReady(granted.capabilities(AndroidPermissionLevel.STANDARD)))
        val limited = state.copy(device = device.copy(system = SystemPermissionStatus(appList = false)))
        assertEquals(R.string.status_not_granted, BasicPermission.APP_LIST.badge(limited).label)
    }
}
