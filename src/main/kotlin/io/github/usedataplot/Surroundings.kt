package io.github.usedataplot

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.time.Duration

internal const val LOG_TAG = "DataPlot"

/** What the SDK needs from the outside, so tests can stand in for all of it. */
internal interface Surroundings {
    /** What can be known right now, whether or not the policy allows it. */
    fun facts(): Map<String, Any?>

    /** Does it soon, off the thread that asks: one thing at a time, and in order. */
    fun run(action: () -> Unit)

    fun runLater(delay: Duration, action: () -> Unit): Timer

    fun runOnMain(action: () -> Unit)

    /** [onResponse] gets null if there was no answer, and is called the way [run] does. */
    fun send(request: Request, onResponse: (Response?) -> Unit)

    /** In milliseconds since 1970. */
    fun now(): Long = System.currentTimeMillis()

    /** From 0 to 1, for the jitter. */
    fun random(): Double = Random.nextDouble()

    fun log(isWarning: Boolean, message: String)
}

internal fun interface Timer {
    fun cancel()
}

/** `GET`, or `POST` with a body. */
internal class Request(
    val url: String,
    val apiKey: String,
    val timeout: Duration,
    val body: String?,
)

internal class Response(val status: Int, val body: String, val retryAfter: String? = null)

internal class AndroidSurroundings(private val context: Context) : Surroundings {
    private val worker = Executors.newSingleThreadScheduledExecutor { background("DataPlot", it) }

    /** Of its own, so a slow network does not hold up what the app asks for. */
    private val network = Executors.newSingleThreadExecutor { background("DataPlot network", it) }

    override fun facts() = deviceFacts(context)

    override fun run(action: () -> Unit) {
        worker.execute(safely(action))
    }

    override fun runLater(delay: Duration, action: () -> Unit): Timer {
        val task = safely(action)
        val timer = worker.schedule(task, delay.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        return Timer { timer.cancel(false) }
    }

    override fun runOnMain(action: () -> Unit) {
        Handler(Looper.getMainLooper()).post(safely(action))
    }

    override fun send(request: Request, onResponse: (Response?) -> Unit) {
        network.execute {
            val response =
                try {
                    exchange(request)
                } catch (error: IOException) {
                    Log.d(LOG_TAG, "no answer from ${request.url}: $error")
                    null
                } catch (error: RuntimeException) {
                    // An app without the permission for the internet gets a SecurityException.
                    Log.w(LOG_TAG, "could not send to ${request.url}", error)
                    null
                }
            run { onResponse(response) }
        }
    }

    override fun log(isWarning: Boolean, message: String) {
        if (isWarning) Log.w(LOG_TAG, message) else Log.d(LOG_TAG, message)
    }

    /** An uncaught exception would stop the app, and analytics must never do that. */
    private fun safely(action: () -> Unit) = Runnable {
        try {
            action()
        } catch (error: Exception) {
            Log.w(LOG_TAG, "something went wrong inside the SDK", error)
        }
    }
}

private fun background(name: String, action: Runnable) =
    Thread(
            {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                action.run()
            },
            name,
        )
        .apply { isDaemon = true }

private fun exchange(request: Request): Response {
    val connection = URL(request.url).openConnection() as HttpURLConnection
    try {
        val timeout = request.timeout.inWholeMilliseconds.toInt()
        connection.connectTimeout = timeout
        connection.readTimeout = timeout
        connection.useCaches = false
        connection.setRequestProperty("Authorization", "Bearer ${request.apiKey}")
        if (request.body != null) {
            val bytes = request.body.toByteArray()
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
        }
        val status = connection.responseCode
        val stream = if (status < 400) connection.inputStream else connection.errorStream
        val body = stream?.use { it.readBytes().decodeToString() }.orEmpty()
        return Response(status, body, connection.getHeaderField("Retry-After"))
    } finally {
        connection.disconnect()
    }
}
