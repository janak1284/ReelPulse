package com.reelpulse.app.ui.theme

import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle

/**
 * Standard ReelPulse physics & timing tokens from DESIGN.md.
 * Every animated component respects Settings.Global.ANIMATOR_DURATION_SCALE.
 */
object ReelPulseMotion {
    val SnappySpring: SpringSpec<Float> = spring(
        dampingRatio = 0.82f,
        stiffness = 520f,
    )

    val SmoothSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.86f,
        stiffness = 320f,
    )

    val ChartTween: TweenSpec<Float> = tween(
        durationMillis = 360,
        easing = FastOutSlowInEasing,
    )

    val ExitTween: TweenSpec<Float> = tween(
        durationMillis = 180,
        easing = FastOutLinearInEasing,
    )

    fun <T> snappySpringSpec(): SpringSpec<T> = spring(
        dampingRatio = 0.82f,
        stiffness = 520f,
    )

    fun <T> smoothSpringSpec(): SpringSpec<T> = spring(
        dampingRatio = 0.86f,
        stiffness = 320f,
    )
}

@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
            scale == 0f
        }.getOrDefault(false)
    }
}

/**
 * Reusable press feedback scale (0.97f) using SnappySpring and honoring reduced motion.
 */
@Composable
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.97f,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = rememberReducedMotion()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = if (reducedMotion) snap() else ReelPulseMotion.SnappySpring,
        label = "pressScale",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Rolling vertical counter for numeric KPIs (remaining Reels, total watched, streak).
 * Respects reduced motion accessibility settings.
 */
@Composable
fun RollingCounterText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    if (reducedMotion) {
        Text(
            text = text,
            style = style,
            color = color,
            modifier = modifier,
        )
        return
    }
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            (slideInVertically(
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                initialOffsetY = { it / 2 },
            ) + fadeIn(tween(180))) togetherWith (slideOutVertically(
                animationSpec = tween(durationMillis = 180, easing = FastOutLinearInEasing),
                targetOffsetY = { -it / 2 },
            ) + fadeOut(tween(140)))
        },
        modifier = modifier,
        label = "rollingCounter",
    ) { value ->
        Text(
            text = value,
            style = style,
            color = color,
        )
    }
}
