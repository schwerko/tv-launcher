package com.azura.tvlauncher

import android.view.SoundEffectConstants
import org.junit.Assert.assertEquals
import org.junit.Test

class RowScrollViewTest {
    @Test fun aMoveAlongARowSoundsLikeAnyOtherMove() {
        assertEquals(SoundEffectConstants.NAVIGATION_RIGHT, RowScrollView.effect(right = true, held = false))
        assertEquals(SoundEffectConstants.NAVIGATION_LEFT, RowScrollView.effect(right = false, held = false))
        // Before Android 13 there is no separate sound for a held key (the tests run as "version 0").
        assertEquals(SoundEffectConstants.NAVIGATION_RIGHT, RowScrollView.effect(right = true, held = true))
    }
}
