package com.nextlayer.betweenly.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Stickers the user made from their own pictures. They live in app-private storage and are never
 * uploaded anywhere; a sticker only leaves the phone when it is sent in a chat, like any picture.
 *
 * DATA-FLOW: none until a sticker is sent. Then it goes on the normal encrypted attachment path.
 */
internal object CustomStickers {
    private fun dir(context: Context) = File(context.applicationContext.filesDir, "stickers").apply { mkdirs() }

    fun list(context: Context): List<File> =
        dir(context).listFiles { f -> f.extension == "png" }?.sortedByDescending { it.lastModified() }.orEmpty()

    fun save(context: Context, bitmap: Bitmap): Boolean = try {
        File(dir(context), "s${System.currentTimeMillis()}.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    } catch (_: Exception) {
        false
    }

    fun delete(file: File) {
        try { file.delete() } catch (_: Exception) { }
    }

    /** A picture from the gallery, shrunk to at most 512 px on its long side. */
    fun decode(context: Context, uri: Uri): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 512) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inMutable = true; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        raw?.let {
            val longSide = maxOf(it.width, it.height)
            val out = if (longSide > 512) {
                val k = 512f / longSide
                Bitmap.createScaledBitmap(it, (it.width * k).toInt().coerceAtLeast(1), (it.height * k).toInt().coerceAtLeast(1), true)
            } else it
            if (out.isMutable && out.config == Bitmap.Config.ARGB_8888) out else out.copy(Bitmap.Config.ARGB_8888, true)
        }
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}

/**
 * Favourite stickers: any sticker you press and hold is copied here, on this phone only, so it is one tap
 * away next time even without the internet.
 *
 * DATA-FLOW: none until a favourite is sent, like any picture.
 */
internal object FavStickers {
    private fun dir(context: Context) = File(context.applicationContext.filesDir, "stickers_fav").apply { mkdirs() }

    fun list(context: Context): List<File> =
        dir(context).listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()

    fun add(context: Context, bytes: ByteArray): Boolean = try {
        val ext = when (sniffImageMime(bytes)) { "image/webp" -> "webp"; "image/gif" -> "gif"; else -> "png" }
        val name = java.security.MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }.take(16)
        val f = File(dir(context), "$name.$ext")
        if (!f.exists()) f.writeBytes(bytes) else f.setLastModified(System.currentTimeMillis())
        true
    } catch (_: Exception) {
        false
    }

    fun remove(file: File) {
        try { file.delete() } catch (_: Exception) { }
    }
}

/** Pack chips shown above the sticker search. The user can pin a search as a pack, or press and hold one to remove it. */
internal object StickerPacks {
    private const val PREFS = "app"
    private const val KEY = "sticker_packs"
    private val defaults = listOf(
        "Capoo" to "bugcat capoo",
        "Tonton" to "tonton friends",
        "Bun" to "bun bunny",
        "Mimi & Neko" to "mimi neko",
        "Stitch" to "stitch",
        "Love" to "love heart",
        "Sad" to "sad cry",
        "Cute" to "cute",
    )

    fun list(context: Context): List<Pair<String, String>> {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return defaults
        return try {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONArray(i) ?: return@mapNotNull null
                val l = o.optString(0); val q = o.optString(1)
                if (l.isBlank() || q.isBlank()) null else l to q
            }
        } catch (_: Exception) {
            defaults
        }
    }

    private fun save(context: Context, packs: List<Pair<String, String>>) {
        val arr = org.json.JSONArray()
        packs.forEach { arr.put(org.json.JSONArray().put(it.first).put(it.second)) }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun add(context: Context, label: String, query: String) {
        val cur = list(context)
        if (cur.any { it.second.equals(query, true) }) return
        save(context, (listOf(label.take(16) to query.take(40)) + cur).take(24))
    }

    fun remove(context: Context, index: Int) {
        val cur = list(context).toMutableList()
        if (index in cur.indices) { cur.removeAt(index); save(context, cur) }
    }
}

/** Guesses the type from the first bytes, so a sticker is sent with the right mime. */
internal fun sniffImageMime(b: ByteArray): String = when {
    b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() -> "image/png"
    b.size > 4 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() -> "image/gif"
    b.size > 12 && b[8] == 'W'.code.toByte() && b[9] == 'E'.code.toByte() -> "image/webp"
    else -> "image/png"
}

/** Erases the connected area that looks like pixel ([x], [y]), within [tol] (0 to 255 per channel). */
internal fun eraseSimilar(bmp: Bitmap, x: Int, y: Int, tol: Int) {
    val w = bmp.width
    val h = bmp.height
    if (x !in 0 until w || y !in 0 until h) return
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    val ref = px[y * w + x]
    if ((ref ushr 24) == 0) return
    val rr = (ref shr 16) and 255
    val rg = (ref shr 8) and 255
    val rb = ref and 255
    fun near(c: Int): Boolean {
        if ((c ushr 24) == 0) return false
        return Math.abs(((c shr 16) and 255) - rr) <= tol &&
            Math.abs(((c shr 8) and 255) - rg) <= tol &&
            Math.abs((c and 255) - rb) <= tol
    }
    val seen = BooleanArray(w * h)
    val stack = IntArray(w * h)
    var top = 0
    stack[top++] = y * w + x
    seen[y * w + x] = true
    while (top > 0) {
        val at = stack[--top]
        if (!near(px[at])) continue
        px[at] = 0
        val cx = at % w
        val cy = at / w
        if (cx > 0 && !seen[at - 1]) { seen[at - 1] = true; stack[top++] = at - 1 }
        if (cx < w - 1 && !seen[at + 1]) { seen[at + 1] = true; stack[top++] = at + 1 }
        if (cy > 0 && !seen[at - w]) { seen[at - w] = true; stack[top++] = at - w }
        if (cy < h - 1 && !seen[at + w]) { seen[at + w] = true; stack[top++] = at + w }
    }
    bmp.setPixels(px, 0, w, 0, 0, w, h)
}

/** Removes the one-pixel rim next to erased areas, where the old background leaks a coloured fringe. */
internal fun erodeEdge(bmp: Bitmap) {
    val w = bmp.width
    val h = bmp.height
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    val out = px.copyOf()
    for (y in 0 until h) {
        for (x in 0 until w) {
            val i = y * w + x
            if ((px[i] ushr 24) == 0) continue
            val edge = (x > 0 && (px[i - 1] ushr 24) == 0) || (x < w - 1 && (px[i + 1] ushr 24) == 0) ||
                (y > 0 && (px[i - w] ushr 24) == 0) || (y < h - 1 && (px[i + w] ushr 24) == 0)
            if (edge) out[i] = 0
        }
    }
    bmp.setPixels(out, 0, w, 0, 0, w, h)
}

/** The "Mine" tab: the starter pack bundled in the app, then the stickers you made. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StickerMineTab(onSticker: (ByteArray, String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rev by remember { mutableIntStateOf(0) }
    val pack = remember { MoodStickers.all(context) }
    val own = remember(rev) { CustomStickers.list(context) }
    var editing by remember { mutableStateOf<Bitmap?>(null) }
    var deleting by remember { mutableStateOf<File?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { editing = withContext(Dispatchers.IO) { CustomStickers.decode(context, uri) } }
    }

    Column(modifier.padding(horizontal = 12.dp)) {
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Adaptive(96.dp),
            contentPadding = PaddingValues(bottom = 8.dp, top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalItemSpacing = 8.dp,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            item(key = "add") {
                Box(
                    Modifier
                        .height(84.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.10f))
                        .combinedClickable(onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LuIcon(Lu.Plus, contentDescription = null, tint = LdColors.onGlass, size = 26.dp)
                        Text(stringResource(R.string.sticker_add), style = MaterialTheme.typography.labelSmall, color = LdColors.onGlass)
                    }
                }
            }
            items(own, key = { it.name }) { f ->
                val img = remember(f.name) { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }
                FitSticker(img, onClick = {
                    scope.launch { onSticker(withContext(Dispatchers.IO) { f.readBytes() }, "image/png") }
                }, onLong = {
                    scope.launch {
                        val bytes = withContext(Dispatchers.IO) { f.readBytes() }
                        val ok = withContext(Dispatchers.IO) { FavStickers.add(context, bytes) }
                        android.widget.Toast.makeText(context, context.getString(if (ok) R.string.sticker_fav_added else R.string.sticker_fav_failed), android.widget.Toast.LENGTH_SHORT).show()
                    }
                    Unit
                })
            }
            items(pack, key = { "p$it" }) { name ->
                val img = remember(name) { MoodStickers.image(context, MoodStickers.key(name)) }
                val load: suspend () -> ByteArray? = {
                    withContext(Dispatchers.IO) {
                        try { context.assets.open("stickers_pack/$name.webp").use { it.readBytes() } } catch (_: Exception) { null }
                    }
                }
                FitSticker(img, onClick = {
                    scope.launch { load()?.let { onSticker(it, "image/webp") } }
                }, onLong = {
                    scope.launch {
                        val bytes = load()
                        val ok = bytes != null && withContext(Dispatchers.IO) { FavStickers.add(context, bytes) }
                        android.widget.Toast.makeText(context, context.getString(if (ok) R.string.sticker_fav_added else R.string.sticker_fav_failed), android.widget.Toast.LENGTH_SHORT).show()
                    }
                    Unit
                })
            }
        }
        Text(
            stringResource(R.string.sticker_mine_help),
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            color = LdColors.onGlassMuted,
        )
    }

    editing?.let { bmp ->
        CutoutEditor(
            bitmap = bmp,
            onSave = { out ->
                scope.launch {
                    withContext(Dispatchers.IO) { CustomStickers.save(context, out) }
                    rev++
                    editing = null
                }
            },
            onCancel = { editing = null },
        )
    }
    deleting?.let { f ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.sticker_delete_title)) },
            confirmButton = { TextButton(onClick = { CustomStickers.delete(f); deleting = null; rev++ }) { Text(stringResource(R.string.sticker_delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.pair_cancel)) } },
        )
    }
}

/** A sticker with no plate, as tall or wide as it really is. Press and hold for the favourite action. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FitSticker(img: ImageBitmap?, onClick: () -> Unit, onLong: (() -> Unit)?) {
    if (img == null) {
        Box(Modifier.fillMaxWidth().height(84.dp))
        return
    }
    Image(
        img, null,
        Modifier
            .fillMaxWidth()
            .aspectRatio(img.width.toFloat() / img.height.coerceAtLeast(1))
            .combinedClickable(onClick = onClick, onLongClick = onLong),
        contentScale = ContentScale.Fit,
    )
}

/** The favourites tab: everything you pressed and held. Press and hold here removes one. */
@Composable
internal fun StickerFavTab(onSticker: (ByteArray, String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rev by remember { mutableIntStateOf(0) }
    val favs = remember(rev) { FavStickers.list(context) }
    Column(modifier.padding(horizontal = 12.dp)) {
        if (favs.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.sticker_fav_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LdColors.onGlassMuted,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(24.dp),
                )
            }
        } else {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Adaptive(96.dp),
                contentPadding = PaddingValues(bottom = 8.dp, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalItemSpacing = 8.dp,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                items(favs, key = { it.name }) { f ->
                    val img = remember(f.name) { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }
                    FitSticker(img, onClick = {
                        scope.launch {
                            val b = withContext(Dispatchers.IO) { f.readBytes() }
                            onSticker(b, sniffImageMime(b))
                        }
                    }, onLong = {
                        FavStickers.remove(f)
                        rev++
                        android.widget.Toast.makeText(context, context.getString(R.string.sticker_fav_removed), android.widget.Toast.LENGTH_SHORT).show()
                    })
                }
            }
        }
        Text(
            stringResource(R.string.sticker_fav_help),
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            color = LdColors.onGlassMuted,
        )
    }
}

/**
 * Turns a picture into a sticker on this phone. Tap the background to erase everything connected to it
 * that looks the same (the slider sets how similar). "Auto" does that from all four corners. If your
 * phone's gallery can already lift a subject out (press and hold it, then copy), save that as a PNG and
 * pick it here: it keeps its see-through background and needs no editing.
 */
@Composable
private fun CutoutEditor(bitmap: Bitmap, onSave: (Bitmap) -> Unit, onCancel: () -> Unit) {
    val bmp = remember(bitmap) { bitmap }
    var rev by remember { mutableIntStateOf(0) }
    var tol by remember { mutableFloatStateOf(40f) }
    val undo = remember { ArrayList<IntArray>() }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val shown = remember(rev) { bmp.copy(Bitmap.Config.ARGB_8888, false).asImageBitmap() }

    // A picture that has no see-through part but a plain border (a cut-out saved as JPEG, black or white
    // behind the subject) starts with its background already removed.
    androidx.compose.runtime.LaunchedEffect(bmp) {
        val w = bmp.width
        val h = bmp.height
        if (!bmp.hasAlpha() || bmp.getPixel(0, 0) ushr 24 == 255) {
            val c = intArrayOf(bmp.getPixel(0, 0), bmp.getPixel(w - 1, 0), bmp.getPixel(0, h - 1), bmp.getPixel(w - 1, h - 1))
            fun ch(v: Int, s: Int) = (v shr s) and 255
            val flat = c.all { Math.abs(ch(it, 16) - ch(c[0], 16)) < 14 && Math.abs(ch(it, 8) - ch(c[0], 8)) < 14 && Math.abs(ch(it, 0) - ch(c[0], 0)) < 14 }
            if (flat && c[0] ushr 24 == 255) {
                val tolNow = 30
                c.indices.forEach { i ->
                    val x = if (i % 2 == 0) 0 else w - 1
                    val y = if (i < 2) 0 else h - 1
                    eraseSimilar(bmp, x, y, tolNow)
                }
                erodeEdge(bmp)
                rev++
            }
        }
    }

    fun snapshot() {
        val a = IntArray(bmp.width * bmp.height)
        bmp.getPixels(a, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        undo.add(a)
        if (undo.size > 6) undo.removeAt(0)
    }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(Color(0xF0140A10)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.cutout_title), style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text(stringResource(R.string.cutout_hint), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .onSizeChanged { box = it },
                contentAlignment = Alignment.Center,
            ) {
                // Checkerboard so the erased parts read as see-through.
                Canvas(Modifier.fillMaxSize()) {
                    val s = 16.dp.toPx()
                    var yy = 0f
                    var row = 0
                    while (yy < size.height) {
                        var xx = 0f
                        var col = row
                        while (xx < size.width) {
                            drawRect(if (col % 2 == 0) Color(0xFF3A3038) else Color(0xFF2A2128), Offset(xx, yy), Size(s, s))
                            xx += s; col++
                        }
                        yy += s; row++
                    }
                }
                val ratio = bmp.width.toFloat() / bmp.height
                Image(
                    shown, null,
                    Modifier
                        .aspectRatio(ratio)
                        .fillMaxWidth()
                        .pointerInput(rev, tol) {
                            detectTapGestures { p ->
                                val x = (p.x / size.width * bmp.width).toInt()
                                val y = (p.y / size.height * bmp.height).toInt()
                                snapshot()
                                eraseSimilar(bmp, x, y, tol.toInt())
                                rev++
                            }
                        },
                    contentScale = ContentScale.Fit,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.cutout_similar), style = MaterialTheme.typography.labelMedium, color = Color.White)
                Slider(value = tol, onValueChange = { tol = it }, valueRange = 8f..120f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    snapshot()
                    eraseSimilar(bmp, 0, 0, tol.toInt()); eraseSimilar(bmp, bmp.width - 1, 0, tol.toInt())
                    eraseSimilar(bmp, 0, bmp.height - 1, tol.toInt()); eraseSimilar(bmp, bmp.width - 1, bmp.height - 1, tol.toInt())
                    erodeEdge(bmp)
                    rev++
                }) { Text(stringResource(R.string.cutout_auto)) }
                TextButton(enabled = undo.isNotEmpty(), onClick = {
                    val a = undo.removeAt(undo.lastIndex)
                    bmp.setPixels(a, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                    rev++
                }) { Text(stringResource(R.string.cutout_undo)) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onCancel) { Text(stringResource(R.string.pair_cancel)) }
                AccentPill(stringResource(R.string.cutout_save), { onSave(bmp) })
            }
        }
    }
}

/** A bottom sheet with search, favourites and mine. [onPick] gets the sticker already shrunk to a small picture (base64). */
@Composable
internal fun StickerSheet(onPick: (String) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    var tab by remember { mutableIntStateOf(0) }
    val send: (ByteArray, String) -> Unit = { bytes, _ ->
        val small = MoodStickers.shrink(bytes)
        if (small != null) onPick(android.util.Base64.encodeToString(small, android.util.Base64.NO_WRAP))
    }
    Column(
        modifier
            .fillMaxWidth()
            .height(400.dp)
            .ldGlass(RoundedCornerShape(topStart = LdRadius.card, topEnd = LdRadius.card)),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.mood_stickers_search, R.string.sticker_tab_fav, R.string.sticker_tab_mine).forEachIndexed { i, label ->
                val on = tab == i
                Text(
                    stringResource(label),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (on) LdColors.primary else Color.White.copy(alpha = 0.10f))
                        .combinedClickable(onClick = { tab = i })
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) Color.White else LdColors.onGlass,
                )
            }
        }
        when (tab) {
            0 -> GifTab(true, send, Modifier.weight(1f).fillMaxWidth(), compact = true)
            1 -> StickerFavTab(send, Modifier.weight(1f).fillMaxWidth())
            else -> StickerMineTab(send, Modifier.weight(1f).fillMaxWidth())
        }
    }
}
