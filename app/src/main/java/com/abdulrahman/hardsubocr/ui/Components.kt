@file:OptIn(ExperimentalMaterial3Api::class)

package com.abdulrahman.hardsubocr.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.IntSize
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Stable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abdulrahman.hardsubocr.R
import com.abdulrahman.hardsubocr.ui.theme.Amber
import com.abdulrahman.hardsubocr.ui.theme.Good
import com.abdulrahman.hardsubocr.ui.theme.FitLabel
import com.abdulrahman.hardsubocr.ui.theme.swashTitle

// ============================================================================ motion

/**
 * One motion language for the whole app: short, calm, no bounce on content. 3.0.27: on the springs of
 * Material 3's motion scheme — spatial springs move and resize (damping 0.9), effects springs fade —
 * and every size has one animation only: a card that grows does not also chase its content's growth.
 */
object Motion {
    const val FAST = 160
    const val NORMAL = 240
    /** Page to page (Material shared axis): 300 ms, 30 dp. */
    const val PAGE = 300
    val AXIS_DISTANCE = 30.dp
    /** Moves and resizes: between Material's default (700) and slow (300) spatial springs. */
    fun <T> soft() = spring<T>(dampingRatio = 0.9f, stiffness = 500f)
    fun <T> quick() = tween<T>(NORMAL, easing = FastOutSlowInEasing)
    /** Sizes: [soft] settling on whole pixels, so a card stops growing when it looks stopped. */
    val size = spring(dampingRatio = 0.9f, stiffness = 500f, visibilityThreshold = IntSize.VisibilityThreshold)

    /**
     * Content that opens under a header: the space opens on [size], clipping the content, which fades
     * in as the space reaches it; closing, the space folds on the same spring while the content fades.
     * The container around it must not animate its own size as well.
     */
    fun expandIn(): EnterTransition =
        expandVertically(size, expandFrom = Alignment.Top) + fadeIn(tween(200, easing = LinearOutSlowInEasing))

    fun collapseOut(): ExitTransition =
        shrinkVertically(size, shrinkTowards = Alignment.Top) + fadeOut(tween(180, easing = FastOutLinearInEasing))

    /**
     * Material shared-axis X between a page and the page it opens. Forward moves along the reading
     * direction: the new page comes from the end side (from the left in Arabic) while the old one
     * fades out in the first 90 ms; back is the mirror image.
     */
    /**
     * Material fade-through between tabs and between the states of a card: the old content fades out
     * in 90 ms, the new one fades in and grows from 94 %.
     */
    fun fadeThrough(): ContentTransform = ContentTransform(
        fadeIn(tween(220, delayMillis = 90, easing = LinearOutSlowInEasing)) +
            scaleIn(tween(280, delayMillis = 90, easing = FastOutSlowInEasing), initialScale = 0.94f),
        fadeOut(tween(90, easing = FastOutLinearInEasing)),
        // the space changes on the same spring as every size in the app
        sizeTransform = SizeTransform { _, _ -> size }
    )

    fun sharedAxisX(forward: Boolean, rtl: Boolean, distancePx: Int): ContentTransform {
        val sign = (if (forward) 1 else -1) * (if (rtl) -1 else 1)
        val enter = slideInHorizontally(tween(PAGE, easing = FastOutSlowInEasing)) { sign * distancePx } +
            fadeIn(tween(PAGE - 90, delayMillis = 90, easing = LinearOutSlowInEasing))
        val exit = slideOutHorizontally(tween(PAGE, easing = FastOutSlowInEasing)) { -sign * distancePx } +
            fadeOut(tween(90, easing = FastOutLinearInEasing))
        return enter togetherWith exit
    }
}

/**
 * 3.0.26: the system's predictive back gesture on a page. While the gesture is held the page follows it
 * — it shrinks toward 90 %, slides a little toward the edge it is pulled from, its corners round — so
 * what back will do is seen before letting go; let go, [onBack]; cancelled, it springs back.
 */
@Stable
class BackGesture {
    internal val progress = Animatable(0f)
    internal var fromLeft by mutableStateOf(false)
}

@Composable
fun rememberBackGesture(enabled: Boolean, onBack: () -> Unit): BackGesture {
    val g = remember { BackGesture() }
    val current by rememberUpdatedState(onBack)
    androidx.activity.compose.PredictiveBackHandler(enabled) { events ->
        try {
            events.collect { e ->
                g.fromLeft = e.swipeEdge == androidx.activity.BackEventCompat.EDGE_LEFT
                g.progress.snapTo(e.progress)
            }
            current()
            g.progress.snapTo(0f)
        } catch (c: kotlin.coroutines.cancellation.CancellationException) {
            g.progress.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium))
            throw c
        }
    }
    return g
}

@Composable
fun Modifier.backGesture(g: BackGesture): Modifier {
    val shift = with(LocalDensity.current) { 16.dp.toPx() }
    val corner = with(LocalDensity.current) { 28.dp.toPx() }
    return this.graphicsLayer {
        val p = androidx.compose.animation.core.FastOutSlowInEasing.transform(g.progress.value)
        val s = 1f - 0.1f * p
        scaleX = s; scaleY = s
        translationX = (if (g.fromLeft) 1f else -1f) * shift * p
        if (p > 0f) {
            shape = RoundedCornerShape(corner * p)
            clip = true
        }
    }
}

/** Slight press-in feedback for big tappable surfaces. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.97f else 1f, Motion.soft(), label = "press")
    return this.graphicsLayer { scaleX = s; scaleY = s }
}

// ============================================================================ surfaces

/**
 * A card as a slab of glass over the app's background: a translucent fill that lets the background's
 * glow through, a faint sheen at the top, and a hairline rim lit from above.
 */
@Composable
fun Modifier.glassCard(shape: Shape = RoundedCornerShape(24.dp)): Modifier {
    val scheme = MaterialTheme.colorScheme
    val dark = isDarkScheme()
    val fill = scheme.surfaceContainer.copy(alpha = if (dark) 0.80f else 0.78f)
    val sheen = Color.White.copy(alpha = if (dark) 0.045f else 0.32f)
    val rimTop = Color.White.copy(alpha = if (dark) 0.15f else 0.85f)
    val rimBottom = Color.White.copy(alpha = if (dark) 0.03f else 0.25f)
    return this
        .clip(shape)
        .drawBehind {
            val outline = shape.createOutline(size, layoutDirection, this)
            drawOutline(outline, fill)
            drawOutline(outline, Brush.verticalGradient(listOf(sheen, Color.Transparent), 0f, size.height * 0.45f))
            drawOutline(outline, Brush.verticalGradient(listOf(rimTop, rimBottom)), style = Stroke(1.dp.toPx()))
        }
}

/**
 * A card's place in a [Deck]: whether it is the open one, what it is set to (shown under its title),
 * whether that is ready, how to open or close it, its shape in the deck and its mark. A [SectionCard]
 * under one becomes a card of the deck; the cards inside it are not.
 */
class DeckSlot(
    val open: Boolean,
    val summary: String,
    val ok: Boolean?,
    val onToggle: () -> Unit,
    val shape: Shape = RoundedCornerShape(24.dp),
    val icon: ImageVector? = null
)

val LocalDeckSlot = androidx.compose.runtime.compositionLocalOf<DeckSlot?> { null }

/**
 * 3.0.27: cards joined into one group, as Material 3 Expressive groups a list: 3 dp apart, round
 * outside (24 dp) and nearly square where they meet (6 dp). The open card steps out of the group —
 * the gaps on both sides of it widen to 14 dp and its corners round — while its content opens; the
 * one closing steps back in. Gaps, corners and sizes all move on the same spring. Opening a card
 * brings it into view.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Deck(
    open: Int,
    count: Int,
    summaries: List<String>,
    ready: List<Boolean?>,
    icons: List<ImageVector?>,
    onToggle: (Int) -> Unit,
    modifier: Modifier = Modifier,
    card: @Composable (Int) -> Unit
) {
    val big = 24.dp
    val small = 6.dp
    val requesters = remember(count) { List(count) { BringIntoViewRequester() } }
    var shown by remember { mutableStateOf(open) }
    LaunchedEffect(open) {
        // only when a card is opened by hand, not when the tab first shows the deck
        if (open != shown && open in 0 until count) requesters[open].bringIntoView()
        shown = open
    }
    Column(modifier.fillMaxWidth()) {
        for (k in 0 until count) {
            if (k > 0) {
                val gap by animateDpAsState(if (open == k || open == k - 1) 14.dp else 3.dp, Motion.soft(), label = "deckGap$k")
                Spacer(Modifier.height(gap))
            }
            val top by animateDpAsState(if (k == 0 || open == k || open == k - 1) big else small, Motion.soft(), label = "deckTop$k")
            val bottom by animateDpAsState(if (k == count - 1 || open == k || open == k + 1) big else small, Motion.soft(), label = "deckBottom$k")
            Box(Modifier.bringIntoViewRequester(requesters[k])) {
                CompositionLocalProvider(
                    LocalDeckSlot provides DeckSlot(
                        open == k, summaries[k], ready[k], { onToggle(k) },
                        RoundedCornerShape(top, top, bottom, bottom), icons[k]
                    )
                ) { card(k) }
            }
        }
    }
}

/** The mark at the start of a card's title: an icon on a tinted tile, or (older cards) an emoji. */
@Composable
fun CardMark(icon: ImageVector?, emoji: String, size: Dp = 40.dp) {
    val scheme = MaterialTheme.colorScheme
    if (icon != null) {
        Box(
            Modifier
                .size(size)
                .background(scheme.primary.copy(alpha = if (isDarkScheme()) 0.18f else 0.12f), RoundedCornerShape(size * 0.32f)),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, Modifier.size(size * 0.55f), tint = scheme.primary) }
    } else {
        Box(
            Modifier
                .size(36.dp)
                .background(Brush.linearGradient(listOf(scheme.primaryContainer, scheme.secondaryContainer)), CircleShape),
            contentAlignment = Alignment.Center
        ) { Text(emoji, fontSize = 17.sp) }
    }
}

/**
 * A card with a title row and its content. 3.0.27: the title row spans the card from edge to edge, so
 * a touch lights the card itself, inside its own rounded shape (closed, the whole card); the content
 * opens and closes on one animation ([Motion.expandIn]) with nothing else resizing the card.
 */
@Composable
fun SectionCard(
    title: String,
    emoji: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    collapsible: Boolean = false,
    subtitle: String? = null,
    icon: ImageVector? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val slot = LocalDeckSlot.current
    var ownOpen by rememberSaveable(title) { mutableStateOf(true) }
    val open = slot?.open ?: ownOpen
    val folds = collapsible || slot != null
    val chevron by animateFloatAsState(if (open) 180f else 0f, Motion.soft(), label = "chevron")
    val shape = slot?.shape ?: RoundedCornerShape(24.dp)
    Column(modifier.fillMaxWidth().glassCard(shape)) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(
                    if (folds) Modifier.clickable(onClickLabel = if (open) "طي" else "فتح") {
                        if (slot != null) slot.onToggle() else ownOpen = !ownOpen
                    } else Modifier
                )
                .heightIn(min = if (slot != null) 72.dp else 0.dp)
                .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = if (folds) 14.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CardMark(icon ?: slot?.icon, emoji)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    swashTitle(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    maxLines = if (slot != null) 1 else 2, overflow = TextOverflow.Ellipsis
                )
                val sub = slot?.summary ?: subtitle
                if (sub != null) Hint(sub, maxLines = 1)
            }
            trailing?.invoke()
            val ok = slot?.ok
            if (ok != null) {
                val c by animateColorAsState(if (ok) Good else Amber, Motion.quick(), label = "deckMark")
                Icon(if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning, null, Modifier.size(20.dp), tint = c)
                Spacer(Modifier.width(4.dp))
            }
            if (folds) {
                Icon(
                    Icons.Filled.KeyboardArrowDown, null,
                    Modifier.size(28.dp).rotate(chevron), tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        AnimatedVisibility(visible = open || !folds, enter = Motion.expandIn(), exit = Motion.collapseOut()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = if (folds) 2.dp else 0.dp)) {
                // the cards inside a deck card are cards of their own
                CompositionLocalProvider(LocalDeckSlot provides null) { content() }
            }
        }
    }
}

// ============================================================================ settings list

/** Title above a group of settings rows or cards (Material list subheader, 16 dp inset). */
@Composable
fun GroupTitle(text: String) {
    Text(
        swashTitle(text),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold
    )
}

/** Rows of one settings group on one rounded surface; rows are separated by inset dividers. */
@Composable
fun SettingsGroup(title: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) GroupTitle(title)
        Column(
            Modifier
                .fillMaxWidth()
                .glassCard(),
            content = content
        )
    }
}

/** Controls of a settings page on one rounded surface with 16 dp padding. */
@Composable
fun SettingsCard(title: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) GroupTitle(title)
        Column(
            Modifier
                .fillMaxWidth()
                .glassCard()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            content = content
        )
    }
}

/**
 * Two-line list item (72 dp): 40 dp icon tile, title, what it is set to now, and a chevron that
 * points the way the page opens (left in Arabic).
 */
@Composable
fun SettingsRow(emoji: String, title: String, summary: String, divider: Boolean = true, selected: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) scheme.primaryContainer.copy(alpha = 0.6f) else Color.Transparent, Motion.quick(), label = "rowSel")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(40.dp)
                .background(
                    Brush.linearGradient(listOf(scheme.primaryContainer, scheme.secondaryContainer)),
                    RoundedCornerShape(12.dp)
                ),
            contentAlignment = Alignment.Center
        ) { Text(emoji, fontSize = 18.sp) }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(swashTitle(title), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(24.dp), tint = scheme.onSurfaceVariant)
    }
    if (divider) {
        HorizontalDivider(Modifier.padding(start = 72.dp), thickness = 1.dp, color = scheme.outlineVariant.copy(alpha = 0.5f))
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        swashTitle(text),
        modifier = modifier.padding(start = 6.dp, top = 4.dp, bottom = 2.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold
    )
}

/** Gradient header that runs under the status bar. */
@Composable
fun AppHeader(statusText: String, statusColor: Color, onSettings: () -> Unit, busy: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(listOf(scheme.primaryContainer, scheme.surface)),
                RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)
            )
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(52.dp)
                    .background(Color(0xFF0B3D3C), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("HardSub OCR", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    "استخراج الترجمة العربية المدمجة",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                StatusPill(statusText, statusColor, busy)
            }
            FilledTonalIconButton(onClick = onSettings, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Filled.Settings, contentDescription = "الإعدادات")
            }
        }
    }
}

@Composable
fun StatusPill(text: String, color: Color, busy: Boolean = false) {
    val c by animateColorAsState(color, Motion.quick(), label = "pill")
    Row(
        Modifier
            .background(c.copy(alpha = 0.16f), RoundedCornerShape(50))
            .border(1.dp, c.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .animateContentSize(Motion.soft()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(7.dp).background(c, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(text, color = c, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * Big selectable tile (engine / source choice). [ringed]: the tile sits in a [LiquidTiles] grid, whose
 * lens draws the selected ring, so the tile draws only its own surface.
 */
@Composable
fun SelectTile(
    emoji: String,
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    badge: String? = null,
    ringed: Boolean = false,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    val src = remember { MutableInteractionSource() }
    val bg by animateColorAsState(
        if (selected) scheme.primaryContainer.copy(alpha = if (ringed) 0.42f else 0.55f) else scheme.surfaceContainerHigh, Motion.quick(), label = "tileBg"
    )
    val edge by animateColorAsState(
        if (selected && !ringed) scheme.primary else scheme.outlineVariant.copy(alpha = 0.5f), Motion.quick(), label = "tileEdge"
    )
    val edgeW by animateDpAsState(if (selected && !ringed) 2.dp else 1.dp, Motion.quick(), label = "tileEdgeW")
    Column(
        modifier
            .pressScale(src)
            .background(bg, shape)
            .border(edgeW, edge, shape)
            .clip(shape)
            .selectable(selected = selected, interactionSource = src, indication = LocalIndication.current, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (icon != null) {
            val tint by animateColorAsState(if (selected) scheme.primary else scheme.onSurfaceVariant, Motion.quick(), label = "tileIcon")
            Icon(icon, null, Modifier.padding(4.dp).size(28.dp), tint = tint)
        } else Text(emoji, fontSize = 26.sp, modifier = Modifier.padding(4.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            swashTitle(title), fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface
        )
        Text(
            subtitle, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
            maxLines = 2, textAlign = TextAlign.Center
        )
        if (badge != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                badge,
                modifier = Modifier
                    .background(Amber.copy(alpha = 0.18f), RoundedCornerShape(50))
                    .padding(horizontal = 8.dp, vertical = 1.dp),
                color = Amber, fontSize = 10.sp, fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun CheckLine(text: String, color: Color = Good) {
    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.CheckCircle, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Counter tile; a changed value slides in. */
@Composable
fun StatTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(16.dp))
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                (slideInVertically(Motion.quick()) { it / 2 } + fadeIn(Motion.quick())) togetherWith
                    (slideOutVertically(Motion.quick()) { -it / 2 } + fadeOut(tween(Motion.FAST)))
            },
            label = "stat"
        ) { v -> Text(v, color = color, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp), maxLines = 1) }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/**
 * Big determinate ring with the percentage in the middle. The value glides between the job's
 * updates (published every 300 ms) instead of jumping.
 */
@Composable
fun ProgressRing(fraction: Float, label: String, modifier: Modifier = Modifier) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(320, easing = LinearEasing), label = "ring")
    Box(modifier.size(118.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            progress = { f },
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.primary,
            strokeWidth = 11.dp,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            strokeCap = StrokeCap.Round
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(String.format(java.util.Locale.US, "%.1f%%", f * 100), style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Labelled thin progress bar (video analysis, reading) with the same gliding value. */
@Composable
fun ProgressLine(title: String, detail: String, fraction: Float, color: Color) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(320, easing = LinearEasing), label = "bar")
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(swashTitle(title), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(detail, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { f },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            strokeCap = StrokeCap.Round
        )
    }
}

/** Colour of a live-log line from its leading symbol. */
fun logColor(line: String): Color = when {
    line.startsWith("✓") -> Color(0xFF7FE3B0)
    line.startsWith("✖") -> Color(0xFFFF8A80)
    line.startsWith("↻") -> Color(0xFFFFD27F)
    line.startsWith("♻") -> Color(0xFF9CCBFF)
    else -> Color(0xFFB6C4C1)
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(
        text,
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
fun PathChip(text: String, modifier: Modifier = Modifier, empty: Boolean = false) {
    Text(
        text,
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        color = if (empty) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * The element reaches [by] past both sides of the space it is given, its content staying where it
 * was: a row's touch glow can then round past its text into the card's margin.
 */
fun Modifier.bleed(by: Dp): Modifier = this.layout { m, c ->
    if (!c.hasBoundedWidth) {
        val pl = m.measure(c)
        return@layout layout(pl.width, pl.height) { pl.place(0, 0) }
    }
    val p = by.roundToPx()
    val w = c.maxWidth + 2 * p
    val pl = m.measure(c.copy(minWidth = w, maxWidth = w))
    layout(c.maxWidth, pl.height) { pl.place(-p, 0) }
}

/** 3.0.27: a touch lights the whole row as a rounded slab reaching into the card's margin. */
@Composable
fun SwitchRow(title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .bleed(10.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled) { onChange(!checked) }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(swashTitle(title), style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Hint(subtitle)
        }
        Spacer(Modifier.width(10.dp))
        LiquidSwitch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
fun SliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
    onDone: (() -> Unit)? = null,
    startLabel: String? = null,
    endLabel: String? = null
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(swashTitle(title), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(valueLabel, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            onValueChangeFinished = onDone
        )
        if (startLabel != null || endLabel != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Text(startLabel ?: "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(endLabel ?: "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun CenterNote(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
fun RowSpaced(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) { content() }
}

/**
 * Outcome of a test (key, GPU…): green for success, red for failure. It can be hidden («إخفاء») and
 * shown again («إظهار النتيجة») for as long as it stands; a new result shows itself.
 */
@Composable
fun ResultLine(text: String?, ok: Boolean) {
    var hidden by rememberSaveable(text) { mutableStateOf(false) }
    AnimatedVisibility(
        visible = text != null,
        enter = fadeIn(Motion.quick()) + expandVertically(Motion.size),
        exit = fadeOut(tween(Motion.FAST)) + shrinkVertically(Motion.size)
    ) {
        val c = if (ok) Good else MaterialTheme.colorScheme.error
        AnimatedContent(
            targetState = hidden,
            transitionSpec = { (fadeIn(tween(Motion.NORMAL, delayMillis = 60)) togetherWith fadeOut(tween(Motion.FAST))).using(SizeTransform(clip = false)) },
            label = "resultHidden"
        ) { isHidden ->
            if (isHidden) {
                TextButton(onClick = { hidden = false }, modifier = Modifier.padding(top = 2.dp)) {
                    Box(Modifier.size(8.dp).background(c, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text("إظهار النتيجة", style = MaterialTheme.typography.labelLarge)
                    Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(18.dp))
                }
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .background(c.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                        .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text ?: "",
                        modifier = Modifier.weight(1f).padding(vertical = 6.dp),
                        color = c,
                        style = MaterialTheme.typography.bodySmall
                    )
                    IconButton(onClick = { hidden = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Close, "إخفاء النتيجة", Modifier.size(16.dp), tint = c)
                    }
                }
            }
        }
    }
}

// ============================================================================ choices

/**
 * Segmented control (equal-width cells, labels never clipped, 2 lines max). The chosen cell is marked
 * by the liquid lens: it slides between cells, and can be dragged across them.
 */
@Composable
fun <T> Segmented(
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val index = options.indexOfFirst { it.first == selected }
    val currentOptions by rememberUpdatedState(options)
    val currentOnSelect by rememberUpdatedState(onSelect)
    LiquidSelector(
        selected = index,
        onSelect = { i -> currentOptions.getOrNull(i)?.let { currentOnSelect(it.first) } },
        rest = remember(scheme.primary) { LensRest.fill(scheme.primary) },
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        axis = LensAxis.Horizontal,
        corner = 12.dp,
        growX = 0.05f,
        growY = 0.22f,
        base = scheme.surfaceContainer,
        background = Modifier.background(scheme.surfaceContainerHighest, RoundedCornerShape(16.dp))
    ) {
        val g = glass
        Row(
            Modifier.fillMaxWidth().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEachIndexed { i, (value, label) ->
                val on = i == index
                val sel by animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "seg")
                val fg = lerp(scheme.onSurfaceVariant, lerp(scheme.onPrimary, scheme.onSurface, g), sel)
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .liquidItem(i)
                        .selectable(selected = on, interactionSource = null, indication = null, enabled = enabled, role = Role.RadioButton) { onSelect(value) }
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // never broken inside a word («منخف/ض»): the swash goes, then the size steps down
                    FitLabel(
                        label,
                        color = fg,
                        fontSize = 12.5.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 2,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

data class ChoiceItem<T>(val value: T, val title: String, val subtitle: String? = null)

/**
 * Vertical list of options (settings, where labels are long). The chosen row is marked by the liquid
 * lens; holding a row picks the lens up, and it can be slid to another row.
 */
@Composable
fun <T> ChoiceList(items: List<ChoiceItem<T>>, selected: T, enabled: Boolean = true, onSelect: (T) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val index = items.indexOfFirst { it.value == selected }
    val currentItems by rememberUpdatedState(items)
    val currentOnSelect by rememberUpdatedState(onSelect)
    LiquidSelector(
        selected = index,
        onSelect = { i -> currentItems.getOrNull(i)?.let { currentOnSelect(it.value) } },
        rest = remember(scheme.primaryContainer) { LensRest.fill(scheme.primaryContainer.copy(alpha = 0.45f)) },
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        axis = LensAxis.Vertical,
        holdToDrag = true,
        corner = 14.dp,
        growX = 0.02f,
        growY = 0.06f,
        base = scheme.surfaceContainer
    ) {
        Column(Modifier.fillMaxWidth()) {
            items.forEachIndexed { i, it ->
                val on = i == index
                Row(
                    Modifier
                        .fillMaxWidth()
                        .liquidItem(i)
                        .clip(RoundedCornerShape(14.dp))
                        .selectable(
                            selected = on, interactionSource = null, indication = LocalIndication.current,
                            enabled = enabled, role = Role.RadioButton
                        ) { onSelect(it.value) }
                        .padding(vertical = 4.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = on, onClick = null, enabled = enabled, modifier = Modifier.padding(12.dp))
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Text(swashTitle(it.title), style = MaterialTheme.typography.bodyLarge, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                        it.subtitle?.let { sub -> Hint(sub) }
                    }
                }
            }
        }
    }
}

/** One choice of a [LiquidTiles] grid. */
class TileSpec(val emoji: String, val title: String, val subtitle: String, val badge: String? = null, val icon: ImageVector? = null)

/**
 * Big choice tiles (engine, source) in a grid. The chosen tile is ringed by the liquid lens, which
 * flows from tile to tile; holding a tile picks it up, and it can be slid to another tile.
 */
@Composable
fun LiquidTiles(
    tiles: List<TileSpec>,
    selected: Int,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    columns: Int = 2,
    onSelect: (Int) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val currentOnSelect by rememberUpdatedState(onSelect)
    LiquidSelector(
        selected = selected,
        onSelect = { currentOnSelect(it) },
        rest = remember(scheme.primary) { LensRest.ring(scheme.primary) },
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        axis = LensAxis.Both,
        holdToDrag = true,
        corner = 20.dp,
        growX = 0.05f,
        growY = 0.06f,
        base = scheme.surfaceContainer
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tiles.chunked(columns).forEachIndexed { row, chunk ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    chunk.forEachIndexed { col, t ->
                        val i = row * columns + col
                        SelectTile(
                            t.emoji, t.title, t.subtitle, i == selected, enabled,
                            Modifier.weight(1f).fillMaxHeight().liquidItem(i), badge = t.badge, ringed = true, icon = t.icon
                        ) { onSelect(i) }
                    }
                    repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

// ============================================================================ error details

/** Expandable technical details with a copy button (for error reports). */
@Composable
fun ErrorDetails(details: String, startExpanded: Boolean = false) {
    val clipboard = LocalClipboardManager.current
    var open by remember { mutableStateOf(startExpanded) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { open = !open }) { Text(if (open) "▲ إخفاء التفاصيل التقنية" else "▼ عرض التفاصيل التقنية") }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { clipboard.setText(AnnotatedString(details)) }) { Text("📋 نسخ التقرير") }
    }
    AnimatedVisibility(
        visible = open,
        enter = fadeIn(Motion.quick()) + expandVertically(Motion.size),
        exit = fadeOut(tween(Motion.FAST)) + shrinkVertically(Motion.size)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .background(Color(0xFF07100F), RoundedCornerShape(14.dp))
                .verticalScroll(rememberScrollState())
                .padding(10.dp)
        ) {
            // Stack traces are English: lay them out left-to-right inside the RTL app.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                SelectionContainer {
                    Text(details, fontSize = 10.5.sp, color = Color(0xFFFFB4AB))
                }
            }
        }
    }
}
