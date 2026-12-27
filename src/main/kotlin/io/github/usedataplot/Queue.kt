package io.github.usedataplot

/** The events that wait to be sent, oldest first, and the file that keeps them. */
internal class Queue {
    private val events = ArrayDeque<QueuedEvent>()
    /** Null until it may be used. */
    private var store: Store? = null
    /** Lines in the file. More than there are events once some were dropped. */
    private var lines = 0

    val size
        get() = events.size

    /** From now on unsent events survive a restart. Takes over those of the last run. */
    fun open(store: Store, limit: Int) {
        this.store = store
        val kept = store.read(Store.Key.QUEUE).orEmpty().lines().filter { it.isNotEmpty() }
        lines = kept.size
        events.addAll(0, kept.mapNotNull(QueuedEvent::read))
        dropOldest(limit)
        if (lines != events.size) save()
    }

    /** Returns how many old ones had to go to make room. */
    fun add(event: QueuedEvent, limit: Int): Int {
        events += event
        val dropped = dropOldest(limit)
        store?.append(Store.Key.QUEUE, event.json + "\n")
        lines += 1
        // While offline for long, dropping one must not mean writing all the others again.
        if (lines > 2 * limit) save()
        return dropped
    }

    fun remove(sent: List<QueuedEvent>) {
        val ids = sent.mapTo(HashSet()) { it.id }
        events.removeAll { it.id in ids }
        save()
    }

    /** Forgets everything, here and in the file. */
    fun clear() {
        events.clear()
        save()
        store = null
    }

    /** The oldest events that fit in one request, and at most [limit]. */
    fun nextBatch(limit: Int): List<QueuedEvent> {
        var bytes = QueuedEvent.BODY_OVERHEAD_BYTES
        val batch =
            events.take(limit).takeWhile {
                bytes += it.bytes + Limits.EVENT_OVERHEAD_BYTES
                bytes <= Limits.BODY_BYTES
            }
        return batch
    }

    private fun dropOldest(limit: Int): Int {
        val overflow = maxOf(0, events.size - limit)
        repeat(overflow) { events.removeFirst() }
        return overflow
    }

    private fun save() {
        lines = events.size
        if (events.isEmpty()) store?.remove(Store.Key.QUEUE)
        else store?.write(Store.Key.QUEUE, events.joinToString("") { it.json + "\n" })
    }
}
