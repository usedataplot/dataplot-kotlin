package io.github.usedataplot

import java.util.Locale
import java.util.UUID

/** What one event and one request may hold. The ingestion service has the same numbers. */
internal object Limits {
    const val EVENT_BYTES = 32 * 1024
    const val BODY_BYTES = 1024 * 1024
    const val BATCH_EVENTS = 500
    const val NAME_LENGTH = 200
    const val DESCRIPTION_LENGTH = 500

    /** Room for `sent_at` and the comma between events. */
    const val EVENT_OVERHEAD_BYTES = 64
}

/** What a method was called with, as things were at that moment. */
internal class Draft(
    val name: String,
    val properties: Map<String, Any?>?,
    /** What `DataPlotOptions.context` was then. */
    val shared: Map<String, Any?>,
    /** About the event itself, so no policy has to allow it. */
    val context: Map<String, Any?>,
    val time: Long,
)

/** An event as it waits to be sent. `sent_at` is added on each attempt. */
internal class QueuedEvent private constructor(val id: String, val name: String, val json: String) {
    val bytes = json.toByteArray().size

    companion object {
        /** What a request holds besides its events. */
        const val BODY_OVERHEAD_BYTES = 32

        fun of(
            draft: Draft,
            identity: Identity,
            rules: Rules,
            context: Map<String, Any?>,
        ): QueuedEvent {
            val id = newId()
            val fields = buildMap {
                put("event_id", id)
                put("event", draft.name)
                put("anonymous_id", identity.anonymousId)
                identity.userId?.let { put("user_id", it) }
                put("timestamp", timestamp(draft.time))
                draft.properties?.let { put("properties", rules.filterProperties(it)) }
                put("context", context)
            }
            return QueuedEvent(id, draft.name, Json.write(fields))
        }

        /** One that was kept. Null if it was cut off, as when the app was stopped while writing. */
        fun read(line: String): QueuedEvent? {
            val fields = Json.read(line) as? Map<*, *>
            val id = fields?.get("event_id") as? String ?: return null
            val name = fields["event"] as? String ?: return null
            return QueuedEvent(id, name, line)
        }

        fun body(events: List<QueuedEvent>, sentAt: Long): String {
            val stamp = ",\"sent_at\":\"${timestamp(sentAt)}\"}"
            // Each is a JSON object already: the stamp takes the place of its closing brace.
            return events.joinToString(",", prefix = "{\"events\":[", postfix = "]}") {
                it.json.dropLast(1) + stamp
            }
        }
    }
}

/** Who events are about. */
internal data class Identity(
    val anonymousId: String = newId(),
    val userId: String? = null,
    val groupId: String? = null,
) {
    fun write(store: Store) {
        val fields =
            mapOf("anonymous_id" to anonymousId, "user_id" to userId, "group_id" to groupId)
        store.write(Store.Key.IDENTITY, Json.write(fields))
    }

    companion object {
        fun read(store: Store): Identity? {
            val fields = store.readObject(Store.Key.IDENTITY)
            val anonymousId = fields?.get("anonymous_id") as? String ?: return null
            return Identity(
                anonymousId,
                fields["user_id"] as? String,
                fields["group_id"] as? String,
            )
        }
    }
}

internal fun newId(): String = UUID.randomUUID().toString()

private val NOT_IN_IDS = Regex("[^\\p{L}\\p{N}]+")

/** `Checkout completed!` → `checkout_completed`. Letters of any language stay. */
internal fun eventId(name: String): String =
    name.lowercase(Locale.ROOT).replace(NOT_IN_IDS, "_").trim('_')

/** Trimmed and cut to length, or null if there is nothing in it. */
internal fun words(text: String?, length: Int): String? =
    text?.trim()?.take(length)?.takeIf { it.isNotEmpty() }

internal fun isValidName(name: String): Boolean =
    name.isNotBlank() && name.length <= Limits.NAME_LENGTH
