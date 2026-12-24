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
        val thinking = still.getValue(ValoMood.Thinking)
        assertTrue(thinking.gazeY < 0f)
        assertTrue(thinking.chinHand && thinking.thinking && thinking.shine > 0f)
        assertTrue(still.getValue(ValoMood.Speaking).mouthOpen > 0f)
        assertTrue(still.getValue(ValoMood.Guarding).showsShield)
        assertTrue(still.getValue(ValoMood.Resting).lying)
        assertTrue(still.getValue(ValoMood.Resting).sleeping)
        assertEquals(0f, still.getValue(ValoMood.Resting).eyeOpen)
        assertTrue(still.getValue(ValoMood.Proud).lock)
        assertTrue(still.getValue(ValoMood.Concerned).browSoft > 0f)
        val happy = still.getValue(ValoMood.Happy)
        assertEquals(1f, happy.sparkle)
        assertEquals(1f, happy.armsUp)
        assertEquals(1f, happy.eyeSmile)
        val locked = still.getValue(ValoMood.Locked)
        assertTrue(locked.padlock && !locked.lock && !locked.lying)
        assertEquals(0f, locked.eyeOpen)
        assertTrue(locked.smile > ValoPose.SMILE)
    }

    @Test
    fun `only Locked holds the padlock, and its eyes stay shut through every blink`() {
        ValoMood.entries.filter { it != ValoMood.Locked }.forEach { mood ->
            assertTrue(mood.name, clocks.none { ValoPose.of(mood, it).padlock })
        }
        assertTrue(clocks.all { ValoPose.of(ValoMood.Locked, it).eyeOpen == 0f })
        assertTrue(clocks.any { ValoPose.of(ValoMood.Locked, it).lockGlint > 0f })
    }

    @Test
    fun `only Guarding shows the shield, and only Resting lies down`() {
        ValoMood.entries.filter { it != ValoMood.Guarding }.forEach { mood ->
            assertTrue(mood.name, clocks.none { ValoPose.of(mood, it).showsShield })
        }
        ValoMood.entries.filter { it != ValoMood.Resting }.forEach { mood ->
            assertTrue(mood.name, clocks.none { ValoPose.of(mood, it).lying })
        }
    }

    @Test
    fun `Happy hops, Guarding flips to the shield and back, Speaking moves its mouth`() {
        assertTrue(clocks.any { ValoPose.of(ValoMood.Happy, it).lift > 0f })
        val flips = clocks.map { ValoPose.of(ValoMood.Guarding, it).flip }
        assertEquals(1f, flips.max())
        assertTrue(flips.first() < 0.1f)
        assertTrue(flips.last() < 0.1f)
        val mouths = clocks.map { ValoPose.of(ValoMood.Speaking, it).mouthOpen }.toSet()
        assertNotEquals(1, mouths.size)
    }

    @Test
    fun `unlocking opens the padlock pose and leaves the others alone`() {
        val locked = ValoPose.of(ValoMood.Locked, ValoClock.STILL, reduceMotion = true)
        assertEquals(locked, locked.unlocking(0f))
        val open = locked.unlocking(1f)
        assertEquals(1f, open.unlock)
        assertEquals(1f, open.eyeOpen)
        assertEquals(0f, open.lift, 0.001f)
        assertEquals(0f, open.lockGlint)
        val midway = locked.unlocking(0.7f)
        assertTrue("hops on the way", midway.lift > 0f)
        assertTrue(midway.smile >= 0f)
        val happy = ValoPose.of(ValoMood.Happy, ValoClock.STILL, reduceMotion = true)
        assertEquals(happy, happy.unlocking(1f))
    }
}
