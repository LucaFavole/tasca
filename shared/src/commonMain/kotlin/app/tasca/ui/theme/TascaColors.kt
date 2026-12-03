package app.tasca.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import app.tasca.data.Palette

internal object TascaColors {
    // light
    val paper = Color(0xFFF6F3EC)
    val card = Color.White
    val ink = Color(0xFF1B1A17)            // on paper 15.7
    val inkSoft = Color(0xFF645E53)        // on paper 5.8, on card 6.4
    val line = Color(0xFF8A8377)           // borders: 3.4 on paper
    val brassDeep = Color(0xFF9C5A00)      // text and fill: 4.9 on paper, white on it 5.4
    val brassBox = Color(0xFFF3E3C6)
    val brassBoxText = Color(0xFF5A3300)   // 8.7 on the box

    // dark
    val denim = Color(0xFF11151C)
    val denimCard = Color(0xFF1C222D)
    val chalk = Color(0xFFECE9E1)          // on denim 15.1
    val chalkSoft = Color(0xFFA8A59B)      // on denim 7.4, on card 6.5
    val denimLine = Color(0xFF7F8794)      // borders: 4.4 on card
    val brass = Color(0xFFE3AE4B)          // on denim 9.1, ink on it 9.2
    val brassNight = Color(0xFF3A2C12)
    val brassNightText = Color(0xFFF7DFA8)

    // income, overspending (the only red), transfers
    fun income(dark: Boolean) = if (dark) Color(0xFF4FD08F) else Color(0xFF0B7A4F)
    fun over(dark: Boolean) = if (dark) Color(0xFFFF8077) else Color(0xFFB3261E)
    fun transfer(dark: Boolean) = if (dark) Color(0xFF86AEE0) else Color(0xFF2F5D8F)

    // category colours, light and dark; the first eight stay 16+ apart (CIELAB) under protan, deutan and tritan simulation
    val categories: List<Pair<Color, Color>> = listOf(
        0xFF1157A4 to 0xFF65A7FA, 0xFF6D2C13 to 0xFFC0765D, 0xFF65955A to 0xFFAEE2A3, 0xFF592E63 to 0xFFA778B2,
        0xFF38279D to 0xFF7A7AF5, 0xFF816D1C to 0xFFD2BD70, 0xFF1C989E to 0xFF79E5EB, 0xFF4F5963 to 0xFF9BA6B1,
        0xFF69037B to 0xFFBB61CF, 0xFF0C6944 to 0xFF68B88F, 0xFF805D9A to 0xFFD2ACEE, 0xFF198166 to 0xFF76D3B4,
        0xFF7C9217 to 0xFFC5DE70, 0xFF37652D to 0xFF83B478, 0xFF793887 to 0xFFCB86DB, 0xFF68284A to 0xFFBA7295,
    ).map { Color(it.first) to Color(it.second) }
}

val LocalDarkTheme = staticCompositionLocalOf { false }

// stored colours from the old palette map to Tasca's; custom ones stay as they are
@Composable
fun categoryColor(stored: Int): Color {
    val i = Palette.colors.indexOf(stored)
    if (i < 0) return Color(stored)
    return TascaColors.categories[i].let { if (LocalDarkTheme.current) it.second else it.first }
}
