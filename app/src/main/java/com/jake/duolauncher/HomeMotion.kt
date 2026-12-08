package com.jake.duolauncher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/** iOS-style motion: springy presses, Home icons settling back in, and edit-mode jiggle. */
internal object HomeMotion {
    /** Bumped each time Home becomes visible again after an app was in front. */
    var returnGeneration by mutableIntStateOf(0)
        private set
    fun homeReturned() { returnGeneration++ }

    val pressSpring = spring<Float>(dampingRatio = .45f, stiffness = 650f)
    val pageSpring = spring<Float>(dampingRatio = .86f, stiffness = 360f)
}

/** Home content zooms gently down from 112% and fades in, like returning to the iPhone Home Screen. */
@Composable
internal fun Modifier.homeReturnMotion(): Modifier {
    val generation = HomeMotion.returnGeneration
    val progress = remember { Animatable(1f) }
    LaunchedEffect(generation) {
        if (generation == 0) return@LaunchedEffect
        progress.snapTo(0f)
        progress.animateTo(1f, spring(dampingRatio = .78f, stiffness = Spring.StiffnessMediumLow))
    }
    return graphicsLayer {
        val p = progress.value
        val scale = 1.12f - .12f * p
        scaleX = scale; scaleY = scale
        alpha = (p * 1.6f).coerceIn(0f, 1f)
    }
}

/** Small rotating wobble while icons are being rearranged. */
@Composable
internal fun Modifier.jiggle(active: Boolean, seed: Int): Modifier {
    if (!active) return this
    val transition = rememberInfiniteTransition(label = "jiggle")
    val period = 230 + Math.floorMod(seed, 4) * 15
    val angle by transition.animateFloat(-1.6f, 1.6f,
        infiniteRepeatable(tween(period), RepeatMode.Reverse), label = "jiggle angle")
    return graphicsLayer { rotationZ = if (Math.floorMod(seed, 2) == 0) angle else -angle }
}
