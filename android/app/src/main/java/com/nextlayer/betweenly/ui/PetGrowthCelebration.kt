package com.nextlayer.betweenly.ui

import android.content.Context
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.nextlayer.betweenly.PetStore
import com.nextlayer.betweenly.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Your pets grew up!": shown once when the streak reaches a new stage (7, 30 and 100 days), the next
 * time the app is open. It is also shown once for a streak that was already past a stage when the
 * stages arrived. If the streak is lost and the pets start over, growing up again is celebrated again.
 *
 * BATTERY and DATA: nothing runs in the background and nothing is sent. The check happens when the pet
 * state changes while the app is open, and the animation runs only while the card is on screen.
 */
internal object PetGrowth {
    private const val PREFS = "pet_growth"
    private const val KEY = "celebrated"

    /** Returns the stage to celebrate, or null. Also lowers the saved stage when the pets shrank back. */
    fun pending(context: Context, streak: Int): PetStage? {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = PetStage.of(streak).ordinal
        val saved = p.getInt(KEY, 0)
        if (now < saved) {
            p.edit().putInt(KEY, now).apply()
            return null
        }
        return if (now > saved) PetStage.entries[now] else null
    }

    fun markSeen(context: Context, stage: PetStage) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, stage.ordinal).apply()
    }
}

@Composable
fun PetGrowthCelebration() {
    val context = LocalContext.current
    val rev by PetStore.changes.collectAsState()
    var stage by remember { mutableStateOf<PetStage?>(null) }
    var streak by remember { mutableStateOf(0) }
    LaunchedEffect(rev) {
        if (stage != null) return@LaunchedEffect
        val st = withContext(Dispatchers.IO) { PetStore.state(context) }
        val s = withContext(Dispatchers.IO) { PetGrowth.pending(context, st.streak) }
        if (s != null) {
            streak = st.streak
            stage = s
        }
    }
    val shown = stage ?: return
    val close = {
        PetGrowth.markSeen(context, shown)
        stage = null
    }
    val skin = remember { PetStore.look(context).skin }
    val partnerSkin = remember { PetStore.partnerLook(context).skin }
    val pop = remember { Animatable(0.6f) }
    val burst = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
    }
    LaunchedEffect(Unit) {
        if (Motion.enabled) burst.animateTo(1f, tween(2600, easing = LinearEasing)) else burst.snapTo(1f)
    }
    val quiet = remember { MutableInteractionSource() }
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.apply {
                setDimAmount(0f)
                setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(interactionSource = quiet, indication = null) { close() },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 22.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = pop.value
                        scaleY = pop.value
                        alpha = ((pop.value - 0.6f) / 0.4f).coerceIn(0f, 1f)
                    }
                    .darkGlass(RoundedCornerShape(LdRadius.card))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.BottomCenter) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Bottom) {
                        Image(
                            painterResource(petRes(skin, false, shown)),
                            contentDescription = null,
                            modifier = Modifier.fillMaxHeight(shown.heightScale.coerceAtMost(1f)),
                        )
                        Image(
                            painterResource(petRes(partnerSkin, false, shown)),
                            contentDescription = null,
                            modifier = Modifier.fillMaxHeight(shown.heightScale.coerceAtMost(1f)),
                        )
                    }
                    // A few hearts and sparkles rise once, then stop.
                    val t = burst.value
                    if (t < 1f) {
                        val bits = listOf("💖" to -90, "✨" to -40, "🎉" to 0, "💞" to 40, "✨" to 90, "💕" to -65, "🎊" to 65)
                        bits.forEachIndexed { i, (e, dx) ->
                            val lag = i * 0.06f
                            val p = ((t - lag) / (1f - lag)).coerceIn(0f, 1f)
                            Text(
                                e,
                                fontSize = 22.sp,
                                modifier = Modifier
                                    .offset(x = (dx * (0.4f + p)).dp, y = (-150f * p).dp)
                                    .graphicsLayer { alpha = 1f - p },
                            )
                        }
                    }
                }
                Text(
                    stringResource(R.string.pet_grew_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = LdColors.onGlass,
                    textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(
                        when (shown) {
                            PetStage.TEEN -> R.string.pet_grew_teen
                            PetStage.ADULT -> R.string.pet_grew_adult
                            PetStage.OLD -> R.string.pet_grew_old
                            else -> R.string.pet_grew_baby
                        },
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = LdColors.onGlass,
                    textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(R.string.pet_grew_body, streak),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LdColors.onGlassMuted,
                    textAlign = TextAlign.Center,
                )
                LdButton(
                    text = stringResource(R.string.pet_grew_close),
                    onClick = close,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
