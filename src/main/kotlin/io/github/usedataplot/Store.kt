package io.github.usedataplot

import android.content.Context
import java.io.File
import java.io.IOException

/**
 * Where the anonymous ID, the person's choice and unsent events are kept. It never throws: storage
 * that fails behaves like empty storage.
 */
internal interface Store {
    enum class Key {
        IDENTITY,
        SESSION,
        CONSENT,
        OPT_OUT,
        QUEUE,
    }

    fun read(key: Key): String?

    fun write(key: Key, text: String)

    fun append(key: Key, text: String)

    fun remove(key: Key)
}

internal fun Store.readFlag(key: Store.Key): Boolean? = read(key)?.toBooleanStrictOrNull()

internal fun Store.writeFlag(key: Store.Key, value: Boolean) = write(key, value.toString())

internal fun Store.readObject(key: Store.Key): Map<*, *>? =
    read(key)?.let { Json.read(it) as? Map<*, *> }

internal class MemoryStore : Store {
    private val items = mutableMapOf<Store.Key, String>()

    override fun read(key: Store.Key) = items[key]

    override fun write(key: Store.Key, text: String) {
        items[key] = text
    }

    override fun append(key: Store.Key, text: String) {
        items[key] = items[key].orEmpty() + text
    }

    override fun remove(key: Store.Key) {
        items.remove(key)
    }
}

/** A folder of small files. */
internal class FileStore(private val folder: File) : Store {
    override fun read(key: Store.Key): String? = safely {
        file(key).takeIf { it.exists() }?.readText()
    }

    override fun write(key: Store.Key, text: String) {
        safely {
            folder.mkdirs()
            // Written next to it first: an app that is stopped halfway leaves the old one whole.
            val next = File(folder, "${file(key).name}.new")
            next.writeText(text)
            if (!next.renameTo(file(key))) throw IOException("could not replace ${file(key)}")
        }
    }

    override fun append(key: Store.Key, text: String) {
        safely {
            folder.mkdirs()
            file(key).appendText(text)
        }
    }

    override fun remove(key: Store.Key) {
        safely { file(key).delete() }
    }

    private fun file(key: Store.Key) = File(folder, key.name.lowercase())

    private inline fun <T> safely(action: () -> T): T? =
        try {
            action()
        } catch (_: IOException) {
            null
        }

    companion object {
        /**
         * Left out of backups: an anonymous ID is for one device, and must not move to the next.
         */
        fun of(context: Context, name: String): FileStore {
            val safe = name.map { if (it.isLetterOrDigit()) it else '-' }.joinToString("")
            return FileStore(File(context.noBackupFilesDir, "dataplot/$safe"))
        }
    }
}
