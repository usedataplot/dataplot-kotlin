package io.github.usedataplot

import java.io.File
import kotlin.time.Duration.Companion.minutes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class StorageTest(@TempDir folder: File) {
    private val store: Store = FileStore(File(folder, "a/b"))

    private fun offline() = World(store, answer = { _, _ -> null })

    @Test
    fun `sends unsent events the next time`() {
        val before = offline()
        val first = before.client()
        first.track("a")
        first.track("b", mapOf("note" to "line\nbreak / \"æøå\" 🎉"))
        first.shutdown()

        val world = World(store)
        world.client().flush()
        assertEquals(listOf("a", "b"), world.names)
        assertEquals("line\nbreak / \"æøå\" 🎉", world.events[1].child("properties")["note"])
        assertEquals(before.events.map { it["event_id"] }, world.events.map { it["event_id"] })
        assertNull(store.read(Store.Key.QUEUE))
    }

    @Test
    fun `survives broken files`() {
        store.write(Store.Key.QUEUE, "{\"event_id\":\"1\",\"eve")
        store.write(Store.Key.IDENTITY, "?")
        store.write(Store.Key.SESSION, "[]")
        val world = World(store)
        val client = world.client()
        client.track("a")
        client.flush()
        assertEquals(listOf("a"), world.names)
    }

    @Test
    fun `works where nothing can be written`(@TempDir other: File) {
        val file = File(other, "file").apply { writeText("") }
        val world = World(FileStore(File(file, "below")))
        val client = world.client()
        client.track("a")
        client.flush()
        assertEquals(listOf("a"), world.names)
    }

    @Test
    fun `drops the oldest when full`() {
        val client =
            offline().client {
                maxQueueSize = 3
                flushAt = 100
            }
        repeat(20) { client.track("event_$it") }
        client.shutdown()
        val next = World(store)
        next.client { maxQueueSize = 3 }.flush()
        assertEquals(listOf("event_17", "event_18", "event_19"), next.names)
    }

    @Test
    fun `keeps the anonymous ID until reset`() {
        val world = World(store)
        val first = world.client()
        first.track("a")
        first.shutdown()
        val second = world.client()
        second.track("b")
        second.reset()
        second.track("c")
        second.flush()
        val (a, b, c) = world.events.map { it["anonymous_id"] }
        assertEquals(a, b)
        assertNotEquals(b, c)
    }

    @Test
    fun `remembers an opt-out`() {
        val world = World(store)
        val first = world.client()
        first.track("a")
        first.optOut()
        assertTrue(first.hasOptedOut)
        first.shutdown()
        assertNull(store.read(Store.Key.IDENTITY))
        assertNull(store.read(Store.Key.QUEUE))

        val second = world.client()
        assertTrue(second.hasOptedOut)
        second.track("b")
        second.flush()
        assertTrue(world.events.isEmpty())
        second.optIn()
        assertFalse(second.hasOptedOut)
        second.track("c")
        second.flush()
        assertEquals(listOf("c"), world.names)
    }

    @Test
    fun `a visit ends after half an hour`() {
        val world = World(store)
        val client = world.client()
        client.track("a")
        world.pass(29.minutes)
        client.track("b")
        world.pass(31.minutes)
        client.track("c")
        client.flush()
        val (a, b, c) = world.events.map { it.child("context")["session_id"] }
        assertEquals(a, b)
        assertNotEquals(b, c)
    }
}
