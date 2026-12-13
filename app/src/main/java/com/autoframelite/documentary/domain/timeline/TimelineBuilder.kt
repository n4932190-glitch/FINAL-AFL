package com.autoframelite.documentary.domain.timeline

import com.autoframelite.documentary.domain.models.ScriptEntry
import com.autoframelite.documentary.domain.models.TimelinePlan
import com.autoframelite.documentary.domain.models.TimelineSegment
import com.autoframelite.documentary.media.TransitionBoundary
import com.autoframelite.documentary.media.TransitionEngine
import com.autoframelite.documentary.media.TransitionType
import com.autoframelite.documentary.media.ZoomEngine

sealed interface FrameRenderState {
    data class Single(
        val segment: TimelineSegment,
        val zoomProgress: Float,
    ) : FrameRenderState

    data class Transition(
        val fromSegment: TimelineSegment,
        val fromZoomProgress: Float,
        val toSegment: TimelineSegment,
        val toZoomProgress: Float,
        val boundary: TransitionBoundary,
        val transitionProgress: Float,
    ) : FrameRenderState
}

object TimelineBuilder {

    fun build(
        entries: List<ScriptEntry>,
        transitionSchedule: List<TransitionType>,
        transitionDurationMs: Long,
    ): TimelinePlan {
        val segments = entries.mapIndexed { idx, entry ->
            val zeroBasedImageIdx = entry.imageNumber - 1
            TimelineSegment(
                segmentIndex = idx,
                imageIndexZeroBased = zeroBasedImageIdx,
                imageNumberOneBased = entry.imageNumber,
                startMs = entry.startMs,
                endMs = entry.endMs,
                zoomSpec = ZoomEngine.specForImageIndex(zeroBasedImageIdx),
            )
        }

        val boundaries = TransitionEngine.buildBoundaries(
            segments = segments,
            schedule = transitionSchedule,
            requestedDurationMs = transitionDurationMs,
        )

        val totalDurationMs = segments.lastOrNull()?.endMs ?: 0L

        return TimelinePlan(
            segments = segments,
            boundaries = boundaries,
            totalDurationMs = totalDurationMs,
            transitionDurationMs = transitionDurationMs,
        )
    }

    fun resolveFrameState(plan: TimelinePlan, timeMs: Long): FrameRenderState? {
        if (plan.segments.isEmpty()) return null

        val clampedTime = timeMs.coerceIn(0L, plan.totalDurationMs)

        // Check active transition window first
        for (boundary in plan.boundaries) {
            if (boundary.effectiveDurationMs > 0L &&
                clampedTime >= boundary.windowStartMs &&
                clampedTime < boundary.windowEndMs
            ) {
                val fromSeg = plan.segments[boundary.fromSegmentIndex]
                val toSeg = plan.segments[boundary.toSegmentIndex]
                val transProgress = ((clampedTime - boundary.windowStartMs).toFloat() /
                    boundary.effectiveDurationMs.toFloat()).coerceIn(0f, 1f)

                val fromZoomProgress = segmentProgress(fromSeg, clampedTime)
                val toZoomProgress = segmentProgress(toSeg, clampedTime)

                return FrameRenderState.Transition(
                    fromSegment = fromSeg,
                    fromZoomProgress = fromZoomProgress,
                    toSegment = toSeg,
                    toZoomProgress = toZoomProgress,
                    boundary = boundary,
                    transitionProgress = transProgress,
                )
            }
        }

        // Otherwise find matching segment (last segment handles clampedTime == totalDurationMs)
        val segment = plan.segments.firstOrNull { seg ->
            clampedTime >= seg.startMs && clampedTime < seg.endMs
        } ?: plan.segments.last()

        return FrameRenderState.Single(
            segment = segment,
            zoomProgress = segmentProgress(segment, clampedTime),
        )
    }

    private fun segmentProgress(segment: TimelineSegment, timeMs: Long): Float {
        val duration = segment.durationMs.coerceAtLeast(1L)
        return ((timeMs - segment.startMs).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }
}
