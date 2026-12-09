package app.tasca.ui

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.transform

/**
 * Whether a list that a screen reads from the database holds the database's latest answer. It doesn't before the first
 * answer, nor from when nobody has watched the list long enough for it to stop listening until it answers again; the
 * list keeps its last value meanwhile, so that charts and rows move on from it. A screen shows its empty state only for
 * a known empty list, so that the empty state never flashes before the data comes, nor for an empty list now outdated.
 */
class Known internal constructor() {
    private val answered = MutableStateFlow(false)

    val state: StateFlow<Boolean> = answered.asStateFlow()

    /**
     * [source], marking this known at each answer and not known once it stops. The mark comes after the answer has
     * reached the list, so that an old list is never taken as known.
     */
    internal fun <T> track(source: Flow<T>): Flow<T> = source
        .transform { emit(it); answered.value = true }
        .onCompletion { answered.value = false }
}
