package com.azura.tvlauncher

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ThanksTuneTest {
    private fun tune(vararg notes: Int, key: Int = 0) = ThanksTune.render(notes, key, firstBurst = 1.3f, beat = 0.42f)

    @Test
    fun lastsAsLongAsTheShowAndIsNeverTooLoud() {
        val samples = tune(0, 3, 5, 2, 7, 1)
        // Two beats of lead-in from 0.46 s, six rockets, a closing bar, and a tail.
        assertEquals(0.46f + 12 * 0.42f + 1.2f, samples.size / ThanksTune.RATE.toFloat(), 0.01f)
        val peak = samples.maxOf { abs(it.toInt()) }
        assertTrue("peak $peak", peak in 20_000..Short.MAX_VALUE)
        assertEquals("ends in silence", 0, abs(samples.last().toInt()) / 200)
        assertTrue("has sound in the middle", samples.slice(samples.size / 3 until samples.size / 2).any { abs(it.toInt()) > 3000 })
    }

    /** Not a check: with TUNE_WAV=/path/file.wav set, writes a sample tune there to listen to. */
    @Test
    fun writesASampleToListenTo() {
        val path = System.getenv("TUNE_WAV") ?: return
        val samples = tune(5, 2, 7, 4, 0, 6, 3, 1)
        val data = java.nio.ByteBuffer.allocate(44 + samples.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + samples.size * 2).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(ThanksTune.RATE).putInt(ThanksTune.RATE * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(samples.size * 2)
        samples.forEach { data.putShort(it) }
        java.io.File(path).writeBytes(data.array())
    }

    @Test
    fun aFullShowIsWorkedOutQuickly() {
        val notes = IntArray(12) { it % 8 }
        tune(*notes)   // warm up
        val started = System.nanoTime()
        val samples = tune(*notes)
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("took $ms ms for ${samples.size} samples", ms < 400)
    }

    @Test
    fun theSameAppsAlwaysGiveTheSameTuneAndOtherAppsAnother() {
        assertArrayEquals(tune(1, 4, 6), tune(1, 4, 6))
        assertFalse(tune(1, 4, 6).contentEquals(tune(1, 4, 2)))
        assertFalse(tune(1, 4, 6).contentEquals(tune(1, 4, 6, key = 2)))
    }

    @Test
    fun anAppAlwaysRingsTheSameBellOnTheSameTv() {
        val a = ThanksTune.noteFor("com.netflix.ninja", 1234L)
        assertEquals(a, ThanksTune.noteFor("com.netflix.ninja", 1234L))
        assertTrue(a in 0..7)
        // Across a set of apps, more than one bell is used.
        assertTrue(listOf("a.b", "c.d", "e.f", "g.h", "i.j", "k.l").map { ThanksTune.noteFor(it, 99L) }.toSet().size > 1)
        assertTrue(tune().isNotEmpty())
    }
}
