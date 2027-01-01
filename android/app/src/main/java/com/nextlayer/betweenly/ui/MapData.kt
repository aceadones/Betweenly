package com.nextlayer.betweenly.ui

import android.content.Context
import android.graphics.Path
import com.nextlayer.betweenly.BuildConfig
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URL
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection
import kotlin.math.atan2
import kotlin.math.hypot
import org.json.JSONObject

/** What a shape on the map is. The order is the order it is painted in. */
internal enum class Kind { Green, Sand, Water, Stream, Building, Border, Rail, Footway, Minor, Middle, Main, Motorway }

/** What a name on the map belongs to. */
internal enum class NameKind { Country, State, City, Town, Suburb, Quarter, Water, Road, SmallRoad, Place }

/** One name. [x] and [y] are world positions from 0 to 1, [span] is the straight stretch of road under it in the same unit. */
internal class MapName(
    val text: String,
    val kind: NameKind,
    val rank: Int,
    val x: Double,
    val y: Double,
    val angle: Float = 0f,
    val span: Double = 0.0,
)

/** One decoded map square: a single path per kind of shape, in 0..4096 tile units, and its names. */
internal class MapSquare(val paths: Array<Path?>, val names: List<MapName>)

/** Packs zoom, x and y into one number, so a lookup makes no strings. */
internal fun squareKey(z: Int, x: Int, y: Int): Long = (z.toLong() shl 58) or (x.toLong() shl 29) or y.toLong()

/**
 * Reads the Mapbox Vector Tile format (a small protobuf) without a library. Only the layers this map
 * paints are read; everything else is skipped by length. Pure function, meant for a background thread.
 */
internal object SquareReader {
    private const val EXTENT = 4096f

    private class Pb(val b: ByteArray, var at: Int, val end: Int) {
        fun more() = at < end
        fun varint(): Long {
            var shift = 0
            var out = 0L
            while (true) {
                val v = b[at++].toInt()
                out = out or ((v and 0x7f).toLong() shl shift)
                if (v >= 0) return out
                shift += 7
                if (shift > 63) throw IOException("varint")
            }
        }
        fun int() = varint().toInt()
        fun sub(): Pb {
            val len = int()
            if (len < 0 || at + len > end) throw IOException("length")
            val p = Pb(b, at, at + len)
            at += len
            return p
        }
        fun text(): String {
            val p = sub()
            return String(b, p.at, p.end - p.at, Charsets.UTF_8)
        }
        fun skip(wire: Int) {
            when (wire) {
                0 -> varint()
                1 -> at += 8
                2 -> sub()
                5 -> at += 4
                else -> throw IOException("wire $wire")
            }
        }
    }

    fun read(bytes: ByteArray, z: Int, x: Int, y: Int): MapSquare {
        val paths = arrayOfNulls<Path>(Kind.entries.size)
        val names = ArrayList<MapName>()
        val pb = Pb(bytes, 0, bytes.size)
        while (pb.more()) {
            val tag = pb.int()
            if (tag ushr 3 == 3 && tag and 7 == 2) layer(pb.sub(), paths, names, z, x, y) else pb.skip(tag and 7)
        }
        return MapSquare(paths, names)
    }

    private fun layer(pb: Pb, paths: Array<Path?>, names: MutableList<MapName>, z: Int, tx: Int, ty: Int) {
        val start = pb.at
        var layer = ""
        while (pb.more()) {
            val tag = pb.int()
            if (tag ushr 3 == 1) { layer = pb.text(); break } else pb.skip(tag and 7)
        }
        if (layer !in WANTED) return
        pb.at = start
        val keys = ArrayList<String>()
        val values = ArrayList<Any?>()
        val features = ArrayList<Pb>()
        var extent = EXTENT
        while (pb.more()) {
            val tag = pb.int()
            when (tag ushr 3) {
                2 -> features.add(pb.sub())
                3 -> keys.add(pb.text())
                4 -> values.add(value(pb.sub()))
                5 -> extent = pb.int().toFloat()
                else -> pb.skip(tag and 7)
            }
        }
        val scale = EXTENT / extent
        val props = HashMap<String, Any?>()
        for (f in features) {
            props.clear()
            var type = 0
            var geo: Pb? = null
            while (f.more()) {
                val tag = f.int()
                when (tag ushr 3) {
                    2 -> {
                        val t = f.sub()
                        while (t.more()) {
                            val k = t.int()
                            if (!t.more()) break
                            val v = t.int()
                            if (k in keys.indices && v in values.indices) props[keys[k]] = values[v]
                        }
                    }
                    3 -> type = f.int()
                    4 -> geo = f.sub()
                    else -> f.skip(tag and 7)
                }
            }
            val g = geo ?: continue
            val cls = props["class"] as? String ?: ""
            when (layer) {
                "place", "poi", "water_name", "transportation_name" -> name(layer, cls, props, type, g, scale, names, z, tx, ty)
                else -> {
                    val kind = kindOf(layer, cls, props, type) ?: continue
                    val path = paths[kind.ordinal] ?: Path().also { paths[kind.ordinal] = it }
                    trace(g, scale, path)
                }
            }
        }
    }

    private val WANTED = setOf(
        "water", "waterway", "landcover", "landuse", "park", "building", "boundary", "transportation",
        "place", "poi", "water_name", "transportation_name",
    )

    private fun value(pb: Pb): Any? {
        var out: Any? = null
        while (pb.more()) {
            val tag = pb.int()
            when (tag ushr 3) {
                1 -> out = pb.text()
                4, 5 -> out = pb.varint()
                6 -> { val n = pb.varint(); out = (n ushr 1) xor -(n and 1) }
                7 -> out = pb.varint()
                else -> pb.skip(tag and 7)
            }
        }
        return out
    }

    private fun kindOf(layer: String, cls: String, p: Map<String, Any?>, type: Int): Kind? = when (layer) {
        "water" -> if (type == 3) Kind.Water else null
        "waterway" -> if (type == 2) Kind.Stream else null
        "landcover" -> when {
            type != 3 -> null
            cls == "grass" || cls == "wood" || cls == "wetland" -> Kind.Green
            cls == "sand" -> Kind.Sand
            else -> null
        }
        "park" -> if (type == 3) Kind.Green else null
        "landuse" -> if (type == 3 && (cls == "cemetery" || cls == "pitch" || cls == "playground")) Kind.Green else null
        "building" -> if (type == 3) Kind.Building else null
        "boundary" -> if (type == 2 && ((p["admin_level"] as? Long) ?: 9L) <= 4L && p["maritime"] != 1L) Kind.Border else null
        "transportation" -> if (type != 2) null else when (cls) {
            "motorway" -> Kind.Motorway
            "trunk", "primary" -> Kind.Main
            "secondary", "tertiary" -> Kind.Middle
            "minor", "service", "busway" -> Kind.Minor
            "path", "track", "pedestrian" -> Kind.Footway
            "rail", "transit" -> Kind.Rail
            else -> null
        }
        else -> null
    }

    private fun trace(g: Pb, scale: Float, path: Path) {
        var x = 0
        var y = 0
        while (g.more()) {
            val cmd = g.int()
            val count = cmd ushr 3
            when (cmd and 7) {
                1 -> repeat(count) { x += zig(g.int()); y += zig(g.int()); path.moveTo(x * scale, y * scale) }
                2 -> repeat(count) { x += zig(g.int()); y += zig(g.int()); path.lineTo(x * scale, y * scale) }
                7 -> path.close()
                else -> return
            }
        }
    }

    private fun zig(n: Int) = (n ushr 1) xor -(n and 1)

    private fun name(layer: String, cls: String, p: Map<String, Any?>, type: Int, g: Pb, scale: Float, out: MutableList<MapName>, z: Int, tx: Int, ty: Int) {
        val text = ((p["name:en"] ?: p["name:latin"] ?: p["name"]) as? String)?.trim().orEmpty()
        if (text.isEmpty() || text.length > 42) return
        val rank = ((p["rank"] as? Long) ?: 20L).toInt()
        val kind = when (layer) {
            "place" -> when (cls) {
                "country" -> NameKind.Country
                "state", "province" -> NameKind.State
                "city" -> NameKind.City
                "town" -> NameKind.Town
                "suburb", "village", "borough", "island" -> NameKind.Suburb
                "quarter", "neighbourhood", "hamlet" -> NameKind.Quarter
                else -> return
            }
            "water_name" -> NameKind.Water
            "poi" -> NameKind.Place
            else -> when (cls) {
                "motorway", "trunk", "primary", "secondary" -> NameKind.Road
                "tertiary", "minor", "service" -> NameKind.SmallRoad
                else -> return
            }
        }
        val n = (1 shl z).toDouble()
        fun put(px: Float, py: Float, angle: Float = 0f, span: Double = 0.0) {
            // A name in the buffer around the square also belongs to the neighbour. Only its own square keeps it.
            if (px < 0f || py < 0f || px >= EXTENT || py >= EXTENT) return
            out.add(MapName(text, kind, rank, (tx + px / EXTENT) / n, (ty + py / EXTENT) / n, angle, span))
        }
        if (type == 1) {
            if (g.more() && g.int() and 7 == 1) put(zig(g.int()) * scale, zig(g.int()) * scale)
            return
        }
        if (type != 2) return
        // A road or river: find its longest nearly straight stretch and write along that.
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        var x = 0
        var y = 0
        var best = 0f
        var bx = 0f
        var by = 0f
        var ba = 0f
        fun stretch() {
            var from = 0
            for (i in 1 until xs.size) {
                val turn = if (i == from + 1) 0f else {
                    val a = atan2(ys[from + 1] - ys[from], xs[from + 1] - xs[from])
                    val b = atan2(ys[i] - ys[i - 1], xs[i] - xs[i - 1])
                    var d = Math.abs(a - b)
                    if (d > Math.PI) d = (2 * Math.PI - d).toFloat()
                    d
                }
                if (turn > 0.3f) from = i - 1
                val dx = xs[i] - xs[from]
                val dy = ys[i] - ys[from]
                val len = hypot(dx, dy)
                if (len > best) {
                    best = len
                    bx = (xs[i] + xs[from]) / 2f
                    by = (ys[i] + ys[from]) / 2f
                    ba = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
                }
            }
            xs.clear()
            ys.clear()
        }
        while (g.more()) {
            val cmd = g.int()
            val count = cmd ushr 3
            when (cmd and 7) {
                1 -> { stretch(); repeat(count) { x += zig(g.int()); y += zig(g.int()) }; xs.add(x * scale); ys.add(y * scale) }
                2 -> repeat(count) { x += zig(g.int()); y += zig(g.int()); xs.add(x * scale); ys.add(y * scale) }
                else -> Unit
            }
        }
        stretch()
        if (best <= 0f) return
        if (ba > 90f) ba -= 180f
        if (ba < -90f) ba += 180f
        put(bx, by, ba, best / EXTENT / n)
    }
}

/**
 * Downloads and keeps map squares. A square is asked for at zoom 14 at most (about 2 km across), however
 * close the person looks, because everything closer is drawn on this phone from that same square.
 *
 * DATA-FLOW: tiles.openfreemap.org sees this phone's IP address and which squares are on screen. No account,
 * no cookie, no key. It is not told whose place it is. Squares are kept under cacheDir/map for 30 days.
 */
internal object MapFiles {
    const val DEEPEST = 14
    private const val HOST = "https://tiles.openfreemap.org"
    private const val CAP = 30L * 1024 * 1024
    private const val KEEP_MS = 30L * 86_400_000L
    private const val MAX = 3 * 1024 * 1024
    private val agent = "Betweenly/${BuildConfig.VERSION_NAME} (Android; com.nextlayer.betweenly)"
    private val templateLock = Any()
    private var writes = 0

    /** The square's bytes, from this phone if it is there, otherwise from the network. Null when offline. Blocking. */
    fun load(context: Context, z: Int, x: Int, y: Int): ByteArray? {
        val dir = File(context.applicationContext.cacheDir, "map").apply { mkdirs() }
        val file = File(dir, "${z}_${x}_$y")
        val stored = try { if (file.isFile) file.readBytes() else null } catch (_: Exception) { null }
        if (stored != null && System.currentTimeMillis() - file.lastModified() < KEEP_MS) {
            unzip(stored)?.let { return it }
        }
        val packed = fetch(context, z, x, y) ?: return stored?.let { unzip(it) }
        val open = unzip(packed) ?: return null
        try {
            val part = File.createTempFile("square", ".part", dir)
            part.writeBytes(packed)
            if (!part.renameTo(file)) part.delete()
            if (synchronized(this) { ++writes % 12 == 1 }) trim(dir)
        } catch (_: Exception) {
            // Shown this time, asked for again next time.
        }
        return open
    }

    private fun fetch(context: Context, z: Int, x: Int, y: Int): ByteArray? {
        repeat(2) { attempt ->
            val template = template(context, renew = attempt == 1) ?: return null
            val (code, body) = get(template.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y"))
            if (code == 200) return body
            if (code == 204) return ByteArray(0)
            // The map data is republished every week under a new address. An old address answers 404.
            if (code != 404 && code != 410) return null
        }
        return null
    }

    private fun template(context: Context, renew: Boolean): String? = synchronized(templateLock) {
        val prefs = context.applicationContext.getSharedPreferences("map", Context.MODE_PRIVATE)
        val saved = prefs.getString("url", null)
        val age = System.currentTimeMillis() - prefs.getLong("at", 0L)
        if (saved != null && age < (if (renew) 60_000L else 7 * 86_400_000L)) return saved
        val (code, body) = get("$HOST/planet")
        val fresh = if (code != 200 || body == null) null else try {
            JSONObject(String(unzip(body) ?: return saved)).getJSONArray("tiles").getString(0).takeIf { it.startsWith("$HOST/") }
        } catch (_: Exception) {
            null
        }
        if (fresh != null) prefs.edit().putString("url", fresh).putLong("at", System.currentTimeMillis()).apply()
        fresh ?: saved
    }

    private fun get(url: String): Pair<Int, ByteArray?> {
        val c = try { URL(url).openConnection() as? HttpsURLConnection } catch (_: Exception) { null } ?: return 0 to null
        return try {
            c.connectTimeout = 8_000
            c.readTimeout = 10_000
            c.useCaches = false
            c.setRequestProperty("User-Agent", agent)
            c.setRequestProperty("Accept-Encoding", "gzip")
            val code = c.responseCode
            if (code != 200) {
                c.errorStream?.use { it.readBytes() }
                code to null
            } else {
                // Read to the end and leave the connection open: the next square reuses it, with no new handshake.
                val out = ByteArrayOutputStream()
                c.inputStream.use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX) throw IOException("too big")
                    }
                }
                code to out.toByteArray()
            }
        } catch (_: Exception) {
            c.disconnect()
            0 to null
        }
    }

    private fun unzip(b: ByteArray): ByteArray? = try {
        if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() } else b
    } catch (_: Exception) {
        null
    }

    private fun trim(dir: File) {
        // The picture tiles of the old map are no longer used.
        File(dir.parentFile, "tiles").takeIf { it.isDirectory }?.deleteRecursively()
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= CAP) break
            total -= f.length()
            f.delete()
        }
    }
}
