package com.zhhach.mediaplus.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch

val LocalIsTv = staticCompositionLocalOf { false }

fun isTelevisionDevice(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    return isTvMode || hasLeanback
}

/**
 * Global [IndicationNodeFactory] that renders normal subtle press feedback on touch devices
 * and draws a high-contrast focus ring whenever any element receives D-pad / keyboard focus.
 * Touch interactions do not emit [FocusInteraction.Focus], keeping mobile touch UX untouched.
 */
class TvFocusIndication(
    private val focusColor: Color,
    private val pressColor: Color,
    private val cornerRadius: Dp = 12.dp,
    private val strokeWidth: Dp = 2.5.dp
) : IndicationNodeFactory {

    override fun create(interactionSource: InteractionSource): DelegatableNode {
        return TvFocusIndicationNode(
            interactionSource = interactionSource,
            focusColor = focusColor,
            pressColor = pressColor,
            cornerRadius = cornerRadius,
            strokeWidth = strokeWidth
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TvFocusIndication) return false
        return focusColor == other.focusColor &&
            pressColor == other.pressColor &&
            cornerRadius == other.cornerRadius &&
            strokeWidth == other.strokeWidth
    }

    override fun hashCode(): Int {
        var result = focusColor.hashCode()
        result = 31 * result + pressColor.hashCode()
        result = 31 * result + cornerRadius.hashCode()
        result = 31 * result + strokeWidth.hashCode()
        return result
    }
}

private class TvFocusIndicationNode(
    private val interactionSource: InteractionSource,
    private val focusColor: Color,
    private val pressColor: Color,
    private val cornerRadius: Dp,
    private val strokeWidth: Dp
) : Modifier.Node(), DrawModifierNode {

    private var isPressed = false
    private var isFocused = false

    override fun onAttach() {
        coroutineScope.launch {
            var pressCount = 0
            var focusCount = 0
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> pressCount++
                    is PressInteraction.Release, is PressInteraction.Cancel -> pressCount = (pressCount - 1).coerceAtLeast(0)
                    is FocusInteraction.Focus -> focusCount++
                    is FocusInteraction.Unfocus -> focusCount = (focusCount - 1).coerceAtLeast(0)
                }
                val nextPressed = pressCount > 0
                val nextFocused = focusCount > 0
                if (nextPressed != isPressed || nextFocused != isFocused) {
                    isPressed = nextPressed
                    isFocused = nextFocused
                    invalidateDraw()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val radiusPx = cornerRadius.toPx().coerceAtMost(size.minDimension / 2f)
        val corner = CornerRadius(radiusPx, radiusPx)
        if (isPressed) {
            drawRoundRect(
                color = pressColor.copy(alpha = 0.12f),
                cornerRadius = corner
            )
        }
        if (isFocused) {
            drawRoundRect(
                color = focusColor.copy(alpha = 0.14f),
                cornerRadius = corner
            )
            drawRoundRect(
                color = focusColor,
                cornerRadius = corner,
                style = Stroke(width = strokeWidth.toPx())
            )
        }
    }
}

/**
 * Adds a high-contrast TV / D-pad focus border (and optional gentle zoom) to any Composable,
 * including Material 3 components (Button, IconButton, Tab, Chip, NavigationItem) that use
 * their own internal ripple indication.
 */
fun Modifier.tvFocusRing(
    shape: Shape = RoundedCornerShape(12.dp),
    borderWidth: Dp = 2.5.dp,
    focusedScale: Float = 1f,
    focusBorderColor: Color? = null,
    includeChildFocus: Boolean = false
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) focusedScale else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "tvFocusScale"
    )
    val resolvedColor = focusBorderColor ?: MaterialTheme.colorScheme.primary
    this
        .onFocusChanged { state ->
            isFocused = if (includeChildFocus) (state.isFocused || state.hasFocus) else state.isFocused
        }
        .zIndex(if (isFocused) 1f else 0f)
        .graphicsLayer {
            if (focusedScale != 1f) {
                scaleX = scale
                scaleY = scale
            }
        }
        .then(
            if (isFocused) {
                Modifier.border(borderWidth, resolvedColor, shape)
            } else {
                Modifier
            }
        )
}

/**
 * Focus highlight with gentle TV card pop-out scale for poster & media list cards.
 */
fun Modifier.tvFocusableCard(
    shape: Shape = RoundedCornerShape(14.dp),
    focusedScale: Float = 1.03f
): Modifier = tvFocusRing(
    shape = shape,
    borderWidth = 2.5.dp,
    focusedScale = focusedScale
)
