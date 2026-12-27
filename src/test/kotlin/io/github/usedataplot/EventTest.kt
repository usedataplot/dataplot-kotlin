package io.github.usedataplot

import java.math.BigDecimal
import java.net.URI
import java.time.Instant
import java.util.Date
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EventTest {
    private enum class Plan {
        PRO,
    }

    @Test
    fun `reads what Kotlin has`() {
        val itself = mutableMapOf<String, Any?>().apply { put("itself", this) }
        val values =
            mapOf(
                "text" to "a",
                "whole" to 1,
                "half" to 0.5f,
                "one" to 1.0,
                "yes" to true,
                "large" to 9_007_199_254_740_993,
                "money" to BigDecimal("9.95"),
                "nan" to Double.NaN,
                "null" to null,
                "date" to Date(0),
                "instant" to Instant.EPOCH,
                "url" to URI("https://x.test/a"),
                "plan" to Plan.PRO,
                "list" to listOf(1, "b", arrayOf(true), Any()),
                "view" to Any(),
                "itself" to itself,
            )
        val dropped = mutableListOf<String>()
        val read = Json.copy(values, dropped::add)
        val expected =
            mapOf(
                "text" to "a",
                "whole" to 1L,
                "half" to 0.5,
                "one" to 1.0,
                "yes" to true,
                "large" to 9_007_199_254_740_993,
                "money" to 9.95,
                "nan" to null,
                "null" to null,
                "date" to "1970-01-01T00:00:00.000Z",
                "instant" to "1970-01-01T00:00:00Z",
                "url" to "https://x.test/a",
                "plan" to "PRO",
                "list" to listOf(1L, "b", listOf(true)),
            )
        assertEquals(expected, read - "itself")
        assertTrue("view" in dropped && "itself" in dropped)
        assertEquals(expected, Json.read(Json.write(read - "itself")))
    }

    @Test
    fun `writes text that is safe to send`() {
        val text = "\"\\\n\t\u0001 🎉"
        assertEquals(text, Json.read(Json.write(text)))
        assertEquals("\"\\ud83c\"", Json.write("🎉".take(1)))
    }

    @Test
    fun `makes the ID from the name`() {
        val world = World()
        val client = world.client()
        client.track(
            name = "Checkout completed!",
            description = "Paid",
            properties = mapOf("n" to 1),
        )
        client.track(name = "Checkout completed", id = "paid")
        client.track(name = "Købt på ny")
        client.track(name = "  ")
        client.track("")
        client.track("x".repeat(201))
        client.screen("Pricing")
        client.flush()
        assertEquals(
            listOf("checkout_completed", "paid", "købt_på_ny", "screen_viewed"),
            world.names,
        )
        assertEquals("Checkout completed!", world.events[0].child("context")["event_name"])
        assertEquals("Paid", world.events[0].child("context")["event_description"])
        assertEquals(mapOf("screen" to "Pricing"), world.events[3]["properties"])
    }

    @Test
    fun `drops what is too large`() {
        val world = World()
        val client = world.client()
        client.track("a", mapOf("text" to "x".repeat(33_000)))
        client.track("b")
        client.flush()
        assertEquals(listOf("b"), world.names)
    }

    @Test
    fun `keeps the order from many threads`() {
        val requests = World()
        // The real threads, and the pretended network.
        val outside =
            object : Surroundings by AndroidSurroundings(NoContext) {
                override fun facts() = emptyMap<String, Any?>()

                override fun send(request: Request, onResponse: (Response?) -> Unit) {
                    requests.send(request) { run { onResponse(it) } }
                }
            }
        val options = DataPlotOptions("dp_test", "http://ingest.test").apply { maxQueueSize = 5000 }
        val client = DataPlotClient(options, MemoryStore(), outside)
        (0 until 8)
            .map { t -> thread { repeat(200) { client.track("t$t", mapOf("index" to it)) } } }
            .forEach { it.join() }
        val isDone = CountDownLatch(1)
        client.flush { isDone.countDown() }
        assertTrue(isDone.await(10, TimeUnit.SECONDS))
        assertEquals(1600, requests.events.size)
        for (t in 0 until 8) {
            val own = requests.events.filter { it["event"] == "t$t" }
            assertEquals((0L until 200L).toList(), own.map { it.child("properties")["index"] })
        }
    }

    private object NoContext : android.content.ContextWrapper(null)
}
