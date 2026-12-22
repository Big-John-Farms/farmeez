package app.farmeez.model

/**
 * Capabilities present for this install: the intersection of locally built-in
 * extensions and, when paired, the Hub's advertised capabilities.
 * Plain strings only — core never names anything beyond what it implements itself.
 */
class Capabilities(val all: Set<String> = emptySet()) {

    operator fun contains(capability: String): Boolean = capability in all

    fun has(capability: String): Boolean = capability in all

    fun intersect(other: Set<String>): Capabilities = Capabilities(all.intersect(other))

    override fun equals(other: Any?): Boolean =
        other is Capabilities && all == other.all

    override fun hashCode(): Int = all.hashCode()

    override fun toString(): String = "Capabilities$all"

    companion object {
        val NONE: Capabilities = Capabilities(emptySet())

        /** Capabilities the core app itself provides (not extensions). */
        val CORE: Capabilities = Capabilities(setOf(CoreCapabilities.SYNC, CoreCapabilities.SENSORS))

        fun of(vararg capabilities: String): Capabilities = Capabilities(capabilities.toSet())
    }
}

/** Capability names implemented by core itself. Extensions add their own strings. */
object CoreCapabilities {
    const val SYNC: String = "sync"
    const val SENSORS: String = "sensors"
}
