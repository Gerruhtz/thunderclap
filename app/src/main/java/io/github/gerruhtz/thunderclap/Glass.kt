package io.github.gerruhtz.thunderclap

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val FROST = 28.dp
private const val SELECTED_SCALE = 1.04f

val CardShape = RoundedCornerShape(22.dp)
val PanelShape = RoundedCornerShape(28.dp)
val PillShape = RoundedCornerShape(50)

/** A blurred copy of what is behind the glass. */
private val LocalFrost = staticCompositionLocalOf<GraphicsLayer?> { null }

/** Shows [content] in front of [backdrop], which everything with [glass] lets through blurred. */
@Composable
fun GlassScene(backdrop: @Composable BoxScope.() -> Unit, content: @Composable BoxScope.() -> Unit) {
    val sharp = rememberGraphicsLayer()
    val frost = rememberGraphicsLayer()
    val radius = with(LocalDensity.current) { FROST.toPx() }
    Box(Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier.matchParentSize().drawWithContent {
                sharp.record { this@drawWithContent.drawContent() }
                frost.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
                frost.record { drawLayer(sharp) }
                drawLayer(sharp)
            },
            content = backdrop,
        )
        CompositionLocalProvider(LocalFrost provides frost) { content() }
    }
}

/**
 * Frosted glass with light on its upper edge. [selected] glass glows. [solid] is how
 * much of the panel colour covers the frost, for glass over something other than the backdrop.
 */
@Composable
fun Modifier.glass(shape: Shape = CardShape, selected: Boolean = false, solid: Float = 0f, glow: Dp = 18.dp): Modifier {
    val frost = LocalFrost.current
    val colors = palette
    var position by remember { mutableStateOf(Offset.Zero) }
    val base = if (selected) {
        shadow(glow, shape, ambientColor = Lightning, spotColor = Lightning)
    } else {
        this
    }
    return base
        .onGloballyPositioned { position = it.positionInRoot() }
        .clip(shape)
        .drawBehind {
            if (frost != null) translate(-position.x, -position.y) { drawLayer(frost) }
            if (solid > 0f) drawRect(colors.background.copy(alpha = solid))
            drawRect(Brush.linearGradient(listOf(colors.sheen.copy(alpha = colors.glass * 1.6f), colors.sheen.copy(alpha = colors.glass * 0.7f))))
            if (selected) drawRect(Lightning.copy(alpha = 0.22f))
        }
        .drawWithContent {
            drawContent()
            val outline = shape.createOutline(size, layoutDirection, this)
            if (selected) {
                drawOutline(outline, Lightning, style = Stroke(5.dp.toPx()))
            } else {
                drawEdge(outline, colors.edge)
            }
        }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawEdge(outline: Outline, color: Color) = drawOutline(
    outline = outline,
    brush = Brush.verticalGradient(listOf(color, color.copy(alpha = color.alpha * 0.2f))),
    style = Stroke(2.dp.toPx()),
)

/** Lifts the selected thing a little. */
@Composable
fun Modifier.lift(selected: Boolean): Modifier {
    val scale by animateFloatAsState(if (selected) SELECTED_SCALE else 1f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "lift")
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
