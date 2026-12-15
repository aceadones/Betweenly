package com.nextlayer.betweenly.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.NoticeMute
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.RingController
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.Touch
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The partner's time of day as "h:mm a", or null until their phone has told us its time zone. */
fun partnerLocalTime(context: android.content.Context, now: Long = System.currentTimeMillis()): String? {
    val minutes = Store.partnerTzMinutes(context) ?: return null
    return DateTimeFormatter.ofPattern("h:mm a").format(Instant.ofEpochMilli(now).atOffset(ZoneOffset.ofTotalSeconds(minutes * 60)))
}

/**
 * Small card opened from the chat header: photo, name, app version, their local time, battery,
 * the two ring buttons, and a Touch pad. Tapping the photo shows it full screen.
 *
 * DATA-FLOW: ring and touch messages are sent as in [RingController] and [Touch]. Nothing else leaves.
 */
@Composable
fun PartnerSheet(storeRev: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val name = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }
    val loc = Store.partnerLoc(context)
    var fullPhoto by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    val version = Store.partnerVersion(context)
    val time = partnerLocalTime(context, now)

    val hasBattery = loc != null && loc.bat in 0..100
    val versionText = if (version.isNotBlank()) {
        stringResource(R.string.partner_sheet_version_v, version.removePrefix("v").removePrefix("V"))
    } else {
        stringResource(R.string.partner_sheet_version_unknown)
    }

    Dialog(onDismissRequest = onDismiss) {
        CompositionLocalProvider(LocalOnGlass provides true) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .ldGlass(RoundedCornerShape(LdRadius.card), solid = true)
                    .padding(horizontal = 20.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val hasPhoto = Store.partnerAvatar(context) != null
                Box(
                    Modifier
                        .size(168.dp)
                        .clip(CircleShape)
                        .clickable(enabled = hasPhoto, role = Role.Button) { fullPhoto = true },
                    contentAlignment = Alignment.Center,
                ) {
                    RoundAvatar(storeRev, { Store.partnerAvatar(context) }, name, 168.dp)
                }
                Text(
                    name,
                    modifier = Modifier.padding(top = 16.dp),
                    style = MaterialTheme.typography.headlineMedium,
                    color = LdColors.onGlass,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    versionText,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(LdRadius.chip))
                        .background(LdColors.onGlass.copy(alpha = 0.10f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = LdColors.onGlassMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (time != null || hasBattery) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (time != null) {
                            SheetStat(Lu.Clock, stringResource(R.string.partner_sheet_time_label), time, Modifier.weight(1f))
                        }
                        if (hasBattery && loc != null) {
                            SheetStat(
                                if (loc.chg) Lu.BatteryCharging else Lu.Battery,
                                stringResource(R.string.partner_sheet_battery_label),
                                batteryPhrase(context, loc.bat, loc.chg),
                                Modifier.weight(1f),
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LdButton(
                        stringResource(R.string.partner_ring_message),
                        { RingController.sendPing(context) },
                        Modifier.weight(1f),
                        style = LdButtonStyle.Secondary,
                    )
                    LdButton(
                        stringResource(R.string.partner_ring_call),
                        { RingController.startCall(context); onDismiss() },
                        Modifier.weight(1f),
                    )
                }
                MuteSection(now)
            }
        }
    }
    if (fullPhoto) {
        val bytes = Store.partnerAvatar(context)
        val bmp = remember(bytes) { bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
        Dialog(
            onDismissRequest = { fullPhoto = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Box(Modifier.fillMaxSize().background(Color(0xE6000000)).clickable { fullPhoto = false }, contentAlignment = Alignment.Center) {
                if (bmp != null) {
                    Image(bmp.asImageBitmap(), name, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                }
                if (bytes != null) {
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp)) {
                        PrimaryPill(stringResource(R.string.partner_photo_download), {
                            val ok = savePartnerPhoto(context, bytes, name)
                            android.widget.Toast.makeText(
                                context,
                                context.getString(if (ok) R.string.partner_photo_saved else R.string.partner_photo_failed),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        })
                    }
                }
            }
        }
    }
}

/** Mute messages for 15 minutes, 1 hour or 6 hours. Never permanent. Shows the end time and an Unmute button. */
@Composable
private fun MuteSection(now: Long) {
    val context = LocalContext.current
    NoticeMute.init(context)
    val until by NoticeMute.chatUntil.collectAsState()
    val muted = until > now
    Column(Modifier.fillMaxWidth().padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LuIcon(Lu.BellOff, contentDescription = null, tint = LdColors.onGlassMuted, size = 18.dp)
            Text(
                if (muted) stringResource(R.string.mute_until, muteEndClock(context, until)) else stringResource(R.string.mute_chat_title),
                style = MaterialTheme.typography.titleSmall,
                color = LdColors.onGlass,
            )
        }
        if (muted) {
            LdButton(stringResource(R.string.mute_unmute), { NoticeMute.clearChat(context) }, Modifier.fillMaxWidth(), style = LdButtonStyle.Secondary)
        } else {
            MuteChips(listOf(15, 60, 360), { NoticeMute.muteChat(context, it) })
        }
    }
}

/** Saves their profile photo (a JPEG) to the gallery under Pictures/Betweenly. This phone only. */
private fun savePartnerPhoto(context: android.content.Context, jpeg: ByteArray, name: String): Boolean = try {
    val safe = name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "partner" }
    val file = "$safe-${System.currentTimeMillis()}.jpg"
    if (android.os.Build.VERSION.SDK_INT >= 29) {
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, file)
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Betweenly")
        }
        val uri = context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) false else {
            context.contentResolver.openOutputStream(uri)?.use { it.write(jpeg) } != null
        }
    } else {
        val dir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES)
        if (dir == null) false else { java.io.File(dir, file).writeBytes(jpeg); true }
    }
} catch (_: Exception) {
    false
}

@Composable
private fun SheetStat(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(LdRadius.tile))
            .background(LdColors.onGlass.copy(alpha = 0.08f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LuIcon(icon, contentDescription = null, tint = LdColors.onGlassMuted, size = 16.dp)
            Text(label, style = MaterialTheme.typography.labelSmall, color = LdColors.onGlassMuted, maxLines = 1)
        }
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = LdColors.onGlass,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A heart you press and release in any rhythm. The rhythm is sent after a short pause. */
@Composable
fun TouchPad(scope: kotlinx.coroutines.CoroutineScope, pad: androidx.compose.ui.unit.Dp = 88.dp) {
    val context = LocalContext.current
    val steps = remember { mutableListOf<Long>() }
    var sent by remember { mutableStateOf(false) }
    var down by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .size(pad)
                .clip(CircleShape)
                .background(if (down) LdColors.primary else Color(0x33D62448))
                .pointerInput(Unit) {
                    var lastUp = 0L
                    awaitEachGesture {
                        awaitFirstDown()
                        job?.cancel()
                        sent = false
                        val t0 = System.currentTimeMillis()
                        val gap = if (steps.isEmpty()) 0L else t0 - lastUp
                        down = true
                        Touch.hold(context, true)
                        waitForUpOrCancellation()
                        val t1 = System.currentTimeMillis()
                        down = false
                        Touch.hold(context, false)
                        lastUp = t1
                        if (steps.size < 38) { steps.add(gap); steps.add(t1 - t0) }
                        job = scope.launch {
                            delay(1_200)
                            val toSend = steps.toList()
                            steps.clear()
                            val ok = AppScopeSend(context, toSend)
                            sent = ok
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            LuIcon(Lu.Heart, contentDescription = null, tint = if (down) Color.White else LdColors.primary, size = pad * 0.45f)
        }
        Text(
            if (sent) stringResource(R.string.touch_sent) else stringResource(R.string.touch_hint),
            style = MaterialTheme.typography.labelSmall,
            color = LdColors.onGlassMuted,
            textAlign = TextAlign.Center,
        )
    }
}

private suspend fun AppScopeSend(context: android.content.Context, steps: List<Long>): Boolean =
    try { Touch.send(context.applicationContext, steps) } catch (_: Exception) { false }
