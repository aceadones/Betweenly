package com.nextlayer.betweenly

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Your sticker shelves: the ones you used lately, the ones you saved from the chat, and the ones you made.
 * Each sticker is a small file sealed with the app key and kept in private storage. A short list in
 * private preferences remembers the order.
 *
 * DATA-FLOW: nothing leaves the phone. Sending a sticker from a shelf is an ordinary chat attachment.
 */
object StickerStore {
    enum class Shelf(val key: String, val cap: Int) {
        Recent("recent", 24),
        Saved("saved", 300),
        Own("own", 150),
    }

    class Sticker(val id: String, val mime: String, val kind: String, val ts: Long)

    private const val PREFS = "stickers_v1"
    private const val MAX_BYTES = 1_500_000
    private val lock = Any()
    private val rev = MutableStateFlow(0)

    /** Ticks whenever any shelf changes. */
    val changes: StateFlow<Int> get() = rev

    /** Newest first. */
    fun list(context: Context, shelf: Shelf): List<Sticker> = synchronized(lock) { read(context, shelf) }

    fun bytes(context: Context, shelf: Shelf, id: String): ByteArray? = synchronized(lock) {
        try {
            val file = file(context, shelf, id)
            if (!file.exists()) null else Secure.decrypt(file.readBytes())
        } catch (_: Exception) {
            null
        }
    }

    /** True when this exact image is already on the shelf. */
    fun has(context: Context, shelf: Shelf, bytes: ByteArray): Boolean =
        synchronized(lock) { read(context, shelf).any { it.id == idFor(bytes) } }

    /** Puts a sticker at the front of a shelf. A copy that is already there just moves up. Returns its id, or null. */
    fun add(context: Context, shelf: Shelf, bytes: ByteArray, mime: String, kind: String): String? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        val id = idFor(bytes)
        synchronized(lock) {
            try {
                val list = read(context, shelf).toMutableList()
                val existing = list.firstOrNull { it.id == id }
                if (existing == null || !file(context, shelf, id).exists()) {
                    val sealed = Secure.encrypt(bytes) ?: return null
                    val dir = dir(context, shelf)
                    if (!dir.isDirectory && !dir.mkdirs()) return null
                    file(context, shelf, id).writeBytes(sealed)
                }
                list.removeAll { it.id == id }
                list.add(0, Sticker(id, mime, kind, System.currentTimeMillis()))
                while (list.size > shelf.cap) {
                    val dropped = list.removeAt(list.size - 1)
                    file(context, shelf, dropped.id).delete()
                }
                write(context, shelf, list)
            } catch (_: Exception) {
                return null
            }
        }
        rev.value = rev.value + 1
        return id
    }

    fun remove(context: Context, shelf: Shelf, id: String) {
        synchronized(lock) {
            try {
                val list = read(context, shelf).filter { it.id != id }
                file(context, shelf, id).delete()
                write(context, shelf, list)
            } catch (_: Exception) {
                // The list stays as it was.
            }
        }
        rev.value = rev.value + 1
    }

    /** Clears every shelf when the pair is removed. */
    fun wipe(context: Context) {
        synchronized(lock) {
            try {
                File(context.applicationContext.filesDir, "stickers").deleteRecursively()
                context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
            } catch (_: Exception) {
                // Best effort.
            }
        }
        rev.value = rev.value + 1
    }

    private fun dir(context: Context, shelf: Shelf) = File(context.applicationContext.filesDir, "stickers/${shelf.key}")

    private fun file(context: Context, shelf: Shelf, id: String) = File(dir(context, shelf), "$id.bin")

    private fun idFor(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun read(context: Context, shelf: Shelf): List<Sticker> {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(shelf.key, "") ?: ""
        if (raw.isEmpty()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<Sticker>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.length != 16 || !file(context, shelf, id).exists()) continue
                out.add(Sticker(id, o.optString("mime", "image/png"), o.optString("kind", "sticker"), o.optLong("ts")))
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun write(context: Context, shelf: Shelf, list: List<Sticker>) {
        val array = JSONArray()
        for (s in list) {
            array.put(JSONObject().put("id", s.id).put("mime", s.mime).put("kind", s.kind).put("ts", s.ts))
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(shelf.key, array.toString()).apply()
    }
}
