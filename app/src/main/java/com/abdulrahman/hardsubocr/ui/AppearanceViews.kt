package com.abdulrahman.hardsubocr.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abdulrahman.hardsubocr.data.Settings
import com.abdulrahman.hardsubocr.ui.theme.Appearance
import com.abdulrahman.hardsubocr.ui.theme.Design
import com.abdulrahman.hardsubocr.ui.theme.ThemeMode
import com.abdulrahman.hardsubocr.ui.theme.swashTitle
import kotlin.math.max

/**
 * 3.0.26: the appearance page: light, dark or as the phone; and the app's look, each shown as a small
 * picture of the app in its own colours (in the mode in use), the chosen one marked. A choice takes
 * effect at once, the whole app crossfading to it.
 */
@Composable
internal fun AppearancePage(s: Settings) {
    SettingsCard("الوضع") {
        Segmented(
            ThemeMode.entries.map { it to it.title },
            Appearance.mode
        ) { Appearance.mode = it; s.themeMode = it }
        Hint(
            when (Appearance.mode) {
                ThemeMode.SYSTEM -> "يتبع وضع الجوال: فاتح في النهار وداكن في الليل إن كان الجوال يبدّل بينهما."
                ThemeMode.LIGHT -> "فاتح دائمًا، مهما كان وضع الجوال."
                ThemeMode.DARK -> "داكن دائمًا، مهما كان وضع الجوال."
            },
            Modifier.padding(top = 8.dp, start = 4.dp)
        )
    }
    SettingsCard("التصميم") {
        val dark = isDarkScheme()
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // two in a row on a phone, four on a wide page
            val perRow = if (maxWidth >= 560.dp) 4 else 2
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Design.entries.chunked(perRow).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { d ->
                            DesignTile(d, d == Appearance.design, dark, Modifier.weight(1f)) { Appearance.design = d; s.design = d }
                        }
                        repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        Hint("ألوان الحالة (جاهز، يعمل، خطأ) واحدة في كل التصاميم لأنها تحمل معنى.", Modifier.padding(top = 10.dp, start = 4.dp))
    }
}

/** One look as a small picture of the app: its background glow, a card, a chosen tile, the glass bar. */
@Composable
private fun DesignTile(d: Design, selected: Boolean, dark: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = remember(d, dark) { d.scheme(dark) }
    val app = MaterialTheme.colorScheme
    val ring by animateColorAsState(if (selected) app.primary else app.outlineVariant.copy(alpha = 0.5f), Motion.quick(), label = "designRing")
    val lift by animateFloatAsState(if (selected) 1f else 0f, Motion.soft(), label = "designLift")
    val src = remember { MutableInteractionSource() }
    Column(
        modifier
            .pressScale(src)
            .clip(RoundedCornerShape(22.dp))
            .selectable(selected = selected, interactionSource = src, indication = null, role = Role.RadioButton, onClick = onClick)
            .border((1.dp + 1.dp * lift), ring, RoundedCornerShape(22.dp))
            .padding(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.82f)
                .clip(RoundedCornerShape(17.dp))
                .drawBehind { drawPreview(c) }
        ) {
            if (selected) {
                Box(
                    Modifier
                        .padding(8.dp)
                        .size(22.dp)
                        .graphicsLayer { scaleX = lift; scaleY = lift; alpha = lift }
                        .background(c.primary, CircleShape)
                        .align(Alignment.TopStart),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Filled.Check, null, Modifier.size(15.dp), tint = c.onPrimary) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(swashTitle(d.title), style = MaterialTheme.typography.titleSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.weight(1f))
            Swatch(c.primary); Spacer(Modifier.width(3.dp)); Swatch(c.secondary)
        }
        Text(d.note, fontSize = 11.sp, color = app.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

@Composable
private fun Swatch(color: Color) {
    Box(Modifier.size(12.dp).background(color, CircleShape).border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape))
}

/** The miniature: drawn, not composed, so four of them cost nothing on scrolling. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPreview(c: ColorScheme) {
    val w = size.width
    val h = size.height
    val dark = c.background.luminance() < 0.5f
    val u = w / 100f
    drawRect(c.background)
    val r = max(w, h)
    drawCircle(Brush.radialGradient(listOf(c.primary.copy(alpha = if (dark) 0.22f else 0.18f), Color.Transparent), Offset(w * 0.85f, 0f), r * 0.7f), r * 0.7f, Offset(w * 0.85f, 0f))
    drawCircle(Brush.radialGradient(listOf(c.secondary.copy(alpha = if (dark) 0.12f else 0.12f), Color.Transparent), Offset(w * 0.1f, h * 0.95f), r * 0.6f), r * 0.6f, Offset(w * 0.1f, h * 0.95f))
    // the header: a title and the mark
    drawRoundRect(c.onBackground.copy(alpha = 0.85f), Offset(w * 0.30f, 9 * u), Size(w * 0.44f, 5 * u), CornerRadius(3 * u))
    drawRoundRect(c.onSurfaceVariant.copy(alpha = 0.5f), Offset(w * 0.40f, 17 * u), Size(w * 0.34f, 3 * u), CornerRadius(2 * u))
    drawRoundRect(Brush.linearGradient(listOf(c.primaryContainer, c.surfaceContainerLowest)), Offset(w * 0.79f, 7 * u), Size(13 * u, 13 * u), CornerRadius(4 * u))
    // the ready card
    val card = Offset(7 * u, 27 * u)
    val cardSize = Size(w - 14 * u, 26 * u)
    drawRoundRect(Brush.linearGradient(listOf(c.primaryContainer.copy(alpha = if (dark) 0.6f else 0.75f), c.surfaceContainer)), card, cardSize, CornerRadius(7 * u))
    drawRoundRect(c.primary.copy(alpha = 0.45f), card, cardSize, CornerRadius(7 * u), style = Stroke(0.6f * u))
    for (k in 0..2) {
        val y = card.y + 7 * u + k * 6 * u
        drawCircle(c.primary, 1.6f * u, Offset(card.x + cardSize.width - 6 * u, y))
        drawRoundRect(c.onSurface.copy(alpha = 0.55f), Offset(card.x + cardSize.width * 0.38f, y - 1.2f * u), Size(cardSize.width * 0.48f, 2.4f * u), CornerRadius(1.2f * u))
    }
    // two tiles, the chosen one in the primary
    val ty = 57 * u
    val tw = (w - 17 * u) / 2
    val th = 22 * u
    drawRoundRect(c.surfaceContainerHigh, Offset(7 * u, ty), Size(tw, th), CornerRadius(6 * u))
    drawRoundRect(c.primaryContainer.copy(alpha = 0.8f), Offset(10 * u + tw, ty), Size(tw, th), CornerRadius(6 * u))
    drawRoundRect(c.primary, Offset(10 * u + tw, ty), Size(tw, th), CornerRadius(6 * u), style = Stroke(0.8f * u))
    drawCircle(c.secondary, 3 * u, Offset(10 * u + tw + tw / 2, ty + 8 * u))
    drawCircle(c.onSurfaceVariant.copy(alpha = 0.6f), 3 * u, Offset(7 * u + tw / 2, ty + 8 * u))
    // the glass bar with its lens, and the start button
    // (right to left: the bar on the right, its first tab chosen; the start button on the left)
    val by = h - 17 * u
    val bh = 11 * u
    val bw = w * 0.58f
    val bx = w - 7 * u - bw
    drawRoundRect(c.surfaceContainerHighest.copy(alpha = if (dark) 0.85f else 0.9f), Offset(bx, by), Size(bw, bh), CornerRadius(bh / 2))
    drawRoundRect(Color.White.copy(alpha = if (dark) 0.18f else 0.9f), Offset(bx, by), Size(bw, bh), CornerRadius(bh / 2), style = Stroke(0.5f * u))
    drawRoundRect(c.primary.copy(alpha = 0.22f), Offset(bx + bw - 2 * u - w * 0.18f, by + 1.5f * u), Size(w * 0.18f, bh - 3 * u), CornerRadius((bh - 3 * u) / 2))
    drawCircle(c.primary, bh * 0.62f, Offset(7 * u + bh * 0.62f, by + bh / 2))
}
