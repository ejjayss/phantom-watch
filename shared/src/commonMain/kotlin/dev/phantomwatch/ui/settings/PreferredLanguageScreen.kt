package dev.phantomwatch.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.data.Languages
import dev.phantomwatch.data.SettingsKeys
import dev.phantomwatch.data.initialLanguageOrder
import dev.phantomwatch.data.localeLanguageIndex
import dev.phantomwatch.data.packLanguageOrder
import dev.phantomwatch.data.regionLanguageIndex
import dev.phantomwatch.res.Res
import dev.phantomwatch.res.history_removed
import dev.phantomwatch.res.history_undo
import dev.phantomwatch.res.ic_check
import dev.phantomwatch.res.you_add_language
import dev.phantomwatch.res.you_lang_default
import dev.phantomwatch.res.you_sources_language
import dev.phantomwatch.res.you_sources_language_audio
import dev.phantomwatch.res.you_sources_language_subtitle
import dev.phantomwatch.ui.Cyan
import dev.phantomwatch.ui.PlatformBackHandler
import dev.phantomwatch.ui.Slate100
import dev.phantomwatch.ui.SurfaceColor
import dev.phantomwatch.ui.deviceCountry
import dev.phantomwatch.ui.deviceLanguageTag
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.math.abs

private const val KIND_SUBTITLE = 0
private const val KIND_AUDIO = 1
private const val MAX_LANGS = 6

@Composable
internal fun PreferredLanguageScreen(
    state: Map<String, Int>,
    gutter: Dp,
    onBack: () -> Unit,
    onValue: (String, Int) -> Unit,
) {
    var addKind by rememberSaveable { mutableIntStateOf(-1) }
    PlatformBackHandler(enabled = addKind >= 0) { addKind = -1 }
    val regionHint = regionLanguageIndex(deviceCountry().code)
    val localeHint = localeLanguageIndex(deviceLanguageTag())
    val subOrder = remember {
        mutableStateListOf<Int>().apply {
            addAll(
                initialLanguageOrder(
                    state[SettingsKeys.SOURCE_SUB_LANGS] ?: 0,
                    state[SettingsKeys.SOURCE_SUB_LANG] ?: 0,
                    regionHint,
                    localeHint,
                ),
            )
        }
    }
    val audioOrder = remember {
        mutableStateListOf<Int>().apply {
            addAll(
                initialLanguageOrder(
                    state[SettingsKeys.SOURCE_AUDIO_LANGS] ?: 0,
                    state[SettingsKeys.SOURCE_AUDIO_LANG] ?: 0,
                    regionHint,
                    localeHint,
                ),
            )
        }
    }

    fun writeOrder(kind: Int, order: List<Int>) {
        val langsKey = if (kind == KIND_SUBTITLE) SettingsKeys.SOURCE_SUB_LANGS else SettingsKeys.SOURCE_AUDIO_LANGS
        val primaryKey = if (kind == KIND_SUBTITLE) SettingsKeys.SOURCE_SUB_LANG else SettingsKeys.SOURCE_AUDIO_LANG
        onValue(langsKey, packLanguageOrder(order))
        onValue(primaryKey, order.firstOrNull() ?: 0)
    }

    fun toggleLanguage(kind: Int, lang: Int) {
        if (lang == 0) return
        val order = if (kind == KIND_SUBTITLE) subOrder else audioOrder
        if (lang in order) order.remove(lang) else if (order.size < MAX_LANGS) order.add(lang)
        writeOrder(kind, order.toList())
    }

    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val undoLabel = stringResource(Res.string.history_undo)

    fun deleteLanguage(kind: Int, lang: Int, at: Int, msg: String) {
        val order = if (kind == KIND_SUBTITLE) subOrder else audioOrder
        val index = order.indexOf(lang).takeIf { it >= 0 } ?: at
        if (index < 0) return
        order.removeAt(index)
        writeOrder(kind, order.toList())
        scope.launch {
            snackbarHost.currentSnackbarData?.dismiss()
            val done = snackbarHost.showSnackbar(
                message = msg,
                actionLabel = undoLabel,
                duration = SnackbarDuration.Short,
            )
            if (done == SnackbarResult.ActionPerformed && lang !in order && order.size < MAX_LANGS) {
                order.add(index.coerceIn(0, order.size), lang)
                writeOrder(kind, order.toList())
            }
        }
    }

    if (addKind >= 0) {
        val kind = addKind
        LanguagePickerScreen(
            title = stringResource(Res.string.you_add_language),
            current = if (kind == KIND_SUBTITLE) subOrder else audioOrder,
            gutter = gutter,
            onBack = { addKind = -1 },
            onToggle = { toggleLanguage(kind, it) },
        )
        return
    }

    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
        val subN = subOrder.size

        fun langAt(i: Int): Pair<Int, Int>? {
            if (i in 2 until 2 + subN) return KIND_SUBTITLE to subOrder[i - 2]
            val audioStart = 4 + subN
            if (i in audioStart until audioStart + audioOrder.size) return KIND_AUDIO to audioOrder[i - audioStart]
            return null
        }
        val (fromKind, fromLang) = langAt(from.index) ?: return@rememberReorderableLazyListState
        val (toKind, toLang) = langAt(to.index) ?: return@rememberReorderableLazyListState
        if (fromKind != toKind) return@rememberReorderableLazyListState
        val order = if (fromKind == KIND_SUBTITLE) subOrder else audioOrder
        val fi = order.indexOf(fromLang)
        val ti = order.indexOf(toLang)
        if (fi < 0 || ti < 0) return@rememberReorderableLazyListState
        order.add(ti, order.removeAt(fi))
        writeOrder(fromKind, order.toList())
        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }

    Box(Modifier.fillMaxSize()) {
        // one list for whole page: every language shows by default and page scrolls, no inner crop box
        LazyColumn(
            state = listState,
            modifier = Modifier.align(Alignment.TopCenter).widthIn(max = SettingsContentMax).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 96.dp),
        ) {
            item("header") {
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
            }
            item("sub-label") {
                SettingsSectionLabel(
                    stringResource(Res.string.you_sources_language_subtitle),
                    Modifier.padding(start = gutter, end = gutter, top = 12.dp, bottom = 8.dp),
                )
            }
            items(subOrder, key = { "s-$it" }) { lang ->
                ReorderableItem(reorderableState, key = "s-$lang", modifier = Modifier.animateItem()) { dragging ->
                    LanguageRow(
                        lang = lang,
                        dragging = dragging,
                        gutter = gutter,
                        handleModifier = Modifier.draggableHandle(
                            onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                            onDragStopped = { haptic.performHapticFeedback(HapticFeedbackType.GestureEnd) },
                        ),
                        onDelete = { msg -> deleteLanguage(KIND_SUBTITLE, lang, subOrder.indexOf(lang), msg) },
                    )
                }
            }
            item("sub-add") {
                Column(Modifier.padding(horizontal = gutter)) {
                    Spacer(Modifier.height(12.dp))
                    AddLanguageButton { addKind = KIND_SUBTITLE }
                }
            }
            item("audio-label") {
                SettingsSectionLabel(
                    stringResource(Res.string.you_sources_language_audio),
                    Modifier.padding(start = gutter, end = gutter, top = 24.dp, bottom = 8.dp),
                )
            }
            items(audioOrder, key = { "a-$it" }) { lang ->
                ReorderableItem(reorderableState, key = "a-$lang", modifier = Modifier.animateItem()) { dragging ->
                    LanguageRow(
                        lang = lang,
                        dragging = dragging,
                        gutter = gutter,
                        handleModifier = Modifier.draggableHandle(
                            onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                            onDragStopped = { haptic.performHapticFeedback(HapticFeedbackType.GestureEnd) },
                        ),
                        onDelete = { msg -> deleteLanguage(KIND_AUDIO, lang, audioOrder.indexOf(lang), msg) },
                    )
                }
            }
            item("audio-add") {
                Column(Modifier.padding(horizontal = gutter)) {
                    Spacer(Modifier.height(12.dp))
                    AddLanguageButton { addKind = KIND_AUDIO }
                }
            }
        }
        SnackbarHost(
            snackbarHost,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp),
        ) {
            Snackbar(snackbarData = it, containerColor = SurfaceColor, contentColor = Slate100, actionColor = Cyan)
        }
    }
}

@Composable
private fun LanguageRow(
    lang: Int,
    dragging: Boolean,
    gutter: Dp,
    handleModifier: Modifier,
    onDelete: (String) -> Unit,
) {
    val elevation by animateDpAsState(if (dragging) 6.dp else 0.dp, label = "lang-elevation")
    val removedMsg = stringResource(Res.string.history_removed, stringResource(Languages.label(lang)))
    Box(Modifier.padding(horizontal = gutter, vertical = 4.dp)) {
        SwipeDeleteRow(
            enabled = lang != 0,
            onDelete = { onDelete(removedMsg) },
        ) {
            Surface(
                shadowElevation = elevation,
                color = SettingsSurface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(Languages.label(lang)),
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                        color = SettingsText,
                        modifier = Modifier.weight(1f),
                    )
                    if (lang == 0) {
                        DefaultPill()
                        Spacer(Modifier.width(8.dp))
                    }
                    Box(handleModifier.size(44.dp), contentAlignment = Alignment.Center) {
                        DragHandle()
                    }
                }
            }
        }
    }
}

// either direction, capped drag so row sticks at edge, springs back under threshold like history cards
@Composable
private fun SwipeDeleteRow(
    enabled: Boolean,
    onDelete: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        content()
        return
    }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val maxPx = with(LocalDensity.current) { 150.dp.toPx() }
    val threshold = maxPx * 0.45f
    val drag = rememberDraggableState { dx ->
        scope.launch {
            offset.snapTo((offset.value + dx).coerceIn(-maxPx, maxPx))
        }
    }
    Box {
        Box(
            Modifier.graphicsLayer {
                translationX = offset.value
                alpha = 1f - (abs(offset.value) / maxPx).coerceIn(0f, 1f) * 0.55f
            }.draggable(
                orientation = Orientation.Horizontal,
                state = drag,
                onDragStopped = {
                    if (abs(offset.value) >= threshold) {
                        onDelete()
                        scope.launch { offset.snapTo(0f) }
                    } else {
                        scope.launch { offset.animateTo(0f) }
                    }
                },
            ),
        ) {
            content()
        }
    }
}

@Composable
private fun AddLanguageButton(onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(48.dp)
            .drawBehind {
                drawRoundRect(
                    color = SettingsAccent.copy(alpha = 0.55f),
                    cornerRadius = CornerRadius(size.height / 2, size.height / 2),
                    topLeft = Offset(1f, 1f),
                    size = androidx.compose.ui.geometry.Size(size.width - 2f, size.height - 2f),
                    style = Stroke(
                        width = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f),
                    ),
                )
            }
            .clip(RoundedCornerShape(50))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(14.dp)) {
                val sw = 2.dp.toPx()
                drawLine(
                    SettingsAccent,
                    Offset(size.width / 2, 0f),
                    Offset(size.width / 2, size.height),
                    sw,
                    StrokeCap.Round,
                )
                drawLine(
                    SettingsAccent,
                    Offset(0f, size.height / 2),
                    Offset(size.width, size.height / 2),
                    sw,
                    StrokeCap.Round,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(Res.string.you_add_language),
                color = SettingsAccent,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun LanguagePickerScreen(
    title: String,
    current: List<Int>,
    gutter: Dp,
    onBack: () -> Unit,
    onToggle: (Int) -> Unit,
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
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = SettingsText,
                )
            }
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(top = 12.dp, bottom = SettingsNavClearance),
            ) {
                itemsIndexed(Languages.codes) { index, _ ->
                    val picked = index in current
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(role = Role.Checkbox, onClick = { onToggle(index) })
                            .heightIn(min = 52.dp)
                            .padding(horizontal = gutter, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(Languages.label(index)),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                            color = if (picked) SettingsAccent else SettingsText,
                            modifier = Modifier.weight(1f),
                        )
                        if (picked) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_check),
                                contentDescription = null,
                                tint = SettingsAccent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DefaultPill() {
    Surface(
        color = SettingsAccent.copy(alpha = 0.16f),
        shape = RoundedCornerShape(50),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_check),
                contentDescription = null,
                tint = SettingsAccent,
                modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                stringResource(Res.string.you_lang_default),
                color = SettingsAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
internal fun DragHandle() {
    Canvas(Modifier.size(18.dp)) {
        val dx = size.width * 0.32f
        val dy = size.height * 0.28f
        val radius = size.width * 0.09f
        listOf(dy, size.height / 2f, size.height - dy).forEach { cy ->
            drawCircle(SettingsText3, radius, Offset(dx, cy))
            drawCircle(SettingsText3, radius, Offset(size.width - dx, cy))
        }
    }
}
