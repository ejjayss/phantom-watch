package dev.phantomwatch.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import dev.phantomwatch.data.Account
import dev.phantomwatch.ui.PlatformBackHandler
import dev.phantomwatch.ui.screenWidthDp

data class SettingsData(
    val version: String,
    val settings: Map<String, Int>,
    val updateVersion: String? = null,
    val account: Account? = null,
    val handle: String? = null,
    val avatar: ImageBitmap? = null,
    val accountBusy: Boolean = false,
    val accountError: String? = null,
    val googleReady: Boolean = false,
    val badgeAbout: Boolean = false,
    val badgeUpdate: Boolean = false,
    val sourcePrefs: Boolean = true,
    val openCategory: String? = null,
    val phantomInstalled: Boolean = false,
    val unreadNotifications: Int = 0,
    val onOpenNotifications: (() -> Unit)? = null,
    val developerTools: Boolean = false,
    val logs: Boolean = true,
    val appLanguage: Boolean = true,
    val onOpenCategory: (String) -> Unit = {},
    val onValue: (String, Int) -> Unit,
    val onAction: (SettingsAction) -> Unit,
    val onSignIn: () -> Unit = {},
    val onEditAvatar: (() -> Unit)? = null,
)

@Composable
fun SettingsScreen(data: SettingsData) {
    SettingsTheme {
        val pane = settingsPane(screenWidthDp())
        val categories = remember(
            data.version, data.updateVersion, data.badgeAbout, data.badgeUpdate,
            data.phantomInstalled, data.developerTools, data.sourcePrefs, data.logs, data.appLanguage,
        ) {
            settingsCatalog(
                data.version, data.updateVersion, data.badgeAbout, data.badgeUpdate,
                data.phantomInstalled, data.developerTools, data.sourcePrefs, data.logs, data.appLanguage,
            )
        }
        val state = rememberSaveable(saver = SettingsStateSaver) {
            defaultSettings(categories).apply { putAll(data.settings) }
        }
        var open by rememberSaveable {
            mutableIntStateOf(
                data.openCategory?.let { id -> categories.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
                    ?: if (isTwoPane(pane)) 0 else OVERVIEW_INDEX,
            )
        }
        var languageOpen by rememberSaveable { mutableStateOf(false) }
        var qualityOpen by rememberSaveable { mutableStateOf(false) }
        var sourceOpen by rememberSaveable { mutableStateOf(false) }
        val onAction: (SettingsAction) -> Unit = { action ->
            when (action) {
                SettingsAction.PreferredLanguage -> languageOpen = true
                SettingsAction.PreferredQuality -> qualityOpen = true
                SettingsAction.StreamSource -> sourceOpen = true
                else -> data.onAction(action)
            }
        }
        LaunchedEffect(data.settings) {
            data.settings.forEach { (key, value) -> state[key] = value }
        }
        LaunchedEffect(pane) {
            if (isTwoPane(pane) && open == OVERVIEW_INDEX) open = 0
        }
        LaunchedEffect(data.openCategory, categories) {
            val id = data.openCategory ?: return@LaunchedEffect
            val index = categories.indexOfFirst { it.id == id }
            if (index < 0) return@LaunchedEffect
            open = index
            data.onOpenCategory(id)
        }
        val onValue: (String, Int) -> Unit = { key, value ->
            state[key] = value
            data.onValue(key, value)
        }
        val subEnterForward = fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 20 }
        val subExitBack = fadeOut(tween(140)) + slideOutHorizontally(tween(220)) { it / 24 }
        val subEnterBack = fadeIn(tween(180)) + slideInHorizontally(tween(220)) { -it / 20 }
        val subExitForward = fadeOut(tween(140)) + slideOutHorizontally(tween(220)) { -it / 24 }

        Box(Modifier.fillMaxSize().background(SettingsCanvas)) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                if (isTwoPane(pane)) {
                    PlatformBackHandler(enabled = languageOpen || qualityOpen || sourceOpen) {
                        if (sourceOpen) sourceOpen = false
                        else if (languageOpen) languageOpen = false
                        else qualityOpen = false
                    }
                    Row(Modifier.fillMaxSize()) {
                        SettingsRail(
                            categories = categories,
                            selected = open,
                            version = data.version,
                            width = settingsRailWidth(pane),
                            account = data.account,
                            handle = data.handle,
                            avatar = data.avatar,
                            onEditAvatar = data.onEditAvatar,
                            onSelect = { index ->
                                categories.getOrNull(index)?.let { data.onOpenCategory(it.id) }
                                open = index
                                languageOpen = false
                                qualityOpen = false
                                sourceOpen = false
                            },
                            onMessageDeveloper = { data.onAction(SettingsAction.MessageDeveloper) },
                        )
                        Box(Modifier.width(1.dp).fillMaxHeight().background(SettingsHairline))
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = !sourceOpen && !languageOpen && !qualityOpen,
                                enter = subEnterBack,
                                exit = subExitForward,
                            ) {
                                SettingsDetail(
                                    category = categories.getOrNull(open) ?: categories.first(),
                                    state = state,
                                    gutter = settingsGutter(pane),
                                    showBack = false,
                                    onBack = {},
                                    onValue = onValue,
                                    onAction = onAction,
                                )
                            }
                            androidx.compose.animation.AnimatedVisibility(
                                visible = sourceOpen,
                                enter = subEnterForward,
                                exit = subExitBack,
                            ) {
                                StreamSourceScreen(
                                    state = state,
                                    gutter = settingsGutter(pane),
                                    onBack = { sourceOpen = false },
                                    onValue = onValue,
                                )
                            }
                            androidx.compose.animation.AnimatedVisibility(
                                visible = languageOpen && !sourceOpen,
                                enter = subEnterForward,
                                exit = subExitBack,
                            ) {
                                PreferredLanguageScreen(
                                    state = state,
                                    gutter = settingsGutter(pane),
                                    onBack = { languageOpen = false },
                                    onValue = onValue,
                                )
                            }
                            androidx.compose.animation.AnimatedVisibility(
                                visible = qualityOpen && !sourceOpen && !languageOpen,
                                enter = subEnterForward,
                                exit = subExitBack,
                            ) {
                                PreferredQualityScreen(
                                    state = state,
                                    gutter = settingsGutter(pane),
                                    onBack = { qualityOpen = false },
                                    onValue = onValue,
                                )
                            }
                        }
                    }
                } else {
                    PlatformBackHandler(enabled = languageOpen || qualityOpen || sourceOpen || open >= 0) {
                        if (sourceOpen) sourceOpen = false
                        else if (languageOpen) languageOpen = false
                        else if (qualityOpen) qualityOpen = false
                        else open = OVERVIEW_INDEX
                    }
                    val holder = rememberSaveableStateHolder()
                    AnimatedContent(
                        targetState = open,
                        transitionSpec = {
                            val forward = targetState > initialState
                            val enter = fadeIn(tween(180)) +
                                slideInHorizontally(tween(220)) { if (forward) it / 20 else -it / 20 }
                            val exit = fadeOut(tween(140)) +
                                slideOutHorizontally(tween(220)) { if (forward) -it / 24 else it / 24 }
                            enter togetherWith exit
                        },
                        label = "settings",
                    ) { index ->
                        holder.SaveableStateProvider(index) {
                            val category = categories.getOrNull(index)
                            AnimatedVisibility(
                                visible = !sourceOpen && !languageOpen && !qualityOpen,
                                enter = subEnterBack,
                                exit = subExitForward,
                            ) {
                                if (category != null) {
                                    SettingsDetail(
                                        category = category,
                                        state = state,
                                        gutter = settingsGutter(pane),
                                        showBack = true,
                                        onBack = { open = OVERVIEW_INDEX },
                                        onValue = onValue,
                                        onAction = onAction,
                                    )
                                } else {
                                    SettingsRoot(
                                        categories = categories,
                                        gutter = settingsGutter(pane),
                                        onOpen = { open = it },
                                        data = data,
                                    )
                                }
                            }
                            AnimatedVisibility(
                                visible = sourceOpen,
                                enter = subEnterForward,
                                exit = subExitBack,
                            ) {
                                StreamSourceScreen(
                                    state = state,
                                    gutter = settingsGutter(pane),
                                    onBack = { sourceOpen = false },
                                    onValue = onValue,
                                )
                            }
                            AnimatedVisibility(
                                visible = languageOpen && !sourceOpen,
                                enter = subEnterForward,
                                exit = subExitBack,
                            ) {
                                PreferredLanguageScreen(
                                    state = state,
                                    gutter = settingsGutter(pane),
                                    onBack = { languageOpen = false },
                                    onValue = onValue,
                                )
                            }
                            AnimatedVisibility(
                                visible = qualityOpen && !sourceOpen && !languageOpen,
                                enter = subEnterForward,
                                exit = subExitBack,
                            ) {
                                PreferredQualityScreen(
                                    state = state,
                                    gutter = settingsGutter(pane),
                                    onBack = { qualityOpen = false },
                                    onValue = onValue,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private val SettingsStateSaver: Saver<SnapshotStateMap<String, Int>, ArrayList<String>> = Saver(
    save = { map -> ArrayList(map.map { "${it.key}=${it.value}" }) },
    restore = { saved ->
        mutableStateMapOf<String, Int>().apply {
            saved.forEach { entry ->
                val at = entry.indexOf('=')
                if (at > 0) put(entry.substring(0, at), entry.substring(at + 1).toIntOrNull() ?: 0)
            }
        }
    },
)

private fun defaultSettings(categories: List<SettingCategory>): SnapshotStateMap<String, Int> =
    mutableStateMapOf<String, Int>().apply {
        categories.forEach { category ->
            category.items.forEach { item ->
                when (item) {
                    is SettingItem.Toggle -> put(item.key, if (item.default) 1 else 0)
                    is SettingItem.Choice -> put(item.key, item.default)
                    else -> Unit
                }
            }
        }
    }
