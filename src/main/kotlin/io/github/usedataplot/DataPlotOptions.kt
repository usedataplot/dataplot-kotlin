package io.github.usedataplot

import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Options for [DataPlot.initialize]. */
public class DataPlotOptions internal constructor(apiKey: String, host: String) {
    /** A project's write key, `dp_…`. It is public: it can only send events. */
    public var apiKey: String = apiKey.trim()
        set(value) {
            field = value.trim()
        }

    /** The address events are sent to. The setup page in DataPlot shows yours. */
    public var host: String = cleanHost(host)
        set(value) {
            field = cleanHost(value)
        }

    /** What may be collected. It can only make the policy chosen in DataPlot stricter. */
    public var policy: DataPolicy = DataPolicy()

    /**
     * Whether to ask DataPlot for the project's policy when starting. When off, only [policy]
     * decides what is collected here. DataPlot still removes what the project does not allow.
     */
    public var remotePolicy: Boolean = true

    /**
     * Called on the main thread if this person has to be asked first. A screen can set it too, with
     * [DataPlot.configure]: it is called right away if they still have to be asked.
     */
    public var onConsentNeeded: (() -> Unit)? = null

    /** Where the anonymous ID, the person's choice and unsent events are kept. */
    public var storage: Storage = Storage.Device()

    /** Send as soon as this many events are waiting. At most 500. */
    public var flushAt: Int = 20
        set(value) {
            field = value.coerceIn(1, Limits.BATCH_EVENTS)
        }

    /** Send waiting events after this long. */
    public var flushInterval: Duration = 5.seconds
        set(value) {
            field = value.coerceIn(Duration.ZERO, 1.days)
        }

    /** Most events kept while they cannot be sent; the oldest go first. */
    public var maxQueueSize: Int = 1000
        set(value) {
            field = value.coerceIn(1, 100_000)
        }

    /** Give up on a request after this long and retry it. */
    public var timeout: Duration = 10.seconds
        set(value) {
            field = value.coerceIn(1.milliseconds, 1.days)
        }

    /** Log what the SDK does. */
    public var debug: Boolean = false

    /** Sent with every event, such as `mapOf("store" to "copenhagen")`. */
    public var context: Map<String, Any?> = emptyMap()
        set(value) {
            // Copied now, so later changes to the map are not sent.
            field = Json.copy(value)
        }

    internal val isReady: Boolean
        get() = apiKey.isNotEmpty() && host.matches(Regex("https?://[^/]+.*"))

    internal fun copy(): DataPlotOptions {
        val from = this
        return DataPlotOptions(apiKey, host).apply {
            policy = from.policy
            remotePolicy = from.remotePolicy
            onConsentNeeded = from.onConsentNeeded
            storage = from.storage
            flushAt = from.flushAt
            flushInterval = from.flushInterval
            maxQueueSize = from.maxQueueSize
            timeout = from.timeout
            debug = from.debug
            context = from.context
        }
    }
}

public sealed interface Storage {
    /** On the device. Give clients of different projects in one app a name each. */
    public class Device(public val name: String = "default") : Storage

    /** Nowhere: everybody is new each time the app starts. */
    public object Memory : Storage
}

/** Whether the person has to be asked, and what they answered. */
public enum class ConsentStatus {
    GRANTED,
    DENIED,

    /** Nothing is stored or sent until [DataPlot.grantConsent]. */
    NEEDED,

    /** The policy does not ask for it. */
    NOT_NEEDED,

    /** The policy is still on its way. */
    UNKNOWN,
}

private fun cleanHost(host: String) = host.trim().trimEnd('/')
