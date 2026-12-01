package com.nextlayer.betweenly.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/** A point in 0..1 of the paper, so a rotation does not stretch the line. */
internal data class DrawPt(val x: Float, val y: Float)

internal enum class BrushKind {
    Solid,
    Pencil,
    Marker,
    Highlighter,
    Spray,
    Calligraphy,
    Dotted,
    Watercolor,
    Neon,
}

/**
 * [argb] is null for a transparent export. The screen draws a checker behind it.
 * Disk composites in DrawStore use these same four values.
 */
internal enum class PaperKind(val argb: Int?) {
    White(0xFFFFFFFF.toInt()),
    Cream(0xFFF3E6D0.toInt()),
    Dark(0xFF17191F.toInt()),
    Clear(null),
}

/** Shared is the default page both people draw on. Separate keeps a private page. */
internal enum class CanvasMode { Shared, Separate }

/**
 * One finished stroke. [sizePx] is in the ink bitmap's pixels (the 1–64 slider),
 * not in screen dp, so export matches what was drawn.
 */
internal data class DrawStroke(
    val points: List<DrawPt>,
    val kind: BrushKind,
    val colorArgb: Int,
    val sizePx: Float,
    val opacity: Float,
    val erase: Boolean,
    val seed: Int,
)

/**
 * Tool choices only: a brush, a color, a size. Nothing here is a drawing or a secret.
 * The file name is the SharedPreferences name "draw".
 */
internal object DrawPrefs {
    private const val FILE = "draw"
    private const val BRUSH = "brush"
    private const val COLOR = "color"
    private const val SIZE = "size"
    private const val OPACITY = "opacity"
    private const val PAPER = "paper"
    private const val ERASER = "eraser"
    private const val RECENT = "recent"
    private const val MODE = "mode"

    data class Saved(
        val brush: BrushKind,
        val color: Int,
        val size: Float,
        val opacity: Float,
        val paper: PaperKind,
        val eraser: Boolean,
        val recents: List<Int>,
    )

    fun read(context: Context): Saved {
        val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val sizeRaw = prefs.getFloat(SIZE, 8f)
        val size = (if (sizeRaw.isFinite()) sizeRaw else 8f).roundToInt().coerceIn(1, 64).toFloat()
        val opacityRaw = prefs.getFloat(OPACITY, 1f)
        val opacity = if (opacityRaw.isFinite()) {
            (opacityRaw * 100f).roundToInt().coerceIn(5, 100) / 100f
        } else {
            1f
        }
        return Saved(
            brush = enumOr(prefs.getString(BRUSH, null), BrushKind.Solid),
            color = opaque(prefs.getInt(COLOR, DEFAULT_COLOR)),
            size = size,
            opacity = opacity,
            paper = enumOr(prefs.getString(PAPER, null), PaperKind.White),
            eraser = prefs.getBoolean(ERASER, false),
            recents = parseRecents(prefs.getString(RECENT, null)),
        )
    }

    fun readMode(context: Context): CanvasMode {
        val name = try {
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .getString(MODE, null)
        } catch (_: Exception) {
            null
        }
        return if (name == CanvasMode.Separate.name) CanvasMode.Separate else CanvasMode.Shared
    }

    fun writeMode(context: Context, mode: CanvasMode) {
        try {
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putString(MODE, mode.name)
                .apply()
        } catch (_: Exception) {
            // The canvas stays in the mode already on screen.
        }
    }

    fun write(context: Context, model: DrawingViewModel) {
        try {
            val recent = model.recents.joinToString(",") { (it and 0xFFFFFF).toString(16).padStart(6, '0') }
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putString(BRUSH, model.brush.name)
                .putInt(COLOR, model.colorArgb)
                .putFloat(SIZE, model.sizePx)
                .putFloat(OPACITY, model.opacity)
                .putString(PAPER, model.paper.name)
                .putBoolean(ERASER, model.eraser)
                .putString(RECENT, recent)
                .apply()
        } catch (_: Exception) {
            // A prefs failure only forgets the tool. The canvas stays.
        }
    }
}

/** The eyedropper's live pick: where the finger is on screen (pixels) and the colour under it (0 = nothing there). */
internal data class EyePick(val x: Float, val y: Float, val argb: Int)

/** A photo being placed: centre and size in ink pixels. */
internal data class PlacedImage(val bmp: Bitmap, val cx: Float, val cy: Float, val w: Float, val h: Float) {
    val left: Float get() = cx - w / 2f
    val right: Float get() = cx + w / 2f
    val top: Float get() = cy - h / 2f
    val bottom: Float get() = cy + h / 2f
}

/**
 * The in-progress drawing. Strokes are replayed from the list. After 200,
 * the oldest is baked into [base] so undo stays a short replay. The ink
 * bitmap is what the screen draws; it already includes [base].
 *
 * DATA-FLOW: none. Bytes leave the phone only when the screen calls [com.nextlayer.betweenly.DrawSend].
 */
internal class DrawingViewModel : ViewModel() {
    // Read-only from outside. A var would compile to setBrush/setOpacity/setPaper/setEraser
    // and clash with the methods below (same JVM signature).
    private var brushState by mutableStateOf(BrushKind.Solid)
    private var opacityState by mutableFloatStateOf(1f)
    private var paperState by mutableStateOf(PaperKind.White)
    private var eraserState by mutableStateOf(false)

    val brush: BrushKind get() = brushState
    var colorArgb by mutableIntStateOf(DEFAULT_COLOR)
        private set
    var sizePx by mutableFloatStateOf(8f)
        private set
    val opacity: Float get() = opacityState
    val paper: PaperKind get() = paperState
    val eraser: Boolean get() = eraserState
    var recents by mutableStateOf<List<Int>>(emptyList())
        private set

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var empty by mutableStateOf(true)
        private set
    var frame by mutableIntStateOf(0)
        private set
    var drawing by mutableStateOf(false)
        private set
    var cursor by mutableStateOf<DrawPt?>(null)
        private set

    /** Zoom and pan of the view only. Strokes live in paper coordinates, so this never touches the drawing. */
    var viewScale by mutableFloatStateOf(1f)
        private set
    var viewPanX by mutableFloatStateOf(0f)
        private set
    var viewPanY by mutableFloatStateOf(0f)
        private set

    /** One drawing layer: its finished-stroke cache, its baked base, and its own undo history. */
    private class Layer(val ink: Bitmap, val base: Bitmap) {
        val inkCanvas = Canvas(ink)
        val baseCanvas = Canvas(base)
        val image: ImageBitmap = ink.asImageBitmap()
        val strokes = ArrayList<DrawStroke>()
        val undo = ArrayDeque<Undo>()
        val redo = ArrayDeque<Undo>()
        var baseInk = false

        /** Photos sit under this layer's drawing, in the order they were added. */
        val photos = ArrayList<PlacedImage>()
        var visible by mutableStateOf(true)
        var alpha by mutableFloatStateOf(1f)

        val hasContent: Boolean get() = baseInk || strokes.isNotEmpty() || photos.isNotEmpty()

        fun recycle() {
            if (!ink.isRecycled) ink.recycle()
            if (base !== ink && !base.isRecycled) base.recycle()
            for (p in photos) if (!p.bmp.isRecycled) p.bmp.recycle()
            photos.clear()
        }
    }

    private val layers = ArrayList<Layer>(MAX_LAYERS)
    private val cur: Layer get() = layers[activeState.coerceIn(0, layers.size - 1)]
    private var activeState by mutableIntStateOf(0)
    private var layerCountState by mutableIntStateOf(1)

    /** The layer strokes and photos go to (0-based). */
    val activeLayer: Int get() = activeState
    val layerCount: Int get() = layerCountState

    private val ink: Bitmap get() = cur.ink
    private val base: Bitmap get() = cur.base
    private val inkCanvas: Canvas get() = cur.inkCanvas
    private val baseCanvas: Canvas get() = cur.baseCanvas
    private val strokes: ArrayList<DrawStroke> get() = cur.strokes
    private val undo: ArrayDeque<Undo> get() = cur.undo
    private val redo: ArrayDeque<Undo> get() = cur.redo
    private var baseInk: Boolean
        get() = cur.baseInk
        set(v) { cur.baseInk = v }
    val image: ImageBitmap get() = cur.image
    /** The finished-stroke cache of the selected layer. */
    internal val inkBitmap: Bitmap get() = ink
    val side: Int
    val alive: Boolean

    /** A photo being placed on the selected layer. It becomes part of the layer when committed. */
    var placed by mutableStateOf<PlacedImage?>(null)
        private set

    /** Index in the layer's photo list of the photo being edited, or -1 for a new one. */
    private var placedIdx = -1

    // The live stroke, in ink pixels. Path brushes are redrawn from these every frame by
    // [drawInk]; stamp brushes also paint into the ink bitmap as they grow.
    private var liveX = FloatArray(256)
    private var liveY = FloatArray(256)
    private var liveN = 0
    private var live = false
    private var liveBrush: PathBrush? = null
    private var liveStamp: StampPainter? = null
    private var activeStyle: StrokeStyle? = null
    private var activeSeed = 1
    private var smoothX = 0f
    private var smoothY = 0f
    private var rawX = 0f
    private var rawY = 0f
    private val inkPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var nextSeed = 1
    private var editGen = 0
    private var savedGen = 0
    private var loaded = false
    private var boundGen = Int.MIN_VALUE

    val canExport: Boolean
        get() = alive && (drawing || placed != null || !empty)

    init {
        val pair = allocate(SIDE) ?: allocate(SIDE / 2)
        if (pair == null) {
            alive = false
            side = 1
            layers.add(Layer(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)))
        } else {
            alive = true
            side = pair.first.width
            pair.first.eraseColor(0)
            pair.second.eraseColor(0)
            layers.add(Layer(pair.first, pair.second))
        }
    }

    fun canDraw(): Boolean = alive && side > 1 && !ink.isRecycled

    fun load(saved: DrawPrefs.Saved) {
        if (loaded) return
        loaded = true
        brushState = saved.brush
        colorArgb = saved.color
        sizePx = saved.size
        opacityState = saved.opacity
        paperState = saved.paper
        eraserState = saved.eraser
        recents = saved.recents
    }

    /** Wipes the canvas when the pair generation changes (unpair). */
    fun watchGeneration(gen: Int) {
        if (boundGen == Int.MIN_VALUE) {
            boundGen = gen
            return
        }
        if (boundGen == gen) return
        boundGen = gen
        wipe()
    }

    fun setBrush(kind: BrushKind) {
        brushState = kind
    }

    fun setColor(color: Int) {
        colorArgb = opaque(color)
    }

    fun setSize(px: Float) {
        sizePx = px.coerceIn(1f, 64f)
    }

    fun setOpacity(value: Float) {
        opacityState = value.coerceIn(0.05f, 1f)
    }

    fun setPaper(kind: PaperKind) {
        paperState = kind
    }

    fun setEraser(on: Boolean) {
        eraserState = on
    }

    fun pushRecent(color: Int) {
        val nextColor = opaque(color)
        val next = ArrayList<Int>(8)
        next.add(nextColor)
        for (old in recents) {
            if ((old and 0xFFFFFF) == (nextColor and 0xFFFFFF)) continue
            next.add(opaque(old))
            if (next.size == 8) break
        }
        recents = next
    }

    /** Sets the view. [w] and [h] are the viewport in pixels; the paper may leave it by at most 15 % of a side. */
    fun setView(scale: Float, panX: Float, panY: Float, w: Float, h: Float) {
        val sc = scale.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val a = w * (1f - sc)
        val b = h * (1f - sc)
        val mx = w * 0.15f
        val my = h * 0.15f
        viewScale = sc
        viewPanX = panX.coerceIn(minOf(a, 0f) - mx, maxOf(a, 0f) + mx)
        viewPanY = panY.coerceIn(minOf(b, 0f) - my, maxOf(b, 0f) + my)
    }

    /**
     * Like [setView], but keeps the PAGE (not the whole canvas) from leaving the screen. The page sits at
     * ([ox], [oy]) with side [ps] before zoom; the canvas is [w] by [h].
     */
    fun setViewOnPage(scale: Float, panX: Float, panY: Float, w: Float, h: Float, ox: Float, oy: Float, ps: Float) {
        val sc = scale.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val mx = ps * 0.15f
        fun clampAxis(pan: Float, canvas: Float, o: Float): Float {
            val lo = canvas - (o + ps) * sc - mx
            val hi = -o * sc + mx
            return pan.coerceIn(minOf(lo, hi), maxOf(lo, hi))
        }
        viewScale = sc
        viewPanX = clampAxis(panX, w, ox)
        viewPanY = clampAxis(panY, h, oy)
    }

    fun resetView() {
        viewScale = 1f
        viewPanX = 0f
        viewPanY = 0f
    }

    val viewMoved: Boolean
        get() = viewScale != 1f || viewPanX != 0f || viewPanY != 0f

    /** Draws every visible layer in order; the live stroke and a photo being edited sit on the selected one. */
    fun drawInk(c: Canvas) {
        val act = activeState.coerceIn(0, layers.size - 1)
        for (i in layers.indices) {
            val layer = layers[i]
            if (layer.ink.isRecycled || !layer.visible) continue
            val grouped = layer.alpha < 0.995f
            if (grouped) c.saveLayerAlpha(0f, 0f, side.toFloat(), side.toFloat(), (layer.alpha * 255f).roundToInt().coerceIn(0, 255))
            val isAct = i == act
            drawPhotos(c, layer, if (isAct) placed else null, if (isAct) placedIdx else -1)
            if (!isAct) {
                c.drawBitmap(layer.ink, 0f, 0f, inkPaint)
            } else {
                val brush = liveBrush
                val showLive = live && brush != null && liveN > 0
                if (showLive && brush != null && activeStyle?.erase == true) {
                    // The eraser previews inside a layer so it cuts the ink and not the paper under it.
                    c.saveLayer(0f, 0f, side.toFloat(), side.toFloat(), null)
                    c.drawBitmap(layer.ink, 0f, 0f, inkPaint)
                    brush.draw(c, liveX, liveY, liveN)
                    c.restore()
                } else {
                    c.drawBitmap(layer.ink, 0f, 0f, inkPaint)
                    if (showLive && brush != null) brush.draw(c, liveX, liveY, liveN)
                }
            }
            if (grouped) c.restore()
        }
    }

    /** Draws a layer's photos; [edit] stands in for the one at [editIdx] (or goes last when that is -1). */
    private fun drawPhotos(c: Canvas, layer: Layer, edit: PlacedImage?, editIdx: Int) {
        var drewEdit = false
        for (j in layer.photos.indices) {
            if (edit != null && j == editIdx) {
                drawPhoto(c, edit)
                drewEdit = true
            } else {
                drawPhoto(c, layer.photos[j])
            }
        }
        if (edit != null && !drewEdit) drawPhoto(c, edit)
    }

    private fun drawPhoto(c: Canvas, p: PlacedImage) {
        if (p.bmp.isRecycled) return
        c.drawBitmap(p.bmp, null, android.graphics.RectF(p.left, p.top, p.right, p.bottom), inkPaint)
    }

    /** One layer as it exports: photos, then ink, at the layer's opacity. Hidden layers draw nothing. */
    private fun drawLayerTo(c: Canvas, layer: Layer) {
        if (!layer.visible || layer.ink.isRecycled || !layer.hasContent) return
        val grouped = layer.alpha < 0.995f
        if (grouped) c.saveLayerAlpha(0f, 0f, side.toFloat(), side.toFloat(), (layer.alpha * 255f).roundToInt().coerceIn(0, 255))
        drawPhotos(c, layer, null, -1)
        c.drawBitmap(layer.ink, 0f, 0f, inkPaint)
        if (grouped) c.restore()
    }

    // ---- eyedropper ----------------------------------------------------------------------------

    /** True while the eyedropper is armed: the next touch on the page picks a colour instead of drawing. */
    private var eyedropState by mutableStateOf(false)
    val eyedrop: Boolean get() = eyedropState
    var eyePick by mutableStateOf<EyePick?>(null)
        private set

    fun setEyedrop(on: Boolean) {
        if (on) {
            if (drawing) endStroke()
            commitPlaced()
        }
        eyedropState = on
        eyePick = null
        frame++
    }

    /** Finger at screen ([sx], [sy]); ([nx], [ny]) is the same spot on the page (0..1, outside means off the page). */
    fun eyeMove(sx: Float, sy: Float, nx: Float, ny: Float, partner: Bitmap?) {
        val c = if (nx in 0f..1f && ny in 0f..1f) sampleAt(nx, ny, partner) else 0
        eyePick = EyePick(sx, sy, c)
    }

    /** Finger lifted: take the colour (if there was one), switch the eraser off, and disarm. True if a colour was set. */
    fun eyeCommit(): Boolean {
        val p = eyePick
        eyePick = null
        eyedropState = false
        frame++
        if (p == null || (p.argb ushr 24) == 0) return false
        setColor(p.argb)
        pushRecent(p.argb)
        eraserState = false
        return true
    }

    /** What you see at that point: paper, their layer, then each visible layer's photos and ink. 0 when it is clear. */
    private fun sampleAt(nx: Float, ny: Float, partner: Bitmap?): Int {
        if (!canDraw()) return 0
        val x = nx * side
        val y = ny * side
        val xi = x.toInt().coerceIn(0, side - 1)
        val yi = y.toInt().coerceIn(0, side - 1)
        var out = paper.argb ?: 0
        if (partner != null && !partner.isRecycled && partner.width > 0 && partner.height > 0) {
            val px = (nx * partner.width).toInt().coerceIn(0, partner.width - 1)
            val py = (ny * partner.height).toInt().coerceIn(0, partner.height - 1)
            out = blendOver(out, partner.getPixel(px, py), 1f)
        }
        for (layer in layers) {
            if (!layer.visible || layer.ink.isRecycled) continue
            for (p in layer.photos) {
                if (p.bmp.isRecycled || x < p.left || x > p.right || y < p.top || y > p.bottom) continue
                val bx = ((x - p.left) / p.w * p.bmp.width).toInt().coerceIn(0, p.bmp.width - 1)
                val by = ((y - p.top) / p.h * p.bmp.height).toInt().coerceIn(0, p.bmp.height - 1)
                out = blendOver(out, p.bmp.getPixel(bx, by), layer.alpha)
            }
            out = blendOver(out, layer.ink.getPixel(xi, yi), layer.alpha)
        }
        return out
    }

    private fun blendOver(dst: Int, src: Int, scale: Float): Int {
        val sa = (src ushr 24) / 255f * scale
        if (sa <= 0f) return dst
        val da = (dst ushr 24) / 255f
        val oa = sa + da * (1f - sa)
        if (oa <= 0f) return 0
        fun ch(s: Int, d: Int) = ((s * sa + d * da * (1f - sa)) / oa).roundToInt().coerceIn(0, 255)
        return android.graphics.Color.argb(
            (oa * 255f).roundToInt().coerceIn(0, 255),
            ch(android.graphics.Color.red(src), android.graphics.Color.red(dst)),
            ch(android.graphics.Color.green(src), android.graphics.Color.green(dst)),
            ch(android.graphics.Color.blue(src), android.graphics.Color.blue(dst)),
        )
    }

    // ---- layers --------------------------------------------------------------------------------

    fun selectLayer(index: Int) {
        if (index !in layers.indices || index == activeState) return
        if (drawing) endStroke()
        commitPlaced()
        activeState = index
        syncFlags()
        frame++
    }

    /** Adds a layer on top and selects it. False at the limit or when memory is short. */
    fun addLayer(): Boolean {
        if (layers.size >= MAX_LAYERS || !canDraw()) return false
        if (drawing) endStroke()
        commitPlaced()
        val pair = allocate(side) ?: return false
        pair.first.eraseColor(0)
        pair.second.eraseColor(0)
        layers.add(Layer(pair.first, pair.second))
        layerCountState = layers.size
        activeState = layers.size - 1
        syncFlags()
        frame++
        return true
    }

    fun layerVisible(index: Int): Boolean = layers.getOrNull(index)?.visible ?: true

    fun layerOpacity(index: Int): Float = layers.getOrNull(index)?.alpha ?: 1f

    fun layerHasContent(index: Int): Boolean = layers.getOrNull(index)?.hasContent ?: false

    fun setLayerVisible(index: Int, visible: Boolean) {
        val l = layers.getOrNull(index) ?: return
        if (l.visible == visible) return
        if (!visible && index == activeState) {
            if (drawing) endStroke()
            commitPlaced()
        }
        l.visible = visible
        editGen++
        syncFlags()
        frame++
    }

    fun setLayerOpacity(index: Int, value: Float) {
        val l = layers.getOrNull(index) ?: return
        l.alpha = value.coerceIn(0.05f, 1f)
        editGen++
        frame++
    }

    /** Moves a layer to a new position in the stack (0 is the bottom). The selection stays on the same layer. */
    fun moveLayer(from: Int, to: Int) {
        if (from !in layers.indices || to !in layers.indices || from == to) return
        if (drawing) endStroke()
        val a = activeState
        val l = layers.removeAt(from)
        layers.add(to, l)
        activeState = when {
            a == from -> to
            from < a && a <= to -> a - 1
            to <= a && a < from -> a + 1
            else -> a
        }
        editGen++
        syncFlags()
        frame++
    }

    /** Deletes a layer with its strokes and photos. The last layer cannot be deleted (use Clear). */
    fun deleteLayer(index: Int): Boolean {
        if (layers.size <= 1 || index !in layers.indices) return false
        if (drawing) endStroke()
        // A photo being edited belongs to the selected layer; set it down first.
        commitPlaced()
        val gone = layers.removeAt(index)
        gone.recycle()
        layerCountState = layers.size
        activeState = when {
            index < activeState -> activeState - 1
            index == activeState -> index.coerceAtMost(layers.size - 1)
            else -> activeState
        }.coerceIn(0, layers.size - 1)
        editGen++
        syncFlags()
        frame++
        return true
    }

    /** Drops every layer but the first and puts the first back to empty bitmaps. */
    private fun collapseLayers() {
        while (layers.size > 1) {
            val l = layers.removeAt(layers.size - 1)
            while (l.undo.isNotEmpty()) release(l.undo.removeAt(0))
            while (l.redo.isNotEmpty()) release(l.redo.removeAt(0))
            l.recycle()
        }
        val first = layers[0]
        for (p in first.photos) if (!p.bmp.isRecycled) p.bmp.recycle()
        first.photos.clear()
        first.visible = true
        first.alpha = 1f
        layerCountState = 1
        activeState = 0
        placed?.let { if (!it.bmp.isRecycled && placedIdx < 0) it.bmp.recycle() }
        placed = null
        placedIdx = -1
    }

    // ---- photos --------------------------------------------------------------------------------

    /**
     * Starts placing [bitmap] on the selected layer, centred and about 60 % of the page. Takes ownership.
     * False when the layer already holds [MAX_PHOTOS] photos (the bitmap is recycled).
     */
    fun beginPlace(bitmap: Bitmap): Boolean {
        if (!canDraw() || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return false
        if (drawing) endStroke()
        commitPlaced()
        // Photos sit under a layer's drawing. If this layer already has drawing and there is room, the photo
        // goes on a fresh layer above it, so it lands over what is there. Otherwise it goes under it.
        if (cur.baseInk || cur.strokes.isNotEmpty()) addLayer()
        if (cur.photos.size >= MAX_PHOTOS) {
            bitmap.recycle()
            return false
        }
        cur.visible = true
        val fit = side * 0.6f / maxOf(bitmap.width, bitmap.height).toFloat()
        val w = bitmap.width * fit
        val h = bitmap.height * fit
        placed = PlacedImage(bitmap, side / 2f, side / 2f, w, h)
        placedIdx = -1
        frame++
        return true
    }

    /** Throws away the edit in progress: a new photo is dropped, a selected one goes back to where it was. */
    fun cancelPlaced() {
        val p = placed ?: return
        placed = null
        if (placedIdx < 0 && !p.bmp.isRecycled) p.bmp.recycle()
        placedIdx = -1
        frame++
    }

    /** The Remove button: a new photo is dropped; a selected one is deleted from the layer (undoable). */
    fun removePlaced() {
        val p = placed ?: return
        val idx = placedIdx
        if (idx < 0) {
            cancelPlaced()
            return
        }
        placed = null
        placedIdx = -1
        val layer = cur
        val orig = layer.photos.getOrNull(idx)
        if (orig != null) {
            layer.photos.removeAt(idx)
            pushUndo(Undo.PhotoRemove(orig, idx))
            editGen++
            syncFlags()
        }
        frame++
    }

    /** True when a photo of the selected (visible) layer lies at ([x], [y]) in ink pixels. */
    fun photoAt(x: Float, y: Float): Boolean = photoIndexAt(x, y) >= 0

    private fun photoIndexAt(x: Float, y: Float): Int {
        val layer = cur
        if (!layer.visible) return -1
        for (i in layer.photos.indices.reversed()) {
            val p = layer.photos[i]
            if (x >= p.left && x <= p.right && y >= p.top && y <= p.bottom) return i
        }
        return -1
    }

    /** Picks the topmost photo of the selected layer at ([x], [y]) so it can be moved, resized or removed. */
    fun selectPhotoAt(x: Float, y: Float): Boolean {
        if (placed != null) return false
        val i = photoIndexAt(x, y)
        if (i < 0) return false
        if (drawing) endStroke()
        placed = cur.photos[i]
        placedIdx = i
        frame++
        return true
    }

    /** Which handle of the photo is at ([x], [y]) in ink pixels; (0,0) is the body. Null when outside. */
    fun hitPlaced(x: Float, y: Float, radius: Float): Pair<Int, Int>? {
        val p = placed ?: return null
        var best: Pair<Int, Int>? = null
        var bestD = radius * radius
        for (hy in -1..1) for (hx in -1..1) {
            if (hx == 0 && hy == 0) continue
            val dx = x - (p.cx + hx * p.w / 2f)
            val dy = y - (p.cy + hy * p.h / 2f)
            val d = dx * dx + dy * dy
            if (d <= bestD) {
                bestD = d
                best = hx to hy
            }
        }
        if (best != null) return best
        if (x >= p.left && x <= p.right && y >= p.top && y <= p.bottom) return 0 to 0
        return null
    }

    /** Moves or resizes the photo by a drag of ([dx], [dy]) ink pixels on handle [hit]. */
    fun dragPlaced(hit: Pair<Int, Int>, dx: Float, dy: Float) {
        val p = placed ?: return
        val (hx, hy) = hit
        val minSide = 24f
        var cx = p.cx
        var cy = p.cy
        var w = p.w
        var h = p.h
        if (hx == 0 && hy == 0) {
            cx = (cx + dx).coerceIn(0f, side.toFloat())
            cy = (cy + dy).coerceIn(0f, side.toFloat())
        } else if (hx != 0 && hy != 0) {
            val f = (1f + ((hx * dx) / p.w + (hy * dy) / p.h) / 2f).coerceAtLeast(0.05f)
            val nw = (p.w * f).coerceAtLeast(minSide)
            val nh = (p.h * f).coerceAtLeast(minSide)
            val ox = p.cx - hx * p.w / 2f
            val oy = p.cy - hy * p.h / 2f
            cx = ox + hx * nw / 2f
            cy = oy + hy * nh / 2f
            w = nw
            h = nh
        } else {
            if (hx != 0) {
                val nw = (p.w + hx * dx).coerceAtLeast(minSide)
                cx = (p.cx - hx * p.w / 2f) + hx * nw / 2f
                w = nw
            }
            if (hy != 0) {
                val nh = (p.h + hy * dy).coerceAtLeast(minSide)
                cy = (p.cy - hy * p.h / 2f) + hy * nh / 2f
                h = nh
            }
        }
        placed = p.copy(cx = cx, cy = cy, w = w, h = h)
        frame++
    }

    /** Sets the photo down on the selected layer (under its drawing). One undo step. */
    fun commitPlaced(): Boolean {
        val p = placed ?: return false
        val idx = placedIdx
        placed = null
        placedIdx = -1
        if (p.bmp.isRecycled || !canDraw()) {
            frame++
            return false
        }
        val layer = cur
        val orig = if (idx >= 0) layer.photos.getOrNull(idx) else null
        if (idx >= 0 && orig != null) {
            val same = orig.cx == p.cx && orig.cy == p.cy && orig.w == p.w && orig.h == p.h
            if (same) {
                frame++
                return true
            }
            layer.photos[idx] = p
            pushUndo(Undo.PhotoEdit(orig, p))
        } else {
            layer.photos.add(p)
            pushUndo(Undo.PhotoAdd(p, layer.photos.size - 1))
        }
        editGen++
        syncFlags()
        frame++
        return true
    }

    fun beginStroke(x: Float, y: Float) {
        if (!canDraw() || drawing) return
        // Drawing on a hidden layer would be invisible, so it shows the layer again.
        if (!cur.visible) cur.visible = true
        val nx = x.coerceIn(0f, 1f)
        val ny = y.coerceIn(0f, 1f)
        val style = currentStyle()
        val seed = nextSeed++
        activeStyle = style
        activeSeed = seed
        liveN = 0
        val px = nx * side
        val py = ny * side
        rawX = px
        rawY = py
        smoothX = px
        smoothY = py
        if (isStampStyle(style)) {
            liveBrush = null
            val painter = StampPainter(inkCanvas, style, seed)
            liveStamp = painter
            painter.start(px, py)
        } else {
            liveStamp = null
            liveBrush = PathBrush(style, seed)
        }
        addLive(px, py)
        live = true
        drawing = true
        if (eraser) cursor = DrawPt(nx, ny)
        frame++
    }

    fun moveStroke(x: Float, y: Float) {
        if (!live) return
        val nx = x.coerceIn(0f, 1f)
        val ny = y.coerceIn(0f, 1f)
        if (eraser) cursor = DrawPt(nx, ny)
        if (liveN >= MAX_POINTS) {
            frame++
            return
        }
        val px = nx * side
        val py = ny * side
        val dx = px - rawX
        val dy = py - rawY
        val minDist = (MIN_DIST / viewScale).coerceAtLeast(0.3f)
        if (dx * dx + dy * dy < minDist * minDist) {
            if (eraser) frame++
            return
        }
        rawX = px
        rawY = py
        // Light stabilisation: the pen point trails the finger a little and the lag shrinks
        // when the finger stops, which irons out hand shake without a visible delay.
        smoothX += (px - smoothX) * FOLLOW
        smoothY += (py - smoothY) * FOLLOW
        val ex = smoothX - liveX[liveN - 1]
        val ey = smoothY - liveY[liveN - 1]
        if (ex * ex + ey * ey < 0.04f) {
            if (eraser) frame++
            return
        }
        addLive(smoothX, smoothY)
        liveStamp?.extend(smoothX, smoothY)
        frame++
    }

    /** Throws the live stroke away (a second finger landed, so it was a pinch). */
    fun cancelStroke() {
        if (!live) return
        val hadStamp = liveStamp != null
        resetLive()
        cursor = null
        // Stamps were painted into the ink as they came. Replay puts the page back.
        if (hadStamp) rebuild() else frame++
    }

    fun endStroke() {
        if (!live) return
        val style = activeStyle
        val seed = activeSeed
        val stamp = liveStamp
        val brush = liveBrush
        val n = liveN
        // Catch the trailing pen point up to the finger so the line ends where it was lifted.
        if (n < MAX_POINTS && n > 0) {
            val ex = rawX - liveX[n - 1]
            val ey = rawY - liveY[n - 1]
            if (ex * ex + ey * ey >= 0.25f) {
                addLive(rawX, rawY)
                stamp?.extend(rawX, rawY)
            }
        }
        val count = liveN
        val points = ArrayList<DrawPt>(count)
        val inv = 1f / side
        for (i in 0 until count) points.add(DrawPt(liveX[i] * inv, liveY[i] * inv))
        try {
            if (stamp != null) {
                stamp.finish()
            } else if (brush != null && count > 0) {
                brush.draw(inkCanvas, liveX, liveY, count)
            }
        } catch (_: Exception) {
            // A bad segment should not drop the points already stored.
        } catch (_: OutOfMemoryError) {
            // Same. The stroke list still undoes what did land.
        }
        resetLive()
        cursor = null
        if (style == null || points.isEmpty()) {
            syncFlags()
            frame++
            return
        }
        commit(
            DrawStroke(
                points = points,
                kind = style.kind,
                colorArgb = style.colorArgb,
                sizePx = style.sizePx,
                opacity = style.opacity,
                erase = style.erase,
                seed = seed,
            ),
        )
    }

    private fun addLive(x: Float, y: Float) {
        if (liveN == liveX.size) {
            liveX = liveX.copyOf(liveN * 2)
            liveY = liveY.copyOf(liveN * 2)
        }
        liveX[liveN] = x
        liveY[liveN] = y
        liveN++
    }

    private fun resetLive() {
        live = false
        drawing = false
        liveN = 0
        liveBrush = null
        liveStamp = null
        activeStyle = null
    }

    fun undo() {
        if (drawing) endStroke()
        if (placed != null) {
            cancelPlaced()
            return
        }
        if (undo.isEmpty()) return
        val op = undo.removeAt(undo.lastIndex)
        when (op) {
            is Undo.Add -> {
                strokes.removeAll { it === op.stroke }
                redo.add(op)
                rebuild()
            }
            is Undo.Clear -> {
                strokes.clear()
                strokes.addAll(op.strokes)
                restoreBase(op.base, op.hadBase)
                cur.photos.clear()
                cur.photos.addAll(op.photos)
                redo.add(op)
                rebuild()
            }
            is Undo.PhotoAdd -> {
                cur.photos.removeAll { it === op.photo }
                redo.add(op)
                rebuild()
            }
            is Undo.PhotoRemove -> {
                cur.photos.add(op.index.coerceIn(0, cur.photos.size), op.photo)
                redo.add(op)
                rebuild()
            }
            is Undo.PhotoEdit -> {
                val i = cur.photos.indexOfFirst { it === op.after }
                if (i >= 0) cur.photos[i] = op.before
                redo.add(op)
                rebuild()
            }
        }
        editGen++
    }

    fun redo() {
        if (drawing) endStroke()
        commitPlaced()
        if (redo.isEmpty()) return
        val op = redo.removeAt(redo.lastIndex)
        when (op) {
            is Undo.Add -> {
                strokes.add(op.stroke)
                undo.add(op)
                rebuild()
            }
            is Undo.Clear -> {
                strokes.clear()
                wipeBase()
                cur.photos.clear()
                undo.add(op)
                rebuild()
            }
            is Undo.PhotoAdd -> {
                cur.photos.add(op.index.coerceIn(0, cur.photos.size), op.photo)
                undo.add(op)
                rebuild()
            }
            is Undo.PhotoRemove -> {
                cur.photos.removeAll { it === op.photo }
                undo.add(op)
                rebuild()
            }
            is Undo.PhotoEdit -> {
                val i = cur.photos.indexOfFirst { it === op.before }
                if (i >= 0) cur.photos[i] = op.after
                undo.add(op)
                rebuild()
            }
        }
        editGen++
    }

    fun clear() {
        if (drawing) endStroke()
        cancelPlaced()
        if (!curHasInk()) return
        val snap = copyBase()
        pushUndo(Undo.Clear(strokes.toList(), snap, snap != null, cur.photos.toList()))
        cur.photos.clear()
        strokes.clear()
        wipeBase()
        ink.eraseColor(0)
        editGen++
        syncFlags()
        frame++
    }

    /** Drops pixels and history. Tool choices stay. */
    fun wipe() {
        resetLive()
        cursor = null
        collapseLayers()
        strokes.clear()
        while (undo.isNotEmpty()) release(undo.removeAt(0))
        while (redo.isNotEmpty()) release(redo.removeAt(0))
        wipeBase()
        if (!ink.isRecycled) ink.eraseColor(0)
        editGen = 0
        savedGen = 0
        syncFlags()
        frame++
    }

    fun generation(): Int = editGen

    fun markSaved(gen: Int) {
        savedGen = gen
    }

    fun needsSave(): Boolean = editGen != savedGen && hasInk()

    /** True when this phone's layer has strokes. The partner layer is not included. */
    fun hasLayer(): Boolean = curHasInk()

    /**
     * Replaces this phone's ink with [source], scaled to the paper.
     * Undo history is dropped. Tool choices stay. Call on the main thread.
     * A null source leaves the layer clear. Does not count as an unsaved edit.
     */
    fun installInk(source: Bitmap?) {
        if (!canDraw()) return
        resetLive()
        cursor = null
        collapseLayers()
        strokes.clear()
        while (undo.isNotEmpty()) release(undo.removeAt(0))
        while (redo.isNotEmpty()) release(redo.removeAt(0))
        if (!base.isRecycled) base.eraseColor(0)
        if (!ink.isRecycled) ink.eraseColor(0)
        val usable = source != null && !source.isRecycled && source.width > 0 && source.height > 0
        if (usable && source != null) {
            try {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val dst = Rect(0, 0, side, side)
                baseCanvas.drawBitmap(source, null, dst, paint)
                inkCanvas.drawBitmap(base, 0f, 0f, null)
                baseInk = true
            } catch (_: Exception) {
                if (!base.isRecycled) base.eraseColor(0)
                if (!ink.isRecycled) ink.eraseColor(0)
                baseInk = false
            } catch (_: OutOfMemoryError) {
                if (!base.isRecycled) base.eraseColor(0)
                if (!ink.isRecycled) ink.eraseColor(0)
                baseInk = false
            }
        } else {
            baseInk = false
        }
        editGen = 0
        savedGen = 0
        syncFlags()
        frame++
    }

    /**
     * A copy of this phone's ink only, transparent where there is no stroke.
     * Call on the main thread. The caller recycles the copy.
     */
    fun exportLayer(commit: Boolean = true): Bitmap? {
        if (!canDraw()) return null
        endStroke()
        // The autosave passes false, so a photo still being placed is not set down early.
        if (commit) commitPlaced()
        if (!hasInk()) return null
        return flattenLayers()
    }

    /** All layers with ink, in order, on a transparent square. Null when memory is short. */
    private fun flattenLayers(): Bitmap? {
        val out = try {
            Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return null
        }
        return try {
            val canvas = Canvas(out)
            for (layer in layers) drawLayerTo(canvas, layer)
            out
        } catch (_: Exception) {
            if (!out.isRecycled) out.recycle()
            null
        } catch (_: OutOfMemoryError) {
            if (!out.isRecycled) out.recycle()
            null
        }
    }

    /**
     * Paper, then [partner] (their layer), then this phone's ink on top.
     * Null when both layers are empty. Call on the main thread. The caller recycles it.
     * This is the picture Saved drawings keeps. It is never uploaded.
     */
    fun renderComposite(partner: Bitmap?): Bitmap? {
        if (!canDraw()) return null
        endStroke()
        commitPlaced()
        val mine = hasInk()
        val theirs = partner != null && !partner.isRecycled && partner.width > 0 && partner.height > 0
        if (!mine && !theirs) return null
        val out = try {
            Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return null
        }
        return try {
            val canvas = Canvas(out)
            val bg = paper.argb
            if (bg == null) out.eraseColor(0) else canvas.drawColor(bg)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (theirs && partner != null) {
                canvas.drawBitmap(partner, null, Rect(0, 0, side, side), paint)
            }
            if (mine) for (layer in layers) drawLayerTo(canvas, layer)
            out
        } catch (_: Exception) {
            if (!out.isRecycled) out.recycle()
            null
        } catch (_: OutOfMemoryError) {
            if (!out.isRecycled) out.recycle()
            null
        }
    }

    /** Paper composited under the ink. Call on the main thread; the copy is independent after return. */
    fun renderExport(): Bitmap? {
        if (!canDraw()) return null
        endStroke()
        commitPlaced()
        if (!hasInk()) return null
        val out = try {
            Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return null
        }
        return try {
            val canvas = Canvas(out)
            val bg = paper.argb
            if (bg == null) out.eraseColor(0) else canvas.drawColor(bg)
            for (layer in layers) drawLayerTo(canvas, layer)
            out
        } catch (_: Exception) {
            out.recycle()
            null
        } catch (_: OutOfMemoryError) {
            out.recycle()
            null
        }
    }

    override fun onCleared() {
        resetLive()
        while (undo.isNotEmpty()) release(undo.removeAt(0))
        while (redo.isNotEmpty()) release(redo.removeAt(0))
        placed?.let { if (!it.bmp.isRecycled) it.bmp.recycle() }
        placed = null
        for (layer in layers) layer.recycle()
    }

    private fun commit(stroke: DrawStroke) {
        pushUndo(Undo.Add(stroke))
        strokes.add(stroke)
        while (strokes.size > MAX_STROKES) {
            val old = strokes.first()
            try {
                replayStroke(baseCanvas, old, side)
            } catch (_: Exception) {
                break
            } catch (_: OutOfMemoryError) {
                break
            }
            strokes.removeAt(0)
            baseInk = true
        }
        editGen++
        syncFlags()
        frame++
    }

    private fun rebuild() {
        if (ink.isRecycled) return
        ink.eraseColor(0)
        if (baseInk && !base.isRecycled) inkCanvas.drawBitmap(base, 0f, 0f, null)
        for (stroke in strokes) {
            try {
                replayStroke(inkCanvas, stroke, side)
            } catch (_: Exception) {
                break
            } catch (_: OutOfMemoryError) {
                break
            }
        }
        syncFlags()
        frame++
    }

    private fun pushUndo(op: Undo) {
        undo.add(op)
        while (undo.size > MAX_UNDO) release(undo.removeAt(0))
        while (redo.isNotEmpty()) release(redo.removeAt(0))
    }

    private fun restoreBase(copy: Bitmap?, had: Boolean) {
        base.eraseColor(0)
        if (had && copy != null && !copy.isRecycled) {
            baseCanvas.drawBitmap(copy, 0f, 0f, null)
            baseInk = true
        } else {
            baseInk = false
        }
    }

    private fun wipeBase() {
        if (!base.isRecycled) base.eraseColor(0)
        baseInk = false
    }

    private fun copyBase(): Bitmap? {
        if (!baseInk || base.isRecycled) return null
        return try {
            base.copy(Bitmap.Config.ARGB_8888, true)
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun release(op: Undo) {
        when (op) {
            is Undo.Clear -> op.base?.let { if (!it.isRecycled) it.recycle() }
            else -> Unit
        }
    }

    private fun syncFlags() {
        canUndo = undo.isNotEmpty()
        canRedo = redo.isNotEmpty()
        empty = !hasInk()
    }

    /** Something would show on an export: a visible layer with drawing or photos. */
    private fun hasInk(): Boolean = layers.any { it.visible && it.hasContent }

    private fun curHasInk(): Boolean = cur.hasContent

    private fun currentStyle(): StrokeStyle = StrokeStyle(
        kind = if (eraser) BrushKind.Solid else brush,
        colorArgb = colorArgb,
        sizePx = sizePx.coerceIn(1f, 64f),
        opacity = opacity.coerceIn(0.05f, 1f),
        erase = eraser,
    )

    private sealed class Undo {
        class Add(val stroke: DrawStroke) : Undo()
        class Clear(val strokes: List<DrawStroke>, val base: Bitmap?, val hadBase: Boolean, val photos: List<PlacedImage>) : Undo()
        class PhotoAdd(val photo: PlacedImage, val index: Int) : Undo()
        class PhotoRemove(val photo: PlacedImage, val index: Int) : Undo()
        class PhotoEdit(val before: PlacedImage, val after: PlacedImage) : Undo()
    }

    private companion object {
        const val SIDE = 1024
        const val MAX_LAYERS = 3
        const val MAX_PHOTOS = 4
        const val MAX_STROKES = 200
        const val MAX_UNDO = 40
        const val MAX_POINTS = 8_000
        const val MIN_DIST = 2f
        const val FOLLOW = 0.55f
        const val MIN_ZOOM = 0.5f
        const val MAX_ZOOM = 8f
    }
}

internal fun bitmapToPng(bitmap: Bitmap): ByteArray? {
    return try {
        val out = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) return null
        out.toByteArray().takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}

private const val DEFAULT_COLOR = 0xFF3A7BD5.toInt()

private fun opaque(color: Int): Int = (color and 0xFFFFFF) or 0xFF000000.toInt()

private fun parseRecents(raw: String?): List<Int> {
    if (raw.isNullOrBlank()) return emptyList()
    val out = ArrayList<Int>(8)
    for (part in raw.split(',')) {
        val rgb = part.trim().toIntOrNull(16) ?: continue
        out.add(opaque(rgb))
        if (out.size == 8) break
    }
    return out
}

private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T {
    if (name.isNullOrEmpty()) return default
    return try {
        enumValueOf(name)
    } catch (_: Exception) {
        default
    }
}

private fun allocate(size: Int): Pair<Bitmap, Bitmap>? {
    val ink = try {
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    } catch (_: OutOfMemoryError) {
        return null
    }
    val base = try {
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    } catch (_: OutOfMemoryError) {
        ink.recycle()
        return null
    }
    return ink to base
}
