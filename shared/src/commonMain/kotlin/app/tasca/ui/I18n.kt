package app.tasca.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/** The phone's first language as a two-letter code, such as "it" or "en". */
internal expect fun deviceLanguage(): String

private val italian = deviceLanguage() == "it"

/**
 * The text for the phone's language. The app's words are written in English in the code; on an Italian phone each one
 * that has an entry in [ITALIAN] is shown in Italian, and any other stays as written. Never use it on data the user typed.
 */
fun tr(text: String): String = if (italian) ITALIAN[text] ?: translatePattern(text) else text

/** [tr] for a word that names one thing, where Italian differs from the plural ("Income" is "Entrate" in a total, "Entrata" as a type). */
fun trOne(text: String): String = if (italian) ITALIAN_ONE[text] ?: tr(text) else text

private fun translatePattern(text: String): String {
    for ((pattern, build) in ITALIAN_PATTERNS) pattern.matchEntire(text)?.let { return build(it.groupValues) }
    return text
}

/** Material's Text, with [tr] applied: every screen imports this one, so all its words are translated in one place. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) = MaterialText(
    text = tr(text), modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight,
    fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign,
    lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
    onTextLayout = onTextLayout, style = style,
)
