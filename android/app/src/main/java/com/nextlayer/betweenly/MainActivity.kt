package com.nextlayer.betweenly

import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.nextlayer.betweenly.ui.UpdateAvailableDialog
import kotlin.coroutines.cancellation.CancellationException
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nextlayer.betweenly.ui.ActivityScreen
import com.nextlayer.betweenly.ui.CameraScreen
import com.nextlayer.betweenly.ui.ChatController
import com.nextlayer.betweenly.ui.ChatScreen
import com.nextlayer.betweenly.ui.DrawingStudioScreen
import com.nextlayer.betweenly.ui.HomeScreen
import com.nextlayer.betweenly.ui.LdBottomBar
import com.nextlayer.betweenly.ui.LdTab
import com.nextlayer.betweenly.ui.BetweenlyTheme
import com.nextlayer.betweenly.ui.Motion
import com.nextlayer.betweenly.ui.OnboardingScreen
import com.nextlayer.betweenly.ui.PairScreen
import com.nextlayer.betweenly.ui.PrivacyScreen
import com.nextlayer.betweenly.ui.ProfileScreen
import com.nextlayer.betweenly.ui.TrackScreen
import com.nextlayer.betweenly.ui.UiFlags
import com.nextlayer.betweenly.ui.WidgetRefresh
import com.nextlayer.betweenly.ui.icons.Lu
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The only activity. Onboarding and pairing fill the window. After pairing,
 * a bottom dock switches Activity, Chat, Location, and Profile. The map,
 * camera, and drawing studio sit above that dock. Duet is a separate app.
 *
 * Widget and notification extras: `open=track`, `open=chat`, `open=activity`,
 * `open=draw` (drawing studio). The V1 widget still sends `open=settings`; that opens Profile.
 *
 * Pulls the inbox on resume and every 5 seconds while this window is open
 * (every 2 seconds while [AppState.fastPoll] is set). Chat, drawings, and
 * live location use the same pull.
 */
class MainActivity : ComponentActivity() {
    val routeEvent = mutableIntStateOf(0)
    var route: String? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLock.init(this)
        lifecycleScope.launch {
            // Hide the app's picture in the recent-apps list while the lock is on.
            AppLock.enabled.collect { on ->
                if (Build.VERSION.SDK_INT >= 33) {
                    setRecentsScreenshotEnabled(!on)
                } else if (on) {
                    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }
        overLock(intent?.getBooleanExtra(EXTRA_RING, false) == true)
        PetReminder.schedule(this)
        LoveRecap.schedule(this)
        applySystemBars()
        if (Store.isPaired(this)) UiFlags.setOnboardingDone(this)
        ChatStore.loadUnread(this)
        WidgetRefresh.ensure(this)
        val open = if (savedInstanceState == null) intent?.getStringExtra(EXTRA_OPEN) else null
        if (open == "draw") intent?.getIntExtra("board", -1)?.takeIf { it >= 0 }?.let { DrawStore.requestBoard(it) }
        if (savedInstanceState == null) {
            route = open
        }
        setContent {
            BetweenlyTheme {
                Surface(Modifier.fillMaxSize(), color = Color.Transparent) {
                    Root(open)
                }
            }
        }
    }

    /** Opens a screen by route key ("xo", "c4", "draw"...) from inside the app, e.g. a game invite card. */
    fun openRoute(key: String) {
        route = key
        routeEvent.intValue = routeEvent.intValue + 1
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        overLock(intent.getBooleanExtra(EXTRA_RING, false))
        route = intent.getStringExtra(EXTRA_OPEN)
        if (route == "draw") intent.getIntExtra("board", -1).takeIf { it >= 0 }?.let { DrawStore.requestBoard(it) }
        routeEvent.intValue = routeEvent.intValue + 1
    }

    private var overLockOn = false
    private var overLockWatch: kotlinx.coroutines.Job? = null

    /**
     * Shows the app over the lock screen and wakes the screen, but only while the "ring" alarm is
     * going off on this phone, so you can stop it. Any other time the lock screen stays in front:
     * the chat is private. Once the alarm ends, the app is put behind the lock screen again.
     */
    private fun overLock(on: Boolean) {
        val allow = on && RingService.running
        if (allow == overLockOn && !allow) return
        overLockOn = allow
        setShowWhenLocked(allow)
        setTurnScreenOn(allow)
        overLockWatch?.cancel()
        overLockWatch = null
        if (allow) {
            overLockWatch = lifecycleScope.launch {
                while (RingService.running) kotlinx.coroutines.delay(1000)
                overLock(false)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        AppLock.onReturn(this)
    }

    override fun onStop() {
        AppLock.onLeave(this)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (!RingService.running) overLock(false)
        AppState.foreground = true
        ProblemReport.startWatch(applicationContext)
        Touch.replayPending(this)
        if (Store.isPaired(this)) LoveRecap.checkDue(this)
    }

    override fun onPause() {
        AppState.foreground = false
        ProblemReport.stopWatch()
        super.onPause()
    }

    private fun applySystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        window.setBackgroundDrawable(ColorDrawable(getColor(R.color.window_background)))
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !night
        controller.isAppearanceLightNavigationBars = !night
    }

    companion object {
        const val EXTRA_OPEN = "open"
        const val EXTRA_RING = "ring_screen"
    }
}

private enum class Screen {
    Onboarding,
    Pair,
    Main,
    Privacy,
    Track,
    Camera,
    Drawing,
    SavedDrawings,
    Pet,
    Frame,
    Countdown,
    Todo,
    Mood,
    Games,
    Game,
    DotsBoxes,
    ConnectFour,
    Hangman,
    WordDuel,
    DrawGuess,
    Kart,
    Hop,
    Snow,
    Tanks,
    Tower,
    Sumo,
    Puck,
    Treat,
    Hangout,
    Letters,
    Touch,
    Settings,
}

/** The arcade games by their short id. */
private val ARCADE = mapOf("kart" to Screen.Kart, "hop" to Screen.Hop, "snow" to Screen.Snow, "tanks" to Screen.Tanks, "tower" to Screen.Tower, "sumo" to Screen.Sumo, "puck" to Screen.Puck, "treat" to Screen.Treat)

private enum class Tab { Activity, Chat, Reels, Moments, Location, Profile }

@Composable
private fun Root(startOpen: String?) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = context as MainActivity
    val initial = remember { startRoute(context, startOpen) }
    var screenName by rememberSaveable { mutableStateOf(initial.screen.name) }
    var tabName by rememberSaveable { mutableStateOf(initial.tab.name) }
    var privacyFrom by rememberSaveable { mutableStateOf(Screen.Onboarding.name) }
    // True when the open game came from the Games page, so Back goes there and not to Activity.
    var fromGames by rememberSaveable { mutableStateOf(false) }
    // If the app died while a game was open, do not open that game again. Go to the main screen.
    val screen = (if (screenName == App.suspectScreen) Screen.Main.name else screenName).toScreen()
    val tab = tabName.toTab()
    LaunchedEffect(Unit) {
        if (screenName == App.suspectScreen) screenName = Screen.Main.name
        App.suspectScreen = null
    }
    LaunchedEffect(screenName) {
        val risky = screenName in setOf(Screen.Game.name, Screen.DotsBoxes.name, Screen.ConnectFour.name, Screen.Hangman.name, Screen.WordDuel.name, Screen.DrawGuess.name) || screenName.toScreen() in ARCADE.values || screenName == Screen.Hangout.name
        App.guardScreen(context, if (risky) screenName else null)
    }

    var gameNow by remember { mutableStateOf(false) }
    fun openFeature(target: Screen) {
        fromGames = false
        screenName = target.name
        // An accepted invite starts the game together at once, and leads back to where I was.
        if (GameInvite.take()) gameNow = target in ARCADE.values else tabName = Tab.Activity.name
    }

    val event = activity.routeEvent.intValue
    LaunchedEffect(event) {
        if (!Store.isPaired(context)) return@LaunchedEffect
        when (activity.route) {
            "track" -> {
                screenName = Screen.Track.name
                tabName = Tab.Location.name
            }
            "chat" -> {
                screenName = Screen.Main.name
                tabName = Tab.Chat.name
            }
            "reels" -> {
                screenName = Screen.Main.name
                tabName = if (Store.reelsTab(context)) Tab.Reels.name else Tab.Chat.name
            }
            "activity" -> {
                screenName = Screen.Main.name
                tabName = Tab.Activity.name
            }
            "draw" -> screenName = Screen.Drawing.name
            "pet" -> screenName = Screen.Pet.name
            "recap" -> LoveRecap.openFromNotice(activity)
            "xo" -> openFeature(Screen.Game)
            "dab" -> openFeature(Screen.DotsBoxes)
            "c4" -> openFeature(Screen.ConnectFour)
            "hang" -> openFeature(Screen.Hangman)
            "duel" -> openFeature(Screen.WordDuel)
            // Daily Word was removed. An old notice for it opens the Games page.
            "wd" -> openFeature(Screen.Games)
            "dg" -> openFeature(Screen.DrawGuess)
            in ARCADE -> openFeature(ARCADE.getValue(activity.route.orEmpty()))
            "hangout" -> openFeature(Screen.Hangout)
            "letters" -> openFeature(Screen.Letters)
            "countdown" -> openFeature(Screen.Countdown)
            "touch" -> openFeature(Screen.Touch)
            // V1 widget. Profile replaced the settings screen.
            "settings" -> {
                screenName = Screen.Main.name
                tabName = Tab.Profile.name
            }
        }
    }

    val revision by Store.changes.collectAsState()
    LaunchedEffect(revision, screenName) {
        if (Store.isPaired(context)) return@LaunchedEffect
        val current = screenName.toScreen()
        if (current == Screen.Onboarding || current == Screen.Pair || current == Screen.Privacy) return@LaunchedEffect
        screenName = if (UiFlags.onboardingDone(context)) Screen.Pair.name else Screen.Onboarding.name
    }

    InboxPump(
        active = screen != Screen.Onboarding && screen != Screen.Pair && screen != Screen.Privacy,
    )

    val gameScreens = setOf(Screen.Game, Screen.DotsBoxes, Screen.ConnectFour, Screen.Hangman, Screen.WordDuel, Screen.DrawGuess) + ARCADE.values
    val backFromGame = { screenName = if (fromGames) Screen.Games.name else Screen.Main.name }
    // A game opened at an arcade machine in the Hangout leads back there.
    var fromHangout by remember { mutableStateOf(false) }
    LaunchedEffect(screenName) { if (screenName.toScreen() !in ARCADE.values) { fromHangout = false; gameNow = false } }
    val leave = screen != Screen.Main && screen != Screen.Onboarding && screen != Screen.Pair
    BackHandler(enabled = leave) {
        screenName = when {
            screen == Screen.Privacy -> privacyFrom
            fromHangout && screen in ARCADE.values -> Screen.Hangout.name
            fromGames && screen in gameScreens -> Screen.Games.name
            else -> Screen.Main.name
        }
    }

    val offer by UpdatePrompt.info.collectAsState()
    val showUpdate by UpdatePrompt.dialog.collectAsState()
    LaunchedEffect(Unit) {
        val result = try {
            // DATA-FLOW: update metadata from the relay, and from GitHub only when that repo is public. Not encrypted. No pair data.
            Updater.check(context)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            UpdateCheck.Error
        }
        when (result) {
            is UpdateCheck.Available -> {
                val id = result.info.identity()
                val show = Store.updateDismissedId(context) != id ||
                    Store.updateDismissedAt(context) < Store.lastUpdateCheck(context)
                UpdatePrompt.publish(result.info, dialog = show)
            }
            UpdateCheck.UpToDate -> UpdatePrompt.clear()
            UpdateCheck.Error -> Unit
        }
    }

    val slidePx = with(LocalDensity.current) { 24.dp.roundToPx() }
    Box(Modifier.fillMaxSize()) {
    AnimatedContent(
        targetState = screen,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            if (screenForward(initialState, targetState)) Motion.screenEnter(slidePx)
            else Motion.screenExit(slidePx)
        },
        label = "screen",
    ) { current ->
        when (current) {
            Screen.Onboarding -> OnboardingScreen(
                onDone = { screenName = Screen.Pair.name },
                onPrivacy = {
                    privacyFrom = Screen.Onboarding.name
                    screenName = Screen.Privacy.name
                },
            )
            Screen.Pair -> PairScreen(onPaired = { screenName = Screen.Main.name })
            Screen.Privacy -> PrivacyScreen(onBack = { screenName = privacyFrom })
            Screen.Track -> TrackScreen(onBack = { screenName = Screen.Main.name })
            Screen.Camera -> CameraRoute(onClose = { screenName = Screen.Main.name })
            Screen.Drawing -> DrawingStudioScreen(onClose = { screenName = Screen.Main.name })
            Screen.Pet -> com.nextlayer.betweenly.ui.PetScreen(onBack = { screenName = Screen.Main.name })
            Screen.Frame -> com.nextlayer.betweenly.ui.FrameScreen(onBack = { screenName = Screen.Main.name })
            Screen.Countdown -> com.nextlayer.betweenly.ui.CountdownScreen(onBack = { screenName = Screen.Main.name })
            Screen.Todo -> com.nextlayer.betweenly.ui.TodoScreen(onBack = { screenName = Screen.Main.name })
            Screen.Mood -> com.nextlayer.betweenly.ui.MoodScreen(onBack = { screenName = Screen.Main.name })
            Screen.Games -> com.nextlayer.betweenly.ui.GamesScreen(
                onBack = { screenName = Screen.Main.name },
                onOpen = { fromGames = true; screenName = it },
            )
            Screen.Game -> com.nextlayer.betweenly.ui.GameScreen(onBack = backFromGame)
            Screen.DotsBoxes -> com.nextlayer.betweenly.ui.DotsBoxesScreen(onBack = backFromGame)
            Screen.ConnectFour -> com.nextlayer.betweenly.ui.ConnectFourScreen(onBack = backFromGame)
            Screen.Hangman -> com.nextlayer.betweenly.ui.HangmanScreen(onBack = backFromGame)
            Screen.WordDuel -> com.nextlayer.betweenly.ui.WordDuelScreen(onBack = backFromGame)
            Screen.DrawGuess -> com.nextlayer.betweenly.ui.DrawGuessScreen(onBack = backFromGame)
            Screen.Kart, Screen.Hop, Screen.Snow, Screen.Tanks, Screen.Tower, Screen.Sumo, Screen.Puck, Screen.Treat -> androidx.compose.runtime.key(gameNow) {
                com.nextlayer.betweenly.ui.ArcadeScreen(ARCADE.entries.first { it.value == current }.key, now = gameNow, onBack = {
                    if (fromHangout) {
                        Voice.keep()
                        fromHangout = false
                        gameNow = false
                        screenName = Screen.Hangout.name
                    } else backFromGame()
                })
            }
            Screen.Hangout -> com.nextlayer.betweenly.ui.HangoutScreen(
                onBack = { screenName = Screen.Main.name },
                onPlay = { id, together ->
                    fromHangout = true
                    gameNow = together
                    screenName = ARCADE.getValue(id).name
                },
            )
            Screen.Touch -> com.nextlayer.betweenly.ui.TouchScreen(onBack = { screenName = Screen.Main.name })
            Screen.Letters -> com.nextlayer.betweenly.ui.LettersScreen(onBack = { screenName = Screen.Main.name })
            Screen.Settings -> ProfileScreen(
                settings = true,
                onBack = { screenName = Screen.Main.name },
                onPrivacy = {
                    privacyFrom = Screen.Settings.name
                    screenName = Screen.Privacy.name
                },
                onUnpaired = { screenName = Screen.Pair.name },
                onSavedDrawings = {},
            )
            Screen.SavedDrawings -> com.nextlayer.betweenly.ui.SavedDrawingsScreen(
                onBack = { screenName = Screen.Main.name },
            )
            Screen.Main -> MainShell(
                tab = tab,
                onTab = { tabName = it.name },
                onCamera = { screenName = Screen.Camera.name },
                onOpenDrawing = { screenName = Screen.Drawing.name },
                onOpenPet = { screenName = Screen.Pet.name },
                onOpenFrame = { tabName = Tab.Moments.name },
                onOpenFeature = { fromGames = false; screenName = it },
                onSavedDrawings = { screenName = Screen.SavedDrawings.name },
                onOpenSettings = { screenName = Screen.Settings.name },
                onSeeAllPosts = { tabName = Tab.Moments.name },
                onPrivacy = {
                    privacyFrom = Screen.Main.name
                    screenName = Screen.Privacy.name
                },
                onUnpaired = { screenName = Screen.Pair.name },
            )
        }
    }
    val petRev by com.nextlayer.betweenly.PetStore.changes.collectAsState()
    val showPet = remember(petRev) { com.nextlayer.betweenly.PetStore.overlayShown(context) }
    if (screen == Screen.Main && showPet) {
        com.nextlayer.betweenly.ui.PetOverlay(onOpen = { screenName = Screen.Pet.name })
    }
    if (screen !in setOf(Screen.Onboarding, Screen.Pair, Screen.Privacy, Screen.Camera)) com.nextlayer.betweenly.ui.InviteOverlay()
    val recapWeek by LoveRecap.show.collectAsState()
    if (recapWeek < 0 && screen == Screen.Main) com.nextlayer.betweenly.ui.PetGrowthCelebration()
    if (recapWeek >= 0 && screen != Screen.Pair) {
        com.nextlayer.betweenly.ui.LoveRecapCard(
            week = recapWeek,
            onClose = { LoveRecap.dismiss(context) },
        )
    }
    if (screen == Screen.Main || screen == Screen.Letters) com.nextlayer.betweenly.ui.NewYearLetterGate()
    val pending = offer
    if (showUpdate && pending != null) {
        UpdateAvailableDialog(
            info = pending,
            onLater = {
                Store.dismissUpdateDialog(context, pending.identity())
                UpdatePrompt.hideDialog()
            },
        )
    }
    com.nextlayer.betweenly.ui.PinResetRequestPrompt()
    // Last, so it sits on top of everything and covers it while the app is locked.
    com.nextlayer.betweenly.ui.AppLockGate()
    }
}

@Composable
private fun MainShell(
    tab: Tab,
    onTab: (Tab) -> Unit,
    onCamera: () -> Unit,
    onOpenDrawing: () -> Unit,
    onOpenPet: () -> Unit,
    onOpenFrame: () -> Unit,
    onOpenFeature: (String) -> Unit,
    onSavedDrawings: () -> Unit,
    onOpenSettings: () -> Unit,
    onSeeAllPosts: () -> Unit,
    onPrivacy: () -> Unit,
    onUnpaired: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val unread by ChatStore.unreadCount.collectAsState()
    val reelUnread by ChatStore.reelUnreadCount.collectAsState()
    val storeRev by Store.changes.collectAsState()
    val reelsApart = remember(storeRev) { Store.reelsTab(context) }
    LaunchedEffect(Unit) { ChatStore.loadUnread(context) }
    // The Reels tab was switched off while it was open: fall back to the chat, where reels now live.
    LaunchedEffect(reelsApart, tab) { if (!reelsApart && tab == Tab.Reels) onTab(Tab.Chat) }
    val fullChat = tab == Tab.Chat
    // Phone back from Chat, Location or Profile goes to Activity before it can leave the app.
    BackHandler(enabled = tab != Tab.Activity) { onTab(Tab.Activity) }
    val tabSlide = with(LocalDensity.current) { 24.dp.roundToPx() }
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = if (fullChat) {
            WindowInsets.safeDrawing
        } else {
            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        },
        bottomBar = {
            if (!fullChat) LdBottomBar(
                tabs = listOf(
                    LdTab(
                        stringResource(R.string.tab_activity),
                        Lu.Layers,
                        tab == Tab.Activity,
                    ) { onTab(Tab.Activity) },
                    LdTab(
                        stringResource(R.string.tab_chat),
                        Lu.MessageCircle,
                        tab == Tab.Chat,
                        badge = if (tab == Tab.Chat) 0 else unread,
                    ) { onTab(Tab.Chat) },
                ) + (if (reelsApart) listOf(
                    LdTab(
                        stringResource(R.string.tab_reels),
                        Lu.Play,
                        tab == Tab.Reels,
                        badge = if (tab == Tab.Reels) 0 else reelUnread,
                    ) { onTab(Tab.Reels) },
                ) else emptyList()) + listOf(
                    LdTab(
                        stringResource(R.string.tab_moments),
                        Lu.Image,
                        tab == Tab.Moments,
                    ) { onTab(Tab.Moments) },
                    LdTab(
                        stringResource(R.string.tab_location),
                        Lu.MapPin,
                        tab == Tab.Location,
                    ) { onTab(Tab.Location) },
                    LdTab(
                        stringResource(R.string.tab_profile),
                        Lu.User,
                        tab == Tab.Profile,
                    ) { onTab(Tab.Profile) },
                ),
                // Six tabs do not fit with names, so with the Reels tab on only the icons show.
                labels = !reelsApart,
            )
        },
    ) { padding ->
        AnimatedContent(
            targetState = tab,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val dir = if (targetState.ordinal >= initialState.ordinal) tabSlide else -tabSlide
                if (targetState == Tab.Chat) Motion.chatOpen(tabSlide) else Motion.tabTransition(dir)
            },
            label = "tab",
        ) { current ->
            // The Location map runs edge to edge under the bars. Every other tab stays between them.
            Box(if (current == Tab.Location) Modifier.fillMaxSize() else Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
                when (current) {
                    Tab.Activity -> ActivityScreen(
                        onOpenDrawing = onOpenDrawing,
                        onOpenPet = onOpenPet,
                        onOpenFrame = onOpenFrame,
                        onOpenFeature = onOpenFeature,
                    )
                    Tab.Chat -> ChatScreen(
                        onBack = { onTab(Tab.Activity) },
                        onOpenCamera = onCamera,
                    )
                    Tab.Reels -> ChatScreen(
                        onBack = { onTab(Tab.Activity) },
                        onOpenCamera = onCamera,
                        reels = true,
                    )
                    Tab.Moments -> com.nextlayer.betweenly.ui.FrameScreen(onBack = { onTab(Tab.Activity) })
                    Tab.Location -> HomeScreen(insets = padding)
                    Tab.Profile -> ProfileScreen(
                        onPrivacy = onPrivacy,
                        onUnpaired = onUnpaired,
                        onSavedDrawings = onSavedDrawings,
                        onOpenSettings = onOpenSettings,
                        onSeeAllPosts = onSeeAllPosts,
                    )
                }
            }
        }
    }
}

/**
 * Camera sits above the dock. Confirming a shot stages it for the chat
 * preview. The chat screen sends it after a caption, if the person still wants to.
 */
@Composable
private fun CameraRoute(onClose: () -> Unit) {
    CameraScreen(
        onResult = { uri: Uri, isVideo: Boolean ->
            ChatController.stageCapture(uri, isVideo)
            onClose()
        },
        onClose = onClose,
    )
}

/**
 * Pulls the inbox on resume and on a timer while the paired window is open.
 * The timer is 5 seconds, or 2 seconds while [AppState.fastPoll] is true.
 * The loop runs only while this activity is resumed.
 */
@Composable
private fun InboxPump(active: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumeTick by remember { mutableIntStateOf(0) }
    var resumed by remember {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    resumed = true
                    resumeTick++
                }
                Lifecycle.Event.ON_PAUSE -> resumed = false
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            resumed = true
            resumeTick++
        }
        onDispose { lifecycle.removeObserver(observer) }
    }

    val revision by Store.changes.collectAsState()
    val paired = Store.isPaired(context)
    val shouldPoll = resumed && paired && active && revision >= 0

    LaunchedEffect(resumeTick) {
        if (resumeTick == 0 || !Store.isPaired(context)) return@LaunchedEffect
        pullInbox(context)
        // Messages that arrived while this app was being updated or closed may not have been confirmed
        // yet. Send those delivery receipts now, so the sender's tick turns double.
        try {
            val recent = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ChatStore.list(context).takeLast(60) }
            com.nextlayer.betweenly.ui.ChatController.syncDelivery(context, recent)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }
    // Instant delivery: the relay answers this request the moment a message lands, and we pull at once.
    // An older relay answers 404 and the plain timer below keeps working on its own.
    LaunchedEffect(shouldPoll) {
        if (!shouldPoll) return@LaunchedEffect
        while (isActive) {
            if (!Store.isPaired(context)) return@LaunchedEffect
            val inbox = Store.inboxId(context)
            if (inbox.length != 32) return@LaunchedEffect
            when (Relay.boxWait(inbox)) {
                1 -> {
                    pullInbox(context)
                    delay(250) // never spin if a blob cannot be opened right now
                }
                0 -> Unit
                -2 -> return@LaunchedEffect
                else -> delay(4_000)
            }
        }
    }
    LaunchedEffect(shouldPoll) {
        if (!shouldPoll) return@LaunchedEffect
        var elapsed = 0L
        while (isActive) {
            delay(1_000)
            elapsed += 1_000
            if (!Store.isPaired(context)) return@LaunchedEffect
            val period = if (AppState.fastPoll) 2_000L else 5_000L
            if (elapsed >= period) {
                elapsed = 0L
                // The open chat already polls every 1 to 4 seconds. A second poller only queues behind it.
                if (!AppState.chatOpen) pullInbox(context)
            }
        }
    }
}

private suspend fun pullInbox(context: android.content.Context) {
    try {
        // DATA-FLOW: ciphertext blobs from my relay inbox, encrypted. The relay deletes them on read. See Inbox.process.
        Inbox.process(context)
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (_: Exception) {
        // No network. The next resume or tick tries again.
    }
}

private data class Start(val screen: Screen, val tab: Tab)

private fun startRoute(context: android.content.Context, open: String?): Start {
    if (!Store.isPaired(context)) {
        val screen = if (UiFlags.onboardingDone(context)) Screen.Pair else Screen.Onboarding
        return Start(screen, Tab.Location)
    }
    val tab = when (open) {
        "chat" -> Tab.Chat
        "reels" -> if (Store.reelsTab(context)) Tab.Reels else Tab.Chat
        "activity", "draw", "pet", "xo", "dab", "c4", "hang", "duel", "wd", "dg", "kart", "hop", "snow", "tanks", "tower", "sumo", "puck", "treat", "letters", "countdown", "touch" -> Tab.Activity
        "settings" -> Tab.Profile
        else -> Tab.Location
    }
    val screen = when (open) {
        "track" -> Screen.Track
        "draw" -> Screen.Drawing
        "pet" -> Screen.Pet
        "xo" -> Screen.Game
        "dab" -> Screen.DotsBoxes
        "c4" -> Screen.ConnectFour
        "hang" -> Screen.Hangman
        "duel" -> Screen.WordDuel
        "wd" -> Screen.Games
        "dg" -> Screen.DrawGuess
        in ARCADE -> ARCADE.getValue(open.orEmpty())
        "hangout" -> Screen.Hangout
        "letters" -> Screen.Letters
        "countdown" -> Screen.Countdown
        "touch" -> Screen.Touch
        else -> Screen.Main
    }
    return Start(screen, tab)
}

private fun screenForward(from: Screen, to: Screen): Boolean {
    fun depth(screen: Screen) = when (screen) {
        Screen.Onboarding -> 0
        Screen.Pair -> 1
        Screen.Main -> 2
        Screen.Privacy, Screen.Track, Screen.Camera, Screen.Drawing, Screen.SavedDrawings, Screen.Pet, Screen.Frame, Screen.Countdown, Screen.Todo, Screen.Mood, Screen.Games, Screen.Game, Screen.DotsBoxes, Screen.ConnectFour, Screen.Hangman, Screen.WordDuel, Screen.DrawGuess, Screen.Kart, Screen.Hop, Screen.Snow, Screen.Tanks, Screen.Tower, Screen.Sumo, Screen.Puck, Screen.Treat, Screen.Hangout, Screen.Letters, Screen.Touch, Screen.Settings -> 3
    }
    return depth(to) >= depth(from)
}

private fun String.toScreen(): Screen = try {
    Screen.valueOf(this)
} catch (_: IllegalArgumentException) {
    Screen.Main
}

private fun String.toTab(): Tab = try {
    Tab.valueOf(this)
} catch (_: IllegalArgumentException) {
    Tab.Location
}
