package dev.phantomwatch.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.data.Languages
import dev.phantomwatch.data.SettingsKeys
import dev.phantomwatch.res.Res
import dev.phantomwatch.res.ic_check
import dev.phantomwatch.res.you_sources_language
import dev.phantomwatch.res.you_sources_language_audio
import dev.phantomwatch.res.you_sources_language_subtitle
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PreferredLanguageScreen(
    state: Map<String, Int>,
    gutter: Dp,
    onBack: () -> Unit,
    onValue: (String, Int) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = SettingsContentMax).fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 8.dp, end = gutter),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackButton(onBack)
                Spacer(Modifier.width(2.dp))
                Text(
                    stringResource(Res.string.you_sources_language),
                    style = MaterialTheme.typography.headlineSmall,
                    color = SettingsText,
                )
            }
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(top = 12.dp, bottom = SettingsNavClearance),
            ) {
                item("subtitle_label") {
                    SettingsSectionLabel(
                        stringResource(Res.string.you_sources_language_subtitle),
                        Modifier.padding(start = gutter, end = gutter, top = 8.dp, bottom = 8.dp),
                    )
                }
                itemsIndexed(Languages.codes) { index, _ ->
                    LanguageRow(
                        index = index,
                        selected = (state[SettingsKeys.SOURCE_SUB_LANG] ?: 0) == index,
                        gutter = gutter,
                    ) { onValue(SettingsKeys.SOURCE_SUB_LANG, index) }
                }
                item("audio_label") {
                    SettingsSectionLabel(
                        stringResource(Res.string.you_sources_language_audio),
                        Modifier.padding(start = gutter, end = gutter, top = 24.dp, bottom = 8.dp),
                    )
                }
                itemsIndexed(Languages.codes) { index, _ ->
                    LanguageRow(
                        index = index,
                        selected = (state[SettingsKeys.SOURCE_AUDIO_LANG] ?: 0) == index,
                        gutter = gutter,
                    ) { onValue(SettingsKeys.SOURCE_AUDIO_LANG, index) }
                }
            }
        }
    }
}

@Composable
private fun LanguageRow(
    index: Int,
    selected: Boolean,
    gutter: Dp,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = gutter, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(Languages.label(index)),
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
            color = if (selected) SettingsAccent else SettingsText,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                painter = painterResource(Res.drawable.ic_check),
                contentDescription = null,
                tint = SettingsAccent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
