package com.autoframelite.documentary

import com.autoframelite.documentary.domain.models.ScriptEntry
import com.autoframelite.documentary.domain.timeline.FrameRenderState
import com.autoframelite.documentary.domain.timeline.TimelineBuilder
import com.autoframelite.documentary.media.TransitionEngine
import com.autoframelite.documentary.media.TransitionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TransitionEngineAndTimelineTest {

    @Test
    fun `all 32 transitions exist with unique IDs 0 to 31`() {
        assertEquals(32, TransitionType.entries.size)
        assertEquals((0..31).toSet(), TransitionType.entries.map { it.id }.toSet())
    }

    @Test
    fun `shuffle bag exhausts all 32 transitions before repeating and avoids adjacent duplicates`() {
        val schedule = TransitionEngine.generateShuffleBagSchedule(
            boundaryCount = 70,
            random = Random(42L),
        )
        assertEquals(70, schedule.size)

        // First 32 boundaries must contain all 32 distinct transitions
        assertEquals(32, schedule.subList(0, 32).toSet().size)
        // Next 32 boundaries (32..63) must also contain all 32 distinct transitions
        assertEquals(32, schedule.subList(32, 64).toSet().size)

        // No adjacent duplicates anywhere, including across cycle boundary 31 -> 32 and 63 -> 64
        for (i in 1 until schedule.size) {
            assertNotEquals("Adjacent duplicate at $i", schedule[i - 1], schedule[i])
        }
    }

    @Test
    fun `transition duration is clamped safely on short intervals without extending timeline`() {
        val entries = listOf(
            ScriptEntry(1, 0L, 400L, 1, ""),
            ScriptEntry(2, 400L, 1_000L, 2, ""),
            ScriptEntry(3, 1_000L, 5_000L, 3, ""),
        )
        val schedule = TransitionEngine.generateShuffleBagSchedule(2, Random(7L))
        val plan = TimelineBuilder.build(
            entries = entries,
            transitionSchedule = schedule,
            transitionDurationMs = 1_000L,
        )

        // Total duration must stay strictly equal to final script timestamp
        assertEquals(5_000L, plan.totalDurationMs)

        // Boundary 0 (between 400ms and 600ms segments) must clamp to <= 400ms
        val b0 = plan.boundaries[0]
        assertEquals(400L, b0.boundaryTimeMs)
        assertTrue(b0.effectiveDurationMs <= 400L)
        assertTrue(b0.windowStartMs >= 0L)

        // Boundary 1 must not overlap boundary 0
        val b1 = plan.boundaries[1]
        assertTrue(b0.windowEndMs <= b1.windowStartMs)

        // Transition frame resolution works cleanly at boundary midpoint
        val stateAtB0 = TimelineBuilder.resolveFrameState(plan, 400L)
        assertTrue(stateAtB0 is FrameRenderState.Transition)
        val transState = stateAtB0 as FrameRenderState.Transition
        assertEquals(schedule[0], transState.boundary.transitionType)
    }
}
