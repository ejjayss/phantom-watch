package dev.phantomwatch.ui.settings

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.res.Res
import dev.phantomwatch.res.common_close
import dev.phantomwatch.res.ic_cat_notifications
import dev.phantomwatch.res.ic_chevron_right
import dev.phantomwatch.res.ic_close
import dev.phantomwatch.res.ic_row_devchat
import dev.phantomwatch.res.ic_search
import dev.phantomwatch.res.you_profile_anonymous
import dev.phantomwatch.res.you_profile_note
import dev.phantomwatch.res.you_search_none
import dev.phantomwatch.res.you_search_settings
import dev.phantomwatch.res.you_section_general
import dev.phantomwatch.res.you_section_notifications
import dev.phantomwatch.res.you_section_playback
import dev.phantomwatch.res.you_support_message_dev
import dev.phantomwatch.res.you_support_message_dev_note
import dev.phantomwatch.res.you_support_message_dev_pin
import dev.phantomwatch.res.you_title_settings
import dev.phantomwatch.ui.Badge
import dev.phantomwatch.ui.Cyan
import dev.phantomwatch.ui.Lilita
import dev.phantomwatch.ui.PlatformBackHandler
import dev.phantomwatch.ui.Slate200
import dev.phantomwatch.ui.Slate400
import dev.phantomwatch.ui.SurfaceColor
import dev.phantomwatch.ui.WorkSans
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val PlaybackIds = setOf("playback", "sources", "subtitles")

@Composable
internal fun SettingsRoot(
    categories: List<SettingCategory>,
    gutter: Dp,
    onOpen: (Int) -> Unit,
    data: SettingsData,
) {
    val playback = categories.filter { it.id in PlaybackIds }
    val app = categories.filterNot { it.id in PlaybackIds }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    val labels = mutableMapOf<String, String>()
    for (category in categories) {
        labels[category.title.key] = stringResource(category.title)
        for (item in category.items) {
            labels[item.title.key] = stringResource(item.title)
            item.note?.let { labels[it.key] = stringResource(it) }
        }
    }
    val hits = settingsHits(categories, query, labels)

    fun closeSearch() {
        query = ""
        searchOpen = false
    }

    PlatformBackHandler(searchOpen) { closeSearch() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = SettingsContentMax).fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).height(34.dp), contentAlignment = Alignment.CenterStart) {
                    Crossfade(targetState = searchOpen, animationSpec = tween(180), label = "settings-search") { open ->
                        if (open) {
                            SettingsSearchField(query) { query = it }
                        } else {
                            Text(
                                stringResource(Res.string.you_title_settings),
                                color = SettingsText,
                                fontSize = 28.sp,
                                fontFamily = Lilita,
                                fontWeight = FontWeight.Normal,
                            )
                        }
                    }
                }
                Box(
                    Modifier.size(34.dp).clip(CircleShape).clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        if (searchOpen) closeSearch() else searchOpen = true
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(if (searchOpen) Res.drawable.ic_close else Res.drawable.ic_search),
                        contentDescription = stringResource(
                            if (searchOpen) Res.string.common_close else Res.string.you_search_settings,
                        ),
                        tint = Slate200,
                        modifier = Modifier.size(21.dp),
                    )
                }
                if (!searchOpen) {
                    data.onOpenNotifications?.let { openNotifications ->
                        Spacer(Modifier.width(4.dp))
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).clickable { openNotifications() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_cat_notifications),
                                contentDescription = stringResource(Res.string.you_section_notifications),
                                tint = Slate200,
                                modifier = Modifier.size(24.dp),
                            )
                            if (data.unreadNotifications > 0) {
                                Box(
                                    Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 5.dp)
                                        .size(8.dp).background(Badge, CircleShape),
                                )
                            }
                        }
                    }
                }
            }
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(top = 12.dp, bottom = SettingsNavClearance),
            ) {
                if (query.isNotBlank()) {
                    item("hits") {
                        if (hits.isEmpty()) {
                            Text(
                                stringResource(Res.string.you_search_none),
                                color = SettingsText2,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = gutter, vertical = 12.dp),
                            )
                        } else {
                            Column(Modifier.padding(horizontal = gutter)) {
                                hits.forEach { hit ->
                                    SettingsHitRow(hit) {
                                        data.onOpenCategory(hit.category.id)
                                        onOpen(hit.categoryIndex)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    item("account") {
                        val account = data.account
                        Column(Modifier.padding(horizontal = gutter)) {
                            SettingsAccountHeader(
                                name = account?.name?.takeIf { it.isNotBlank() }
                                    ?: data.handle
                                    ?: stringResource(Res.string.you_profile_anonymous),
                                subtitle = account?.email ?: stringResource(Res.string.you_profile_note),
                                avatar = data.avatar,
                                anonymous = account == null,
                                onEditAvatar = data.onEditAvatar,
                            )
                            if (data.googleReady && account == null) {
                                Spacer(Modifier.height(16.dp))
                                SignInButton(data.accountBusy, data.onSignIn)
                            }
                            data.accountError?.let {
                                Spacer(Modifier.height(8.dp))
                                Text(it, color = SettingsError, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    item("message_dev") {
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable(role = Role.Button) { data.onAction(SettingsAction.MessageDeveloper) }
                                .heightIn(min = 52.dp)
                                .padding(start = gutter, end = gutter, top = 24.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                                Text(stringResource(Res.string.you_support_message_dev_pin), fontSize = 17.sp)
                            }
                            Column(Modifier.weight(1f).padding(start = 16.dp, end = 12.dp)) {
                                Text(
                                    stringResource(Res.string.you_support_message_dev),
                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                                    color = SettingsText,
                                )
                                Text(
                                    stringResource(Res.string.you_support_message_dev_note),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SettingsText2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            SettingsChevron()
                        }
                    }
                    item("playback") {
                        SettingsSectionLabel(
                            stringResource(Res.string.you_section_playback),
                            Modifier.padding(start = gutter, end = gutter, top = 32.dp, bottom = 8.dp),
                        )
                        CategoryList(playback, categories, gutter, data.onOpenCategory, onOpen)
                    }
                    item("app") {
                        SettingsSectionLabel(
                            stringResource(Res.string.you_section_general),
                            Modifier.padding(start = gutter, end = gutter, top = 24.dp, bottom = 8.dp),
                        )
                        CategoryList(app, categories, gutter, data.onOpenCategory, onOpen)
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryList(
    rows: List<SettingCategory>,
    all: List<SettingCategory>,
    gutter: Dp,
    onOpenCategory: (String) -> Unit,
    onOpen: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEach { category ->
            CategoryRow(category, gutter) {
                onOpenCategory(category.id)
                onOpen(all.indexOf(category))
            }
        }
    }
}

@Composable
private fun CategoryRow(category: SettingCategory, gutter: Dp, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = gutter, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(category.icon),
            contentDescription = null,
            tint = SettingsText,
            modifier = Modifier.size(22.dp).scale(category.iconScale),
        )
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    stringResource(category.title),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                    color = SettingsText,
                )
                if (category.badge) BadgeDot()
            }
            Text(
                stringResource(category.blurb),
                style = MaterialTheme.typography.bodyMedium,
                color = SettingsText2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        SettingsChevron()
    }
}

@Composable
private fun SettingsSearchField(query: String, onQuery: (String) -> Unit) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = SettingsText)
    Row(
        Modifier.fillMaxWidth().height(34.dp).clip(CircleShape).background(SurfaceColor)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.weight(1f).focusRequester(focusRequester),
            textStyle = textStyle,
            singleLine = true,
            cursorBrush = SolidColor(Cyan),
            decorationBox = { inner ->
                if (query.isEmpty()) {
                    BasicText(
                        stringResource(Res.string.you_search_settings),
                        style = textStyle.copy(color = SettingsText2),
                    )
                }
                inner()
            },
        )
    }
}

@Composable
private fun SettingsHitRow(hit: SettingHit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(hit.item.icon),
            contentDescription = null,
            tint = SettingsText,
            modifier = Modifier.size(22.dp),
        )
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 12.dp)) {
            Text(
                stringResource(hit.item.title),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                color = SettingsText,
            )
            Text(
                stringResource(hit.category.title),
                style = MaterialTheme.typography.bodyMedium,
                color = SettingsText2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        SettingsChevron()
    }
}
