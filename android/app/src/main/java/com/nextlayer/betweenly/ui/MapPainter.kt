package com.nextlayer.betweenly.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.runtime.mutableIntStateOf
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Map colours. Night is plum and wine with indigo water, so the map belongs to the rest of the app. */
internal class MapLook(
    val land: Int, val green: Int, val sand: Int, val water: Int, val building: Int, val border: Int, val rail: Int,
    val footway: Int, val minor: Int, val middle: Int, val main: Int, val motorway: Int, val casing: Int,
    val ink: Int, val inkSoft: Int, val inkWater: Int, val halo: Int,
) {
    companion object {
        private fun c(v: Long) = v.toInt()
        val night = MapLook(
            land = c(0xFF23131E), green = c(0xFF1F2A28), sand = c(0xFF33242A), water = c(0xFF161D3D), building = c(0xFF301D2B),
            border = c(0xFF8A5A74), rail = c(0xFF4A3444), footway = c(0xFF46303F), minor = c(0xFF412B3A), middle = c(0xFF533649),
            main = c(0xFF6C4359), motorway = c(0xFF94506B), casing = c(0xFF1A0C15),
            ink = c(0xFFF6DFE6), inkSoft = c(0xFFC7A3B1), inkWater = c(0xFF8FA0E0), halo = c(0xE6190C14),
        )
        val day = MapLook(
            land = c(0xFFFBF2F1), green = c(0xFFDCEBD3), sand = c(0xFFF7EBD3), water = c(0xFFBCDCEE), building = c(0xFFF1E1E1),
            border = c(0xFFB98A9A), rail = c(0xFFD9C6CB), footway = c(0xFFEBD8DB), minor = c(0xFFFFFFFF), middle = c(0xFFFFFFFF),
            main = c(0xFFFFE9C9), motorway = c(0xFFFFCDA6), casing = c(0xFFE6CFD4),
            ink = c(0xFF3A1622), inkSoft = c(0xFF7A5460), inkWater = c(0xFF3E6E92), halo = c(0xF2FFFFFF),
        )
    }
}

/** A name with its place on screen worked out, ready to draw at any camera position. */
internal class PlacedName(val name: MapName, val paint: Paint, val halo: Paint, val dot: Boolean, val bornAt: Long)

/**
 * Turns map squares into picture tiles in the background and keeps them. The screen only copies pictures,
 * so dragging costs the same however busy the city is. DATA-FLOW: see [MapFiles].
 */
internal object MapTiles {
    const val SIZE = 512
    const val FADE_MS = 200L

    /** Changes when a tile or the names are ready. Read it while drawing, not while composing. */
    val ready = mutableIntStateOf(0)

    private class Tile(val bitmap: Bitmap, val bornAt: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private val cacheKb = (Runtime.getRuntime().maxMemory() / 1024 / 6).toInt().coerceIn(24 * 1024, 72 * 1024)
    private val pictures = object : LruCache<Long, Tile>(cacheKb) {
        override fun sizeOf(key: Long, value: Tile) = value.bitmap.allocationByteCount / 1024
    }
    private val squares = LruCache<Long, MapSquare>(14)
    private val loading = HashSet<Long>()
    private val retryAt = HashMap<Long, Long>()
    private var queue: List<Long> = emptyList()
    private val painting = HashSet<Long>()
    private var painters = 0
    private var loaders = 0
    private var night = true
    private var density = 0f
    private var shift = 0f

    private fun z(k: Long) = (k ushr 58).toInt()
    private fun x(k: Long) = ((k ushr 29) and 0x1fffffff).toInt()
    private fun y(k: Long) = (k and 0x1fffffff).toInt()

    /** Tile level for a camera zoom, in physical pixels. */
    fun level(zoom: Float): Int = Math.round(zoom + shift).coerceIn(1, 22)

    fun world(zoom: Float): Double = SIZE * density * 2.0.pow(zoom.toDouble())

    /** The level of the downloaded square behind a picture tile. */
    private fun depth(level: Int): Int = floor(level - shift + 0.35f).toInt().coerceIn(0, minOf(MapFiles.DEEPEST, level))

    private fun squareOf(k: Long): Long {
        val d = depth(z(k))
        val s = z(k) - d
        return squareKey(d, x(k) shr s, y(k) shr s)
    }

    fun setup(dark: Boolean, screenDensity: Float) = synchronized(lock) {
        if (dark == night && screenDensity == density) return@synchronized
        night = dark
        density = screenDensity
        shift = log2(screenDensity)
        pictures.evictAll()
    }

    fun picture(k: Long): Bitmap? = pictures.get(k)?.bitmap
    fun bornAt(k: Long): Long = pictures.get(k)?.bornAt ?: 0L
    fun square(z: Int, x: Int, y: Int): MapSquare? = squares.get(squareKey(z, x, y))

    /** What is on screen now, nearest to the middle first. Replaces the previous wish, so nothing off screen is worked on. */
    fun want(context: Context, tiles: List<Long>) {
        synchronized(lock) { queue = tiles }
        pump(context.applicationContext)
    }

    fun rest() = synchronized(lock) { queue = emptyList() }

    private fun pump(app: Context) {
        synchronized(lock) {
            val now = SystemClock.uptimeMillis()
            for (k in queue) {
                if (pictures.get(k) != null || k in painting) continue
                val s = squareOf(k)
                val data = squares.get(s)
                if (data != null) {
                    if (painters >= 2) continue
                    painters++
                    painting.add(k)
                    val dark = night
                    val d = density
                    val sh = shift
                    scope.launch {
                        val bmp = try { paint(data, k, s, dark, d, sh) } catch (_: Throwable) { null }
                        synchronized(lock) {
                            painters--
                            painting.remove(k)
                            if (bmp != null && dark == night && d == density) pictures.put(k, Tile(bmp, SystemClock.uptimeMillis()))
                        }
                        ready.intValue++
                        if (bmp != null) pump(app)
                    }
                } else if (s !in loading && loaders < 4 && (retryAt[s] ?: 0L) < now) {
                    loaders++
                    loading.add(s)
                    scope.launch(Dispatchers.IO) {
                        val square = try {
                            MapFiles.load(app, z(s), x(s), y(s))?.let { SquareReader.read(it, z(s), x(s), y(s)) }
                        } catch (_: Throwable) {
                            null
                        }
                        synchronized(lock) {
                            loaders--
                            loading.remove(s)
                            if (square != null) { squares.put(s, square); retryAt.remove(s) } else retryAt[s] = SystemClock.uptimeMillis() + 6_000L
                        }
                        ready.intValue++
                        pump(app)
                    }
                }
            }
        }
    }

    private fun paint(data: MapSquare, k: Long, s: Long, dark: Boolean, d: Float, sh: Float): Bitmap {
        val look = if (dark) MapLook.night else MapLook.day
        val zoom = z(k) - sh
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        bmp.setHasAlpha(false)
        val canvas = Canvas(bmp)
        canvas.drawColor(look.land)
        val steps = z(k) - z(s)
        val scale = SIZE * 2.0.pow(steps).toFloat() / 4096f
        canvas.translate(-((x(k) - (x(s) shl steps)) * SIZE).toFloat(), -((y(k) - (y(s) shl steps)) * SIZE).toFloat())
        canvas.scale(scale, scale)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun fill(kind: Kind, color: Int) {
            val path = data.paths[kind.ordinal] ?: return
            p.style = Paint.Style.FILL
            p.color = color
            canvas.drawPath(path, p)
        }
        // Widths are given in dp at this zoom and turned into tile units, because the canvas is scaled.
        fun line(kind: Kind, color: Int, dp: Float, dash: Float = 0f) {
            val path = data.paths[kind.ordinal] ?: return
            if (dp <= 0f) return
            p.style = Paint.Style.STROKE
            p.strokeCap = if (dash > 0f) Paint.Cap.BUTT else Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            p.color = color
            p.strokeWidth = dp * d / scale
            p.pathEffect = if (dash > 0f) DashPathEffect(floatArrayOf(dash * d / scale, dash * d / scale), 0f) else null
            canvas.drawPath(path, p)
            p.pathEffect = null
        }
        fill(Kind.Green, look.green)
        fill(Kind.Sand, look.sand)
        fill(Kind.Water, look.water)
        line(Kind.Stream, look.water, grow(zoom, 8f, 0.6f, 18f, 9f))
        if (zoom >= 14.2f) fill(Kind.Building, look.building)
        if (zoom >= 14f) line(Kind.Footway, look.footway, grow(zoom, 14f, 0.7f, 19f, 3f), dash = 3f)
        if (zoom >= 11f) line(Kind.Rail, look.rail, grow(zoom, 11f, 0.6f, 18f, 2f))
        val minor = if (zoom < 12f) 0f else grow(zoom, 12f, 0.5f, 19f, 22f)
        val middle = if (zoom < 9.5f) 0f else grow(zoom, 9.5f, 0.6f, 19f, 28f)
        val main = if (zoom < 7f) 0f else grow(zoom, 7f, 0.7f, 19f, 34f)
        val motorway = if (zoom < 5f) 0f else grow(zoom, 5f, 0.6f, 19f, 38f)
        val edge = if (zoom < 12f) 0.8f else 1.6f
        if (zoom >= 13.5f) line(Kind.Minor, look.casing, minor + edge)
        if (zoom >= 11f) line(Kind.Middle, look.casing, middle + edge)
        if (zoom >= 9f) line(Kind.Main, look.casing, main + edge)
        if (zoom >= 7f) line(Kind.Motorway, look.casing, motorway + edge)
        line(Kind.Minor, look.minor, minor)
        line(Kind.Middle, look.middle, middle)
        line(Kind.Main, look.main, main)
        line(Kind.Motorway, look.motorway, motorway)
        line(Kind.Border, look.border, grow(zoom, 2f, 0.7f, 12f, 1.8f))
        bmp.prepareToDraw()
        return bmp
    }

    /** Smooth growth between two zooms, the way roads widen as you come closer. */
    private fun grow(zoom: Float, z0: Float, a: Float, z1: Float, b: Float): Float {
        val t = ((zoom - z0) / (z1 - z0)).coerceIn(0f, 1.15f)
        return a * (b / a).toDouble().pow(t.toDouble()).toFloat()
    }

    /**
     * Picks which names fit around a camera position: the important ones first, none over another.
     * Runs in the background and only when the map has moved a good way, not for every frame.
     */
    fun names(cam: MapCam, width: Int, height: Int, dark: Boolean, serif: Boolean, before: List<PlacedName>): List<PlacedName> {
        val zoom = cam.zoom
        val world = world(zoom)
        val level = level(zoom)
        val dz = depth(level)
        val n = 1 shl dz
        val halfW = width * 0.8 / world
        val halfH = height * 0.75 / world
        val all = ArrayList<MapName>()
        for (tx in floor((cam.x - halfW) * n).toInt()..floor((cam.x + halfW) * n).toInt()) {
            for (ty in floor((cam.y - halfH) * n).toInt()..floor((cam.y + halfH) * n).toInt()) {
                if (ty !in 0 until n) continue
                squares.get(squareKey(dz, Math.floorMod(tx, n), ty))?.names?.let { all.addAll(it) }
            }
        }
        val look = if (dark) MapLook.night else MapLook.day
        val face = if (serif) Typeface.SERIF else Typeface.SANS_SERIF
        val styles = HashMap<NameKind, Pair<Paint, Paint>>()
        fun style(kind: NameKind) = styles.getOrPut(kind) {
            val size = when (kind) {
                NameKind.Country -> 15f
                NameKind.City -> if (zoom < 9f) 14f else 18f
                NameKind.Town -> 14f
                NameKind.State, NameKind.Suburb -> 12.5f
                NameKind.Quarter, NameKind.Water, NameKind.Road -> 11.5f
                NameKind.SmallRoad, NameKind.Place -> 10.5f
            } * density
            val bold = kind == NameKind.Country || kind == NameKind.City || kind == NameKind.Town
            val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                textAlign = Paint.Align.CENTER
                textSize = size
                typeface = Typeface.create(face, if (bold) Typeface.BOLD else if (kind == NameKind.Water) Typeface.ITALIC else Typeface.NORMAL)
                color = when (kind) {
                    NameKind.Water -> look.inkWater
                    NameKind.Country, NameKind.City, NameKind.Town, NameKind.Suburb -> look.ink
                    else -> look.inkSoft
                }
            }
            val halo = Paint(text).apply {
                style = Paint.Style.STROKE
                strokeJoin = Paint.Join.ROUND
                strokeWidth = 2.6f * density
                color = look.halo
            }
            text to halo
        }
        val shown = all.filter { visible(it, zoom) && abs(it.x - cam.x) < halfW && abs(it.y - cam.y) < halfH }
            .sortedWith(compareBy({ it.kind.ordinal }, { it.rank }, { -it.span }))
        val taken = ArrayList<RectF>()
        val roads = HashMap<String, MutableList<RectF>>()
        val out = ArrayList<PlacedName>()
        val now = SystemClock.uptimeMillis()
        val old = HashMap<MapName, PlacedName>(before.size)
        for (b in before) old[b.name] = b
        for (item in shown) {
            if (out.size >= 70) break
            val (text, halo) = style(item.kind)
            val w = text.measureText(item.text)
            val road = item.angle != 0f || item.span > 0.0
            if (road && w > item.span * world * 1.05) continue
            val dot = item.kind == NameKind.Place
            val h = text.textSize * 1.25f
            val a = Math.toRadians(item.angle.toDouble())
            val bw = (abs(cos(a)) * w + abs(sin(a)) * h).toFloat() / 2f + 5f * density
            val bh = (abs(sin(a)) * w + abs(cos(a)) * h).toFloat() / 2f + 4f * density
            val cx = ((item.x - cam.x) * world).toFloat()
            val cy = ((item.y - cam.y) * world).toFloat()
            val box = RectF(cx - bw, cy - bh - (if (dot) 4f * density else 0f), cx + bw, cy + bh)
            if (taken.any { RectF.intersects(it, box) }) continue
            if (road || dot) {
                val same = roads.getOrPut(item.text) { ArrayList() }
                if (same.any { abs(it.centerX() - cx) < 260 * density && abs(it.centerY() - cy) < 260 * density }) continue
                same.add(box)
            }
            taken.add(box)
            out.add(PlacedName(item, text, halo, dot, old[item]?.bornAt ?: now))
        }
        return out
    }

    private fun visible(n: MapName, zoom: Float): Boolean = when (n.kind) {
        NameKind.Country -> zoom in 1.5f..6.5f && n.rank <= 1 + zoom
        NameKind.State -> zoom in 4.5f..7.5f && n.rank <= 5
        NameKind.City -> zoom in 3.5f..13.5f && n.rank <= 1 + (zoom - 3f) * 1.6f
        NameKind.Town -> zoom in 8f..14.5f && n.rank <= 6 + (zoom - 8f) * 2.5f
        NameKind.Suburb -> zoom in 10.5f..16f && n.rank <= 12 + (zoom - 10.5f) * 4f
        NameKind.Quarter -> zoom in 13f..17f
        NameKind.Water -> zoom >= 4f
        NameKind.Road -> zoom >= 12.8f
        NameKind.SmallRoad -> zoom >= 14.8f
        NameKind.Place -> zoom >= 15.8f && n.rank <= 6 + (zoom - 15.8f) * 14f
    }
}
