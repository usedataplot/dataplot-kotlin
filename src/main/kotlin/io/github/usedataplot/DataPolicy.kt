package io.github.usedataplot

/**
 * What may be collected about the people who use your app. It can only make the policy chosen in
 * DataPlot stricter: of the two, the stricter always applies, setting by setting.
 *
 * ```kotlin
 * policy = DataPolicy.EU
 * policy = DataPolicy(location = DataPolicy.Location.COUNTRY, technical = false, blocked = listOf("email"))
 * ```
 *
 * Settings you leave out follow the policy chosen in DataPlot.
 */
public class DataPolicy(
    /** Keep nothing and send nothing until the person has said yes. */
    public val consent: Boolean? = null,
    public val ip: IpAddress? = null,
    public val location: Location? = null,
    public val page: Page? = null,
    /** `BASIC`: phone or tablet, and system. `DETAILED`: also version and model. */
    public val device: Device? = null,
    public val screen: Boolean? = null,
    /** Language and time zone. */
    public val locale: Boolean? = null,
    public val campaign: Boolean? = null,
    /** Which events belong to one visit. */
    public val session: Boolean? = null,
    /** Processor, memory and color scheme. Together they can recognize a device. */
    public val technical: Boolean? = null,
    /** Properties with these names are removed, at any depth and however they are capitalized. */
    public val blocked: List<String> = emptyList(),
) {
    // Each from least to most: the order is what "stricter" means.
    public enum class IpAddress {
        NONE,
        SHORTENED,
        FULL,
    }

    public enum class Location {
        NONE,
        COUNTRY,
        REGION,
        CITY,
    }

    public enum class Page {
        NONE,
        PATH,
        FULL,
    }

    public enum class Device {
        NONE,
        BASIC,
        DETAILED,
    }

    public companion object {
        /** Made for the GDPR and the ePrivacy rules: ask first, then collect little. */
        @JvmField
        public val EU: DataPolicy =
            DataPolicy(
                consent = true,
                ip = IpAddress.NONE,
                location = Location.COUNTRY,
                page = Page.PATH,
                device = Device.BASIC,
                screen = true,
                locale = true,
                campaign = true,
                session = true,
                technical = false,
            )

        @JvmField
        public val BALANCED: DataPolicy =
            DataPolicy(
                consent = false,
                ip = IpAddress.NONE,
                location = Location.REGION,
                page = Page.PATH,
                device = Device.DETAILED,
                screen = true,
                locale = true,
                campaign = true,
                session = true,
                technical = false,
            )

        @JvmField
        public val EVERYTHING: DataPolicy =
            DataPolicy(
                consent = false,
                ip = IpAddress.FULL,
                location = Location.CITY,
                page = Page.FULL,
                device = Device.DETAILED,
                screen = true,
                locale = true,
                campaign = true,
                session = true,
                technical = true,
            )

        /** The policy in an answer of `GET /v1/config`. */
        internal fun read(json: Any?): DataPolicy {
            val fields = json as? Map<*, *> ?: return DataPolicy()
            fun flag(name: String) = fields[name] as? Boolean
            return DataPolicy(
                consent = flag("consent"),
                ip = level<IpAddress>(fields["ip"]),
                location = level<Location>(fields["location"]),
                page = level<Page>(fields["page"]),
                device = level<Device>(fields["device"]),
                screen = flag("screen"),
                locale = flag("locale"),
                campaign = flag("campaign"),
                session = flag("session"),
                technical = flag("technical"),
                blocked = (fields["blocked"] as? List<*>).orEmpty().filterIsInstance<String>(),
            )
        }

        /** A level from a newer server than this SDK must not mean "collect more". */
        private inline fun <reified T : Enum<T>> level(name: Any?): T? {
            if (name == null) return null
            val levels = enumValues<T>()
            return levels.find { it.name.equals(name.toString(), ignoreCase = true) }
                ?: levels.first()
        }
    }
}
