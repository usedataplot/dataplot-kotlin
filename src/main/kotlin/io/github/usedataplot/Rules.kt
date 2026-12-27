package io.github.usedataplot

import io.github.usedataplot.DataPolicy.Device
import io.github.usedataplot.DataPolicy.IpAddress
import io.github.usedataplot.DataPolicy.Location
import io.github.usedataplot.DataPolicy.Page

/**
 * A policy with every setting decided: what applies to this person. As it stands here, it is the
 * balanced preset, which applies when a project has not said otherwise.
 *
 * Every SDK and the ingestion service have the same rules. The tests compare these with the shared
 * ones in src/test/protocol.
 */
internal data class Rules(
    val consent: Boolean = false,
    val ip: IpAddress = IpAddress.NONE,
    val location: Location = Location.REGION,
    val page: Page = Page.PATH,
    val device: Device = Device.DETAILED,
    val screen: Boolean = true,
    val locale: Boolean = true,
    val campaign: Boolean = true,
    val session: Boolean = true,
    val technical: Boolean = false,
    val blocked: List<String> = emptyList(),
) {
    /** What [policy] says, and these rules for what it leaves out. */
    fun with(policy: DataPolicy) =
        Rules(
            consent = policy.consent ?: consent,
            ip = policy.ip ?: ip,
            location = policy.location ?: location,
            page = policy.page ?: page,
            device = policy.device ?: device,
            screen = policy.screen ?: screen,
            locale = policy.locale ?: locale,
            campaign = policy.campaign ?: campaign,
            session = policy.session ?: session,
            technical = policy.technical ?: technical,
            blocked = policy.blocked,
        )

    /** The stricter of the two, setting by setting. */
    fun narrowedBy(code: DataPolicy) =
        Rules(
            consent = consent || code.consent == true,
            ip = minOf(ip, code.ip ?: ip),
            location = minOf(location, code.location ?: location),
            page = minOf(page, code.page ?: page),
            device = minOf(device, code.device ?: device),
            screen = screen && code.screen != false,
            locale = locale && code.locale != false,
            campaign = campaign && code.campaign != false,
            session = session && code.session != false,
            technical = technical && code.technical != false,
            blocked = blocked + code.blocked,
        )

    /** Whether this fact may be kept. Null: it is not one of ours, but the customer's own. */
    fun allows(field: String): Boolean? =
        when (field) {
            "country" -> location >= Location.COUNTRY
            "region" -> location >= Location.REGION
            "city" -> location >= Location.CITY
            "device_type",
            "os_name",
            "browser_name" -> device >= Device.BASIC
            "os_version",
            "browser_version",
            "device_brand",
            "device_model" -> device >= Device.DETAILED
            "screen_width",
            "screen_height",
            "viewport_width",
            "viewport_height",
            "pixel_ratio" -> screen
            "language",
            "timezone" -> locale
            "page_host",
            "page_path",
            "referrer_host" -> page >= Page.PATH
            "page_url",
            "page_title",
            "referrer" -> page >= Page.FULL
            "utm_source",
            "utm_medium",
            "utm_campaign",
            "utm_term",
            "utm_content" -> campaign
            "session_id" -> session
            "ip" -> ip >= IpAddress.SHORTENED
            "user_agent",
            "cpu_cores",
            "memory_gb",
            "connection_type",
            "color_scheme",
            "touch" -> technical
            else -> null
        }

    fun filterContext(context: Map<String, Any?>) = context.filterKeys { allows(it) ?: true }

    /** Without the blocked names, at any depth. */
    fun filterProperties(properties: Map<String, Any?>): Map<String, Any?> {
        if (blocked.isEmpty()) return properties
        val names = blocked.mapTo(HashSet()) { it.lowercase() }
        fun clean(value: Any?): Any? =
            when (value) {
                is List<*> -> value.map(::clean)
                is Map<*, *> ->
                    value
                        .filterKeys { it.toString().lowercase() !in names }
                        .mapValues { clean(it.value) }
                else -> value
            }
        @Suppress("UNCHECKED_CAST")
        return clean(properties) as Map<String, Any?>
    }
}
