package com.manikant.valo.core.designsystem.character

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ValoPoseTest {

    /** A spread of clock values, so every phase of every loop is checked. */
    private val clocks = (0..20).map { step ->
        val t = step / 20f
        ValoClock(breath = t, blink = t, cycle = t, speech = t)
    }

    @Test
    fun `Valo never frowns, in any mood at any moment`() {
        ValoMood.entries.forEach { mood ->
            clocks.forEach { clock ->
                val pose = ValoPose.of(mood, clock)
                assertTrue("$mood at $clock", pose.smile >= 0f)
            }
        }
    }

    @Test
    fun `with animations off every mood is one still pose`() {
        ValoMood.entries.forEach { mood ->
            val still = ValoPose.of(mood, ValoClock.STILL, reduceMotion = true)
            clocks.forEach { assertEquals(mood.name, still, ValoPose.of(mood, it, reduceMotion = true)) }
        }
    }

    @Test
    fun `the still poses still tell the moods apart`() {
        val poses = ValoMood.entries.map { ValoPose.of(it, ValoClock.STILL, reduceMotion = true) }
        assertEquals(ValoMood.entries.size, poses.toSet().size)
    }

    @Test
    fun `breathing stays within 2 percent and blinking closes the eyes`() {
        val idle = clocks.map { ValoPose.of(ValoMood.Idle, it) }
        assertTrue(idle.all { it.bodyScale in 1f..1.02f })
        assertEquals(0f, ValoPose.of(ValoMood.Idle, ValoClock(blink = 1f)).eyeOpen)
    }

    @Test
    fun `each mood shows its own signs`() {
        val still = ValoMood.entries.associateWith { ValoPose.of(it, ValoClock.STILL, reduceMotion = true) }
        assertTrue(still.getValue(ValoMood.Thinking).gazeY < 0f)
        assertTrue(still.getValue(ValoMood.Speaking).mouthOpen > 0f)
        assertEquals(1f, still.getValue(ValoMood.Guarding).curl)
        assertTrue(still.getValue(ValoMood.Resting).sleeping)
        assertEquals(0f, still.getValue(ValoMood.Resting).eyeOpen)
        assertTrue(still.getValue(ValoMood.Proud).lock)
        assertTrue(still.getValue(ValoMood.Concerned).browSoft > 0f)
        assertEquals(1f, still.getValue(ValoMood.Happy).glint)
    }

    @Test
    fun `Happy hops, Guarding curls in and uncurls, Speaking moves its mouth`() {
        assertTrue(clocks.any { ValoPose.of(ValoMood.Happy, it).lift > 0f })
        val curls = clocks.map { ValoPose.of(ValoMood.Guarding, it).curl }
        assertEquals(1f, curls.max())
        assertTrue(curls.last() < 0.1f)
        val mouths = clocks.map { ValoPose.of(ValoMood.Speaking, it).mouthOpen }.toSet()
        assertNotEquals(1, mouths.size)
    }
}
