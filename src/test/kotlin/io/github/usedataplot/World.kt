package io.github.usedataplot

import java.io.File
import kotlin.time.Duration

/**
 * A stand-in for the ingestion API, the clock and the device. Nothing runs by itself: what the SDK
 * asks for happens before the call returns, and timers wait for [wake].
 */
internal class World(
    val store: Store = MemoryStore(),
    private val facts: Map<String, Any?> = emptyMap(),
    private val policy: (attempt: Int) -> Response? = { Response(200, "{}") },
    private val answer: (attempt: Int, events: Int) -> Response? = { _, _ -> Response(202, "{}") },
) : Surroundings {
    class Sent(val url: String, val key: String, val events: List<Map<*, *>>)

    class Waiting(val delay: Duration, val action: () -> Unit)

    val requests = mutableListOf<Sent>()
    var asked = 0
    val timers = mutableListOf<Waiting>()
    val log = mutableListOf<String>()
    val warnings = mutableListOf<String>()
    /** While true, answers wait in [held] as on a slow network. */
    var isSlow = false
    val held = mutableListOf<() -> Unit>()

    private var time = System.currentTimeMillis()
    private val actions = ArrayDeque<() -> Unit>()
    private var isRunning = false

    val events
        get() = requests.flatMap { it.events }

    val names
        get() = events.map { it["event"] }

    fun client(configure: DataPlotOptions.() -> Unit = {}): DataPlotClient {
        val options = DataPlotOptions("dp_test", "http://ingest.test").apply(configure)
        return DataPlotClient(options, store, outside = this)
    }

    /** Lets the time pass that the SDK waits for. */
    fun wake() {
        val due = timers.minBy { it.delay }
        timers -= due
        pass(due.delay)
        run(due.action)
    }

    fun pass(duration: Duration) {
        time += duration.inWholeMilliseconds
    }

    override fun facts() = facts

    override fun run(action: () -> Unit) {
        actions += action
        if (isRunning) return
        isRunning = true
        try {
            while (actions.isNotEmpty()) actions.removeFirst()()
        } finally {
            isRunning = false
        }
    }

    override fun runLater(delay: Duration, action: () -> Unit): Timer {
        val waiting = Waiting(delay, action)
        timers += waiting
        return Timer { timers -= waiting }
    }

    override fun runOnMain(action: () -> Unit) = action()

    override fun send(request: Request, onResponse: (Response?) -> Unit) {
        val response =
            if (request.url.endsWith("/v1/config")) {
                asked += 1
                policy(asked)
            } else {
                val body = Json.read(request.body.orEmpty()) as Map<*, *>
                val events = (body["events"] as List<*>).map { it as Map<*, *> }
                requests += Sent(request.url, request.apiKey, events)
                answer(requests.size, events.size)
            }
        val deliver = { run { onResponse(response) } }
        if (isSlow) held += deliver else deliver()
    }

    override fun now() = time

    override fun random() = 0.0

    override fun log(isWarning: Boolean, message: String) {
        if (isWarning) warnings += message else log += message
    }
}

internal fun Map<*, *>.child(name: String): Map<*, *> = this[name] as Map<*, *>

/** The rules and fixtures every SDK shares. */
internal fun protocolFile(path: String) = File("src/test/protocol", path).readText()

internal fun fixture(name: String) = Json.read(protocolFile("fixtures/$name.json")) as Map<*, *>
