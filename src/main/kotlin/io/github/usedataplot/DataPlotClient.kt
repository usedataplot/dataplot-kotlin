package io.github.usedataplot

import android.content.Context

/**
 * A client of your own, for when one per app is not enough. Most apps only need [DataPlot].
 *
 * Every method returns at once, from any thread, and none throws: analytics must never break or
 * slow down the app that uses it.
 */
public class DataPlotClient
internal constructor(options: DataPlotOptions, store: Store, private val outside: Surroundings) {
    private val choice = Choice()
    private val lock = Any()
    private var options = options.copy()
    private val core = Core(options.copy(), store, choice, outside)

    init {
        outside.run(core::start)
    }

    @JvmOverloads
    public constructor(
        context: Context,
        apiKey: String,
        host: String,
        configure: DataPlotOptions.() -> Unit = {},
    ) : this(context.applicationContext, DataPlotOptions(apiKey, host).apply(configure))

    private constructor(
        context: Context,
        options: DataPlotOptions,
    ) : this(
        options,
        when (val storage = options.storage) {
            is Storage.Device -> FileStore.of(context, storage.name)
            Storage.Memory -> MemoryStore()
        },
        AndroidSurroundings(context),
    ) {
        watchApp(context, onLeave = { flush() }, onReturn = { outside.run(core::refreshFacts) })
    }

    /**
     * Record that something happened.
     *
     * ```kotlin
     * track("checkout_completed", mapOf("total" to 49))
     * ```
     *
     * Values can be text, numbers, booleans, dates, enums, UUIDs and URLs, and lists and maps of
     * them. They are copied now.
     */
    public fun track(event: String, properties: Map<String, Any?>?) {
        track(event, properties, context = emptyMap())
    }

    /** Record that something happened. */
    public fun track(event: String) {
        track(event, properties = null)
    }

    /**
     * Record an event with a name and a description for your team.
     *
     * The ID is what stays the same when you rename it. Without one it is made from the name:
     * `Checkout completed` becomes `checkout_completed`.
     */
    public fun track(
        name: String,
        id: String? = null,
        description: String? = null,
        properties: Map<String, Any?>? = null,
    ) {
        // In the context, as they describe the event and are not among what happened.
        val context = buildMap {
            words(name, Limits.NAME_LENGTH)?.let { put("event_name", it) }
            words(description, Limits.DESCRIPTION_LENGTH)?.let { put("event_description", it) }
        }
        track(id ?: eventId(name), properties, context)
    }

    /** Record that somebody opened a screen. */
    @JvmOverloads
    public fun screen(name: String, properties: Map<String, Any?>? = null) {
        track(
            name = "Screen viewed",
            id = "screen_viewed",
            properties = properties.orEmpty() + ("screen" to name),
        )
    }

    /** Say who the person is, when they sign in. Their earlier anonymous events become theirs. */
    @JvmOverloads
    public fun identify(userId: String, traits: Map<String, Any?>? = null) {
        if (!isValidName(userId)) return log("ignored identify with an invalid user ID")
        submit("\$identify", traits) { Call.Identify(userId, it) }
    }

    /** Put the person in a group, such as a company. Later events carry it. */
    @JvmOverloads
    public fun group(groupId: String, traits: Map<String, Any?>? = null) {
        if (groupId.isEmpty()) return log("ignored group without a group ID")
        submit("\$group", traits.orEmpty() + ("group_id" to groupId)) { Call.Group(groupId, it) }
    }

    /** Forget the person and start over. Call it when they sign out. */
    public fun reset() {
        outside.run { core.submit(Call.Reset) }
    }

    /** The person said yes: collect from now on, and send what waited for it. Remembered. */
    public fun grantConsent() {
        setConsent(true)
    }

    /** The person said no, or changed their mind: stop, and forget who they are. Remembered. */
    public fun denyConsent() {
        setConsent(false)
    }

    /** Whether the person has to be asked, and what they answered. */
    public val consent: ConsentStatus
        get() = choice.status

    /** Stop collecting on this device, and drop anything not yet sent. Remembered. */
    public fun optOut() {
        setOptedOut(true)
    }

    /** Collect again after [optOut]. */
    public fun optIn() {
        setOptedOut(false)
    }

    public val hasOptedOut: Boolean
        get() = choice.hasOptedOut

    /** Send every waiting event now. The SDK does this by itself. */
    @JvmOverloads
    public fun flush(onDone: () -> Unit = {}) {
        outside.run { core.flush(onDone) }
    }

    /** Send what is left and stop. */
    @JvmOverloads
    public fun shutdown(onDone: () -> Unit = {}) {
        outside.run { core.shutdown(onDone) }
    }

    /** Change options after the start. The policy and the storage stay as they were. */
    public fun configure(change: DataPlotOptions.() -> Unit) {
        // Inside the lock, so two changes at once are passed on in the order they were made.
        synchronized(lock) {
            options.change()
            val next = options.copy()
            outside.run { core.configure(next) }
        }
    }

    /** Log what the SDK does. */
    @JvmOverloads
    public fun debug(isOn: Boolean = true) {
        configure { debug = isOn }
    }

    private fun setConsent(isGranted: Boolean) {
        choice.answer(isGranted)
        outside.run { core.setConsent(isGranted) }
    }

    private fun setOptedOut(isOut: Boolean) {
        choice.optOut(isOut)
        outside.run { core.setOptedOut(isOut) }
    }

    private fun track(id: String, properties: Map<String, Any?>?, context: Map<String, Any?>) {
        if (!isValidName(id)) return log("dropped an event with an invalid name: $id")
        submit(id, properties, context) { Call.Track(it) }
    }

    /** Takes down what was asked for as things are now, and passes it on. */
    private fun submit(
        name: String,
        properties: Map<String, Any?>?,
        context: Map<String, Any?> = emptyMap(),
        call: (Draft) -> Call,
    ) {
        val copy =
            try {
                properties?.let {
                    Json.copy(it) { key ->
                        log("left out $key of $name: it cannot be sent as JSON")
                    }
                }
            } catch (error: RuntimeException) {
                // Such as a map that another thread is changing right now.
                return log("dropped $name: its properties cannot be read: $error")
            }
        val shared = synchronized(lock) { options.context }
        val draft = Draft(name, copy, shared, context, outside.now())
        outside.run { core.submit(call(draft)) }
    }

    private fun log(message: String) {
        if (synchronized(lock) { options.debug }) outside.log(isWarning = false, message)
    }
}
