package org.freenet.androidnode

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NodeRuntimePermissionsTest {
    @Test
    fun firstLaunchOnModernAndroidRequestsEveryRequiredRuntimeGrantWithoutNetwork() {
        assertEquals(listOf(
            Manifest.permission.NEARBY_WIFI_DEVICES,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
        ), NodeRuntimePermissions.missing(36) { false })
    }

    @Test
    fun previouslyGrantedPermissionsDoNotRepeat() {
        assertTrue(NodeRuntimePermissions.missing(36) { true }.isEmpty())
    }

    @Test
    fun approximateLocationMustBeUpgradedUsingBothLocationPermissions() {
        assertEquals(listOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ), NodeRuntimePermissions.missing(36) { it != Manifest.permission.ACCESS_FINE_LOCATION })
    }

    @Test
    fun onlyMissingModernPermissionsAreRequested() {
        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS),
            NodeRuntimePermissions.missing(36) { it != Manifest.permission.POST_NOTIFICATIONS })
    }

    @Test
    fun olderAndroidDoesNotRequestNewerPermissions() {
        assertEquals(listOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ), NodeRuntimePermissions.missing(32) { false })
    }
}
