package com.manikant.valo.ai.llm.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class RestartPolicyTest {

    private val time = TestTimeSource()
    private val policy =
        RestartPolicy(
            maxDeaths = 4,
            window = 10.minutes,
            backoff = 1.seconds,
            maxBackoff = 3.seconds,
            timeSource = time,
        )

    @Test
    fun `a first start doesn't wait, later ones back off up to the cap`() {
        assertEquals(Duration.ZERO, policy.delayBeforeStart())
        policy.recordDeath()
        assertEquals(1.seconds, policy.delayBeforeStart())
        policy.recordDeath()
        assertEquals(2.seconds, policy.delayBeforeStart())
        policy.recordDeath()
        assertEquals(3.seconds, policy.delayBeforeStart())
    }

    @Test
    fun `too many deaths in the window stop restarts until they age out`() {
        repeat(4) { policy.recordDeath() }
        assertNull(policy.delayBeforeStart())

        time += 9.minutes
        assertNull(policy.delayBeforeStart())

        time += 1.minutes
        assertEquals(Duration.ZERO, policy.delayBeforeStart())
        assertEquals(0, policy.recentDeaths)
    }

    @Test
    fun `reset forgets the deaths`() {
        repeat(4) { policy.recordDeath() }
        policy.reset()

        assertEquals(Duration.ZERO, policy.delayBeforeStart())
    }
}
