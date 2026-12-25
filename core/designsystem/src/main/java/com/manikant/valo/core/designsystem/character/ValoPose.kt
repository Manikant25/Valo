package com.manikant.valo.core.designsystem.character

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Valo's states (APP_SPEC §1). The mood follows the data and the app's state, never the LLM's wording. */
enum class ValoMood {
    /** Slow breathing and a blink every few seconds. */
    Idle,

    /** The user is typing: the face tilts, eyes toward the input. */
    Listening,

    /** A tool is running: hand to chin, eyes up, a shine sweeps across the face, thought dots. */
    Thinking,

    /** An answer is streaming: the mouth opens and closes. */
    Speaking,

    /** Goal progress, under budget: a small hop, arms up, smiling eyes, sparkles. */
    Happy,

    /** A pace alert: soft brows, a slight lean. Never a frown. */
    Concerned,

    /** A scam was detected: the coin flips to its shield side, holds, and flips back. */
    Guarding,

    /** Lite mode, or the model isn't loaded: lying flat and asleep, with "z" particles. */
    Resting,

    /** Offline or airplane mode: a small lock badge, and a shine. */
    Proud,

    /** App lock (L-01): eyes calmly shut, both hands holding a padlock in front, a glint on it. */
    Locked,
}

/**
 * The animation clock a pose is computed at. Every value is a phase in 0..1; all zero is the
 * still pose shown when system animations are off.
 *
 * @property breath the breathing loop, 0 → 1 → 0.
 * @property blink 0 eyes open, 1 eyes shut.
 * @property cycle a repeating loop for hops, the shine, flips, particles and glints.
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
 * @property lift how far the whole coin is raised (a hop), in grid units.
 * @property lean the whole coin's tilt in degrees; positive leans forward.
 * @property faceTilt the face's tilt in degrees.
 * @property eyeOpen 0 shut (a closed arc) to 1 open.
 * @property eyeSmile 0 round eyes to 1 smiling eyes (upturned arcs).
 * @property gazeX where the eyes look, -1 (left) to 1 (right); [gazeY] -1 up to 1 down.
 * @property mouthOpen 0 closed (a smile line) to 1 open.
 * @property smile how much the closed mouth curves up, 0 to 1. Never negative: Valo never frowns.
 * @property browSoft 0 no brows to 1 soft, raised-inner brows.
 * @property flip 0 face side to 1 shield side; past half way the shield shows.
 * @property lying whether the coin lies flat (asleep) instead of standing.
 * @property armsUp 0 hands at the sides to 1 raised.
 * @property chinHand whether a hand rests on the chin.
 * @property shine how strongly a shine sweeps across the face, 0 to 1, at [shinePhase].
 * @property sparkle sparkles around the rim, 0 to 1.
 * @property thinking whether thought dots float up, bobbing at [shinePhase].
 * @property sleeping whether "z" particles float up, at [particlePhase].
 * @property lock whether the lock badge shows, glinting at [lockGlint].
 * @property padlock whether both hands hold a padlock in front of the coin (app lock), glinting at [lockGlint].
 * @property unlock how far the padlock has come off (app lock opening), 0 held to 1 gone: the
 *   shackle lifts, the padlock drops away and the hands open out.
 */
@Immutable
data class ValoPose(
    val bodyScale: Float = 1f,
    val lift: Float = 0f,
    val lean: Float = 0f,
    val faceTilt: Float = 0f,
    val eyeOpen: Float = 1f,
    val eyeSmile: Float = 0f,
    val gazeX: Float = 0f,
    val gazeY: Float = 0f,
    val mouthOpen: Float = 0f,
    val smile: Float = SMILE,
    val browSoft: Float = 0f,
    val flip: Float = 0f,
    val lying: Boolean = false,
    val armsUp: Float = 0f,
    val chinHand: Boolean = false,
    val shine: Float = 0f,
    val shinePhase: Float = 0f,
    val sparkle: Float = 0f,
    val thinking: Boolean = false,
    val sleeping: Boolean = false,
    val particlePhase: Float = 0f,
    val lock: Boolean = false,
    val lockGlint: Float = 0f,
    val padlock: Boolean = false,
    val unlock: Float = 0f,
) {
    init {
        require(smile >= 0f) { "Valo never frowns" }
    }

    /** Whether the shield side faces the viewer. */
    val showsShield: Boolean get() = flip > HALF

    /**
     * This padlock pose [progress] of the way to open (L-01's unlock, 0 to 1): the shackle lifts,
     * the padlock drops away, the eyes open and Valo hops once. Poses without a padlock stay as
     * they are. At 1 it is a still pose of its own, so reduced motion can jump straight to it.
     */
    fun unlocking(progress: Float): ValoPose {
        if (!padlock || progress <= 0f) return this
        val p = progress.coerceAtMost(1f)
        val hop = phase(p, UNLOCK_HOP_FROM, 1f)
        return copy(
            unlock = p,
            eyeOpen = phase(p, UNLOCK_EYES_FROM, UNLOCK_EYES_TO),
            lift = HOP_HEIGHT * sin(hop * PI.toFloat()),
            lockGlint = lockGlint * (1f - p),
        )
    }

    companion object {
        /** The resting smile: a slight upward curve. */
        const val SMILE = 0.35f

        private const val BREATH_SCALE = 0.02f
        private const val HOP_HEIGHT = 5f
        private const val TILT_DEGREES = 8f
        private const val LEAN_DEGREES = 4f
        private const val STILL_MOUTH = 0.4f
        private const val STILL_SHINE = 0.35f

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

                ValoMood.Listening -> base.copy(faceTilt = -TILT_DEGREES, gazeX = 1f, gazeY = 1f)

                ValoMood.Thinking -> base.copy(
                    gazeX = 1f,
                    gazeY = -1f,
                    chinHand = true,
                    shine = 1f,
                    shinePhase = live(moving, { t.cycle }, STILL_SHINE),
                    thinking = true,
                )

                ValoMood.Speaking -> base.copy(
                    mouthOpen = live(moving, { wave(t.speech) }, STILL_MOUTH),
                )

                ValoMood.Happy -> base.copy(
                    lift = live(moving, { HOP_HEIGHT * hop(t.cycle) }, 0f),
                    smile = 1f,
                    eyeSmile = 1f,
                    armsUp = 1f,
                    sparkle = live(moving, { wave(t.cycle) }, 1f),
                )

                ValoMood.Concerned -> base.copy(lean = LEAN_DEGREES, browSoft = 1f, smile = 0f, gazeY = 1f)

                ValoMood.Guarding -> base.copy(flip = live(moving, { guardFlip(t.cycle) }, 1f))

                ValoMood.Resting -> base.copy(
                    lying = true,
                    eyeOpen = 0f,
                    sleeping = true,
                    particlePhase = t.cycle,
                )

                ValoMood.Proud -> base.copy(
                    lock = true,
                    lockGlint = live(moving, { wave(t.cycle) }, 1f),
                    smile = 1f,
                    shine = 1f,
                    shinePhase = live(moving, { t.cycle }, STILL_SHINE),
                )

                // Eyes stay shut, so no blink: calm, not asleep (it stands and smiles).
                ValoMood.Locked -> base.copy(
                    eyeOpen = 0f,
                    smile = 1f,
                    padlock = true,
                    lockGlint = live(moving, { wave(t.cycle) }, 1f),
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

        /** Flip to the shield, hold it, then flip back to show the warning. */
        private fun guardFlip(phase: Float): Float = when {
            phase < FLIP_IN -> phase / FLIP_IN
            phase < HOLD_UNTIL -> 1f
            else -> 1f - (phase - HOLD_UNTIL) / (1f - HOLD_UNTIL)
        }

        private const val HALF = 0.5f
        private const val UNLOCK_EYES_FROM = 0.4f
        private const val UNLOCK_EYES_TO = 0.8f
        private const val UNLOCK_HOP_FROM = 0.45f

        /** Where [value] is between [from] and [to], as 0 to 1. */
        internal fun phase(value: Float, from: Float, to: Float): Float =
            ((value - from) / (to - from)).coerceIn(0f, 1f)

        private const val FLIP_IN = 0.25f
        private const val HOLD_UNTIL = 0.75f
    }
}
