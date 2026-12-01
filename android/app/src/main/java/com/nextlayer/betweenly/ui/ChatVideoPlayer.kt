package com.nextlayer.betweenly.ui

import android.media.MediaPlayer
import android.net.Uri
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nextlayer.betweenly.ChatMessage
import com.nextlayer.betweenly.ChatStore
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * A small in-app video player for chat videos, so they do not leave the app for the gallery.
 * It uses the system's own VideoView, so it adds nothing to the APK.
 *
 * DATA-FLOW: none. The decrypted video is written to the app's private cache for playback and deleted
 * again when the player closes.
 */
@Composable
internal fun ChatVideoPlayer(
    message: ChatMessage,
    onClose: () -> Unit,
    onOpenOther: () -> Unit,
) {
    val context = LocalContext.current
    var file by remember(message.id) { mutableStateOf<File?>(null) }
    var failed by remember(message.id) { mutableStateOf(false) }
    var view by remember { mutableStateOf<VideoView?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var ready by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var speedIdx by remember { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(0) }
    var position by remember { mutableIntStateOf(0) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubTo by remember { mutableFloatStateOf(0f) }
    var controls by remember { mutableStateOf(true) }
    var touched by remember { mutableIntStateOf(0) }

    LaunchedEffect(message.id) {
        val name = message.json.optString("name").ifBlank { "video.mp4" }
        val out = withContext(Dispatchers.IO) {
            try {
                ChatStore.exportOpenFile(context, message.id, name)
            } catch (_: Exception) {
                null
            }
        }
        if (out == null) failed = true else file = out
    }

    // Playback follows the screen: pause when the app goes to the background.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, view) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                try {
                    if (view?.isPlaying == true) {
                        view?.pause()
                        playing = false
                    }
                } catch (_: Exception) {
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(message.id) {
        onDispose {
            try {
                view?.stopPlayback()
            } catch (_: Exception) {
            }
            file?.let { runCatching { it.delete() } }
        }
    }

    // Progress.
    LaunchedEffect(ready, playing) {
        while (ready && playing) {
            val v = view
            if (v != null && !scrubbing) position = try { v.currentPosition } catch (_: Exception) { position }
            delay(200)
        }
    }
    // Controls fade away while playing.
    LaunchedEffect(controls, playing, touched, scrubbing) {
        if (controls && playing && !scrubbing) {
            delay(3000)
            controls = false
        }
    }

    fun toggle() {
        val v = view ?: return
        if (!ready) return
        try {
            if (ended) {
                v.seekTo(0)
                v.start()
                ended = false
                playing = true
            } else if (v.isPlaying) {
                v.pause()
                playing = false
            } else {
                v.start()
                playing = true
            }
        } catch (_: Exception) {
        }
        touched++
    }

    fun applySpeed() {
        val mp = player ?: return
        try {
            val keepPlaying = view?.isPlaying == true
            mp.playbackParams = mp.playbackParams.setSpeed(SPEEDS[speedIdx])
            if (!keepPlaying) view?.pause()
        } catch (_: Exception) {
        }
    }

    fun applyMute() {
        try {
            val v = if (muted) 0f else 1f
            player?.setVolume(v, v)
        } catch (_: Exception) {
        }
    }

    BackHandler(onBack = onClose)
    val none = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(interactionSource = none, indication = null) { controls = !controls; touched++ },
    ) {
        val f = file
        if (f != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val frame = FrameLayout(ctx)
                    val vv = VideoView(ctx)
                    frame.addView(
                        vv,
                        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER),
                    )
                    vv.setOnPreparedListener { mp ->
                        player = mp
                        duration = vv.duration.coerceAtLeast(0)
                        ready = true
                        mp.isLooping = false
                        vv.start()
                        playing = true
                    }
                    vv.setOnCompletionListener {
                        playing = false
                        ended = true
                        controls = true
                        position = duration
                    }
                    vv.setOnErrorListener { _, _, _ ->
                        failed = true
                        true
                    }
                    vv.setVideoURI(Uri.fromFile(f))
                    view = vv
                    frame
                },
            )
        }
        if (f == null && !failed || (f != null && !ready && !failed)) {
            CircularProgressIndicator(color = ChatTheme.viewerContent, modifier = Modifier.align(Alignment.Center))
        }
        if (failed) {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.video_failed), color = ChatTheme.viewerContent, style = LdType.Body)
                PlayerPill(stringResource(R.string.video_open_other), onOpenOther)
            }
        }
        if (controls || !playing) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerIcon(Lu.X, stringResource(R.string.chat_close), onClose)
                Box(Modifier.weight(1f))
                PlayerIcon(Lu.ExternalLink, stringResource(R.string.video_open_other), onOpenOther)
            }
            if (ready) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(interactionSource = none, indication = null) { toggle() },
                    contentAlignment = Alignment.Center,
                ) {
                    LuIcon(
                        if (playing) Lu.Pause else Lu.Play,
                        contentDescription = stringResource(if (playing) R.string.video_pause else R.string.video_play),
                        tint = Color.White,
                        size = 38.dp,
                    )
                }
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.4f))
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val shown = if (scrubbing) (scrubTo * duration).roundToInt() else position
                        Text(clock(shown), color = Color.White, style = LdType.Caption)
                        Slider(
                            value = if (duration > 0) (if (scrubbing) scrubTo else position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                            onValueChange = {
                                scrubbing = true
                                scrubTo = it
                            },
                            onValueChangeFinished = {
                                val target = (scrubTo * duration).roundToInt()
                                try {
                                    view?.seekTo(target)
                                } catch (_: Exception) {
                                }
                                position = target
                                if (ended && target < duration) ended = false
                                scrubbing = false
                                touched++
                            },
                            colors = sliderColors(),
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        )
                        Text(clock(duration), color = Color.White, style = LdType.Caption)
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlayerPill(speedLabel(SPEEDS[speedIdx])) {
                            speedIdx = (speedIdx + 1) % SPEEDS.size
                            applySpeed()
                            touched++
                        }
                        PlayerIcon(
                            if (muted) Lu.VolumeX else Lu.Volume2,
                            stringResource(if (muted) R.string.video_unmute else R.string.video_mute),
                        ) {
                            muted = !muted
                            applyMute()
                            touched++
                        }
                    }
                }
            }
        }
    }
}

private val SPEEDS = floatArrayOf(1f, 1.5f, 2f, 0.5f)

private fun speedLabel(s: Float): String = if (s == s.toInt().toFloat()) "${s.toInt()}x" else "${s}x"

private fun clock(ms: Int): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

@Composable
private fun PlayerIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        LuIcon(icon, contentDescription = description, tint = Color.White)
    }
}

@Composable
private fun PlayerPill(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = Color.White,
        style = LdType.Body,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.18f))
            .clickable(onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
