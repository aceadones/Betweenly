package com.nextlayer.betweenly.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * Picture stickers for the mood timeline only. They are image files bundled inside the app, in
 * `assets/stickers_pack/<name>.webp` (or .png). A mood is stored as `stk:<name>`; the partner's phone has
 * the same files, so only that short key is ever sent. Nothing is downloaded at run time.
 *
 * DATA-FLOW: none. The key travels inside the normal sealed mood record.
 */
internal object MoodStickers {
    const val PREFIX = "stk:"
    private const val DIR = "stickers_pack"

    private val cache = object : android.util.LruCache<String, ImageBitmap>(48) {}
    @Volatile private var names: List<String>? = null

    const val IMG = "img:"

    /** A bundled sticker (`stk:`) or a picture sticker carried inside the mood record (`img:`). */
    fun isSticker(key: String?): Boolean = key != null && (key.startsWith(PREFIX) || key.startsWith(IMG))

    /**
     * Shrinks any sticker (png, webp, gif first frame) to at most 112 px, with its see-through background,
     * small enough to ride inside the sealed mood record. Null if it cannot be decoded.
     */
    fun shrink(bytes: ByteArray): ByteArray? = try {
        // A small animated sticker (webp or gif up to 36 KB) is kept as it is, so it keeps moving.
        val animatedType = bytes.size in 1..36_000 && (sniffImageMime(bytes) == "image/gif" || sniffImageMime(bytes) == "image/webp")
        if (animatedType) bytes else shrinkStill(bytes)
    } catch (_: Exception) {
        null
    }

    private fun shrinkStill(bytes: ByteArray): ByteArray? = try {
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val k = 112f / maxOf(raw.width, raw.height)
        val bmp = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(raw, (raw.width * k).toInt().coerceAtLeast(1), (raw.height * k).toInt().coerceAtLeast(1), true) else raw
        val out = java.io.ByteArrayOutputStream()
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            bmp.compress(android.graphics.Bitmap.CompressFormat.WEBP_LOSSY, 80, out)
        } else {
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
        val b = out.toByteArray()
        if (b.size > 30_000) null else b
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    /** A still (first frame, at most 128 px) of a sticker mood record, for places that cannot animate, such as widgets. Null for emoji moods. */
    fun stillFor(context: Context, item: com.nextlayer.betweenly.SharedItem?): android.graphics.Bitmap? {
        item ?: return null
        val key = item.d.optString("m")
        if (!isSticker(key)) return null
        return try {
            if (key.startsWith(IMG)) {
                val raw = android.util.Base64.decode(item.d.optString("img"), android.util.Base64.DEFAULT)
                val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return null
                val k = 128f / maxOf(bmp.width, bmp.height)
                if (k < 1f) android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true) else bmp
            } else {
                image(context, key)?.asAndroidBitmap()
            }
        } catch (_: Exception) {
            null
        }
    }

    /** The picture inside a mood record's `img` field (base64). Cached by [id]. */
    fun fromRecord(id: String, b64: String): ImageBitmap? {
        if (b64.isEmpty()) return null
        cache.get("r$id")?.let { return it }
        return try {
            val raw = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
            val img = BitmapFactory.decodeByteArray(raw, 0, raw.size)?.asImageBitmap() ?: return null
            cache.put("r$id", img)
            img
        } catch (_: Exception) {
            null
        }
    }

    /** File names (without extension) of every bundled sticker, sorted. Empty when none are bundled. */
    fun all(context: Context): List<String> {
        names?.let { return it }
        val found = try {
            context.assets.list(DIR).orEmpty()
                .filter { it.endsWith(".webp") || it.endsWith(".png") }
                .map { it.substringBeforeLast('.') }
                .distinct()
                .sorted()
        } catch (_: Exception) {
            emptyList()
        }
        names = found
        return found
    }

    fun key(name: String) = PREFIX + name

    fun image(context: Context, key: String): ImageBitmap? {
        val name = key.removePrefix(PREFIX)
        if (name.isEmpty() || name.contains('/') || name.contains("..")) return null
        cache.get(name)?.let { return it }
        for (ext in arrayOf("webp", "png")) {
            try {
                context.assets.open("$DIR/$name.$ext").use { input ->
                    val bmp = BitmapFactory.decodeStream(input) ?: return@use
                    val img = bmp.asImageBitmap()
                    cache.put(name, img)
                    return img
                }
            } catch (_: Exception) {
            }
        }
        return null
    }
}

/**
 * A sticker mood as a picture that moves when the sticker is animated (small animated webp or gif), or a
 * still picture otherwise. Used on the timeline, in the lane header and on the Activity card.
 */
@androidx.compose.runtime.Composable
internal fun MoodPic(id: String, key: String, img: String, modifier: androidx.compose.ui.Modifier, animate: Boolean = true) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val drawableState = androidx.compose.runtime.produceState<android.graphics.drawable.Drawable?>(null, id, key, img) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                if (key.startsWith(MoodStickers.IMG)) {
                    val raw = android.util.Base64.decode(img, android.util.Base64.DEFAULT)
                    android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(raw)))
                } else {
                    MoodStickers.image(context, key)?.let { android.graphics.drawable.BitmapDrawable(context.resources, it.asAndroidBitmap()) }
                }
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }
    val drawable = drawableState.value
    androidx.compose.runtime.DisposableEffect(drawable, animate) {
        val a = drawable as? android.graphics.drawable.AnimatedImageDrawable
        if (a != null) {
            if (animate) {
                a.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE
                a.start()
            } else a.stop()
        }
        onDispose { a?.stop() }
    }
    androidx.compose.ui.viewinterop.AndroidView(
        modifier = modifier,
        factory = { c -> android.widget.ImageView(c).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER } },
        update = { it.setImageDrawable(drawable) },
        onRelease = { it.setImageDrawable(null) },
    )
}
