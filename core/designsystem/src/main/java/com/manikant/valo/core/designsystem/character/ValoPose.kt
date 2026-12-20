package com.manikant.valo.core.designsystem.character

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Valo's states (APP_SPEC §1). The mood follows the data and the app's state, never the LLM's wording. */
enum class ValoMood {
    /** Slow breathing and a blink every few seconds. */
    Idle,

    /** The user is typing: head tilt, eyes toward the input. */
    Listening,

    /** A tool is running: eyes up and to the side, scales shimmer in a ripple. */
    Thinking,

    /** An answer is streaming: the mouth opens and closes. */
    Speaking,

    /** Goal progress, under budget: a small hop, tail curl, scales glint. */
    Happy,

    /** A pace alert: soft brows, a slight lean. Never a frown. */
    Concerned,

    /** A scam was detected: curled into a ball, scales locked into a shield. */
    Guarding,

    /** Lite mode, or the model isn't loaded: curled and sleeping, with "z" particles. */
    Resting,

    /** Offline or airplane mode: a small lock glints on the tail. */
    Proud,
}

/**
 * The animation clock a pose is computed at. Every value is a phase in 0..1; all zero is the
 * still pose shown when system animations are off.
 *
 * @property breath the breathing loop, 0 → 1 → 0.
 * @property blink 0 eyes open, 1 eyes shut.
 * @property cycle a repeating loop for hops, shimmer, particles and glints.
 * @property speech the mouth's loop while speaking.
 */
@Immutable
data class ValoClock(val breath: Float = 0f, val blink: Float = 0f, val cycle: Float = 0f, val speech: Float = 0f) {
    companion object {
        val STILL = ValoClock()
    }
}

/**
 * Everything the drawing needs, in the character's 100-unit design grid. Pure data: [of] works
 * it out from a mood and a clock, so the rules ("never a frown", still poses) are unit-tested
 * without drawing anything.
 *
 * @property bodyScale breathing, 1.0 to 1.02.
 * @property lift how far the whole body is raised (a hop), in grid units.
 * @property lean the whole body's tilt in degrees; positive leans forward (toward the snout).
 * @property headTilt the head's tilt in degrees.
 * @property eyeOpen 0 shut (a closed arc) to 1 open.
 * @property gazeX where the eyes look, -1 (toward the snout) to 1; [gazeY] -1 up to 1 down.
 * @property mouthOpen 0 closed (a smile line) to 1 open.
 * @property smile how much the closed mouth curves up, 0 to 1. Never negative: Valo never frowns.
 * @property browSoft 0 no brows to 1 soft, raised-inner brows.
 * @property curl 0 standing to 1 curled into a ball (face hidden).
 * @property tailCurl extra curl of the tail, 0 to 1.
 * @property shimmer how strongly the scale rows ripple, 0 to 1, at [shimmerPhase].
 * @property glint a sparkle on the scales, 0 to 1.
 * @property sleeping whether "z" particles float up, at [particlePhase].
 * @property lock whether the tail carries the small lock, glinting at [lockGlint].
 */
@Immutable
data class ValoPose(
    val bodyScale: Float = 1f,
    val lift: Float = 0f,
    val lean: Float = 0f,
    val headTilt: Float = 0f,
    val eyeOpen: Float = 1f,
    val gazeX: Float = 0f,
    val gazeY: Float = 0f,
    val mouthOpen: Float = 0f,
    val smile: Float = SMILE,
    val browSoft: Float = 0f,
    val curl: Float = 0f,
    val tailCurl: Float = 0f,
    val shimmer: Float = 0f,
    val shimmerPhase: Float = 0f,
    val glint: Float = 0f,
    val sleeping: Boolean = false,
    val particlePhase: Float = 0f,
    val lock: Boolean = false,
    val lockGlint: Float = 0f,
) {
    init {
        require(smile >= 0f) { "Valo never frowns" }
    }

    companion object {
        /** The resting smile: a slight upward curve. */
        const val SMILE = 0.35f

        private const val BREATH_SCALE = 0.02f
        private const val HOP_HEIGHT = 5f
        private const val TILT_DEGREES = 8f
        private const val LEAN_DEGREES = 4f
        private const val STILL_MOUTH = 0.4f
        private const val RESTING_CURL = 0.55f

        /**
         * Valo's pose for [mood] at [clock]. With [reduceMotion] the clock is ignored and the
         * mood's still pose is returned: a fixed frame that still tells the moods apart.
         */
        fun of(mood: ValoMood, clock: ValoClock, reduceMotion: Boolean = false): ValoPose {
            val t = if (reduceMotion) ValoClock.STILL else clock
            val moving = !reduceMotion
            val base = ValoPose(
                bodyScale = 1f + BREATH_SCALE * t.breath,
                eyeOpen = 1f - t.blink,
            )
            return when (mood) {
                ValoMood.Idle -> base

                ValoMood.Listening -> base.copy(headTilt = TILT_DEGREES, gazeX = 1f, gazeY = 1f)

                ValoMood.Thinking -> base.copy(
                    gazeX = 1f,
                    gazeY = -1f,
                    shimmer = 1f,
                    shimmerPhase = t.cycle,
                )

                ValoMood.Speaking -> base.copy(
                    mouthOpen = live(moving, { wave(t.speech) }, STILL_MOUTH),
                )

                ValoMood.Happy -> base.copy(
                    lift = live(moving, { HOP_HEIGHT * hop(t.cycle) }, 0f),
                    smile = 1f,
                    tailCurl = 1f,
                    glint = live(moving, { wave(t.cycle) }, 1f),
                )

                ValoMood.Concerned -> base.copy(lean = LEAN_DEGREES, browSoft = 1f, smile = 0f, gazeY = 1f)

                ValoMood.Guarding -> base.copy(
                    curl = live(moving, { guardCurl(t.cycle) }, 1f),
                    eyeOpen = 0f,
                )

                ValoMood.Resting -> base.copy(
                    curl = RESTING_CURL,
                    eyeOpen = 0f,
                    sleeping = true,
                    particlePhase = t.cycle,
                )

                ValoMood.Proud -> base.copy(
                    lock = true,
                    lockGlint = live(moving, { wave(t.cycle) }, 1f),
                    smile = 1f,
                )
            }
        }

        /** The animated value while animations run, else the still pose's [still]. */
        private inline fun live(moving: Boolean, value: () -> Float, still: Float): Float =
            if (moving) value() else still

        /** 0 → 1 → 0 over one loop. */
        private fun wave(phase: Float): Float = abs(sin(phase * PI.toFloat()))

        /** A hop in the first half of the loop, resting on the ground for the second. */
        private fun hop(phase: Float): Float = if (phase < HALF) sin(phase / HALF * PI.toFloat()) else 0f

        /** Curl in, hold the shield, then uncurl to show the warning. */
        private fun guardCurl(phase: Float): Float = when {
            phase < CURL_IN -> phase / CURL_IN
            phase < HOLD_UNTIL -> 1f
            else -> 1f - (phase - HOLD_UNTIL) / (1f - HOLD_UNTIL)
        }

        private const val HALF = 0.5f
        private const val CURL_IN = 0.25f
        private const val HOLD_UNTIL = 0.75f
    }
}
