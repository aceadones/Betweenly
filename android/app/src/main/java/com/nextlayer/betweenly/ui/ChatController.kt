package com.nextlayer.betweenly.ui

import android.content.Context
import android.net.Uri
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.ChatGallery
import com.nextlayer.betweenly.ChatMessage
import com.nextlayer.betweenly.ChatStore
import com.nextlayer.betweenly.FileTransfer
import com.nextlayer.betweenly.LinkPreview
import com.nextlayer.betweenly.Msg
import com.nextlayer.betweenly.Outbox
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64
import kotlin.coroutines.cancellation.CancellationException

/**
 * Sends chat messages. The in-app camera calls [stageCapture]; the chat screen
 * shows a preview and then [sendDrafts]. [sendMedia] still sends immediately
 * for a caller that already confirmed. The context is the one [ChatScreen]
 * installed before the camera opened.
 *
 * DATA-FLOW: text, link cards, reactions, unsends, and attachment pointers
 * (file id + key) leave through [Outbox.send]. File bytes leave through
 * [FileTransfer]. Link pages are fetched only on this phone; see [LinkPreview].
 * Shared wallpaper is sent by [ChatWallpaperSync], not here.
 */
/** One item waiting in the send preview. Bytes win over [uri] when both are set. */
class OutgoingDraft(
    val uri: Uri?,
    val bytes: ByteArray?,
    val mime: String,
    val name: String,
    val video: Boolean,
    val asFile: Boolean,
    val kind: String? = null,
)

/** A camera photo or video held until the chat preview sends or drops it. */
class StagedCapture(val uri: Uri, val video: Boolean)

object ChatController {
    /**
     * Messages I just sent that are not in the database yet. The chat shows them at once, so the
     * bubble appears the moment Send is tapped; the save and the network run in the background.
     */
    /** When this phone last sent a message. The chat polls fast for a while after, so the second tick arrives quickly. */
    @Volatile var lastSentAt = 0L

    private val optimisticMut = kotlinx.coroutines.flow.MutableStateFlow<List<ChatMessage>>(emptyList())
    val optimistic: kotlinx.coroutines.flow.StateFlow<List<ChatMessage>> = optimisticMut

    fun dropOptimistic(ids: Set<String>) {
        if (ids.isEmpty()) return
        optimisticMut.value = optimisticMut.value.filter { it.id !in ids }
    }

    private val notesMut = MutableSharedFlow<Int>(extraBufferCapacity = 8)

    /** String resource ids for short failures (too large, could not read, could not send). */
    val notes: SharedFlow<Int> = notesMut

    @Volatile
    private var app: Context? = null

    /** Ids this phone has unsent. An in-flight send of the original must not go out. */
    private val suppressed = LinkedHashSet<String>()

    fun install(context: Context) {
        app = context.applicationContext
    }

    private val replyLock = Any()

    @Volatile
    private var armedReply: String? = null

    /** Quote this message on the next send. Used when the chat screen is covered by the camera. */
    fun armReply(id: String?) {
        synchronized(replyLock) {
            armedReply = id?.let { ChatStore.normalizeId(it) }
        }
    }

    fun peekReply(): String? = synchronized(replyLock) { armedReply }

    private val stageLock = Any()
    private val staged = ArrayDeque<StagedCapture>()

    /** Camera confirmed a clip. The chat screen turns this into a preview, not a send. */
    fun stageCapture(uri: Uri, video: Boolean) {
        synchronized(stageLock) {
            staged.add(StagedCapture(uri, video))
            while (staged.size > 6) staged.removeFirst()
        }
    }

    fun consumeCaptures(): List<StagedCapture> = synchronized(stageLock) {
        val copy = staged.toList()
        staged.clear()
        copy
    }

    private var heldDrafts: List<ChatDraft> = emptyList()
    private var heldCaption: String = ""
    private var heldIndex: Int = 0

    /**
     * The camera route replaces the chat screen, so an open preview is kept
     * here until the chat comes back. Not written to disk.
     */
    fun holdPreview(drafts: List<ChatDraft>, caption: String, index: Int) {
        heldDrafts = drafts
        heldCaption = caption
        heldIndex = index
    }

    fun takePreview(): Triple<List<ChatDraft>, String, Int> {
        val out = Triple(heldDrafts, heldCaption, heldIndex)
        heldDrafts = emptyList()
        heldCaption = ""
        heldIndex = 0
        return out
    }

    /**
     * The id to put in `"re"`. An explicit id wins. Otherwise the armed reply
     * is used. Either way the armed reply is cleared so the next send is plain.
     */
    private fun resolveReply(explicit: String?): String? = synchronized(replyLock) {
        val chosen = ChatStore.normalizeId(explicit ?: "") ?: armedReply?.let { ChatStore.normalizeId(it) }
        armedReply = null
        chosen
    }

    /** Camera result. Requires [install] (ChatScreen does this as soon as it is shown). */
    fun sendMedia(uri: Uri, isVideo: Boolean) {
        val context = app ?: return
        sendMedia(context, uri, isVideo, replyId = null)
    }

    fun sendMedia(context: Context, uri: Uri, isVideo: Boolean, replyId: String? = null, caption: String = "") {
        install(context)
        val reply = resolveReply(replyId)
        AppScope.scope.launch {
            val placeholder = if (isVideo) null else placeholderFor(context, uri, reply, caption)
            val result = try {
                ChatMedia.fromUri(context, uri, asVideo = isVideo, asFile = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                MediaResult.Failed
            }
            deliver(context, result, reply, caption, placeholder)
        }
    }

    /**
     * Shows a photo bubble at once, with a small preview, while the full photo is still being
     * resized and encrypted. Returns the id and time the real message will reuse, or null for
     * anything that is not a plain still image.
     */
    private fun placeholderFor(context: Context, uri: Uri, reply: String?, caption: String): Pair<String, Long>? {
        if (!Store.isPaired(context)) return null
        try {
            val mime = context.contentResolver.getType(uri).orEmpty()
            if (!mime.startsWith("image/") || mime == "image/gif") return null
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val orientation = try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    android.media.ExifInterface(input).getAttributeInt(
                        android.media.ExifInterface.TAG_ORIENTATION,
                        android.media.ExifInterface.ORIENTATION_NORMAL,
                    )
                } ?: android.media.ExifInterface.ORIENTATION_NORMAL
            } catch (_: Exception) {
                android.media.ExifInterface.ORIENTATION_NORMAL
            }
            val turn = when (orientation) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                else -> 0f
            }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 240) sample *= 2
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            val small = context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) } ?: return null
            val shown = if (turn == 0f) small else {
                val m = android.graphics.Matrix().apply { postRotate(turn) }
                android.graphics.Bitmap.createBitmap(small, 0, 0, small.width, small.height, m, true)
            }
            val out = java.io.ByteArrayOutputStream()
            shown.compress(android.graphics.Bitmap.CompressFormat.JPEG, 60, out)
            val thumb = android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
            val w = shown.width
            val h = shown.height
            val id = ChatStore.newId()
            val ts = System.currentTimeMillis()
            lastSentAt = ts
            val json = JSONObject()
                .put("t", "att").put("id", id).put("ts", ts).put("kind", "photo").put("mime", "image/jpeg")
                .put("name", "photo.jpg").put("size", 0).put("fid", "").put("key", "")
                .put("w", w).put("h", h).put("thumb", thumb).put("text", "")
            putCaption(json, "photo", caption)
            putReply(json, reply)
            optimisticMut.value = optimisticMut.value + ChatMessage(id, ts, outgoing = true, status = ChatStore.SENDING, json = json)
            return id to ts
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        } catch (_: OutOfMemoryError) {
            return null
        }
    }

    /** Gallery image or video. [replyId] is quoted on the attachment when it is a real message id. */
    fun sendPicked(context: Context, uri: Uri, replyId: String? = null, caption: String = "") {
        install(context)
        val mime = try {
            context.contentResolver.getType(uri).orEmpty()
        } catch (_: Exception) {
            ""
        }
        sendMedia(context, uri, isVideo = mime.startsWith("video/"), replyId = replyId, caption = caption)
    }

    /** Any file, sent as-is up to 20 MB. */
    fun sendDocument(context: Context, uri: Uri, replyId: String? = null, caption: String = "") {
        install(context)
        val reply = resolveReply(replyId)
        AppScope.scope.launch {
            val result = try {
                ChatMedia.fromUri(context, uri, asVideo = false, asFile = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                MediaResult.Failed
            }
            deliver(context, result, reply, caption)
        }
    }

    /** Keyboard sticker, GIF, or image. [bytes] are the original file bytes. */
    fun sendRich(context: Context, bytes: ByteArray, mime: String, replyId: String? = null, caption: String = "") {
        install(context)
        val reply = resolveReply(replyId)
        AppScope.scope.launch {
            val result = try {
                ChatMedia.fromBytes(bytes, mime)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                MediaResult.Failed
            }
            deliver(context, result, reply, caption)
        }
    }

    /**
     * Preview sheet. Items go out one after another. The caption rides on the
     * last item. The reply quote rides on the first.
     */
    fun sendDrafts(context: Context, drafts: List<OutgoingDraft>, caption: String, replyId: String?) {
        if (drafts.isEmpty()) return
        install(context)
        val reply = resolveReply(replyId)
        AppScope.scope.launch {
            drafts.forEachIndexed { index, draft ->
                val cap = if (index == drafts.lastIndex) caption else ""
                val quoted = if (index == 0) reply else null
                val placeholder = if (draft.bytes == null && draft.uri != null && !draft.asFile && !draft.video) placeholderFor(context, draft.uri, quoted, cap) else null
                val result = try {
                    when {
                        draft.bytes != null && (draft.kind == "gif" || draft.kind == "sticker") -> ChatMedia.asAttachment(
                            draft.bytes,
                            draft.mime.ifBlank { if (draft.kind == "gif") "image/gif" else "image/png" },
                            draft.kind,
                            draft.name.ifBlank { if (draft.kind == "gif") "animation.gif" else "sticker.png" },
                        )
                        draft.bytes != null && draft.asFile -> ChatMedia.asAttachment(
                            draft.bytes,
                            draft.mime.ifBlank { "application/octet-stream" },
                            "file",
                            draft.name.ifBlank { "file" },
                        )
                        draft.bytes != null -> ChatMedia.fromBytes(draft.bytes, draft.mime)
                        draft.uri != null && draft.asFile -> ChatMedia.fromUri(context, draft.uri, asVideo = false, asFile = true)
                        draft.uri != null -> ChatMedia.fromUri(context, draft.uri, asVideo = draft.video, asFile = false)
                        else -> MediaResult.Failed
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    MediaResult.Failed
                }
                deliver(context, result, quoted, cap, placeholder)
            }
        }
    }

    /** GIF, sticker, or other bytes that must keep [kind]. */
    fun sendKind(
        context: Context,
        bytes: ByteArray,
        mime: String,
        kind: String,
        name: String,
        replyId: String? = null,
        durationMs: Int = 0,
        wave: String = "",
    ) {
        install(context)
        val reply = resolveReply(replyId)
        AppScope.scope.launch {
            val result = try {
                ChatMedia.asAttachment(bytes, mime, kind, name, durationMs, wave)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                MediaResult.Failed
            }
            deliver(context, result, reply, "")
        }
    }

    /**
     * A sticker that still has to be downloaded. The bubble shows at once with the small preview and the
     * panel can close; the real (animated) file is fetched in the background and then sent.
     */
    fun sendDeferred(context: Context, preview: ByteArray?, kind: String, replyId: String?, load: suspend () -> ByteArray?) {
        install(context)
        val reply = resolveReply(replyId)
        AppScope.scope.launch {
            val placeholder = placeholderFromPreview(context, preview, kind, reply)
            val bytes = try {
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (bytes == null) {
                placeholder?.let { dropOptimistic(setOf(it.first)) }
                note(R.string.chat_attach_failed)
                return@launch
            }
            val mime = com.nextlayer.betweenly.ui.sniffImageMime(bytes)
            val ext = if (mime == "image/webp") "webp" else if (mime == "image/gif") "gif" else "png"
            val result = try {
                ChatMedia.asAttachment(bytes, mime, kind, "$kind.$ext")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                MediaResult.Failed
            }
            deliver(context, result, reply, "", placeholder)
        }
    }

    private fun placeholderFromPreview(context: Context, preview: ByteArray?, kind: String, reply: String?): Pair<String, Long>? {
        if (preview == null || !Store.isPaired(context)) return null
        return try {
            val bmp = android.graphics.BitmapFactory.decodeByteArray(preview, 0, preview.size) ?: return null
            val k = 160f / maxOf(bmp.width, bmp.height)
            val small = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true) else bmp
            val out = java.io.ByteArrayOutputStream()
            small.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            val id = ChatStore.newId()
            val ts = System.currentTimeMillis()
            lastSentAt = ts
            val json = JSONObject()
                .put("t", "att").put("id", id).put("ts", ts).put("kind", kind).put("mime", "image/png")
                .put("name", "$kind.png").put("size", 0).put("fid", "").put("key", "")
                .put("w", bmp.width).put("h", bmp.height)
                .put("thumb", android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)).put("text", "")
            putReply(json, reply)
            optimisticMut.value = optimisticMut.value + ChatMessage(id, ts, outgoing = true, status = ChatStore.SENDING, json = json)
            id to ts
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** A saved drawing. Resized like any other photo. */
    fun sendLocalImage(context: Context, bytes: ByteArray, mime: String, replyId: String? = null) {
        sendRich(context, bytes, mime, replyId, caption = "")
    }

    fun sendVoice(context: Context, bytes: ByteArray, durationMs: Int, wave: String, replyId: String? = null) {
        sendKind(context, bytes, "audio/mp4", "voice", "voice.m4a", replyId, durationMs, wave)
    }

    /** True once the message is queued. The field should be cleared only after that. */
    fun sendText(context: Context, raw: String, replyId: String? = null): Boolean {
        install(context)
        val text = raw.trim().take(10_000)
        if (text.isEmpty() || !Store.isPaired(context)) return false
        val reply = resolveReply(replyId)
        val url = LinkPreview.firstHttpsUrl(text)
        val id = ChatStore.newId()
        val ts = System.currentTimeMillis()
        val shown = JSONObject().put("t", if (url == null) "chat" else "link").put("id", id).put("ts", ts).put("text", text)
        if (url != null) shown.put("url", url).put("title", "").put("desc", "").put("img", "")
        putReply(shown, reply)
        lastSentAt = System.currentTimeMillis()
        optimisticMut.value = optimisticMut.value + ChatMessage(id, ts, outgoing = true, status = ChatStore.SENDING, json = shown)
        AppScope.scope.launch {
            try {
                if (!Store.isPaired(context)) { dropOptimistic(setOf(id)); return@launch }
                if (url == null) {
                    sendChat(context, text, reply, id, ts)
                } else {
                    sendLink(context, text, url, reply, id, ts)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                note(R.string.chat_send_failed)
            }
        }
        return true
    }

    /**
     * Sends a game invite or a Meet invite: a plain "chat" message whose [text] is readable on any
     * version, plus one extra field ([extraKey] "inv" = game key, or "meet" = link) that newer
     * versions draw as a card. No link preview is ever fetched. DATA-FLOW: sealed like any chat.
     */
    fun sendInvite(context: Context, text: String, extraKey: String, extraValue: String): Boolean {
        install(context)
        if (text.isBlank() || !Store.isPaired(context)) return false
        val reply = resolveReply(null)
        val id = ChatStore.newId()
        val ts = System.currentTimeMillis()
        val shown = JSONObject().put("t", "chat").put("id", id).put("ts", ts).put("text", text).put(extraKey, extraValue)
        putReply(shown, reply)
        lastSentAt = System.currentTimeMillis()
        optimisticMut.value = optimisticMut.value + ChatMessage(id, ts, outgoing = true, status = ChatStore.SENDING, json = shown)
        AppScope.scope.launch {
            try {
                if (!Store.isPaired(context)) { dropOptimistic(setOf(id)); return@launch }
                sendChat(context, text, reply, id, ts, extraKey to extraValue)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                note(R.string.chat_send_failed)
            }
        }
        return true
    }

    /**
     * Sends a typed reply from the notification's Reply button and waits until it is on its way, so a
     * background receiver can finish safely. True when it was sent. DATA-FLOW: same as [sendText].
     */
    suspend fun sendTextNow(context: Context, raw: String): Boolean {
        install(context)
        val text = raw.trim().take(10_000)
        if (text.isEmpty() || !Store.isPaired(context)) return false
        val url = LinkPreview.firstHttpsUrl(text)
        return try {
            if (url == null) sendChat(context, text, null) else sendLink(context, text, url, null)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    fun retry(context: Context, id: String) {
        install(context)
        AppScope.scope.launch {
            try {
                val message = ChatStore.get(context, id) ?: return@launch
                if (!message.outgoing) return@launch
                if (message.json.optString("t") == "gone" || skipSend(context, id)) return@launch
                ChatStore.setStatus(context, id, ChatStore.SENDING)
                val json = message.json
                if (json.optString("t") == "att" && json.optString("fid").length != 32) {
                    val plain = ChatStore.readAttachment(context, id)
                    if (plain == null) {
                        ChatStore.setStatus(context, id, ChatStore.FAILED)
                        note(R.string.chat_send_failed)
                        return@launch
                    }
                    val uploaded = FileTransfer.upload(context, plain)
                    if (uploaded == null) {
                        ChatStore.setStatus(context, id, ChatStore.FAILED)
                        note(R.string.chat_send_failed)
                        return@launch
                    }
                    json.put("fid", uploaded.first)
                    json.put("key", uploaded.second)
                    json.put("size", plain.size)
                }
                if (skipSend(context, id)) return@launch
                if (!fit(json)) {
                    if (skipSend(context, id)) return@launch
                    ChatStore.setStatus(context, id, ChatStore.FAILED)
                    note(R.string.chat_send_failed)
                    return@launch
                }
                if (!ChatStore.updateJson(context, id, json)) {
                    if (skipSend(context, id)) return@launch
                    ChatStore.setStatus(context, id, ChatStore.FAILED)
                    note(R.string.chat_send_failed)
                    return@launch
                }
                if (skipSend(context, id)) return@launch
                val ok = transmit(context, json)
                if (skipSend(context, id)) return@launch
                ChatStore.setStatus(context, id, if (ok) ChatStore.SENT else ChatStore.FAILED)
                if (!ok) note(R.string.chat_send_failed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (skipSend(context, id)) return@launch
                ChatStore.setStatus(context, id, ChatStore.FAILED)
                note(R.string.chat_send_failed)
            }
        }
    }

    fun delete(context: Context, id: String) {
        AppScope.scope.launch {
            try {
                ChatStore.delete(context, id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The row may already be gone.
            }
        }
    }

    /** Posts a photo to the shared photo frame. It is an encrypted attachment flagged `fr`, hidden from the chat. */
    fun sendFramePhoto(context: Context, uri: android.net.Uri, caption: String) {
        install(context)
        if (!Store.isPaired(context)) return
        val cap = caption.trim().take(500)
        AppScope.scope.launch {
            try {
                val result = ChatMedia.fromUri(context, uri, asVideo = false, asFile = false)
                when (result) {
                    is MediaResult.Ok -> if (result.prepared.kind == "photo") {
                        sendPrepared(context, result.prepared, null, cap, frame = true)
                    } else {
                        note(R.string.chat_attach_failed)
                    }
                    is MediaResult.TooLarge -> note(R.string.chat_too_large)
                    is MediaResult.Failed -> note(R.string.chat_attach_failed)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                note(R.string.chat_attach_failed)
            }
        }
    }

    /** A comment on a frame photo, or a reply to a comment when [parentId] is set. DATA-FLOW: encrypted text, to the partner via the relay. */
    fun sendComment(context: Context, postId: String, parentId: String?, raw: String) {
        install(context)
        val text = raw.trim().take(500)
        val post = ChatStore.normalizeId(postId) ?: return
        if (text.isEmpty() || !Store.isPaired(context)) return
        AppScope.scope.launch {
            try {
                val id = ChatStore.newId()
                val ts = System.currentTimeMillis()
                val json = JSONObject().put("t", "fcom").put("id", id).put("ts", ts).put("p", post).put("text", text)
                parentId?.let { ChatStore.normalizeId(it) }?.let { json.put("r", it) }
                if (!fit(json)) return@launch
                if (!ChatStore.insert(context, ChatMessage(id, ts, outgoing = true, status = ChatStore.SENDING, json = json))) return@launch
                val ok = transmit(context, json)
                ChatStore.setStatus(context, id, if (ok) ChatStore.SENT else ChatStore.FAILED)
                if (!ok) note(R.string.chat_send_failed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                note(R.string.chat_send_failed)
            }
        }
    }

    /** A sticker left under a Moments photo: a small picture (base64) in a comment record. */
    fun sendStickerComment(context: Context, postId: String, parentId: String?, imgB64: String) {
        install(context)
        val post = ChatStore.normalizeId(postId) ?: return
        if (imgB64.isEmpty() || !Store.isPaired(context)) return
        AppScope.scope.launch {
            try {
                val id = ChatStore.newId()
                val ts = System.currentTimeMillis()
                val json = JSONObject().put("t", "fcom").put("id", id).put("ts", ts).put("p", post).put("text", "").put("img", imgB64)
                parentId?.let { ChatStore.normalizeId(it) }?.let { json.put("r", it) }
                if (!fit(json)) { note(R.string.chat_attach_failed); return@launch }
                if (!ChatStore.insert(context, ChatMessage(id, ts, outgoing = true, status = ChatStore.SENDING, json = json))) return@launch
                // DATA-FLOW: a small sticker picture (up to ~48 KB) as a comment, encrypted, to my partner.
                val ok = transmit(context, json)
                ChatStore.setStatus(context, id, if (ok) ChatStore.SENT else ChatStore.FAILED)
                if (!ok) note(R.string.chat_send_failed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                note(R.string.chat_send_failed)
            }
        }
    }

    /** Hides a Moments post of mine from the feed on both phones, or brings it back. Only my own posts. */
    fun setArchived(context: Context, id: String, on: Boolean) {
        val safe = ChatStore.normalizeId(id) ?: return
        install(context)
        AppScope.scope.launch {
            try {
                val message = ChatStore.get(context, safe) ?: return@launch
                if (!message.outgoing) return@launch
                if (!ChatStore.setFlag(context, safe, "arch", if (on) 1 else 0)) return@launch
                // DATA-FLOW: the post id and one flag (archived or not), encrypted, to my partner.
                val json = JSONObject().put("t", "farch").put("id", safe).put("a", if (on) 1 else 0)
                if (!transmit(context, json)) note(R.string.chat_send_failed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                note(R.string.chat_send_failed)
            }
        }
    }

    fun react(context: Context, id: String, emoji: String) {
        val clean = emoji.trim().filter { it >= ' ' }.take(16)
        val safe = ChatStore.normalizeId(id) ?: return
        if (clean.isEmpty()) return
        install(context)
        AppScope.scope.launch {
            try {
                val message = ChatStore.get(context, safe) ?: return@launch
                val type = message.json.optString("t")
                if (type == "gone" || type == "note") return@launch
                val mine = message.json.optString("mx")
                val next = if (mine == clean) "" else clean
                if (!ChatStore.setMyReaction(context, safe, next)) return@launch
                val json = JSONObject().put("t", "react").put("id", safe).put("emoji", clean)
                if (!transmit(context, json)) note(R.string.chat_send_failed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                note(R.string.chat_send_failed)
            }
        }
    }

    /**
     * Delete-for-everyone of this phone's own message. The row becomes a
     * tombstone immediately. A failed send is remembered and tried again
     * from [flushUnsends].
     */
    fun unsend(context: Context, id: String) {
        val safe = ChatStore.normalizeId(id) ?: return
        blockSend(safe)
        install(context)
        AppScope.scope.launch {
            try {
                val message = ChatStore.get(context, safe)
                if (message == null || !message.outgoing) {
                    unblock(safe)
                    return@launch
                }
                if (message.json.optString("t") == "gone") {
                    rememberUnsend(context, safe)
                } else if (!ChatStore.tombstone(context, safe, onlyIncoming = false)) {
                    unblock(safe)
                    return@launch
                } else {
                    rememberUnsend(context, safe)
                }
                val json = JSONObject().put("t", "unsend").put("id", safe)
                if (transmit(context, json, wake = false)) {
                    forgetUnsend(context, safe)
                } else {
                    note(R.string.chat_unsend_failed)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                note(R.string.chat_unsend_failed)
            }
        }
    }

    /** Sends unsends that did not leave the phone last time. Quiet on failure. */
    fun flushUnsends(context: Context) {
        install(context)
        AppScope.scope.launch {
            val ids = synchronized(unsendLock) { readUnsends(context) }
            for (id in ids) {
                try {
                    val json = JSONObject().put("t", "unsend").put("id", id)
                    if (transmit(context, json, wake = false)) forgetUnsend(context, id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The next time Chat opens, this id is tried again.
                }
            }
        }
    }

    fun note(resId: Int) {
        notesMut.tryEmit(resId)
    }

    private suspend fun deliver(context: Context, result: MediaResult, reply: String?, caption: String = "", placeholder: Pair<String, Long>? = null) {
        when (result) {
            is MediaResult.TooLarge -> {
                placeholder?.let { dropOptimistic(setOf(it.first)) }
                note(if (result.video) R.string.chat_too_large else R.string.chat_file_too_large)
            }
            is MediaResult.Failed -> {
                placeholder?.let { dropOptimistic(setOf(it.first)) }
                note(R.string.chat_attach_failed)
            }
            is MediaResult.Ok -> sendPrepared(context, result.prepared, reply, caption, placeholder = placeholder)
        }
    }

    private suspend fun sendPrepared(context: Context, prepared: PreparedMedia, reply: String?, caption: String = "", frame: Boolean = false, placeholder: Pair<String, Long>? = null) {
        if (!Store.isPaired(context)) {
            placeholder?.let { dropOptimistic(setOf(it.first)) }
            return
        }
        val id = placeholder?.first ?: ChatStore.newId()
        val ts = placeholder?.second ?: System.currentTimeMillis()
        val json = attJson(id, ts, prepared, fid = "", key = "")
        putCaption(json, prepared.kind, caption)
        putReply(json, reply)
        if (frame) json.put("fr", 1)
        if (!fit(json)) {
            placeholder?.let { dropOptimistic(setOf(it.first)) }
            note(R.string.chat_attach_failed)
            return
        }
        if (!ChatStore.writeAttachment(context, id, prepared.bytes)) {
            placeholder?.let { dropOptimistic(setOf(it.first)) }
            note(R.string.chat_attach_failed)
            return
        }
        val message = ChatMessage(id, ts, outgoing = true, status = ChatStore.SENDING, json = json)
        if (!ChatStore.insert(context, message)) {
            placeholder?.let { dropOptimistic(setOf(it.first)) }
            note(R.string.chat_attach_failed)
            return
        }
        ChatGallery.maybe(context, id, json, prepared.bytes)
        if (!frame && (prepared.kind == "sticker" || prepared.kind == "gif")) {
            // Remember it for the Recent row of the sticker panel. Local only.
            com.nextlayer.betweenly.StickerStore.add(context, com.nextlayer.betweenly.StickerStore.Shelf.Recent, prepared.bytes, prepared.mime, prepared.kind)
        }
        val uploaded = try {
            FileTransfer.upload(context, prepared.bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (uploaded == null) {
            if (skipSend(context, id)) return
            ChatStore.setStatus(context, id, ChatStore.FAILED)
            note(R.string.chat_send_failed)
            return
        }
        json.put("fid", uploaded.first)
        json.put("key", uploaded.second)
        json.put("size", prepared.bytes.size)
        if (skipSend(context, id)) return
        if (!fit(json)) {
            if (skipSend(context, id)) return
            ChatStore.setStatus(context, id, ChatStore.FAILED)
            note(R.string.chat_send_failed)
            return
        }
        if (!ChatStore.updateJson(context, id, json)) {
            if (skipSend(context, id)) return
            ChatStore.setStatus(context, id, ChatStore.FAILED)
            note(R.string.chat_send_failed)
            return
        }
        if (skipSend(context, id)) return
        val ok = transmit(context, json)
        if (skipSend(context, id)) return
        ChatStore.setStatus(context, id, if (ok) ChatStore.SENT else ChatStore.FAILED)
        if (!ok) note(R.string.chat_send_failed)
    }

    private suspend fun sendChat(context: Context, text: String, reply: String?, presetId: String? = null, presetTs: Long = 0L, extra: Pair<String, String>? = null) {
        val id = presetId ?: ChatStore.newId()
        val ts = if (presetTs > 0L) presetTs else System.currentTimeMillis()
        val json = JSONObject().put("t", "chat").put("id", id).put("ts", ts).put("text", text)
        if (extra != null) json.put(extra.first, extra.second)
        putReply(json, reply)
        if (!fit(json)) {
            dropOptimistic(setOf(id))
            note(R.string.chat_send_failed)
            return
        }
        val message = ChatMessage(id, ts, outgoing = true, status = ChatStore.SENDING, json = json)
        if (!ChatStore.insert(context, message)) { dropOptimistic(setOf(id)); return }
        if (skipSend(context, id)) return
        val ok = transmit(context, json)
        if (skipSend(context, id)) return
        ChatStore.setStatus(context, id, if (ok) ChatStore.SENT else ChatStore.FAILED)
        if (!ok) note(R.string.chat_send_failed)
    }

    private suspend fun sendLink(context: Context, text: String, url: String, reply: String?, presetId: String? = null, presetTs: Long = 0L) {
        val id = presetId ?: ChatStore.newId()
        val ts = if (presetTs > 0L) presetTs else System.currentTimeMillis()
        val json = JSONObject()
            .put("t", "link")
            .put("id", id)
            .put("ts", ts)
            .put("text", text)
            .put("url", url)
            .put("title", "")
            .put("desc", "")
            .put("img", "")
        putReply(json, reply)
        val message = ChatMessage(id, ts, outgoing = true, status = ChatStore.SENDING, json = json)
        if (!ChatStore.insert(context, message)) { dropOptimistic(setOf(id)); return }
        val card = try {
            withTimeoutOrNull(12_000) { LinkPreview.fetch(url) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (card != null) {
            json.put("title", card.title)
            json.put("desc", card.description)
            if (card.jpeg != null && card.jpeg.isNotEmpty()) {
                json.put("img", Base64.encodeToString(card.jpeg, Base64.NO_WRAP))
            }
        }
        if (skipSend(context, id)) return
        if (!fit(json)) {
            if (skipSend(context, id)) return
            ChatStore.setStatus(context, id, ChatStore.FAILED)
            note(R.string.chat_send_failed)
            return
        }
        if (!ChatStore.updateJson(context, id, json)) {
            if (skipSend(context, id)) return
            ChatStore.setStatus(context, id, ChatStore.FAILED)
            note(R.string.chat_send_failed)
            return
        }
        if (skipSend(context, id)) return
        val ok = transmit(context, json)
        if (skipSend(context, id)) return
        ChatStore.setStatus(context, id, if (ok) ChatStore.SENT else ChatStore.FAILED)
        if (!ok) note(R.string.chat_send_failed)
    }

    private fun attJson(id: String, ts: Long, prepared: PreparedMedia, fid: String, key: String): JSONObject {
        return JSONObject()
            .put("t", "att")
            .put("id", id)
            .put("ts", ts)
            .put("kind", prepared.kind)
            .put("mime", prepared.mime)
            .put("name", prepared.name)
            .put("size", prepared.bytes.size)
            .put("fid", fid)
            .put("key", key)
            .put("w", prepared.width)
            .put("h", prepared.height)
            .put("thumb", prepared.thumb)
            .put("text", "")
            .also { json ->
                if (prepared.durationMs > 0) json.put("dur", prepared.durationMs)
                if (prepared.wave.isNotEmpty()) json.put("wave", prepared.wave)
            }
    }

    private fun putCaption(json: JSONObject, kind: String, caption: String) {
        if (kind == "sticker" || kind == "voice") return
        val clean = caption.trim().filter { it >= ' ' || it == '\n' }.take(2_000)
        if (clean.isNotEmpty()) json.put("text", clean)
    }

    private fun putReply(json: JSONObject, replyId: String?) {
        val id = replyId?.let { ChatStore.normalizeId(it) } ?: return
        json.put("re", id)
    }

    /**
     * Shrinks thumb, link image, or text until [Msg.pad] accepts the JSON.
     * Returns false when nothing more can be removed.
     */
    private fun fit(json: JSONObject): Boolean {
        repeat(8) {
            if (Msg.pad(wireCopy(json)) != null) return true
            if (!shrink(json)) return false
        }
        return Msg.pad(wireCopy(json)) != null
    }

    private fun shrink(json: JSONObject): Boolean {
        val imageKey = when {
            json.optString("thumb").isNotEmpty() -> "thumb"
            json.optString("img").isNotEmpty() -> "img"
            else -> null
        }
        if (imageKey != null) {
            val current = json.optString(imageKey)
            val smaller = ChatMedia.shrinkJpegBase64(current)
            if (smaller.isNotEmpty() && smaller.length < current.length) {
                json.put(imageKey, smaller)
                return true
            }
            json.put(imageKey, "")
            return true
        }
        val text = json.optString("text")
        if (text.length > 40) {
            json.put("text", text.take(text.length * 2 / 3))
            return true
        }
        val desc = json.optString("desc")
        if (desc.length > 20) {
            json.put("desc", desc.take(desc.length / 2))
            return true
        }
        val title = json.optString("title")
        if (title.length > 20) {
            json.put("title", title.take(title.length / 2))
            return true
        }
        return false
    }

    private fun wireCopy(json: JSONObject): JSONObject {
        val copy = JSONObject(json.toString())
        copy.remove("rx")
        copy.remove("mx")
        copy.remove("gal")
        copy.remove("sv")
        copy.remove("dv")
        return copy
    }

    private fun blockSend(id: String) {
        synchronized(suppressed) {
            suppressed.add(id)
            while (suppressed.size > 80) {
                val first = suppressed.iterator().next()
                suppressed.remove(first)
            }
        }
    }

    private fun unblock(id: String) {
        synchronized(suppressed) { suppressed.remove(id) }
    }

    private fun blocked(id: String): Boolean = synchronized(suppressed) { id in suppressed }

    /** True when the original must not be sent or marked failed. Unsend already owns the row. */
    private fun skipSend(context: Context, id: String): Boolean =
        blocked(id) || ChatStore.isGone(context, id)

    private suspend fun transmit(context: Context, json: JSONObject, wake: Boolean = true): Boolean {
        val sending = wireCopy(json)
        if (sending.optString("t") != "unsend") {
            val id = ChatStore.normalizeId(sending.optString("id"))
            if (id != null && blocked(id)) return true
        }
        if (Msg.pad(sending) == null) return false
        return try {
            if (sending.optString("t") == "unsend") {
                // DATA-FLOW: unsend (the id of one of my messages, no text), padded and sealed, posted to my relay outbox. wake is on for delivery receipts only (an empty FCM ping, no content). The relay stores ciphertext only.
                Outbox.send(context, sending, wake = false)
            } else {
                // DATA-FLOW: chat text, a link card, a reaction, or an attachment pointer (fid + key, not the file bytes), padded and sealed, posted to my relay outbox. wake=1 asks for an empty FCM ping. The relay stores ciphertext only.
                Outbox.send(context, sending, wake = wake)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private fun rememberUnsend(context: Context, id: String) = synchronized(unsendLock) {
        val next = readUnsends(context).toMutableList()
        if (id !in next) next.add(id)
        writeUnsends(context, next)
    }

    private fun forgetUnsend(context: Context, id: String) = synchronized(unsendLock) {
        writeUnsends(context, readUnsends(context).filter { it != id })
    }

    private fun readUnsends(context: Context): List<String> {
        val raw = try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(UNSEND, "")
                .orEmpty()
        } catch (_: Exception) {
            ""
        }
        return raw.split(',').mapNotNull { ChatStore.normalizeId(it) }
    }

    private fun writeUnsends(context: Context, ids: List<String>) {
        try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(UNSEND, ids.distinct().take(40).joinToString(","))
                .commit()
        } catch (_: Exception) {
            // The tombstone is already on this phone. The next flush tries again if the write stuck.
        }
    }

    private const val PREFS = "app"
    private const val UNSEND = "chat_unsend_pending"
    private val unsendLock = Any()

    @Volatile private var lastSeenWake = 0L

    private val receiptLock = Any()
    private val dlvQueue = LinkedHashSet<String>()
    private val seenQueue = LinkedHashSet<String>()
    private val seenSent = HashSet<String>()
    private var dlvJob: Job? = null
    private var seenJob: Job? = null

    /** Incoming message is stored. A short wait batches ids into one encrypted receipt. */
    fun noteDelivered(context: Context, id: String) {
        val safe = ChatStore.normalizeId(id) ?: return
        armReceipt(context.applicationContext, safe, read = false)
    }

    /**
     * Messages on screen. Nothing is sent when read receipts are off.
     * Ids already acknowledged this session are skipped.
     */
    fun noteSeen(context: Context, ids: List<String>) {
        if (!Store.chatReadReceipts(context)) return
        val app = context.applicationContext
        for (id in ids) {
            val safe = ChatStore.normalizeId(id) ?: continue
            if (safe in seenSent) continue
            armReceipt(app, safe, read = true)
        }
    }

    /** Rows that already have a local seen flag, so a reopen does not send them again. */
    fun rememberSeen(ids: Collection<String>) {
        synchronized(receiptLock) {
            ids.mapNotNull { ChatStore.normalizeId(it) }.forEach { seenSent.add(it) }
        }
    }

    /** Delivery receipts that never left, for messages stored before this open. */
    fun syncDelivery(context: Context, messages: List<ChatMessage>) {
        val app = context.applicationContext
        for (message in messages) {
            if (message.outgoing) continue
            val type = message.json.optString("t")
            if (type != "chat" && type != "att" && type != "link") continue
            if (message.json.optInt("dv") == 1) continue
            noteDelivered(app, message.id)
        }
        rememberSeen(messages.filter { it.json.optInt("sv") == 1 }.map { it.id })
    }

    /**
     * Sends any waiting delivery receipts right now, with no batching delay. Used when a wake ping
     * pulled messages while the app was closed: the process can be frozen a moment later, so a
     * receipt that waits on a timer would never leave and the sender would stay on one tick.
     */
    suspend fun flushDeliveredNow(context: Context) {
        val app = context.applicationContext
        val pending = synchronized(receiptLock) { dlvQueue.isNotEmpty() }
        if (pending) flushReceipts(app, read = false)
    }

    private fun armReceipt(context: Context, id: String, read: Boolean) {
        synchronized(receiptLock) {
            val queue = if (read) seenQueue else dlvQueue
            queue.add(id)
            val running = if (read) seenJob?.isActive == true else dlvJob?.isActive == true
            if (running) return
            val job = AppScope.scope.launch {
                delay(280)
                flushReceipts(context, read)
            }
            if (read) seenJob = job else dlvJob = job
        }
    }

    private suspend fun flushReceipts(context: Context, read: Boolean) {
        var misses = 0
        while (true) {
            if (read && !Store.chatReadReceipts(context)) {
                synchronized(receiptLock) {
                    seenQueue.clear()
                    seenJob = null
                }
                return
            }
            val batch = synchronized(receiptLock) {
                val queue = if (read) seenQueue else dlvQueue
                if (queue.isEmpty()) {
                    if (read) seenJob = null else dlvJob = null
                    emptyList()
                } else {
                    val taken = queue.take(40)
                    taken.forEach { queue.remove(it) }
                    taken
                }
            }
            if (batch.isEmpty()) return
            val json = JSONObject().put("t", if (read) "seen" else "dlv")
            val ids = JSONArray()
            batch.forEach { ids.put(it) }
            json.put("ids", ids)
            // A delivery receipt wakes the sender so the second tick shows at once, even if their app is closed.
            // A seen receipt stays quiet, unless my partner turned on seen notices: then it wakes them, at most once a minute.
            val now = System.currentTimeMillis()
            val wakeSeen = read && Store.partnerWantsSeen(context) && now - lastSeenWake > 60_000L
            if (wakeSeen) lastSeenWake = now
            val ok = transmitReceipt(context, json, wake = !read || wakeSeen)
            if (!ok) {
                synchronized(receiptLock) {
                    val queue = if (read) seenQueue else dlvQueue
                    batch.forEach { queue.add(it) }
                }
                misses++
                if (misses >= 3) {
                    synchronized(receiptLock) {
                        if (read) seenJob = null else dlvJob = null
                    }
                    return
                }
                delay(2_000)
                continue
            }
            misses = 0
            if (read) {
                synchronized(receiptLock) { seenSent.addAll(batch) }
                ChatStore.markLocal(context, batch, "sv")
            } else {
                ChatStore.markLocal(context, batch, "dv")
            }
        }
    }

    private suspend fun transmitReceipt(context: Context, json: JSONObject, wake: Boolean = false): Boolean {
        if (Msg.pad(json) == null) return false
        return try {
            // DATA-FLOW: delivery or read receipt (message ids only, no text and no names), padded and sealed, posted to my relay outbox. wake is on for delivery receipts only (an empty FCM ping, no content). The relay stores ciphertext only.
            Outbox.send(context, json, wake = wake)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }
}
