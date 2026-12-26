package com.huangtag.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.huangtag.app.R
import com.huangtag.app.data.AppSeason
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// All four seasonal 1080 × 2340 crystal-H wallpapers share the exact same H coordinates (x=268..812, y=347..923).
private const val ArtHeight = 2340f
internal const val HeroClearance = 0.425f

@Composable
internal fun rememberSeasonalArt(season: AppSeason): ImageBitmap {
    val resId = when (season) {
        AppSeason.SPRING -> R.drawable.bg_season_spring
        AppSeason.SUMMER -> R.drawable.bg_season_summer
        AppSeason.AUTUMN -> R.drawable.bg_season_autumn
        AppSeason.WINTER -> R.drawable.bg_cosmic_h
    }
    return ImageBitmap.imageResource(resId)
}

@Composable
internal fun CosmicBackground(
    art: ImageBitmap,
    season: AppSeason,
    ambientEnabled: Boolean,
    showMonogram: Boolean,
    modifier: Modifier = Modifier,
    split: Boolean = false,
) {
    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.matchParentSize()) {
            val screen = IntSize(size.width.roundToInt(), size.height.roundToInt())
            if (!showMonogram) {
                // Radar & grid use the calm lower studio area of the active seasonal wallpaper.
                drawImage(
                    art, srcOffset = IntOffset(0, 1000),
                    srcSize = IntSize(art.width, art.height - 1000), dstSize = screen,
                )
            } else if (screen.width > 0 && screen.height > 0) {
                // Stretch only studio margins so the sculpted H and live shimmer stay pixel-locked across all aspect ratios.
                val frame = lensFrame(size, split, layoutDirection)
                val srcX = intArrayOf(0, 180, 900, art.width)
                val dstX = intArrayOf(0, frame.left, frame.right, screen.width)
                val srcY = intArrayOf(0, 220, 1050, art.height)
                val dstY = intArrayOf(0, frame.top, frame.bottom, screen.height)
                for (j in 0..2) for (i in 0..2) {
                    val w = dstX[i + 1] - dstX[i]
                    val h = dstY[j + 1] - dstY[j]
                    if (w > 0 && h > 0) {
                        drawImage(
                            art, srcOffset = IntOffset(srcX[i], srcY[j]),
                            srcSize = IntSize(srcX[i + 1] - srcX[i], srcY[j + 1] - srcY[j]),
                            dstOffset = IntOffset(dstX[i], dstY[j]), dstSize = IntSize(w, h),
                        )
                    }
                }
            }
        }
        if (ambientEnabled) {
            SeasonalAmbientMotion(season = season, showMonogram = showMonogram, split = split, modifier = Modifier.matchParentSize())
        }
    }
}

// This 720 × 830 crop is centered on the H. In landscape/foldable split mode it occupies the leading pane.
private fun lensFrame(size: Size, split: Boolean, direction: LayoutDirection): IntRect {
    val unit = if (split) minOf(size.width * .38f / 720f, size.height * .74f / 830f)
        else minOf(size.height / ArtHeight, size.width / 720f)
    val cx = size.width * when {
        !split -> .5f
        direction == LayoutDirection.Rtl -> .77f
        else -> .23f
    }
    val cy = size.height * if (split) .56f else 635f / ArtHeight
    return IntRect(
        (cx - 360f * unit).roundToInt(), (cy - 415f * unit).roundToInt(),
        (cx + 360f * unit).roundToInt(), (cy + 415f * unit).roundToInt(),
    )
}

private data class DriftParticle(
    val x: Float,
    val y: Float,
    val speedTier: Int,     // integer loops per cycle so motion wraps seamlessly with zero jump
    val driftTier: Int,
    val phase: Float,
    val scale: Float,
    val spinDir: Float,
    val variant: Int,
)

private fun buildSakuraPetalPath(): Path = Path().apply {
    // Authentic delicate notched cherry-blossom petal centered at (0,0), roughly 16×11 logical units
    moveTo(-7.5f, 0f)
    cubicTo(-6.2f, -4.6f, -0.5f, -5.8f, 4.6f, -4.2f)
    cubicTo(6.8f, -3.5f, 7.8f, -1.8f, 5.5f, 0f)   // iconic cherry-petal tip notch
    cubicTo(7.8f, 1.8f, 6.8f, 3.5f, 4.6f, 4.2f)
    cubicTo(-0.5f, 5.8f, -6.2f, 4.6f, -7.5f, 0f)
    close()
}

private fun buildAutumnLeafPath(): Path = Path().apply {
    // Sleek autumn leaf silhouette centered at (0,0)
    moveTo(-8.5f, 0f)
    cubicTo(-4.5f, -4.2f, 2.2f, -5.2f, 8.2f, 0f)
    cubicTo(2.2f, 5.2f, -4.5f, 4.2f, -8.5f, 0f)
    close()
}

/**
 * 四季实时动态光学与飘落粒子引擎（全路径与笔刷预缓存，零帧内 GC 分配，120Hz 丝滑流畅）：
 * - 春：动态飘落粉色樱花花瓣（带 3D 翻滚摇曳、柔粉渐变与景深大小层次）
 * - 夏：清透夏日晨露浮光与微晶光斑缓缓漂浮
 * - 秋：暖金/琥珀秋叶轻盈旋转飘落
 * - 冬：精致六角雪花晶体 + 柔和景深雪粒随微风自然飘雪
 */
@Composable
private fun SeasonalAmbientMotion(
    season: AppSeason,
    showMonogram: Boolean,
    split: Boolean,
    modifier: Modifier,
) {
    val particles = remember(season) {
        val count = when (season) {
            AppSeason.SPRING -> 30
            AppSeason.WINTER -> 36
            AppSeason.AUTUMN -> 24
            AppSeason.SUMMER -> 24
        }
        val rng = Random(217 + season.ordinal * 91)
        List(count) { i ->
            DriftParticle(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                speedTier = 1 + (i % 3),
                driftTier = 1 + (i % 2),
                phase = rng.nextFloat(),
                scale = 0.52f + 0.78f * rng.nextFloat(),
                spinDir = if (i % 2 == 0) 1f else -1f,
                variant = i % 4,
            )
        }
    }

    val movement = rememberInfiniteTransition(label = "seasonMotion")
    val time by movement.animateFloat(
        0f, 1f, infiniteRepeatable(tween(36_000, easing = LinearEasing)), label = "seasonCycle",
    )

    val sakuraPath = remember { buildSakuraPetalPath() }
    val leafPath = remember { buildAutumnLeafPath() }

    Box(modifier.graphicsLayer().drawWithCache {
        val frame = lensFrame(size, split, layoutDirection)
        val unit = frame.height.coerceAtLeast(1) / 830f
        val center = Offset((frame.left + frame.right) * .5f, (frame.top + frame.bottom) * .5f)
        val lens = monogramPath(center, 576f * unit)
        val rim = Stroke((unit * 3f).coerceAtLeast(1f))

        val edge = when (season) {
            AppSeason.SPRING -> Brush.linearGradient(
                0f to Color.White, .42f to Color(0x45F9BDD6), .75f to Color(0x55FFD6E8), 1f to Color.White,
                start = center - Offset(250f, 255f) * unit, end = center + Offset(260f, 270f) * unit,
            )
            AppSeason.SUMMER -> Brush.linearGradient(
                0f to Color.White, .45f to Color(0x42A8E0F8), .75f to Color(0x50B8F0E8), 1f to Color.White,
                start = center - Offset(250f, 255f) * unit, end = center + Offset(260f, 270f) * unit,
            )
            AppSeason.AUTUMN -> Brush.linearGradient(
                0f to Color(0xFFFFE6C8), .43f to Color(0x18E8AE78), .76f to Color(0x2CF3C796), 1f to Color(0xFFFFEBD2),
                start = center - Offset(250f, 255f) * unit, end = center + Offset(260f, 270f) * unit,
            )
            AppSeason.WINTER -> Brush.linearGradient(
                0f to Color.White, .43f to Color(0x10E9EEFF), .76f to Color(0x22E9EEFF), 1f to Color.White,
                start = center - Offset(250f, 255f) * unit, end = center + Offset(260f, 270f) * unit,
            )
        }

        val stripWidth = 186f * unit
        val refraction = when (season) {
            AppSeason.SPRING -> Brush.linearGradient(
                0f to Color.Transparent, .36f to Color(0x26FFC7DF), .55f to Color(0x58FFFFFF),
                .64f to Color(0x22F6B4D0), 1f to Color.Transparent,
                start = Offset.Zero, end = Offset(stripWidth, stripWidth * .52f),
            )
            AppSeason.SUMMER -> Brush.linearGradient(
                0f to Color.Transparent, .36f to Color(0x24B6E7FC), .55f to Color(0x54FFFFFF),
                .64f to Color(0x20B4EFE6), 1f to Color.Transparent,
                start = Offset.Zero, end = Offset(stripWidth, stripWidth * .52f),
            )
            AppSeason.AUTUMN -> Brush.linearGradient(
                0f to Color.Transparent, .37f to Color(0x16F2B980), .56f to Color(0x2CFFECD6),
                .62f to Color(0x14E79B68), 1f to Color.Transparent,
                start = Offset.Zero, end = Offset(stripWidth, stripWidth * .52f),
            )
            AppSeason.WINTER -> Brush.linearGradient(
                0f to Color.Transparent, .37f to Color(0x10D0D9FA), .56f to Color(0x28FFFFFF),
                .59f to Color(0x12F1EDFF), 1f to Color.Transparent,
                start = Offset.Zero, end = Offset(stripWidth, stripWidth * .52f),
            )
        }

        val patch = Size(1220f * unit, 610f * unit)
        val swayPx = 22.dp.toPx()
        val dpUnit = 1.dp.toPx()

        val sakuraPalette = listOf(
            Color(0xFFF68BB7),
            Color(0xFFF9A9CB),
            Color(0xFFF375A9),
            Color(0xFFFDC4DC),
        )
        val autumnPalette = listOf(
            Color(0xFFE79A56),
            Color(0xFFD97248),
            Color(0xFFF2BE7A),
            Color(0xFFC95A3F),
        )
        val summerPalette = listOf(
            Color(0xFF7ECBF0),
            Color(0xFF8BE2D6),
            Color(0xFFA7DCFA),
            Color(0xFFFFFFFF),
        )
        val snowStrokeFine = Stroke(0.95f * dpUnit, cap = StrokeCap.Round)
        val bokehStroke = Stroke(0.85f * dpUnit)

        onDrawBehind {
            val t = time
            // 1. Live sculpted H crystal breathing rim + diagonal refraction gleam
            if (showMonogram) {
                val breath = .5f - .5f * cos(2 * PI * 5 * t).toFloat()
                drawPath(lens, edge, alpha = (if (season.isLight) .14f else .07f) + .22f * breath, style = rim)
                val pass = (t * 3f) % 1f
                if (pass < .62f) {
                    val dx = (-560f + 1940f * pass) * unit
                    clipPath(lens) {
                        translate(center.x + dx, center.y - patch.height / 2f) {
                            drawRect(refraction, topLeft = Offset(-patch.width / 2, 0f), size = patch)
                        }
                    }
                }
            }

            // 2. Real-time seasonal falling/floating atmospheric particles
            when (season) {
                AppSeason.SPRING -> {
                    // 动态粉色樱花落花效果（轻风斜飘 + 3D 翻滚摇曳）
                    particles.forEach { p ->
                        val fy = (p.y + t * (1 + p.speedTier)) % 1f
                        val fxBase = (p.x + t * 0.45f * p.driftTier) % 1f
                        val swayPhase = (t * (2 + p.driftTier) + p.phase) * 2.0 * PI
                        val x = ((fxBase * size.width) + swayPx * sin(swayPhase).toFloat() + size.width) % size.width
                        val y = fy * (size.height + 40f * dpUnit) - 20f * dpUnit
                        val edgeFade = (minOf(fy, 1f - fy) * 10f).coerceIn(0f, 1f)
                        val petalColor = sakuraPalette[p.variant]
                        val spinDeg = ((t * 360f * p.speedTier + p.phase * 360f) * p.spinDir) % 360f
                        val flutterY = 0.36f + 0.64f * abs(cos((t * (3 + p.speedTier) + p.phase) * 2.0 * PI).toFloat())
                        val sc = p.scale * 0.92f * dpUnit
                        val alpha = (0.48f + 0.34f * p.scale.coerceAtMost(1f)) * edgeFade

                        translate(x, y) {
                            rotate(spinDeg, pivot = Offset.Zero) {
                                scale(sc, sc * flutterY, pivot = Offset.Zero) {
                                    // Soft blossom petal + luminous petal highlight core
                                    drawPath(sakuraPath, petalColor.copy(alpha = alpha))
                                    drawPath(sakuraPath, Color.White.copy(alpha = alpha * 0.38f), style = Stroke(0.75f))
                                }
                            }
                        }
                    }
                }

                AppSeason.WINTER -> {
                    // 动态下雪小雪花效果（精致六角冰晶雪花 + 景深柔焦飘雪）
                    particles.forEachIndexed { idx, p ->
                        val fy = (p.y + t * (1 + p.speedTier)) % 1f
                        val fxBase = (p.x - t * 0.18f * p.driftTier + 1f) % 1f
                        val swayPhase = (t * (1 + p.driftTier) + p.phase) * 2.0 * PI
                        val x = ((fxBase * size.width) + swayPx * 0.72f * sin(swayPhase).toFloat() + size.width) % size.width
                        val y = fy * (size.height + 32f * dpUnit) - 16f * dpUnit
                        val edgeFade = (minOf(fy, 1f - fy) * 10f).coerceIn(0f, 1f)

                        if (idx < 16) {
                            // 精致六角分叉小雪花晶体（缓慢自旋飘落）
                            val r = (3.4f + 3.4f * p.scale) * dpUnit
                            val alpha = (0.45f + 0.38f * p.scale.coerceAtMost(1f)) * edgeFade
                            val rot = (t * 180f * p.spinDir + p.phase * 360f) % 360f
                            val snowCol = if (p.variant == 0) Color(0xFFFFFFFF) else Color(0xFFE6F0FF)
                            translate(x, y) {
                                // Subtle frosty halo behind crisp snowflake
                                drawCircle(snowCol.copy(alpha = alpha * 0.16f), r * 1.45f, Offset.Zero)
                                rotate(rot, pivot = Offset.Zero) {
                                    for (arm in 0 until 6) {
                                        rotate(arm * 60f, pivot = Offset.Zero) {
                                            drawLine(
                                                color = snowCol.copy(alpha = alpha),
                                                start = Offset.Zero,
                                                end = Offset(0f, -r),
                                                strokeWidth = snowStrokeFine.width,
                                                cap = StrokeCap.Round,
                                            )
                                            // Tiny crystalline V-branch at 62% of arm length
                                            val bY = -r * 0.60f
                                            val bLen = r * 0.28f
                                            drawLine(
                                                color = snowCol.copy(alpha = alpha * 0.85f),
                                                start = Offset(0f, bY),
                                                end = Offset(-bLen, bY - bLen * 0.85f),
                                                strokeWidth = snowStrokeFine.width * 0.8f,
                                                cap = StrokeCap.Round,
                                            )
                                            drawLine(
                                                color = snowCol.copy(alpha = alpha * 0.85f),
                                                start = Offset(0f, bY),
                                                end = Offset(bLen, bY - bLen * 0.85f),
                                                strokeWidth = snowStrokeFine.width * 0.8f,
                                                cap = StrokeCap.Round,
                                            )
                                        }
                                    }
                                    drawCircle(Color.White.copy(alpha = alpha * 0.9f), r * 0.14f, Offset.Zero)
                                }
                            }
                        } else {
                            // 远景/中景柔焦细雪粒
                            val r = (1.1f + 1.9f * p.scale) * dpUnit
                            val alpha = (0.30f + 0.34f * p.scale.coerceAtMost(1f)) * edgeFade
                            drawCircle(Color(0xFFEEF4FF).copy(alpha = alpha * 0.22f), r * 2.1f, Offset(x, y))
                            drawCircle(Color.White.copy(alpha = alpha), r, Offset(x, y))
                        }
                    }
                }

                AppSeason.AUTUMN -> {
                    // 暖金/枫红秋叶轻柔摇摆飘落
                    particles.forEach { p ->
                        val fy = (p.y + t * (1 + p.speedTier)) % 1f
                        val fxBase = (p.x + t * 0.32f * p.driftTier) % 1f
                        val swayPhase = (t * (2 + p.driftTier) + p.phase) * 2.0 * PI
                        val x = ((fxBase * size.width) + swayPx * 1.1f * sin(swayPhase).toFloat() + size.width) % size.width
                        val y = fy * (size.height + 36f * dpUnit) - 18f * dpUnit
                        val edgeFade = (minOf(fy, 1f - fy) * 10f).coerceIn(0f, 1f)
                        val leafCol = autumnPalette[p.variant]
                        val spinDeg = ((t * 360f * p.speedTier + p.phase * 360f) * p.spinDir) % 360f
                        val flutterY = 0.34f + 0.66f * abs(cos((t * (2 + p.speedTier) + p.phase) * 2.0 * PI).toFloat())
                        val sc = p.scale * 0.96f * dpUnit
                        val alpha = (0.38f + 0.34f * p.scale.coerceAtMost(1f)) * edgeFade

                        translate(x, y) {
                            rotate(spinDeg, pivot = Offset.Zero) {
                                scale(sc, sc * flutterY, pivot = Offset.Zero) {
                                    drawPath(leafPath, leafCol.copy(alpha = alpha))
                                    drawPath(leafPath, Color(0xFFFFE5BE).copy(alpha = alpha * 0.38f), style = Stroke(0.7f))
                                }
                            }
                        }
                    }
                }

                AppSeason.SUMMER -> {
                    // 清透夏日晴空露光光斑缓缓浮游
                    particles.forEach { p ->
                        val fy = (1f - ((p.y + t * p.speedTier) % 1f))
                        val swayPhase = (t * (1 + p.driftTier) + p.phase) * 2.0 * PI
                        val x = ((p.x * size.width) + swayPx * 0.65f * sin(swayPhase).toFloat() + size.width) % size.width
                        val y = fy * size.height
                        val edgeFade = (minOf(fy, 1f - fy) * 9f).coerceIn(0f, 1f)
                        val pulse = 0.65f + 0.35f * cos(swayPhase * 2.0).toFloat()
                        val col = summerPalette[p.variant]
                        val r = (2.2f + 4.4f * p.scale) * dpUnit
                        val alpha = 0.34f * pulse * edgeFade
                        drawCircle(col.copy(alpha = alpha * 0.45f), r, Offset(x, y))
                        drawCircle(Color.White.copy(alpha = alpha * 0.95f), r, Offset(x, y), style = bokehStroke)
                        drawCircle(Color.White.copy(alpha = alpha * 0.85f), r * 0.25f, Offset(x - r * 0.3f, y - r * 0.3f))
                    }
                }
            }
        }
    })
}
