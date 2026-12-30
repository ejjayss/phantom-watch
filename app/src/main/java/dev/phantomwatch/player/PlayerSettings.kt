package dev.phantomwatch.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.R
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.data.Dub
import dev.phantomwatch.data.Settings
import dev.phantomwatch.data.Sub
import dev.phantomwatch.subs.Subtitles
import dev.phantomwatch.ui.Cyan
import dev.phantomwatch.ui.Slate400
import dev.phantomwatch.ui.SurfaceColor
import dev.phantomwatch.ui.WorkSans
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

private const val CLOSE_MS = 150L

// "English · HiAnime" reads as just "English" here; the leg name is noise for a viewer
private fun dubLabel(l: String): String = l.substringBefore(" · ")

internal fun filterSubs(labels: List<String>, codes: List<String>): List<String> {
    if (codes.isEmpty()) return labels
    val kept = labels.filter { l -> Subtitles.langCodeFor(l)?.let { it in codes } == true }
    return kept.ifEmpty { labels }
}

// one pill telling the cut has captions, two codes head then total count
internal fun subBadge(subs: List<Sub>, enSubs: Boolean): String? {
    if (subs.isEmpty() && !enSubs) return null
    val codes = subs.mapNotNull { Subtitles.langCodeFor(it.label)?.uppercase() }.distinct()
    if (codes.isEmpty()) return "CC"
    val head = codes.take(2).joinToString(" ")
    return if (codes.size > 2) "CC · $head +${codes.size}" else "CC · $head"
}

class ProviderChoice(
    val name: String,
    val height: Int,
    val selected: Boolean,
    val onPick: () -> Unit,
)

internal fun providerChoices(
    formats: List<dev.phantomwatch.provider.VideoFormat>,
    currentUrl: String,
    onPick: (dev.phantomwatch.provider.VideoFormat) -> Unit,
): List<ProviderChoice> {
    val live = formats.filter { !dev.phantomwatch.provider.DeadHosts.blocked(it.url) }
    return live.groupBy { dev.phantomwatch.provider.Providers.providerName(it) }.map { (name, list) ->
        ProviderChoice(
            name = name,
            height = list.maxOfOrNull { it.height } ?: 0,
            selected = list.any { it.url == currentUrl },
            onPick = { onPick(list.first()) },
        )
    }
}

internal fun filterDubs(dubs: List<Dub>, langs: List<String>): List<Dub> {
    if (langs.isEmpty()) return dubs
    val want = langs.map { it.lowercase() }
    val base = dubs.filter { it.base }
    val rest = dubs.filter { !it.base }
    val kept = rest.filter { d ->
        val l = dubLabel(d.label).lowercase()
        want.any { w -> l == w || l.startsWith(w) }
    }
    return base + kept.ifEmpty { rest }
}

internal fun speedLabel(s: Float): String = if (s == s.toInt().toFloat()) "${s.toInt()}×" else "$s×"

@Composable
internal fun PlayerSettingsMenu(
    topPad: Dp,
    paneH: Dp? = null,
    qualities: List<Rung>,
    quality: Int,
    qualityNow: String?,
    onPickQuality: (Int) -> Unit,
    speed: Float,
    onPickSpeed: (Float) -> Unit,
    dubs: List<Dub>,
    current: String?,
    onPick: (Dub) -> Unit,
    onDismiss: () -> Unit,
    bottomPad: Dp = 0.dp,
    subs: List<String> = emptyList(),
    currentSub: String? = null,
    subsOff: Boolean = false,
    onPickSub: (String?) -> Unit = {},
    providers: List<ProviderChoice> = emptyList(),
) {
    var page by remember { mutableStateOf(0) }
    var shown by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val prefAudio = remember(ctx) { Settings.audioLangNames(ctx) }
    val shownDubs = remember(dubs, prefAudio) { filterDubs(dubs, prefAudio) }
    val prefSubs = remember(ctx) { Settings.subLangCodes(ctx) }
    val shownSubs = remember(subs, prefSubs) { filterSubs(subs, prefSubs) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { shown = true }

    fun close() {
        if (!shown) {
            onDismiss()
            return
        }
        shown = false
        scope.launch {
            delay(CLOSE_MS)
            onDismiss()
        }
    }
    val enter by animateFloatAsState(
        if (shown) 1f else 0f,
        tween(if (shown) 200 else CLOSE_MS.toInt(), easing = FastOutSlowInEasing),
    )
    val cfg = LocalConfiguration.current
    val phone = cfg.smallestScreenWidthDp < 600
    val floating = phone && cfg.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    val first = remember { FocusRequester() }
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    LaunchedEffect(Unit) { if (keyboard) first.requestFocus() }
    BackHandler(onBack = ::close)
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .drawBehind { if (floating) drawRect(Color.Black.copy(alpha = 0.35f * enter)) }
            .focusProperties { canFocus = false }.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { close() },
            ),
    ) {
        val corner = if (floating) 16.dp else 12.dp
        val shell = if (floating) {
            Modifier.align(Alignment.BottomCenter)
                .padding(start = 20.dp, end = 20.dp, bottom = 12.dp + bottomPad)
                .fillMaxWidth()
                .heightIn(max = (maxHeight - bottomPad).coerceAtLeast(96.dp))
        } else {
            Modifier.align(Alignment.TopEnd).padding(top = topPad, end = 12.dp)
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                .widthIn(max = minOf(maxWidth * 0.55f, 232.dp))
                .heightIn(max = paneH?.minus(topPad)?.coerceAtLeast(96.dp) ?: (maxHeight * 0.55f))
        }
        Column(
            shell
                .graphicsLayer {
                    alpha = enter
                    translationY = (1f - enter) * 18.dp.toPx()
                }
                .clip(RoundedCornerShape(corner))
                .background(if (floating) SurfaceColor else Color.Black.copy(alpha = 0.92f))
                .focusRequester(first)
                .focusRing(RoundedCornerShape(corner))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {}
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
        ) {
            AnimatedContent(
                targetState = page,
                transitionSpec = {
                    (fadeIn(tween(150, easing = FastOutSlowInEasing)) +
                        slideInVertically(tween(190, easing = FastOutSlowInEasing)) { it / 32 })
                        .togetherWith(fadeOut(tween(110, easing = FastOutSlowInEasing)))
                },
                label = "settingsPage",
            ) { p ->
                Column(Modifier.fillMaxWidth()) {
                    when (p) {
                        1 -> {
                            SettingsHeader(stringResource(R.string.player_settings_quality)) { page = 0 }
                            // one rung means auto and that rung are the same choice, so auto is noise
                            if (qualities.size > 1) {
                                SettingsRow(stringResource(R.string.player_settings_auto), if (quality <=
                                    0) qualityNow else null, 0, chevron = false, selected = quality <= 0) {
                                    AppLog.d("quality auto")
                                    onPickQuality(0)
                                    close()
                                }
                            }
                            qualities.forEach { r ->
                                val only = qualities.size == 1 && quality <= 0
                                SettingsRow(r.label, null, 0, chevron = false, selected = only || r.height == quality) {
                                    AppLog.d("quality ${r.label} h=${r.height}")
                                    onPickQuality(r.height)
                                    close()
                                }
                            }
                        }
                        3 -> {
                            SettingsHeader(stringResource(R.string.player_settings_speed)) { page = 0 }
                            SPEEDS.forEach { s ->
                                SettingsRow(
                                    speedLabel(s), null, 0, chevron = false, selected = s == speed,
                                    note = if (s == 1f) stringResource(R.string.player_settings_normal) else null,
                                ) {
                                    AppLog.d("speed ${speedLabel(s)}")
                                    onPickSpeed(s)
                                    close()
                                }
                            }
                        }
                        5 -> {
                            SettingsHeader(stringResource(R.string.player_settings_providers)) { page = 0 }
                            providers.forEach { p ->
                                val badge = qualityBadge("${p.height}p") ?: if (p.height > 0) "${p.height}p" else null
                                SettingsRow(p.name, null, 0, chevron = false, selected = p.selected, badge = badge) {
                                    AppLog.d("settings provider ${p.name} h=${p.height}")
                                    p.onPick()
                                    close()
                                }
                            }
                        }
                        4 -> {
                            SettingsHeader(stringResource(R.string.player_settings_subs)) { page = 0 }
                            shownSubs.forEach { label ->
                                val sdh = label.contains("sdh", true)
                                SettingsRow(
                                    label, null, 0, chevron = false, selected = !subsOff && label == currentSub,
                                    info = if (sdh) stringResource(R.string.player_settings_sdh_info) else null,
                                ) {
                                    onPickSub(label)
                                    close()
                                }
                            }
                        }
                        2 -> {
                            SettingsHeader(stringResource(R.string.player_settings_dubs)) { page = 0 }
                            shownDubs.forEach { d ->
                                val playing = if (d.base) current == null else d.label == current
                                SettingsRow(dubLabel(d.label), null, 0, chevron = false, selected = playing, badge = subBadge(d.subs, d.enSubs)) {
                                    AppLog.d("settings pick ${d.label}")
                                    onPick(d)
                                    close()
                                }
                            }
                        }
                        else -> {
                            if (qualities.isNotEmpty()) {
                                val pinned = if (quality > 0) qualities.firstOrNull { it.height == quality }?.label else null
                                val autoLabel = if (qualityNow != null && !phone) {
                                    stringResource(R.string.player_settings_auto_now, qualityNow)
                                } else {
                                    stringResource(R.string.player_settings_auto)
                                }
                                val qVal = pinned ?: qualities.singleOrNull()?.label ?: autoLabel
                                SettingsRow(stringResource(R.string.player_settings_quality), qVal, R.drawable.ic_quality, chevron = true) {
                                    page = 1
                                    AppLog.d("settings quality ${qualities.joinToString { it.label }}")
                                }
                            }
                            SettingsRow(stringResource(R.string.player_settings_speed), speedLabel(speed), R.drawable.ic_speed, chevron = true) {
                                page = 3
                                AppLog.d("settings speed ${speedLabel(speed)}")
                            }
                            if (providers.size > 1) {
                                val cur = providers.firstOrNull { it.selected }?.name ?: stringResource(R.string.player_settings_auto)
                                SettingsRow(stringResource(R.string.player_settings_providers), cur, R.drawable.ic_providers, chevron = true) {
                                    page = 5
                                    AppLog.d("settings providers=${providers.size} cur=$cur")
                                }
                            }
                            if (subs.isNotEmpty() || subsOff) {
                                SettingsRow(
                                    stringResource(R.string.player_settings_subs),
                                    if (subsOff) stringResource(R.string.player_settings_off)
                                    else (currentSub ?: stringResource(R.string.player_settings_auto)),
                                    R.drawable.ic_cc_off,
                                    chevron = true,
                                ) {
                                    page = 4
                                    AppLog.d("settings subs=${subs.size} cur=${currentSub ?: "auto"}")
                                }
                            }
                            if (shownDubs.isNotEmpty()) {
                                val base = shownDubs.firstOrNull { it.base }?.let { dubLabel(it.label) }
                                    ?: stringResource(R.string.player_settings_sub)
                                SettingsRow(stringResource(R.string.player_settings_dubs), current?.let(::dubLabel) ?: base, R.drawable.ic_dubs,
                                    chevron = true,) {
                                    page = 2
                                    AppLog.d("settings dubs=${dubs.size} current=${current ?: "sub"}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun qualityBadge(label: String): String? = when (label) {
    "2160p" -> stringResource(R.string.player_settings_quality_4k)
    "1440p" -> stringResource(R.string.player_settings_quality_2k)
    "1080p" -> stringResource(R.string.player_settings_quality_full_hd)
    "720p" -> stringResource(R.string.player_settings_quality_hd)
    else -> null
}

@Composable
private fun QualityBadge(name: String) {
    Text(
        name,
        color = Color.White.copy(alpha = 0.65f),
        fontSize = 10.sp,
        lineHeight = 12.sp,
        fontFamily = WorkSans,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.White.copy(alpha = 0.10f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun InfoTip(text: String) {
    val tip = rememberTooltipState(isPersistent = true)
    val scope = rememberCoroutineScope()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            androidx.compose.material3.TooltipAnchorPosition.Above,
        ),
        tooltip = { PlainTooltip { Text(text, fontSize = 12.sp, fontFamily = WorkSans) } },
        state = tip,
    ) {
        Icon(
            painterResource(R.drawable.ic_info),
            contentDescription = text,
            tint = Color.White.copy(alpha = 0.6f),
            modifier = Modifier.size(14.dp).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                scope.launch { tip.show() }
            },
        )
    }
}

@Composable
private fun SettingsHeader(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().focusRing(RoundedCornerShape(8.dp)).clickable(onClick = onBack)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = stringResource(R.string.common_back),
            tint = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.size(16.dp).rotate(180f),
        )
        Spacer(Modifier.width(6.dp))
        Text(title, color = Color.White, fontSize = 14.sp, fontFamily = WorkSans, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SettingsRow(
    label: String,
    value: String?,
    icon: Int,
    chevron: Boolean,
    selected: Boolean = false,
    note: String? = null,
    badge: String? = null,
    info: String? = null,
    onClick: () -> Unit,
) {
    val pill = badge ?: qualityBadge(label)
    Row(
        Modifier.fillMaxWidth().focusRing(RoundedCornerShape(8.dp)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!chevron) {
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                if (selected) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = stringResource(R.string.player_settings_selected),
                        tint = Cyan, modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
        }
        if (icon != 0) {
            Icon(painterResource(icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(12.dp))
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = if (selected) Cyan else Color.White)) { append(label) }
                    if (note != null) withStyle(SpanStyle(color = Slate400)) { append("  $note") }
                },
                fontSize = 14.sp, fontFamily = WorkSans,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = if (info != null) Modifier.weight(1f, fill = false) else Modifier.weight(1f, fill = pill == null),
            )
            if (info != null) {
                Spacer(Modifier.width(4.dp))
                InfoTip(info)
            }
            if (pill != null) {
                Spacer(Modifier.width(6.dp))
                QualityBadge(pill)
            }
        }
        if (value != null) {
            Spacer(Modifier.width(8.dp))
            Text(value, color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp, fontFamily = WorkSans)
        }
        if (chevron) {
            Spacer(Modifier.width(6.dp))
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null, tint = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
