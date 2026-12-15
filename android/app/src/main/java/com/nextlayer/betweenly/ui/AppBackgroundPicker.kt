package com.nextlayer.betweenly.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.cancellation.CancellationException

/**
 * Settings control for the photo behind the whole app: pick a photo (system photo picker, nothing
 * is uploaded), see a small preview, set Blur and Dim, or go back to the default background.
 *
 * DATA-FLOW: the picked photo is shrunk and saved as a JPEG in the app's private files folder.
 * It is never sent anywhere.
 */
@Composable
fun AppBackgroundPicker(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cfg by Store.appBgFlow(context).collectAsState()
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var blur by remember { mutableFloatStateOf(cfg.blur.toFloat()) }
    var dim by remember { mutableFloatStateOf(cfg.dim.toFloat()) }
    val hasPhoto = cfg.rev > 0

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        failed = false
        scope.launch {
            val ok = AppBgJpeg.save(context, uri)
            busy = false
            failed = !ok
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.app_bg_title), style = MaterialTheme.typography.titleMedium, color = surfaceInk())
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            // The picture on screen right now, with the same dim. Shows the default when there is no photo.
            val shown = AppBgEngine.shown
            val scrim = AppBgEngine.shownScrim
            Canvas(
                Modifier
                    .width(72.dp)
                    .aspectRatio(0.5f)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
            ) {
                if (shown != null) {
                    drawImage(
                        shown,
                        dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                        filterQuality = FilterQuality.Low,
                    )
                    if (scrim > 0f) drawRect(Color.Black.copy(alpha = scrim))
                } else {
                    drawRect(Color(0xFF2A0F26))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                Text(
                    if (hasPhoto) stringResource(R.string.app_bg_help) else stringResource(R.string.app_bg_default_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = surfaceInk(muted = true),
                )
                LdButton(
                    text = stringResource(if (hasPhoto) R.string.app_bg_change else R.string.app_bg_choose),
                    onClick = {
                        try {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        } catch (_: Exception) {
                            failed = true
                        }
                    },
                    style = LdButtonStyle.Secondary,
                    enabled = !busy,
                    loading = busy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (failed) {
            Text(
                stringResource(R.string.app_bg_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (hasPhoto) {
            SliderRow(stringResource(R.string.app_bg_blur), blur, 0f..100f) {
                blur = it
                Store.setAppBgBlurDim(context, blur.toInt(), dim.toInt())
            }
            SliderRow(stringResource(R.string.app_bg_dim), dim, 0f..80f) {
                dim = it
                Store.setAppBgBlurDim(context, blur.toInt(), dim.toInt())
            }
            LdButton(
                text = stringResource(R.string.app_bg_reset),
                onClick = {
                    Store.clearAppBg(context)
                    blur = 0f
                    dim = 25f
                    failed = false
                },
                style = LdButtonStyle.Tertiary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = surfaceInk(), modifier = Modifier.weight(1f))
            Text("${value.toInt()}", style = MaterialTheme.typography.labelLarge, color = surfaceInk(muted = true))
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = LdColors.primary,
                activeTrackColor = LdColors.primary,
                inactiveTrackColor = Color.White.copy(alpha = 0.25f),
            ),
        )
    }
}

/** Reads a picked photo, shrinks it to at most 1920 px on the long side and saves it as the app background. */
internal object AppBgJpeg {
    private const val LONG_EDGE = 1920

    suspend fun save(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val app = context.applicationContext
            val bitmap = decode(app, uri) ?: return@withContext false
            try {
                val out = ByteArrayOutputStream()
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)) return@withContext false
                Store.setAppBgPhoto(app, out.toByteArray())
            } finally {
                bitmap.recycle()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        } catch (_: OutOfMemoryError) {
            false
        }
    }

    private fun decode(context: Context, uri: Uri): Bitmap? {
        // ImageDecoder reads the orientation itself, so portrait photos are not saved sideways.
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val longest = maxOf(w, h)
            if (longest > LONG_EDGE) {
                val k = LONG_EDGE.toFloat() / longest
                decoder.setTargetSize((w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1))
            }
        }
    }
}
