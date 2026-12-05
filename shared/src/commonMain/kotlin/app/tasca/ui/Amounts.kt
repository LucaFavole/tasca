package app.tasca.ui

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.takeOrElse
import app.tasca.domain.Money

/** Whether the app opens with Hide amounts as it was left. When false, it opens with amounts hidden every time. */
internal const val REMEMBER_HIDDEN_AMOUNTS = true

/** Whether a screen opened to change something, such as the keypad or a holding, shows its amounts while they are hidden elsewhere. */
internal const val EDIT_SCREENS_SHOW_AMOUNTS = true

/** Whether the balance widget hides its amount with the app. When false, it always shows it. */
internal const val WIDGETS_FOLLOW_HIDDEN_AMOUNTS = true

/**
 * What stands for the digits of a hidden amount where nothing can be blurred, such as a home-screen widget: always four
 * asterisks, so the length never hints at the size.
 */
const val MASK = "∗∗∗∗"

/**
 * Whether what you have and what you earn is hidden: the totals, the balances, the month's expenses and income, and
 * the investments. Single transactions, budgets, regular payments and Stats always show. [TascaUi] provides it from
 * Settings, and [ShowAmounts] turns it off for an edit screen.
 */
val LocalAmountsHidden = staticCompositionLocalOf { false }

/** [cents] as [Money.format] writes it, or "∗∗∗∗ €" when [hidden]. For what Compose doesn't draw; a screen uses [money]. */
fun amountText(cents: Long, hidden: Boolean, compact: Boolean = false): String =
    if (hidden) "$MASK\u00A0${Money.symbol()}" else Money.format(cents, compact)

// A hidden figure travels inside the text between these two characters, for [AmountsText] to blur. They are private-use
// characters, drawn as empty boxes, so a text that reaches the screen without AmountsText is easy to spot.
private const val VEIL_START = '\uE000'
private const val VEIL_END = '\uE001'

/**
 * [written], an amount or a quantity, with every digit replaced by an 8 and marked to be blurred. The real digits never
 * reach the screen, so no picture of it can be sharpened into the figure; only its length shows.
 */
internal fun veiled(written: String): String {
    val first = written.indexOfFirst { it.isDigit() }
    val last = written.indexOfLast { it.isDigit() }
    if (first < 0) return written
    val digits = written.substring(first, last + 1).map { if (it.isDigit()) '8' else it }.joinToString("")
    return written.substring(0, first) + VEIL_START + digits + VEIL_END + written.substring(last + 1)
}

/**
 * [cents] as [Money.format] writes it, or veiled while amounts are hidden. A screen writes what you have or earn with
 * this and shows it with [AmountsText] or [MoneyText]; a single transaction, a budget or a regular payment uses
 * [Money.format], and always shows.
 */
@Composable @ReadOnlyComposable
fun money(cents: Long, compact: Boolean = false): String =
    Money.format(cents, compact).let { if (LocalAmountsHidden.current) veiled(it) else it }

/** [cents] as [Money.signed] writes it; hidden, it keeps its sign. */
@Composable @ReadOnlyComposable
fun signedMoney(cents: Long): String = Money.signed(cents).let { if (LocalAmountsHidden.current) veiled(it) else it }

/** A number of shares, hidden with the amounts: a quantity times a public price is the value. */
@Composable @ReadOnlyComposable
fun quantity(value: Double): String = formatQuantity(value).let { if (LocalAmountsHidden.current) veiled(it) else it }

/** How wide the blur of a hidden figure is, as a share of the text's size. */
private const val BLUR = 0.32f

/**
 * A Text whose [text] may hold figures from [money], [signedMoney] or [quantity]. While they are hidden it draws them
 * as a blur, in the text's own colour, and a screen reader hears "Amount hidden" in their place. The blur is the text's
 * shadow with the text itself all but transparent, which every Android and iOS version draws.
 */
@Composable
fun AmountsText(
    text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null, maxLines: Int = Int.MAX_VALUE, softWrap: Boolean = true,
    style: TextStyle = LocalTextStyle.current, autoSize: TextAutoSize? = null,
) {
    if (VEIL_START !in text) {
        Text(text, modifier, color = color, fontWeight = fontWeight, textAlign = textAlign, maxLines = maxLines, softWrap = softWrap, style = style, autoSize = autoSize)
        return
    }
    val ink = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }
    val radius = with(LocalDensity.current) { style.fontSize.takeOrElse { 16.sp }.toPx() } * BLUR
    // The shadow keeps its own opacity only when it is not fully opaque, so the faint text doesn't fade it too.
    val veil = SpanStyle(color = ink.copy(alpha = 0.01f), shadow = Shadow(ink.copy(alpha = ink.alpha * 0.99f), Offset.Zero, radius))
    val shown = buildAnnotatedString {
        for ((i, part) in text.split(VEIL_START, VEIL_END).withIndex()) {
            if (i % 2 == 1) withStyle(veil) { append(part) } else append(part)
        }
    }
    Text(
        shown, modifier.clearAndSetSemantics { this.text = AnnotatedString(spokenAmounts(text)) }, color = color,
        fontWeight = fontWeight, textAlign = textAlign, maxLines = maxLines, softWrap = softWrap, style = style, autoSize = autoSize,
    )
}

/** An amount on its own, blurred and read as "Amount hidden" while amounts are hidden. */
@Composable
fun MoneyText(
    cents: Long, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null, signed: Boolean = false, compact: Boolean = false,
) = AmountsText(if (signed) signedMoney(cents) else money(cents, compact), modifier, color, fontWeight, style = style)

/** [text] as it is read aloud: "Amount hidden" for a hidden amount alone, else each one as "hidden amount", and a hidden quantity as "hidden". */
internal fun spokenAmounts(text: String): String {
    val symbol = Regex.escape("\u00A0${Money.symbol()}")
    val spoken = text
        .replace(Regex("$VEIL_START[^$VEIL_END]*$VEIL_END$symbol"), "hidden amount")
        .replace(Regex("$VEIL_START[^$VEIL_END]*$VEIL_END"), "hidden")
    return if (spoken.trimStart('+', '−') == "hidden amount") "Amount hidden" else spoken
}

/** The eye in a tab's top bar, beside Settings: crossed while amounts are hidden. */
@Composable
fun HideAmountsButton(vm: AppViewModel) {
    val hidden = LocalAmountsHidden.current
    IconToggleButton(checked = hidden, onCheckedChange = vm::setAmountsHidden) {
        Icon(if (hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, "Hide amounts")
    }
}

/** A screen or dialog opened to change something shows its amounts: nobody can check a figure blind. */
@Composable
fun ShowAmounts(content: @Composable () -> Unit) {
    if (EDIT_SCREENS_SHOW_AMOUNTS) CompositionLocalProvider(LocalAmountsHidden provides false, content) else content()
}
