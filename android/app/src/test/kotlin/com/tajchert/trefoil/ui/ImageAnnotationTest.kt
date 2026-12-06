package com.tajchert.trefoil.ui

import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageAnnotationTest {
    @Test
    fun fittedImageRectPreservesAspectRatioAndCentersLandscape() {
        val rect = computeFittedImageRect(containerWidth = 400f, containerHeight = 400f, imageWidth = 800, imageHeight = 400)
        assertTrue(rect.isValid)
        assertEquals(0f, rect.left, 0.01f)
        assertEquals(100f, rect.top, 0.01f)
        assertEquals(400f, rect.width, 0.01f)
        assertEquals(200f, rect.height, 0.01f)
    }

    @Test
    fun fittedImageRectPreservesAspectRatioAndCentersPortrait() {
        val rect = computeFittedImageRect(containerWidth = 600f, containerHeight = 400f, imageWidth = 200, imageHeight = 400)
        assertTrue(rect.isValid)
        assertEquals(200f, rect.left, 0.01f)
        assertEquals(0f, rect.top, 0.01f)
        assertEquals(200f, rect.width, 0.01f)
        assertEquals(400f, rect.height, 0.01f)
    }

    @Test
    fun fittedImageRectHandlesZeroDimensions() {
        assertFalse(computeFittedImageRect(0f, 100f, 100, 100).isValid)
        assertFalse(computeFittedImageRect(100f, 100f, 0, 100).isValid)
    }

    @Test
    fun normPointMapsAndClampsInsideImageRect() {
        val rect = FittedImageRect(left = 50f, top = 100f, width = 200f, height = 100f)
        assertTrue(isInsideImageRect(50f, 100f, rect))
        assertTrue(isInsideImageRect(250f, 200f, rect))
        assertFalse(isInsideImageRect(49f, 150f, rect))
        assertFalse(isInsideImageRect(150f, 201f, rect))

        val mid = clampToNormPoint(150f, 150f, rect)
        assertEquals(0.5f, mid.x, 0.001f)
        assertEquals(0.5f, mid.y, 0.001f)

        val outside = clampToNormPoint(-20f, 500f, rect)
        assertEquals(0f, outside.x, 0.001f)
        assertEquals(1f, outside.y, 0.001f)
    }

    @Test
    fun arrowHeadGeometryIsSymmetricAndSkipsDegenerateSegments() {
        assertNull(computeArrowHeadPoints(10f, 10f, 10.5f, 10.5f, 6f))
        val head = computeArrowHeadPoints(0f, 0f, 100f, 0f, 6f)
        assertNotNull(head)
        head!!
        assertTrue(head.shaftEndX < 100f && head.shaftEndX > 50f)
        assertEquals(0f, head.shaftEndY, 0.01f)
        assertEquals(head.leftX, head.rightX, 0.01f)
        assertEquals(abs(head.leftY), abs(head.rightY), 0.01f)
        assertTrue(head.leftY * head.rightY < 0f)
        assertEquals(hypot(100f - head.leftX, -head.leftY), hypot(100f - head.rightX, -head.rightY), 0.01f)
    }

    @Test
    fun formatAttachmentSizeHandlesNegativesCarryOverAndRootLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            assertEquals("0 B", formatAttachmentSize(-42L))
            assertEquals("0 B", formatAttachmentSize(0L))
            assertEquals("1023 B", formatAttachmentSize(1023L))
            assertEquals("1 KB", formatAttachmentSize(1024L))
            assertEquals("1023 KB", formatAttachmentSize(1024L * 1024L - 513L))
            // Carry-over boundary must promote to 1.0 MB instead of printing "1024 KB".
            assertEquals("1.0 MB", formatAttachmentSize(1024L * 1024L - 512L))
            assertEquals("1.0 MB", formatAttachmentSize(1024L * 1024L))
            assertEquals("2.5 MB", formatAttachmentSize((2.5 * 1024 * 1024).toLong()))
        } finally {
            Locale.setDefault(previous)
        }
    }
}
