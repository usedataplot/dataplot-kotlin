package io.github.usedataplot

import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.pow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** How long to wait before trying again. */
internal object Retry {
    /** The first retry comes after about a second. Each one after it waits twice as long. */
    private val FIRST_DELAY = 1.seconds
    private val LONGEST_DELAY = 1.minutes

    /** The longest `Retry-After` we honour, so a bad header cannot stop sending for good. */
    private val LONGEST_RETRY_AFTER = 10.minutes

    /** After a `402`, unless the server says. */
    val PAUSE = 5.minutes

    /**
     * After this many failures in a row. [random] is from 0 to 1, so many devices do not retry at
     * the same moment.
     */
    fun backoff(failures: Int, random: Double): Duration {
        val ceiling = minOf(LONGEST_DELAY, FIRST_DELAY * 2.0.pow(failures - 1))
        return ceiling / 2 + ceiling / 2 * random
    }

    /** What a `Retry-After` header asks for. It holds seconds or a date. */
    fun after(response: Response, now: Long): Duration? {
        val header = response.retryAfter ?: return null
        val delay =
            header.toLongOrNull()?.seconds ?: httpDate(header)?.let { (it - now).milliseconds }
        return delay?.coerceIn(Duration.ZERO, LONGEST_RETRY_AFTER)
    }

    private fun httpDate(text: String): Long? =
        try {
            SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).parse(text)?.time
        } catch (_: ParseException) {
            null
        }
}
