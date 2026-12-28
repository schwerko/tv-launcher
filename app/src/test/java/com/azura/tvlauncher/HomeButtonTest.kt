package com.azura.tvlauncher

import com.azura.tvlauncher.HomeKeyFilter.Action.OPEN
import com.azura.tvlauncher.HomeKeyFilter.Action.PASS
import com.azura.tvlauncher.HomeKeyFilter.Action.SWALLOW
import com.azura.tvlauncher.HomeKeyFilter.Action.WAIT
import com.azura.tvlauncher.HomeKeyFilter.Action.WAKE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeButtonTest {

    @Test
    fun shortPressOpensOnRelease() {
        val f = HomeKeyFilter()
        repeat(2) {
            assertEquals(WAIT, f.onDown(0, 0))
            assertEquals(OPEN, f.onUp())
        }
    }

    @Test
    fun longPressIsNotAlsoAShortOne() {
        val f = HomeKeyFilter()
        assertEquals(WAIT, f.onDown(0, 0))
        assertTrue(f.onHeld())
        assertEquals(SWALLOW, f.onDown(1, 0))
        assertEquals(SWALLOW, f.onUp())
        assertFalse(f.onHeld())   // a late timer after the release does nothing
        assertEquals(WAIT, f.onDown(0, 0))
        assertEquals(OPEN, f.onUp())
    }

    @Test
    fun screensaverPressWakesOnceAndIsNeverAlsoAShortOrLongPress() {
        val f = HomeKeyFilter()
        f.dreaming = true
        assertEquals(WAKE, f.onDown(0, 0))
        f.dreaming = false   // the press itself woke the TV
        assertFalse(f.onHeld())
        assertEquals(SWALLOW, f.onDown(1, 0))
        assertEquals(SWALLOW, f.onUp())
        assertEquals(WAIT, f.onDown(0, 0))
    }

    @Test
    fun screensaverStartingMidPressDoesNotSplitIt() {
        val f = HomeKeyFilter()
        assertEquals(WAIT, f.onDown(0, 0))
        f.dreaming = true
        assertEquals(OPEN, f.onUp())
    }

    @Test
    fun releaseWithoutAPressIsLeftAlone() = assertEquals(PASS, HomeKeyFilter().onUp())

    @Test
    fun aPressTheServiceMakesItselfBelongsToTheSystem() {
        val f = HomeKeyFilter()
        f.dreaming = true   // the safety net fires while the screensaver is still up
        f.passSystemPress(5_000)
        assertEquals(PASS, f.onDown(0, 5_010))
        assertEquals(PASS, f.onDown(1, 5_600))
        assertEquals(PASS, f.onUp())
        assertEquals(WAKE, f.onDown(0, 6_001))   // later presses are ours again
    }

    @Test
    fun onlyTheTvsOwnHomeScreensCount() {
        val google = "com.google.android.apps.tv.launcherx"
        assertTrue(HomeButton.isStockHomeScreen(google, "$google.home.HomeActivity"))
        assertFalse(HomeButton.isStockHomeScreen(google, "$google.dashboard.DashboardActivity"))
        assertFalse(HomeButton.isStockHomeScreen("com.netflix.ninja", "com.netflix.ninja.HomeActivity"))
        assertFalse(HomeButton.isStockHomeScreen(google, null))
        assertFalse(HomeButton.isStockHomeScreen(null, null))
    }
}
