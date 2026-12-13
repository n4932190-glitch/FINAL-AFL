package com.autoframelite.documentary.media

import com.autoframelite.documentary.domain.models.TimelineSegment
import kotlin.math.min
import kotlin.random.Random

enum class TransitionType(val id: Int, val displayName: String) {
    CROSS_DISSOLVE(0, "Cross Dissolve"),
    FADE_TO_BLACK(1, "Fade to Black"),
    FADE_TO_WHITE(2, "Fade to White"),
    FLASH(3, "Flash"),
    SLIDE_LEFT(4, "Slide Left"),
    SLIDE_RIGHT(5, "Slide Right"),
    SLIDE_UP(6, "Slide Up"),
    SLIDE_DOWN(7, "Slide Down"),
    LINEAR_WIPE(8, "Linear Wipe"),
    CIRCLE_WIPE(9, "Circle Wipe"),
    DIAGONAL_WIPE(10, "Diagonal Wipe"),
    CLOCK_WIPE(11, "Clock Wipe"),
    ZOOM_IN_TRANSITION(12, "Zoom In Transition"),
    ZOOM_OUT_TRANSITION(13, "Zoom Out Transition"),
    ZOOM_BLUR(14, "Zoom Blur"),
    ZOOM_THROUGH(15, "Zoom Through"),
    WHIP_PAN(16, "Whip Pan"),
    SPIN(17, "Spin"),
    CUBE(18, "Cube"),
    PUSH(19, "Push"),
    MOTION_BLUR(20, "Motion Blur"),
    GAUSSIAN_BLUR(21, "Gaussian Blur"),
    FOCUS_BLUR(22, "Focus Blur"),
    GLITCH(23, "Glitch"),
    PIXELATE(24, "Pixelate"),
    SPLIT(25, "Split"),
    MASK_REVEAL(26, "Mask Reveal"),
    SHATTER(27, "Shatter"),
    MOSAIC(28, "Mosaic"),
    FILM_DISSOLVE(29, "Film Dissolve"),
    FILM_BURN(30, "Film Burn"),
    LIGHT_LEAK(31, "Light Leak");
}

data class TransitionBoundary(
    val boundaryIndex: Int,
    val fromSegmentIndex: Int,
    val toSegmentIndex: Int,
    val boundaryTimeMs: Long,
    val windowStartMs: Long,
    val windowEndMs: Long,
    val transitionType: TransitionType,
) {
    val effectiveDurationMs: Long get() = windowEndMs - windowStartMs
}

object TransitionEngine {

    val ALLOWED_DURATIONS_MS: List<Long> = (1..10).map { it * 100L }
    const val DEFAULT_DURATION_MS: Long = 500L

    /**
     * Generates a transition schedule using the Shuffle Bag rule:
     * - Shuffles all 32 transitions.
     * - Uses all 32 before repeating any transition.
     * - Never places the same transition on adjacent boundaries (including across bag refills).
     */
    fun generateShuffleBagSchedule(
        boundaryCount: Int,
        random: Random = Random.Default,
    ): List<TransitionType> {
        if (boundaryCount <= 0) return emptyList()

        val allTypes = TransitionType.entries
        val result = ArrayList<TransitionType>(boundaryCount)
        var bag = mutableListOf<TransitionType>()
        var lastSelected: TransitionType? = null

        while (result.size < boundaryCount) {
            if (bag.isEmpty()) {
                bag = allTypes.toMutableList()
                bag.shuffle(random)
                if (lastSelected != null && bag.first() == lastSelected && bag.size > 1) {
                    val swapIdx = 1 + random.nextInt(bag.size - 1)
                    val temp = bag[0]
                    bag[0] = bag[swapIdx]
                    bag[swapIdx] = temp
                }
            }
            val next = bag.removeAt(0)
            result.add(next)
            lastSelected = next
        }

        return result
    }

    /**
     * Builds transition boundary windows clamped strictly to half of each neighbouring segment
     * so transitions never overlap each other, extend video duration, or shift timestamps.
     */
    fun buildBoundaries(
        segments: List<TimelineSegment>,
        schedule: List<TransitionType>,
        requestedDurationMs: Long,
    ): List<TransitionBoundary> {
        if (segments.size < 2) return emptyList()

        val safeRequested = requestedDurationMs.coerceIn(100L, 1000L)
        val boundaries = ArrayList<TransitionBoundary>(segments.size - 1)

        for (i in 0 until segments.size - 1) {
            val left = segments[i]
            val right = segments[i + 1]
            val boundaryMs = left.endMs

            // Clamp so each side uses at most half of its own segment duration
            val maxAllowed = min(left.durationMs, right.durationMs)
            val effectiveDuration = min(safeRequested, maxAllowed).coerceAtLeast(0L)
            val halfLeft = effectiveDuration / 2L
            val halfRight = effectiveDuration - halfLeft

            val type = schedule.getOrElse(i) { TransitionType.entries[i % TransitionType.entries.size] }

            boundaries += TransitionBoundary(
                boundaryIndex = i,
                fromSegmentIndex = left.segmentIndex,
                toSegmentIndex = right.segmentIndex,
                boundaryTimeMs = boundaryMs,
                windowStartMs = boundaryMs - halfLeft,
                windowEndMs = boundaryMs + halfRight,
                transitionType = type,
            )
        }

        return boundaries
    }
}
