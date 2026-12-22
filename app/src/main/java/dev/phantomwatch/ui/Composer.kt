package dev.phantomwatch.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.R
import dev.phantomwatch.di.LocalAppContainer

internal data class ComposerField(
    val text: TextFieldValue,
    val onChange: (TextFieldValue) -> Unit,
    val sending: Boolean,
    val focus: FocusRequester,
)

internal data class ComposerUi(
    val error: String?,
    val replyTo: String?,
    val photo: ImageBitmap?,
    val onCamera: () -> Unit,
    val onRemovePhoto: () -> Unit,
    val onCancelReply: () -> Unit,
    val onSubmit: () -> Unit,
    val editing: Boolean = false,
    val onGallery: () -> Unit = {},
)

@Composable
internal fun Composer(field: ComposerField, ui: ComposerUi) {
    val ctx = LocalContext.current
    val social = LocalAppContainer.current.social
    val mine = remember { avatarBitmap(ctx, currentAvatarKey(social)) }
    Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(DividerInk))
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 8.dp, bottom = 8.dp)) {
            if (ui.editing) {
                ModeBanner(stringResource(R.string.comments_editing), ui.onCancelReply)
            } else {
                ui.replyTo?.let { ModeBanner(stringResource(R.string.comments_replying_to, it), ui.onCancelReply) }
            }
            ui.error?.let {
                Text(
                    it, color = Color(0xFFF87171), fontSize = 12.sp, fontFamily = WorkSans,
                    modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
                )
            }
            ui.photo?.let {
                Box(Modifier.padding(start = 44.dp, bottom = 8.dp)) {
                    Image(
                        bitmap = it, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)),
                    )
                    Box(
                        Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp).size(20.dp)
                            .clip(CircleShape).background(Color.Black.copy(alpha = 0.65f))
                            .clickable(onClick = ui.onRemovePhoto),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.comments_remove_photo),
                            tint = BodyInk, modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (mine != null) {
                    Image(bitmap = mine, contentDescription = null, modifier = Modifier.size(34.dp))
                } else {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)))
                }
                Spacer(Modifier.width(10.dp))
                InputPill(field, ui)
            }
        }
    }
}

private val ComposerTextStyle: TextStyle
    @Composable get() = TextStyle(
        color = BodyInk, fontSize = 15.sp, fontFamily = WorkSans, lineHeight = 20.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )

private class MentionTransformation(private val tag: String?) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (tag.isNullOrEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val start = text.indexOf(tag)
        if (start < 0) return TransformedText(text, OffsetMapping.Identity)
        return TransformedText(
            buildAnnotatedString {
                append(text)
                addStyle(SpanStyle(color = Cyan, fontWeight = FontWeight.SemiBold), start, start + tag.length)
            },
            OffsetMapping.Identity,
        )
    }
}

@Composable
private fun RowScope.InputPill(field: ComposerField, ui: ComposerUi) {
    val mention = ui.replyTo?.let { "@$it" }
    Row(
        Modifier.weight(1f).height(42.dp).clip(CircleShape)
            .background(ComposerBg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                field.focus.requestFocus()
            }
            .padding(start = 16.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = field.text,
            onValueChange = field.onChange,
            modifier = Modifier.weight(1f).focusRequester(field.focus),
            textStyle = ComposerTextStyle,
            cursorBrush = SolidColor(Cyan),
            visualTransformation = remember(mention) { MentionTransformation(mention) },
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { ui.onSubmit() }),
            decorationBox = { input ->
                Box {
                    if (field.text.text.isEmpty()) {
                        Text(
                            stringResource(R.string.comments_hint),
                            style = ComposerTextStyle.copy(color = MetaInk),
                        )
                    }
                    input()
                }
            },
        )
        ComposerAction(field, ui)
    }
}

@Composable
private fun ComposerAction(field: ComposerField, ui: ComposerUi) {
    Box(Modifier.width(98.dp), contentAlignment = Alignment.CenterEnd) {
        AnimatedContent(
            targetState = field.text.text.isNotBlank() || ui.photo != null,
            transitionSpec = {
                ContentTransform(
                    targetContentEnter = scaleIn(
                        spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.86f,
                    ) + fadeIn(tween(140)),
                    initialContentExit = scaleOut(tween(90), targetScale = 0.93f) + fadeOut(tween(90)),
                    sizeTransform = SizeTransform(clip = false),
                )
            },
            label = "composer-action",
        ) { typed ->
            if (typed) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).clickable(enabled = !field.sending) { ui.onSubmit() },
                    contentAlignment = Alignment.Center,
                ) {
                    SendIcon(contentDescription = stringResource(R.string.comments_post), tint = SendInk, size = 24.dp)
                }
            } else if (ui.editing) {
                Box(Modifier.size(36.dp))
            } else {
                ComposerTools(ui.onCamera, ui.onGallery)
            }
        }
    }
}

@Composable
private fun ComposerTools(onCamera: () -> Unit, onGallery: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(
            painter = painterResource(R.drawable.ic_camera),
            contentDescription = stringResource(R.string.comments_camera),
            tint = BodyInk, modifier = Modifier.size(24.dp).clickable(onClick = onCamera),
        )
        Icon(
            painter = painterResource(R.drawable.ic_image),
            contentDescription = stringResource(R.string.comments_photo),
            tint = BodyInk, modifier = Modifier.size(22.dp).clickable(onClick = onGallery),
        )
        val ctx = LocalContext.current
        Icon(
            painter = painterResource(R.drawable.ic_gif),
            contentDescription = stringResource(R.string.comments_react),
            tint = BodyInk, modifier = Modifier.size(24.dp).clickable { Toast.makeText(ctx, R.string.comments_coming_soon, Toast.LENGTH_SHORT).show() },
        )
    }
}

@Composable
private fun ModeBanner(label: String, onCancel: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, color = MetaInk, fontSize = 13.sp,
            fontFamily = WorkSans,
        )
        Spacer(Modifier.weight(1f))
        Text(
            stringResource(R.string.common_cancel), color = LinkInk, fontSize = 13.sp,
            fontFamily = WorkSans, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(onClick = onCancel).padding(horizontal = 4.dp),
        )
    }
}
