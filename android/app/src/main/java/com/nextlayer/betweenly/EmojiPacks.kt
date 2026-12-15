package com.nextlayer.betweenly

import android.content.Context
import android.graphics.Typeface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Optional emoji looks you can download and delete. The phone's own emoji stay the default.
 *
 * Only free-to-share sets are offered. Apple's (iPhone) and Messenger's emoji are copyrighted and cannot be
 * downloaded or bundled by an app, so they are not here.
 *
 * Each set is a colour emoji font file. It is downloaded only when you tap Download, checked against a fixed
 * SHA-256 (a changed or corrupted file is thrown away), and saved in the app's private storage. Chat text,
 * big single emoji and reactions are then drawn with it. Delete removes the file.
 *
 * DATA-FLOW: Download makes one HTTPS request to GitHub for a public file. No account, no ids, nothing about you
 * is sent. Nothing else leaves the phone. The chosen set is a private preference.
 */
object EmojiPacks {
    data class Pack(
        val id: String,
        val name: String,
        val blurb: String,
        val licence: String,
        val url: String,
        val sha256: String,
        val bytes: Long,
    )

    val packs = listOf(
        Pack(
            id = "openmoji",
            name = "OpenMoji",
            blurb = "Friendly, flat and outlined",
            licence = "OpenMoji, CC BY-SA 4.0",
            url = "https://raw.githubusercontent.com/hfg-gmuend/openmoji/17.0.0/font/OpenMoji-color-cbdt/OpenMoji-color-cbdt.ttf",
            sha256 = "a541ac344a05bf1aa12585790c86bb2a40649940866d317d492f944bbf139795",
            bytes = 6_696_312L,
        ),
        Pack(
            id = "blob",
            name = "Blob",
            blurb = "The classic round Android blobs",
            licence = "Blobmoji, Apache 2.0",
            url = "https://github.com/C1710/blobmoji/releases/download/v15.0/Blobmoji.ttf",
            sha256 = "dcc3d6675036ba9b35ef574d2221532770b5bd9886cba23c645ef46947eb78f9",
            bytes = 12_877_044L,
        ),
    )

    private const val PREFS = "emoji_packs"
    private val chosenMut = MutableStateFlow("system")
    private val revMut = MutableStateFlow(0)
    private val progressMut = MutableStateFlow<Map<String, Float>>(emptyMap())
    private val failedMut = MutableStateFlow<Set<String>>(emptySet())

    /** The id in use: "system" or a pack id. */
    val chosen: StateFlow<String> = chosenMut.asStateFlow()

    /** Bumps whenever something is downloaded, deleted or chosen, so screens redraw. */
    val revision: StateFlow<Int> = revMut.asStateFlow()

    /** 0..1 per pack while it downloads. */
    val progress: StateFlow<Map<String, Float>> = progressMut.asStateFlow()
    val failed: StateFlow<Set<String>> = failedMut.asStateFlow()

    @Volatile private var loaded = false
    private val faces = HashMap<String, Typeface>()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val id = prefs(context).getString("chosen", "system") ?: "system"
            chosenMut.value = if (id != "system" && isDownloaded(context, id)) id else "system"
            loaded = true
        }
    }

    private fun file(context: Context, id: String) =
        File(File(context.applicationContext.filesDir, "emoji"), "$id.ttf")

    fun isDownloaded(context: Context, id: String): Boolean = file(context, id).let { it.isFile && it.length() > 0 }

    /** The typeface to draw emoji with, or null to use the phone's own. */
    fun typeface(context: Context): Typeface? {
        init(context)
        val id = chosenMut.value
        if (id == "system") return null
        synchronized(faces) {
            faces[id]?.let { return it }
            val f = file(context, id)
            if (!f.isFile) return null
            return try {
                Typeface.createFromFile(f).also { faces[id] = it }
            } catch (_: Exception) {
                null
            }
        }
    }

    /** The typeface of one downloaded pack, for previews. Null if it is not downloaded. */
    fun typefaceFor(context: Context, id: String): Typeface? {
        synchronized(faces) {
            faces[id]?.let { return it }
            val f = file(context, id)
            if (!f.isFile) return null
            return try {
                Typeface.createFromFile(f).also { faces[id] = it }
            } catch (_: Exception) {
                null
            }
        }
    }

    fun choose(context: Context, id: String) {
        init(context)
        if (id != "system" && !isDownloaded(context, id)) return
        prefs(context).edit().putString("chosen", id).apply()
        chosenMut.value = id
        revMut.value = revMut.value + 1
    }

    fun delete(context: Context, id: String) {
        init(context)
        runCatching { file(context, id).delete() }
        synchronized(faces) { faces.remove(id) }
        if (chosenMut.value == id) {
            prefs(context).edit().putString("chosen", "system").apply()
            chosenMut.value = "system"
        }
        revMut.value = revMut.value + 1
    }

    /** Downloads and checks a pack. True when it is saved. Runs on the IO dispatcher. */
    suspend fun download(context: Context, pack: Pack): Boolean = withContext(Dispatchers.IO) {
        init(context)
        if (progressMut.value.containsKey(pack.id)) return@withContext false
        progressMut.value = progressMut.value + (pack.id to 0f)
        failedMut.value = failedMut.value - pack.id
        val dir = File(context.applicationContext.filesDir, "emoji")
        val temp = File(dir, "${pack.id}.part")
        var ok = false
        try {
            if (!dir.exists() && !dir.mkdirs()) return@withContext false
            val conn = (URL(pack.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = true
            }
            if (conn.responseCode != 200) return@withContext false
            val digest = MessageDigest.getInstance("SHA-256")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: pack.bytes
            var got = 0L
            conn.inputStream.use { input ->
                temp.outputStream().use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        got += n
                        if (got > pack.bytes * 2) return@withContext false
                        progressMut.value = progressMut.value + (pack.id to (got.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            if (hex == pack.sha256) {
                val dest = file(context, pack.id)
                if (dest.exists()) dest.delete()
                ok = temp.renameTo(dest)
            }
        } catch (_: Exception) {
            ok = false
        } finally {
            if (!ok) runCatching { temp.delete() }
            progressMut.value = progressMut.value - pack.id
            if (!ok) failedMut.value = failedMut.value + pack.id
            revMut.value = revMut.value + 1
        }
        ok
    }
}
