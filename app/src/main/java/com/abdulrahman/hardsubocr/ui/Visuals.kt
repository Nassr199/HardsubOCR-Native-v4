package com.abdulrahman.hardsubocr.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import kotlinx.coroutines.delay
import kotlin.math.max

// ============================================================================ icons

/** The app's own icons (Material shapes, 24 × 24), so the tabs read as one set. */
object AppIcons {
    private fun icon(name: String, vararg paths: String): ImageVector = iconOf(name, false, *paths)

    /** [mirror]: turned round in a right-to-left layout (undo and redo point the way time runs in the text). */
    private fun iconOf(name: String, mirror: Boolean, vararg paths: String): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirror)
        for (d in paths) b.addPath(addPathNodes(d), fill = SolidColor(Color.Black))
        return b.build()
    }

    /** Subtitles: a screen with two lines of text — the extraction tab. */
    val Subtitles: ImageVector = icon(
        "subtitles",
        "M20,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2zM4,12h4v2H4v-2zM14,18H4v-2h10v2zM20,18h-4v-2h4v2zM20,14H10v-2h10v2z"
    )

    /** A dial: the processing tab. */
    val Activity: ImageVector = icon(
        "activity",
        "M16.24,7.76C15.07,6.59 13.54,6 12,6v6l-4.24,4.24c2.34,2.34 6.14,2.34 8.49,0 2.34,-2.34 2.34,-6.14 -0.01,-8.48zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8z"
    )

    /** Sliders: the settings tab. */
    val Tune: ImageVector = icon(
        "tune",
        "M3,17v2h6v-2H3zM3,5v2h10V5H3zM13,21v-2h8v-2h-8v-2h-2v6h2zM7,9v2H3v2h4v2h2V9H7zM21,13v-2H11v2h10zM15,9h2V7h4V5h-4V3h-2v6z"
    )

    val Play: ImageVector = icon("play", "M8,5v14l11,-7z")

    /** Stop: a square with soft corners. */
    val Stop: ImageVector = icon("stop", "M8,6h8c1.1,0 2,0.9 2,2v8c0,1.1 -0.9,2 -2,2H8c-1.1,0 -2,-0.9 -2,-2V8c0,-1.1 0.9,-2 2,-2z")

    // 3.0.26: the editor (Material Symbols shapes)

    /** A pen over lines of text: the editor tab. */
    val EditNote: ImageVector = icon(
        "editNote",
        "M3,10h11v2H3V10zM3,8h11V6H3V8zM3,16h7v-2H3V16zM18.01,12.87l0.71,-0.71c0.39,-0.39 1.02,-0.39 1.41,0l0.71,0.71c0.39,0.39 0.39,1.02 0,1.41l-0.71,0.71L18.01,12.87zM17.3,13.58l-5.3,5.3V21h2.12l5.3,-5.3L17.3,13.58z"
    )

    val Undo: ImageVector = iconOf(
        "undo", true,
        "M12.5,8c-2.65,0 -5.05,0.99 -6.9,2.6L2,7v9h9l-3.62,-3.62c1.39,-1.16 3.16,-1.88 5.12,-1.88 3.54,0 6.55,2.31 7.6,5.5l2.37,-0.78C21.08,11.03 17.15,8 12.5,8z"
    )

    val Redo: ImageVector = iconOf(
        "redo", true,
        "M18.4,10.6C16.55,8.99 14.15,8 11.5,8c-4.65,0 -8.58,3.03 -9.96,7.22L3.9,16c1.05,-3.19 4.05,-5.5 7.6,-5.5 1.95,0 3.73,0.72 5.12,1.88L13,16h9V7l-3.6,3.6z"
    )

    /** A floppy disk: save. */
    val Save: ImageVector = icon(
        "save",
        "M17,3H5c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2V7l-4,-4zM12,19c-1.66,0 -3,-1.34 -3,-3s1.34,-3 3,-3 3,1.34 3,3 -1.34,3 -3,3zM15,9H5V5h10v4z"
    )

    /** Two lines becoming one: merge with the next cue. */
    val Merge: ImageVector = icon(
        "merge",
        "M17,20.41L18.41,19 15,15.59 13.59,17 17,20.41zM7.5,8H11v5.59L5.59,19 7,20.41l6,-6V8h3.5L12,3.5 7.5,8z"
    )

    /** One line becoming two: split the cue. */
    val Split: ImageVector = icon(
        "split",
        "M14,4l2.29,2.29 -2.88,2.88 1.42,1.42 2.88,-2.88L20,10V4h-6zM10,4H4v6l2.29,-2.29 4.71,4.7V20h2v-8.41l-5.29,-5.3L10,4z"
    )

    /** A line with a plus: insert a cue after this one. */
    val Insert: ImageVector = icon(
        "insert",
        "M14,10H3v2h11V10zM14,6H3v2h11V6zM18,14v-4h-2v4h-4v2h4v4h2v-4h4v-2H18zM3,16h7v-2H3V16z"
    )

    /** Arrows both ways: the direction of a right-to-left line. */
    val Direction: ImageVector = icon(
        "direction",
        "M6.99,11L3,15l3.99,4v-3H14v-2H6.99v-3zM21,9l-3.99,-4v3H10v2h7.01v3L21,9z"
    )

    /** A picture: the subtitle images. */
    val Image: ImageVector = icon(
        "image",
        "M21,19V5c0,-1.1 -0.9,-2 -2,-2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2zM8.5,13.5l2.5,3.01L14.5,12l4.5,6H5l3.5,-4.5z"
    )

    /** A file with a fold: open a subtitle file. */
    val FileOpen: ImageVector = icon(
        "fileOpen",
        "M15,22H6c-1.1,0 -2,-0.9 -2,-2V4c0,-1.1 0.9,-2 2,-2h8l6,6v6h-2V9h-5V4H6v16h9V22zM19,21.66v-2.24l2.95,2.95 1.41,-1.41L20.41,18h2.24v-2H17v5.66H19z"
    )

    /** A clock with an arrow: match the times to the picture. */
    val Sync: ImageVector = icon(
        "sync",
        "M12,4V1L8,5l4,4V6c3.31,0 6,2.69 6,6 0,1.01 -0.25,1.97 -0.7,2.8l1.46,1.46C19.54,15.03 20,13.57 20,12c0,-4.42 -3.58,-8 -8,-8zM12,18c-3.31,0 -6,-2.69 -6,-6 0,-1.01 0.25,-1.97 0.7,-2.8L5.24,7.74C4.46,8.97 4,10.43 4,12c0,4.42 3.58,8 8,8v3l4,-4 -4,-4v3z"
    )

    // 3.0.27: the extraction tab's own marks, in place of emoji

    /** A page in a scanner's corners: the reading engine. */
    val Scan: ImageVector = icon(
        "scan",
        "M7,3H4v3H2V1h5V3zM22,6V1h-5v2h3v3H22zM7,21H4v-3H2v5h5V21zM20,18v3h-3v2h5v-5H20zM17,6H7v12h10V6zM19,18c0,1.1 -0.9,2 -2,2H7c-1.1,0 -2,-0.9 -2,-2V6c0,-1.1 0.9,-2 2,-2h10c1.1,0 2,0.9 2,2V18zM15,8H9v2h6V8zM15,11H9v2h6V11zM15,14H9v2h6V14z"
    )

    /** A folder: a folder of pictures. */
    val Folder: ImageVector = icon(
        "folder",
        "M10,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8l-2,-2z"
    )

    /** A folder in front of another: many folders (whole episodes). */
    val Folders: ImageVector = icon(
        "folders",
        "M3,4h4.5l2,2H17v1.5H9c-1.1,0 -2,0.9 -2,2V17H4c-0.55,0 -1,-0.45 -1,-1V4z",
        "M10,9h3.5l2,2H21c0.55,0 1,0.45 1,1v7c0,0.55 -0.45,1 -1,1H10c-0.55,0 -1,-0.45 -1,-1v-9c0,-0.55 0.45,-1 1,-1z"
    )

    /** A clapperboard: a video. */
    val Movie: ImageVector = icon(
        "movie",
        "M18,4l2,4h-3l-2,-4h-2l2,4h-3l-2,-4H8l2,4H7L5,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V4h-4z"
    )

    /** A tray with an arrow into it: where the subtitles are saved. */
    val SaveTo: ImageVector = icon(
        "saveTo",
        "M19,12v7H5v-7H3v7c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2v-7h-2zM13,12.67l2.59,-2.58L17,11.5l-5,5 -5,-5 1.41,-1.41L11,12.67V3h2z"
    )

    /** A picture under a magnifier: Google Lens (a generic mark, not Google's logo). */
    val ImageSearch: ImageVector = icon(
        "imageSearch",
        "M18,13v7H4V6h5.02c0.05,-0.71 0.22,-1.38 0.48,-2H4c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2v-5l-2,-2zM16.5,18h-11l2.75,-3.53 1.96,2.36 2.75,-3.54zM19.3,8.89c0.44,-0.7 0.7,-1.51 0.7,-2.39C20,4.01 17.99,2 15.5,2S11,4.01 11,6.5s2.01,4.5 4.49,4.5c0.88,0 1.7,-0.26 2.39,-0.7L21,13.42 22.42,12 19.3,8.89zM15.5,9C14.12,9 13,7.88 13,6.5S14.12,4 15.5,4 18,5.12 18,6.5 16.88,9 15.5,9z"
    )

    /** An eye: Google Vision. */
    val Eye: ImageVector = icon(
        "eye",
        "M12,4.5C7,4.5 2.73,7.61 1,12c1.73,4.39 6,7.5 11,7.5s9.27,-3.11 11,-7.5c-1.73,-4.39 -6,-7.5 -11,-7.5zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5zM12,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3 3,-1.34 3,-3 -1.34,-3 -3,-3z"
    )

    /** Sparkles: Gemini. */
    val Sparkle: ImageVector = icon(
        "sparkle",
        "M19,9l1.25,-2.75L23,5l-2.75,-1.25L19,1l-1.25,2.75L15,5l2.75,1.25L19,9zM11.5,9.5L9,4 6.5,9.5 1,12l5.5,2.5L9,20l2.5,-5.5L17,12l-5.5,-2.5zM19,15l-1.25,2.75L15,19l2.75,1.25L19,23l1.25,-2.75L23,19l-2.75,-1.25L19,15z"
    )

    /** A globe: OpenRouter's many models. */
    val Globe: ImageVector = icon(
        "globe",
        "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM11,19.93c-3.95,-0.49 -7,-3.85 -7,-7.93 0,-0.62 0.08,-1.21 0.21,-1.79L9,15v1c0,1.1 0.9,2 2,2v1.93zM17.9,17.39c-0.26,-0.81 -1,-1.39 -1.9,-1.39h-1v-3c0,-0.55 -0.45,-1 -1,-1H8v-2h2c0.55,0 1,-0.45 1,-1V7h2c1.1,0 2,-0.9 2,-2v-0.41c2.93,1.19 5,4.06 5,7.41 0,2.08 -0.8,3.97 -2.1,5.39z"
    )

    /** A key: an API key to enter. */
    val Key: ImageVector = icon(
        "key",
        "M12.65,10C11.83,7.67 9.61,6 7,6c-3.31,0 -6,2.69 -6,6s2.69,6 6,6c2.61,0 4.83,-1.67 5.65,-4H17v4h4v-4h2v-4H12.65zM7,14c-1.1,0 -2,-0.9 -2,-2s0.9,-2 2,-2 2,0.9 2,2 -0.9,2 -2,2z"
    )

    /** Two bars: pause. */
    val Pause: ImageVector = icon("pause", "M6,19h4V5H6v14zM14,5v14h4V5h-4z")

    /** A clapperboard with a link: a video for the editor. */
    val VideoLink: ImageVector = icon(
        "videoLink",
        "M18,4l2,4h-3l-2,-4h-2l2,4h-3l-2,-4H8l2,4H7L5,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V4h-4z"
    )

    /** A tick: everything is ready. */
    val Done: ImageVector = icon(
        "done",
        "M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z"
    )
}

// ============================================================================ entrance

/** Whether the app's first screen has risen in (see [reveal]). */
object RevealGate {
    @Volatile var passed = false
}

/**
 * Entrance of a card or a row: it rises 24 dp, fades in and settles from 97 % on a soft spring, one
 * after another in reading order ([index] × 45 ms, the first eight). Runs when the element first
 * appears — a tab or a page opening — and again when [key] changes.
 */
@Composable
fun Modifier.reveal(index: Int, key: Any? = Unit): Modifier {
    // 3.0.27: only the app's first screen rises card by card. A tab or page opened later already
    // moves as a whole (fade-through, shared axis); a second motion on every card of it made each
    // switch long and uneven.
    val skip = remember(key) { RevealGate.passed && key == Unit }
    if (skip) return this
    val a = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        delay(30L * index.coerceIn(0, 8))
        a.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = 500f))
        RevealGate.passed = true
    }
    val rise = with(LocalDensity.current) { 16.dp.toPx() }
    return this.graphicsLayer {
        val v = a.value
        alpha = v.coerceIn(0f, 1f)
        translationY = (1f - v) * rise
        val s = 0.97f + 0.03f * v
        scaleX = s; scaleY = s
    }
}

// ============================================================================ background

/**
 * The surface under every tab: the theme's background with two soft glows (teal from the top
 * corner, amber low on the other side). Static — nothing redraws while a long job runs — and it is
 * what the frosted bar shows when nothing scrolls under it.
 */
@Composable
fun AppBackground(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val dark = isDarkScheme()
    val teal = scheme.primary.copy(alpha = if (dark) 0.16f else 0.12f)
    val amber = scheme.secondary.copy(alpha = if (dark) 0.07f else 0.08f)
    Box(
        modifier
            .fillMaxSize()
            .background(scheme.background)
            .drawBehind {
                val r = max(size.width, size.height)
                drawCircle(Brush.radialGradient(listOf(teal, Color.Transparent), Offset(size.width * 0.85f, 0f), r * 0.65f), r * 0.65f, Offset(size.width * 0.85f, 0f))
                drawCircle(Brush.radialGradient(listOf(amber, Color.Transparent), Offset(size.width * 0.1f, size.height * 0.92f), r * 0.55f), r * 0.55f, Offset(size.width * 0.1f, size.height * 0.92f))
            }
    )
}
