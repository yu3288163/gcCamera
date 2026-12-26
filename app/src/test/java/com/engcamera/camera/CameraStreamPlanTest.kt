package com.engcamera.camera

import com.engcamera.data.FrameRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraStreamPlanTest {
    @Test
    fun standardPhotoNeverSharesACropWithVideo() {
        val plans = cameraStreamPlans(FrameRatio.STANDARD, videoMode = false)
        assertTrue(plans.first().native4x3)
        assertTrue(plans.all { !it.video && !it.sharedViewport })
        assertTrue(plans.any { it.native4x3 })
        assertFalse(plans.last().native4x3)
    }

    @Test
    fun unsupportedViewportCombinationKeepsNativePhotosFirst() {
        val plans = cameraStreamPlans(FrameRatio.STANDARD, videoMode = false)
        val withoutNativeSizes = plans.first { !it.native4x3 }
        assertFalse(withoutNativeSizes.sharedViewport)
    }

    @Test
    fun nativeJpegNeedsNoAdditionalCropInAnyOrientation() {
        for ((width, height) in listOf(4000 to 3000, 4032 to 3024, 4096 to 3072, 640 to 480)) {
            assertTrue(FrameRatio.STANDARD.matchesBuffer(width, height))
            assertTrue(FrameRatio.STANDARD.matchesBuffer(height, width))
            assertFalse(FrameRatio.WIDE.matchesBuffer(width, height))
            assertFalse(FrameRatio.SQUARE.matchesBuffer(width, height))
        }
        assertFalse(FrameRatio.STANDARD.matchesBuffer(4000, 2250))
        assertFalse(FrameRatio.STANDARD.matchesBuffer(2250, 4000))
        assertTrue(FrameRatio.WIDE.matchesBuffer(1080, 1920))
        assertTrue(FrameRatio.SQUARE.matchesBuffer(3024, 3024))
    }

    @Test
    fun recordingKeepsACompatibleFallback() {
        for (ratio in FrameRatio.entries) {
            val plans = cameraStreamPlans(ratio, videoMode = true)
            assertTrue(plans.all { it.video && it.sharedViewport })
            assertEquals(ratio == FrameRatio.STANDARD, plans.first().native4x3)
            assertFalse(plans.last().native4x3)
        }
    }

    @Test
    fun squareAndWideStillAlignPreviewAndPhotoWithoutARecordingStream() {
        for (ratio in listOf(FrameRatio.WIDE, FrameRatio.SQUARE)) {
            val plans = cameraStreamPlans(ratio, videoMode = false)
            assertTrue(plans.first().sharedViewport)
            assertTrue(plans.all { !it.video && !it.native4x3 })
            assertFalse(plans.last().sharedViewport)
        }
    }
}
