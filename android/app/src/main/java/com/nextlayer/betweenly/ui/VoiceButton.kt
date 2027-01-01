package com.nextlayer.betweenly.ui

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.ArcadeLink
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Voice
import com.nextlayer.betweenly.ui.icons.Lu
import kotlinx.coroutines.delay

/**
 * My microphone, off until tapped. While my partner's is on, a second button next to it shows that, with a green dot
 * while they speak, and turns their sound off and on again for me.
 */
@Composable
internal fun VoiceButton(her: String, link: ArcadeLink.State) {
    val context = LocalContext.current
    val on by Voice.on.collectAsState()
    val theirs by Voice.theirs.collectAsState()
    val muted by Voice.muted.collectAsState()
    fun turnOn() {
        if (Voice.start(context)) Toast.makeText(context, context.getString(R.string.voice_on, her), Toast.LENGTH_SHORT).show()
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) turnOn() else Toast.makeText(context, R.string.chat_mic_denied, Toast.LENGTH_LONG).show()
    }
    if (theirs > 0) LaunchedEffect(Unit) {
        while (true) {
            delay(150)
            Voice.tick()
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (theirs > 0) Box {
            GameIconButton(if (muted) Lu.VolumeX else Lu.Volume2, stringResource(if (muted) R.string.voice_hear else R.string.voice_mute, her), { Voice.mute(!muted) })
            if (theirs == 2 && !muted) Box(Modifier.align(Alignment.TopEnd).size(12.dp).background(Color(0xFF7BE0A0), CircleShape))
        }
        if (on || link == ArcadeLink.State.Playing) {
            GameIconButton(
                if (on) Lu.Mic else Lu.MicOff, stringResource(if (on) R.string.voice_stop else R.string.voice_start),
                { if (on) Voice.stop() else if (Voice.allowed(context)) turnOn() else ask.launch(Manifest.permission.RECORD_AUDIO) },
                candy = if (on) CandyCrimson else CandyWine,
            )
        }
    }
}

/** Sound in the Hangout and the arcade games, on or off for me. */
@Composable
internal fun SoundButton() {
    val context = LocalContext.current
    val on by com.nextlayer.betweenly.Sounds.on.collectAsState()
    Box(contentAlignment = Alignment.Center) {
        GameIconButton(Lu.Music, stringResource(if (on) R.string.sound_off else R.string.sound_on), { com.nextlayer.betweenly.Sounds.set(context, !on) }, candy = if (on) CandyRose else CandyWine)
        if (!on) androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
            drawLine(Color.White, androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, 0f), 2.5.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}

/** The sounds of one screen: loaded in the background, silent while the app is not in front, gone with the screen. */
@Composable
internal fun rememberSounds(make: (android.content.Context) -> com.nextlayer.betweenly.Sounds): Array<com.nextlayer.betweenly.Sounds?> {
    val context = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val box = remember { arrayOfNulls<com.nextlayer.betweenly.Sounds>(1) }
    LaunchedEffect(Unit) {
        var made: com.nextlayer.betweenly.Sounds? = null
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.nextlayer.betweenly.Sounds.load(context)
                made = make(context)
            }
            if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) made?.pause()
            box[0] = made
            while (true) {
                delay(100)
                made?.tick()
            }
        } finally {
            box[0] = null
            made?.close()
        }
    }
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) box[0]?.resume() else if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) box[0]?.pause()
        }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch) }
    }
    return box
}
