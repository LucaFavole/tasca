package app.tasca

import app.tasca.ui.Known
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A list a screen shows an empty state for is known only from the database's first answer, and again only after a new
 * answer once it stopped listening, 5 s after the screen went; meanwhile it keeps its last value.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class KnownTest {
    @Test fun aListIsKnownFromAnAnswerUntilItStopsListeningAndKeepsItsLastValue() = runTest {
        val known = Known()
        val answers = MutableSharedFlow<List<Int>>()
        val list = known.track(answers).stateIn(backgroundScope, SharingStarted.WhileSubscribed(5_000), emptyList())
        assertFalse(known.state.value, "before a screen watches")

        val screen = backgroundScope.launch { list.collect {} }
        runCurrent()
        assertFalse(known.state.value, "watched, before the first answer: the empty list is only the starting value")
        answers.emit(emptyList())
        runCurrent()
        assertTrue(known.state.value, "after the first answer, though it is empty too")
        answers.emit(listOf(1))
        runCurrent()

        screen.cancel()
        advanceTimeBy(4_000)
        runCurrent()
        assertTrue(known.state.value, "4 s after the screen went, the list still listens")
        advanceTimeBy(1_001)
        runCurrent()
        assertFalse(known.state.value, "once it stopped listening")
        assertEquals(listOf(1), list.value, "the list keeps its last answer meanwhile")

        val back = backgroundScope.launch { list.collect {} }
        runCurrent()
        assertFalse(known.state.value, "watched again, before the next answer")
        answers.emit(listOf(1, 2))
        runCurrent()
        assertTrue(known.state.value)
        assertEquals(listOf(1, 2), list.value)
        back.cancel()
    }
}
