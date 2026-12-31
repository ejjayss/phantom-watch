package dev.phantomwatch.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.R
import dev.phantomwatch.core.AppLog
import kotlinx.coroutines.delay

@Composable
internal fun LogsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var lines by remember { mutableStateOf(AppLog.snapshot()) }
    var query by rememberSaveable { mutableStateOf("") }
    val visible = remember(lines, query) {
        val q = query.trim()
        if (q.isEmpty()) lines.mapIndexed { i, line -> i to line }
        else lines.mapIndexed { i, line -> i to line }.filter { it.second.contains(q, ignoreCase = true) }
    }
    val listState = rememberLazyListState()
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) {
        while (true) {
            lines = AppLog.snapshot()
            delay(400)
        }
    }
    LaunchedEffect(visible.size, query) {
        if (visible.isNotEmpty() && query.isBlank()) listState.scrollToItem(visible.lastIndex)
    }
    Box(
        Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.fillMaxHeight().widthIn(max = 760.dp).fillMaxWidth()) {
            LogsTopBar(visible.size, onBack)
            LogsSearch(query) { query = it }
            LogsBody(visible, listState, Modifier.fillMaxWidth().weight(1f))
            LogsFooter(
                onClear = {
                    AppLog.clear()
                    lines = emptyList()
                    Toast.makeText(ctx, R.string.logs_cleared, Toast.LENGTH_SHORT).show()
                },
                onCopy = {
                    clip.setText(AnnotatedString(visible.joinToString("\n") { it.second }))
                    Toast.makeText(ctx, R.string.logs_copied, Toast.LENGTH_SHORT).show()
                },
            )
        }
    }
}

@Composable
internal fun LogsViewerScreen(lines: List<String>, title: String, onBack: () -> Unit) {
    val clip = LocalClipboardManager.current
    val ctx = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val visible = remember(lines, query) {
        val q = query.trim()
        if (q.isEmpty()) lines.mapIndexed { i, line -> i to line }
        else lines.mapIndexed { i, line -> i to line }.filter { it.second.contains(q, ignoreCase = true) }
    }
    val listState = rememberLazyListState()
    BackHandler(onBack = onBack)
    LaunchedEffect(visible.size, query) {
        if (visible.isNotEmpty() && query.isBlank()) listState.scrollToItem(visible.lastIndex)
    }
    Box(
        Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.fillMaxHeight().widthIn(max = 760.dp).fillMaxWidth()) {
            LogsTopBar(visible.size, onBack, title)
            LogsSearch(query) { query = it }
            LogsBody(visible, listState, Modifier.fillMaxWidth().weight(1f))
            LogsFooter(
                onClear = null,
                onCopy = {
                    clip.setText(AnnotatedString(visible.joinToString("\n") { it.second }))
                    Toast.makeText(ctx, R.string.logs_copied, Toast.LENGTH_SHORT).show()
                },
            )
        }
    }
}

@Composable
private fun LogsBody(lines: List<Pair<Int, String>>, state: LazyListState, modifier: Modifier) {
    if (lines.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.logs_empty), color = Slate500, fontSize = 14.sp, fontFamily = WorkSans)
        }
        return
    }
    LazyColumn(
        state = state,
        modifier = modifier,
        contentPadding = PaddingValues(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
    ) {
        itemsIndexed(lines) { _, item -> LogLine(item.first, item.second) }
    }
}

@Composable
private fun LogLine(index: Int, line: String) {
    val split = line.indexOf(' ')
    val timed = split == 12 && line[2] == ':' && line[5] == ':'
    val msg = if (timed) line.substring(split + 1) else line
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            (index + 1).toString(),
            color = Slate500,
            fontSize = 10.sp,
            lineHeight = 16.sp,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(24.dp).alignByBaseline(),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            msg,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = WorkSans,
            color = Slate200,
            lineHeight = 16.sp,
            modifier = Modifier.weight(1f).alignByBaseline(),
        )
    }
}

@Composable
private fun LogsFooter(onClear: (() -> Unit)?, onCopy: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onClear != null) {
            TextButton(onClick = onClear) {
                Text(stringResource(R.string.approot_logs_clear), color = Slate300, fontFamily = WorkSans)
            }
        }
        TextButton(onClick = onCopy) {
            Text(stringResource(R.string.approot_logs_copy), color = Cyan, fontFamily = WorkSans)
        }
    }
}

@Composable
private fun LogsTopBar(count: Int, onBack: () -> Unit, title: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_back),
                contentDescription = stringResource(R.string.common_back),
                tint = Slate200,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.size(4.dp))
        Text(
            title ?: stringResource(R.string.you_about_logs),
            color = Slate100,
            fontSize = 20.sp,
            fontFamily = WorkSans,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Text(count.toString(), color = Slate500, fontSize = 12.sp, fontFamily = WorkSans)
    }
}

@Composable
private fun LogsSearch(query: String, onQuery: (String) -> Unit) {
    val textStyle = TextStyle(color = Color.White, fontSize = 15.sp, fontFamily = WorkSans)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.fillMaxWidth().height(48.dp).clip(CircleShape)
                .background(SurfaceColor).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                modifier = Modifier.weight(1f),
                textStyle = textStyle,
                singleLine = true,
                cursorBrush = SolidColor(Cyan),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text(stringResource(R.string.logs_search), color = Color(0xFF939392), fontSize = 15.sp, fontFamily = WorkSans)
                    }
                    inner()
                },
            )
        }
    }
}
