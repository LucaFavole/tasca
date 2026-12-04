package app.tasca.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import app.tasca.domain.Money

/** Whether the app opens with Hide amounts as it was left. When false, it opens with amounts hidden every time. */
internal const val REMEMBER_HIDDEN_AMOUNTS = true

/** Whether a screen opened to change something, such as the keypad or a holding, shows its amounts while they are hidden elsewhere. */
internal const val EDIT_SCREENS_SHOW_AMOUNTS = true

/** Whether the home-screen widgets hide their amounts with the app. When false, they always show them. */
internal const val WIDGETS_FOLLOW_HIDDEN_AMOUNTS = true

/** What stands for the digits of a hidden amount or quantity: always four bullets, so the length never hints at the size. */
const val MASK = "••••"

/** Whether amounts show as "•••• €". [TascaUi] provides it from Settings, and [ShowAmounts] turns it off for an edit screen. */
val LocalAmountsHidden = staticCompositionLocalOf { false }

/** A hidden amount: the mask, then the space and the currency symbol that [Money.format] writes. */
private fun maskedAmount() = "$MASK ${Money.symbol()}"

/** [cents] as [Money.format] writes it, or "•••• €" when [hidden]. */
fun amountText(cents: Long, hidden: Boolean, compact: Boolean = false): String =
    if (hidden) maskedAmount() else Money.format(cents, compact)

/** [cents] as [Money.signed] writes it; when [hidden], the sign stays, so a list still reads as money in and out. */
fun signedAmountText(cents: Long, hidden: Boolean): String = when {
    !hidden -> Money.signed(cents)
    cents > 0 -> "+" + maskedAmount()
    cents < 0 -> "−" + maskedAmount()
    else -> maskedAmount()
}

/** A number of shares, or the mask when [hidden]: a quantity times a public price is the value. */
fun quantityText(value: Double, hidden: Boolean): String = if (hidden) MASK else formatQuantity(value)

/** [amountText] for the screen it is called on. Every screen writes an amount with this, never with [Money.format]. */
@Composable @ReadOnlyComposable
fun money(cents: Long, compact: Boolean = false): String = amountText(cents, LocalAmountsHidden.current, compact)

/** [signedAmountText] for the screen it is called on. */
@Composable @ReadOnlyComposable
fun signedMoney(cents: Long): String = signedAmountText(cents, LocalAmountsHidden.current)

/** [quantityText] for the screen it is called on. */
@Composable @ReadOnlyComposable
fun quantity(value: Double): String = quantityText(value, LocalAmountsHidden.current)

/** An amount on its own, which a screen reader reads as "Amount hidden" when it is. */
@Composable
fun MoneyText(
    cents: Long, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null, signed: Boolean = false, compact: Boolean = false,
) {
    val text = if (signed) signedMoney(cents) else money(cents, compact)
    Text(text, modifier.amountsSpoken(text), color = color, style = style, fontWeight = fontWeight)
}

/**
 * For a Text that shows [text]: when [text] holds a hidden amount, a screen reader hears "hidden" in place of the
 * bullets. The words replace the node's text, not add a description to it, so they merge into a row like any other text.
 */
fun Modifier.amountsSpoken(text: String): Modifier =
    if (MASK !in text) this else clearAndSetSemantics { this.text = AnnotatedString(spokenAmounts(text)) }

/** [text] as it is read aloud: "Amount hidden" for a hidden amount alone, else each one as "hidden amount". */
internal fun spokenAmounts(text: String): String {
    val masked = maskedAmount()
    if (text.trimStart('+', '−') == masked) return "Amount hidden"
    return text.replace(masked, "hidden amount").replace(MASK, "hidden")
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
