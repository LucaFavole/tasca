package app.tasca.ui

import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.ui.text.style.TextAlign
import app.tasca.domain.Money
import app.tasca.ui.components.rememberRoll
import app.tasca.ui.components.rolling

/** Whether the app opens with Hide amounts as it was left. When false, it opens with amounts hidden every time. */
internal const val REMEMBER_HIDDEN_AMOUNTS = true

/** Whether a screen opened to change something, such as the keypad or a holding, shows its amounts while they are hidden elsewhere. */
internal const val EDIT_SCREENS_SHOW_AMOUNTS = true

/** Whether the balance widget hides its amount with the app, unless it shows the default expense account. When false, it always shows it. */
internal const val WIDGETS_FOLLOW_HIDDEN_AMOUNTS = true

/** What stands for the digits of a hidden amount or quantity: always four asterisks, so the length never hints at the size. */
const val MASK = "****"

/**
 * Whether what you have and what you earn is hidden: the Net worth, the Total, the balances on Accounts, the month's
 * expenses and income, the investments, and in Stats the net worth chart and the Pillars page. The default expense
 * account's balance, single transactions, budgets, regular payments and the rest of Stats always show. [TascaUi]
 * provides it from Settings, and [ShowAmounts] turns it off for an edit screen.
 */
val LocalAmountsHidden = staticCompositionLocalOf { false }

/**
 * [cents] as [Money.format] writes it, or "**** €" when [hidden], with no minus sign: a hidden balance doesn't say
 * whether it is a debt. For what Compose doesn't draw; a screen uses [money].
 */
fun amountText(cents: Long, hidden: Boolean, compact: Boolean = false): String =
    if (hidden) "$MASK\u00A0${Money.symbol()}" else Money.format(cents, compact)

/**
 * [cents] as [Money.format] writes it, or "**** €" while amounts are hidden. A screen writes what you have or earn with
 * this and shows it with [AmountsText] or [MoneyText]; a single transaction, a budget or a regular payment uses
 * [Money.format], and always shows.
 */
@Composable @ReadOnlyComposable
fun money(cents: Long, compact: Boolean = false): String = amountText(cents, LocalAmountsHidden.current, compact)

/** [cents] as [Money.signed] writes it, or "+**** €" or "−**** €" when [hidden]: the sign stays, the size doesn't. */
fun signedAmountText(cents: Long, hidden: Boolean): String = when {
    !hidden -> Money.signed(cents)
    cents > 0 -> "+" + amountText(cents, hidden = true)
    cents < 0 -> "−" + amountText(cents, hidden = true)
    else -> amountText(cents, hidden = true)
}

/** [signedAmountText] for the screen it is called on. */
@Composable @ReadOnlyComposable
fun signedMoney(cents: Long): String = signedAmountText(cents, LocalAmountsHidden.current)

/** A number of shares, hidden with the amounts: a quantity times a public price is the value. */
@Composable @ReadOnlyComposable
fun quantity(value: Double): String = if (LocalAmountsHidden.current) MASK else formatQuantity(value)

/**
 * A Text whose [text] may hold figures from [money], [signedMoney] or [quantity]. While they are hidden, a screen
 * reader hears "Amount hidden" in place of the asterisks. The words replace the node's text, so they merge into a row
 * like any other text.
 *
 * With [rolls], the cents the text is worth, its digits roll to a new amount as [Roll] describes, in figures of one
 * width each, so that the ones that stay don't shift.
 */
@Composable
fun AmountsText(
    text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null, maxLines: Int = Int.MAX_VALUE, softWrap: Boolean = true,
    style: TextStyle = LocalTextStyle.current, autoSize: TextAutoSize? = null, rolls: Long? = null,
) {
    val spoken = if (MASK in text) modifier.clearAndSetSemantics { this.text = AnnotatedString(spokenAmounts(text)) } else modifier
    if (rolls == null) {
        Text(text, spoken, color = color, fontWeight = fontWeight, textAlign = textAlign, maxLines = maxLines, softWrap = softWrap, style = style, autoSize = autoSize)
    } else {
        val roll = rememberRoll(text, rolls)
        Text(
            text, spoken.rolling(roll), color = color, fontWeight = fontWeight, textAlign = textAlign, maxLines = maxLines, softWrap = softWrap,
            style = style.copy(fontFeatureSettings = TABULAR_FIGURES), autoSize = autoSize, onTextLayout = roll::laidOut,
        )
    }
}

/** The font feature that gives every digit the same width. */
private const val TABULAR_FIGURES = "tnum"

/** An amount on its own, read as "Amount hidden" while amounts are hidden. With [rolling], its digits roll to a new amount. */
@Composable
fun MoneyText(
    cents: Long, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null, signed: Boolean = false, compact: Boolean = false, rolling: Boolean = false,
) = AmountsText(if (signed) signedMoney(cents) else money(cents, compact), modifier, color, fontWeight, style = style, rolls = cents.takeIf { rolling })

/** [text] as it is read aloud: "Amount hidden" for a hidden amount alone, else each one as "hidden amount", and a hidden quantity as "hidden". */
internal fun spokenAmounts(text: String): String {
    val spoken = text.replace("$MASK\u00A0${Money.symbol()}", "hidden amount").replace(MASK, "hidden")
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
