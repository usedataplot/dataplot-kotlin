package io.github.usedataplot

/** Asks DataPlot what the project allows, and again later if there is no answer. */
internal class PolicyRequest(
    private val sender: Sender,
    private val outside: Surroundings,
    private val onAnswer: (Rules) -> Unit,
) {
    /** Who waits for the request that is on its way. */
    private var waiters = mutableListOf<() -> Unit>()
    private var isAsking = false
    private var timer: Timer? = null
    private var failures = 0
    private var isStopped = false

    /** [onDone] is called when there was an answer or a failure. */
    fun ask(onDone: () -> Unit = {}) {
        if (!sender.mayAsk) return onDone()
        waiters += onDone
        if (isAsking) return
        isAsking = true
        sender.request("/v1/config") { response ->
            isAsking = false
            read(response)
            val done = waiters
            waiters = mutableListOf()
            done.forEach { it() }
        }
    }

    /** No more asking by itself. */
    fun stop() {
        isStopped = true
        timer?.cancel()
    }

    private fun read(response: Response?) {
        when (response?.status) {
            in 200..299 -> {
                val config = Json.read(response?.body.orEmpty()) as? Map<*, *>
                if (config == null) retryLater("the answer was not JSON")
                else onAnswer(Rules().with(DataPolicy.read(config["policy"])))
            }
            401 -> sender.refuse()
            // An ingestion service from before policies has no such page. Then the default applies.
            404 -> onAnswer(Rules())
            else -> retryLater(response?.let { "status ${it.status}" } ?: "no connection")
        }
    }

    private fun retryLater(reason: String) {
        failures += 1
        val delay = Retry.backoff(failures, outside.random())
        sender.log("could not get the data policy, will retry in $delay: $reason")
        timer?.cancel()
        if (!isStopped) timer = outside.runLater(delay) { ask() }
    }
}
