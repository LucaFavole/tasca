package app.tasca.ui

/**
 * The delegates of the iPhone's pickers on screen. A picker holds its delegate only weakly, so each delegate is kept
 * here from the moment its picker shows until it answers, whatever other pickers show meanwhile: an Import tapped
 * while an export is being prepared opens a picker of its own, and neither takes the other's place.
 */
internal class OpenPickers<D : Any> {
    private val open = mutableListOf<D>()

    /** How many pickers are on screen. */
    val count: Int get() = open.size

    /**
     * Keeps [delegate] while its picker is on screen. [present] shows the picker and says whether iOS did; when it
     * didn't, nothing is kept, and this returns false.
     */
    fun show(delegate: D, present: () -> Boolean): Boolean {
        open += delegate
        if (present()) return true
        answered(delegate)
        return false
    }

    /** The picker of [delegate] has answered, with what was picked or nothing: its delegate is no longer needed. */
    fun answered(delegate: D) {
        open.removeAll { it === delegate }
    }

    /** Whether [delegate]'s picker is still on screen. */
    fun isOpen(delegate: D): Boolean = open.any { it === delegate }
}
