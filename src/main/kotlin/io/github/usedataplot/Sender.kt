package io.github.usedataplot

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Holds events and gets them to the ingestion service: batches, retries and pauses. */
internal class Sender(private var options: DataPlotOptions, private val outside: Surroundings) {
    private val queue = Queue()
    /** A batch is on its way. There is only ever one, so none is sent twice at once. */
    private var isSending = false
    /** Called once there is nothing more to send for now. */
    private var waiters = mutableListOf<() -> Unit>()
    /** How many events to send at once. Fewer after a `413`. */
    private var batchLimit = Limits.BATCH_EVENTS
    private var flushTimer: Timer? = null
    private var retryTimer: Timer? = null
    /** Failed attempts in a row. */
    private var failures = 0
    /** The key is wrong, so nothing is sent until there is another. */
    private var isRefused = false
    private var pausedUntil = 0L
    private var isClosed = false

    /** Whether there is a key and a host, and the key was not refused. */
    val mayAsk
        get() = options.isReady && !isRefused

    fun configure(next: DataPlotOptions) {
        if (next.apiKey != options.apiKey) isRefused = false
        options = next
    }

    fun log(message: String) {
        if (options.debug) outside.log(isWarning = false, message)
    }

    /** The key was refused. Nothing is sent until there is another. */
    fun refuse() {
        isRefused = true
        outside.log(isWarning = true, "the API key was refused (401): stopped sending")
    }

    // The queue

    /** From now on unsent events survive a restart. Takes over those of the last run. */
    fun open(store: Store) {
        queue.open(store, options.maxQueueSize)
        if (queue.size > 0) scheduleFlush()
    }

    fun add(event: QueuedEvent) {
        val dropped = queue.add(event, options.maxQueueSize)
        if (dropped > 0) log("dropped the $dropped oldest unsent events: the queue is full")
        log("queued ${event.name}")
        if (queue.size >= options.flushAt && retryTimer == null) flush() else scheduleFlush()
    }

    /** Forgets everything not yet sent, here and in storage. */
    fun clear() {
        queue.clear()
        cancelTimers()
    }

    // Sending

    /** Sends every waiting event now. [onDone] is called when that is over, sent or not. */
    fun flush(onDone: () -> Unit = {}) {
        waiters += onDone
        if (!isSending) sendNext()
    }

    /** Starts nothing by itself any more. */
    fun close() {
        isClosed = true
        cancelTimers()
    }

    /** `GET`, or `POST` with a body. */
    fun request(path: String, body: String? = null, onResponse: (Response?) -> Unit) {
        outside.send(
            Request(options.host + path, options.apiKey, options.timeout, body),
            onResponse,
        )
    }

    private fun sendNext() {
        cancelTimers()
        if (queue.size == 0 || !mayAsk) return finish()
        // Flushing early does not end a pause: wake up when it does.
        if (pauseLeft() > Duration.ZERO) return finish(retryIn = pauseLeft())
        val batch = queue.nextBatch(batchLimit)
        isSending = true
        request("/v1/events", QueuedEvent.body(batch, sentAt = outside.now())) { response ->
            isSending = false
            receive(batch, response)
        }
    }

    /** Removes from the queue whatever must not be sent again, and decides what comes next. */
    private fun receive(batch: List<QueuedEvent>, response: Response?) {
        when (val status = response?.status) {
            null -> {
                log("could not reach ${options.host}, will retry")
                retry()
            }
            in 200..299 -> {
                failures = 0
                queue.remove(batch)
                log("sent ${batch.size} events${rejections(response.body)}")
                sendNext()
            }
            401 -> {
                refuse()
                finish()
            }
            402 -> {
                queue.remove(batch)
                log("dropped ${batch.size} events: the allowance is used up (402), pausing")
                val pause = Retry.after(response, outside.now()) ?: Retry.PAUSE
                pausedUntil = outside.now() + pause.inWholeMilliseconds
                sendNext()
            }
            408,
            429,
            in 500..Int.MAX_VALUE -> {
                log("the server answered $status, will retry")
                retry(if (status == 429) Retry.after(response, outside.now()) else null)
            }
            else -> {
                if (status == 413 && batch.size > 1) {
                    log("batch too large (413): splitting ${batch.size} events in two")
                    batchLimit = (batch.size + 1) / 2
                } else {
                    // Sending the same request again cannot help.
                    queue.remove(batch)
                    log("dropped ${batch.size} events: the server answered $status")
                }
                sendNext()
            }
        }
    }

    private fun retry(delay: Duration? = null) {
        failures += 1
        finish(retryIn = delay ?: Retry.backoff(failures, outside.random()))
    }

    /** Over for now, whether everything was sent or not. */
    private fun finish(retryIn: Duration? = null) {
        if (queue.size == 0) batchLimit = Limits.BATCH_EVENTS
        else if (retryIn != null && !isClosed) {
            log("next attempt in $retryIn")
            retryTimer = outside.runLater(retryIn) { flush() }
        }
        val done = waiters
        waiters = mutableListOf()
        done.forEach { it() }
    }

    /** The server may accept a batch and still reject some of its events. */
    private fun rejections(body: String): String {
        if (!options.debug) return ""
        val rejected = (Json.read(body) as? Map<*, *>)?.get("rejected") as? List<*>
        if (rejected.isNullOrEmpty()) return ""
        return rejected.filterIsInstance<Map<*, *>>().joinToString("; ", prefix = ", rejected: ") {
            "${it["code"]}, ${it["message"]}"
        }
    }

    // Timers

    private fun pauseLeft() = (pausedUntil - outside.now()).milliseconds

    private fun scheduleFlush() {
        if (isSending || isClosed || flushTimer != null || retryTimer != null) return
        flushTimer = outside.runLater(options.flushInterval) { flush() }
    }

    private fun cancelTimers() {
        flushTimer?.cancel()
        retryTimer?.cancel()
        flushTimer = null
        retryTimer = null
    }
}
