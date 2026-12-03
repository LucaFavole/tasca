package app.tasca.domain

/**
 * One [V] per thread and key, made on first use. Java's number and date formatters cost several times more to build
 * than to use, and a list formats on every row it shows. A NumberFormat can't be shared between threads, and the
 * widgets format on background threads while the screens format on the main one.
 */
internal class PerThread<K, V>(private val make: (K) -> V) {
    private val made = ThreadLocal.withInitial { HashMap<K, V>() }

    operator fun get(key: K): V = made.get().getOrPut(key) { make(key) }
}
