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
import androidx.compose.foundation.layout.BoxWithConstraintsScope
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
    val (hit, rest) = labels.partition { l -> Subtitles.langCodeFor(l)?.let { it in codes } == true }
    return hit + rest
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
    val hint: String? = null,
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
            hint = providerLangs(list),
        )
    }
}

// what this provider can serve, so a missing language is findable without trial and error
internal fun providerLangs(formats: List<dev.phantomwatch.provider.VideoFormat>): String? {
    val codes = linkedSetOf<String>()
    formats.forEach { f ->
        f.dub?.let { d -> Subtitles.langCodeFor(d) }?.let { codes.add(it.uppercase()) }
        f.subs.forEach { s -> Subtitles.langCodeFor(s.label)?.let { codes.add(it.uppercase()) } }
        if (f.enSubs) codes.add("EN")
    }
    if (codes.isEmpty()) return null
    val head = codes.take(2).joinToString(" ")
    return if (codes.size > 2) "$head +${codes.size - 2}" else head
}

internal fun filterDubs(dubs: List<Dub>, langs: List<String>): List<Dub> {
    if (langs.isEmpty()) return dubs
    val want = langs.map { it.lowercase() }
    val base = dubs.filter { it.base }
    val rest = dubs.filter { !it.base }
    val (hit, other) = rest.partition { d ->
        val l = dubLabel(d.label).lowercase()
        want.any { w -> l == w || l.startsWith(w) }
    }
    return base + hit + other
}

internal fun speedLabel(s: Float): String = if (s == s.toInt().toFloat()) "${s.toInt()}×" else "$s×"

internal data class SettingsMenu(
    val topPad: Dp,
    val paneH: Dp? = null,
    val qualities: List<Rung>,
    val quality: Int,
    val qualityNow: String?,
    val onPickQuality: (Int) -> Unit,
    val speed: Float,
    val onPickSpeed: (Float) -> Unit,
    val dubs: List<Dub>,
    val current: String?,
    val onPick: (Dub) -> Unit,
    val onDismiss: () -> Unit,
    val bottomPad: Dp = 0.dp,
    val subs: List<String> = emptyList(),
    val currentSub: String? = null,
    val subsOff: Boolean = false,
    val onPickSub: (String?) -> Unit = {},
    val providers: List<ProviderChoice> = emptyList(),
)

@Composable
internal fun PlayerSettingsMenu(m: SettingsMenu) {
    var page by remember { mutableStateOf(0) }
    var shown by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val prefAudio = remember(ctx) { Settings.audioLangNames(ctx) }
    val shownDubs = remember(m.dubs, prefAudio) { filterDubs(m.dubs, prefAudio) }
    val prefSubs = remember(ctx) { Settings.subLangCodes(ctx) }
    val shownSubs = remember(m.subs, prefSubs) { filterSubs(m.subs, prefSubs) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { shown = true }

    fun close() {
        if (!shown) {
            m.onDismiss()
            return
        }
        shown = false
        scope.launch {
            delay(CLOSE_MS)
            m.onDismiss()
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
        SettingsMenuShell(ShellSpec(m, floating, enter, first, page)) {
            SettingsMenuPages(page, m, PageSpec(shownSubs, shownDubs, phone, { page = it }, ::close))
        }
    }
}

private data class ShellSpec(
    val m: SettingsMenu,
    val floating: Boolean,
    val enter: Float,
    val first: FocusRequester,
    val page: Int,
)

private data class PageSpec(
    val shownSubs: List<String>,
    val shownDubs: List<Dub>,
    val phone: Boolean,
    val onPage: (Int) -> Unit,
    val close: () -> Unit,
)

@Composable
private fun BoxWithConstraintsScope.SettingsMenuShell(
    spec: ShellSpec,
    content: @Composable () -> Unit,
) {
    val m = spec.m
    val floating = spec.floating
    val enter = spec.enter
    val first = spec.first
    val page = spec.page
    val corner = if (floating) 16.dp else 12.dp
    val shell = if (floating) {
        Modifier.align(Alignment.BottomCenter)
            .padding(start = 20.dp, end = 20.dp, bottom = 12.dp + m.bottomPad)
            .fillMaxWidth()
            .heightIn(max = (maxHeight - m.bottomPad).coerceAtLeast(96.dp))
    } else {
        Modifier.align(Alignment.TopEnd).padding(top = m.topPad, end = 12.dp)
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
            .widthIn(max = minOf(maxWidth * 0.55f, 232.dp))
            .heightIn(max = m.paneH?.minus(m.topPad)?.coerceAtLeast(96.dp) ?: (maxHeight * 0.55f))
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
        ) { _ ->
            Column(Modifier.fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun SettingsMenuPages(page: Int, m: SettingsMenu, p: PageSpec) {
    when (page) {
        1 -> QualityPage(m, p)
        3 -> SpeedPage(m, p)
        5 -> ProvidersPage(m, p)
        4 -> SubsPage(m, p)
        2 -> DubsPage(m, p)
        else -> RootPage(m, p)
    }
}

@Composable
private fun QualityPage(m: SettingsMenu, p: PageSpec) {
    val onPage = p.onPage
    val close = p.close
    SettingsHeader(stringResource(R.string.player_settings_quality)) { onPage(0) }
    // one rung means auto and that rung are the same choice, so auto is noise
    if (m.qualities.size > 1) {
        SettingsRow(RowSpec(
            stringResource(R.string.player_settings_auto),
            if (m.quality <= 0) m.qualityNow else null, 0, chevron = false,
            extra = RowExtra(selected = m.quality <= 0),
        )) {
            AppLog.d("quality auto")
            m.onPickQuality(0)
            close()
        }
    }
    m.qualities.forEach { r ->
        val only = m.qualities.size == 1 && m.quality <= 0
        SettingsRow(RowSpec(r.label, null, 0, chevron = false, extra = RowExtra(selected = only || r.height == m.quality))) {
            AppLog.d("quality ${r.label} h=${r.height}")
            m.onPickQuality(r.height)
            close()
        }
    }
}

@Composable
private fun SpeedPage(m: SettingsMenu, p: PageSpec) {
    val onPage = p.onPage
    val close = p.close
    SettingsHeader(stringResource(R.string.player_settings_speed)) { onPage(0) }
    SPEEDS.forEach { s ->
        SettingsRow(RowSpec(
            speedLabel(s), null, 0, chevron = false,
            extra = RowExtra(
                selected = s == m.speed,
                note = if (s == 1f) stringResource(R.string.player_settings_normal) else null,
            ),
        )) {
            AppLog.d("speed ${speedLabel(s)}")
            m.onPickSpeed(s)
            close()
        }
    }
}

@Composable
private fun ProvidersPage(m: SettingsMenu, p: PageSpec) {
    val onPage = p.onPage
    val close = p.close
    SettingsHeader(stringResource(R.string.player_settings_providers)) { onPage(0) }
    m.providers.forEach { p ->
        val badge = qualityBadge("${p.height}p") ?: if (p.height > 0) "${p.height}p" else null
        SettingsRow(RowSpec(
            p.name, null, 0, chevron = false,
            extra = RowExtra(selected = p.selected, badge = badge, extraBadge = p.hint),
        )) {
            AppLog.d("settings provider ${p.name} h=${p.height}")
            p.onPick()
            close()
        }
    }
}

@Composable
private fun SubsPage(m: SettingsMenu, p: PageSpec) {
    val onPage = p.onPage
    val close = p.close
    val shownSubs = p.shownSubs
    SettingsHeader(stringResource(R.string.player_settings_subs)) { onPage(0) }
    shownSubs.forEach { label ->
        val sdh = label.contains("sdh", true)
        SettingsRow(RowSpec(
            label, null, 0, chevron = false,
            extra = RowExtra(
                selected = !m.subsOff && label == m.currentSub,
                info = if (sdh) stringResource(R.string.player_settings_sdh_info) else null,
            ),
        )) {
            m.onPickSub(label)
            close()
        }
    }
}

@Composable
private fun DubsPage(m: SettingsMenu, p: PageSpec) {
    val onPage = p.onPage
    val close = p.close
    val shownDubs = p.shownDubs
    SettingsHeader(stringResource(R.string.player_settings_dubs)) { onPage(0) }
    shownDubs.forEach { d ->
        val playing = if (d.base) m.current == null else d.label == m.current
        SettingsRow(RowSpec(
            dubLabel(d.label), null, 0, chevron = false,
            extra = RowExtra(selected = playing, badge = subBadge(d.subs, d.enSubs)),
        )) {
            AppLog.d("settings pick ${d.label}")
            m.onPick(d)
            close()
        }
    }
}

@Composable
private fun RootPage(m: SettingsMenu, p: PageSpec) {
    val shownDubs = p.shownDubs
    val phone = p.phone
    val onPage = p.onPage
    if (m.qualities.isNotEmpty()) {
        val pinned = if (m.quality > 0) m.qualities.firstOrNull { it.height == m.quality }?.label else null
        val autoLabel = if (m.qualityNow != null && !phone) {
            stringResource(R.string.player_settings_auto_now, m.qualityNow)
        } else {
            stringResource(R.string.player_settings_auto)
        }
        val qVal = pinned ?: m.qualities.singleOrNull()?.label ?: autoLabel
        SettingsRow(RowSpec(stringResource(R.string.player_settings_quality), qVal, R.drawable.ic_quality, chevron = true)) {
            onPage(1)
            AppLog.d("settings quality ${m.qualities.joinToString { it.label }}")
        }
    }
    SettingsRow(RowSpec(stringResource(R.string.player_settings_speed), speedLabel(m.speed), R.drawable.ic_speed, chevron = true)) {
        onPage(3)
        AppLog.d("settings speed ${speedLabel(m.speed)}")
    }
    if (m.providers.size > 1) {
        val cur = m.providers.firstOrNull { it.selected }?.name ?: stringResource(R.string.player_settings_auto)
        SettingsRow(RowSpec(stringResource(R.string.player_settings_providers), cur, R.drawable.ic_providers, chevron = true)) {
            onPage(5)
            AppLog.d("settings providers=${m.providers.size} cur=$cur")
        }
    }
    RootTrackRows(m, p)
}

// tells the row which languages the picker holds before it is opened
private fun langPill(labels: List<String>): String? {
    val codes = labels.mapNotNull { Subtitles.langCodeFor(it) }.distinct().map { it.uppercase() }
    if (codes.isEmpty()) return null
    val head = codes.take(2).joinToString(" ")
    return if (codes.size > 2) "$head +${codes.size - 2}" else head
}

@Composable
private fun RootTrackRows(m: SettingsMenu, p: PageSpec) {
    val shownDubs = p.shownDubs
    val onPage = p.onPage
    if (m.subs.isNotEmpty() || m.subsOff) {
        SettingsRow(RowSpec(
            stringResource(R.string.player_settings_subs),
            if (m.subsOff) stringResource(R.string.player_settings_off)
            else (m.currentSub ?: stringResource(R.string.player_settings_auto)),
            R.drawable.ic_cc_off,
            chevron = true,
            extra = RowExtra(badge = langPill(m.subs)),
        )) {
            onPage(4)
            AppLog.d("settings subs=${m.subs.size} cur=${m.currentSub ?: "auto"}")
        }
    }
    if (shownDubs.isNotEmpty()) {
        val base = shownDubs.firstOrNull { it.base }?.let { dubLabel(it.label) }
            ?: stringResource(R.string.player_settings_sub)
        SettingsRow(RowSpec(
            stringResource(R.string.player_settings_dubs),
            m.current?.let(::dubLabel) ?: base,
            R.drawable.ic_dubs,
            chevron = true,
            extra = RowExtra(badge = langPill(shownDubs.map { dubLabel(it.label) })),
        )) {
            onPage(2)
            AppLog.d("settings dubs=${m.dubs.size} current=${m.current ?: "sub"}")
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

private data class RowExtra(
    val selected: Boolean = false,
    val note: String? = null,
    val badge: String? = null,
    val extraBadge: String? = null,
    val info: String? = null,
)

@Composable
private fun RowLeading(spec: RowSpec) {
    if (!spec.chevron) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (spec.extra.selected) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = stringResource(R.string.player_settings_selected),
                    tint = Cyan, modifier = Modifier.size(16.dp),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
    }
    if (spec.icon != 0) {
        Icon(painterResource(spec.icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
    }
}

private data class RowSpec(
    val label: String,
    val value: String?,
    val icon: Int,
    val chevron: Boolean,
    val extra: RowExtra = RowExtra(),
)

@Composable
private fun SettingsRow(spec: RowSpec, onClick: () -> Unit) {
    val label = spec.label
    val value = spec.value
    val icon = spec.icon
    val chevron = spec.chevron
    val selected = spec.extra.selected
    val note = spec.extra.note
    val badge = spec.extra.badge
    val extraBadge = spec.extra.extraBadge
    val info = spec.extra.info
    val pill = badge ?: qualityBadge(label)
    Row(
        Modifier.fillMaxWidth().focusRing(RoundedCornerShape(8.dp)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowLeading(spec)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = if (selected) Cyan else Color.White)) { append(label) }
                    if (note != null) withStyle(SpanStyle(color = Slate400)) { append("  $note") }
                },
                fontSize = 14.sp, fontFamily = WorkSans,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = if (info != null) Modifier.weight(1f, fill = false) else Modifier.weight(1f, fill = pill == null && extraBadge == null),
            )
            if (info != null) {
                Spacer(Modifier.width(4.dp))
                InfoTip(info)
            }
            if (pill != null) {
                Spacer(Modifier.width(6.dp))
                QualityBadge(pill)
            }
            if (extraBadge != null) {
                Spacer(Modifier.width(6.dp))
                QualityBadge(extraBadge)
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
