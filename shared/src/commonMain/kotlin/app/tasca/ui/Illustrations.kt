package app.tasca.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The small drawings of empty screens, each a coin that falls into place in a scene: the app icon's pocket, a
 * magnifying glass, a pot with a sprout, a calendar page or a jar.
 */
enum class Illustration { POCKET, MAGNIFIER, SPROUT, CALENDAR, JAR }

/**
 * [illustration] at a fixed size, whatever the text size, in the theme's colours. The first drawing that appears after
 * the app starts has its coin fall into place and bounce once, in 600 ms; then nothing moves. Every later one, and every
 * one while the phone reduces motion, has the coin in place from the first frame. It is only decoration: a screen
 * reader skips it.
 */
@Composable
fun IllustrationImage(illustration: Illustration, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val ink = Ink(
        line = colors.primary, fill = colors.primaryContainer, coin = colors.secondary,
        coinFill = lerp(colors.surface, colors.secondary, 0.3f), detail = lerp(colors.primaryContainer, colors.primary, 0.5f),
    )
    val scene = remember(illustration, ink) { illustration.scene(ink) }
    val still = LocalReduceMotion.current
    // How far above its place the coin is, from 1 (out of sight) to 0 (in place).
    val lift = remember { Animatable(if (still || coinDropped) 0f else 1f) }
    val drop = motionDrop()
    LaunchedEffect(Unit) {
        coinDropped = true
        // The drop's keyframes start from out of sight, so a coin already in place must not run them.
        if (lift.value > 0f) lift.animateTo(0f, drop)
    }
    Box(modifier.size(ILLUSTRATION_SIZE).clipToBounds()) {
        scene.behind?.let { Image(it, null, Modifier.matchParentSize()) }
        Image(
            scene.coin, null,
            Modifier.matchParentSize().graphicsLayer {
                translationY = -lift.value * size.height * FALL
                // Fades in over the first third of the fall, so it doesn't pop up at the top edge.
                alpha = ((1f - lift.value) * 3f).coerceIn(0f, 1f)
            },
        )
        scene.front?.let { Image(it, null, Modifier.matchParentSize()) }
    }
}

/**
 * Whether a drawing has appeared since the app started, so that its coin has had its one drop: on Android and on
 * iPhone alike, a coin drops once per launch. Tests set it back to false to start as a fresh launch.
 */
internal var coinDropped = false

/** How large every illustration is drawn. */
internal val ILLUSTRATION_SIZE = 112.dp

/** How far above its place the coin starts, as a share of the drawing's height. */
private const val FALL = 0.45f

/** The theme's colours as the drawings use them. */
@Immutable
internal data class Ink(val line: Color, val fill: Color, val coin: Color, val coinFill: Color, val detail: Color)

/** A drawing in three layers, all on the same grid, so that the coin can fall behind [front] and in front of [behind]. */
internal class Scene(val behind: ImageVector?, val coin: ImageVector, val front: ImageVector?)

internal fun Illustration.scene(ink: Ink): Scene = when (this) {
    // The pocket's outline, band, rivets and coin are those of ic_launcher_foreground.xml: change the two together.
    Illustration.POCKET -> Scene(
        behind = null,
        coin = coin(ink, 512f, 389f, 171f),
        front = vector {
            shape(path("M200,470H824V640C824,656 806,730.7 512,863C218,730.7 200,656 200,640Z"), fill = ink.fill, stroke = ink.line)
            shape(path("M200,470H824V530H200Z"), fill = ink.line)
            shape(circle(255.5f, 500f, 25.5f), fill = ink.fill)
            shape(circle(768.5f, 500f, 25.5f), fill = ink.fill)
            shape(path(STITCHES), stroke = ink.detail, width = DETAIL_LINE, cap = StrokeCap.Butt)
        },
    )
    Illustration.MAGNIFIER -> Scene(
        behind = null,
        coin = coin(ink, 448f, 448f, 150f),
        front = vector {
            shape(path("M640,640L800,800"), stroke = ink.line, width = 80f)
            shape(circle(448f, 448f, 240f), fill = ink.fill, fillAlpha = GLASS, stroke = ink.line, width = 40f)
            // A glint on the glass, between the coin and the rim.
            shape(path("M269.5,383A190,190 0,0 1,383,269.5"), stroke = ink.detail, width = DETAIL_LINE * 2)
        },
    )
    Illustration.SPROUT -> Scene(
        behind = vector {
            shape(path("M400,580C400,500 392,420 404,330"), stroke = ink.line)
            shape(path("M400,440Q300,440 246,350Q350,336 400,440Z"), fill = ink.fill, stroke = ink.line)
            shape(path("M404,340Q414,246 500,196Q504,292 404,340Z"), fill = ink.fill, stroke = ink.line)
        },
        coin = coin(ink, 590f, 540f, 130f),
        front = vector {
            shape(path("M330,620L366,826Q370,850 394,850H630Q654,850 658,826L694,620Z"), fill = ink.fill, stroke = ink.line)
            shape(path("M296,560H728V620H296Z"), fill = ink.line, stroke = ink.line)
        },
    )
    Illustration.CALENDAR -> Scene(
        behind = vector {
            shape(path("M222,310Q222,250 282,250H742Q802,250 802,310V750Q802,810 742,810H282Q222,810 222,750Z"), fill = ink.fill, stroke = ink.line)
            shape(path("M222,370V310Q222,250 282,250H742Q802,250 802,310V370Z"), fill = ink.line, stroke = ink.line)
            for (x in listOf(372f, 652f)) {
                shape(path("M$x,310V200"), stroke = ink.line)
                shape(circle(x, 310f, 25f), fill = ink.fill)
            }
            for (y in listOf(470f, 590f, 710f)) for (x in listOf(317f, 447f, 577f, 707f)) shape(circle(x, y, 20f), fill = ink.detail)
        },
        coin = coin(ink, 642f, 650f, 110f),
        front = null,
    )
    Illustration.JAR -> Scene(
        behind = null,
        coin = coin(ink, 512f, 690f, 130f),
        front = vector {
            shape(
                path("M372,360C372,410 282,420 282,510V760Q282,840 362,840H662Q742,840 742,760V510C742,420 652,410 652,360Z"),
                fill = ink.fill, fillAlpha = GLASS, stroke = ink.line,
            )
            shape(path("M352,300H672V360H352Z"), fill = ink.line, stroke = ink.line)
            shape(path("M320,520H360M400,520H440M480,520H544M584,520H624M664,520H704"), stroke = ink.detail, width = DETAIL_LINE, cap = StrokeCap.Butt)
        },
    )
}

/** The side of the square grid the drawings are made on, the app icon's own (`ic_launcher_foreground.xml`). */
private const val GRID = 1024f

/** The width of every line, about 2.5 dp at [ILLUSTRATION_SIZE]. */
private const val LINE = 22f

/** The width of stitches and other details. */
private const val DETAIL_LINE = 12f

/** How much a magnifying glass or a jar tints the coin seen through it: the opacity of the glass's fill. */
internal const val GLASS = 0.45f

/**
 * The stitches along the inside of the icon's pocket, as dashes: a copy of the stroked path in
 * `app/src/main/res/drawable/ic_launcher_foreground.xml`, so that a change to the icon's stitches is made here too.
 */
private const val STITCHES = "M244,560L244,594M244,620L244,640L244.12,642.29L244.49,644.67L245.1,647.12L245.95,649.66L247.04,652.27L247.61,653.4" +
    "M262.98,674.25L264.41,675.76L267.64,678.99L271.11,682.29L274.81,685.64L278.75,689.06L282.92,692.52L287.32,696.04L288.35,696.84" +
    "M309.38,712.11L312.75,714.4L318.52,718.21L324.51,722.06L330.73,725.95L337.18,729.88L338.04,730.4" +
    "M360.56,743.39L365.19,745.96L372.74,750.05L380.51,754.18L388.51,758.33L390.56,759.38" +
    "M413.84,770.96L422.65,775.18L431.73,779.44L441.02,783.72L444.64,785.36" +
    "M468.42,795.88L470.17,796.64L480.32,800.97L490.67,805.31L499.76,809.05" +
    "M780,560L780,594M780,620L780,640L779.88,642.29L779.51,644.67L778.9,647.12L778.05,649.66L776.96,652.27L776.39,653.4" +
    "M761.02,674.25L759.59,675.76L756.36,678.99L752.89,682.29L749.19,685.64L745.25,689.06L741.08,692.52L736.68,696.04L735.65,696.84" +
    "M714.62,712.11L711.25,714.4L705.48,718.21L699.49,722.06L693.27,725.95L686.82,729.88L685.96,730.4" +
    "M663.44,743.39L658.81,745.96L651.26,750.05L643.49,754.18L635.49,758.33L633.44,759.38" +
    "M610.16,770.96L601.35,775.18L592.27,779.44L582.98,783.72L579.36,785.36" +
    "M555.58,795.88L553.83,796.64L543.68,800.97L533.33,805.31L524.24,809.05"

/** The icon's coin as a line drawing: two rings around ([cx], [cy]), the outer one of radius [r]. */
private fun coin(ink: Ink, cx: Float, cy: Float, r: Float) = vector {
    shape(circle(cx, cy, r), fill = ink.coinFill, stroke = ink.coin)
    shape(circle(cx, cy, r * 0.75f), stroke = ink.coin, width = LINE * 0.7f)
}

private fun vector(content: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(defaultWidth = ILLUSTRATION_SIZE, defaultHeight = ILLUSTRATION_SIZE, viewportWidth = GRID, viewportHeight = GRID)
        .apply(content).build()

private fun path(data: String): List<PathNode> = addPathNodes(data)

private fun circle(cx: Float, cy: Float, r: Float): List<PathNode> = PathBuilder().apply {
    moveTo(cx - r, cy)
    arcToRelative(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, dx1 = 2 * r, dy1 = 0f)
    arcToRelative(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, dx1 = -2 * r, dy1 = 0f)
    close()
}.nodes

private fun ImageVector.Builder.shape(
    nodes: List<PathNode>, fill: Color? = null, fillAlpha: Float = 1f, stroke: Color? = null, width: Float = LINE,
    cap: StrokeCap = StrokeCap.Round,
) {
    addPath(
        nodes, fill = fill?.let(::SolidColor), fillAlpha = fillAlpha, stroke = stroke?.let(::SolidColor),
        strokeLineWidth = width, strokeLineCap = cap, strokeLineJoin = StrokeJoin.Round,
    )
}
