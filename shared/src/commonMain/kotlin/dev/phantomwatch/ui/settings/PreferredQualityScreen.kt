package dev.phantomwatch.ui.settings

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.data.SettingsKeys
import dev.phantomwatch.data.defaultQualityOrder
import dev.phantomwatch.data.initialQualityOrder
import dev.phantomwatch.data.packQualityOrder
import dev.phantomwatch.res.Res
import dev.phantomwatch.res.ic_row_refresh
import dev.phantomwatch.res.you_sources_quality
import dev.phantomwatch.res.you_sources_quality_1080
import dev.phantomwatch.res.you_sources_quality_1080_name
import dev.phantomwatch.res.you_sources_quality_1440
import dev.phantomwatch.res.you_sources_quality_1440_name
import dev.phantomwatch.res.you_sources_quality_2160
import dev.phantomwatch.res.you_sources_quality_2160_name
import dev.phantomwatch.res.you_sources_quality_720
import dev.phantomwatch.res.you_sources_quality_720_name
import dev.phantomwatch.res.you_sources_quality_auto
import dev.phantomwatch.res.you_sources_quality_reset
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
internal fun PreferredQualityScreen(
    state: Map<String, Int>,
    gutter: Dp,
    onBack: () -> Unit,
    onValue: (String, Int) -> Unit,
) {
    val order = remember {
        mutableStateListOf<Int>().apply {
            addAll(initialQualityOrder(state[SettingsKeys.SOURCE_QUALITY] ?: 0))
        }
    }
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
        val fi = from.index - 1
        val ti = to.index - 1
        if (fi !in order.indices || ti !in order.indices) return@rememberReorderableLazyListState
        order.add(ti, order.removeAt(fi))
        onValue(SettingsKeys.SOURCE_QUALITY, packQualityOrder(order.toList()))
        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }

    fun resetOrder() {
        order.clear()
        order.addAll(defaultQualityOrder)
        onValue(SettingsKeys.SOURCE_QUALITY, packQualityOrder(defaultQualityOrder))
        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.align(Alignment.TopCenter).widthIn(max = SettingsContentMax).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = SettingsNavClearance),
        ) {
            item("header") {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 8.dp, end = gutter),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BackButton(onBack)
                    Spacer(Modifier.width(2.dp))
                    Text(
                        stringResource(Res.string.you_sources_quality),
                        style = MaterialTheme.typography.headlineSmall,
                        color = SettingsText,
                    )
                    Spacer(Modifier.weight(1f))
                    if (order.toList() != defaultQualityOrder) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape)
                                .clickable(role = Role.Button, onClick = ::resetOrder),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_row_refresh),
                                contentDescription = stringResource(Res.string.you_sources_quality_reset),
                                tint = SettingsText2,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
            items(order, key = { "q-$it" }) { id ->
                ReorderableItem(reorderableState, key = "q-$id", modifier = Modifier.animateItem()) { dragging ->
                    QualityRow(
                        id = id,
                        dragging = dragging,
                        gutter = gutter,
                        handleModifier = Modifier.draggableHandle(
                            onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                            onDragStopped = { haptic.performHapticFeedback(HapticFeedbackType.GestureEnd) },
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun QualityRow(
    id: Int,
    dragging: Boolean,
    gutter: Dp,
    handleModifier: Modifier,
) {
    val elevation by animateDpAsState(if (dragging) 6.dp else 0.dp, label = "quality-elevation")
    Box(Modifier.padding(horizontal = gutter, vertical = 4.dp)) {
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
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        qualityLabel(id),
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                        color = SettingsText,
                    )
                    qualityName(id)?.let { name ->
                        Spacer(Modifier.width(10.dp))
                        Text(
                            name,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                            color = SettingsAccent,
                        )
                    }
                }
                Box(handleModifier.size(44.dp), contentAlignment = Alignment.Center) {
                    DragHandle()
                }
            }
        }
    }
}

@Composable
private fun qualityLabel(id: Int): String = when (id) {
    0 -> stringResource(Res.string.you_sources_quality_auto)
    1 -> stringResource(Res.string.you_sources_quality_720)
    2 -> stringResource(Res.string.you_sources_quality_1080)
    3 -> stringResource(Res.string.you_sources_quality_1440)
    else -> stringResource(Res.string.you_sources_quality_2160)
}

@Composable
private fun qualityName(id: Int): String? = when (id) {
    1 -> stringResource(Res.string.you_sources_quality_720_name)
    2 -> stringResource(Res.string.you_sources_quality_1080_name)
    3 -> stringResource(Res.string.you_sources_quality_1440_name)
    4 -> stringResource(Res.string.you_sources_quality_2160_name)
    else -> null
}
