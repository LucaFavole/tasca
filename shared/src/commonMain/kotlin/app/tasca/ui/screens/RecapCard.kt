package app.tasca.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.tasca.domain.Money
import app.tasca.domain.MonthRecap
import app.tasca.domain.Recap
import app.tasca.domain.monthName
import app.tasca.ui.LocalAmountsHidden
import app.tasca.ui.LocalReduceMotion
import app.tasca.ui.components.chartColors
import app.tasca.ui.percent
import app.tasca.ui.theme.LocalMoneyColors
import kotlin.random.Random

/** What the month recap card says: [highlight] is the part of [body] drawn in the income colour, and [openLabel] names the tap. */
internal data class RecapWords(val title: String, val body: String, val highlight: String?, val caption: String, val openLabel: String)

/**
 * The words of [recap]'s card. While amounts are [hidden] the card names percents and categories only: a clause with
 * an amount is dropped, never masked.
 */
internal fun recapWords(recap: Recap, hidden: Boolean): RecapWords {
    val m = monthName(recap.month.month).replaceFirstChar(Char::uppercase)
    val leftOut = listOfNotNull(recap.rent?.let { "rent ($it)" }, recap.losses?.let { "losses on sales ($it)" })
    val counted = if (leftOut.isEmpty()) "Counted: all your expenses." else "Counted: all expenses except ${leftOut.joinToString(" and ")}."
    fun usual(months: Int) = "$counted A usual month is the middle of $months recent months."
    fun names(top: List<String>) = top.joinToString(" and ")
    fun words(body: String, caption: String, highlight: String? = null) = RecapWords("$m is done", body, highlight, caption, "Show $m's categories")
    return when (recap) {
        is Recap.Good -> {
            val less = percent(recap.pct.toDouble(), 0) + " less"
            val fell = recap.fell?.let { f ->
                if (hidden) " ${f.name} went down the most." else " ${f.name} went down the most: ${Money.format(f.cents, compact = true)} less."
            }.orEmpty()
            words("You spent $less than in a usual month.$fell", usual(recap.usualOf), less)
        }
        is Recap.Usual -> words("A usual month for spending. The most went to ${names(recap.top)}.", usual(recap.usualOf))
        is Recap.More -> words("The most went to ${names(recap.top)}. See where it went.", usual(recap.usualOf))
        is Recap.NoVerdict -> words(
            "See where it went.",
            when (recap.why) {
                Recap.Why.THIN_MONTH -> "Few expenses were logged in $m, so it isn't compared with a usual month."
                Recap.Why.SHORT_HISTORY -> "Once you've logged ${MonthRecap.MIN_USUAL_MONTHS} full months, this card compares each month with a usual one."
            },
        )
    }
}

/**
 * Home's card about the month just ended, until [onClose]. A tap opens that month's categories. The first time a month
 * shows as good, [celebrate] says so and a short burst of confetti falls inside the card, unless the phone reduces motion.
 */
@Composable
internal fun RecapCard(recap: Recap, celebrate: () -> Boolean, onOpen: () -> Unit, onClose: () -> Unit) {
    val hidden = LocalAmountsHidden.current
    val words = remember(recap, hidden) { recapWords(recap, hidden) }
    val still = LocalReduceMotion.current
    val burst = remember(recap.month) { Animatable(0f) }
    LaunchedEffect(recap.month, recap is Recap.Good) {
        // celebrate() first, so that with reduced motion the moment is spent too.
        if (recap is Recap.Good && celebrate() && !still) burst.animateTo(1f, tween(1200, easing = LinearEasing))
    }
    // Composed only while the burst is under way, and recomposed only as it starts and ends.
    val flying by remember(burst) { derivedStateOf { burst.value > 0f && burst.value < 1f } }
    val shape = MaterialTheme.shapes.large
    val income = LocalMoneyColors.current.income
    Surface(
        Modifier.fillMaxWidth().clip(shape).clickable(onClickLabel = words.openLabel, onClick = onOpen),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Box {
            Column(Modifier.padding(start = 16.dp, top = 4.dp, end = 4.dp, bottom = 16.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        words.title, Modifier.weight(1f).padding(top = 8.dp),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    )
                    IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Close recap") }
                }
                Text(
                    buildAnnotatedString {
                        val highlight = words.highlight
                        val at = if (highlight == null) -1 else words.body.indexOf(highlight)
                        if (highlight == null || at < 0) append(words.body) else {
                            append(words.body.substring(0, at))
                            withStyle(SpanStyle(color = income)) { append(highlight) }
                            append(words.body.substring(at + highlight.length))
                        }
                    },
                    Modifier.padding(end = 12.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    words.caption, Modifier.padding(top = 6.dp, end = 12.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (flying) Confetti(recap, burst::value, Modifier.matchParentSize())
        }
    }
}

/** One piece of confetti: where it starts across the card, when it sets off, how it drifts, falls and spins. */
private class Piece(
    val x: Float, val delay: Float, val drift: Float, val speed: Float, val spin: Float,
    val width: Float, val height: Float, val dot: Boolean, val color: Color,
)

/** [CONFETTI] pieces falling through the card as [progress] goes from 0 to 1, read only while drawing. */
@Composable
private fun Confetti(recap: Recap, progress: () -> Float, modifier: Modifier) {
    val colors = chartColors()
    val pieces = remember(recap.month, colors) {
        // Seeded by the month, so the same month always throws the same confetti.
        val random = Random(recap.month.year * 12 + recap.month.month.ordinal)
        List(CONFETTI) { i ->
            val dot = i % 3 == 2
            Piece(
                x = random.nextFloat(),
                delay = random.nextFloat() * 0.25f,
                drift = random.nextFloat() * 0.4f - 0.2f,
                speed = 0.6f + random.nextFloat() * 0.6f,
                spin = random.nextFloat() * 720f - 360f,
                width = if (dot) 3f else 6f + random.nextFloat() * 4f,
                height = if (dot) 3f else 3f + random.nextFloat() * 2f,
                dot = dot,
                color = colors[i % colors.size],
            )
        }
    }
    Canvas(modifier) {
        val p = progress()
        for (piece in pieces) {
            val t = ((p - piece.delay) / (1 - piece.delay)).coerceIn(0f, 1f)
            val center = Offset((piece.x + piece.drift * t) * size.width, (-0.1f + piece.speed * t + 0.6f * t * t) * size.height)
            val alpha = if (t <= 0.7f) 1f else (1 - t) / 0.3f
            val w = piece.width.dp.toPx()
            val h = piece.height.dp.toPx()
            rotate(piece.spin * t, center) {
                if (piece.dot) drawCircle(piece.color, w / 2, center, alpha)
                else drawRect(piece.color, Offset(center.x - w / 2, center.y - h / 2), Size(w, h), alpha)
            }
        }
    }
}

private const val CONFETTI = 36
