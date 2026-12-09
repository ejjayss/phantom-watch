package dev.phantomwatch.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.phantomwatch.R
import dev.phantomwatch.ui.CloseIcon
import dev.phantomwatch.ui.ReactionArt
import dev.phantomwatch.ui.ReactionFiles
import dev.phantomwatch.ui.Slate300
import dev.phantomwatch.ui.Slate400
import dev.phantomwatch.ui.WorkSans

private val ReactionsCardBg = Color(0xFF252728)

private data class Reactor(val name: String, val reaction: Int)

// prototype rows until reactions endpoint lands
private val PrototypeReactors = listOf(
    Reactor("You", 0),
    Reactor("Alex Rivera", 0),
    Reactor("Jamie Santos", 3),
    Reactor("Sam Reyes", 0),
    Reactor("Riley Cruz", 1),
    Reactor("Noor Ali", 3),
    Reactor("Ben Torres", 1),
)

@Composable
internal fun ReactionsSheet(onDismiss: () -> Unit) {
    var filter by rememberSaveable { mutableStateOf<Int?>(null) }
    val shown = PrototypeReactors.filter { filter == null || it.reaction == filter }
    val counts = PrototypeReactors.groupingBy { it.reaction }.eachCount().entries
        .sortedByDescending { it.value }
    val slide = remember { Animatable(80f) }
    LaunchedEffect(Unit) { slide.animateTo(0f, tween(280, easing = FastOutSlowInEasing)) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
            val cardH = minOf(360.dp, maxHeight * 0.75f)
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().widthIn(max = 360.dp)
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(ReactionsCardBg)
                    .height(cardH)
                    .graphicsLayer { translationY = slide.value.dp.toPx() },
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.player_reactions), color = Color.White,
                        fontSize = 20.sp, fontFamily = WorkSans, fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier.size(24.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))
                            .clickable { onDismiss() },
                        contentAlignment = Alignment.Center,
                    ) {
                        CloseIcon(contentDescription = stringResource(R.string.common_close), tint = Slate300, size = 12.dp)
                    }
                }
                val listState = rememberLazyListState()
                Box(Modifier.weight(1f)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 20.dp, top = 8.dp, bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        items(shown, key = { it.name }) { reactor ->
                            ReactorRow(reactor)
                        }
                    }
                    if (listState.canScrollBackward) {
                        Box(
                            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(22.dp)
                                .background(Brush.verticalGradient(listOf(ReactionsCardBg, ReactionsCardBg.copy(alpha = 0f)))),
                        )
                    }
                    if (listState.canScrollForward) {
                        Box(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(22.dp)
                                .background(Brush.verticalGradient(listOf(ReactionsCardBg.copy(alpha = 0f), ReactionsCardBg))),
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    Box(
                        Modifier.clip(CircleShape)
                            .background(if (filter == null) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable { filter = null }
                            .padding(horizontal = 12.dp, vertical = 3.dp),
                    ) {
                        Text(
                            stringResource(R.string.player_reactions_all),
                            color = if (filter == null) Color.White else Slate400,
                            fontSize = 13.sp, fontFamily = WorkSans, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    counts.forEach { (reaction, count) ->
                        Row(
                            Modifier.clip(CircleShape)
                                .background(if (filter == reaction) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                                .clickable { filter = reaction }
                                .padding(horizontal = 14.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ReactionArt(ReactionFiles[reaction], 22.dp, static = true)
                            Text(
                                count.toString(), color = Slate300, fontSize = 15.sp,
                                fontFamily = WorkSans, modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun ReactorRow(reactor: Reactor) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ReactorAvatar(reactor.name, 40.dp)
        Text(
            reactor.name, color = Color.White, fontSize = 17.sp, fontFamily = WorkSans,
            fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 14.dp),
        )
        ReactionArt(ReactionFiles[reactor.reaction], 40.dp, static = true)
    }
}

@Composable
private fun ReactorAvatar(name: String, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trimStart('@').firstOrNull()?.uppercase() ?: "?",
            color = Color.White, fontSize = (size.value * 0.38f).sp, fontFamily = WorkSans,
            fontWeight = FontWeight.Medium,
        )
    }
}
