package io.github.usedataplot

/** Something the app asked for, as things were at that moment. */
internal sealed interface Call {
    class Track(val draft: Draft) : Call

    class Identify(val userId: String, val draft: Draft) : Call

    class Group(val groupId: String, val draft: Draft) : Call

    object Reset : Call
}

/**
 * Everything that happens, in the order it was asked for. Only [Surroundings.run] may call it: one
 * thing at a time, and never on the main thread.
 *
 * It asks for the policy first. Until it is known, and until the person has agreed if they have to,
 * calls only wait in memory: nothing is read from the device, stored or sent.
 */
internal class Core(
    private var options: DataPlotOptions,
    private val store: Store,
    private val choice: Choice,
    private val outside: Surroundings,
) {
    private val sender = Sender(options, outside)
    private val policy = PolicyRequest(sender, outside, ::settle)

    // What `choice` was when the call being handled was made: it may have changed since.
    private var consent: Boolean? = null
    private var hasOptedOut = false

    private var waiting = ArrayDeque<Call>()
    /** What applies here. Null until known. */
    private var rules: Rules? = null
    private var lastAsked: (() -> Unit)? = null
    private var hasWarned = false
    /** Set while collecting. */
    private var identity: Identity? = null
    private var facts: Map<String, Any?> = emptyMap()
    private var isClosed = false

    fun start() {
        consent = store.readFlag(Store.Key.CONSENT)
        hasOptedOut = store.readFlag(Store.Key.OPT_OUT) == true
        choice.load(consent, hasOptedOut)
        if (!options.isReady) {
            outside.log(
                isWarning = true,
                "initialize needs an apiKey and a host: nothing will be sent",
            )
        }
        if (options.remotePolicy) policy.ask() else settle(Rules())
    }

    fun submit(call: Call) {
        if (hasRefused) return
        if (isClosed) return sender.log("dropped a call: the client was shut down")
        val rules = rules
        if (rules != null && identity != null) return perform(call, rules)
        waiting += call
        if (waiting.size > options.maxQueueSize) waiting.removeFirst()
    }

    fun setConsent(isGranted: Boolean) {
        consent = isGranted
        if (!isGranted) forget()
        store.writeFlag(Store.Key.CONSENT, isGranted)
        advance()
    }

    fun setOptedOut(isOut: Boolean) {
        hasOptedOut = isOut
        if (isOut) {
            forget()
            store.writeFlag(Store.Key.OPT_OUT, true)
        } else {
            store.remove(Store.Key.OPT_OUT)
            advance()
        }
    }

    fun configure(next: DataPlotOptions) {
        options = next
        sender.configure(next)
        if (rules == null) policy.ask() else advance()
    }

    /** The language, the time zone or the window may have changed while the app was away. */
    fun refreshFacts() {
        if (identity != null) facts = outside.facts()
    }

    /** Sends every waiting event now. */
    fun flush(onDone: () -> Unit) {
        if (rules == null) policy.ask { sender.flush(onDone) } else sender.flush(onDone)
    }

    fun shutdown(onDone: () -> Unit) {
        isClosed = true
        policy.stop()
        flush {
            sender.close()
            onDone()
        }
    }

    // Starting

    private val hasRefused
        get() = hasOptedOut || consent == false

    /** The project's policy is known. The stricter of it and the code's own applies. */
    private fun settle(chosen: Rules) {
        val rules = chosen.narrowedBy(options.policy)
        this.rules = rules
        choice.settle(mustAsk = rules.consent)
        sender.log("data policy: $rules")
        advance()
    }

    /** Starts collecting, if everything that has to be settled first is. */
    private fun advance() {
        val rules = rules ?: return
        if (identity != null) return
        if (hasRefused) return waiting.clear()
        if (rules.consent && consent != true) return sayConsentNeeded()
        facts = outside.facts()
        remember(Identity.read(store) ?: Identity())
        sender.open(store)
        val calls = waiting
        waiting = ArrayDeque()
        for (call in calls) perform(call, rules)
    }

    /** Asks once for each callback, as a screen may set its own when it opens. */
    private fun sayConsentNeeded() {
        val ask = options.onConsentNeeded
        if (ask != null) {
            if (ask !== lastAsked) outside.runOnMain(ask)
            lastAsked = ask
        } else if (!hasWarned) {
            hasWarned = true
            outside.log(
                isWarning = true,
                "nothing is collected until this person agrees: call grantConsent() or denyConsent()",
            )
        }
    }

    // Collecting

    private fun perform(call: Call, rules: Rules) {
        val identity = identity ?: return
        when (call) {
            is Call.Track -> collect(call.draft, rules)
            is Call.Identify -> {
                // An anonymous ID belongs to one person: a different user on this device starts
                // over.
                val isSomebodyElse = identity.userId != null && identity.userId != call.userId
                val known = if (isSomebodyElse) Identity() else identity
                remember(known.copy(userId = call.userId))
                collect(call.draft, rules)
            }
            is Call.Group -> {
                remember(identity.copy(groupId = call.groupId))
                collect(call.draft, rules)
            }
            Call.Reset -> {
                remember(Identity())
                store.remove(Store.Key.SESSION)
            }
        }
    }

    private fun collect(draft: Draft, rules: Rules) {
        val identity = identity ?: return
        val known = facts + draft.shared
        val session =
            if (rules.session) continueSession(store, draft.time, known, rules) else emptyMap()
        val context = buildMap {
            putAll(rules.filterContext(known + session))
            put("library", LIBRARY)
            put("library_version", DataPlot.VERSION)
            put("platform", "android")
            identity.groupId?.let { put("group_id", it) }
            putAll(draft.context)
        }
        val event = QueuedEvent.of(draft, identity, rules, context)
        if (event.bytes + Limits.EVENT_OVERHEAD_BYTES > Limits.EVENT_BYTES) {
            return sender.log(
                "dropped ${draft.name}: it is larger than ${Limits.EVENT_BYTES} bytes",
            )
        }
        sender.add(event)
    }

    private fun remember(next: Identity) {
        identity = next
        next.write(store)
    }

    /** Leaves nothing on the device but the choice itself. */
    private fun forget() {
        waiting.clear()
        identity = null
        facts = emptyMap()
        sender.clear()
        // Also when nothing was opened in this run.
        for (key in listOf(Store.Key.QUEUE, Store.Key.IDENTITY, Store.Key.SESSION)) store.remove(
            key,
        )
    }

    private companion object {
        const val LIBRARY = "dataplot-kotlin"
    }
}
