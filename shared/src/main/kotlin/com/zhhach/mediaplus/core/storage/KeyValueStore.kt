package com.zhhach.mediaplus.core.storage

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Cross-platform key-value store abstraction backed by SharedPreferences on Android
 * and JSON files under ~/.mediaplus/prefs on Desktop (Windows / macOS / Linux).
 */
interface KeyValueStore {
    fun getString(key: String, default: String = ""): String
    fun putString(key: String, value: String)
    fun getBoolean(key: String, default: Boolean = false): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun getInt(key: String, default: Int = 0): Int
    fun putInt(key: String, value: Int)
    fun getLong(key: String, default: Long = 0L): Long
    fun putLong(key: String, value: Long)
    fun getStringSet(key: String, default: Set<String> = emptySet()): Set<String>
    fun putStringSet(key: String, value: Set<String>)
    fun remove(key: String)
}

inline fun KeyValueStore.edit(block: KeyValueStore.() -> Unit) {
    block()
}

@Serializable
private data class FileStorePayload(
    val strings: Map<String, String> = emptyMap(),
    val booleans: Map<String, Boolean> = emptyMap(),
    val ints: Map<String, Int> = emptyMap(),
    val longs: Map<String, Long> = emptyMap(),
    val stringSets: Map<String, List<String>> = emptyMap()
)

class FileKeyValueStore(
    private val file: File
) : KeyValueStore {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false; encodeDefaults = true }
    private val lock = Any()

    private val strings = mutableMapOf<String, String>()
    private val booleans = mutableMapOf<String, Boolean>()
    private val ints = mutableMapOf<String, Int>()
    private val longs = mutableMapOf<String, Long>()
    private val stringSets = mutableMapOf<String, Set<String>>()

    init {
        loadFromDisk()
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!file.exists()) return
            runCatching {
                val payload = json.decodeFromString<FileStorePayload>(file.readText(Charsets.UTF_8))
                strings.putAll(payload.strings)
                booleans.putAll(payload.booleans)
                ints.putAll(payload.ints)
                longs.putAll(payload.longs)
                payload.stringSets.forEach { (k, v) -> stringSets[k] = v.toSet() }
            }
        }
    }

    private fun saveToDisk() {
        runCatching {
            file.parentFile?.mkdirs()
            val payload = FileStorePayload(
                strings = strings.toMap(),
                booleans = booleans.toMap(),
                ints = ints.toMap(),
                longs = longs.toMap(),
                stringSets = stringSets.mapValues { it.value.toList() }
            )
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(payload), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }

    override fun getString(key: String, default: String): String =
        synchronized(lock) { strings[key] ?: default }

    override fun putString(key: String, value: String) = synchronized(lock) {
        strings[key] = value
        saveToDisk()
    }

    override fun getBoolean(key: String, default: Boolean): Boolean =
        synchronized(lock) { booleans[key] ?: default }

    override fun putBoolean(key: String, value: Boolean) = synchronized(lock) {
        booleans[key] = value
        saveToDisk()
    }

    override fun getInt(key: String, default: Int): Int =
        synchronized(lock) { ints[key] ?: default }

    override fun putInt(key: String, value: Int) = synchronized(lock) {
        ints[key] = value
        saveToDisk()
    }

    override fun getLong(key: String, default: Long): Long =
        synchronized(lock) { longs[key] ?: default }

    override fun putLong(key: String, value: Long) = synchronized(lock) {
        longs[key] = value
        saveToDisk()
    }

    override fun getStringSet(key: String, default: Set<String>): Set<String> =
        synchronized(lock) { stringSets[key]?.toSet() ?: default }

    override fun putStringSet(key: String, value: Set<String>) = synchronized(lock) {
        stringSets[key] = value.toSet()
        saveToDisk()
    }

    override fun remove(key: String) = synchronized(lock) {
        strings.remove(key)
        booleans.remove(key)
        ints.remove(key)
        longs.remove(key)
        stringSets.remove(key)
        saveToDisk()
    }
}
