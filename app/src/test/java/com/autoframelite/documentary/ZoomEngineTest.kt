package com.autoframelite.documentary

import com.autoframelite.documentary.media.ZoomDirection
import com.autoframelite.documentary.media.ZoomEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomEngineTest {

    @Test
    fun `16-image pattern matches exact directions and focus anchors`() {
        val expected = listOf(
            Triple(ZoomDirection.ZOOM_IN, 0.50f, 0.50f),   // 1: Zoom In Centre
            Triple(ZoomDirection.ZOOM_OUT, 0.50f, 0.50f),  // 2: Zoom Out Centre
            Triple(ZoomDirection.ZOOM_IN, 0.25f, 0.50f),   // 3: Zoom In Left Centre
            Triple(ZoomDirection.ZOOM_OUT, 0.25f, 0.50f),  // 4: Zoom Out Left Centre
            Triple(ZoomDirection.ZOOM_IN, 0.75f, 0.50f),   // 5: Zoom In Right Centre
            Triple(ZoomDirection.ZOOM_OUT, 0.75f, 0.50f),  // 6: Zoom Out Right Centre
            Triple(ZoomDirection.ZOOM_IN, 0.50f, 0.25f),   // 7: Zoom In Upper Centre
            Triple(ZoomDirection.ZOOM_OUT, 0.50f, 0.25f),  // 8: Zoom Out Upper Centre
            Triple(ZoomDirection.ZOOM_IN, 0.25f, 0.25f),   // 9: Zoom In Upper Left
            Triple(ZoomDirection.ZOOM_OUT, 0.25f, 0.25f),  // 10: Zoom Out Upper Left
            Triple(ZoomDirection.ZOOM_IN, 0.75f, 0.25f),   // 11: Zoom In Upper Right
            Triple(ZoomDirection.ZOOM_OUT, 0.75f, 0.25f),  // 12: Zoom Out Upper Right
            Triple(ZoomDirection.ZOOM_IN, 0.25f, 0.75f),   // 13: Zoom In Lower Left
            Triple(ZoomDirection.ZOOM_OUT, 0.25f, 0.75f),  // 14: Zoom Out Lower Left
            Triple(ZoomDirection.ZOOM_IN, 0.75f, 0.75f),   // 15: Zoom In Lower Right
            Triple(ZoomDirection.ZOOM_OUT, 0.75f, 0.75f),  // 16: Zoom Out Lower Right
        )

        expected.forEachIndexed { idx, (dir, ax, ay) ->
            val spec = ZoomEngine.specForImageIndex(idx)
            assertEquals("Step ${idx + 1} direction", dir, spec.direction)
            assertEquals("Step ${idx + 1} anchor X", ax, spec.anchor.x, 0.0001f)
            assertEquals("Step ${idx + 1} anchor Y", ay, spec.anchor.y, 0.0001f)
        }

        // Image 17 (idx 16) repeats Image 1; Image 18 (idx 17) repeats Image 2
        assertEquals(ZoomEngine.specForImageIndex(0), ZoomEngine.specForImageIndex(16))
        assertEquals(ZoomEngine.specForImageIndex(1), ZoomEngine.specForImageIndex(17))
        assertEquals(ZoomEngine.specForImageIndex(0), ZoomEngine.specForImageIndex(32))
    }

    @Test
    fun `zoom levels interpolate smoothly between 1_00x and 1_25x`() {
        val zoomIn = ZoomEngine.specForImageIndex(0)
        assertEquals(1.00f, ZoomEngine.scaleAt(zoomIn, 0f), 0.0001f)
        assertEquals(1.25f, ZoomEngine.scaleAt(zoomIn, 1f), 0.0001f)
        assertEquals(1.125f, ZoomEngine.scaleAt(zoomIn, 0.5f), 0.001f)

        val zoomOut = ZoomEngine.specForImageIndex(1)
        assertEquals(1.25f, ZoomEngine.scaleAt(zoomOut, 0f), 0.0001f)
        assertEquals(1.00f, ZoomEngine.scaleAt(zoomOut, 1f), 0.0001f)
    }

    @Test
    fun `uv crop stays strictly within normalized bounds without black borders across aspect ratios`() {
        val imageSizes = listOf(
            4000 to 3000,  // 4:3
            1080 to 1920,  // Portrait 9:16
            2000 to 2000,  // Square 1:1
            3840 to 1600,  // Ultrawide 2.4:1
        )
        for (idx in 0 until 16) {
            val spec = ZoomEngine.specForImageIndex(idx)
            for ((w, h) in imageSizes) {
                for (p in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
                    val uv = ZoomEngine.computeUVRect(spec, p, w, h, 1920, 1080)
                    assertTrue("uMin >= 0", uv.uMin >= -0.0001f)
                    assertTrue("vMin >= 0", uv.vMin >= -0.0001f)
                    assertTrue("uMax <= 1", uv.uMax <= 1.0001f)
                    assertTrue("vMax <= 1", uv.vMax <= 1.0001f)
                    assertTrue("uMax > uMin", uv.uMax > uv.uMin)
                    assertTrue("vMax > vMin", uv.vMax > uv.vMin)
                }
            }
        }
    }
}
