package com.autoframelite.documentary.media

import kotlin.math.PI
import kotlin.math.cos

enum class ZoomDirection {
    ZOOM_IN,
    ZOOM_OUT,
}

data class FocusAnchor(
    val label: String,
    val x: Float,
    val y: Float,
)

data class ZoomSpec(
    val patternStep: Int, // 1..16
    val direction: ZoomDirection,
    val anchor: FocusAnchor,
) {
    val startScale: Float get() = if (direction == ZoomDirection.ZOOM_IN) MIN_ZOOM else MAX_ZOOM
    val endScale: Float get() = if (direction == ZoomDirection.ZOOM_IN) MAX_ZOOM else MIN_ZOOM

    val displayName: String
        get() {
            val verb = if (direction == ZoomDirection.ZOOM_IN) "Zoom In" else "Zoom Out"
            return "$verb ${anchor.label}"
        }

    companion object {
        const val MIN_ZOOM = 1.00f
        const val MAX_ZOOM = 1.25f
    }
}

data class UVRect(
    val uMin: Float,
    val vMin: Float,
    val uMax: Float,
    val vMax: Float,
    val scale: Float,
)

object ZoomEngine {

    private val ANCHOR_CENTRE = FocusAnchor("Centre", 0.50f, 0.50f)
    private val ANCHOR_LEFT_CENTRE = FocusAnchor("Left Centre", 0.25f, 0.50f)
    private val ANCHOR_RIGHT_CENTRE = FocusAnchor("Right Centre", 0.75f, 0.50f)
    private val ANCHOR_UPPER_CENTRE = FocusAnchor("Upper Centre", 0.50f, 0.25f)
    private val ANCHOR_UPPER_LEFT = FocusAnchor("Upper Left", 0.25f, 0.25f)
    private val ANCHOR_UPPER_RIGHT = FocusAnchor("Upper Right", 0.75f, 0.25f)
    private val ANCHOR_LOWER_LEFT = FocusAnchor("Lower Left", 0.25f, 0.75f)
    private val ANCHOR_LOWER_RIGHT = FocusAnchor("Lower Right", 0.75f, 0.75f)

    val PATTERN_16: List<ZoomSpec> = listOf(
        ZoomSpec(1, ZoomDirection.ZOOM_IN, ANCHOR_CENTRE),
        ZoomSpec(2, ZoomDirection.ZOOM_OUT, ANCHOR_CENTRE),
        ZoomSpec(3, ZoomDirection.ZOOM_IN, ANCHOR_LEFT_CENTRE),
        ZoomSpec(4, ZoomDirection.ZOOM_OUT, ANCHOR_LEFT_CENTRE),
        ZoomSpec(5, ZoomDirection.ZOOM_IN, ANCHOR_RIGHT_CENTRE),
        ZoomSpec(6, ZoomDirection.ZOOM_OUT, ANCHOR_RIGHT_CENTRE),
        ZoomSpec(7, ZoomDirection.ZOOM_IN, ANCHOR_UPPER_CENTRE),
        ZoomSpec(8, ZoomDirection.ZOOM_OUT, ANCHOR_UPPER_CENTRE),
        ZoomSpec(9, ZoomDirection.ZOOM_IN, ANCHOR_UPPER_LEFT),
        ZoomSpec(10, ZoomDirection.ZOOM_OUT, ANCHOR_UPPER_LEFT),
        ZoomSpec(11, ZoomDirection.ZOOM_IN, ANCHOR_UPPER_RIGHT),
        ZoomSpec(12, ZoomDirection.ZOOM_OUT, ANCHOR_UPPER_RIGHT),
        ZoomSpec(13, ZoomDirection.ZOOM_IN, ANCHOR_LOWER_LEFT),
        ZoomSpec(14, ZoomDirection.ZOOM_OUT, ANCHOR_LOWER_LEFT),
        ZoomSpec(15, ZoomDirection.ZOOM_IN, ANCHOR_LOWER_RIGHT),
        ZoomSpec(16, ZoomDirection.ZOOM_OUT, ANCHOR_LOWER_RIGHT),
    )

    fun specForImageIndex(zeroBasedIndex: Int): ZoomSpec {
        val safeIndex = ((zeroBasedIndex % PATTERN_16.size) + PATTERN_16.size) % PATTERN_16.size
        return PATTERN_16[safeIndex]
    }

    fun easeInOut(progress: Float): Float {
        val t = progress.coerceIn(0f, 1f)
        return (0.5 - 0.5 * cos(PI * t)).toFloat()
    }

    fun scaleAt(spec: ZoomSpec, rawProgress: Float): Float {
        val eased = easeInOut(rawProgress)
        return spec.startScale + (spec.endScale - spec.startScale) * eased
    }

    /**
     * Computes normalized texture UV crop rectangle in [0, 1]^2 that:
     * 1. Preserves source image aspect ratio on the 16:9 canvas (crop-to-fill, no distortion).
     * 2. Applies smooth zoom between 1.00x and 1.25x around the normalized focus anchor.
     * 3. Clamps strictly inside [0, 1]^2 so black borders can never appear.
     */
    fun computeUVRect(
        spec: ZoomSpec,
        rawProgress: Float,
        imageWidth: Int,
        imageHeight: Int,
        canvasWidth: Int,
        canvasHeight: Int,
    ): UVRect {
        val safeImgW = imageWidth.coerceAtLeast(1).toFloat()
        val safeImgH = imageHeight.coerceAtLeast(1).toFloat()
        val safeCanW = canvasWidth.coerceAtLeast(1).toFloat()
        val safeCanH = canvasHeight.coerceAtLeast(1).toFloat()

        val imageAspect = safeImgW / safeImgH
        val canvasAspect = safeCanW / safeCanH

        val baseU: Float
        val baseV: Float
        if (imageAspect > canvasAspect) {
            baseU = (canvasAspect / imageAspect).coerceIn(0.01f, 1f)
            baseV = 1f
        } else {
            baseU = 1f
            baseV = (imageAspect / canvasAspect).coerceIn(0.01f, 1f)
        }

        val scale = scaleAt(spec, rawProgress).coerceIn(ZoomSpec.MIN_ZOOM, ZoomSpec.MAX_ZOOM)
        val visU = baseU / scale
        val visV = baseV / scale

        // Normalized zoom factor in [0, 1]: 0 at 1.00x, 1 at 1.25x
        val zoomRatio = ((scale - ZoomSpec.MIN_ZOOM) / (ZoomSpec.MAX_ZOOM - ZoomSpec.MIN_ZOOM))
            .coerceIn(0f, 1f)

        val targetCx = (0.5f + (spec.anchor.x - 0.5f) * baseU).coerceIn(visU * 0.5f, 1f - visU * 0.5f)
        val targetCy = (0.5f + (spec.anchor.y - 0.5f) * baseV).coerceIn(visV * 0.5f, 1f - visV * 0.5f)

        val cx = (0.5f + (targetCx - 0.5f) * zoomRatio).coerceIn(visU * 0.5f, 1f - visU * 0.5f)
        val cy = (0.5f + (targetCy - 0.5f) * zoomRatio).coerceIn(visV * 0.5f, 1f - visV * 0.5f)

        val uMin = (cx - visU * 0.5f).coerceIn(0f, 1f - visU)
        val vMin = (cy - visV * 0.5f).coerceIn(0f, 1f - visV)

        return UVRect(
            uMin = uMin,
            vMin = vMin,
            uMax = (uMin + visU).coerceAtMost(1f),
            vMax = (vMin + visV).coerceAtMost(1f),
            scale = scale,
        )
    }
}
