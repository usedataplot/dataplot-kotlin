package io.github.usedataplot

import android.content.Context
import android.util.Log

/**
 * The one client most apps need, behind plain functions.
 *
 * ```kotlin
 * DataPlot.initialize(context, apiKey = "dp_…", host = "https://…")
 * DataPlot.track("upgrade_clicked", mapOf("plan" to "pro"))
 * ```
 */
public object DataPlot {
    /** Kept equal to the version in build.gradle.kts by a test. */
    public const val VERSION: String = "0.1.0"

    private var shared: DataPlotClient? = null

    /**
     * Starts the shared client. Do it once, in `Application.onCreate`. Calling it again only
     * changes options such as `apiKey` and `flushAt`.
     *
     * ```kotlin
     * DataPlot.initialize(this, apiKey = "dp_…", host = "https://…") {
     *     policy = DataPolicy.EU
     *     onConsentNeeded = { showBanner() }
     * }
     * ```
     */
    @JvmStatic
    @JvmOverloads
    @Synchronized
    public fun initialize(
        context: Context,
        apiKey: String,
        host: String,
        configure: DataPlotOptions.() -> Unit = {},
    ): DataPlotClient {
        val running = shared
        if (running == null) {
            return DataPlotClient(context, apiKey, host, configure).also { shared = it }
        }
        running.configure {
            this.apiKey = apiKey
            this.host = host
            configure()
        }
        return running
    }

    /** Record that something happened: `track("checkout_completed", mapOf("total" to 49))`. */
    @JvmStatic
    public fun track(event: String, properties: Map<String, Any?>?) {
        client("track")?.track(event, properties)
    }

    /** Record that something happened. */
    @JvmStatic
    public fun track(event: String) {
        client("track")?.track(event)
    }

    /**
     * Record an event with a name and a description for your team. Without an ID, it is made from
     * the name: `Checkout completed` becomes `checkout_completed`.
     */
    @JvmStatic
    public fun track(
        name: String,
        id: String? = null,
        description: String? = null,
        properties: Map<String, Any?>? = null,
    ) {
        client("track")?.track(name, id, description, properties)
    }

    /** Record that somebody opened a screen. Works with any navigation library. */
    @JvmStatic
    @JvmOverloads
    public fun screen(name: String, properties: Map<String, Any?>? = null) {
        client("screen")?.screen(name, properties)
    }

    /** Say who the person is, when they sign in. Their earlier anonymous events become theirs. */
    @JvmStatic
    @JvmOverloads
    public fun identify(userId: String, traits: Map<String, Any?>? = null) {
        client("identify")?.identify(userId, traits)
    }

    /** Put the person in a group, such as a company. Later events carry it. */
    @JvmStatic
    @JvmOverloads
    public fun group(groupId: String, traits: Map<String, Any?>? = null) {
        client("group")?.group(groupId, traits)
    }

    /** Forget the person and start over. Call it when they sign out. */
    @JvmStatic
    public fun reset() {
        client("reset")?.reset()
    }

    /** The person said yes: collect from now on, and send what waited for it. Remembered. */
    @JvmStatic
    public fun grantConsent() {
        client("grantConsent")?.grantConsent()
    }

    /** The person said no, or changed their mind: stop, and forget who they are. Remembered. */
    @JvmStatic
    public fun denyConsent() {
        client("denyConsent")?.denyConsent()
    }

    /** Whether the person has to be asked, and what they answered. */
    @JvmStatic
    public val consent: ConsentStatus
        get() = client("consent")?.consent ?: ConsentStatus.UNKNOWN

    /** Stop collecting on this device, and drop anything not yet sent. Remembered. */
    @JvmStatic
    public fun optOut() {
        client("optOut")?.optOut()
    }

    /** Collect again after [optOut]. */
    @JvmStatic
    public fun optIn() {
        client("optIn")?.optIn()
    }

    @JvmStatic
    public val hasOptedOut: Boolean
        get() = client("hasOptedOut")?.hasOptedOut ?: false

    /** Send every waiting event now. The SDK does this by itself, also when the app is left. */
    @JvmStatic
    @JvmOverloads
    public fun flush(onDone: () -> Unit = {}) {
        client("flush")?.flush(onDone)
    }

    /** Send what is left and stop. */
    @JvmStatic
    @JvmOverloads
    public fun shutdown(onDone: () -> Unit = {}) {
        client("shutdown")?.shutdown(onDone)
    }

    /** Change options after the start: `configure { flushAt = 50 }`. */
    @JvmStatic
    public fun configure(change: DataPlotOptions.() -> Unit) {
        client("configure")?.configure(change)
    }

    /** Log what the SDK does. */
    @JvmStatic
    @JvmOverloads
    public fun debug(isOn: Boolean = true) {
        client("debug")?.debug(isOn)
    }

    @Synchronized
    private fun client(method: String): DataPlotClient? {
        if (shared == null) Log.w(LOG_TAG, "call DataPlot.initialize before $method")
        return shared
    }
}
