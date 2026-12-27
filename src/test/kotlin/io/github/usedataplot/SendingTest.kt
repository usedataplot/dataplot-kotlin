package io.github.usedataplot

import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SendingTest {
    private fun answers(vararg statuses: Int) = { attempt: Int, _: Int ->
        Response(statuses.getOrElse(attempt - 1) { 202 }, "")
    }

    @Test
    fun `posts a batch with the key`() {
        val world = World()
        val client = world.client { host = "http://10.0.2.2:4200/" }
        client.track("page_viewed", mapOf("path" to "/"))
        client.flush()
        assertEquals("http://10.0.2.2:4200/v1/events", world.requests.single().url)
        assertEquals("dp_test", world.requests.single().key)
        assertEquals(mapOf("path" to "/"), world.events.single()["properties"])
        assertEquals("android", world.events.single().child("context")["platform"])
    }

    @Test
    fun `says so without a host`() {
        val world = World()
        val client = world.client { host = "" }
        client.track("a")
        client.flush()
        assertEquals(0, world.requests.size + world.asked)
        assertEquals(1, world.warnings.size)
    }

    @Test
    fun `sends once enough are waiting`() {
        val world = World()
        val client = world.client { flushAt = 3 }
        client.track("a")
        client.track("b")
        assertEquals(0, world.requests.size)
        client.track("c")
        assertEquals(listOf("a", "b", "c"), world.names)
        assertEquals(1, world.requests.size)
    }

    @Test
    fun `sends after the interval`() {
        val world = World()
        world.client().track("a")
        assertEquals(5.seconds, world.timers.single().delay)
        assertEquals(0, world.requests.size)
        world.wake()
        assertEquals(listOf("a"), world.names)
        assertTrue(world.timers.isEmpty())
    }

    @Test
    fun `puts at most 500 in one request`() {
        val world = World()
        world.isSlow = true
        val client = world.client {
            flushAt = 500
            maxQueueSize = 2000
        }
        repeat(1100) { client.track("a") }
        client.flush()
        while (world.held.isNotEmpty()) world.held.removeAt(0)()
        assertEquals(listOf(500, 500, 100), world.requests.map { it.events.size })
    }

    @Test
    fun `backs off and keeps the event ID`() {
        val world = World(answer = answers(503, 503, 503))
        val client = world.client()
        client.track("a")
        client.flush()
        // Without jitter, the waits are half of 1 s, 2 s and 4 s.
        for (delay in listOf(500, 1000, 2000)) {
            assertEquals(delay.milliseconds, world.timers.single().delay)
            world.wake()
        }
        assertEquals(4, world.requests.size)
        assertEquals(1, world.events.map { it["event_id"] }.toSet().size)
        assertEquals(4, world.events.map { it["sent_at"] }.toSet().size)
        client.flush()
        assertEquals(4, world.requests.size)
    }

    @Test
    fun `honours Retry-After, as seconds and as a date, up to a point`() {
        val now = 1_798_000_000_000
        fun after(header: String) = Retry.after(Response(429, "", header), now)
        assertEquals(7.seconds, after("7"))
        assertEquals(10.minutes, after("86400"))
        assertEquals(0.seconds, after("Wed, 21 Oct 2015 07:28:00 GMT"))
        assertEquals(null, after("soon"))

        val world = World(answer = { _, _ -> Response(429, "", retryAfter = "7") })
        val client = world.client()
        client.track("a")
        client.flush()
        assertEquals(7.seconds, world.timers.single().delay)
    }

    @Test
    fun `splits what is too large`() {
        val world = World(answer = { _, events -> Response(if (events > 2) 413 else 202, "") })
        val client = world.client()
        val names = listOf("a", "b", "c", "d", "e")
        names.forEach(client::track)
        client.flush()
        val delivered = world.requests.filter { it.events.size <= 2 }.flatMap { it.events }
        assertEquals(names, delivered.map { it["event"] })
    }

    @Test
    fun `drops what the server will never take`() {
        for (status in listOf(400, 413)) {
            val world = World(answer = answers(status, status))
            val client = world.client()
            client.track("a")
            client.flush()
            client.flush()
            assertEquals(1, world.requests.size)
            assertTrue(world.timers.isEmpty())
        }
    }

    @Test
    fun `stops after 401 until the key changes`() {
        val world = World(answer = answers(401))
        val client = world.client()
        client.track("a")
        client.flush()
        client.track("b")
        client.flush()
        assertEquals(1, world.requests.size)
        assertEquals(1, world.warnings.size)
        client.configure { apiKey = "dp_new" }
        client.flush()
        assertEquals("dp_new", world.requests[1].key)
        assertEquals(listOf("a", "b"), world.requests[1].events.map { it["event"] })
    }

    @Test
    fun `pauses after 402`() {
        val world = World(answer = answers(402))
        val client = world.client()
        client.track("a")
        client.flush()
        client.track("b")
        client.flush()
        assertEquals(1, world.requests.size)
        assertEquals(5.minutes, world.timers.single().delay)
        world.wake()
        assertEquals(listOf("b"), world.requests[1].events.map { it["event"] })
    }

    @Test
    fun `says what was rejected`() {
        val body =
            """{"accepted":0,"rejected":[{"index":0,"code":"invalid_event","message":"no"}]}"""
        val world = World(answer = { _, _ -> Response(202, body) })
        val client = world.client { debug = true }
        client.track("a")
        client.flush()
        assertTrue(world.log.any { "invalid_event, no" in it })
    }

    @Test
    fun `takes in events while a batch is on its way`() {
        val world = World()
        val client = world.client()
        client.track("a")
        world.isSlow = true
        var isDone = false
        client.flush { isDone = true }
        client.track("b")
        client.flush()
        assertEquals(1, world.requests.size)
        assertEquals(false, isDone)
        while (world.held.isNotEmpty()) world.held.removeAt(0)()
        assertEquals(listOf("a", "b"), world.names)
        assertEquals(true, isDone)
    }

    @Test
    fun `sends what is left and stops`() {
        val world = World()
        val client = world.client()
        client.track("a")
        var isDone = false
        client.shutdown { isDone = true }
        client.track("b")
        client.flush()
        assertEquals(listOf("a"), world.names)
        assertTrue(isDone && world.timers.isEmpty())
    }

    @Test
    fun `tries again after a lost connection, also for the policy`() {
        val world =
            World(
                policy = { attempt -> if (attempt < 3) null else Response(200, "{}") },
                answer = { attempt, _ -> if (attempt == 1) null else Response(202, "") },
            )
        val client = world.client()
        client.track("a")
        assertEquals(500.milliseconds, world.timers.single().delay)
        assertEquals(ConsentStatus.UNKNOWN, client.consent)
        world.wake()
        world.wake()
        assertEquals(ConsentStatus.NOT_NEEDED, client.consent)
        client.flush()
        world.wake()
        assertEquals(listOf("a", "a"), world.names)
        assertTrue(world.timers.isEmpty())
    }
}
