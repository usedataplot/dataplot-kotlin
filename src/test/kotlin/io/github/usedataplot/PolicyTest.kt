package io.github.usedataplot

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PolicyTest {
    private val facts =
        mapOf("language" to "da", "os_name" to "Android", "os_version" to "17", "cpu_cores" to 8L)

    private fun policy(json: String) = { _: Int -> Response(200, "{\"policy\":$json}") }

    @Test
    fun `keeps what the project allows`() {
        val world =
            World(facts = facts, policy = policy("""{"device":"basic","blocked":["email"]}"""))
        val client = world.client { context = mapOf("store" to "cph") }
        client.track("a", mapOf("email" to "x", "plan" to "pro"))
        client.flush()
        val context = world.events.single().child("context")
        assertEquals(
            listOf("Android", "da", "cph"),
            listOf("os_name", "language", "store").map(context::get),
        )
        assertTrue("os_version" !in context && "cpu_cores" !in context)
        assertEquals(mapOf("plan" to "pro"), world.events.single()["properties"])
    }

    @Test
    fun `code only makes it stricter`() {
        val world = World(facts = facts, policy = policy("""{"locale":false,"technical":false}"""))
        val client = world.client {
            policy = DataPolicy(device = DataPolicy.Device.NONE, locale = true, technical = true)
        }
        client.track("a")
        client.flush()
        assertTrue(facts.keys.none { it in world.events.single().child("context") })
    }

    @Test
    fun `waits for consent`() {
        val world = World(facts = facts, policy = policy("""{"consent":true}"""))
        var asked = 0
        val client = world.client { onConsentNeeded = { asked += 1 } }
        client.track("a")
        client.flush()
        assertEquals(1, asked)
        assertEquals(ConsentStatus.NEEDED, client.consent)
        assertTrue(world.requests.isEmpty())
        for (key in Store.Key.entries) {
            if (key != Store.Key.CONSENT) assertNull(world.store.read(key), key.name)
        }

        client.grantConsent()
        client.flush()
        assertEquals(ConsentStatus.GRANTED, client.consent)
        assertEquals(listOf("a"), world.names)
        assertEquals(ConsentStatus.GRANTED, world.client().consent)
    }

    @Test
    fun `asks on a screen that opens later, and not once they answered`() {
        val world = World(policy = policy("""{"consent":true}"""))
        val client = world.client()
        assertEquals(1, world.warnings.size)
        var asked = 0
        client.configure { onConsentNeeded = { asked += 1 } }
        client.configure { flushAt = 50 }
        assertEquals(1, asked)
        client.configure { onConsentNeeded = { asked += 1 } }
        assertEquals(2, asked)
        client.denyConsent()
        client.configure { onConsentNeeded = { asked += 1 } }
        assertEquals(2, asked)
        assertEquals(1, world.warnings.size)
    }

    @Test
    fun `forgets who says no`() {
        val world = World(policy = policy("""{"consent":true}"""))
        val client = world.client { onConsentNeeded = {} }
        client.track("a")
        client.denyConsent()
        client.track("b")
        client.flush()
        assertTrue(world.requests.isEmpty())
        assertEquals(ConsentStatus.DENIED, client.consent)
        assertNull(world.store.read(Store.Key.IDENTITY))
        // Changing their mind starts from there: what happened before stays forgotten.
        client.grantConsent()
        client.track("c")
        client.flush()
        assertEquals(listOf("c"), world.names)
    }

    @Test
    fun `leaves out a campaign it kept from before the project turned that off`() {
        val store = MemoryStore()
        val before = World(store, facts = mapOf("utm_source" to "newsletter")).client()
        before.track("a")
        before.shutdown()
        val world = World(store, policy = policy("""{"campaign":false}"""))
        val client = world.client()
        client.track("b")
        client.flush()
        val context = world.events.single().child("context")
        assertTrue("session_id" in context && "utm_source" !in context)
    }

    @Test
    fun `works with an older server`() {
        val world = World(policy = { Response(404, "") })
        val client = world.client()
        client.track("a")
        client.flush()
        assertEquals(listOf("a"), world.names)
    }

    @Test
    fun `can decide alone`() {
        val world = World()
        val client = world.client {
            remotePolicy = false
            policy = DataPolicy.EU
            onConsentNeeded = {}
        }
        client.track("a")
        client.flush()
        assertEquals(ConsentStatus.NEEDED, client.consent)
        assertEquals(0, world.asked + world.requests.size)
    }

    @Test
    fun `an unknown level is the strictest`() {
        val policy = DataPolicy.read(mapOf("location" to "street"))
        assertEquals(DataPolicy.Location.NONE, policy.location)
    }
}
