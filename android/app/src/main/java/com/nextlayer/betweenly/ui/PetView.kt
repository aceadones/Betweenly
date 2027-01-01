package com.nextlayer.betweenly.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.util.LruCache
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import com.nextlayer.betweenly.ArcadeCore
import com.nextlayer.betweenly.PetStore
import java.nio.ByteBuffer
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a pet can do. The numbers are the core's. */
internal enum class PetAct(val seconds: Float) { IDLE(0f), HI(2.4f), HOP(1.8f), DANCE(6f), CUDDLE(3.2f), SPIN(1.5f), SLEEP(0f) }

/** The seven numbers the core wants for a pet. */
internal fun PetStore.Look.forCore(stage: PetStage, sad: Boolean): IntArray =
    intArrayOf(skin, stage.ordinal, if (sad) 1 else 0) + IntArray(4) { outfit.getOrElse(it) { -1 } }

/**
 * Still pictures of the 3D pets and of what they can wear. The core draws them, so there are no picture files.
 * DATA-FLOW: none. Call from a background thread.
 */
internal object PetPics {
    private val items = LruCache<Int, ImageBitmap>(40)

    fun pets(looks: IntArray, w: Int, h: Int, act: PetAct = PetAct.IDLE, t: Float = 0.5f, into: ByteBuffer? = null): Bitmap {
        val buf = into ?: ByteBuffer.allocateDirect(w * h * 4)
        ArcadeCore.petPicture(buf, w, h, looks, act.ordinal, t)
        buf.rewind()
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(buf) }
    }

    fun item(id: Int): ImageBitmap = items.get(id) ?: run {
        val buf = ByteBuffer.allocateDirect(SIZE * SIZE * 4)
        ArcadeCore.petItem(buf, SIZE, SIZE, id)
        buf.rewind()
        Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(buf) }.asImageBitmap().also { items.put(id, it) }
    }

    private const val SIZE = 144
}

/** One still picture of one or two pets, drawn in the background to fit. */
@Composable
internal fun PetPicture(looks: IntArray, modifier: Modifier = Modifier, act: PetAct = PetAct.IDLE, t: Float = 0.5f) {
    BoxWithConstraints(modifier) {
        val d = LocalDensity.current
        val w = with(d) { maxWidth.roundToPx() }.coerceIn(1, 1000)
        val h = with(d) { maxHeight.roundToPx() }.coerceIn(1, 1000)
        val pic by produceState<ImageBitmap?>(null, looks.toList(), w, h, act, t) {
            value = withContext(Dispatchers.Default) { PetPics.pets(looks, w, h, act, t).asImageBitmap() }
        }
        pic?.let { Image(it, null, Modifier, contentScale = ContentScale.Fit) }
    }
}

/**
 * The moving pets of the pet page, drawn by the phone's graphics chip on a clear background.
 *
 * BATTERY: it draws only while it can be seen: about 30 pictures a second while the pets just breathe and up to 60 while
 * they do something. With "Reduce animations" on it draws one still picture and stops.
 */
internal class PetStageView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    @Volatile private var looks = intArrayOf(0, 2, 0, -1, -1, -1, -1)
    @Volatile private var still = false
    @Volatile private var worker: Worker? = null
    private val lock = Object()
    private var act = PetAct.IDLE
    private var who = -1
    private var fresh = false

    /** Told on the main thread when the pets start something, also when they do so by themselves. */
    var onAct: (PetAct, Int) -> Unit = { _, _ -> }

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    fun show(pets: IntArray, quiet: Boolean) {
        synchronized(lock) {
            looks = pets
            still = quiet
            lock.notifyAll()
        }
    }

    fun play(what: PetAct, pet: Int = -1) {
        synchronized(lock) {
            act = what
            who = pet
            fresh = true
            lock.notifyAll()
        }
    }

    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) {
        worker = Worker(s, w, h).also { it.start() }
    }

    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {
        worker?.let { it.w = w; it.h = h }
        synchronized(lock) { lock.notifyAll() }
    }

    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean {
        val w = worker ?: return true
        worker = null
        // The thread lets go of the surface itself, so leaving the page never waits for it.
        w.on = false
        synchronized(lock) { lock.notifyAll() }
        return false
    }

    override fun onSurfaceTextureUpdated(s: SurfaceTexture) = Unit

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        synchronized(lock) { lock.notifyAll() }
    }

    private inner class Worker(private val surface: SurfaceTexture, @Volatile var w: Int, @Volatile var h: Int) : Thread("pets") {
        @Volatile var on = true

        override fun run() {
            // One page closes while the next may already open: they take turns with the chip's single set of pets.
            synchronized(TURN) {
                val egl = Egl()
                try {
                    if (on && egl.open(surface, w, h)) draw(egl)
                } finally {
                    egl.close()
                    surface.release()
                }
            }
        }

        private fun draw(egl: Egl) {
            ArcadeCore.petInit()
            val born = System.nanoTime()
            var since = born
            var doing = PetAct.IDLE
            var next = born + 1_200_000_000L
            var first = true
            while (on) {
                val quiet: Boolean
                val pets: IntArray
                val pet: Int
                synchronized(lock) {
                    while (on && (!isShown || windowVisibility != VISIBLE)) lock.wait(1_000L)
                    val now = System.nanoTime()
                    quiet = still
                    pets = looks
                    val sad = pets[2] == 1
                    if (doing != PetAct.IDLE && now - since > doing.seconds * 1e9f) {
                        doing = PetAct.IDLE
                        next = now + Random.nextLong(3_500L, 8_000L) * 1_000_000L
                    }
                    if (!fresh && doing == PetAct.IDLE && now > next && !sad && !quiet) {
                        act = if (first) PetAct.HI else listOf(PetAct.DANCE, PetAct.CUDDLE, PetAct.HI, PetAct.DANCE, PetAct.HOP).random()
                        who = -1
                        fresh = true
                        first = false
                    }
                    if (fresh) {
                        fresh = false
                        doing = act
                        since = now
                        val (a, p) = act to who
                        post { onAct(a, p) }
                    }
                    pet = who
                }
                if (!on) return
                val start = System.nanoTime()
                val t = if (doing == PetAct.IDLE) (start - born) / 1e9f else (start - since) / 1e9f
                val (fw, fh) = egl.size(surface, w, h)
                ArcadeCore.petFrame(fw, fh, pets, doing.ordinal, if (quiet && doing == PetAct.IDLE) 0.5f else t, pet)
                if (!egl.swap()) return
                synchronized(lock) {
                    if (quiet && doing == PetAct.IDLE) {
                        // Nothing moves: wait until something changes.
                        if (on && !fresh && looks === pets) lock.wait()
                    } else {
                        val spare = (if (doing == PetAct.IDLE) 32L else 15L) - (System.nanoTime() - start) / 1_000_000L
                        if (on && !fresh && spare > 0) lock.wait(spare)
                    }
                }
            }
        }
    }

    /** The smallest possible link between a surface and the graphics chip. */
    private class Egl {
        private var display = EGL14.EGL_NO_DISPLAY
        private var ctx = EGL14.EGL_NO_CONTEXT
        private var out = EGL14.EGL_NO_SURFACE

        /** False when the chip cannot smooth edges by itself. Then the picture is drawn larger instead. */
        var smooth = false
            private set

        fun size(s: SurfaceTexture, w: Int, h: Int): Pair<Int, Int> {
            if (smooth) return w to h
            val big = (w * 3 / 2) to (h * 3 / 2)
            s.setDefaultBufferSize(big.first, big.second)
            return big
        }

        fun open(s: SurfaceTexture, w: Int, h: Int): Boolean {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val v = IntArray(2)
            if (!EGL14.eglInitialize(display, v, 0, v, 1)) return false
            val cfg = arrayOfNulls<EGLConfig>(1)
            val n = IntArray(1)
            for (samples in intArrayOf(4, 0)) {
                val want = intArrayOf(
                    EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 16,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL14.EGL_SAMPLES, samples, EGL14.EGL_NONE,
                )
                smooth = samples > 0
                if (EGL14.eglChooseConfig(display, want, 0, cfg, 0, 1, n, 0) && n[0] > 0) break
            }
            val c = cfg[0] ?: return false
            ctx = EGL14.eglCreateContext(display, c, EGL14.EGL_NO_CONTEXT, intArrayOf(EGLExt.EGL_CONTEXT_MAJOR_VERSION_KHR, 2, EGL14.EGL_NONE), 0)
            size(s, w, h)
            out = try {
                EGL14.eglCreateWindowSurface(display, c, s, intArrayOf(EGL14.EGL_NONE), 0)
            } catch (_: IllegalArgumentException) {
                EGL14.EGL_NO_SURFACE
            }
            return out != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, out, out, ctx)
        }

        fun swap(): Boolean = EGL14.eglSwapBuffers(display, out)

        fun close() {
            if (display == EGL14.EGL_NO_DISPLAY) return
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (out != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, out)
            if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, ctx)
            EGL14.eglReleaseThread()
        }
    }

    private companion object {
        val TURN = Any()
    }
}
