package com.huangtag.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.huangtag.app.data.AppSeason
import com.huangtag.app.data.TagCategory

/**
 * Apple iOS 26 双极性液态玻璃色彩系统：
 * - 亮色四季（春·亮白落樱 / 夏·晴白微光）：纯净通透白水晶玻璃 + 锐利纯白镜面高光 + 清晰墨黑文字
 * - 暗色四季（秋·暗夜落枫 / 冬·曜石飘雪）：熏黑通透光学玻璃 + 银白/琥珀曲面高光 + 莹白文字
 */
data class GlassPalette(
    val isLight: Boolean,
    val backdrop: Color,
    val inkStrong: Color,
    val ink: Color,
    val subtext: Color,
    val muted: Color,
    val accent: Color,
    val positive: Color,
    val warning: Color,
    val danger: Color,
    val divider: Color,
    val pillBody: Color,
    val heroBody: Color,
    val panelBody: Color,
    val controlBody: Color,
    val lowerAmbient: Color,
    val edgeContrast: Color,
    val dialogBacking: Color,
)

val WinterGlassPalette = GlassPalette(
    isLight = false,
    backdrop = Color(0xFF040508),
    inkStrong = Color(0xFFFFFFFF),
    ink = Color(0xFFFAFAFC),
    subtext = Color(0xFFD1D3DC),
    muted = Color(0xFFA4A7B2),
    accent = Color(0xFFDCE4F5),
    positive = Color(0xFFADF0D0),
    warning = Color(0xFFFFD89F),
    danger = Color(0xFFFFB2A8),
    divider = Color(0x24FFFFFF),
    pillBody = Color(0x88090A0C),
    heroBody = Color(0x701A1D24),
    panelBody = Color(0x90121419),
    controlBody = Color(0x88101217),
    lowerAmbient = Color(0xFFBBCDF5),
    edgeContrast = Color(0x23A6ADBE),
    dialogBacking = Color(0xEB080A0F),
)

val AutumnGlassPalette = WinterGlassPalette.copy(
    backdrop = Color(0xFF090707),
    accent = Color(0xFFF3D1AA),
    positive = Color(0xFFADF0D0),
    warning = Color(0xFFFFD494),
    danger = Color(0xFFFFAD9E),
    pillBody = Color(0x8A120C0A),
    heroBody = Color(0x74211713),
    panelBody = Color(0x9219120F),
    controlBody = Color(0x8A17100D),
    lowerAmbient = Color(0xFFE7AA7A),
    dialogBacking = Color(0xED120C0A),
)

val SpringGlassPalette = GlassPalette(
    isLight = true,
    backdrop = Color(0xFFFBF6F9),
    inkStrong = Color(0xFF141118),
    ink = Color(0xFF1D1923),
    subtext = Color(0xFF5D5263),
    muted = Color(0xFF877A8F),
    accent = Color(0xFFD45285),
    positive = Color(0xFF168A5E),
    warning = Color(0xFFC56C17),
    danger = Color(0xFFD44352),
    divider = Color(0x22261926),
    pillBody = Color(0xB8FFFFFF),
    heroBody = Color(0xAAFFFFFF),
    panelBody = Color(0xC2FFFFFF),
    controlBody = Color(0xCCFFFFFF),
    lowerAmbient = Color(0xFFF4B4CE),
    edgeContrast = Color(0x3D8A667A),
    dialogBacking = Color(0xF2FFFBFD),
)

val SummerGlassPalette = GlassPalette(
    isLight = true,
    backdrop = Color(0xFFF3FAFD),
    inkStrong = Color(0xFF0E1822),
    ink = Color(0xFF16212E),
    subtext = Color(0xFF4D5F72),
    muted = Color(0xFF798B9E),
    accent = Color(0xFF1A84B8),
    positive = Color(0xFF118B6E),
    warning = Color(0xFFC26C19),
    danger = Color(0xFFD34452),
    divider = Color(0x20142A3E),
    pillBody = Color(0xB8FFFFFF),
    heroBody = Color(0xAAFFFFFF),
    panelBody = Color(0xC2FFFFFF),
    controlBody = Color(0xCCFFFFFF),
    lowerAmbient = Color(0xFF9EDAF4),
    edgeContrast = Color(0x3B4B728E),
    dialogBacking = Color(0xF2F9FDFF),
)

fun AppSeason.toGlassPalette(): GlassPalette = when (this) {
    AppSeason.SPRING -> SpringGlassPalette
    AppSeason.SUMMER -> SummerGlassPalette
    AppSeason.AUTUMN -> AutumnGlassPalette
    AppSeason.WINTER -> WinterGlassPalette
}

val LocalGlassPalette = staticCompositionLocalOf { WinterGlassPalette }

/** One continuous contour for the cut crystal, the wordmark, the engraving and the radar. */
internal fun monogramPath(center: Offset, height: Float): Path {
    val scale = height / 576f
    fun x(n: Int) = center.x + n * scale
    fun y(n: Int) = center.y + n * scale
    fun Path.corner(cx: Int, cy: Int, r: Int, angle: Float, sweep: Float = 90f) {
        arcTo(Rect(x(cx - r), y(cy - r), x(cx + r), y(cy + r)), angle, sweep, false)
    }
    return Path().apply {
        moveTo(x(-272), y(-232))
        corner(-216, -232, 56, 180f)
        corner(-168, -232, 56, 270f)
        corner(-64, -120, 48, 180f, -90f)
        corner(64, -120, 48, 90f, -90f)
        corner(168, -232, 56, 180f)
        corner(216, -232, 56, 270f)
        corner(216, 232, 56, 0f)
        corner(168, 232, 56, 90f)
        corner(64, 120, 48, 0f, -90f)
        corner(-64, 120, 48, 270f, -90f)
        corner(-168, 232, 56, 0f)
        corner(-216, 232, 56, 90f)
        close()
    }
}

@Composable
internal fun HuangTagMonogramGlyph(modifier: Modifier = Modifier) {
    val palette = LocalGlassPalette.current
    Box(modifier.drawWithCache {
        val mark = monogramPath(Offset(size.width / 2f, size.height / 2f), size.minDimension * .90f)
        val fill = if (palette.isLight) {
            Brush.linearGradient(
                0f to palette.inkStrong,
                .38f to palette.subtext,
                .55f to palette.accent,
                .82f to palette.ink,
                1f to palette.inkStrong,
            )
        } else {
            Brush.linearGradient(
                0f to Color.White, .33f to Color(0xFFC2CAD8), .5f to Color.White,
                .74f to Color(0xFFABB4C7), 1f to Color.White,
            )
        }
        val edgeColor = if (palette.isLight) Color.White.copy(alpha = .75f) else Color.White.copy(alpha = .66f)
        val edge = Stroke(.45.dp.toPx())
        onDrawBehind {
            drawPath(mark, fill)
            drawPath(mark, edgeColor, style = edge)
        }
    })
}

enum class GlassStyle { DarkPill, FrostedHero, FloatingPanel, ControlButton }

/**
 * Dual-polarity Apple Liquid Glass modifier:
 * - Dark seasons: smoked obsidian body, narrow silver specular rim, soft recessed bevel.
 * - Light seasons: luminous frosted pearl-white crystal body, razor-crisp pure-white top sheen,
 *   delicate rose/glacier refracted inner depth & subtle edge contrast stroke so pills pop cleanly on white!
 */
internal fun Modifier.liquidGlass(
    shape: Shape,
    style: GlassStyle = GlassStyle.FloatingPanel,
    accent: Color? = null,
    borderWidth: Dp = .85.dp,
    palette: GlassPalette = WinterGlassPalette,
) = clip(shape).drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val w = size.width.coerceAtLeast(1f)
    val h = size.height.coerceAtLeast(1f)
    val hero = style == GlassStyle.FrostedHero
    val control = style == GlassStyle.ControlButton
    val pill = style == GlassStyle.DarkPill

    val body = when (style) {
        GlassStyle.DarkPill -> palette.pillBody
        GlassStyle.FrostedHero -> palette.heroBody
        GlassStyle.FloatingPanel -> palette.panelBody
        GlassStyle.ControlButton -> palette.controlBody
    }

    val dx = .18f / w
    val dy = .82f / h
    val end = Offset(dx, dy) / (dx * dx + dy * dy)
    val depth = minOf(if (hero) 11.dp.toPx() else 8.dp.toPx(), minOf(w, h) * .30f)
    val edgeWidth = if (pill || control) borderWidth * .85f else borderWidth
    val outer = Stroke(2f * edgeWidth.toPx().coerceAtLeast(1f))

    if (palette.isLight) {
        val light = Brush.verticalGradient(
            0f to Color(0xE8FFFFFF),
            .16f to Color(if (hero) 0x66FFFFFF else 0x45FFFFFF),
            .58f to Color(0x14FFFFFF),
            .88f to palette.lowerAmbient.copy(alpha = if (hero) .18f else .12f),
            1f to palette.lowerAmbient.copy(alpha = if (control) .24f else .16f),
        )
        val reflection = Brush.radialGradient(
            0f to Color.White.copy(alpha = if (hero) .78f else .52f),
            1f to Color.Transparent,
            center = Offset(w * .20f, -.08f * h),
            radius = if (hero) w * .85f else h * .95f,
        )
        val lower = Brush.radialGradient(
            colors = listOf(
                (accent ?: palette.lowerAmbient).copy(
                    alpha = when {
                        accent != null && control -> .22f
                        accent != null -> .16f
                        hero -> .20f
                        else -> .14f
                    }
                ),
                Color.Transparent,
            ),
            center = Offset(.76f * w, h * 1.12f),
            radius = maxOf(w * .58f, h * .85f),
        )
        // Bright crisp pure-white highlight arc blended with soft edge definition on white studios
        val rim = Brush.linearGradient(
            0f to Color(0xFAFFFFFF),
            .14f to Color(0xE8FFFFFF),
            .36f to palette.edgeContrast,
            .58f to palette.edgeContrast.copy(alpha = .24f),
            .84f to (accent ?: palette.lowerAmbient).copy(alpha = .48f),
            .96f to Color(0xF5FFFFFF),
            1f to palette.edgeContrast,
            start = Offset.Zero,
            end = end,
        )
        val innerDepth = Brush.verticalGradient(
            0f to Color(0xD8FFFFFF),
            .35f to Color(0x28FFFFFF),
            .75f to palette.edgeContrast.copy(alpha = .14f),
            1f to palette.edgeContrast.copy(alpha = .26f),
        )
        val soft = Stroke(2f * depth)
        val middle = Stroke(1.1f * depth)
        val lip = Stroke(.38f * depth)
        onDrawWithContent {
            drawRect(body)
            drawRect(light)
            drawRect(reflection)
            drawRect(lower)
            drawOutline(outline, innerDepth, .28f, soft)
            drawOutline(outline, innerDepth, .34f, middle)
            drawOutline(outline, Color.White, .42f, lip)
            drawContent()
            drawOutline(outline, rim, style = outer)
        }
    } else {
        val light = if (pill || control) Brush.verticalGradient(
            0f to Color(0x0BFFFFFF), .07f to Color(0x03FFFFFF), .19f to Color.Transparent,
            .72f to Color.Transparent, .93f to Color(0x05DDE5FC), 1f to Color(0x0DDDE5FC),
        ) else Brush.verticalGradient(
            0f to Color(0x18FFFFFF), .15f to Color(if (hero) 0x0EFFFFFF else 0x06FFFFFF),
            .52f to Color(0x06FFFFFF), .8f to Color(0x04CEDAFF), 1f to Color(0x166B7B9A),
        )
        val reflection = Brush.radialGradient(
            0f to Color.White.copy(alpha = if (hero) .14f else if (pill) .015f else .035f), 1f to Color.Transparent,
            center = Offset(w * .18f, -.05f * h), radius = if (hero) w * .80f else h * .86f,
        )
        val lower = Brush.radialGradient(
            colors = listOf(
                (accent ?: palette.lowerAmbient).copy(alpha = when {
                    accent != null && control -> .23f
                    accent != null -> .15f
                    hero -> .14f
                    pill -> .046f
                    else -> .064f
                }),
                Color.Transparent,
            ),
            center = Offset(.76f * w, h * 1.13f), radius = maxOf(w * .56f, h * .82f),
        )
        val rim = Brush.linearGradient(
            0f to Color(0x62FFFFFF), .032f to Color(0xCFFFFFFF), .09f to Color(0x73F1F3FA),
            .18f to Color(0x59E6EBF5),
            .34f to Color(0x33DBE2F1), .55f to palette.edgeContrast, .72f to Color(0x36D4D8DF),
            .864f to Color(0x48C7D2EA), .966f to Color(0xB3F2F5FF), 1f to Color(0x47CAD1E3),
            start = Offset.Zero, end = end,
        )
        val bevel = Brush.verticalGradient(
            0f to Color(if (pill) 0x63FFFFFF else 0xA8FFFFFF), .09f to Color(0x49FFFFFF),
            .32f to Color(0x63FFFFFF), .56f to Color(0x53DCDFEB), .84f to Color(0xA3D9DFF4),
            1f to Color(0xFFEFF2FF),
        )
        val soft = Stroke(2f * depth)
        val middle = Stroke(1.22f * depth)
        val inner = Stroke(.65f * depth)
        val lip = Stroke(.34f * depth)
        onDrawWithContent {
            drawRect(body)
            drawRect(light)
            drawRect(reflection)
            drawRect(lower)
            drawOutline(outline, bevel, .018f, soft)
            drawOutline(outline, bevel, .033f, middle)
            drawOutline(outline, bevel, .044f, inner)
            drawOutline(outline, bevel, .054f, lip)
            drawContent()
            drawOutline(outline, rim, style = outer)
        }
    }
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(26.dp),
    style: GlassStyle = GlassStyle.FloatingPanel,
    accentGlow: Color? = null,
    borderWidth: Dp = .85.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = LocalGlassPalette.current
    Box(modifier.liquidGlass(shape, style, accentGlow, borderWidth, palette), content = content)
}

@Composable
internal fun Modifier.glassPress(
    onClick: () -> Unit,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
): Modifier {
    val palette = LocalGlassPalette.current
    val interaction = remember { MutableInteractionSource() }
    val down by interaction.collectIsPressedAsState()
    val pressure by animateFloatAsState(
        targetValue = if (enabled && down) 1f else 0f,
        animationSpec = if (down) spring(dampingRatio = .87f, stiffness = 1100f)
        else spring(dampingRatio = .53f, stiffness = 560f),
        label = "glassPressure",
    )
    return graphicsLayer {
        scaleX = 1f - .037f * pressure
        scaleY = 1f - .063f * pressure
        alpha = if (enabled) 1f else .46f
    }.drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val gleam = if (palette.isLight) {
            Brush.verticalGradient(listOf(palette.accent.copy(alpha = .55f), Color.White.copy(alpha = .2f), palette.accent.copy(alpha = .35f)))
        } else {
            Brush.verticalGradient(listOf(Color.White, Color(0x18FFFFFF), Color(0x9FCFDEFF)))
        }
        val glint = Stroke(1.dp.toPx())
        onDrawWithContent {
            drawContent()
            val amount = pressure.coerceIn(0f, 1f)
            if (amount > 0f) {
                drawOutline(outline, gleam, alpha = amount * .17f)
                drawOutline(outline, gleam, alpha = amount * .60f, style = glint)
            }
        }
    }.clickable(
        interactionSource = interaction, indication = null, role = Role.Button, enabled = enabled,
        onClick = onClick,
    )
}

@Composable
fun LiquidGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color? = null,
    shape: Shape = CircleShape,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val palette = LocalGlassPalette.current
    Row(
        modifier = modifier.defaultMinSize(minHeight = 48.dp)
            .glassPress(onClick, enabled, shape)
            .liquidGlass(shape, GlassStyle.ControlButton, if (enabled) tint else null, palette = palette)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun LiquidGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    active: Boolean = false,
    activeTint: Color? = null,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = LocalGlassPalette.current
    val resolvedTint = activeTint ?: palette.accent
    Box(
        modifier = modifier.size(size).glassPress(onClick, enabled)
            .liquidGlass(
                CircleShape,
                if (active) GlassStyle.ControlButton else GlassStyle.DarkPill,
                resolvedTint.takeIf { active },
                palette = palette,
            ),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

private data class Finish(val key: Color, val face: Color, val shadow: Color)

private fun finish(category: TagCategory, online: Boolean): Finish = when {
    !online -> Finish(Color(0xFF9B9CA0), Color(0xFF62646A), Color(0xFF303239))
    else -> when (category) {
        TagCategory.KEYS -> Finish(Color(0xFFF8F5F1), Color(0xFFC8C3BD), Color(0xFF777373))
        TagCategory.BAG -> Finish(Color(0xFFE2EAF6), Color(0xFF9BA9BC), Color(0xFF50596C))
        TagCategory.WALLET -> Finish(Color(0xFFE5ECE4), Color(0xFFA5B3A6), Color(0xFF535F58))
        TagCategory.REMOTE -> Finish(Color(0xFFF0E6F4), Color(0xFFB6ACBD), Color(0xFF6C6179))
        TagCategory.OTHER -> Finish(Color(0xFFECEFF3), Color(0xFFBABEC6), Color(0xFF656976))
    }
}

@Composable
fun HuangTagHardwareRender(
    category: TagCategory,
    isRinging: Boolean,
    isOnline: Boolean,
    modifier: Modifier = Modifier.size(116.dp),
) {
    val palette = LocalGlassPalette.current
    val metal = remember(category, isOnline) { finish(category, isOnline) }
    Box(modifier) {
        Box(Modifier.matchParentSize().drawWithCache {
            val side = size.minDimension * .78f
            val base = Offset((size.width - side) / 2f, (size.height - side) / 2f - .018f * side)
            val radius = side * (9.5f / 33.2f)
            fun at(x: Float, y: Float) = base + Offset(x * side, y * side)
            val edge = Brush.linearGradient(
                0f to Color.White, .18f to metal.face, .51f to metal.shadow,
                .77f to metal.face, 1f to metal.shadow, start = base, end = at(.8f, 1f),
            )
            val enamel = Brush.radialGradient(
                0f to Color.White, .23f to metal.key, .72f to metal.face, 1f to metal.shadow,
                center = at(.33f, .09f), radius = 1.18f * side,
            )
            val roll = Brush.verticalGradient(
                0f to Color(0xBFFFFFFF), .085f to Color.Transparent, .80f to Color.Transparent,
                .956f to Color(0x14141A25), 1f to Color(0x6640424A),
                startY = base.y, endY = at(0f, 1f).y,
            )
            val logo = monogramPath(at(.5f, .445f), side * .286f)
            val engraving = Brush.linearGradient(
                0f to metal.shadow, .41f to metal.shadow.copy(alpha = .72f),
                .5f to metal.key, .71f to metal.shadow, 1f to metal.face,
                start = at(.36f, .29f), end = at(.64f, .60f),
            )
            val port = at(.5f, .754f)
            val bore = side * .9f / 33.2f // Ø1.8 mm in a 33.2 mm shell.
            val chamfer = Brush.verticalGradient(
                listOf(Color(0xFF5A595C), Color(0xFFECEEF4), Color.White),
                startY = port.y - bore, endY = port.y + bore,
            )
            val contact = at(.50f, 1.035f)
            val shadowBase = if (palette.isLight) Color(0x523B2D3A) else Color(0xAA000000)
            val shadowMid = if (palette.isLight) Color(0x283B2D3A) else Color(0x66000000)
            val shadow = Brush.radialGradient(
                0f to shadowBase, .60f to shadowMid, 1f to Color.Transparent,
                center = contact, radius = .61f * side,
            )
            val hairline = Stroke(side * .007f)
            val lightOutline = Stroke(side * .008f)
            onDrawBehind {
                val shift = Offset(0f, .038f * side)
                val body = Size(side, side)
                val corner = CornerRadius(radius)
                val inset = .016f * side
                val face = Size(side - 2 * inset, side - 2 * inset)
                val faceRadius = CornerRadius(radius - inset)
                val origin = base + Offset(inset, inset)
                scale(1f, .22f, pivot = contact) { drawCircle(shadow, side * .61f, contact) }
                drawRoundRect(metal.shadow, base + shift, body, corner)
                drawRoundRect(edge, base, body, corner)
                drawRoundRect(enamel, origin, face, faceRadius)
                drawRoundRect(roll, origin, face, faceRadius)
                drawRoundRect(Color(0x66FFFFFF), origin, face, faceRadius, style = hairline)
                if (palette.isLight) {
                    drawRoundRect(palette.edgeContrast.copy(alpha = .24f), base, body, corner, style = lightOutline)
                }
                translate(top = side * .008f) { drawPath(logo, Color(0xAFFFFFFF)) }
                drawPath(logo, engraving, alpha = .87f)
                drawCircle(chamfer, bore * 1.36f, port)
                drawCircle(Color(0xFF18191B), bore, port)
                drawCircle(Color(0xFF07080A), bore * .74f, port - Offset(0f, bore * .15f))
                val led = at(.5f, .16f)
                drawCircle(metal.shadow, side * .013f, led, alpha = .58f)
                if (isOnline) drawCircle(if (palette.isLight) palette.positive else Color.White, side * .0095f, led)
            }
        })
        if (isRinging && isOnline) {
            val motion = rememberInfiniteTransition(label = "tagSound")
            val progress by motion.animateFloat(
                0f, 1f, infiniteRepeatable(tween(1440, easing = LinearEasing)), label = "acousticPulse",
            )
            val stroke = remember { Stroke(2.2f) }
            val waveColor = if (palette.isLight) palette.accent else Color.White
            Canvas(Modifier.matchParentSize()) {
                val side = size.minDimension * .78f
                val port = Offset(size.width * .5f, size.height * .5f + .236f * side)
                repeat(2) { i ->
                    val t = (progress + i * .5f) % 1f
                    drawCircle(waveColor, side * (.04f + t * .31f), port, .85f * (1 - t), style = stroke)
                }
            }
        }
    }
}
