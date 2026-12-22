package com.shivam.glasslauncher.ui.home

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetInsetsTest {
    @Test fun widgetsLineUpWithTheIconsBesideThem() {
        val i = widgetInsets(cellW = 112.dp, cellH = 132.dp, icon = 80.dp, label = 22.dp)
        assertEquals(15f, i.top.value, 0.01f) // where a centred icon with its name starts
        assertEquals(37f, i.bottom.value, 0.01f) // the same gap below the name
        assertEquals(11f, i.side.value, 0.01f) // 5 dp outside the icon's sides
        // Tiny cells or icons never squeeze a widget or push it over its neighbours.
        assertEquals(4f, widgetInsets(80.dp, 90.dp, 80.dp, 22.dp).top.value, 0.01f)
        assertEquals(14f, widgetInsets(120.dp, 132.dp, 50.dp, 0.dp).side.value, 0.01f)
    }
}
