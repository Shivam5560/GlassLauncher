package com.shivam.glasslauncher.ui.glass

import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin

/**
 * Reads a `derivedStateOf` inside a `graphicsLayer {}` block; do it before anything is set there. Compose (1.8) uses one
 * scope object for all layers, and working out a derived state can make it update other layers in the middle of this
 * block. Whatever they set stayed in the scope: glass took over the shift or the zero alpha of a card in the
 * notification pile, and cards were missing or in the wrong place. So the scope is cleared after the read.
 */
internal inline fun <T> GraphicsLayerScope.first(read: () -> T): T {
    val value = read()
    alpha = 1f
    scaleX = 1f; scaleY = 1f
    translationX = 0f; translationY = 0f
    rotationX = 0f; rotationY = 0f; rotationZ = 0f
    shadowElevation = 0f
    transformOrigin = TransformOrigin.Center
    shape = RectangleShape
    clip = false
    renderEffect = null
    compositingStrategy = CompositingStrategy.Auto
    return value
}
