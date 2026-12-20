package dev.phantomwatch.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.phantomwatch.res.Res
import dev.phantomwatch.res.common_back
import dev.phantomwatch.res.common_cancel
import dev.phantomwatch.res.dev_ann_body_hint
import dev.phantomwatch.res.dev_ann_image_hint
import dev.phantomwatch.res.dev_ann_remove_image
import dev.phantomwatch.res.dev_ann_section
import dev.phantomwatch.res.dev_ann_send
import dev.phantomwatch.res.dev_ann_title_hint
import dev.phantomwatch.res.dev_ann_upload
import dev.phantomwatch.res.ic_back
import dev.phantomwatch.res.you_clear_body
import dev.phantomwatch.res.you_clear_confirm
import dev.phantomwatch.res.you_clear_title
import dev.phantomwatch.ui.ConfirmDialog
import dev.phantomwatch.ui.Cyan
import dev.phantomwatch.ui.PlatformBackHandler
import dev.phantomwatch.ui.WorkSans
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SettingsDetail(
    category: SettingCategory,
    state: Map<String, Int>,
    gutter: Dp,
    showBack: Boolean,
    onBack: () -> Unit,
    onValue: (String, Int) -> Unit,
    onAction: (SettingsAction) -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = SettingsContentMax).fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .padding(start = if (showBack) 8.dp else gutter, end = gutter),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showBack) {
                    BackButton(onBack)
                    Spacer(Modifier.width(2.dp))
                }
                Text(
                    stringResource(category.title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = SettingsText,
                )
            }
            LazyColumn(
                Modifier.weight(1f).imePadding(),
                contentPadding = PaddingValues(top = 20.dp, bottom = SettingsNavClearance),
            ) {
                item("items") {
                    SettingsGroup(
                        items = category.items,
                        state = state,
                        gutter = gutter,
                        onValue = onValue,
                        onAction = { action ->
                            if (action == SettingsAction.ClearHistory) confirmClear = true else onAction(action)
                        },
                    )
                }
                category.footer?.let { footer ->
                    item("footer") { SettingsNote(stringResource(footer), gutter) }
                }
            }
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(Res.string.you_clear_title),
            body = stringResource(Res.string.you_clear_body),
            cancel = stringResource(Res.string.common_cancel),
            confirm = stringResource(Res.string.you_clear_confirm),
            onCancel = { confirmClear = false },
            onConfirm = { confirmClear = false
                onAction(SettingsAction.ClearHistory) },
        )
    }
}

@Composable
fun BackButton(onClick: () -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_back),
            contentDescription = stringResource(Res.string.common_back),
            tint = SettingsText,
            modifier = Modifier.size(24.dp).scale(scaleX = if (rtl) -1f else 1f, scaleY = 1f),
        )
    }
}

@Composable
fun AnnouncementScreen(
    onBack: () -> Unit,
    onSend: (String, String, String) -> Unit,
    imageUrl: String,
    onImageUrlChange: (String) -> Unit,
    onPickImage: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    val ready = title.isNotBlank() && body.isNotBlank()

    PlatformBackHandler(enabled = true) { onBack() }
    Column(
        Modifier.fillMaxSize().background(SettingsCanvas)
            .windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 8.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton(onBack)
            Spacer(Modifier.width(2.dp))
            Text(
                stringResource(Res.string.dev_ann_section),
                style = MaterialTheme.typography.headlineSmall,
                color = SettingsText,
            )
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            AnnounceLabel(stringResource(Res.string.dev_ann_title_hint))
            Spacer(Modifier.height(4.dp))
            AnnounceLineField(title, { if (it.length <= 80) title = it }, true, 44.dp)
            Spacer(Modifier.height(18.dp))
            AnnounceLabel(stringResource(Res.string.dev_ann_body_hint))
            Spacer(Modifier.height(4.dp))
            AnnounceLineField(body, { if (it.length <= 500) body = it }, false, 84.dp)
            Spacer(Modifier.height(18.dp))
            AnnounceLabel(stringResource(Res.string.dev_ann_image_hint))
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    AnnounceLineField(imageUrl, onImageUrlChange, true, 44.dp, underline = false)
                }
                Spacer(Modifier.width(12.dp))
                if (imageUrl.isNotBlank()) {
                    AsyncImage(
                        model = imageUrl, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)),
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(Cyan)
                        .clickable { onPickImage() }.padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        stringResource(Res.string.dev_ann_upload),
                        color = Color(0xFF04272E),
                        fontSize = 14.sp, fontFamily = WorkSans, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.14f)))
            if (imageUrl.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(Res.string.dev_ann_remove_image),
                    color = SettingsText2, fontSize = 13.sp, fontFamily = WorkSans,
                    modifier = Modifier.clip(CircleShape).clickable { onImageUrlChange("") }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(24.dp))
            Box(
                Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(50))
                    .background(if (ready) Cyan else Cyan.copy(alpha = 0.35f))
                    .clickable(enabled = ready) { onSend(title, body, imageUrl) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(Res.string.dev_ann_send),
                    color = Color(0xFF04272E),
                    fontSize = 15.sp, fontFamily = WorkSans, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun AnnounceLabel(text: String) {
    Text(text, color = SettingsText2, fontSize = 12.sp, fontFamily = WorkSans)
}

@Composable
private fun AnnounceLineField(
    value: String,
    onValueChange: (String) -> Unit,
    singleLine: Boolean,
    minHeight: androidx.compose.ui.unit.Dp,
    underline: Boolean = true,
) {
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().heightIn(min = minHeight), contentAlignment = Alignment.CenterStart) {
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                textStyle = androidx.compose.ui.text.TextStyle(
                    color = SettingsText, fontSize = 15.sp, fontFamily = WorkSans,
                ),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Cyan),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (underline) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.14f)))
        }
    }
}
