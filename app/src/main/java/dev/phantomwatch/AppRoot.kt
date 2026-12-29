package dev.phantomwatch

import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieAnimatable
import com.airbnb.lottie.compose.rememberLottieComposition
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.phantomwatch.agent.PlayRequest
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.core.CrashReport
import dev.phantomwatch.core.PushOpen
import dev.phantomwatch.core.RemoteConfig
import dev.phantomwatch.core.Telemetry
import dev.phantomwatch.core.UpdateChecker
import dev.phantomwatch.data.Aliases
import dev.phantomwatch.data.Settings
import dev.phantomwatch.data.SettingsKeys
import dev.phantomwatch.data.Stream
import dev.phantomwatch.data.Title
import dev.phantomwatch.data.WhatsNewEntry
import dev.phantomwatch.data.WhatsNews
import dev.phantomwatch.di.LocalAppContainer
import dev.phantomwatch.player.PhantomDownload
import dev.phantomwatch.player.Pip
import dev.phantomwatch.player.Playback
import dev.phantomwatch.player.PlayerScreen
import dev.phantomwatch.player.PlayerUi
import dev.phantomwatch.provider.DeadHosts
import dev.phantomwatch.provider.DeadReleases
import dev.phantomwatch.ui.ANONYMOUS_AVATAR
import dev.phantomwatch.ui.AccountViewModel
import dev.phantomwatch.ui.AvatarPickerScreen
import dev.phantomwatch.ui.BrowseState
import dev.phantomwatch.ui.ClipsScreen
import dev.phantomwatch.ui.DetailPane
import dev.phantomwatch.ui.Geo
import dev.phantomwatch.ui.HomeLiquidTabs
import dev.phantomwatch.ui.HomeScreen
import dev.phantomwatch.ui.HomeViewModel
import dev.phantomwatch.ui.InboxScreen
import dev.phantomwatch.ui.DevChatScreen
import dev.phantomwatch.ui.LogsScreen
import dev.phantomwatch.ui.PhantomInstallDialog
import dev.phantomwatch.ui.Route
import dev.phantomwatch.ui.SettingsViewModel
import dev.phantomwatch.ui.WhatsNewDialog
import dev.phantomwatch.ui.WhatsNewScreen
import dev.phantomwatch.ui.WorkSans
import dev.phantomwatch.ui.avatarBitmap
import dev.phantomwatch.ui.countryChoiceCode
import dev.phantomwatch.ui.navLabel
import dev.phantomwatch.ui.preloadClips
import dev.phantomwatch.ui.settings.AnnouncementScreen
import dev.phantomwatch.ui.settings.ProfileScreen
import dev.phantomwatch.ui.settings.SettingsAction
import dev.phantomwatch.ui.settings.SettingsData
import dev.phantomwatch.ui.settings.SettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun AppRoot() {
    // not playing is dead screen, restoring there resolves forever
    var screen by remember {
        mutableStateOf<Route>(
            Playback.lastScreen?.takeIf { Playback.player?.isPlaying == true } ?: Route.Home,
        )
    }
    val browse = remember { BrowseState() }
    var clipsCommentsOpen by remember { mutableStateOf(false) }
    var pillInstant by remember { mutableStateOf(false) }
    LaunchedEffect(clipsCommentsOpen) {
        if (clipsCommentsOpen) pillInstant = true
        else {
            delay(400)
            pillInstant = false
        }
    }
    var forward by remember { mutableStateOf(true) }
    var instant by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val container = LocalAppContainer.current
    val accountVm: AccountViewModel = viewModel(
        factory = remember(container) {
            viewModelFactory { initializer { AccountViewModel(container.account, container.settings, container.push) } }
        },
    )
    val settingsVm: SettingsViewModel = viewModel(
        factory = remember(container) {
            viewModelFactory { initializer { SettingsViewModel(container.settings, container.account, container.push) } }
        },
    )
    val homeVm: HomeViewModel = viewModel(
        factory = remember(container) {
            viewModelFactory { initializer { HomeViewModel(container.resume, container.downloads) } }
        },
    )
    val accountState by accountVm.state.collectAsStateWithLifecycle()
    val settingsState by settingsVm.values.collectAsStateWithLifecycle()
    val recentRev by homeVm.recentVersion.collectAsStateWithLifecycle()
    val downloadRev by homeVm.downloadsVersion.collectAsStateWithLifecycle()
    var phantomInstalled by remember { mutableStateOf(PhantomDownload.isInstalled(context)) }
    DisposableEffect(context) {
        val lc = (context as? ComponentActivity)?.lifecycle ?: return@DisposableEffect onDispose { }
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) phantomInstalled = PhantomDownload.isInstalled(context)
        }
        lc.addObserver(obs)
        onDispose { lc.removeObserver(obs) }
    }
    val feedFile = remember { java.io.File(context.cacheDir, "home-feed.json") }
    val scope = rememberCoroutineScope()
    val signIn: () -> Unit = { accountVm.signIn(context) }
    val signOut: () -> Unit = { accountVm.signOut() }
    var crash by remember { mutableStateOf(CrashReport.pending(context)) }
    var update by remember { mutableStateOf(UpdateChecker.available(context)) }
    var updateStage by remember { mutableStateOf(0) }
    var settingsCategory by remember { mutableStateOf<String?>(null) }
    var showInstallDialog by remember { mutableStateOf(false) }
    var whatsNewEntries by remember { mutableStateOf(emptyList<WhatsNewEntry>()) }
    var whatsNew by remember { mutableStateOf<WhatsNewEntry?>(null) }
    var whatsNewList by remember { mutableStateOf(false) }
    var showInbox by remember { mutableStateOf(false) }
    var showAnnounce by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    var showDevChat by remember { mutableStateOf(false) }
    var devThread by remember { mutableStateOf<String?>(null) }
    val pickDevImage = dev.phantomwatch.ui.rememberGalleryPick { bytes ->
        accountVm.uploadDeveloperImage(bytes)
    }
    var showAvatarPicker by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(false) }
    val account = accountState.account
    val avatarKey = accountState.avatarKey ?: ANONYMOUS_AVATAR
    val avatar = remember(avatarKey) { avatarBitmap(context, avatarKey) }
    val saveName: (String, (Boolean) -> Unit) -> Unit = { value, done ->
        if (accountState.busy || value == account?.name) {
            done(true)
        } else {
            accountVm.saveName(value) { ok ->
                if (ok) toast(context, R.string.you_name_saved)
                done(ok)
            }
        }
    }
    // key on the account identity: a boolean stays true across an anonymous
    // to google switch, so the load below would never run for the new account
    LaunchedEffect(account?.email ?: accountState.uid) {
        accountVm.syncProfile()
    }
    LaunchedEffect(Unit) {
        val entries = withContext(Dispatchers.IO) { WhatsNews.load(context) }
        whatsNewEntries = entries
        if (BuildConfig.DEBUG || WhatsNews.shouldShow(context, entries)) whatsNew = entries.firstOrNull()
    }
    LaunchedEffect(Unit) {
        val fresh = withContext(Dispatchers.IO) { UpdateChecker.refresh(context) }
        update = fresh?.takeIf { it.code > UpdateChecker.installedCode(context) }
    }
    LaunchedEffect(browse.tab, update) {
        if (browse.tab == 3 && update != null && updateStage == 0) updateStage = 1
    }
    // user browses while clip keys and first stream warm in the background
    LaunchedEffect(browse.trending) {
        preloadClips(browse.trending, scope, container.social)
    }
    LaunchedEffect(PushOpen.about) {
        if (!PushOpen.about) return@LaunchedEffect
        PushOpen.consume()
        browse.selectTab(3)
        settingsCategory = "about"
    }
    LaunchedEffect(PushOpen.comment) {
        val target = PushOpen.comment
        if (target != null) {
            if (target.kind == "dev") {
                devThread = target.threadId
                showDevChat = true
                PushOpen.comment = null
            } else {
                browse.selectTab(1)
                // player routes keep home and clips unmounted, so leave playback
                // first or the clips sheet handoff can never run
                if (screen !is Route.Home) screen = Route.Home
            }
        }
    }
    LaunchedEffect(browse.tab, showInbox) {
        if (!showInbox) accountVm.refreshUnread()
    }
    LaunchedEffect(screen, Pip.playing) {
        (context as? MainActivity)?.armPip(screen is Route.Player, Pip.playing)
    }
    LaunchedEffect(screen) {
        if (screen !is Route.Player && PlayerUi.brightness != null) {
            PlayerUi.brightness = null
            PlayerUi.applyBrightness(context as? MainActivity, null)
        }
    }
    LaunchedEffect(Unit) {
        Telemetry.appContext = context.applicationContext
        DeadHosts.init(context)
    }
    val ask = PlayRequest.pending
    LaunchedEffect(ask) {
        if (ask == null) return@LaunchedEffect
        PlayRequest.consume()
        val t = Title(ask.id, ask.kind, ask.title, null)
        forward = true
        instant = true
        browse.backToEpisodes = ask.kind == "tv"
        if (ask.kind != "tv") browse.openTitle = null
        screen = Route.Player(t.title, null, t, ask.season, ask.episode, Route.Home)
    }
    AnimatedContent(
        targetState = whatsNewList,
        transitionSpec = {
            val forward = targetState > initialState
            val enter = fadeIn(tween(180)) + slideInHorizontally(tween(220)) { if (forward) it / 20 else -it / 20 }
            val exit = fadeOut(tween(140)) + slideOutHorizontally(tween(220)) { if (forward) -it / 24 else it / 24 }
            enter togetherWith exit
        },
        label = "whatsnew",
    ) { showWhatsNew ->
        if (showWhatsNew) {
            WhatsNewScreen(whatsNewEntries) {
                settingsCategory = "about"
                whatsNewList = false
            }
        } else {
            Box(Modifier.fillMaxSize()) {
                val tabBackdrop = rememberLayerBackdrop()
                LaunchedEffect(screen) {
                    instant = false
                    AppLog.d("nav -> ${screen.navLabel()}")
                }
                AnimatedContent(
                    targetState = screen,
                    modifier = Modifier.layerBackdrop(tabBackdrop),
                    transitionSpec = {
                        if (instant) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else if (forward) {
                            (slideInHorizontally { it } + fadeIn()) togetherWith
                                (slideOutHorizontally { -it } + fadeOut())
                        } else {
                            (slideInHorizontally { -it } + fadeIn()) togetherWith
                                (slideOutHorizontally { it } + fadeOut())
                        }
                    },
                    label = "screen",
                ) { s ->
                    when (s) {
                        is Route.Home -> HomeScreen(
                            browse = browse,
                            unreadCount = accountState.unread,
                            onOpenNotifications = { showInbox = true },
                            onWatch = { t, seas, ep ->
                                val m = Aliases.resolve(t)
                                forward = true
                                instant = true
                                browse.backToEpisodes = m.kind == "tv"
                                if (m.kind != "tv") browse.openTitle = null
                                screen = Route.Player(m.title, null, m, seas, ep, Route.Home)
                            },
                            loadRecent = { homeVm.recent() },
                            continueWatching = (settingsState[Settings.CONTINUE_WATCHING] ?: 1) != 0,
                            recentRev = recentRev,
                            onRemoveRecent = { homeVm.removeRecent(it) },
                            onRestoreRecent = { homeVm.restoreRecent(it) },
                            loadDownloads = { homeVm.downloads() },
                            // resume rev matters too, old downloads borrow progress from matching local playback entry in Downloads.all()
                            downloadsRev = downloadRev + recentRev,
                            onRemoveDownload = { homeVm.removeDownload(it.id) },
                            onRestoreDownload = { r, at -> homeVm.restoreDownload(r, at) },
                            onPlayDownloaded = { r ->
                                val uri = r.localUri ?: return@HomeScreen
                                forward = true
                                instant = true
                                val media = Title(id = r.id, kind = r.kind, title = r.title, poster = r.poster)
                                // local URI is already initial Stream: PlayerScreen skips provider resolution
                                val local = Stream(
                                    url = uri, isHls = false, subs = emptyList(),
                                    referer = "", sampleMp4 = null, complete = true,
                                )
                                // downloads open straight into landscape fullscreen, other sources keep portrait first entry
                                (context as? MainActivity)?.forceLandscape()
                                screen = Route.Player(
                                    r.title, local, media, r.season, r.episode,
                                    Route.Home, fullscreen = true,
                                )
                            },
                            onExitApp = { (context as? android.app.Activity)?.finish() },
                            searchGhost = { ghost, run ->
                                val comp by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.lottie_search))
                                val anim = rememberLottieAnimatable()
                                val ghostScope = rememberCoroutineScope()
                                var busy by remember { mutableStateOf(false) }
                                LaunchedEffect(run, comp) {
                                    val composition = comp ?: return@LaunchedEffect
                                    if (busy) return@LaunchedEffect
                                    busy = true
                                    ghostScope.launch {
                                        anim.animate(composition, iterations = 1, initialProgress = 0f)
                                        busy = false
                                    }
                                }
                                LottieAnimation(
                                    composition = comp,
                                    progress = { anim.progress },
                                    modifier = Modifier.size(ghost),
                                )
                            },
                            detailPane = { item, onClose, onPlay, startEpisodes ->
                                DetailPane(item, onClose, onPlay, startEpisodes, onClose)
                            },
                            clipsScreen = { open ->
                                ClipsScreen(
                                    titles = browse.trending, onOpen = open, paused = browse.openTitle != null,
                                    onCommentsOpenChange = { clipsCommentsOpen = it },
                                )
                            },
                            readFeed = { feedFile.takeIf { it.exists() }?.readText() },
                            writeFeed = { feedFile.writeText(it) },
                            youScreen = {
                                val settings = settingsState
                                Geo.overrideCode = countryChoiceCode(settings[SettingsKeys.COUNTRY] ?: 0)
                                val clipboard = LocalClipboardManager.current
                                SettingsScreen(
                                    SettingsData(
                                        version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                        settings = settings,
                                        updateVersion = update?.tag,
                                        account = account,
                                        handle = accountState.handle,
                                        avatar = avatar,
                                        accountBusy = accountState.busy,
                                        accountError = accountState.errorRes?.let { stringResource(it) },
                                        googleReady = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank(),
                                        badgeAbout = update != null && updateStage == 1,
                                        badgeUpdate = update != null && updateStage == 2,
                                        openCategory = settingsCategory,
                                        phantomInstalled = phantomInstalled,
                                        unreadNotifications = accountState.unread,
                                        onOpenNotifications = { showInbox = true },
                                        developerTools = BuildConfig.DEBUG && accountState.isDeveloper,
                                        onOpenCategory = { id ->
                                            settingsCategory = null
                                            if (id == "about") updateStage = 2
                                        },
                                        onValue = { key, value -> settingsVm.setValue(key, value) },
                                        onAction = { action ->
                                            when (action) {
                                                SettingsAction.Announcements -> showAnnounce = true
                                                SettingsAction.ClearHistory -> {
                                                    homeVm.clearHistory()
                                                    browse.recent = emptyList()
                                                    toast(context, R.string.you_history_cleared)
                                                }
                                                SettingsAction.WhatsNew -> whatsNewList = true
                                                SettingsAction.Updates -> scope.launch {
                                                    val known = update ?: withContext(Dispatchers.IO) {
                                                        UpdateChecker.refresh(context, force = true)
                                                    }?.takeIf { it.code > UpdateChecker.installedCode(context) }?.also { update = it }
                                                    if (known != null) installRelease(context, known)
                                                    else toast(context, R.string.you_about_up_to_date)
                                                }
                                                SettingsAction.Logs -> showLogs = true
                                                SettingsAction.MessageDeveloper -> {
                                                    devThread = null
                                                    showDevChat = true
                                                }
                                                SettingsAction.Licences -> openUrl(context, RELEASE_URL + "#licence")
                                                SettingsAction.Privacy -> openUrl(context, RELEASE_URL + "#privacy")
                                                SettingsAction.ReportProblem -> {
                                                    clipboard.setText(AnnotatedString(reportText()))
                                                    openUrl(context, RELEASE_URL + "/issues/new?body=" + android.net.Uri.encode(deviceLine()))
                                                    toast(context, R.string.you_report_copied)
                                                }
                                                SettingsAction.GetPhantom ->
                                                    if (PhantomDownload.isInstalled(context)) PhantomDownload.open(context)
                                                    else showInstallDialog = true
                                                // handled inside SettingsScreen own sub screen
                                                SettingsAction.PreferredLanguage -> Unit
                                                SettingsAction.PreferredQuality -> Unit
                                                SettingsAction.StreamSource -> Unit
                                            }
                                        },
                                        onEditAvatar = { showProfile = true },
                                        onSignIn = signIn,
                                    ),
                                )
                            },
                        )
                        is Route.Player -> {
                            Playback.lastScreen = s
                            PlayerScreen(
                                title = s.title,
                                media = s.media,
                                initial = s.stream,
                                season = s.season,
                                episode = s.episode,
                                startFullscreen = s.fullscreen,
                                onBack = {
                                    (context as? MainActivity)?.restoreOrientation()
                                    forward = false
                                    screen = s.back
                                },
                                onEpisode = { seas, ep ->
                                    forward = true
                                    instant = true
                                    browse.backToEpisodes = s.media.kind == "tv"
                                    PlayerUi.token++
                                    screen = Route.Player(s.media.title, null, s.media, seas, ep, s.back, fullscreen = PlayerUi.fullscreen)
                                },
                                onOpenTitle = { t ->
                                    forward = false
                                    browse.openTitle = t
                                    browse.backToEpisodes = false
                                    screen = Route.Home
                                },
                            )
                        }
                        else -> Box(Modifier.fillMaxSize())
                    }
                }
                AnimatedVisibility(
                    visible = screen is Route.Home && browse.openTitle == null && !clipsCommentsOpen,
                    enter = if (pillInstant) EnterTransition.None else slideInVertically(initialOffsetY = { it }) + fadeIn(tween(150)),
                    exit = if (clipsCommentsOpen) fadeOut(tween(150)) else slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(150)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 20.dp)
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout))
                        .padding(bottom = 8.dp)
                        .widthIn(max = 480.dp),
                ) {
                    HomeLiquidTabs(
                        backdrop = tabBackdrop,
                        selectedTabIndex = { browse.tab },
                        onSelect = browse::selectTab,
                        updateBadge = update != null && updateStage == 0,
                    )
                }
                if ((BuildConfig.DEBUG || BuildConfig.LOGUI) && !PlayerUi.hidesChrome) LogFab { showLogs = true }
                if (showInstallDialog) {
                    PhantomInstallDialog(
                        onInstall = {
                            showInstallDialog = false
                            PhantomDownload.install(context, job = null)
                        },
                        onDismiss = { showInstallDialog = false },
                    )
                }
                AnimatedVisibility(
                    visible = showInbox,
                    enter = fadeIn(tween(280)),
                    exit = fadeOut(tween(280)),
                ) {
                    InboxScreen(
                        onClose = { showInbox = false },
                        onOpen = { item ->
                            if (item.kind == "dev_message" || item.kind == "dev_reaction") {
                                devThread = if (item.kind == "dev_reaction" || item.kind == "dev_message") item.actorId else null
                                showDevChat = true
                            } else {
                                PushOpen.comment = PushOpen.CommentTarget(item.mediaKind, item.tmdbId, item.commentId)
                            }
                            showInbox = false
                        },
                    )
                }
                AnimatedVisibility(
                    visible = showAnnounce,
                    enter = fadeIn(tween(280)),
                    exit = fadeOut(tween(280)),
                ) {
                    AnnouncementScreen(
                        onBack = { showAnnounce = false },
                        onSend = { title, body, image ->
                            accountVm.sendAnnouncement(title, body, image) { ok ->
                                toast(
                                    context,
                                    if (ok) R.string.dev_toast_sent else R.string.dev_toast_failed,
                                )
                            }
                        },
                        imageUrl = accountState.devImageUrl,
                        onImageUrlChange = accountVm::setDevImageUrl,
                        onPickImage = { pickDevImage() },
                    )
                }
                AnimatedVisibility(
                    visible = showProfile,
                    enter = fadeIn(tween(280)),
                    exit = fadeOut(tween(280)),
                ) {
                    ProfileScreen(
                        name = account?.name?.takeIf { it.isNotBlank() }
                            ?: accountState.handle
                            ?: stringResource(R.string.you_profile_anonymous),
                        subtitle = account?.email ?: stringResource(R.string.you_profile_note),
                        avatar = avatar,
                        anonymous = account == null,
                        busy = accountState.busy,
                        error = accountState.errorRes?.let { stringResource(it) },
                        onSaveName = saveName,
                        onClose = { showProfile = false },
                        onPickAvatar = { showAvatarPicker = true },
                        onSignIn = signIn,
                        onSignOut = signOut,
                    )
                }
                AnimatedVisibility(
                    visible = showAvatarPicker,
                    enter = fadeIn(tween(280)) + scaleIn(tween(280), initialScale = 0.9f),
                    exit = fadeOut(tween(200)),
                ) {
                    AvatarPickerScreen(
                        onClose = { showAvatarPicker = false },
                        onPick = { key ->
                            accountVm.pickAvatar(key)
                            showAvatarPicker = false
                        },
                    )
                }
                AnimatedVisibility(
                    visible = showLogs,
                    enter = fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 20 },
                    exit = fadeOut(tween(140)) + slideOutHorizontally(tween(220)) { it / 24 },
                ) { LogsScreen(onBack = { showLogs = false }) }
                AnimatedVisibility(
                    visible = showDevChat,
                    enter = fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 20 },
                    exit = fadeOut(tween(140)) + slideOutHorizontally(tween(220)) { it / 24 },
                ) { DevChatScreen(onBack = { showDevChat = false }, openThread = devThread) }
            }
        }
    }
    whatsNew?.let { entry ->
        WhatsNewDialog(entry = entry, onDismiss = { WhatsNews.markSeen(context)
            whatsNew = null })
    }
    crash?.let { text ->
        AlertDialog(
            onDismissRequest = { crash = null
                CrashReport.clear(context) },
            title = { Text(stringResource(R.string.approot_crash_title)) },
            text = {
                Text(
                    text.take(700),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = WorkSans,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_TEXT, text)
                    }
                    val sent = runCatching {
                        context.startActivity(
                            android.content.Intent.createChooser(send, context.getString(R.string.approot_crash_chooser)),
                        )
                    }.isSuccess
                    if (sent) {
                        crash = null
                        CrashReport.clear(context)
                    }
                }) { Text(stringResource(R.string.approot_crash_send)) }
            },
            dismissButton = {
                TextButton(onClick = { crash = null
                    CrashReport.clear(context) }) { Text(stringResource(R.string.approot_crash_dismiss)) }
            },
        )
    }
}

@Composable
private fun LogFab(onOpen: () -> Unit) {
    var ox by remember { mutableStateOf(0f) }
    var oy by remember { mutableStateOf(0f) }
    Box(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(12.dp),
    ) {
        Button(
            onClick = onOpen,
            modifier = Modifier.align(Alignment.TopEnd)
                .offset { IntOffset(ox.roundToInt(), oy.roundToInt()) }
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        ox += drag.x
                        oy += drag.y
                    }
                },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        ) { Text(stringResource(R.string.approot_log), style = MaterialTheme.typography.labelSmall) }
    }
}

// private const val RELEASE_URL = "https://github.com/ejjays/phantom-watch"
private const val RELEASE_URL = "https://github.com/ejjayss/phantom-watch"

private fun toast(ctx: android.content.Context, res: Int) {
    android.widget.Toast.makeText(ctx, ctx.getString(res), android.widget.Toast.LENGTH_SHORT).show()
}

private fun openUrl(ctx: android.content.Context, url: String) {
    runCatching {
        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
    }
}

private fun installRelease(ctx: android.content.Context, release: UpdateChecker.Release) {
    runCatching {
        ctx.startActivity(
            android.content.Intent(ctx, UpdateInstallActivity::class.java)
                .putExtra("url", release.url)
                .putExtra("size", release.size)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private fun deviceLine(): String =
    "PhantomWatch ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · " +
        "${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})"

private fun reportText(): String = buildString {
    appendLine(deviceLine())
    appendLine()
    appendLine("What happened:")
    appendLine()
    appendLine("Logs:")
    AppLog.snapshot().takeLast(60).forEach { appendLine(it) }
}
