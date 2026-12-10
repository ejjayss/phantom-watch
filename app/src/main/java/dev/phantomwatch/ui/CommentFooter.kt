package dev.phantomwatch.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.R
import dev.phantomwatch.player.ReactionPill
import dev.phantomwatch.social.Social
import java.util.Locale

internal fun compactCount(value: Int): String = when {
    value < 1000 -> value.toString()
    value < 100000 -> String.format(Locale.US, "%.1fK", value / 1000f)
    else -> "${value / 1000}K"
}

@Composable
internal fun CommentFooter(
    c: Social.Comment,
    onReply: (Social.Comment) -> Unit,
    onVote: (Social.Comment, Int) -> Unit,
    showShare: Boolean = true,
) {
    val ctx = LocalContext.current
    val comingSoon = stringResource(R.string.comments_coming_soon)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.comments_reply), color = MetaInk, fontSize = 12.sp,
            fontFamily = WorkSans, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(6.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onReply(c) }
                .padding(horizontal = 2.dp, vertical = 6.dp).offset(x = (-2).dp),
        )
        if (c.reactions.isNotEmpty()) {
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.width((18 + (c.reactions.size - 1) * 11).dp).height(24.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                c.reactions.forEachIndexed { index, reaction ->
                    val face = ReactionFiles.getOrNull(reaction - Social.REACTION)
                    if (face != null) {
                        Box(
                            Modifier.offset(x = (index * 11).dp).size(18.dp).clip(CircleShape)
                                .clickable { onVote(c, reaction) },
                            contentAlignment = Alignment.Center,
                        ) {
                            ReactionArt(face, 18.dp, static = true, disc = SheetBg)
                        }
                    }
                }
            }
        }
        if (c.likes > 0) {
            Spacer(Modifier.width(if (c.reactions.isNotEmpty()) 4.dp else 8.dp))
            Text(compactCount(c.likes), color = MetaInk, fontSize = 12.sp, fontFamily = WorkSans)
        }
        Spacer(Modifier.weight(1f))
        ReactionButton(c, onVote)
        if (showShare) {
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.size(24.dp).clip(CircleShape)
                    .clickable { Toast.makeText(ctx, comingSoon, Toast.LENGTH_SHORT).show() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_share),
                    contentDescription = stringResource(R.string.comments_share),
                    tint = MetaInk, modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
internal fun ReactionButton(
    c: Social.Comment,
    onVote: (Social.Comment, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pickerOpen by remember(c.id) { mutableStateOf(false) }
    var anchor by remember(c.id) { mutableStateOf<LayoutCoordinates?>(null) }
    Box(modifier) {
        Box(
            Modifier.size(24.dp).clip(CircleShape)
                .onGloballyPositioned { anchor = it }
                .clickable {
                    if (c.reaction >= Social.REACTION) onVote(c, c.reaction) else pickerOpen = true
                },
            contentAlignment = Alignment.Center,
        ) {
            val face = ReactionFiles.getOrNull(c.reaction - Social.REACTION)
            if (face != null) {
                ReactionArt(face, 22.dp, static = true)
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_react),
                    contentDescription = stringResource(R.string.comments_react),
                    tint = if (c.reaction > 0) BodyInk else MetaInk,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        val rect = anchor?.boundsInWindow()
        if (pickerOpen && rect != null) {
            ReactionPill(
                anchor = rect,
                hover = null,
                onLayout = {},
                onPick = { index ->
                    pickerOpen = false
                    onVote(c, Social.reactionValue(index))
                },
                onDismiss = { pickerOpen = false },
            )
        }
    }
}
