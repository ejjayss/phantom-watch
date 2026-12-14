package dev.phantomwatch.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.phantomwatch.res.drawable.phantom_logo
import dev.phantomwatch.res.string.common_cancel
import dev.phantomwatch.res.string.exit_body
import dev.phantomwatch.res.string.exit_confirm
import dev.phantomwatch.res.string.exit_title
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun ExitDialog(onCancel: () -> Unit, onExit: () -> Unit) = ConfirmDialog(
    title = stringResource(Res.string.exit_title),
    body = stringResource(Res.string.exit_body),
    cancel = stringResource(Res.string.common_cancel),
    confirm = stringResource(Res.string.exit_confirm),
    onCancel = onCancel,
    onConfirm = onExit,
    icon = painterResource(Res.drawable.phantom_logo),
)

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    cancel: String,
    confirm: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    icon: Painter? = null,
    iconTint: Color? = null,
    accent: Color? = null,
    bottomAligned: Boolean = false,
) = ModalDialogImpl(title, body, confirm, onConfirm, cancel, onCancel, icon, iconTint = iconTint, accent = accent, bottomAligned = bottomAligned)

@Composable
fun InfoDialog(
    title: String,
    body: String,
    confirm: String,
    onConfirm: () -> Unit,
    icon: Painter? = null,
    iconSize: Dp = 64.dp,
    iconTint: Color? = null,
    iconOverhangFraction: Float = DEFAULT_ICON_OVERHANG_FRACTION,
    accent: Color? = null,
    bottomAligned: Boolean = false,
) = ModalDialogImpl(
    title, body, confirm, onConfirm,
    icon = icon, iconSize = iconSize, iconTint = iconTint, iconOverhangFraction = iconOverhangFraction, accent = accent, bottomAligned = bottomAligned,
)

private const val DEFAULT_ICON_OVERHANG_FRACTION = 0.714f

@Composable
private fun ModalDialogImpl(
    title: String,
    body: String,
    confirm: String,
    onConfirm: () -> Unit,
    cancel: String? = null,
    onCancel: (() -> Unit)? = null,
    icon: Painter? = null,
    iconSize: Dp = 64.dp,
    iconTint: Color? = null,
    iconOverhangFraction: Float = DEFAULT_ICON_OVERHANG_FRACTION,
    accent: Color? = null,
    bottomAligned: Boolean = false,
) {
    val shape = RoundedCornerShape(26.dp)
    val overhang = iconSize * iconOverhangFraction
    Dialog(onDismissRequest = onCancel ?: onConfirm, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                .then(if (bottomAligned) Modifier.navigationBarsPadding() else Modifier)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { (onCancel ?: onConfirm)() },
            contentAlignment = if (bottomAligned) Alignment.BottomCenter else Alignment.Center,
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.width(minOf(maxWidth * 0.78f, 380.dp)).padding(top = if (icon !=
                    null) overhang else 0.dp, bottom = if (bottomAligned) 24.dp else 0.dp)) {
                    Column(
                        Modifier.fillMaxWidth().clip(shape).background(SurfaceColor)
                            .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            .padding(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            title, color = Slate100, fontFamily = WorkSans,
                            fontWeight = FontWeight.Bold, fontSize = 19.sp, textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            body, color = Slate400, fontFamily = WorkSans, fontSize = 14.sp,
                            lineHeight = 20.sp, textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(22.dp))
                        if (cancel != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Pill(cancel, Modifier.weight(1f), Color.White.copy(alpha = 0.10f), Color.White, FontWeight.SemiBold, onCancel ?: onConfirm)
                                Pill(confirm, Modifier.weight(1f), accent ?: Color.White, Color.Black, FontWeight.Bold, onConfirm)
                            }
                        } else {
                            Pill(confirm, Modifier.fillMaxWidth().padding(horizontal = 28.dp), accent ?: Color.White, Color.Black, FontWeight.Bold, onConfirm)
                        }
                    }
                    if (icon != null) {
                        Image(
                            icon, contentDescription = null,
                            colorFilter = iconTint?.let { ColorFilter.tint(it) },
                            modifier = Modifier.align(Alignment.TopCenter).offset(y = -overhang).size(iconSize),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Pill(text: String, modifier: Modifier, bg: Color, fg: Color, weight: FontWeight, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "pillPress")
    Box(
        modifier.height(44.dp)
            .graphicsLayer { scaleX = scale
                scaleY = scale }
            .clip(RoundedCornerShape(22.dp)).background(bg)
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontFamily = WorkSans, fontWeight = weight, fontSize = 15.sp)
    }
}
