package app.tasca

import app.tasca.ui.OpenPickers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The iPhone's pickers keep their delegates while on screen, one each, and one that iOS refuses to show keeps none. */
class OpenPickersTest {
    private class Delegate(val name: String)

    @Test fun aSecondPickerKeepsTheFirstOnesDelegate() {
        val pickers = OpenPickers<Delegate>()
        val export = Delegate("export")
        val import = Delegate("import")
        assertTrue(pickers.show(export) { true })
        assertTrue(pickers.show(import) { true }, "an Import tapped while the export picker is up")
        assertTrue(pickers.isOpen(export) && pickers.isOpen(import), "each picker keeps its own delegate")

        pickers.answered(import)
        assertTrue(pickers.isOpen(export), "the export picker still waits for its answer")
        assertFalse(pickers.isOpen(import))
        pickers.answered(export)
        assertEquals(0, pickers.count)
    }

    @Test fun aPickerThatDidntShowKeepsNothing() {
        val pickers = OpenPickers<Delegate>()
        val shown = Delegate("shown")
        val refused = Delegate("refused")
        pickers.show(shown) { true }
        assertFalse(pickers.show(refused) { false }, "iOS refused to show it")
        assertFalse(pickers.isOpen(refused))
        assertTrue(pickers.isOpen(shown), "the picker already on screen is untouched")
        assertEquals(1, pickers.count)
    }

    @Test fun twoDelegatesThatLookAlikeAreStillTwo() {
        val pickers = OpenPickers<String>()
        val first = charArrayOf('a').concatToString()
        val second = charArrayOf('a').concatToString()
        pickers.show(first) { true }
        pickers.show(second) { true }
        pickers.answered(first)
        assertTrue(pickers.isOpen(second), "answering one picker doesn't drop another whose delegate is equal to it")
        assertEquals(1, pickers.count)
    }
}
