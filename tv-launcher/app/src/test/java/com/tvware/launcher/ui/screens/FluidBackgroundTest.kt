package com.tvware.launcher.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FluidBackgroundTest {
    private val left = 40f
    private val top = 20f
    private val width = 800f
    private val height = 450f

    @Test
    fun meshKeepsCornersPinned() {
        val vertices = FloatArray((4 + 1) * (3 + 1) * 2)
        fluidMesh(vertices, 4, 3, left, top, width, height, timeSec = 12.34f)

        assertEquals(left, vertices[0], 0.001f)
        assertEquals(top, vertices[1], 0.001f)
        val last = vertices.size - 2
        assertEquals(left + width, vertices[last], 0.001f)
        assertEquals(top + height, vertices[last + 1], 0.001f)
    }

    @Test
    fun meshStaysInsideThePaintedQuad() {
        val vertices = FloatArray((8 + 1) * (5 + 1) * 2)
        fluidMesh(vertices, 8, 5, left, top, width, height, timeSec = 47.5f)

        for (index in vertices.indices step 2) {
            val x = vertices[index]
            val y = vertices[index + 1]
            assertTrue("x=$x out of range", x in left..(left + width))
            assertTrue("y=$y out of range", y in top..(top + height))
        }
    }

    @Test
    fun meshMotionIsDeterministicAndAnimated() {
        val first = FloatArray((6 + 1) * (4 + 1) * 2)
        val second = FloatArray(first.size)
        val later = FloatArray(first.size)
        fluidMesh(first, 6, 4, left, top, width, height, timeSec = 3f)
        fluidMesh(second, 6, 4, left, top, width, height, timeSec = 3f)
        fluidMesh(later, 6, 4, left, top, width, height, timeSec = 19f)

        assertTrue(first.contentEquals(second))
        assertTrue(abs(first[50] - later[50]) > 0.001f)
    }
}
