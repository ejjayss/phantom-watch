package dev.phantomwatch.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.data.SettingsKeys
import dev.phantomwatch.res.Res
import dev.phantomwatch.res.ic_info
import dev.phantomwatch.res.you_about_sources
import dev.phantomwatch.res.you_playback_source
import dev.phantomwatch.res.you_source_pick_first
import dev.phantomwatch.res.you_source_pick_only
import dev.phantomwatch.res.you_source_pick_title
import dev.phantomwatch.res.you_source_pick_torrent_first
import dev.phantomwatch.res.you_source_providers_only
import dev.phantomwatch.res.you_source_providers_torrents
import dev.phantomwatch.res.you_source_torrent_only
import dev.phantomwatch.res.you_source_torrent_providers
import dev.phantomwatch.res.you_source_what_providers
import dev.phantomwatch.res.you_source_what_title
import dev.phantomwatch.res.you_source_what_torrents
import dev.phantomwatch.res.you_source_when_providers
import dev.phantomwatch.res.you_source_when_title
import dev.phantomwatch.res.you_source_when_torrents
import dev.phantomwatch.res.you_source_why_text
import dev.phantomwatch.res.you_source_why_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

// stored mode indexes mirror StreamSourceMode ordinals in TorrentEngine
private val SourceOptions = listOf(
    0 to Res.string.you_source_providers_torrents,
    1 to Res.string.you_source_torrent_providers,
    3 to Res.string.you_source_providers_only,
    2 to Res.string.you_source_torrent_only,
)

@Composable
internal fun StreamSourceScreen(
    state: Map<String, Int>,
    gutter: Dp,
    onBack: () -> Unit,
    onValue: (String, Int) -> Unit,
) {
    val selected = (state[SettingsKeys.STREAM_SOURCE] ?: 0).coerceIn(0, 3)

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = SettingsContentMax).fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 8.dp, end = gutter),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackButton(onBack)
                Spacer(Modifier.width(2.dp))
                Text(
                    stringResource(Res.string.you_playback_source),
                    style = MaterialTheme.typography.headlineSmall,
                    color = SettingsText,
                )
            }
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(top = 12.dp, bottom = SettingsNavClearance),
            ) {
                items(SourceOptions, key = { it.first }) { (mode, title) ->
                    SourceOptionRow(
                        title = title,
                        selected = mode == selected,
                        gutter = gutter,
                    ) { onValue(SettingsKeys.STREAM_SOURCE, mode) }
                }
                item("about") { AboutSources(gutter) }
            }
        }
    }
}

@Composable
private fun SourceOptionRow(
    title: StringResource,
    selected: Boolean,
    gutter: Dp,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = gutter, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
            color = if (selected) SettingsAccent else SettingsText,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier.size(22.dp).clip(CircleShape)
                .border(2.dp, if (selected) SettingsAccent else SettingsText3, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    Modifier.size(10.dp).clip(CircleShape).background(SettingsAccent),
                )
            }
        }
    }
}

@Composable
private fun AboutSources(gutter: Dp) {
    Column(
        Modifier.fillMaxWidth().padding(start = gutter, end = gutter, top = 36.dp),
    ) {
        HorizontalDivider(thickness = 1.dp, color = SettingsHairline)
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(Res.drawable.ic_info),
                contentDescription = null,
                tint = SettingsText2,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(Res.string.you_about_sources),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                color = SettingsText,
            )
        }
        SourceAboutSection(
            title = Res.string.you_source_what_title,
            bodies = listOf(Res.string.you_source_what_providers, Res.string.you_source_what_torrents),
            bulleted = true,
        )
        SourceAboutSection(
            title = Res.string.you_source_when_title,
            bodies = listOf(Res.string.you_source_when_providers, Res.string.you_source_when_torrents),
            bulleted = true,
        )
        SourceAboutSection(
            title = Res.string.you_source_why_title,
            bodies = listOf(Res.string.you_source_why_text),
        )
        SourceAboutSection(
            title = Res.string.you_source_pick_title,
            bodies = listOf(
                Res.string.you_source_pick_first,
                Res.string.you_source_pick_torrent_first,
                Res.string.you_source_pick_only,
            ),
            bulleted = true,
        )
    }
}

@Composable
private fun SourceAboutSection(title: StringResource, bodies: List<StringResource>, bulleted: Boolean = false) {
    Spacer(Modifier.height(18.dp))
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier.padding(top = 7.dp).size(6.dp).clip(CircleShape).background(SettingsAccent),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                color = SettingsText,
            )
            bodies.forEachIndexed { index, body ->
                if (index > 0) Spacer(Modifier.height(8.dp))
                val textStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp)
                if (bulleted) {
                    Row(verticalAlignment = Alignment.Top) {
                        Box(
                            Modifier.padding(top = 7.dp).size(4.dp).clip(CircleShape).background(SettingsText3),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(body),
                            style = textStyle,
                            color = SettingsText2,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Text(
                        stringResource(body),
                        style = textStyle,
                        color = SettingsText2,
                    )
                }
            }
        }
    }
}
