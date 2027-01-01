package com.nextlayer.betweenly.ui

import com.nextlayer.betweenly.DrawNotes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.NonCancellable
import kotlin.math.roundToInt
import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.offset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.DrawSend
import com.nextlayer.betweenly.DrawStore
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen drawing studio. Strokes stay on this phone until Send.
 * Send reuses [DrawSend] (sealed `draw` message, wake = false).
 */
@Composable
fun DrawingStudioScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val model: DrawingViewModel = viewModel {
        DrawingViewModel().apply { load(DrawPrefs.read(app)) }
    }
    val storeRev by Store.changes.collectAsState()
    val drawRev by DrawStore.changes.collectAsState()
    val generation = Store.generation()
    SideEffect {
        if (storeRev >= 0) model.watchGeneration(generation)
    }
    DisposableEffect(model) {
        onDispose { DrawPrefs.write(app, model) }
    }
    if (!model.alive) {
        BackHandler(onBack = onClose)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScreenHeader(stringResource(R.string.draw_title), onClose)
            Text(stringResource(R.string.draw_memory), style = LdType.Body, color = LdColors.colors.ink)
        }
        return
    }

    val view = LocalView.current
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val partner by androidx.compose.runtime.produceState<java.io.File?>(null, drawRev, storeRev) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { DrawStore.latestFromPartner(context) }
    }
    val name = remember(storeRev) { Store.partnerName(context).trim() }
    val arrivals by DrawStore.partnerArrivals.collectAsState()

    val mode = CanvasMode.Shared
    val drawNotesRev by DrawNotes.changes.collectAsState()
    var commentsKey by remember { mutableStateOf<String?>(null) }
    var board by remember { mutableIntStateOf(DrawStore.board(app)) }
    var pinned by remember { mutableIntStateOf(DrawStore.pinned(app)) }
    var page by remember { mutableIntStateOf(0) }

    var hydrated by remember { mutableStateOf(false) }
    var flushOn by remember { mutableStateOf(true) }
    var switching by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var drewNow by remember { mutableStateOf(false) }
    var drewToken by remember { mutableIntStateOf(0) }
    val partnerSlot = remember { arrayOfNulls<Bitmap>(1) }
    var partnerBmp by remember { mutableStateOf<Bitmap?>(null) }
    var seenStamp by remember { mutableStateOf(-1L) }
    var keepFile by remember { mutableStateOf(false) }
    val keepNow = rememberUpdatedState(keepFile)
    val localJump = remember { intArrayOf(0) }
    val modeNow = rememberUpdatedState(mode)
    val flushNow = rememberUpdatedState(flushOn)
    val hydratedNow = rememberUpdatedState(hydrated)

    var sheet by remember { mutableStateOf<DrawSheet?>(null) }
    var heldSheet by remember { mutableStateOf<DrawSheet?>(null) }
    var wheel by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var savedOpen by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var viewer by remember { mutableStateOf(false) }
    var block by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<Busy?>(null) }
    var leaveAfterSave by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Notice?>(null) }
    var heldNotice by remember { mutableStateOf<Notice?>(null) }
    val noticeSeq = remember { intArrayOf(0) }
    val shared = mode == CanvasMode.Shared
    SideEffect {
        if (sheet != null) heldSheet = sheet
        if (notice != null) heldNotice = notice
    }
    val shownSheet = sheet ?: heldSheet
    val overlay = sheet != null || wheel || menu
    LaunchedEffect(overlay) {
        if (overlay) {
            block = true
        } else {
            if (Motion.enabled) delay(160)
            block = false
        }
    }
    LaunchedEffect(notice) {
        val current = notice ?: return@LaunchedEffect
        delay(if (Motion.enabled) 1600 else 900)
        if (notice == current) notice = null
    }

    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var rootWidth by remember { mutableIntStateOf(1) }
    var rootHeight by remember { mutableIntStateOf(1) }
    var dockTopRoot by remember { mutableFloatStateOf(Float.NaN) }
    var paperRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // True while the size slider is held: a circle in the middle shows the brush at its real size.
    var sizePreview by remember { mutableStateOf(false) }
    var moreBottomRoot by remember { mutableFloatStateOf(0f) }
    var moreRightRoot by remember { mutableFloatStateOf(0f) }
    var wheelAt by remember { mutableStateOf<Offset?>(null) }
    val toolAt = remember { mutableStateMapOf<DrawSheet, Offset>() }

    fun persist() {
        DrawPrefs.write(app, model)
    }
    fun showNotice(text: String, ok: Boolean) {
        noticeSeq[0] += 1
        notice = Notice(noticeSeq[0], text, ok)
    }
    val pickPicture = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { decodePicture(app, uri) }
                if (bmp != null) {
                    model.beginFloat(bmp)
                    bmp.recycle()
                } else {
                    showNotice(app.getString(R.string.draw_picture_failed), false)
                }
            }
        }
    }
    fun closeWheel() {
        focus.clearFocus()
        if (wheel) {
            model.pushRecent(model.colorArgb)
            persist()
        }
        wheel = false
    }
    fun toggleSheet(next: DrawSheet) {
        focus.clearFocus()
        menu = false
        if (wheel) closeWheel()
        sheet = if (sheet == next) null else next
    }
    fun tryClose() {
        if (busy != null) return
        model.endStroke()
        focus.clearFocus()
        if (wheel) closeWheel()
        sheet = null
        menu = false
        if (model.needsSave()) confirm = true else onClose()
    }
    fun placeTool(tool: DrawSheet, topLeft: Offset, size: IntSize) {
        val center = Offset(topLeft.x + size.width / 2f, topLeft.y + size.height / 2f)
        val old = toolAt[tool]
        if (old == null || (old - center).getDistance() > 1f) toolAt[tool] = center
    }
    fun originOf(at: Offset?): TransformOrigin {
        if (at == null || rootWidth <= 1) return TransformOrigin(0.5f, 1.06f)
        val x = ((at.x - rootOrigin.x) / rootWidth.toFloat()).coerceIn(0.08f, 0.92f)
        return TransformOrigin(x, 1.06f)
    }
    fun export(send: Boolean) {
        if (busy != null || switching) return
        val can = if (send) model.canExport else model.canExport || (shared && partnerBmp != null)
        if (!can) {
            leaveAfterSave = false
            return
        }
        val bmp = try {
            when {
                send && shared -> model.exportLayer()
                shared -> model.renderComposite(partnerBmp)
                else -> model.renderExport()
            }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
        if (bmp == null) {
            leaveAfterSave = false
            showNotice(context.getString(if (send) R.string.draw_send_failed else R.string.draw_save_failed), false)
            return
        }
        val gen = model.generation()
        val sendPage = page.coerceAtLeast(1)
        busy = if (send) Busy.Send else Busy.Save
        scope.launch {
            val ok = try {
                withContext(Dispatchers.IO) { writeDrawing(app, bmp, send, shared, sendPage, board) }
            } catch (e: CancellationException) {
                if (!bmp.isRecycled) bmp.recycle()
                throw e
            } catch (_: Exception) {
                false
            }
            if (!bmp.isRecycled) bmp.recycle()
            busy = null
            if (ok) {
                model.markSaved(gen)
                try {
                    DrawingWidget.updateAll(app)
                } catch (_: Exception) {
                    // The 30-minute widget tick tries again.
                }
                showNotice(
                    context.getString(if (send) R.string.draw_sent_chip else R.string.draw_saved_chip),
                    true,
                )
                if (leaveAfterSave) {
                    leaveAfterSave = false
                    confirm = false
                    onClose()
                }
            } else {
                leaveAfterSave = false
                showNotice(
                    context.getString(if (send) R.string.draw_send_failed else R.string.draw_save_failed),
                    false,
                )
            }
        }
    }
    fun switchBoard(next: Int) {
        if (next == board || next !in 0 until DrawStore.BOARDS || busy != null || switching || !hydrated) return
        flushOn = false
        switching = true
        model.endStroke()
        focus.clearFocus()
        sheet = null
        wheel = false
        menu = false
        scope.launch {
            try {
                saveBoardNow(app, model, keepFile)
                DrawStore.setBoard(app, next)
                board = next
                page = withContext(Dispatchers.IO) { DrawStore.page(app) }
                val previous = partnerSlot[0]
                partnerSlot[0] = null
                partnerBmp = null
                if (previous != null) recycleLater(view, previous)
                seenStamp = -1L
                keepFile = loadBoardInto(app, model)
                model.resetView()
                showNotice(context.getString(R.string.draw_board_on, next + 1), true)
                try {
                    DrawingWidget.updateAll(app)
                } catch (_: Exception) {
                    // The 30-minute widget tick tries again.
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The canvas keeps what is on screen.
            } finally {
                flushOn = true
                switching = false
            }
        }
    }
    fun newPage() {
        if (busy != null || switching || !shared || !hydrated) return
        model.endStroke()
        focus.clearFocus()
        sheet = null
        wheel = false
        menu = false
        val next = (page + 1).coerceAtMost(1_000_000)
        if (next <= page) {
            showNotice(context.getString(R.string.draw_new_page_failed), false)
            return
        }
        val composite = try {
            model.renderComposite(partnerBmp)
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
        flushOn = false
        busy = Busy.Page
        scope.launch {
            try {
                // DATA-FLOW: sealed new-page message, no file. See [DrawSend.sendNewPage].
                val sent = DrawSend.sendNewPage(app, next, board)
                if (!sent) {
                    showNotice(context.getString(R.string.draw_new_page_failed), false)
                    return@launch
                }
                localJump[0] = next
                val committed = withContext(Dispatchers.IO) {
                    DrawStore.commitNewPage(app, next, composite)
                }
                if (!committed) {
                    showNotice(context.getString(R.string.draw_new_page_failed), false)
                    return@launch
                }
                page = next
                model.wipe()
                val previous = partnerSlot[0]
                partnerSlot[0] = null
                partnerBmp = null
                if (previous != null) recycleLater(view, previous)
                showNotice(context.getString(R.string.draw_new_page_done), true)
                try {
                    DrawingWidget.updateAll(app)
                } catch (_: Exception) {
                    // The 30-minute widget tick tries again.
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showNotice(context.getString(R.string.draw_new_page_failed), false)
            } finally {
                if (composite != null && !composite.isRecycled) composite.recycle()
                flushOn = true
                busy = null
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(model) {
        onDispose {
            partnerSlot[0]?.let { recycleLater(view, it) }
            if (!hydratedNow.value || !flushNow.value) return@onDispose
            val bmp = try {
                model.exportLayer()
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
            val snap = try {
                model.snapshotLayers()
            } catch (_: Exception) {
                null
            }
            val keep = model.layerIds()
            AppScope.scope.launch {
                try {
                    writeBoard(app, bmp, snap, keep, keepNow.value)
                    DrawingWidget.updateAll(app)
                } catch (_: Exception) {
                    // The layer file keeps the previous stroke. The widget tick tries again.
                } finally {
                    if (bmp != null && !bmp.isRecycled) bmp.recycle()
                    snap?.bitmaps?.values?.forEach { if (!it.isRecycled) it.recycle() }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        DrawStore.takePendingBoard()?.let { DrawStore.setBoard(app, it) }
        board = DrawStore.board(app)
        page = withContext(Dispatchers.IO) { DrawStore.page(app) }
        keepFile = loadBoardInto(app, model)
        hydrated = true
    }
    LaunchedEffect(model.frame, hydrated, flushOn) {
        if (!hydrated || !flushOn || model.drawing) return@LaunchedEffect
        delay(650)
        if (model.drawing || !flushOn) return@LaunchedEffect
        val retain = keepFile
        val bmp = try {
            model.exportLayer()
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
        val snap = try {
            model.snapshotLayers()
        } catch (_: Exception) {
            null
        }
        val keep = model.layerIds()
        try {
            withContext(NonCancellable) {
                writeBoard(app, bmp, snap, keep, retain)
            }
            if (bmp != null) keepFile = false
            try {
                DrawingWidget.updateAll(app)
            } catch (_: Exception) {
                // The 30-minute widget tick tries again.
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The next stroke writes again.
        } finally {
            if (bmp != null && !bmp.isRecycled) bmp.recycle()
            snap?.bitmaps?.values?.forEach { if (!it.isRecycled) it.recycle() }
        }
    }
    LaunchedEffect(arrivals, resumeTick, board, hydrated) {
        if (!hydrated || mode != CanvasMode.Shared) return@LaunchedEffect
        val stamp = withContext(Dispatchers.IO) { DrawStore.partnerStamp(app) }
        val file = withContext(Dispatchers.IO) { DrawStore.sharedPartner(app) }
        if (file == null) {
            val previous = partnerSlot[0]
            partnerSlot[0] = null
            partnerBmp = null
            if (previous != null) recycleLater(view, previous)
            if (seenStamp < 0L) seenStamp = stamp
            return@LaunchedEffect
        }
        if (stamp == seenStamp && partnerSlot[0] != null && seenStamp >= 0L) return@LaunchedEffect
        val decoded = withContext(Dispatchers.IO) {
            try {
                DrawStore.decode(file, model.side)
            } catch (_: Exception) {
                null
            }
        }
        if (decoded == null) return@LaunchedEffect
        val previous = partnerSlot[0]
        partnerSlot[0] = decoded
        partnerBmp = decoded
        if (previous != null && previous !== decoded) recycleLater(view, previous)
        if (seenStamp >= 0L && stamp > seenStamp) {
            drewToken += 1
            drewNow = true
        }
        seenStamp = stamp
    }
    LaunchedEffect(drewToken) {
        if (!drewNow) return@LaunchedEffect
        delay(if (Motion.enabled) 2200 else 1400)
        drewNow = false
    }
    LaunchedEffect(drawRev, hydrated, page, board) {
        if (!hydrated || page <= 0 || mode != CanvasMode.Shared) return@LaunchedEffect
        val disk = withContext(Dispatchers.IO) { DrawStore.page(app) }
        if (disk > page) {
            val remote = disk != localJump[0]
            page = disk
            model.wipe()
            if (remote) showNotice(context.getString(R.string.draw_new_page_done), true)
        }
    }

    val drawingOn = hydrated && !block && !confirm && !confirmClear && !viewer && busy == null && !switching
    val sheetBottom = if (dockTopRoot.isNaN()) {
        96.dp
    } else {
        with(density) { (rootHeight - (dockTopRoot - rootOrigin.y)).toDp() } + 8.dp
    }
    val scrimBottom = if (dockTopRoot.isNaN()) {
        88.dp
    } else {
        with(density) { (rootHeight - (dockTopRoot - rootOrigin.y)).toDp() }
    }
    val menuTop = with(density) { (moreBottomRoot - rootOrigin.y).toDp() + 4.dp }.coerceAtLeast(0.dp)
    val menuEnd = with(density) { (rootOrigin.x + rootWidth - moreRightRoot).toDp() }.coerceIn(8.dp, 72.dp)
    val canSend = model.canExport && busy == null && !switching
    val canSave = busy == null && !switching && (model.canExport || (shared && partnerBmp != null))

    BackHandler(enabled = !viewer && !savedOpen) {
        when {
            busy != null -> Unit
            confirm -> {
                confirm = false
                leaveAfterSave = false
            }
            confirmClear -> confirmClear = false
            commentsKey != null -> commentsKey = null
            model.eyedrop -> model.setEyedrop(false)
            wheel -> closeWheel()
            sheet != null -> {
                focus.clearFocus()
                sheet = null
            }
            menu -> menu = false
            else -> tryClose()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                val p = coords.positionInRoot()
                if ((rootOrigin - p).getDistance() > 0.5f) rootOrigin = p
                val w = coords.size.width.coerceAtLeast(1)
                val h = coords.size.height.coerceAtLeast(1)
                if (rootWidth != w) rootWidth = w
                if (rootHeight != h) rootHeight = h
            },
    ) {
        // The page fills the whole screen behind the bars, so zooming is never cut off by a frame.
        StudioPaper(
            model = model,
            partner = if (shared) partnerBmp else null,
            enabled = drawingOn,
            paper = paperRect,
            modifier = Modifier.fillMaxSize(),
        )
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StudioBar(
                model = model,
                board = board,
                pinned = pinned,
                page = page,
                onBack = { tryClose() },
                onUndo = { model.undo() },
                onRedo = { model.redo() },
                onBoard = { switchBoard(it) },
                comments = remember(drawNotesRev) { DrawNotes.count(context, DrawNotes.sharedKey(context)) },
                onMore = { topLeft, size ->
                    moreBottomRoot = topLeft.y + size.height
                    moreRightRoot = topLeft.x + size.width
                },
                menuOpen = menu,
                onMenu = {
                    focus.clearFocus()
                    wheel = false
                    sheet = null
                    menu = !menu
                },
            )
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        val at = coords.positionInRoot()
                        val w = coords.size.width.toFloat()
                        val h = coords.size.height.toFloat()
                        val side = minOf(w, h).coerceAtLeast(48f)
                        val next = androidx.compose.ui.geometry.Rect(
                            at.x - rootOrigin.x + (w - side) / 2f,
                            at.y - rootOrigin.y + (h - side) / 2f,
                            at.x - rootOrigin.x + (w + side) / 2f,
                            at.y - rootOrigin.y + (h + side) / 2f,
                        )
                        val old = paperRect
                        if (old == null || kotlin.math.abs(old.left - next.left) > 0.5f || kotlin.math.abs(old.top - next.top) > 0.5f || kotlin.math.abs(old.width - next.width) > 0.5f) paperRect = next
                    },
            ) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val side = minOf(maxWidth, maxHeight).coerceAtLeast(48.dp)
                    val who = name.ifBlank { stringResource(R.string.partner_fallback) }
                    Box(
                        Modifier
                            .size(side)
                            .align(Alignment.Center),
                    ) {
                        DrewChipFade(
                            visible = shared && drewNow,
                            name = who,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp),
                        )
                    }
                    if (sizePreview) {
                        val pr = paperRect
                        val ink = Color(model.colorArgb)
                        val alpha = model.opacity.coerceIn(0.05f, 1f)
                        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                            // Page pixels to screen pixels: the page fills paperRect at zoom 1, times the zoom.
                            val perPx = if (pr != null && model.side > 0) pr.width / model.side else 1f
                            val d = (model.sizePx * perPx * model.viewScale).coerceIn(2f, size.minDimension * 0.92f)
                            val c = center
                            drawCircle(Color.Black.copy(alpha = 0.18f), d / 2f + 3.dp.toPx(), c)
                            drawCircle(Color.White, d / 2f + 1.5.dp.toPx(), c)
                            drawCircle(ink.copy(alpha = alpha), d / 2f, c)
                            drawCircle(ink, d / 2f, c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                        }
                    }
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!shared && partner != null) {
                    PartnerChip(onClick = {
                        focus.clearFocus()
                        sheet = null
                        wheel = false
                        menu = false
                        viewer = true
                    })
                }
                if (model.floatImage != null) {
                    FloatBar(
                        onCancel = { model.cancelFloat() },
                        onTurn = { model.turnFloat90() },
                        onPlace = { model.placeFloat() },
                    )
                } else {
                    DockRow(
                        model = model,
                        sheet = sheet,
                        busy = busy,
                        canSend = canSend,
                        onPlace = ::placeTool,
                        onTool = ::toggleSheet,
                        onPickTool = { picked ->
                            if (model.tool == picked && (picked == DrawTool.Brush || picked == DrawTool.Eraser)) {
                                toggleSheet(DrawSheet.Brush)
                            } else {
                                model.setTool(picked)
                                if (sheet == DrawSheet.Brush) sheet = null
                                persist()
                            }
                        },
                        onSend = {
                            leaveAfterSave = false
                            export(send = true)
                        },
                        onSettle = { persist() },
                        onSizeActive = { sizePreview = it },
                        modifier = Modifier.onGloballyPositioned { coords ->
                            val top = coords.positionInRoot().y
                            if (dockTopRoot.isNaN() || kotlin.math.abs(dockTopRoot - top) > 0.5f) dockTopRoot = top
                        },
                    )
                }
            }
        }

        if (model.viewMoved) {
            // After a zoom, pan or turn: one tap puts the page back. Floats just above the colour button.
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp + 60.dp + 12.dp + 6.dp, bottom = scrimBottom + 14.dp + 60.dp + 12.dp)
                    .size(48.dp)
                    .shadow(6.dp, CircleShape)
                    .ldGlass(CircleShape, solid = true),
                contentAlignment = Alignment.Center,
            ) {
                ToolButton(Lu.LocateFixed, stringResource(R.string.draw_reset_view), size = 48.dp, onClick = { model.resetView() })
            }
        }
        if (model.floatImage == null) {
            CommentsButton(
                count = remember(drawNotesRev) { DrawNotes.count(context, DrawNotes.sharedKey(context)) },
                description = stringResource(R.string.draw_comments),
                onClick = {
                    focus.clearFocus()
                    sheet = null
                    menu = false
                    commentsKey = DrawNotes.sharedKey(context)
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp + 6.dp, bottom = scrimBottom + 14.dp + 6.dp),
            )
            ColorButton(
                color = Color(model.colorArgb),
                highlighted = sheet == DrawSheet.Color,
                description = stringResource(R.string.draw_color),
                onPlace = { at, size -> placeTool(DrawSheet.Color, at, size) },
                onClick = { toggleSheet(DrawSheet.Color) },
                onPickStart = {
                    focus.clearFocus()
                    sheet = null
                    wheel = false
                    menu = false
                    model.setEyedrop(true)
                },
                onPickMove = { at ->
                    val pr = paperRect
                    if (pr != null) {
                        val n = screenToPaper(model, pr, at - rootOrigin)
                        model.eyeMove(n.x, n.y, if (shared) partnerBmp else null)
                    }
                },
                onPickEnd = { cancelled ->
                    if (cancelled) {
                        model.setEyedrop(false)
                    } else if (model.eyeCommit()) {
                        persist()
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp + 60.dp + 12.dp, bottom = scrimBottom + 14.dp),
            )
        }
        if (sheet != null) {
            Scrim(bottom = scrimBottom) {
                focus.clearFocus()
                if (wheel) closeWheel()
                sheet = null
            }
        }
        if (shownSheet != null) {
            val current = shownSheet!!
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, bottom = sheetBottom)
                    .fillMaxWidth(),
            ) {
                key(current) {
                PopIn(
                    visible = sheet == current,
                    origin = originOf(toolAt[current]),
                    rise = true,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SheetSurface {
                        when (current) {
                            DrawSheet.Brush -> BrushSheet(model) { kind ->
                                if (kind != model.brush) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                }
                                model.setBrush(kind)
                                if (model.tool != DrawTool.Eraser) model.setTool(DrawTool.Brush)
                                persist()
                            }
                            DrawSheet.Color -> ColorSheet(
                                model = model,
                                onSwatch = { color ->
                                    model.setColor(color)
                                    model.pushRecent(color)
                                    persist()
                                },
                                onWheelPlaced = { x, y ->
                                    val next = Offset(x, y)
                                    val old = wheelAt
                                    if (old == null || (old - next).getDistance() > 1f) wheelAt = next
                                },
                                onWheel = { wheel = true },
                                onEyedrop = {
                                    sheet = null
                                    model.setEyedrop(true)
                                    showNotice(context.getString(R.string.draw_eyedropper_hint), true)
                                },
                            )
                            DrawSheet.Size -> SizeSheet(
                                model = model,
                                onChange = { model.setSize(it) },
                                onFinish = { persist() },
                            )
                            DrawSheet.Opacity -> OpacitySheet(
                                model = model,
                                onChange = { model.setOpacity(it) },
                                onFinish = { persist() },
                            )
                            DrawSheet.Layers -> LayersSheet(model)
                            DrawSheet.Paper -> Column(Modifier.padding(12.dp)) {
                                PaperRow(model.paper) { kind ->
                                    model.setPaper(kind)
                                    persist()
                                    scope.launch {
                                        delay(80)
                                        try {
                                            DrawingWidget.updateAll(app)
                                        } catch (_: Exception) {
                                            // The next layer write updates the widget.
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }
        if (wheel) {
            Scrim(bottom = scrimBottom) { closeWheel() }
        }
        PopIn(
            visible = wheel,
            origin = originOf(wheelAt),
            rise = true,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .imePadding()
                .padding(start = 16.dp, end = 16.dp, bottom = sheetBottom)
                .fillMaxWidth(),
        ) {
            SheetSurface {
                DrawWheelBody(
                    colorArgb = model.colorArgb,
                    onColor = { model.setColor(it) },
                    onDone = { closeWheel() },
                )
            }
        }
        if (menu) {
            Scrim(bottom = 0.dp) { menu = false }
        }
        PopIn(
            visible = menu,
            origin = TransformOrigin(1f, 0f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = menuTop, end = menuEnd),
        ) {
            ClearMenu(
                pinnedHere = pinned == board,
                comments = remember(drawNotesRev) { DrawNotes.count(context, DrawNotes.sharedKey(context)) },
                onPin = {
                    menu = false
                    pinned = board
                    DrawStore.setPinned(app, board)
                    showNotice(context.getString(R.string.draw_pinned_on, board + 1), true)
                    DrawingWidget.updateAll(app)
                },
                onComments = {
                    menu = false
                    commentsKey = DrawNotes.sharedKey(context)
                },
                clearEnabled = model.hasLayer(),
                shared = shared,
                saveEnabled = canSave,
                onSave = {
                    menu = false
                    leaveAfterSave = false
                    export(send = false)
                },
                onPicture = {
                    menu = false
                    pickPicture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onPaper = {
                    menu = false
                    toggleSheet(DrawSheet.Paper)
                },
                onSaved = {
                    menu = false
                    savedOpen = true
                },
                onNewPage = { newPage() },
                onClear = {
                    menu = false
                    if (shared) {
                        confirmClear = true
                    } else {
                        keepFile = false
                        model.clear()
                    }
                },
            )
        }
        if (confirm) {
            DimScrim {
                confirm = false
                leaveAfterSave = false
            }
        }
        PopIn(
            visible = confirm,
            origin = TransformOrigin(0.5f, 0.4f),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 32.dp)
                .fillMaxWidth(),
        ) {
            UnsavedDialog(
                busy = busy != null,
                onKeep = {
                    confirm = false
                    leaveAfterSave = false
                },
                onSave = {
                    leaveAfterSave = true
                    export(send = false)
                },
                onDiscard = {
                    val dropShared = shared
                    flushOn = false
                    model.wipe()
                    scope.launch(Dispatchers.IO) {
                        try {
                            DrawStore.deleteMine(app, dropShared)
                            DrawingWidget.updateAll(app)
                        } catch (_: Exception) {
                            // Closing still leaves the canvas. The file is removed on the next open if this failed.
                        }
                    }
                    confirm = false
                    leaveAfterSave = false
                    onClose()
                },
            )
        }
        PopIn(
            visible = notice != null,
            origin = TransformOrigin(0.5f, 0f),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 12.dp),
        ) {
            val chip = notice ?: heldNotice
            if (chip != null) NoticeChip(chip)
        }
        if (confirmClear) {
            DimScrim { confirmClear = false }
        }
        PopIn(
            visible = confirmClear,
            origin = TransformOrigin(0.5f, 0.4f),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 32.dp)
                .fillMaxWidth(),
        ) {
            ClearLayerDialog(
                onCancel = { confirmClear = false },
                onClear = {
                    confirmClear = false
                    keepFile = false
                    // A cleared drawing loses its comments, here and on my partner's phone.
                    AppScope.scope.launch { DrawNotes.clearSharedEverywhere(context) }
                    model.clear()
                },
            )
        }
        if (viewer) {
            PartnerDrawViewer(onClose = { viewer = false })
        }
        commentsKey?.let { DrawCommentsSheet(it, onClose = { commentsKey = null }) }
        if (savedOpen) {
            SavedDrawingsOverlay(onClose = { savedOpen = false })
        }
    }
}

private enum class DrawSheet { Brush, Color, Size, Opacity, Layers, Paper }

private enum class Busy { Save, Send, Page }

private data class Notice(val id: Int, val text: String, val ok: Boolean)

/**
 * DATA-FLOW for a shared send: only this phone's transparent layer is encrypted
 * inside [DrawSend.sendLayer]. PUT /file/{fid} carries ciphertext only, kept 7 days.
 * The sealed `draw` message adds `layer` = shared and `page`. wake is false.
 * The composite is not uploaded.
 * DATA-FLOW for a separate send: the full page, same path, no `layer` field.
 * See [DrawSend.send].
 * DATA-FLOW for a save: none. The PNG stays in filesDir/drawings/saved.
 * A shared save is paper plus both layers.
 */
private suspend fun writeDrawing(
    context: android.content.Context,
    bitmap: Bitmap,
    send: Boolean,
    shared: Boolean,
    page: Int,
    board: Int,
): Boolean {
    return if (send && shared) {
        // Keep the on-disk layer in step with the bytes we upload, for the widget.
        DrawStore.writeMine(context, true, bitmap)
        val png = bitmapToPng(bitmap) ?: return false
        // DATA-FLOW: encrypted layer upload + sealed draw message (layer, page). See [DrawSend.sendLayer].
        DrawSend.sendLayer(context, png, page, board)
    } else if (send) {
        val png = bitmapToPng(bitmap) ?: return false
        // DATA-FLOW: encrypted file upload + sealed draw message. See [DrawSend.send].
        DrawSend.send(context, png)
    } else {
        // DATA-FLOW: none. Local file under filesDir/drawings/saved.
        DrawStore.save(context, bitmap) != null
    }
}

/**
 * The top bar: one slim row of separate glass buttons, so the page shows between them.
 * Back and the two boards on the left; undo, redo and the menu on the right. Pin and comments are in the menu.
 */
@Composable
private fun StudioBar(
    model: DrawingViewModel,
    board: Int,
    pinned: Int,
    page: Int,
    onBack: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onBoard: (Int) -> Unit,
    comments: Int,
    onMore: (Offset, IntSize) -> Unit,
    menuOpen: Boolean,
    onMenu: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val compact = maxWidth < 370.dp
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        GlassDisc { ToolButton(Lu.ChevronLeft, stringResource(R.string.back), size = 42.dp, onClick = onBack) }
        Row(
            modifier = Modifier
                .height(42.dp)
                .ldGlass(CircleShape, solid = true)
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (i in 0 until DrawStore.BOARDS) {
                ModeSegment(
                    label = (if (compact) "${i + 1}" else stringResource(R.string.draw_board_n, i + 1)) + if (pinned == i) " •" else "",
                    selected = board == i,
                    onClick = { onBoard(i) },
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier.height(42.dp).ldGlass(CircleShape, solid = true),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolButton(
                icon = Lu.Undo2,
                description = stringResource(R.string.draw_undo),
                size = 42.dp,
                enabled = model.canUndo || model.drawing,
                onClick = onUndo,
            )
            ToolButton(
                icon = Lu.Redo2,
                description = stringResource(R.string.draw_redo),
                size = 42.dp,
                enabled = model.canRedo && !model.drawing,
                onClick = onRedo,
            )
        }
        GlassDisc {
            ToolButton(
                icon = Lu.EllipsisVertical,
                description = stringResource(R.string.draw_more),
                size = 42.dp,
                highlighted = menuOpen,
                dot = if (comments > 0) LdColors.primary else null,
                onPlace = onMore,
                onClick = onMenu,
            )
        }
    }
    }
}

@Composable
private fun GlassDisc(content: @Composable () -> Unit) {
    Box(Modifier.size(42.dp).ldGlass(CircleShape, solid = true), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun ModeSegment(label: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember(label) { MutableInteractionSource() }
    val shape = CircleShape
    Box(
        modifier = Modifier
            .pressScale(interaction)
            .height(34.dp)
            .clip(shape)
            .background(if (selected) LdColors.primary else Color.Transparent)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = LdType.Caption,
            color = if (selected) Color.White else LdColors.onGlass,
            maxLines = 1,
        )
    }
}

@Composable
private fun DrewChipFade(visible: Boolean, name: String, modifier: Modifier = Modifier) {
    // Own composable: the studio Column would otherwise bind the column AnimatedVisibility.
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(Motion.tween<Float>(180)),
        exit = fadeOut(Motion.tween<Float>(140)),
        modifier = modifier,
    ) {
        DrewChip(name)
    }
}

@Composable
private fun DrewChip(name: String) {
    val shape = RoundedCornerShape(LdRadius.chip)
    Text(
        stringResource(R.string.draw_partner_drew, name),
        modifier = Modifier
            .darkGlass(shape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        style = LdType.Caption,
        color = LdColors.onGlass,
        maxLines = 1,
    )
}

@Composable
private fun PaperRow(selected: PaperKind, onPick: (PaperKind) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PaperKind.entries.forEach { kind ->
            PaperChip(kind = kind, selected = kind == selected, onClick = { onPick(kind) })
        }
    }
}

@Composable
private fun PaperChip(kind: PaperKind, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember(kind) { MutableInteractionSource() }
    val shape = RoundedCornerShape(LdRadius.chip)
    val label = stringResource(
        when (kind) {
            PaperKind.White -> R.string.draw_paper_white
            PaperKind.Cream -> R.string.draw_paper_cream
            PaperKind.Dark -> R.string.draw_paper_dark
            PaperKind.Clear -> R.string.draw_paper_clear
        },
    )
    Row(
        modifier = Modifier
            .pressScale(interaction)
            .height(48.dp)
            .then(
                if (selected) {
                    Modifier.clip(shape).background(LdColors.white.copy(alpha = 0.92f))
                } else {
                    Modifier.darkGlass(shape)
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (kind == PaperKind.Clear) MiniChecker()
        Text(label, style = LdType.Caption, color = if (selected) LdColors.navy else LdColors.onGlass, maxLines = 1)
    }
}

@Composable
private fun MiniChecker() {
    Column(
        Modifier
            .size(16.dp)
            .clip(RoundedCornerShape(4.dp)),
    ) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.weight(1f).fillMaxSize().background(LdColors.checkerLight))
            Box(Modifier.weight(1f).fillMaxSize().background(LdColors.checkerDark))
        }
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.weight(1f).fillMaxSize().background(LdColors.checkerDark))
            Box(Modifier.weight(1f).fillMaxSize().background(LdColors.checkerLight))
        }
    }
}

@Composable
private fun PartnerChip(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(LdRadius.chip)
    Row(
        modifier = Modifier
            .appear(0)
            .pressScale(interaction)
            .height(48.dp)
            .darkGlass(shape)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LuIcon(Lu.Image, contentDescription = null, tint = LdColors.onGlass, size = 20.dp)
        Text(stringResource(R.string.draw_partner), style = LdType.Caption, color = LdColors.onGlass, maxLines = 1)
    }
}

/**
 * The bottom of the studio, like a paint app: opacity and size sliders, then one row of tools.
 * The first tool is the brush, showing which brush is on; tapping it again opens the brush list.
 */
@Composable
private fun DockRow(
    model: DrawingViewModel,
    sheet: DrawSheet?,
    busy: Busy?,
    canSend: Boolean,
    onPlace: (DrawSheet, Offset, IntSize) -> Unit,
    onTool: (DrawSheet) -> Unit,
    onPickTool: (DrawTool) -> Unit,
    onSend: () -> Unit,
    onSettle: () -> Unit,
    onSizeActive: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (model.brush == BrushKind.Solid && model.tool == DrawTool.Brush) {
            PillSlider(
                label = stringResource(R.string.draw_soft),
                value = "${(model.softness * 100f).roundToInt()}%",
                fraction = model.softness,
                onFraction = { f -> model.setSoftness(f) },
                onDone = onSettle,
            )
        }
        val percent = (model.opacity * 100f).roundToInt().coerceIn(5, 100)
        PillSlider(
            label = stringResource(R.string.draw_opacity),
            value = "$percent%",
            fraction = (model.opacity - 0.05f) / 0.95f,
            onFraction = { f -> model.setOpacity(0.05f + 0.95f * f) },
            onDone = onSettle,
        )
        val maxB = model.maxBrush()
        val span = kotlin.math.ln(maxB / MIN_BRUSH)
        val size = model.sizePx
        PillSlider(
            label = stringResource(R.string.draw_size),
            value = if (size < 2f) String.format(java.util.Locale.US, "%.1f", size) else size.roundToInt().toString(),
            fraction = (kotlin.math.ln(size.coerceAtLeast(MIN_BRUSH) / MIN_BRUSH) / span).coerceIn(0f, 1f),
            // Even steps on a curve: fine control over thin brushes, and still up to half the page.
            onFraction = { f -> model.setSize(MIN_BRUSH * kotlin.math.exp(span * f)) },
            onDone = onSettle,
            onActive = onSizeActive,
            dot = Color(model.colorArgb),
        )
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val roomy = maxWidth >= 340.dp
            Row(
                Modifier
                    .fillMaxWidth()
                    .ldGlass(RoundedCornerShape(LdRadius.card), solid = true)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                BrushPill(
                    label = stringResource(model.brush.label()),
                    showLabel = roomy,
                    selected = model.tool == DrawTool.Brush || sheet == DrawSheet.Brush,
                    onPlace = { at, s -> onPlace(DrawSheet.Brush, at, s) },
                    onClick = { onPickTool(DrawTool.Brush) },
                )
                ToolButton(Lu.Eraser, stringResource(R.string.draw_eraser), size = 42.dp, highlighted = model.tool == DrawTool.Eraser, onClick = { onPickTool(DrawTool.Eraser) })
                ToolButton(Lu.Edit3, stringResource(R.string.draw_tool_smudge), size = 42.dp, highlighted = model.tool == DrawTool.Smudge, onClick = { onPickTool(DrawTool.Smudge) })
                ToolButton(Lu.Droplet, stringResource(R.string.draw_tool_blur), size = 42.dp, highlighted = model.tool == DrawTool.Blur, onClick = { onPickTool(DrawTool.Blur) })
                ToolButton(Lu.PaintBucket, stringResource(R.string.draw_tool_fill), size = 42.dp, highlighted = model.tool == DrawTool.Fill, onClick = { onPickTool(DrawTool.Fill) })
                Spacer(Modifier.weight(1f))
                ToolButton(
                    icon = Lu.Layers,
                    description = stringResource(R.string.draw_layers_s),
                    size = 42.dp,
                    highlighted = sheet == DrawSheet.Layers,
                    onPlace = { at, s -> onPlace(DrawSheet.Layers, at, s) },
                    onClick = { onTool(DrawSheet.Layers) },
                )
                SendButton(enabled = canSend, spinning = busy == Busy.Send, onClick = onSend)
            }
        }
    }
}

/** The brush button: the brush icon and the name of the brush that is on. */
@Composable
private fun BrushPill(label: String, showLabel: Boolean, selected: Boolean, onPlace: (Offset, IntSize) -> Unit, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val ink = if (selected) LdColors.primary else LdColors.onGlass
    Row(
        Modifier
            .pressScale(interaction)
            .height(42.dp)
            .clip(CircleShape)
            .background(if (selected) LdColors.primary.copy(alpha = 0.14f) else Color.Transparent)
            .onGloballyPositioned { c -> onPlace(c.positionInRoot(), IntSize(c.size.width, c.size.height)) }
            .clickable(interactionSource = interaction, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LuIcon(Lu.Brush, contentDescription = label, tint = ink, size = 20.dp, selected = selected)
    }
}

/**
 * A slim slider like a paint app's: the whole pill is the track and shows its value. Drag left or
 * right anywhere on it; it moves by how far the finger moves, so it never jumps under a tap.
 */
@Composable
private fun PillSlider(
    label: String,
    value: String,
    fraction: Float,
    onFraction: (Float) -> Unit,
    onDone: () -> Unit,
    onActive: (Boolean) -> Unit = {},
    dot: Color? = null,
) {
    val active = rememberUpdatedState(onActive)
    val current = rememberUpdatedState(fraction)
    val change = rememberUpdatedState(onFraction)
    val done = rememberUpdatedState(onDone)
    val f = fraction.coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(34.dp)
            .ldGlass(CircleShape, solid = true)
            .pointerInput(Unit) {
                var at = 0f
                detectHorizontalDragGestures(
                    onDragStart = { at = current.value; active.value(true) },
                    onDragEnd = { active.value(false); done.value() },
                    onDragCancel = { active.value(false); done.value() },
                ) { change0, dx ->
                    change0.consume()
                    at = (at + dx / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    change.value(at)
                }
            }
            .semantics { contentDescription = "$label $value" },
    ) {
        Box(
            Modifier
                .fillMaxWidth(f.coerceAtLeast(0.001f))
                .fillMaxHeight()
                .clip(CircleShape)
                .background(LdColors.primary.copy(alpha = 0.22f)),
        )
        Row(
            Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (dot != null) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(dot).border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape))
            }
            Text(label, style = LdType.Caption, color = LdColors.onGlass, maxLines = 1)
            Spacer(Modifier.weight(1f))
            Text(value, style = LdType.Caption.copy(fontFeatureSettings = "tnum"), color = LdColors.onGlass, maxLines = 1)
        }
    }
}

/** The floating comments button beside the colour button, with a count when there are comments. */
@Composable
private fun CommentsButton(count: Int, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Box(modifier.pressScale(interaction).size(48.dp)) {
        Box(
            Modifier
                .fillMaxSize()
                .shadow(6.dp, CircleShape)
                .ldGlass(CircleShape, solid = true)
                .clickable(interactionSource = interaction, indication = LocalIndication.current, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            LuIcon(Lu.MessageCircle, contentDescription = description, tint = LdColors.onGlass, size = 22.dp)
        }
        if (count > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-2).dp)
                    .sizeIn(minWidth = 18.dp, minHeight = 18.dp)
                    .background(LdColors.primary, CircleShape)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (count > 99) "99+" else "$count", style = LdType.Caption.copy(fontSize = 10.sp), color = Color.White, maxLines = 1)
            }
        }
    }
}

/**
 * The floating colour button. A tap opens the colours. Press and hold turns it into a colour picker:
 * slide the finger onto the page and let go where the colour should come from.
 */
@Composable
private fun ColorButton(
    color: Color,
    highlighted: Boolean,
    description: String,
    onPlace: (Offset, IntSize) -> Unit,
    onClick: () -> Unit,
    onPickStart: () -> Unit,
    onPickMove: (Offset) -> Unit,
    onPickEnd: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    // Kept to turn finger points into screen points; it accounts for the press shrink.
    val coordsRef = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    var down by remember { mutableStateOf(false) }
    val click = rememberUpdatedState(onClick)
    val start = rememberUpdatedState(onPickStart)
    val move = rememberUpdatedState(onPickMove)
    val end = rememberUpdatedState(onPickEnd)
    val scale by animateFloatAsState(if (down) 0.9f else 1f, label = "colorPress")
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .size(60.dp)
            .onGloballyPositioned { coords ->
                coordsRef[0] = coords
                onPlace(coords.positionInRoot(), IntSize(coords.size.width, coords.size.height))
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown()
                    first.consume()
                    down = true
                    var picking = false
                    var done = false
                    try {
                        var up: androidx.compose.ui.input.pointer.PointerInputChange? = null
                        val inTime = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            up = waitForUpOrCancellation()
                        } != null
                        if (inTime) {
                            down = false
                            if (up != null) click.value()
                            done = true
                            return@awaitEachGesture
                        }
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        picking = true
                        start.value()
                        fun rootOf(p: Offset): Offset = coordsRef[0]?.takeIf { it.isAttached }?.localToRoot(p) ?: p
                        move.value(rootOf(first.position))
                        while (true) {
                            val ev = awaitPointerEvent()
                            val c = ev.changes.firstOrNull { it.id == first.id } ?: break
                            c.consume()
                            if (!c.pressed) {
                                done = true
                                end.value(false)
                                break
                            }
                            move.value(rootOf(c.position))
                        }
                    } finally {
                        down = false
                        if (picking && !done) end.value(true)
                    }
                }
            }
            .semantics {
                contentDescription = description
                role = Role.Button
                onClick {
                    click.value()
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // A dark outer ring and a white inner ring, so the button shows on any colour and any background.
        Box(
            Modifier
                .size(if (highlighted) 56.dp else 52.dp)
                .shadow(8.dp, CircleShape)
                .clip(CircleShape)
                .background(color)
                .border(3.dp, Color.White, CircleShape)
                .border(1.dp, Color.Black.copy(alpha = 0.45f), CircleShape),
        )
    }
}

@Composable
private fun FloatBar(onCancel: () -> Unit, onTurn: () -> Unit, onPlace: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .ldGlass(RoundedCornerShape(LdRadius.card), solid = true)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ToolButton(Lu.X, stringResource(R.string.draw_cancel), onClick = onCancel)
        ToolButton(Lu.RefreshCw, stringResource(R.string.draw_picture_turn), onClick = onTurn)
        Text(
            stringResource(R.string.draw_picture_hint),
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            style = LdType.Caption,
            color = LdColors.onGlassMuted,
            maxLines = 2,
        )
        SendButton(enabled = true, spinning = false, onClick = onPlace, icon = Lu.Check, description = stringResource(R.string.draw_picture_place))
    }
}

@Composable
private fun LayersSheet(model: DrawingViewModel) {
    val list = model.layerList
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 460.dp)
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.draw_layers_count, list.size, MAX_LAYERS),
                modifier = Modifier.weight(1f).padding(start = 4.dp),
                style = LdType.Title,
                color = LdColors.onGlass,
            )
            ToolButton(
                icon = Lu.Plus,
                description = stringResource(R.string.draw_layer_add),
                enabled = list.size < MAX_LAYERS,
                onClick = { model.addLayer() },
            )
        }
        for (i in list.indices.reversed()) {
            val info = list[i]
            val active = i == model.activeIndex
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(LdRadius.chip))
                    .background(if (active) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { model.selectLayer(i) }
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolButton(
                    icon = if (info.visible) Lu.Eye else Lu.EyeOff,
                    description = stringResource(R.string.draw_layer_visible),
                    onClick = { model.setLayerVisible(i, !info.visible) },
                )
                Text(
                    stringResource(R.string.draw_layer_n_s, i + 1) + if (info.empty) "" else " •",
                    modifier = Modifier.weight(1f),
                    style = LdType.Body,
                    color = if (active) LdColors.white else LdColors.onGlass,
                    maxLines = 1,
                )
                ToolButton(Lu.ChevronUp, stringResource(R.string.draw_layer_up), enabled = i < list.size - 1) { model.moveLayer(i, 1) }
                ToolButton(Lu.ChevronDown, stringResource(R.string.draw_layer_down), enabled = i > 0) { model.moveLayer(i, -1) }
            }
        }
        val at = model.activeIndex
        val cur = list.getOrNull(at)
        if (cur != null) {
            Text(
                stringResource(R.string.draw_layer_opacity_s, (cur.opacity * 100f).roundToInt()),
                modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                style = LdType.Caption,
                color = LdColors.onGlassMuted,
            )
            Slider(
                value = cur.opacity,
                onValueChange = { model.setLayerOpacity(at, it) },
                valueRange = 0.05f..1f,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ToolButton(Lu.Copy, stringResource(R.string.draw_layer_merge), enabled = at > 0) { model.mergeDown(at) }
                ToolButton(Lu.Eraser, stringResource(R.string.draw_layer_clear), enabled = !cur.empty) { model.clearLayer(at) }
                ToolButton(Lu.Trash2, stringResource(R.string.draw_layer_delete_s), enabled = list.size > 1) { model.deleteLayer(at) }
            }
        }
    }
}

@Composable
private fun ToolButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    spinning: Boolean = false,
    dot: Color? = null,
    size: Dp = 48.dp,
    onPlace: ((Offset, IntSize) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember(description) { MutableInteractionSource() }
    val tint = when {
        !enabled -> LdColors.onGlass.copy(alpha = 0.35f)
        highlighted -> LdColors.primary
        else -> LdColors.onGlass
    }
    Box(
        modifier = Modifier
            .pressScale(interaction)
            .size(size)
            .clip(CircleShape)
            .background(if (highlighted) LdColors.primary.copy(alpha = 0.14f) else Color.Transparent)
            .onGloballyPositioned { coords ->
                onPlace?.invoke(coords.positionInRoot(), IntSize(coords.size.width, coords.size.height))
            }
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                enabled = enabled && !spinning,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (spinning) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), color = LdColors.onGlass, strokeWidth = 2.dp)
        } else {
            LuIcon(icon, contentDescription = description, tint = tint, size = 22.dp, selected = highlighted)
        }
        if (dot != null && !spinning) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dot)
                    .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape),
            )
        }
    }
}

@Composable
private fun SendButton(
    enabled: Boolean,
    spinning: Boolean,
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Lu.Send,
    description: String = stringResource(R.string.draw_send),
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .pressScale(interaction)
            .size(48.dp)
            .clip(CircleShape)
            .background(if (enabled) LdColors.primary else LdColors.primary.copy(alpha = 0.35f))
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                enabled = enabled && !spinning,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (spinning) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), color = LdColors.white, strokeWidth = 2.dp)
        } else {
            LuIcon(
                icon,
                contentDescription = description,
                tint = LdColors.white,
                size = 22.dp,
            )
        }
    }
}

@Composable
private fun SheetSurface(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalOnGlass provides true) {
        Column(
            Modifier
                .fillMaxWidth()
                .ldGlass(RoundedCornerShape(LdRadius.card), solid = true),
        ) {
            content()
        }
    }
}

@Composable
private fun Scrim(bottom: Dp, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxSize()
            .padding(bottom = bottom)
            .clickable(interaction, indication = null, onClick = onClick),
    )
}

@Composable
private fun DimScrim(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.28f))
            .clickable(interaction, indication = null, onClick = onClick),
    )
}

@Composable
private fun ClearMenu(
    pinnedHere: Boolean,
    comments: Int,
    onPin: () -> Unit,
    onComments: () -> Unit,
    clearEnabled: Boolean,
    shared: Boolean,
    saveEnabled: Boolean,
    onSave: () -> Unit,
    onPicture: () -> Unit,
    onPaper: () -> Unit,
    onSaved: () -> Unit,
    onNewPage: () -> Unit,
    onClear: () -> Unit,
) {
    val shape = RoundedCornerShape(LdRadius.tile)
    Column(
        Modifier
            .widthIn(min = 200.dp, max = 260.dp)
            .darkGlass(shape)
            .padding(4.dp),
    ) {
        MenuRow(icon = Lu.Pin, label = stringResource(R.string.draw_pin_board), enabled = !pinnedHere, onClick = onPin)
        MenuRow(icon = Lu.ImagePlus, label = stringResource(R.string.draw_add_picture), enabled = true, onClick = onPicture)
        MenuRow(icon = Lu.Wallpaper, label = stringResource(R.string.draw_paper_menu), enabled = true, onClick = onPaper)
        MenuRow(icon = Lu.Save, label = stringResource(R.string.draw_save), enabled = saveEnabled, onClick = onSave)
        MenuRow(icon = Lu.Image, label = stringResource(R.string.draw_saved_title), enabled = true, onClick = onSaved)
        if (shared) {
            MenuRow(icon = Lu.Plus, label = stringResource(R.string.draw_new_page), enabled = true, onClick = onNewPage)
        }
        MenuRow(icon = Lu.Trash2, label = stringResource(R.string.draw_clear), enabled = clearEnabled, onClick = onClear)
    }
}

@Composable
private fun MenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val item = RoundedCornerShape(LdRadius.inner(LdRadius.tile, 4.dp))
    val interaction = remember(label) { MutableInteractionSource() }
    val ink = if (enabled) LdColors.onGlass else LdColors.onGlass.copy(alpha = 0.35f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .heightIn(min = 48.dp)
            .clip(item)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LuIcon(icon, contentDescription = null, tint = ink, size = 20.dp)
        Text(label, style = LdType.Title, color = ink, maxLines = 1)
    }
}

@Composable
private fun ClearLayerDialog(onCancel: () -> Unit, onClear: () -> Unit) {
    val shape = RoundedCornerShape(LdRadius.card)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .darkGlass(shape)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = {})
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.draw_clear_title), style = LdType.Title, color = LdColors.onGlass)
        Text(stringResource(R.string.draw_clear_body), style = LdType.Body, color = LdColors.onGlassMuted)
        DialogButton(
            text = stringResource(R.string.draw_cancel),
            style = LdButtonStyle.Primary,
            enabled = true,
            onClick = onCancel,
        )
        DialogButton(
            text = stringResource(R.string.draw_clear),
            style = LdButtonStyle.Tertiary,
            enabled = true,
            contentColor = Color(0xFFFFB4AB),
            onClick = onClear,
        )
    }
}

@Composable
private fun NoticeChip(notice: Notice) {
    val shape = RoundedCornerShape(LdRadius.chip)
    val fg = if (notice.ok) LdColors.white else LdColors.onGlass
    val plate = if (notice.ok) {
        Modifier.clip(shape).background(LdColors.success)
    } else {
        Modifier.darkGlass(shape)
    }
    Row(
        modifier = Modifier
            .then(plate)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LuIcon(
            if (notice.ok) Lu.Check else Lu.TriangleAlert,
            contentDescription = null,
            tint = if (notice.ok) LdColors.white else Color(0xFFFFB4AB),
            size = 18.dp,
        )
        Text(notice.text, style = LdType.Caption, color = fg, maxLines = 2)
    }
}

@Composable
private fun UnsavedDialog(
    busy: Boolean,
    onKeep: () -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
) {
    val shape = RoundedCornerShape(LdRadius.card)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .darkGlass(shape)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = {})
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.draw_unsaved_title), style = LdType.Title, color = LdColors.onGlass)
        Text(stringResource(R.string.draw_unsaved_body), style = LdType.Body, color = LdColors.onGlassMuted)
        DialogButton(
            text = stringResource(R.string.draw_keep),
            style = LdButtonStyle.Primary,
            enabled = true,
            onClick = onKeep,
        )
        DialogButton(
            text = stringResource(R.string.draw_save),
            style = LdButtonStyle.Secondary,
            enabled = !busy,
            loading = busy,
            onClick = onSave,
        )
        DialogButton(
            text = stringResource(R.string.draw_discard),
            style = LdButtonStyle.Tertiary,
            enabled = !busy,
            contentColor = Color(0xFFFFB4AB),
            onClick = onDiscard,
        )
    }
}

@Composable
private fun DialogButton(
    text: String,
    style: LdButtonStyle,
    enabled: Boolean,
    loading: Boolean = false,
    contentColor: Color? = null,
    onClick: () -> Unit,
) {
    LdButton(
        text = text,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        style = style,
        enabled = enabled,
        loading = loading,
        contentColor = contentColor,
    )
}

@Composable
private fun PopIn(
    visible: Boolean,
    origin: TransformOrigin,
    modifier: Modifier = Modifier,
    rise: Boolean = false,
    content: @Composable () -> Unit,
) {
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(visible) { on = visible }
    Box(modifier) {
        PopupScale(visible = on, origin = origin) {
            if (rise) Rise(content) else content()
        }
    }
}

@Composable
private fun Rise(content: @Composable () -> Unit) {
    var risen by remember { mutableStateOf(!Motion.enabled) }
    LaunchedEffect(Unit) { risen = true }
    val ty by animateDpAsState(
        targetValue = if (risen) 0.dp else 16.dp,
        animationSpec = Motion.spring(visibilityThreshold = 0.5.dp),
        label = "rise",
    )
    Box(Modifier.graphicsLayer { translationY = ty.toPx() }) { content() }
}


/** Writes this phone's flat layer and, when it changed, the editable layers of the current board. */
private suspend fun writeBoard(
    app: android.content.Context,
    flat: Bitmap?,
    snap: LayerSnapshot?,
    keep: Set<Int>,
    retain: Boolean,
) {
    withContext(Dispatchers.IO) {
        if (flat == null) {
            if (!retain) DrawStore.deleteMine(app, true)
        } else {
            DrawStore.writeMine(app, true, flat)
        }
        if (snap != null) DrawStore.writeLayers(app, snap.meta, snap.bitmaps, keep)
    }
}

/** Saves the board on screen before another one is shown. */
private suspend fun saveBoardNow(app: android.content.Context, model: DrawingViewModel, retain: Boolean) {
    val flat = try {
        model.exportLayer()
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
    val snap = try {
        model.snapshotLayers()
    } catch (_: Exception) {
        null
    }
    val keep = model.layerIds()
    try {
        writeBoard(app, flat, snap, keep, retain)
    } finally {
        if (flat != null && !flat.isRecycled) flat.recycle()
        snap?.bitmaps?.values?.forEach { if (!it.isRecycled) it.recycle() }
    }
}

/** Fills [model] from the current board's saved layers, or its flat file. True when a file could not be read. */
private suspend fun loadBoardInto(app: android.content.Context, model: DrawingViewModel): Boolean {
    val saved = withContext(Dispatchers.IO) { DrawStore.readLayers(app, model.side) }
    if (saved != null) {
        val ok = model.installLayers(saved.first, saved.second)
        saved.second.values.forEach { if (!it.isRecycled) it.recycle() }
        if (ok) return false
    }
    val (loaded, failed) = withContext(Dispatchers.IO) {
        val file = DrawStore.mineFile(app, true) ?: if (model.side >= 0 && DrawStore.board(app) == 0) DrawStore.legacySeparate(app) else null
        if (file == null) {
            null to false
        } else {
            val bmp = try {
                DrawStore.decode(file, model.side)
            } catch (_: Exception) {
                null
            }
            if (bmp != null) bmp to false else null to true
        }
    }
    model.installInk(loaded)
    if (loaded != null && !loaded.isRecycled) loaded.recycle()
    return failed
}

/** A picture from the gallery, at most 1600 px on its long edge, upright. Null when it cannot be read. */
private fun decodePicture(app: android.content.Context, uri: android.net.Uri): Bitmap? {
    return try {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        app.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = app.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
            ?: return null
        val turn = try {
            app.contentResolver.openInputStream(uri)?.use { stream ->
                when (android.media.ExifInterface(stream).getAttributeInt(
                    android.media.ExifInterface.TAG_ORIENTATION, 1,
                )) {
                    android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (_: Exception) {
            0f
        }
        if (turn == 0f) raw else {
            val m = android.graphics.Matrix().apply { postRotate(turn) }
            val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            if (out !== raw) raw.recycle()
            out
        }
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}
