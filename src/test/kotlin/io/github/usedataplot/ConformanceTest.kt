package io.github.usedataplot

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory

/** The fixtures every SDK shares. The first line of each says how to read it. */
class ConformanceTest {
    @TestFactory
    fun `sends what every SDK sends`() =
        cases("sdk", "scenarios") { scenario ->
            val world = World()
            val client = world.client()
            for (call in scenario.list("calls")) {
                val args = call["args"] as List<*>
                val id = args.getOrNull(0) as? String
                val properties = (args.getOrNull(1) as? Map<*, *>)?.mapKeys { it.key as String }
                val mutable = properties?.toMutableMap()
                when (val method = call["method"]) {
                    "track" -> client.track(id!!, mutable)
                    "identify" -> client.identify(id!!, mutable)
                    "group" -> client.group(id!!, mutable)
                    "reset" -> client.reset()
                    "optOut" -> client.optOut()
                    "optIn" -> client.optIn()
                    else -> error("the test does not know $method")
                }
                (call["mutate"] as? Map<*, *>)?.forEach { (name, value) ->
                    mutable!![name as String] = value
                }
            }
            client.flush()

            val expected = scenario.list("expect")
            assertEquals(expected.map { it["event"] }, world.names)
            val ids = mutableMapOf<String, Any?>()
            for ((event, wanted) in world.events.zip(expected)) {
                assertHas(event, wanted, ids, path = "${wanted["event"]}")
                assertEquals("dataplot-kotlin", event.child("context")["library"])
                assertEquals(DataPlot.VERSION, event.child("context")["library_version"])
                for (field in listOf("timestamp", "sent_at")) {
                    assertTrue(
                        event[field].toString().matches(TIMESTAMP),
                        "$field: ${event[field]}",
                    )
                }
            }
            assertEquals(expected.size, world.events.map { it["event_id"] }.toSet().size)
        }

    private fun assertHas(
        actual: Any?,
        expected: Any?,
        ids: MutableMap<String, Any?>,
        path: String,
    ) {
        when {
            expected == "\$absent" -> assertNull(actual, path)
            expected is String && expected.startsWith("\$anonymous_id") -> {
                assertNotNull(actual, path)
                if (expected !in ids) assertFalse(actual in ids.values, path)
                assertEquals(ids.getOrPut(expected) { actual }, actual, path)
            }
            expected is Map<*, *> ->
                for ((name, value) in expected) {
                    assertHas((actual as Map<*, *>)[name], value, ids, "$path.$name")
                }
            else -> assertEquals(expected, actual, path)
        }
    }

    @TestFactory
    fun `keeps what the policy allows`() =
        cases("policy", "cases") { example ->
            val preset =
                when (example["preset"]) {
                    "eu" -> DataPolicy.EU
                    "balanced" -> DataPolicy.BALANCED
                    else -> DataPolicy.EVERYTHING
                }
            val rules =
                Rules()
                    .with(preset)
                    .with(DataPolicy.read(example["change"]))
                    .narrowedBy(DataPolicy.read(example["code"]))
            val expected = example.child("expect")
            assertEquals(expected["context"], rules.filterContext(example.strings("context")))
            assertEquals(
                expected["properties"],
                rules.filterProperties(example.strings("properties")),
            )
        }

    @Test
    fun `knows every fact in policy_ts`() {
        val table =
            protocolFile("src/policy.ts")
                .substringAfter("CONTEXT_FIELDS = {")
                .substringBefore("} as const")
        val rows = Regex("""(\w+): \['(\w+)'(?:, '(\w+)')?]""").findAll(table).toList()
        assertTrue(rows.size > 30)
        val nothing =
            Rules(
                location = DataPolicy.Location.NONE,
                page = DataPolicy.Page.NONE,
                device = DataPolicy.Device.NONE,
                screen = false,
                locale = false,
                campaign = false,
                session = false,
            )
        for (row in rows) {
            val (field, setting, level) = row.destructured
            val only = nothing.with(DataPolicy.read(mapOf(setting to level.ifEmpty { true })))
            assertEquals(false, nothing.allows(field), "$field is not known")
            assertEquals(true, only.allows(field), "$field needs something else")
        }
        assertEquals(Rules(), Rules().with(DataPolicy.BALANCED))
    }

    @Test
    fun `reports the version it is released as`() {
        assertTrue("version = \"${DataPlot.VERSION}\"" in File("build.gradle.kts").readText())
    }

    private fun cases(file: String, list: String, check: (Map<*, *>) -> Unit): List<DynamicTest> =
        fixture(file).list(list).map { dynamicTest(it["name"].toString()) { check(it) } }

    private fun Map<*, *>.list(name: String) = (this[name] as List<*>).map { it as Map<*, *> }

    private fun Map<*, *>.strings(name: String) = child(name).mapKeys { it.key as String }

    private companion object {
        val TIMESTAMP = Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}Z""")
    }
}
