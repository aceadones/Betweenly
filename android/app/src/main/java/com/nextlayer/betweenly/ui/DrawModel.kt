package com.nextlayer.betweenly.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import java.io.ByteArrayOutputStream
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** A point in 0..1 of the paper, so a rotation does not stretch the line. */
internal data class DrawPt(val x: Float, val y: Float)

/** What a touch does on the paper. The eraser follows the brush type, size and opacity. */
internal enum class DrawTool { Brush, Eraser, Fill, Smudge, Blur }

/** One layer as the screen sees it. */
internal class LayerInfo(val id: Int, val visible: Boolean, val opacity: Float, val empty: Boolean)

/** A layer to draw on screen: its pixels, how strongly, and whether it is the one being drawn on. */
internal class LayerDraw(val image: ImageBitmap, val alpha: Float, val active: Boolean)

/** Where a picture being placed sits on the paper: centre and size as fractions of the paper, plus the turn. */
internal data class FloatXf(val cx: Float, val cy: Float, val scale: Float, val angle: Float)

/** Layers that changed since the last save, copied so they can be written off the main thread. */
internal class LayerSnapshot(val bitmaps: Map<Int, Bitmap>, val meta: String)

internal const val MAX_LAYERS = 7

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
        val size = (if (sizeRaw.isFinite()) sizeRaw else 8f).coerceIn(MIN_BRUSH, MAX_BRUSH)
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

/**
 * The in-progress drawing: up to [MAX_LAYERS] transparent layers, each a square bitmap.
 * A stroke is first drawn at full strength into one shared stroke bitmap and laid on the active
 * layer at its opacity when the finger lifts, so joins never darken and no stroke allocates.
 * Undo keeps only the rectangle a step touched, capped by bytes, so a long session cannot run out of memory.
 *
 * DATA-FLOW: none. Bytes leave the phone only when the screen calls [com.nextlayer.betweenly.DrawSend].
 */
/** Thinnest brush, for fine detail when zoomed in. */
internal const val MIN_BRUSH = 0.5f

/** Hard cap on the brush, in page pixels. The real limit is half the page; see [DrawingViewModel.maxBrush]. */
internal const val MAX_BRUSH = 1024f

internal class DrawingViewModel : ViewModel() {
    private var brushState by mutableStateOf(BrushKind.Solid)
    private var opacityState by mutableFloatStateOf(1f)
    private var softnessState by mutableFloatStateOf(0f)
    private var paperState by mutableStateOf(PaperKind.White)
    private var toolState by mutableStateOf(DrawTool.Brush)

    val brush: BrushKind get() = brushState
    var colorArgb by mutableIntStateOf(DEFAULT_COLOR)
        private set
    var sizePx by mutableFloatStateOf(8f)
        private set
    val opacity: Float get() = opacityState
    val paper: PaperKind get() = paperState
    val tool: DrawTool get() = toolState
    val eraser: Boolean get() = toolState == DrawTool.Eraser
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

    /** Bottom to top. */
    var layerList by mutableStateOf<List<LayerInfo>>(emptyList())
        private set
    var activeIndex by mutableIntStateOf(0)
        private set

    /** The picture being placed, or null. Moves with [floatXf] until placed or dropped. */
    var floatImage by mutableStateOf<ImageBitmap?>(null)
        private set
    var floatXf by mutableStateOf(FloatXf(0.5f, 0.5f, 0.8f, 0f))
        private set

    /** Colour picking: touch and slide over the page, lift to take the colour under the finger. */
    private var eyedropState by mutableStateOf(false)
    val eyedrop: Boolean get() = eyedropState
    var eyeAt by mutableStateOf<DrawPt?>(null)
        private set
    var eyeArgb by mutableIntStateOf(0)
        private set

    /** How the paper is turned and zoomed on screen. Not saved. */
    var viewScale by mutableFloatStateOf(1f)
    var viewRot by mutableFloatStateOf(0f)
    var viewTx by mutableFloatStateOf(0f)
    var viewTy by mutableFloatStateOf(0f)

    fun resetView() {
        viewScale = 1f
        viewRot = 0f
        viewTx = 0f
        viewTy = 0f
    }

    val viewMoved: Boolean
        get() = viewScale != 1f || viewRot != 0f || viewTx != 0f || viewTy != 0f

    val side: Int
    val alive: Boolean
    private val strokeBmp: Bitmap
    private val strokeCanvas: Canvas
    val strokeImage: ImageBitmap

    private class Layer(val id: Int, val bmp: Bitmap) {
        val img: ImageBitmap = bmp.asImageBitmap()
        val canvas = Canvas(bmp)
        var visible = true
        var opacity = 1f
        var empty = true
        var rev = 0
        var savedRev = -1
    }

    /** One undoable step: a rectangle of one layer. [data] holds the other side of the swap. */
    private class Patch(val group: Int, val layerId: Int, val rect: Rect, var data: Bitmap) {
        val bytes: Long get() = rect.width().toLong() * rect.height() * 4L
    }

    private val layers = ArrayList<Layer>()
    private val undoStack = ArrayDeque<Patch>()
    private val redoStack = ArrayDeque<Patch>()
    private var undoBytes = 0L
    private var nextLayerId = 1
    private var nextGroup = 1
    private var nextSeed = 1
    private var editGen = 0
    private var savedGen = 0
    private var loaded = false
    private var boundGen = Int.MIN_VALUE

    private var painter: StrokePainter? = null
    private var strokeStyle: StrokeStyle? = null
    private var strokeKind = BrushKind.Solid
    private var strokeErase = false
    private var strokeAlpha = 1f
    private var strokeLayer: Layer? = null
    private var strokeSeed = 1
    private var lastX = 0f
    private var lastY = 0f
    private val dirty = RectF()
    private var hasDirty = false
    private var strokeStarted = false
    private var beforeCopy: Bitmap? = null
    private var smudge: DrawPixelOps.SmudgeState? = null
    private var pixelDirty: Rect? = null
    private var floatBmp: Bitmap? = null

    private val srcPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
    private val clearPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val blitPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Strength the shared stroke bitmap is laid on the layer with, and how it is shown while drawing. */
    val liveAlpha: Float get() = strokeAlpha
    val liveErase: Boolean get() = strokeErase
    val liveLayer: Int get() = strokeLayer?.let { layers.indexOf(it) } ?: -1
    val liveStroke: Boolean get() = drawing && strokeLayer != null && (toolState == DrawTool.Brush || toolState == DrawTool.Eraser)

    val canExport: Boolean
        get() = alive && (drawing || !empty)

    init {
        var made: Bitmap? = null
        var stroke: Bitmap? = null
        for (s in intArrayOf(SIDE, SIDE / 2)) {
            try {
                made = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
                stroke = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
                break
            } catch (_: OutOfMemoryError) {
                made?.recycle()
                made = null
                stroke = null
            }
        }
        if (made == null || stroke == null) {
            alive = false
            side = 1
            strokeBmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            layers.add(Layer(nextLayerId++, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)))
        } else {
            alive = true
            side = made.width
            strokeBmp = stroke
            layers.add(Layer(nextLayerId++, made))
        }
        strokeBmp.eraseColor(0)
        strokeCanvas = Canvas(strokeBmp)
        strokeImage = strokeBmp.asImageBitmap()
        syncLayers()
    }

    fun canDraw(): Boolean = alive && side > 1 && !strokeBmp.isRecycled

    fun load(saved: DrawPrefs.Saved) {
        if (loaded) return
        loaded = true
        brushState = saved.brush
        colorArgb = saved.color
        sizePx = saved.size
        opacityState = saved.opacity
        paperState = saved.paper
        toolState = if (saved.eraser) DrawTool.Eraser else DrawTool.Brush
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
        sizePx = px.coerceIn(MIN_BRUSH, maxBrush())
    }

    /** The biggest brush: half the page, so one stroke can cover a large area. */
    fun maxBrush(): Float = max(64f, side / 2f).coerceAtMost(MAX_BRUSH)

    /** How soft the Solid brush edge is, 0 (sharp) to 1. */
    val softness: Float get() = softnessState
    fun setSoftness(value: Float) {
        softnessState = value.coerceIn(0f, 1f)
    }

    fun setOpacity(value: Float) {
        opacityState = value.coerceIn(0.05f, 1f)
    }

    fun setPaper(kind: PaperKind) {
        paperState = kind
    }

    fun setEraser(on: Boolean) {
        setTool(if (on) DrawTool.Eraser else DrawTool.Brush)
    }

    fun setEyedrop(on: Boolean) {
        if (drawing) endStroke()
        eyedropState = on
        eyeAt = null
        frame++
    }

    fun eyeMove(nx: Float, ny: Float, partner: Bitmap?) {
        val x = nx.coerceIn(0f, 1f)
        val y = ny.coerceIn(0f, 1f)
        eyeAt = DrawPt(x, y)
        eyeArgb = sampleAt(x, y, partner)
        frame++
    }

    /** Takes the colour last shown. False when the spot was clear. */
    fun eyeCommit(): Boolean {
        val c = eyeArgb
        val had = eyeAt != null
        eyedropState = false
        eyeAt = null
        frame++
        if (!had || (c ushr 24) == 0) return false
        setColor(c)
        pushRecent(c)
        return true
    }

    /** What is seen at that point: paper, their layer, then each visible layer. 0 when it is clear. */
    private fun sampleAt(nx: Float, ny: Float, partner: Bitmap?): Int {
        var out = paper.argb ?: 0
        if (partner != null && !partner.isRecycled && partner.width > 0 && partner.height > 0) {
            val px = (nx * (partner.width - 1)).roundToInt().coerceIn(0, partner.width - 1)
            val py = (ny * (partner.height - 1)).roundToInt().coerceIn(0, partner.height - 1)
            out = blendOver(out, partner.getPixel(px, py), 1f)
        }
        val x = (nx * (side - 1)).roundToInt().coerceIn(0, side - 1)
        val y = (ny * (side - 1)).roundToInt().coerceIn(0, side - 1)
        for (l in layers) {
            if (!l.visible || l.empty || l.bmp.isRecycled) continue
            out = blendOver(out, l.bmp.getPixel(x, y), l.opacity)
        }
        return out
    }

    private fun blendOver(dst: Int, src: Int, scale: Float): Int {
        val sa = ((src ushr 24) / 255f) * scale
        if (sa <= 0f) return dst
        val da = (dst ushr 24) / 255f
        val oa = sa + da * (1f - sa)
        if (oa <= 0f) return 0
        fun ch(shift: Int): Int {
            val s = (src shr shift) and 0xFF
            val d = (dst shr shift) and 0xFF
            return ((s * sa + d * da * (1f - sa)) / oa).roundToInt().coerceIn(0, 255)
        }
        return ((oa * 255f).roundToInt().coerceIn(0, 255) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    fun setTool(next: DrawTool) {
        if (drawing) endStroke()
        toolState = next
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

    // ---- layers ----

    val layerCount: Int get() = layers.size

    fun addLayer(): Boolean {
        if (!canDraw() || layers.size >= MAX_LAYERS) return false
        if (drawing) endStroke()
        val bmp = try {
            Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return false
        }
        val at = (activeIndex + 1).coerceIn(0, layers.size)
        layers.add(at, Layer(nextLayerId++, bmp))
        activeIndex = at
        editGen++
        syncLayers()
        return true
    }

    fun selectLayer(index: Int) {
        if (index !in layers.indices) return
        if (drawing) endStroke()
        activeIndex = index
        syncLayers()
    }

    fun deleteLayer(index: Int) {
        if (index !in layers.indices || drawing) return
        val gone = layers[index]
        if (layers.size == 1) {
            clearLayer(index)
            return
        }
        layers.removeAt(index)
        dropPatches(gone.id)
        if (!gone.bmp.isRecycled) gone.bmp.recycle()
        activeIndex = activeIndex.coerceIn(0, layers.size - 1)
        if (index < activeIndex) activeIndex--
        editGen++
        syncLayers()
    }

    fun moveLayer(index: Int, delta: Int) {
        val to = index + delta
        if (index !in layers.indices || to !in layers.indices || drawing) return
        val l = layers.removeAt(index)
        layers.add(to, l)
        if (activeIndex == index) activeIndex = to
        else if (activeIndex == to) activeIndex = index
        editGen++
        syncLayers()
    }

    fun setLayerVisible(index: Int, visible: Boolean) {
        val l = layers.getOrNull(index) ?: return
        l.visible = visible
        l.rev++
        editGen++
        syncLayers()
    }

    fun setLayerOpacity(index: Int, value: Float) {
        val l = layers.getOrNull(index) ?: return
        l.opacity = value.coerceIn(0.05f, 1f)
        l.rev++
        editGen++
        syncLayers()
    }

    fun clearLayer(index: Int) {
        val l = layers.getOrNull(index) ?: return
        if (drawing) endStroke()
        if (l.empty) return
        val group = nextGroup++
        pushPatch(group, l, Rect(0, 0, side, side))
        l.canvas.drawRect(0f, 0f, side.toFloat(), side.toFloat(), clearPaint)
        l.empty = true
        l.rev++
        editGen++
        syncLayers()
    }

    /** Clears every layer as one undo step. */
    fun clear() {
        if (drawing) endStroke()
        if (!hasInk()) return
        val group = nextGroup++
        for (l in layers) {
            if (l.empty) continue
            pushPatch(group, l, Rect(0, 0, side, side))
            l.canvas.drawRect(0f, 0f, side.toFloat(), side.toFloat(), clearPaint)
            l.empty = true
            l.rev++
        }
        editGen++
        syncLayers()
    }

    fun mergeDown(index: Int): Boolean {
        if (index <= 0 || index !in layers.indices || drawing) return false
        val top = layers[index]
        val under = layers[index - 1]
        if (!top.empty) {
            val p = Paint(Paint.FILTER_BITMAP_FLAG)
            p.alpha = (top.opacity * 255f).roundToInt().coerceIn(1, 255)
            under.canvas.drawBitmap(top.bmp, 0f, 0f, p)
            under.empty = false
        }
        layers.removeAt(index)
        if (!top.bmp.isRecycled) top.bmp.recycle()
        clearHistory()
        activeIndex = (index - 1).coerceIn(0, layers.size - 1)
        under.rev++
        editGen++
        syncLayers()
        return true
    }

    /** Layers to put on screen, bottom first. Hidden and empty ones are skipped. */
    fun layerDraws(): List<LayerDraw> {
        val out = ArrayList<LayerDraw>(layers.size)
        for ((i, l) in layers.withIndex()) {
            if (!l.visible) continue
            val live = drawing && strokeLayer === l
            if (l.empty && !live) continue
            out.add(LayerDraw(l.img, l.opacity, i == activeIndex))
        }
        return out
    }

    // ---- drawing ----

    fun beginStroke(x: Float, y: Float) {
        if (!canDraw() || drawing || floatImage != null) return
        val layer = layers.getOrNull(activeIndex) ?: return
        if (!layer.visible) return
        val nx = x.coerceIn(0f, 1f)
        val ny = y.coerceIn(0f, 1f)
        strokeLayer = layer
        lastX = nx * side
        lastY = ny * side
        hasDirty = false
        pixelDirty = null
        drawing = true
        cursor = DrawPt(nx, ny)
        when (toolState) {
            DrawTool.Brush, DrawTool.Eraser -> {
                val erase = toolState == DrawTool.Eraser
                val kind = brush
                strokeKind = kind
                strokeErase = erase
                strokeAlpha = opacity.coerceIn(0.05f, 1f) * when (kind) {
                    BrushKind.Marker -> 0.62f
                    BrushKind.Highlighter -> 0.34f
                    BrushKind.Watercolor -> 0.22f
                    else -> 1f
                }
                val style = StrokeStyle(
                    kind = kind,
                    colorArgb = if (erase) 0xFF000000.toInt() else colorArgb,
                    sizePx = sizePx.coerceIn(MIN_BRUSH, maxBrush()),
                    opacity = 1f,
                    erase = false,
                    softness = if (kind == BrushKind.Solid) softnessState else 0f,
                )
                strokeStyle = style
                strokeSeed = nextSeed++
                painter = StrokePainter(strokeCanvas, style, strokeSeed, strokeBmp, flat = true)
                painter?.start(lastX, lastY)
                grow(lastX, lastY)
            }
            DrawTool.Smudge, DrawTool.Blur -> {
                beforeCopy = try {
                    layer.bmp.copy(Bitmap.Config.ARGB_8888, false)
                } catch (_: OutOfMemoryError) {
                    null
                }
                if (beforeCopy == null) {
                    drawing = false
                    strokeLayer = null
                    cursor = null
                    return
                }
                if (toolState == DrawTool.Smudge) {
                    smudge = DrawPixelOps.SmudgeState(pixelRadius() * 2)
                    DrawPixelOps.smudgeStep(layer.bmp, smudge!!, lastX.roundToInt(), lastY.roundToInt(), smudgeStrength())
                } else {
                    stepBlur(layer, lastX, lastY)
                }
            }
            DrawTool.Fill -> {
                // A fill is a tap. See [tapFill].
                drawing = false
                strokeLayer = null
                cursor = null
                return
            }
        }
        frame++
    }

    fun moveStroke(x: Float, y: Float) {
        val layer = strokeLayer ?: return
        if (!drawing) return
        val nx = x.coerceIn(0f, 1f)
        val ny = y.coerceIn(0f, 1f)
        cursor = DrawPt(nx, ny)
        val px = nx * side
        val py = ny * side
        val dx = px - lastX
        val dy = py - lastY
        if (dx * dx + dy * dy < MIN_DIST * MIN_DIST) {
            frame++
            return
        }
        when (toolState) {
            DrawTool.Brush, DrawTool.Eraser -> {
                painter?.extend(px, py)
                grow(px, py)
            }
            DrawTool.Smudge -> {
                val st = smudge ?: return
                val step = (pixelRadius() * 0.35f).coerceAtLeast(2f)
                val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                val n = max(1, (dist / step).toInt())
                for (i in 1..n) {
                    val t = i / n.toFloat()
                    val r = DrawPixelOps.smudgeStep(
                        layer.bmp, st,
                        (lastX + dx * t).roundToInt(), (lastY + dy * t).roundToInt(), smudgeStrength(),
                    )
                    addPixelDirty(r)
                }
            }
            DrawTool.Blur -> {
                val step = (pixelRadius() * 0.4f).coerceAtLeast(2f)
                val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                val n = max(1, (dist / step).toInt())
                for (i in 1..n) {
                    val t = i / n.toFloat()
                    stepBlur(layer, lastX + dx * t, lastY + dy * t)
                }
            }
            DrawTool.Fill -> return
        }
        lastX = px
        lastY = py
        frame++
    }

    fun endStroke() {
        if (!drawing) return
        val layer = strokeLayer
        drawing = false
        cursor = null
        try {
            when (toolState) {
                DrawTool.Brush, DrawTool.Eraser -> finishBrush(layer)
                DrawTool.Smudge, DrawTool.Blur -> finishPixels(layer)
                DrawTool.Fill -> Unit
            }
        } catch (_: Exception) {
            clearStrokeBitmap()
        } catch (_: OutOfMemoryError) {
            clearStrokeBitmap()
        }
        painter = null
        strokeStyle = null
        strokeLayer = null
        smudge = null
        beforeCopy?.let { if (!it.isRecycled) it.recycle() }
        beforeCopy = null
        pixelDirty = null
        syncLayers()
        frame++
    }

    /** Abandons the stroke in progress without touching the layer. */
    fun cancelStroke() {
        if (!drawing) return
        val layer = strokeLayer
        val before = beforeCopy
        if (before != null && layer != null && !before.isRecycled) {
            layer.canvas.drawBitmap(before, 0f, 0f, srcPaint)
        }
        clearStrokeBitmap()
        drawing = false
        cursor = null
        painter = null
        strokeStyle = null
        strokeLayer = null
        smudge = null
        beforeCopy?.let { if (!it.isRecycled) it.recycle() }
        beforeCopy = null
        pixelDirty = null
        frame++
    }

    /** A tap with the fill tool: floods the area under the finger on the active layer. */
    fun tapFill(x: Float, y: Float) {
        if (!canDraw() || toolState != DrawTool.Fill || floatImage != null) return
        if (drawing) endStroke()
        val layer = layers.getOrNull(activeIndex) ?: return
        if (!layer.visible) return
        val px = (x.coerceIn(0f, 1f) * (side - 1)).roundToInt()
        val py = (y.coerceIn(0f, 1f) * (side - 1)).roundToInt()
        val flat = try {
            Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return
        }
        try {
            val c = Canvas(flat)
            for (l in layers) {
                if (!l.visible || l.empty) continue
                blitPaint.alpha = (l.opacity * 255f).roundToInt().coerceIn(1, 255)
                c.drawBitmap(l.bmp, 0f, 0f, blitPaint)
            }
            blitPaint.alpha = 255
            val src = IntArray(side * side)
            flat.getPixels(src, 0, side, 0, 0, side, side)
            val mask = DrawPixelOps.floodMask(src, side, px, py, FILL_TOLERANCE) ?: return
            val pad = Rect(
                max(0, mask.bounds.left - 3), max(0, mask.bounds.top - 3),
                min(side, mask.bounds.right + 3), min(side, mask.bounds.bottom + 3),
            )
            val group = nextGroup++
            pushPatch(group, layer, pad)
            DrawPixelOps.applyFill(layer.bmp, mask, side, colorArgb, opacity)
            layer.empty = false
            layer.rev++
            editGen++
        } catch (_: Exception) {
            // The layer keeps what it had.
        } catch (_: OutOfMemoryError) {
            // Same.
        } finally {
            if (!flat.isRecycled) flat.recycle()
        }
        syncLayers()
        frame++
    }

    private fun finishBrush(layer: Layer?) {
        painter?.finish()
        if (layer == null || !hasDirty || layer.bmp.isRecycled) {
            clearStrokeBitmap()
            return
        }
        val pad = (sizePx * 2f + 6f)
        val rect = Rect(
            max(0, (dirty.left - pad).toInt()), max(0, (dirty.top - pad).toInt()),
            min(side, (dirty.right + pad).toInt() + 1), min(side, (dirty.bottom + pad).toInt() + 1),
        )
        if (rect.width() <= 0 || rect.height() <= 0) {
            clearStrokeBitmap()
            return
        }
        pushPatch(nextGroup++, layer, rect)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        p.alpha = (strokeAlpha * 255f).roundToInt().coerceIn(1, 255)
        if (strokeErase) p.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        layer.canvas.drawBitmap(strokeBmp, rect, rect, p)
        strokeCanvas.drawRect(rect, clearPaint)
        layer.rev++
        editGen++
        if (strokeErase) layer.empty = DrawPixelOps.isEmpty(layer.bmp) else layer.empty = false
    }

    private fun finishPixels(layer: Layer?) {
        val rect = pixelDirty
        val before = beforeCopy
        if (layer == null || rect == null || before == null || rect.isEmpty()) return
        val crop = Bitmap.createBitmap(before, rect.left, rect.top, rect.width(), rect.height())
        pushPatchData(nextGroup++, layer, rect, crop)
        layer.rev++
        layer.empty = DrawPixelOps.isEmpty(layer.bmp)
        editGen++
    }

    private fun clearStrokeBitmap() {
        strokeBmp.eraseColor(0)
    }

    private fun grow(x: Float, y: Float) {
        if (!hasDirty) {
            dirty.set(x, y, x, y)
            hasDirty = true
        } else {
            dirty.union(x, y)
        }
    }

    private fun addPixelDirty(r: Rect?) {
        if (r == null) return
        val d = pixelDirty
        if (d == null) pixelDirty = Rect(r) else d.union(r)
    }

    private fun stepBlur(layer: Layer, x: Float, y: Float) {
        val r = DrawPixelOps.blurDisc(layer.bmp, x.roundToInt(), y.roundToInt(), pixelRadius(), blurStrength())
        addPixelDirty(r)
    }

    /** Radius of the round tool, in paper pixels, for the ring shown while it works. Zero for a brush. */
    fun toolRadiusPx(): Float = when (toolState) {
        DrawTool.Eraser -> sizePx / 2f
        DrawTool.Smudge, DrawTool.Blur -> pixelRadius().toFloat()
        else -> 0f
    }

    private fun pixelRadius(): Int = (sizePx * 0.8f).roundToInt().coerceIn(3, 52)
    private fun smudgeStrength(): Float = (0.25f + opacity * 0.6f).coerceIn(0.1f, 0.9f)
    private fun blurStrength(): Float = (0.2f + opacity * 0.5f).coerceIn(0.1f, 0.7f)

    // ---- undo ----

    fun undo() {
        if (drawing) endStroke()
        if (floatImage != null) return
        val top = undoStack.lastOrNull() ?: return
        val group = top.group
        while (undoStack.isNotEmpty() && undoStack.last().group == group) {
            val p = undoStack.removeAt(undoStack.lastIndex)
            undoBytes -= p.bytes
            swap(p)
            redoStack.add(p)
        }
        editGen++
        syncLayers()
        frame++
    }

    fun redo() {
        if (drawing) endStroke()
        if (floatImage != null) return
        val top = redoStack.lastOrNull() ?: return
        val group = top.group
        while (redoStack.isNotEmpty() && redoStack.last().group == group) {
            val p = redoStack.removeAt(redoStack.lastIndex)
            swap(p)
            undoStack.add(p)
            undoBytes += p.bytes
        }
        editGen++
        syncLayers()
        frame++
    }

    private fun swap(p: Patch) {
        val layer = layers.firstOrNull { it.id == p.layerId } ?: return
        if (layer.bmp.isRecycled || p.data.isRecycled) return
        val now = try {
            Bitmap.createBitmap(layer.bmp, p.rect.left, p.rect.top, p.rect.width(), p.rect.height())
        } catch (_: Exception) {
            return
        } catch (_: OutOfMemoryError) {
            return
        }
        layer.canvas.drawBitmap(p.data, p.rect.left.toFloat(), p.rect.top.toFloat(), srcPaint)
        p.data.recycle()
        p.data = now
        layer.empty = DrawPixelOps.isEmpty(layer.bmp)
        layer.rev++
    }

    /** Saves the current pixels of [rect] so the step can be undone. Call before changing them. */
    private fun pushPatch(group: Int, layer: Layer, rect: Rect) {
        val crop = try {
            Bitmap.createBitmap(layer.bmp, rect.left, rect.top, rect.width(), rect.height())
        } catch (_: Exception) {
            return
        } catch (_: OutOfMemoryError) {
            trimHistory(0L)
            return
        }
        pushPatchData(group, layer, Rect(rect), crop)
    }

    private fun pushPatchData(group: Int, layer: Layer, rect: Rect, data: Bitmap) {
        while (redoStack.isNotEmpty()) redoStack.removeAt(0).data.recycle()
        val p = Patch(group, layer.id, rect, data)
        undoStack.add(p)
        undoBytes += p.bytes
        trimHistory(MAX_UNDO_BYTES)
    }

    private fun trimHistory(limit: Long) {
        while (undoStack.isNotEmpty() && (undoBytes > limit || undoStack.size > MAX_UNDO_STEPS)) {
            val p = undoStack.removeAt(0)
            undoBytes -= p.bytes
            p.data.recycle()
        }
    }

    private fun dropPatches(layerId: Int) {
        val keep = ArrayList<Patch>()
        for (p in undoStack) {
            if (p.layerId == layerId) {
                undoBytes -= p.bytes
                p.data.recycle()
            } else keep.add(p)
        }
        undoStack.clear()
        undoStack.addAll(keep)
        val keepRedo = ArrayList<Patch>()
        for (p in redoStack) if (p.layerId == layerId) p.data.recycle() else keepRedo.add(p)
        redoStack.clear()
        redoStack.addAll(keepRedo)
    }

    private fun clearHistory() {
        while (undoStack.isNotEmpty()) undoStack.removeAt(0).data.recycle()
        while (redoStack.isNotEmpty()) redoStack.removeAt(0).data.recycle()
        undoBytes = 0L
    }

    // ---- placing a picture ----

    /** Starts placing [source] on the paper. The model keeps its own copy. */
    fun beginFloat(source: Bitmap) {
        if (!canDraw() || source.isRecycled) return
        if (drawing) endStroke()
        cancelFloat()
        val max = side
        val scale = min(1f, max / max(source.width, source.height).toFloat())
        val copy = try {
            if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    source, (source.width * scale).roundToInt().coerceAtLeast(1),
                    (source.height * scale).roundToInt().coerceAtLeast(1), true,
                )
            } else source.copy(Bitmap.Config.ARGB_8888, false)
        } catch (_: OutOfMemoryError) {
            null
        } ?: return
        floatBmp = copy
        floatImage = copy.asImageBitmap()
        floatXf = FloatXf(0.5f, 0.5f, 0.8f, 0f)
        frame++
    }

    fun floatSize(): Pair<Float, Float> {
        val b = floatBmp ?: return 0f to 0f
        val m = max(b.width, b.height).toFloat()
        return (b.width / m) to (b.height / m)
    }

    fun transformFloat(dx: Float, dy: Float, zoom: Float, turn: Float) {
        val cur = floatXf
        floatXf = FloatXf(
            (cur.cx + dx).coerceIn(-0.2f, 1.2f),
            (cur.cy + dy).coerceIn(-0.2f, 1.2f),
            (cur.scale * zoom).coerceIn(0.05f, 4f),
            cur.angle + turn,
        )
        frame++
    }

    fun turnFloat90() {
        val cur = floatXf
        floatXf = cur.copy(angle = cur.angle + (Math.PI / 2).toFloat())
        frame++
    }

    fun cancelFloat() {
        floatImage = null
        floatBmp?.let { if (!it.isRecycled) it.recycle() }
        floatBmp = null
        frame++
    }

    fun placeFloat() {
        val bmp = floatBmp ?: return
        val layer = layers.getOrNull(activeIndex)
        if (layer == null || !layer.visible) {
            cancelFloat()
            return
        }
        val xf = floatXf
        val (fw, fh) = floatSize()
        val w = fw * xf.scale * side
        val h = fh * xf.scale * side
        val cx = xf.cx * side
        val cy = xf.cy * side
        val m = android.graphics.Matrix()
        m.postTranslate(-bmp.width / 2f, -bmp.height / 2f)
        m.postScale(w / bmp.width, h / bmp.height)
        m.postRotate(Math.toDegrees(xf.angle.toDouble()).toFloat())
        m.postTranslate(cx, cy)
        val bounds = RectF(-0.5f * bmp.width, -0.5f * bmp.height, 0.5f * bmp.width, 0.5f * bmp.height)
        m.mapRect(bounds)
        val rect = Rect(
            max(0, bounds.left.toInt() - 2), max(0, bounds.top.toInt() - 2),
            min(side, bounds.right.toInt() + 3), min(side, bounds.bottom.toInt() + 3),
        )
        if (rect.width() > 0 && rect.height() > 0) {
            try {
                pushPatch(nextGroup++, layer, rect)
                layer.canvas.drawBitmap(bmp, m, blitPaint)
                layer.empty = false
                layer.rev++
                editGen++
            } catch (_: Exception) {
                // The layer keeps what it had.
            }
        }
        cancelFloat()
        syncLayers()
    }

    // ---- saving, sending, showing ----

    /** Drops pixels and history. Tool choices stay. */
    fun wipe() {
        painter = null
        strokeStyle = null
        strokeLayer = null
        drawing = false
        cursor = null
        beforeCopy?.let { if (!it.isRecycled) it.recycle() }
        beforeCopy = null
        cancelFloat()
        clearHistory()
        while (layers.size > 1) {
            val l = layers.removeAt(layers.lastIndex)
            if (!l.bmp.isRecycled) l.bmp.recycle()
        }
        val l = layers[0]
        if (!l.bmp.isRecycled) l.bmp.eraseColor(0)
        l.empty = true
        l.visible = true
        l.opacity = 1f
        l.rev++
        activeIndex = 0
        if (!strokeBmp.isRecycled) strokeBmp.eraseColor(0)
        editGen = 0
        savedGen = 0
        syncLayers()
        frame++
    }

    fun generation(): Int = editGen

    fun markSaved(gen: Int) {
        savedGen = gen
    }

    fun needsSave(): Boolean = editGen != savedGen && hasInk()

    /** True when this phone's layers have anything on them. The partner layer is not included. */
    fun hasLayer(): Boolean = hasInk()

    /**
     * Replaces everything with one layer holding [source], scaled to the paper.
     * Undo history is dropped. Tool choices stay. Call on the main thread.
     */
    fun installInk(source: Bitmap?) {
        if (!canDraw()) return
        wipe()
        val usable = source != null && !source.isRecycled && source.width > 0 && source.height > 0
        if (usable && source != null) {
            try {
                val l = layers[0]
                l.canvas.drawBitmap(source, null, Rect(0, 0, side, side), blitPaint)
                l.empty = DrawPixelOps.isEmpty(l.bmp)
            } catch (_: Exception) {
                layers[0].bmp.eraseColor(0)
                layers[0].empty = true
            } catch (_: OutOfMemoryError) {
                layers[0].bmp.eraseColor(0)
                layers[0].empty = true
            }
        }
        editGen = 0
        savedGen = 0
        syncLayers()
        frame++
    }

    /** Copies of the layers that changed since the last call, plus the layer list. Main thread; the caller recycles. */
    fun snapshotLayers(): LayerSnapshot? {
        if (!canDraw()) return null
        val copies = HashMap<Int, Bitmap>()
        try {
            for (l in layers) {
                if (l.rev == l.savedRev) continue
                copies[l.id] = l.bmp.copy(Bitmap.Config.ARGB_8888, false) ?: continue
                l.savedRev = l.rev
            }
        } catch (_: OutOfMemoryError) {
            for (b in copies.values) b.recycle()
            return null
        }
        val arr = JSONArray()
        for (l in layers) {
            arr.put(JSONObject().put("id", l.id).put("v", if (l.visible) 1 else 0).put("o", l.opacity.toDouble()))
        }
        val meta = JSONObject().put("active", activeIndex).put("next", nextLayerId).put("layers", arr).toString()
        return LayerSnapshot(copies, meta)
    }

    /** Rebuilds the layers from files read off the main thread. False when the data is unusable. */
    fun installLayers(meta: String, bitmaps: Map<Int, Bitmap>): Boolean {
        if (!canDraw()) return false
        val parsed = try {
            val root = JSONObject(meta)
            val arr = root.getJSONArray("layers")
            if (arr.length() == 0 || arr.length() > MAX_LAYERS) return false
            Triple(root, arr, root.optInt("active", 0))
        } catch (_: Exception) {
            return false
        }
        val (root, arr, active) = parsed
        wipe()
        val made = ArrayList<Layer>()
        try {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.getInt("id")
                val bmp = if (i == 0) layers[0].bmp else Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                val l = if (i == 0) Layer(id, bmp) else Layer(id, bmp)
                val src = bitmaps[id]
                if (src != null && !src.isRecycled) {
                    l.canvas.drawBitmap(src, null, Rect(0, 0, side, side), srcPaint)
                    l.empty = DrawPixelOps.isEmpty(l.bmp)
                }
                l.visible = o.optInt("v", 1) != 0
                l.opacity = o.optDouble("o", 1.0).toFloat().coerceIn(0.05f, 1f)
                l.savedRev = 0
                made.add(l)
            }
        } catch (_: Exception) {
            return false
        } catch (_: OutOfMemoryError) {
            return false
        }
        layers.clear()
        layers.addAll(made)
        nextLayerId = max(root.optInt("next", 1), (made.maxOfOrNull { it.id } ?: 0) + 1)
        activeIndex = active.coerceIn(0, layers.size - 1)
        editGen = 0
        savedGen = 0
        syncLayers()
        frame++
        return true
    }

    /** Ids of the layers now on the phone, so files of dropped layers can be deleted. */
    fun layerIds(): Set<Int> = layers.map { it.id }.toSet()

    /** All visible layers flattened, transparent where nothing is drawn. Main thread. The caller recycles. */
    fun exportLayer(): Bitmap? {
        if (!canDraw()) return null
        endStroke()
        if (!hasInk()) return null
        return flatten(withPaper = false, partner = null)
    }

    /** Paper, then [partner] (their layer), then this phone's layers on top. Null when both are empty. */
    fun renderComposite(partner: Bitmap?): Bitmap? {
        if (!canDraw()) return null
        endStroke()
        val theirs = partner != null && !partner.isRecycled && partner.width > 0 && partner.height > 0
        if (!hasInk() && !theirs) return null
        return flatten(withPaper = true, partner = if (theirs) partner else null)
    }

    /** Paper composited under the layers. */
    fun renderExport(): Bitmap? {
        if (!canDraw()) return null
        endStroke()
        if (!hasInk()) return null
        return flatten(withPaper = true, partner = null)
    }

    private fun flatten(withPaper: Boolean, partner: Bitmap?): Bitmap? {
        val out = try {
            Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return null
        }
        return try {
            val canvas = Canvas(out)
            val bg = paper.argb
            if (withPaper && bg != null) canvas.drawColor(bg) else out.eraseColor(0)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (partner != null) canvas.drawBitmap(partner, null, Rect(0, 0, side, side), paint)
            for (l in layers) {
                if (!l.visible || l.empty) continue
                paint.alpha = (l.opacity * 255f).roundToInt().coerceIn(1, 255)
                canvas.drawBitmap(l.bmp, 0f, 0f, paint)
            }
            out
        } catch (_: Exception) {
            if (!out.isRecycled) out.recycle()
            null
        } catch (_: OutOfMemoryError) {
            if (!out.isRecycled) out.recycle()
            null
        }
    }

    override fun onCleared() {
        painter = null
        clearHistory()
        cancelFloat()
        for (l in layers) if (!l.bmp.isRecycled) l.bmp.recycle()
        if (!strokeBmp.isRecycled) strokeBmp.recycle()
    }

    private fun syncLayers() {
        layerList = layers.map { LayerInfo(it.id, it.visible, it.opacity, it.empty) }
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
        empty = !hasInk()
    }

    private fun hasInk(): Boolean = layers.any { !it.empty }

    private companion object {
        const val SIDE = 1024
        const val MAX_UNDO_BYTES = 80L * 1024 * 1024
        const val MAX_UNDO_STEPS = 80
        const val MIN_DIST = 2f
        const val FILL_TOLERANCE = 36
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

