package com.shivam.glasslauncher.ui.home

import androidx.compose.ui.geometry.Offset
import com.shivam.glasslauncher.icons.IconRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IconDepthTest {
    @Test fun leansAsFarAsItGoesAndNoFurther() {
        assertEquals(Offset.Zero, leaning(Offset.Zero))
        assertEquals(Offset(1f, -1f), leaning(Offset(0.9f, -0.9f)))
        assertEquals(0.5f, leaning(Offset(0.165f, 0f)).x, 0.001f)
    }

    /** A layer moved all the way still covers the icon, or a gap shows at its edge. */
    @Test fun layersReachTheEdge() = assertTrue(maxOf(FrontShift, -BackShift) <= (IconRenderer.LAYER_ROOM - 1f) / 2f)
}
