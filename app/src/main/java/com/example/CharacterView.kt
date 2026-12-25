package com.example

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.example.ui.theme.MoodHappyTint
import com.example.ui.theme.MoodNeutralTint
import com.example.ui.theme.MoodSadTint
import com.example.ui.theme.NovaVioletPrimary
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val SHEET_COLS = 4
private const val SHEET_ROWS = 4

@SuppressLint("DiscouragedApi")
private fun loadNovaSpriteSheet(context: Context): Bitmap? {
    val resId = context.resources.getIdentifier("nova_sheet", "drawable", context.packageName)
    if (resId == 0) return null
    return runCatching {
        BitmapFactory.decodeResource(context.resources, resId)
    }.getOrNull()
}

/**
 * Renders Nova's 4x4 animated sprite sheet (256x256 frames: row 0 idle, row 1 listening,
 * row 2 talking, row 3 working) with a subtle mood aura & tint.
 * Gracefully renders a friendly star placeholder if res/drawable/nova_sheet.png is missing.
 */
@Composable
fun CharacterView(
    animationState: NovaAnimationState,
    mood: NovaMood,
    modifier: Modifier = Modifier,
    contentDescriptionText: String? = null,
    showMoodGlow: Boolean = true,
) {
    val context = LocalContext.current
    val spriteBitmap = remember(context) { loadNovaSpriteSheet(context)?.asImageBitmap() }

    val frameIntervalMs = when (animationState) {
        NovaAnimationState.IDLE -> 380L
        NovaAnimationState.LISTENING -> 210L
        NovaAnimationState.TALKING -> 145L
        NovaAnimationState.WORKING -> 185L
    }

    var currentCol by remember(animationState) { mutableIntStateOf(0) }
    LaunchedEffect(animationState, frameIntervalMs) {
        while (true) {
            delay(frameIntervalMs)
            currentCol = (currentCol + 1) % SHEET_COLS
        }
    }

    val auraColor by animateColorAsState(
        targetValue = when (mood) {
            NovaMood.NEUTRAL -> MoodNeutralTint
            NovaMood.HAPPY -> MoodHappyTint
            NovaMood.SAD -> MoodSadTint
        },
        animationSpec = tween(durationMillis = 600),
        label = "nova_mood_aura",
    )

    val tintFilter = remember(mood, auraColor) {
        when (mood) {
            NovaMood.NEUTRAL -> null
            NovaMood.HAPPY -> ColorFilter.tint(auraColor.copy(alpha = 0.16f), BlendMode.SrcAtop)
            NovaMood.SAD -> ColorFilter.tint(auraColor.copy(alpha = 0.28f), BlendMode.SrcAtop)
        }
    }

    Box(
        modifier = modifier.then(
            if (contentDescriptionText != null) {
                Modifier.semantics { contentDescription = contentDescriptionText }
            } else {
                Modifier
            },
        ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDim = min(size.width, size.height)
            val center = Offset(size.width / 2f, size.height / 2f)

            if (showMoodGlow) {
                val glowRadius = minDim * when (animationState) {
                    NovaAnimationState.TALKING -> 0.50f
                    NovaAnimationState.LISTENING -> 0.48f
                    NovaAnimationState.WORKING -> 0.47f
                    NovaAnimationState.IDLE -> 0.43f
                }
                val glowAlpha = when (animationState) {
                    NovaAnimationState.TALKING -> 0.42f
                    NovaAnimationState.LISTENING -> 0.36f
                    NovaAnimationState.WORKING -> 0.34f
                    NovaAnimationState.IDLE -> 0.24f
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(auraColor.copy(alpha = glowAlpha), Color.Transparent),
                        center = center,
                        radius = glowRadius,
                    ),
                    radius = glowRadius,
                    center = center,
                )
            }

            if (spriteBitmap != null && spriteBitmap.width >= SHEET_COLS && spriteBitmap.height >= SHEET_ROWS) {
                val cellW = spriteBitmap.width / SHEET_COLS
                val cellH = spriteBitmap.height / SHEET_ROWS
                val row = animationState.rowIndex.coerceIn(0, SHEET_ROWS - 1)
                val col = currentCol.coerceIn(0, SHEET_COLS - 1)

                val drawSize = (minDim * 0.94f).toInt().coerceAtLeast(1)
                val dstX = ((size.width - drawSize) / 2f).toInt()
                val dstY = ((size.height - drawSize) / 2f).toInt()

                drawImage(
                    image = spriteBitmap,
                    srcOffset = IntOffset(col * cellW, row * cellH),
                    srcSize = IntSize(cellW, cellH),
                    dstOffset = IntOffset(dstX, dstY),
                    dstSize = IntSize(drawSize, drawSize),
                    colorFilter = tintFilter,
                    filterQuality = FilterQuality.High,
                )
            } else {
                // Fallback placeholder star if res/drawable/nova_sheet.png is missing
                val pulse = 1f + 0.06f * sin(currentCol * (PI / 2.0)).toFloat()
                val outerR = minDim * 0.36f * pulse
                val innerR = outerR * 0.48f
                val starPath = Path().apply {
                    for (i in 0 until 10) {
                        val angle = (-PI / 2.0) + i * (PI / 5.0)
                        val r = if (i % 2 == 0) outerR else innerR
                        val px = center.x + (cos(angle) * r).toFloat()
                        val py = center.y + (sin(angle) * r).toFloat()
                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                    }
                    close()
                }
                val fill = when (mood) {
                    NovaMood.HAPPY -> Color(0xFFFFD6A5)
                    NovaMood.SAD -> Color(0xFFB3CCE8)
                    NovaMood.NEUTRAL -> NovaVioletPrimary.copy(alpha = 0.85f)
                }
                drawPath(path = starPath, color = fill)
                drawCircle(color = Color.White, radius = minDim * 0.045f, center = Offset(center.x - minDim * 0.08f, center.y - minDim * 0.02f))
                drawCircle(color = Color.White, radius = minDim * 0.045f, center = Offset(center.x + minDim * 0.08f, center.y - minDim * 0.02f))
            }
        }
    }
}
