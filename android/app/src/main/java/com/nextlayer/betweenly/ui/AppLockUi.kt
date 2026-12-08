package com.nextlayer.betweenly.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nextlayer.betweenly.AppLock
import com.nextlayer.betweenly.AppLockBio
import com.nextlayer.betweenly.PinReset
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.RingService
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Context.findActivity(): Activity? {
    var c = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** "1:45" or "1:00:00". */
private fun countdown(ms: Long): String {
    val total = ((ms + 999) / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
private fun blockWord(ms: Long): String =
    stringResource(if (ms >= AppLock.LONG_BLOCK_MS) R.string.lock_dur_1h else R.string.lock_dur_2m)

/**
 * PIN dots, number pad and the action button. The caller owns the message under the dots.
 * Typing the eighth digit sends it at once; otherwise the button sends 4 to 7 digits.
 */
@Composable
internal fun PinEntry(
    title: String,
    subtitle: String?,
    status: String?,
    actionLabel: String,
    inputEnabled: Boolean,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
    showFingerprint: Boolean = false,
    onFingerprint: () -> Unit = {},
    below: @Composable () -> Unit = {},
) {
    var pin by remember { mutableStateOf("") }
    fun send() {
        if (pin.length < AppLock.MIN_LEN || !inputEnabled) return
        val entered = pin
        pin = ""
        onSubmit(entered)
    }
    fun digit(d: Int) {
        if (!inputEnabled || pin.length >= AppLock.MAX_LEN) return
        pin += d.toString()
        if (pin.length == AppLock.MAX_LEN) send()
    }
    val ink = LdColors.colors.ink
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(title, style = LdType.Lead, color = ink, textAlign = TextAlign.Center)
        if (subtitle != null) {
            Text(subtitle, style = LdType.Body, color = LdColors.colors.inkMuted, textAlign = TextAlign.Center)
        }
        Row(
            Modifier.heightIn(min = 28.dp).semantics { contentDescription = "${pin.length}" },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val slots = maxOf(AppLock.MIN_LEN, pin.length)
            for (i in 0 until slots) {
                val filled = i < pin.length
                Box(
                    Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(if (filled) ink else ink.copy(alpha = 0.22f)),
                )
            }
        }
        Text(
            status ?: " ",
            style = LdType.Body,
            color = if (status == null) Color.Transparent else LdColors.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.heightIn(min = 44.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            for (row in 0 until 3) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    for (col in 1..3) PinKey(label = (row * 3 + col).toString(), enabled = inputEnabled) { digit(row * 3 + col) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                if (showFingerprint) {
                    PinKey(icon = Lu.Fingerprint, description = stringResource(R.string.lock_bio_use), enabled = inputEnabled, onClick = onFingerprint)
                } else {
                    Spacer(Modifier.size(KEY))
                }
                PinKey(label = "0", enabled = inputEnabled) { digit(0) }
                PinKey(icon = Lu.Delete, description = stringResource(R.string.lock_delete), enabled = inputEnabled && pin.isNotEmpty()) {
                    pin = pin.dropLast(1)
                }
            }
        }
        LdButton(
            actionLabel,
            { send() },
            Modifier.fillMaxWidth().padding(top = 4.dp),
            enabled = inputEnabled && pin.length >= AppLock.MIN_LEN,
        )
        below()
    }
}

private val KEY = 72.dp

@Composable
private fun PinKey(
    label: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    description: String? = null,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(KEY)
            .pressScale(interaction)
            .clip(CircleShape)
            .background(LdColors.colors.ink.copy(alpha = if (enabled) 0.10f else 0.04f))
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { if (description != null) contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        val tint = LdColors.colors.ink.copy(alpha = if (enabled) 1f else 0.35f)
        if (label != null) {
            Text(label, style = LdType.Lead, color = tint)
        } else if (icon != null) {
            LuIcon(icon, contentDescription = null, tint = tint, size = 26.dp)
        }
    }
}

/**
 * Sits on top of the whole app while the lock is on and the app is locked: it covers everything and swallows
 * every touch. Back leaves the app. Fingerprint is offered first (if turned on); the PIN pad is always there.
 */
@Composable
fun AppLockGate() {
    val context = LocalContext.current
    AppLock.init(context)
    val locked by AppLock.locked.collectAsState()
    if (!locked) return
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var blocked by remember { mutableLongStateOf(AppLock.blockedForMs(context)) }
    var ringing by remember { mutableStateOf(RingService.running) }
    var bioBusy by remember { mutableStateOf(false) }
    val bio = remember { AppLock.bioOn(context) && AppLockBio.available(context) }
    val title = stringResource(R.string.lock_bio_title)
    val negative = stringResource(R.string.lock_bio_pin)

    BackHandler { context.findActivity()?.moveTaskToBack(true) }
    LaunchedEffect(Unit) {
        while (true) {
            blocked = AppLock.blockedForMs(context)
            ringing = RingService.running
            delay(500)
        }
    }
    fun askFingerprint() {
        val host = context.findActivity() ?: return
        if (!bio || bioBusy || AppLock.blockedForMs(host) > 0) return
        bioBusy = true
        AppLockBio.prompt(
            host,
            title,
            negative,
            onMatch = {
                bioBusy = false
                AppLock.unlockWithBiometric(host)
            },
            onGiveUp = { bioBusy = false },
        )
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) askFingerprint() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val wrongText = stringResource(R.string.lock_wrong)
    Box(
        Modifier
            .fillMaxSize()
            .background(LdColors.defaultPage)
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(LdColors.primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) { LuIcon(Lu.Lock, contentDescription = null, tint = LdColors.primary, size = 30.dp) }
            Spacer(Modifier.size(16.dp))
            val blockedText = if (blocked > 0) stringResource(R.string.lock_blocked, countdown(blocked)) else null
            PinEntry(
                title = stringResource(R.string.lock_title),
                subtitle = stringResource(R.string.lock_enter),
                status = blockedText ?: status,
                actionLabel = stringResource(R.string.lock_unlock),
                inputEnabled = blocked <= 0,
                showFingerprint = bio && blocked <= 0,
                onFingerprint = { askFingerprint() },
                onSubmit = { entered ->
                    scope.launch {
                        val result = withContext(Dispatchers.Default) { AppLock.attempt(context, entered) }
                        when (result) {
                            is AppLock.Attempt.Ok -> status = null
                            is AppLock.Attempt.Wrong -> {
                                status = if (result.warn) {
                                    stringResource(context, R.string.lock_warn, result.left, blockWordText(context, result.nextBlockMs))
                                } else {
                                    wrongText
                                }
                            }
                            is AppLock.Attempt.Blocked -> {
                                blocked = result.ms
                                status = null
                            }
                        }
                    }
                },
            ) {
                if (ringing) {
                    LdButton(
                        stringResource(R.string.lock_stop_alarm),
                        { RingService.stop(context) },
                        Modifier.fillMaxWidth(),
                        style = LdButtonStyle.Secondary,
                    )
                }
                ForgotPin()
            }
        }
    }
}

private fun stringResource(context: Context, id: Int, vararg args: Any): String = context.getString(id, *args)

private fun blockWordText(context: Context, ms: Long): String =
    context.getString(if (ms >= AppLock.LONG_BLOCK_MS) R.string.lock_dur_1h else R.string.lock_dur_2m)

private enum class PinFlow { Set, Disable, Change }
private enum class PinStep { Verify, New, Confirm }

/** Settings > App lock. Turn on (choose a PIN), change it, turn off (needs the PIN), fingerprint, and the lock delay. */
@Composable
fun AppLockSettings(snackbar: androidx.compose.material3.SnackbarHostState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AppLock.init(context)
    val on by AppLock.enabled.collectAsState()
    var flow by remember { mutableStateOf<PinFlow?>(null) }
    var bioOn by remember(on) { mutableStateOf(AppLock.bioOn(context)) }
    var timeout by remember(on) { mutableIntStateOf(AppLock.timeoutSec(context)) }
    val bioAvailable = remember(on) { AppLockBio.available(context) }
    val scope = rememberCoroutineScope()
    val savedMsg = stringResource(R.string.lock_saved)
    val offMsg = stringResource(R.string.lock_turned_off)
    val title = stringResource(R.string.lock_bio_title)
    val negative = stringResource(R.string.lock_bio_cancel)
    val delays = listOf(0, 60, 300)

    SettingsSection(stringResource(R.string.lock_section), modifier) {
        SettingsSwitchRow(
            title = stringResource(R.string.lock_title_setting),
            checked = on,
            onCheckedChange = { want -> flow = if (want) PinFlow.Set else PinFlow.Disable },
            icon = Lu.Lock,
            help = stringResource(R.string.lock_help),
        )
        if (on) {
            SettingsDivider()
            SettingsRow(
                title = stringResource(R.string.lock_change),
                icon = Lu.Lock,
                onClick = { flow = PinFlow.Change },
                trailing = { SettingsChevron() },
            )
            if (bioAvailable) {
                SettingsDivider()
                SettingsSwitchRow(
                    title = stringResource(R.string.lock_bio_setting),
                    checked = bioOn,
                    onCheckedChange = { want ->
                        if (!want) {
                            AppLock.setBio(context, false)
                            bioOn = false
                        } else {
                            val host = context.findActivity()
                            if (host != null) {
                                AppLockBio.prompt(
                                    host, title, negative,
                                    onMatch = {
                                        AppLock.setBio(context, true)
                                        bioOn = true
                                    },
                                    onGiveUp = {},
                                )
                            }
                        }
                    },
                    icon = Lu.Fingerprint,
                    help = stringResource(R.string.lock_bio_help),
                )
            }
            SettingsDivider()
            SettingsRow(
                title = stringResource(R.string.lock_delay),
                icon = Lu.Clock,
                help = stringResource(R.string.lock_delay_help),
            )
            SettingsSegmented(
                options = listOf(
                    stringResource(R.string.lock_delay_now),
                    stringResource(R.string.lock_delay_1m),
                    stringResource(R.string.lock_delay_5m),
                ),
                selectedIndex = delays.indexOf(timeout).let { if (it < 0) 1 else it },
                onSelect = {
                    timeout = delays[it]
                    AppLock.setTimeoutSec(context, delays[it])
                },
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
    }

    val active = flow
    if (active != null) {
        PinFlowDialog(
            flow = active,
            onCancel = { flow = null },
            onDone = { message ->
                flow = null
                if (message != null) scope.launch { snackbar.showSnackbar(message) }
            },
            savedMessage = savedMsg,
            offMessage = offMsg,
        )
    }
}

@Composable
private fun PinFlowDialog(
    flow: PinFlow,
    onCancel: () -> Unit,
    onDone: (String?) -> Unit,
    savedMessage: String,
    offMessage: String,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(if (flow == PinFlow.Set) PinStep.New else PinStep.Verify) }
    var first by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var blocked by remember { mutableLongStateOf(AppLock.blockedForMs(context)) }
    LaunchedEffect(step) {
        while (true) {
            blocked = AppLock.blockedForMs(context)
            delay(500)
        }
    }
    val mismatch = stringResource(R.string.lock_mismatch)
    val wrongText = stringResource(R.string.lock_wrong)
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().background(LdColors.defaultPage)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 32.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                val verifying = step == PinStep.Verify
                val shownBlocked = if (verifying && blocked > 0) stringResource(R.string.lock_blocked, countdown(blocked)) else null
                PinEntry(
                    title = when (step) {
                        PinStep.Verify -> stringResource(R.string.lock_enter_current)
                        PinStep.New -> stringResource(R.string.lock_choose)
                        PinStep.Confirm -> stringResource(R.string.lock_again)
                    },
                    subtitle = if (step == PinStep.New) stringResource(R.string.lock_choose_hint) else null,
                    status = shownBlocked ?: status,
                    actionLabel = if (step == PinStep.Confirm) stringResource(R.string.lock_save) else stringResource(R.string.lock_next),
                    inputEnabled = !(verifying && blocked > 0),
                    onSubmit = { entered ->
                        when (step) {
                            PinStep.Verify -> scope.launch {
                                val result = withContext(Dispatchers.Default) { AppLock.attempt(context, entered) }
                                when (result) {
                                    is AppLock.Attempt.Ok -> {
                                        status = null
                                        if (flow == PinFlow.Disable) {
                                            AppLock.disable(context)
                                            onDone(offMessage)
                                        } else {
                                            step = PinStep.New
                                        }
                                    }
                                    is AppLock.Attempt.Wrong -> status = if (result.warn) {
                                        context.getString(R.string.lock_warn, result.left, blockWordText(context, result.nextBlockMs))
                                    } else {
                                        wrongText
                                    }
                                    is AppLock.Attempt.Blocked -> {
                                        blocked = result.ms
                                        status = null
                                    }
                                }
                            }
                            PinStep.New -> {
                                first = entered
                                status = null
                                step = PinStep.Confirm
                            }
                            PinStep.Confirm -> {
                                if (entered == first && AppLock.setPin(context, entered)) {
                                    onDone(savedMessage)
                                } else {
                                    status = mismatch
                                    first = ""
                                    step = PinStep.New
                                }
                            }
                        }
                    },
                ) {
                    LdButton(
                        stringResource(R.string.lock_cancel),
                        onCancel,
                        Modifier.fillMaxWidth(),
                        style = LdButtonStyle.Tertiary,
                    )
                }
            }
        }
    }
}


/** "Forgot PIN?" on the lock screen: ask the partner to approve a reset, and show where the request stands. */
@Composable
private fun ForgotPin() {
    val context = LocalContext.current
    PinReset.init(context)
    if (!Store.isPaired(context)) return
    val state by PinReset.state.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val name = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }
    when (val st = state) {
        is PinReset.State.Waiting -> {
            Text(
                stringResource(R.string.lock_reset_waiting, name),
                style = LdType.Body,
                color = LdColors.colors.ink,
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(R.string.lock_reset_waiting_hint, name),
                style = LdType.Caption,
                color = LdColors.colors.inkMuted,
                textAlign = TextAlign.Center,
            )
            LdButton(
                stringResource(R.string.lock_reset_cancel),
                { PinReset.cancel(context) },
                Modifier.fillMaxWidth(),
                style = LdButtonStyle.Tertiary,
            )
            // Stops waiting on its own after an hour.
            LaunchedEffect(st.since) {
                val left = PinReset.VALID_MS - (System.currentTimeMillis() - st.since)
                delay(left.coerceAtLeast(0L))
                PinReset.cancel(context)
            }
        }
        else -> {
            if (st is PinReset.State.Declined) {
                Text(
                    stringResource(R.string.lock_reset_declined, name),
                    style = LdType.Body,
                    color = LdColors.primary,
                    textAlign = TextAlign.Center,
                )
            }
            if (failed) {
                Text(stringResource(R.string.lock_reset_failed), style = LdType.Body, color = LdColors.primary, textAlign = TextAlign.Center)
            }
            LdButton(
                stringResource(R.string.lock_forgot),
                { PinReset.dismissDeclined(); failed = false; confirm = true },
                Modifier.fillMaxWidth(),
                style = LdButtonStyle.Tertiary,
            )
        }
    }
    if (confirm) {
        Dialog(onDismissRequest = { confirm = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .ldGlass(androidx.compose.foundation.shape.RoundedCornerShape(LdRadius.card), solid = true)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.lock_reset_title, name), style = LdType.Title, color = LdColors.onGlass)
                Text(stringResource(R.string.lock_reset_body, name), style = LdType.Body, color = LdColors.onGlassMuted)
                LdButton(stringResource(R.string.lock_reset_send), {
                    confirm = false
                    scope.launch { failed = !PinReset.request(context) }
                }, Modifier.fillMaxWidth())
                LdButton(stringResource(R.string.lock_cancel), { confirm = false }, Modifier.fillMaxWidth(), style = LdButtonStyle.Tertiary)
            }
        }
    }
}

/**
 * Shown on the partner's phone when they ask for a reset. Approving needs a typed sentence with the name in it,
 * so it cannot be tapped by accident; declining is one tap.
 */
@Composable
fun PinResetRequestPrompt() {
    val context = LocalContext.current
    PinReset.init(context)
    val incoming by PinReset.incoming.collectAsState()
    val inc = incoming ?: return
    var later by remember(inc.rid) { mutableStateOf(false) }
    if (later) return
    val scope = rememberCoroutineScope()
    val name = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }
    val phrase = stringResource(R.string.lock_reset_phrase, name)
    var typed by remember(inc.rid) { mutableStateOf("") }
    fun norm(x: String) = x.trim().lowercase().replace('\u2019', '\'').replace(Regex("\\s+"), " ")
    val matches = norm(typed) == norm(phrase)
    Dialog(
        onDismissRequest = { later = true },
        properties = DialogProperties(dismissOnClickOutside = false),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .ldGlass(androidx.compose.foundation.shape.RoundedCornerShape(LdRadius.card), solid = true)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.lock_ask_title, name), style = LdType.Title, color = LdColors.onGlass)
            Text(stringResource(R.string.lock_ask_body, name), style = LdType.Body, color = LdColors.onGlassMuted)
            Text(stringResource(R.string.lock_ask_type, phrase), style = LdType.Body, color = LdColors.onGlass)
            androidx.compose.material3.OutlinedTextField(
                value = typed,
                onValueChange = { typed = it.take(80) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            LdButton(
                stringResource(R.string.lock_ask_approve),
                { scope.launch { PinReset.answer(context, true) } },
                Modifier.fillMaxWidth(),
                enabled = matches,
            )
            LdButton(
                stringResource(R.string.lock_ask_decline),
                { scope.launch { PinReset.answer(context, false) } },
                Modifier.fillMaxWidth(),
                style = LdButtonStyle.Secondary,
            )
            LdButton(stringResource(R.string.lock_ask_later), { later = true }, Modifier.fillMaxWidth(), style = LdButtonStyle.Tertiary)
        }
    }
}
