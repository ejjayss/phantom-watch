package dev.phantomwatch.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.phantomwatch.R
import dev.phantomwatch.social.InboxItem
import dev.phantomwatch.social.Social
import dev.phantomwatch.social.fetchNotifications
import dev.phantomwatch.social.markAllNotificationsRead
import dev.phantomwatch.social.markNotificationRead
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun InboxScreen(onClose: () -> Unit, onOpen: (InboxItem) -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<InboxItem>?>(null) }
    val list = items
    val hasUnread = list?.any { !it.read } == true

    BackHandler { onClose() }
    LaunchedEffect(Unit) {
        items = withContext(Dispatchers.IO) { Social.fetchNotifications() }
    }

    Column(
        Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        InboxHeader(hasUnread, onClose) {
            scope.launch(Dispatchers.IO) { Social.markAllNotificationsRead() }
            items = items?.map { it.copy(read = true) }
        }
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Cyan, modifier = Modifier.size(32.dp))
            }
            list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.offset(y = (-48).dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SkullHero(220.dp, asset = "animated/skull_notifications_empty.json")
                    Text(
                        stringResource(R.string.inbox_empty_title),
                        color = Slate400, fontSize = 17.sp, fontFamily = Lilita,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Text(
                        stringResource(R.string.inbox_empty_body),
                        color = Slate500, fontSize = 12.sp, fontFamily = WorkSans,
                        modifier = Modifier.padding(top = 6.dp, start = 32.dp, end = 32.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { item ->
                    InboxRow(item) {
                        scope.launch(Dispatchers.IO) { Social.markNotificationRead(item.id) }
                        onOpen(item)
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxHeader(hasUnread: Boolean, onClose: () -> Unit, onMarkAll: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).clickable { onClose() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_chevron_down),
                contentDescription = stringResource(R.string.inbox_title),
                tint = BodyInk,
                modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = 90f },
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(R.string.inbox_title),
            color = BodyInk, fontSize = 20.sp, fontFamily = WorkSans, fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
        if (hasUnread) {
            Text(
                stringResource(R.string.inbox_mark_all),
                color = Cyan, fontSize = 13.sp, fontFamily = WorkSans, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(CircleShape).clickable { onMarkAll() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun InboxRow(item: InboxItem, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen() }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        InboxAvatar(item.avatarKey, item.title)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title, color = BodyInk, fontSize = 15.sp, fontFamily = WorkSans,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
            )
            Text(
                item.body, color = NameInk, fontSize = 13.sp, fontFamily = WorkSans,
                maxLines = 2,
            )
            val ago = Social.ago(item.at)
            val kindLabel = stringResource(
                if (item.kind == "mention") R.string.inbox_kind_mention else R.string.inbox_kind_reply,
            )
            Text(
                if (ago.isNotEmpty()) "$kindLabel · $ago" else kindLabel,
                color = MetaInk, fontSize = 11.sp, fontFamily = WorkSans,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (!item.read) {
            Box(
                Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(Cyan),
            )
        }
    }
}

@Composable
private fun InboxAvatar(key: String?, name: String) {
    val ctx = LocalContext.current
    val bmp = remember(key) { key?.let { avatarBitmap(ctx, it) } }
    when {
        bmp != null -> Image(bmp, null, Modifier.size(40.dp))
        key != null && key.contains('/') -> AsyncImage(
            model = Social.imageUrl(key),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(40.dp).clip(CircleShape),
        )
        else -> Box(
            Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.trimStart('@').firstOrNull()?.uppercase() ?: "?",
                color = Slate300, fontSize = 15.sp, fontFamily = WorkSans, fontWeight = FontWeight.Medium,
            )
        }
    }
}
