package com.nextlayer.betweenly.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import com.nextlayer.betweenly.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Random

/**
 * The soft, blurred copy of the page behind every glass surface. Glass draws the part of it that
 * lies under the surface, so it looks frosted and moves with the card as the card scrolls.
 *
 * Nothing here blurs per frame. The images are made once, off the main thread, at a small size
 * (a blurred picture loses nothing when it is stretched), and stretched with plain bilinear
 * filtering. That is one textured rectangle per glass surface.
 */
object Backdrop {
    /** The app background, blurred and dimmed, stretched over the whole window. Null while glass is off. */
    var image by mutableStateOf<ImageBitmap?>(null)

    /** Window size [image] is stretched to. */
    var size by mutableStateOf(IntSize.Zero)

    /** While a chat photo wallpaper is on screen: the wallpaper, blurred, stretched over [wallRect]. */
    var wall by mutableStateOf<ImageBitmap?>(null)

    /** Where the wallpaper sits in the window. Only cards whose centre is inside use [wall]. */
    var wallRect by mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)

    /** Position of the main window on the screen, so dialogs and menus (other windows) can line up. */
    @Volatile
    var origin: Offset = Offset.Zero

    /** The wallpaper copy is made at 1/12 size. */
    const val WALL_DOWN = 12
}

/** What [AppBgEngine] made for one window size, theme and setting. */
class AppBgLook(
    /** Drawn full-window behind the app. */
    val visible: Bitmap,
    /** Very soft copy for glass, dimmed already. May be [visible] itself. */
    val glass: Bitmap,
    /** Black over [visible], 0..0.8. */
    val scrim: Float,
)

object AppBgEngine {
    /** What [AppBackground] is showing right now (for the preview in [AppBackgroundPicker]), and its dim. */
    var shown by mutableStateOf<ImageBitmap?>(null)
    var shownScrim by mutableStateOf(0f)

    private var meshKey: String? = null
    private var meshBmp: Bitmap? = null
    private var grain: Pair<Boolean, ImageBitmap>? = null

    /** The default background, or the saved photo with its blur and dim. Runs on a background thread. */
    suspend fun look(context: Context, dark: Boolean, w: Int, h: Int, cfg: Store.AppBg, plain: Int): AppBgLook =
        withContext(Dispatchers.Default) {
            val app = context.applicationContext
            if (cfg.rev > 0) {
                val photo = try {
                    photo(app, w, h, cfg)
                } catch (_: Exception) {
                    null
                } catch (_: OutOfMemoryError) {
                    null
                }
                if (photo != null) return@withContext photo
            }
            val flat = flat(plain)
            AppBgLook(flat, flat, 0f)
        }

    /** Tiny noise tile, drawn repeated at a few percent. Hides banding in the soft gradients. */
    fun grainTile(dark: Boolean): ImageBitmap {
        grain?.let { if (it.first == dark) return it.second }
        val n = 128
        val px = IntArray(n * n)
        val rnd = Random(0x9A1F00L)
        for (i in px.indices) {
            val v = rnd.nextInt(256)
            // White specks in dark mode, wine specks in light mode, so it reads as grain not as dust.
            px[i] = if (dark) (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            else (0xFF shl 24) or ((v * 3 / 4) shl 16) or ((v / 2) shl 8) or (v / 2)
        }
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        bmp.setPixels(px, 0, n, 0, 0, n, n)
        val img = bmp.asImageBitmap()
        grain = dark to img
        return img
    }

    /** The default page: one plain colour, no gradient. A tiny bitmap, stretched. */
    @Synchronized
    private fun flat(argb: Int): Bitmap {
        val key = "flat|$argb"
        if (key == meshKey) meshBmp?.let { return it }
        val bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(argb)
        meshKey = key
        meshBmp = bmp
        return bmp
    }

    @Synchronized
    private fun mesh(dark: Boolean, w: Int, h: Int): Bitmap {
        val mw = (w / 4).coerceAtLeast(48)
        val mh = (h / 4).coerceAtLeast(48)
        val key = "$dark|$mw|$mh"
        if (key == meshKey) meshBmp?.let { return it }
        val bmp = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val fw = mw.toFloat()
        val fh = mh.toFloat()
        val base = Paint(Paint.FILTER_BITMAP_FLAG)
        if (dark) {
            base.shader = LinearGradient(
                0f, 0f, fw * 0.45f, fh,
                intArrayOf(0xFF1D0A1B.toInt(), 0xFF2B0E27.toInt(), 0xFF170812.toInt()),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
            )
        } else {
            base.shader = LinearGradient(
                0f, 0f, fw * 0.45f, fh,
                intArrayOf(0xFFFFEFF2.toInt(), 0xFFFFF7F3.toInt(), 0xFFF8F0FF.toInt()),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
            )
        }
        c.drawRect(0f, 0f, fw, fh, base)
        val blobs = if (dark) listOf(
            // x, y, radius (of the long side), rgb, alpha
            Blob(0.12f, 0.08f, 0.80f, 0xFF4F7B, 0.40f), // glowing rose
            Blob(0.98f, 0.30f, 0.72f, 0x8B4DFF, 0.36f), // violet
            Blob(0.50f, 0.60f, 0.85f, 0xB01E52, 0.30f), // wine
            Blob(0.05f, 0.90f, 0.70f, 0xFF8A70, 0.16f), // peach ember
            Blob(0.92f, 0.96f, 0.65f, 0xA866FF, 0.22f), // lilac
        ) else listOf(
            Blob(0.10f, 0.06f, 0.85f, 0xFFB3C6, 0.85f), // rose
            Blob(0.98f, 0.24f, 0.75f, 0xFFD2B8, 0.85f), // peach
            Blob(0.45f, 0.62f, 0.90f, 0xE3CCFF, 0.80f), // lilac
            Blob(0.04f, 0.94f, 0.75f, 0xFFC2D4, 0.75f), // rose again
            Blob(0.96f, 0.96f, 0.70f, 0xFFDCC6, 0.70f), // peach again
        )
        val longSide = maxOf(fw, fh)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        for (b in blobs) {
            val argb = (0xFF shl 24) or b.rgb
            val center = ((b.alpha * 255f).toInt().coerceIn(0, 255) shl 24) or b.rgb
            val clear = b.rgb
            paint.shader = RadialGradient(
                b.x * fw, b.y * fh, b.r * longSide * 0.9f,
                intArrayOf(center, (center and 0xFF000000.toInt() ushr 1) or b.rgb, clear),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
            )
            if (argb == 0) continue
            c.drawRect(0f, 0f, fw, fh, paint)
        }
        meshKey = key
        meshBmp = bmp
        return bmp
    }

    private class Blob(val x: Float, val y: Float, val r: Float, val rgb: Int, val alpha: Float)

    /**
     * Centre-crops the saved photo to the window shape. Blur [0..100] shrinks the picture and
     * box-blurs it, then it is stretched back up. Dim is a black layer drawn over it.
     */
    private fun photo(context: Context, w: Int, h: Int, cfg: Store.AppBg): AppBgLook? {
        val file = Store.appBgFile(context)
        if (!file.isFile) return null
        val src = decode(file, w, h) ?: return null
        try {
            val strength = cfg.blur / 100f
            val shrink = 1f + strength * 15f
            val vw = if (cfg.blur == 0) w else (w / shrink).toInt().coerceAtLeast(24)
            val vh = if (cfg.blur == 0) h else (h / shrink).toInt().coerceAtLeast(24)
            val visible = cropTo(src, vw, vh)
            if (cfg.blur > 0) softBlur(visible, 3)
            val gw = (w / 16).coerceAtLeast(24)
            val gh = (h / 16).coerceAtLeast(24)
            val glass = if (cfg.blur >= 100) {
                visible
            } else {
                cropTo(src, gw, gh).also { softBlur(it, 3) }
            }
            val scrim = (cfg.dim / 100f).coerceIn(0f, 0.8f)
            val tiny = if (glass === visible) {
                // Still need a dimmed copy for glass, without touching what is drawn.
                visible.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                glass
            }
            if (scrim > 0f) darken(tiny, scrim)
            return AppBgLook(visible, tiny, scrim)
        } finally {
            if (!src.isRecycled) src.recycle()
        }
    }

    private fun decode(file: java.io.File, w: Int, h: Int): Bitmap? {
        val source = ImageDecoder.createSource(file)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            // Never decode more than the window needs.
            val sw = info.size.width
            val sh = info.size.height
            val need = maxOf(w.toFloat() / sw, h.toFloat() / sh)
            if (need < 1f) {
                decoder.setTargetSize((sw * need).toInt().coerceAtLeast(1), (sh * need).toInt().coerceAtLeast(1))
            }
        }
    }

    /** [src] scaled to cover [w] x [h], centred, as a new bitmap. */
    private fun cropTo(src: Bitmap, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val scale = maxOf(w / src.width.toFloat(), h / src.height.toFloat())
        val cw = (w / scale).toInt().coerceIn(1, src.width)
        val ch = (h / scale).toInt().coerceIn(1, src.height)
        val sx = (src.width - cw) / 2
        val sy = (src.height - ch) / 2
        // Halve first when shrinking a lot, so the bilinear step does not skip pixels.
        var from = src
        var fromRect = Rect(sx, sy, sx + cw, sy + ch)
        var temp: Bitmap? = null
        while (fromRect.width() > w * 2 && fromRect.height() > h * 2) {
            val half = Bitmap.createBitmap(fromRect.width() / 2, fromRect.height() / 2, Bitmap.Config.ARGB_8888)
            Canvas(half).drawBitmap(from, fromRect, Rect(0, 0, half.width, half.height), Paint(Paint.FILTER_BITMAP_FLAG))
            temp?.recycle()
            temp = half
            from = half
            fromRect = Rect(0, 0, half.width, half.height)
        }
        Canvas(out).drawBitmap(from, fromRect, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        temp?.recycle()
        return out
    }

    private fun darken(bmp: Bitmap, amount: Float) {
        val c = Canvas(bmp)
        c.drawColor(((amount * 255f).toInt().coerceIn(0, 255) shl 24))
    }

    /**
     * Blur [bmp] in place: [passes] rounds of a 5 wide box blur, sideways and then up and down.
     * Only run on bitmaps of a few thousand pixels up to ~100x250.
     */
    fun softBlur(bmp: Bitmap, passes: Int) {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val tmp = IntArray(w * h)
        repeat(passes) {
            boxPass(px, tmp, w, h, horizontal = true)
            boxPass(tmp, px, w, h, horizontal = false)
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h)
    }

    private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, horizontal: Boolean) {
        val r = 2
        val outer = if (horizontal) h else w
        val inner = if (horizontal) w else h
        for (o in 0 until outer) {
            for (i in 0 until inner) {
                var a = 0
                var rr = 0
                var g = 0
                var b = 0
                for (k in -r..r) {
                    val j = (i + k).coerceIn(0, inner - 1)
                    val c = if (horizontal) src[o * w + j] else src[j * w + o]
                    a += c ushr 24
                    rr += (c shr 16) and 255
                    g += (c shr 8) and 255
                    b += c and 255
                }
                val n = 2 * r + 1
                val v = ((a / n) shl 24) or ((rr / n) shl 16) or ((g / n) shl 8) or (b / n)
                if (horizontal) dst[o * w + i] = v else dst[i * w + o] = v
            }
        }
    }

    /**
     * The chat wallpaper, centre-cropped to [boxW] x [boxH] and blurred, at 1/[Backdrop.WALL_DOWN] size.
     * Heavy-ish: call from a background thread.
     */
    fun wallCopy(photo: Bitmap, boxW: Int, boxH: Int): Bitmap {
        val w = (boxW / Backdrop.WALL_DOWN).coerceAtLeast(8)
        val h = (boxH / Backdrop.WALL_DOWN).coerceAtLeast(8)
        val out = cropTo(photo, w, h)
        softBlur(out, 3)
        return out
    }
}
