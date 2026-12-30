package com.azura.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a chip says, checked against the states a real Home Assistant demo home reports. */
class HomeAssistantTest {
    private fun e(id: String, state: String, unit: String = "") = HomeAssistant.Entity(id, id, state, unit)

    @Test
    fun readingsAreRoundedTheWayAPersonWouldSayThem() {
        assertEquals("60.1 °F", e("sensor.outside_temperature", "60.08", "°F").stateLabel())
        assertEquals("54 %", e("sensor.outside_humidity", "54", "%").stateLabel())
        assertEquals("0 ft³", e("sensor.total_gas", "0.0", "ft³").stateLabel())
        assertEquals("-3.5 °C", e("sensor.freezer", "-3.46", "°C").stateLabel())
        assertEquals("a reading with no value yet shows a dash", "\u2014", e("sensor.energy", "unknown", "kWh").stateLabel())
        assertEquals("text is left alone", "eco mode", HomeAssistant.tidyNumber("eco mode"))
    }

    @Test
    fun statesReadAsWords() {
        assertEquals("On", e("light.bed_light", "on").stateLabel())
        assertEquals("Off", e("switch.ac", "off").stateLabel())
        assertEquals("Run", e("scene.movie_night", "unknown").stateLabel())
        assertEquals("Run", e("script.goodnight", "off").stateLabel())
        assertEquals("Locked", e("lock.front_door", "locked").stateLabel())
        assertEquals("Heat cool", e("climate.ecobee", "heat_cool").stateLabel())
        assertEquals("Docked", e("vacuum.ground_floor", "docked").stateLabel())
        assertEquals("Unavailable", e("light.gone", "unavailable").stateLabel())
    }

    @Test
    fun onlyTheRightKindsCanBePressed() {
        assertTrue(e("cover.kitchen_window", "closed").actionable)
        assertTrue(e("scene.movie_night", "unknown").actionable)
        assertFalse(e("lock.front_door", "locked").actionable)
        assertFalse(e("sensor.outside_temperature", "60", "°F").actionable)
        assertTrue(e("lock.front_door", "locked").supported)
        assertFalse(e("zone.home", "0").supported)
        assertFalse(e("update.core", "off").supported)
    }
}
