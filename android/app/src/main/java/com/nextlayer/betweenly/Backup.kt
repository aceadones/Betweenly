package com.nextlayer.betweenly

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What a backup holds, shown after a backup, a check or a restore. */
class BackupSummary(
    val messages: Int,
    val files: Int,
    val drawings: Int,
    val bytes: Long,
    val createdAt: Long,
    /** Items that could not be read or written and were left out. */
    val skipped: Int = 0,
)

/** Where a backup or restore stands, for the Settings screen. */
sealed class BackupProgress {
    data object Idle : BackupProgress()
    class Working(val label: Int) : BackupProgress()
    class Done(val summary: BackupSummary?, val label: Int) : BackupProgress()
    class Failed(val label: Int, val detail: String = "") : BackupProgress()
}

/**
 * The end-to-end encrypted backup. One file holds this phone's side of the shared history:
 * chat messages and their photos and files, saved drawings, the chat wallpaper and app
 * background, the person's own settings and the pet. It never holds the pairing keys, the
 * location, the app-lock PIN, or the Keystore keys, so a stolen file cannot act as you.
 *
 * The file is sealed on the phone with a key made from 24 recovery words (see [BackupWords]).
 * The words never leave the phone except to the partner, over the existing encrypted chat
 * channel, so either of you can show them again. Where the file is saved (Drive, a PC, a
 * memory stick) is the person's choice through Android's own file picker; this app gets no
 * Google account access and uses no Google library.
 *
 * DATA-FLOW: the only network use is sending the recovery key to my partner, encrypted, in
 * [shareWithPartner]. The backup file itself is written to a place the person chose.
 */
object Backup {
    const val MODE_MANUAL = "manual"
    const val MODE_AUTO = "auto"

    private const val PREFS = "backup"
    private const val KEY = "backup_key"
    private const val MAGIC_VERSION = 1
    private const val MAX_ENTRY = 64L * 1024L * 1024L
    private const val KEEP_AUTO = 3

    private val mutex = Mutex()
    private val progressMut = MutableStateFlow<BackupProgress>(BackupProgress.Idle)
    private val revMut = MutableStateFlow(0)

    /** Where the current job stands. */
    val progress: StateFlow<BackupProgress> = progressMut

    /** Ticks when any backup setting changes, so screens can read again. */
    val changes: StateFlow<Int> = revMut

    fun clearProgress() {
        progressMut.value = BackupProgress.Idle
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun bump() {
        revMut.value = revMut.value + 1
    }

    // ---- settings -------------------------------------------------------------------------

    fun mode(context: Context): String = prefs(context).getString("mode", MODE_MANUAL) ?: MODE_MANUAL

    fun setMode(context: Context, mode: String) {
        prefs(context).edit().putString("mode", if (mode == MODE_AUTO) MODE_AUTO else MODE_MANUAL).apply()
        BackupSchedule.schedule(context)
        bump()
    }

    fun remindersOn(context: Context): Boolean = prefs(context).getBoolean("remind", true)

    fun setRemindersOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("remind", on).apply()
        bump()
    }

    /** Epoch millis of the last good backup made by this phone, or 0. */
    fun lastBackupAt(context: Context): Long = prefs(context).getLong("last_ok", 0L)

    /** When the reminder clock started: the last backup, or the first time the app saw this setting. */
    fun clockStart(context: Context): Long {
        val last = lastBackupAt(context)
        if (last > 0L) return last
        val p = prefs(context)
        var since = p.getLong("since", 0L)
        if (since == 0L) {
            since = System.currentTimeMillis()
            p.edit().putLong("since", since).apply()
        }
        return since
    }

    fun folder(context: Context): Uri? = prefs(context).getString("folder", null)?.let { Uri.parse(it) }

    fun folderName(context: Context): String = prefs(context).getString("folder_name", "") ?: ""

    fun setFolder(context: Context, tree: Uri, name: String) {
        prefs(context).edit().putString("folder", tree.toString()).putString("folder_name", name).apply()
        bump()
    }

    fun clearFolder(context: Context) {
        prefs(context).edit().remove("folder").remove("folder_name").apply()
        bump()
    }

    internal fun remindedAt(context: Context): Int = prefs(context).getInt("reminded", 0)

    internal fun setRemindedAt(context: Context, day: Int) {
        prefs(context).edit().putInt("reminded", day).apply()
    }

    /** True after a restore until the person restarts the app, so looks and settings reload. */
    fun restartNeeded(context: Context): Boolean = prefs(context).getBoolean("restart", false)

    fun clearRestartNeeded(context: Context) {
        prefs(context).edit().putBoolean("restart", false).apply()
    }

    // ---- the key --------------------------------------------------------------------------

    fun hasKey(context: Context): Boolean = key(context) != null

    fun key(context: Context): ByteArray? = Secure.get(context, KEY)?.takeIf { it.size == 32 }

    fun keyCreatedAt(context: Context): Long = prefs(context).getLong("key_at", 0L)

    /** True when the words came from my partner and I have not looked at them yet. */
    fun wordsUnseen(context: Context): Boolean = prefs(context).getBoolean("words_unseen", false)

    fun markWordsSeen(context: Context) {
        prefs(context).edit().putBoolean("words_unseen", false).apply()
        bump()
    }

    /** True when my words were replaced to match my partner's, so the paper copy must be redone. */
    fun wordsReplaced(context: Context): Boolean = prefs(context).getBoolean("words_replaced", false)

    fun clearWordsReplaced(context: Context) {
        prefs(context).edit().putBoolean("words_replaced", false).apply()
        bump()
    }

    /** The 24 words, or null if no key exists yet. */
    fun words(context: Context): List<String>? = key(context)?.let { BackupWords.encode(it) }

    /**
     * Makes the one recovery key for this pair if there is none, and tells my partner.
     * Returns the key.
     */
    fun ensureKey(context: Context): ByteArray {
        key(context)?.let { return it }
        val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
        store(context, fresh, System.currentTimeMillis(), fromPartner = false)
        AppScope.scope.launch { shareWithPartner(context) }
        return fresh
    }

    /** True once the person proved they wrote the words down (or typed them to restore). */
    fun wordsConfirmed(context: Context): Boolean = prefs(context).getBoolean("words_ok", false)

    fun setWordsConfirmed(context: Context) {
        prefs(context).edit().putBoolean("words_ok", true).putBoolean("words_unseen", false).putBoolean("words_replaced", false).apply()
        bump()
    }

    private fun store(context: Context, key: ByteArray, at: Long, fromPartner: Boolean, confirmed: Boolean = false) {
        Secure.put(context, KEY, key)
        prefs(context).edit()
            .putLong("key_at", at)
            .putBoolean("words_ok", confirmed)
            .putBoolean("words_unseen", fromPartner)
            .putString("shared_to", "")
            .apply()
        bump()
    }

    /**
     * Sends the recovery key to my partner (end-to-end encrypted, with the rest of the chat
     * traffic) once per pairing, so they can show the words if I lose mine.
     */
    suspend fun shareWithPartner(context: Context): Boolean {
        val app = context.applicationContext
        val key = key(app) ?: return false
        if (!Store.isPaired(app)) return false
        val inbox = Store.inboxId(app)
        if (prefs(app).getString("shared_to", "") == inbox) return true
        // DATA-FLOW: the recovery key, encrypted, to my partner, plus an empty wake ping.
        val ok = Outbox.send(
            app,
            JSONObject()
                .put("t", "bkkey")
                .put("k", Base64.encodeToString(key, Base64.NO_WRAP))
                .put("at", keyCreatedAt(app)),
            wake = false,
        )
        if (ok) prefs(app).edit().putString("shared_to", inbox).apply()
        return ok
    }

    /** My partner sent their recovery key. The older key wins, so both phones end on one. */
    fun onPartnerKey(context: Context, json: JSONObject) {
        val app = context.applicationContext
        val key = try {
            Base64.decode(json.optString("k"), Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            return
        }
        val at = json.optLong("at", 0L)
        if (key.size != 32 || at <= 0L) return
        val mine = key(app)
        if (mine == null) {
            store(app, key, at, fromPartner = true)
            prefs(app).edit().putString("shared_to", Store.inboxId(app)).apply()
            return
        }
        if (mine.contentEquals(key)) {
            prefs(app).edit().putString("shared_to", Store.inboxId(app)).apply()
            return
        }
        if (at < keyCreatedAt(app)) {
            store(app, key, at, fromPartner = true)
            prefs(app).edit().putBoolean("words_replaced", true).putString("shared_to", Store.inboxId(app)).apply()
        }
    }

    // ---- linking a new phone keeps the shared past ----------------------------------------

    /** True while this phone is linking to a new partner phone and must not erase the history. */
    fun relinking(context: Context): Boolean = prefs(context).getBoolean("relink", false)

    fun setRelinking(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("relink", on).apply()
    }

    // ---- writing a backup -----------------------------------------------------------------

    fun fileName(): String =
        "backup-" + SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date()) + ".dat"

    private class Entries(private val sealer: BackupCrypto.Sealer) {
        private val data = DataOutputStream(sealer)

        fun put(name: String, bytes: ByteArray) {
            data.writeByte(1)
            data.writeUTF(name)
            data.writeLong(bytes.size.toLong())
            data.write(bytes)
        }

        /** Ends the stream. Pads with zeros to a whole number of 1 MiB so the size says little. */
        fun finish() {
            val pad = ((BackupCrypto.CHUNK - ((sealer.written + 5) % BackupCrypto.CHUNK)) % BackupCrypto.CHUNK).toInt()
            data.writeByte(0)
            data.writeInt(pad)
            data.write(ByteArray(pad))
            data.flush()
            sealer.close()
        }
    }

    /** Writes this phone's backup to [out]. [key] is the 32-byte recovery key. */
    private fun write(context: Context, out: OutputStream, key: ByteArray): BackupSummary {
        val app = context.applicationContext
        val sealer = BackupCrypto.Sealer(out, key)
        val entries = Entries(sealer)
        var skipped = 0
        val now = System.currentTimeMillis()

        val all = ChatStore.listAll(app)
        val chat = JSONArray()
        for (m in all) {
            chat.put(
                JSONObject().put("id", m.id).put("ts", m.ts).put("out", m.outgoing)
                    .put("st", m.status).put("j", m.json),
            )
        }
        entries.put(
            "manifest",
            JSONObject().put("v", MAGIC_VERSION).put("at", now).put("app", BuildConfig.VERSION_NAME)
                .put("keyAt", keyCreatedAt(app)).toString().toByteArray(),
        )
        entries.put("chat", chat.toString().toByteArray())
        entries.put("settings", Store.exportSettings(app).toString().toByteArray())
        entries.put("pet", PetStore.exportAll(app).toString().toByteArray())

        var files = 0
        for (id in ChatStore.attachmentIds(app)) {
            try {
                val bytes = ChatStore.readAttachment(app, id)
                if (bytes == null) {
                    skipped++
                } else {
                    entries.put("att/$id", bytes)
                    files++
                }
            } catch (_: OutOfMemoryError) {
                skipped++
            }
        }
        ChatStore.readWallpaper(app)?.let { entries.put("wall", it); files++ }
        try {
            val bg = Store.appBgFile(app)
            if (bg.exists() && bg.length() in 1..3_000_000L) {
                entries.put("appbg", bg.readBytes())
                files++
            }
        } catch (_: Exception) {
            skipped++
        }
        var drawings = 0
        val saved = File(app.filesDir, "drawings/saved")
        for (f in saved.listFiles().orEmpty()) {
            if (!f.isFile || !f.name.endsWith(".png") || f.length() > MAX_ENTRY) continue
            try {
                entries.put("draw/" + f.name, f.readBytes())
                drawings++
            } catch (_: Exception) {
                skipped++
            }
        }
        val total = sealer.written
        entries.finish()
        return BackupSummary(all.size, files, drawings, total, now, skipped)
    }

    /** Manual backup to a file the person picked with the system file picker. */
    suspend fun backupTo(context: Context, uri: Uri): Boolean = guarded(context, R_BACKING) {
        val app = context.applicationContext
        val key = key(app) ?: ensureKey(app)
        try {
            val stream = app.contentResolver.openOutputStream(uri, "w") ?: throw IOException("No file")
            val summary = BufferedOutputStream(stream, 64 * 1024).use { write(app, it, key) }
            done(app, summary)
        } catch (e: Exception) {
            try {
                DocumentsContract.deleteDocument(app.contentResolver, uri)
            } catch (_: Exception) {
            }
            throw e
        }
    }

    /** Automatic backup into the folder the person chose. Keeps the last three files. */
    suspend fun backupToFolder(context: Context): Boolean = guarded(context, R_BACKING) {
        val app = context.applicationContext
        val tree = folder(app) ?: throw IOException("No folder")
        val key = key(app) ?: ensureKey(app)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val doc = DocumentsContract.createDocument(app.contentResolver, parent, "application/octet-stream", fileName())
            ?: throw IOException("Cannot create file")
        try {
            val stream = app.contentResolver.openOutputStream(doc, "w") ?: throw IOException("No file")
            val summary = BufferedOutputStream(stream, 64 * 1024).use { write(app, it, key) }
            done(app, summary)
        } catch (e: Exception) {
            try {
                DocumentsContract.deleteDocument(app.contentResolver, doc)
            } catch (_: Exception) {
            }
            throw e
        }
        prune(app, doc)
    }

    /** Remembers the files made in the folder and deletes the oldest ones beyond [KEEP_AUTO]. */
    private fun prune(app: Context, created: Uri) {
        val p = prefs(app)
        val list = (p.getString("auto_files", "") ?: "").split("\n").filter { it.isNotBlank() }.toMutableList()
        list.add(created.toString())
        while (list.size > KEEP_AUTO) {
            val old = list.removeAt(0)
            try {
                DocumentsContract.deleteDocument(app.contentResolver, Uri.parse(old))
            } catch (_: Exception) {
                // Already gone or not ours any more. Not an error.
            }
        }
        p.edit().putString("auto_files", list.joinToString("\n")).apply()
    }

    private fun done(app: Context, summary: BackupSummary) {
        prefs(app).edit().putLong("last_ok", summary.createdAt).putInt("reminded", 0).apply()
        progressMut.value = BackupProgress.Done(summary, R_DONE_BACKUP)
        bump()
    }

    // ---- reading a backup -----------------------------------------------------------------

    private class Reader(stream: InputStream, key: ByteArray) {
        private val data = DataInputStream(BackupCrypto.Opener(stream, key))
        private val sink = ByteArray(16 * 1024)

        private fun skip(n: Long) {
            var left = n
            while (left > 0) {
                val r = data.read(sink, 0, minOf(left, sink.size.toLong()).toInt())
                if (r < 0) throw BackupException("The file ends too early")
                left -= r
            }
        }

        /** One entry: its name, its size, and its bytes when [want] says so. Null at the end marker. */
        class Entry(val name: String, val size: Long, val bytes: ByteArray?)

        /** Next entry, or null at the end marker (after checking the rest is padding and the file ends). */
        fun next(want: (String) -> Boolean): Entry? {
            val kind = data.readUnsignedByte()
            if (kind == 0) {
                val pad = data.readInt()
                if (pad < 0 || pad > BackupCrypto.CHUNK) throw BackupException("The file is damaged")
                skip(pad.toLong())
                if (data.read() >= 0) throw BackupException("The file is damaged")
                return null
            }
            if (kind != 1) throw BackupException("The file is damaged")
            val name = data.readUTF()
            val len = data.readLong()
            if (len < 0 || len > MAX_ENTRY * 4) throw BackupException("The file is damaged")
            if (!want(name)) {
                skip(len)
                return Entry(name, len, null)
            }
            val bytes = ByteArray(len.toInt())
            data.readFully(bytes)
            return Entry(name, len, bytes)
        }
    }

    private fun readSummary(stream: InputStream, key: ByteArray): BackupSummary {
        val reader = Reader(stream, key)
        var manifest: JSONObject? = null
        var messages = 0
        var files = 0
        var drawings = 0
        var size = 0L
        while (true) {
            val entry = try {
                reader.next { it == "manifest" || it == "chat" }
            } catch (e: java.io.EOFException) {
                throw BackupException("The file ends too early")
            } ?: break
            val name = entry.name
            val bytes = entry.bytes
            size += entry.size
            when {
                name == "manifest" -> manifest = JSONObject(String(bytes!!))
                name == "chat" -> messages = JSONArray(String(bytes!!)).length()
                name.startsWith("att/") || name == "wall" || name == "appbg" -> files++
                name.startsWith("draw/") -> drawings++
            }
        }
        val m = manifest ?: throw BackupException("This is not a Betweenly backup")
        if (m.optInt("v", 0) > MAGIC_VERSION) throw BackupException("This backup is from a newer version of the app")
        return BackupSummary(messages, files, drawings, size, m.optLong("at", 0L))
    }

    /** Opens the file and checks every byte, without changing anything on the phone. */
    suspend fun verify(context: Context, uri: Uri, key: ByteArray): Boolean = guarded(context, R_CHECKING) {
        val app = context.applicationContext
        val stream = app.contentResolver.openInputStream(uri) ?: throw IOException("No file")
        val summary = stream.use { readSummary(it, key) }
        progressMut.value = BackupProgress.Done(summary, R_DONE_CHECK)
    }

    /** Opens the file and checks every byte, then merges its contents into this phone. */
    suspend fun restore(context: Context, uri: Uri, key: ByteArray): Boolean = guarded(context, R_RESTORING) {
        val app = context.applicationContext
        if (!Store.isPaired(app)) throw IOException("Pair first")
        // First pass: nothing is written until the whole file has been authenticated.
        val check = app.contentResolver.openInputStream(uri) ?: throw IOException("No file")
        val summary = check.use { readSummary(it, key) }
        var skipped = 0
        var keyAt = 0L
        app.contentResolver.openInputStream(uri)!!.use { stream ->
            val reader = Reader(stream, key)
            while (true) {
                val entry = try {
                    reader.next { true }
                } catch (e: java.io.EOFException) {
                    throw BackupException("The file ends too early")
                } ?: break
                val name = entry.name
                val bytes = entry.bytes
                try {
                    when {
                        name == "manifest" -> keyAt = JSONObject(String(bytes!!)).optLong("keyAt", 0L)
                        name == "chat" -> importChat(app, JSONArray(String(bytes!!)))
                        name == "settings" -> Store.importSettings(app, JSONObject(String(bytes!!)))
                        name == "pet" -> PetStore.importAll(app, JSONObject(String(bytes!!)))
                        name.startsWith("att/") -> {
                            val id = name.removePrefix("att/")
                            if (!ChatStore.hasAttachment(app, id) && !ChatStore.writeAttachment(app, id, bytes!!)) skipped++
                        }
                        name == "wall" -> if (!ChatStore.saveWallpaper(app, bytes!!)) skipped++
                        name == "appbg" -> if (!Store.setAppBgPhoto(app, bytes!!)) skipped++
                        name.startsWith("draw/") -> if (!importDrawing(app, name.removePrefix("draw/"), bytes!!)) skipped++
                    }
                } catch (_: Exception) {
                    skipped++
                }
            }
        }
        if (!hasKey(app)) {
            store(app, key, if (keyAt > 0L) keyAt else System.currentTimeMillis(), fromPartner = false, confirmed = true)
            shareWithPartner(app)
        }
        prefs(app).edit().putBoolean("restart", true).apply()
        progressMut.value = BackupProgress.Done(
            BackupSummary(summary.messages, summary.files, summary.drawings, summary.bytes, summary.createdAt, skipped),
            R_DONE_RESTORE,
        )
        bump()
    }

    private fun importChat(app: Context, rows: JSONArray) {
        for (i in 0 until rows.length()) {
            val r = rows.optJSONObject(i) ?: continue
            val id = r.optString("id")
            val json = r.optJSONObject("j") ?: continue
            val outgoing = r.optBoolean("out")
            // A message that was still sending when the backup was made is not retried.
            val status = r.optString("st").let { if (it == ChatStore.SENDING) ChatStore.SENT else it }
            ChatStore.insert(app, ChatMessage(id, r.optLong("ts"), outgoing, status, json))
        }
    }

    private fun importDrawing(app: Context, name: String, bytes: ByteArray): Boolean {
        // Only plain "<millis>.png" names: nothing in the file can point outside the folder.
        if (!Regex("\\d{1,20}\\.png").matches(name) || !DrawStore.isPng(bytes)) return false
        val dir = File(app.filesDir, "drawings/saved")
        dir.mkdirs()
        val dest = File(dir, name)
        if (dest.exists()) return true
        val tmp = File(dir, "$name.part")
        return try {
            tmp.writeBytes(bytes)
            tmp.renameTo(dest)
        } catch (_: Exception) {
            tmp.delete()
            false
        }
    }

    // ---- plumbing -------------------------------------------------------------------------

    private suspend fun guarded(context: Context, working: Int, block: suspend () -> Unit): Boolean {
        if (!mutex.tryLock()) return false
        return try {
            progressMut.value = BackupProgress.Working(working)
            withContext(Dispatchers.IO) { block() }
            true
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            progressMut.value = BackupProgress.Idle
            throw e
        } catch (e: BackupException) {
            progressMut.value = BackupProgress.Failed(R_FAIL_OPEN, e.message ?: "")
            false
        } catch (e: Exception) {
            progressMut.value = BackupProgress.Failed(R_FAIL_IO, e.message ?: "")
            false
        } finally {
            mutex.unlock()
        }
    }

    // Resource ids are set by the UI layer's strings; kept here as plain ints so this file stays logic only.
    private val R_BACKING get() = R.string.backup_working_backup
    private val R_CHECKING get() = R.string.backup_working_check
    private val R_RESTORING get() = R.string.backup_working_restore
    private val R_DONE_BACKUP get() = R.string.backup_done_backup
    private val R_DONE_CHECK get() = R.string.backup_done_check
    private val R_DONE_RESTORE get() = R.string.backup_done_restore
    private val R_FAIL_OPEN get() = R.string.backup_fail_open
    private val R_FAIL_IO get() = R.string.backup_fail_io
}
