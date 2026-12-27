package io.github.usedataplot

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What the person has chosen. The app reads and changes it, and does not wait for the core. */
internal class Choice {
    private val isLoaded = CountDownLatch(1)
    private var consent: Boolean? = null
    private var isOptedOut: Boolean? = null
    /** Whether the policy asks for consent. Null until the policy is known. */
    private var mustAsk: Boolean? = null

    val status: ConsentStatus
        get() = whenLoaded {
            when (consent) {
                true -> ConsentStatus.GRANTED
                false -> ConsentStatus.DENIED
                null ->
                    when (mustAsk) {
                        true -> ConsentStatus.NEEDED
                        false -> ConsentStatus.NOT_NEEDED
                        null -> ConsentStatus.UNKNOWN
                    }
            }
        }

    val hasOptedOut: Boolean
        get() = whenLoaded { isOptedOut == true }

    /** What was chosen in an earlier run. A choice made since then wins. */
    fun load(consent: Boolean?, isOptedOut: Boolean?) {
        synchronized(this) {
            if (this.consent == null) this.consent = consent
            if (this.isOptedOut == null) this.isOptedOut = isOptedOut
        }
        isLoaded.countDown()
    }

    @Synchronized
    fun answer(isGranted: Boolean) {
        consent = isGranted
    }

    @Synchronized
    fun optOut(isOut: Boolean) {
        isOptedOut = isOut
    }

    @Synchronized
    fun settle(mustAsk: Boolean) {
        this.mustAsk = mustAsk
    }

    /** Loading reads two tiny files, so this only waits if it is asked right after the start. */
    private inline fun <T> whenLoaded(read: () -> T): T {
        try {
            isLoaded.await(1, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return synchronized(this) { read() }
    }
}
