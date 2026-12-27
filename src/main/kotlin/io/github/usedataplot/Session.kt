package io.github.usedataplot

import kotlin.time.Duration.Companion.minutes

/** A visit ends after this long without an event. */
private val SESSION_LENGTH = 30.minutes.inWholeMilliseconds

/**
 * The visit an event at [time] belongs to, as context: its ID, and the campaign that started it.
 */
internal fun continueSession(
    store: Store,
    time: Long,
    known: Map<String, Any?>,
    rules: Rules,
): Map<String, Any?> {
    val found = store.readObject(Store.Key.SESSION)
    val last = found?.get("last") as? Long
    val isOver = last == null || time - last > SESSION_LENGTH
    val id = found?.get("id").takeUnless { isOver } ?: newId()
    val current = known.filterKeys { rules.campaign && it.startsWith("utm_") }
    val campaign = current.ifEmpty { (found?.get("campaign") as? Map<*, *>).takeUnless { isOver } }
    store.write(
        Store.Key.SESSION,
        Json.write(mapOf("id" to id, "last" to maxOf(time, last ?: time), "campaign" to campaign)),
    )
    return buildMap {
        campaign?.forEach { (name, value) -> put(name.toString(), value) }
        put("session_id", id)
    }
}
