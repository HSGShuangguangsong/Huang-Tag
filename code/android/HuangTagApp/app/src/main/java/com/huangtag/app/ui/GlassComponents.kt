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
import androidx.compose.ui.draw.alpha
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
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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
    val season: AppSeason = if (isLight) AppSeason.SPRING else AppSeason.WINTER,
)

val WinterGlassPalette = GlassPalette(
    season = AppSeason.WINTER,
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
    heroBody = Color(0x59171D29),
    panelBody = Color(0x90121419),
    controlBody = Color(0x88101217),
    lowerAmbient = Color(0xFFBBCDF5),
    edgeContrast = Color(0x23A6ADBE),
    dialogBacking = Color(0xEB080A0F),
)

val AutumnGlassPalette = WinterGlassPalette.copy(
    season = AppSeason.AUTUMN,
    backdrop = Color(0xFF090707),
    accent = Color(0xFFF3D1AA),
    positive = Color(0xFFADF0D0),
    warning = Color(0xFFFFD494),
    danger = Color(0xFFFFAD9E),
    pillBody = Color(0x8A120C0A),
    heroBody = Color(0x60261811),
    panelBody = Color(0x9219120F),
    controlBody = Color(0x8A17100D),
    lowerAmbient = Color(0xFFE7AA7A),
    dialogBacking = Color(0xED120C0A),
)

val SpringGlassPalette = GlassPalette(
    season = AppSeason.SPRING,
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
    heroBody = Color(0x68FFFAFC),
    panelBody = Color(0xC2FFFFFF),
    controlBody = Color(0xCCFFFFFF),
    lowerAmbient = Color(0xFFF4B4CE),
    edgeContrast = Color(0x3D8A667A),
    dialogBacking = Color(0xF2FFFBFD),
)

val SummerGlassPalette = GlassPalette(
    season = AppSeason.SUMMER,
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
    heroBody = Color(0x64F6FDFF),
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

    val dx = (if (hero) .34f else .18f) / w
    val dy = (if (hero) .66f else .82f) / h
    val end = Offset(dx, dy) / (dx * dx + dy * dy)
    val depth = minOf(if (hero) 11.dp.toPx() else 8.dp.toPx(), minOf(w, h) * .30f)
    val edgeWidth = if (pill || control) borderWidth * .85f else borderWidth
    val outer = Stroke(2f * edgeWidth.toPx().coerceAtLeast(1f))

    if (hero) {
        // Leave the centre clear. The upper lip catches the sky, the foot picks up the wallpaper.
        val day = palette.isLight
        val sky = if (day) Color.White else lerp(palette.lowerAmbient, Color.White, .66f)
        val bounce = accent ?: palette.lowerAmbient
        val reflection = Brush.radialGradient(
            0f to sky.copy(alpha = if (day) .64f else .13f),
            1f to sky.copy(alpha = 0f),
            center = Offset(.18f * w, -.09f * h), radius = maxOf(w * .66f, h * .74f),
        )
        val lower = Brush.radialGradient(
            0f to bounce.copy(alpha = if (accent != null) .24f else if (day) .15f else .11f),
            1f to bounce.copy(alpha = 0f),
            center = Offset(.78f * w, 1.09f * h), radius = maxOf(w * .68f, h * .74f),
        )
        val edge = if (day) palette.edgeContrast else palette.lowerAmbient
        val falloff = depth / h
        val bevel = Brush.verticalGradient(
            0f to sky.copy(alpha = if (day) .48f else .12f),
            .25f * falloff to sky.copy(alpha = if (day) .16f else .04f),
            falloff to sky.copy(alpha = 0f),
            1f - falloff to edge.copy(alpha = 0f),
            1f - .24f * falloff to edge.copy(alpha = .026f),
            1f to edge.copy(alpha = .082f),
        )
        val rim = Brush.linearGradient(
            0f to sky.copy(alpha = if (day) .94f else .78f),
            .16f to sky.copy(alpha = if (day) .84f else .42f),
            .37f to edge.copy(alpha = .20f),
            .61f to edge.copy(alpha = .13f),
            .82f to bounce.copy(alpha = .36f),
            .95f to sky.copy(alpha = if (day) .92f else .56f),
            1f to edge.copy(alpha = .25f),
            start = Offset.Zero, end = end,
        )
        val lip = Stroke(.32f * depth)
        onDrawWithContent {
            drawRect(body)
            drawRect(reflection)
            drawRect(lower)
            drawRect(bevel)
            drawOutline(outline, rim, .10f, lip)
            drawContent()
            drawOutline(outline, rim, style = outer)
        }
    } else if (palette.isLight) {
        val light = Brush.verticalGradient(
            0f to Color(0xE8FFFFFF),
            .16f to Color(0x45FFFFFF),
            .58f to Color(0x14FFFFFF),
            .88f to palette.lowerAmbient.copy(alpha = .12f),
            1f to palette.lowerAmbient.copy(alpha = if (control) .24f else .16f),
        )
        val reflection = Brush.radialGradient(
            0f to Color.White.copy(alpha = .52f),
            1f to Color.Transparent,
            center = Offset(w * .20f, -.08f * h),
            radius = h * .95f,
        )
        val lower = Brush.radialGradient(
            colors = listOf(
                (accent ?: palette.lowerAmbient).copy(
                    alpha = when {
                        accent != null && control -> .22f
                        accent != null -> .16f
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
            0f to Color(0x18FFFFFF), .15f to Color(0x06FFFFFF),
            .52f to Color(0x06FFFFFF), .8f to Color(0x04CEDAFF), 1f to Color(0x166B7B9A),
        )
        val reflection = Brush.radialGradient(
            0f to Color.White.copy(alpha = if (pill) .015f else .035f), 1f to Color.Transparent,
            center = Offset(w * .18f, -.05f * h), radius = h * .86f,
        )
        val lower = Brush.radialGradient(
            colors = listOf(
                (accent ?: palette.lowerAmbient).copy(alpha = when {
                    accent != null && control -> .23f
                    accent != null -> .15f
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

// The face, turned sidewall and inlay reflect the same studio light as the hero glass.
private data class Finish(
    val key: Color,
    val face: Color,
    val shade: Color,
    val wall: Color,
    val engraving: Color,
    val glint: Color,
    val contact: Color,
)

private fun AppSeason.finish(category: TagCategory, online: Boolean): Finish {
    val material = when (this) {
        AppSeason.SPRING -> if (online) Finish(
            Color(0xFFFFFEFB), Color(0xFFFFDFE8), Color(0xFFE7BACA), Color(0xFFB78594),
            Color(0xFF994F61), Color(0xFFF6B9A9), Color(0xFF96526B),
        ) else Finish(
            Color.White, Color(0xFFFFF2F5), Color(0xFFF0D6E0), Color(0xFFC39FAE),
            Color(0xFF986D7E), Color(0xFFE3B8BC), Color(0xFF986479),
        )
        AppSeason.SUMMER -> if (online) Finish(
            Color.White, Color(0xFFD9F2FF), Color(0xFFAED0E8), Color(0xFF7497B5),
            Color(0xFF41688E), Color(0xFF9CD5F5), Color(0xFF426F95),
        ) else Finish(
            Color.White, Color(0xFFEEF9FF), Color(0xFFD1E8F4), Color(0xFF93B4CB),
            Color(0xFF62839C), Color(0xFFBBDEEF), Color(0xFF517F9A),
        )
        AppSeason.AUTUMN -> if (online) Finish(
            Color(0xFFFFECCA), Color(0xFFCB956C), Color(0xFF905C40), Color(0xFF58331F),
            Color(0xFF663515), Color(0xFFFFCE83), Color(0xFF170A04),
        ) else Finish(
            Color(0xFFAB9181), Color(0xFF715749), Color(0xFF4F392E), Color(0xFF36241C),
            Color(0xFF382119), Color(0xFFE7B485), Color(0xFF160B06),
        )
        AppSeason.WINTER -> if (online) Finish(
            Color(0xFFF6FAFF), Color(0xFFABBBD2), Color(0xFF6E809C), Color(0xFF3C4A63),
            Color(0xFF374762), Color(0xFFD9EBFF), Color(0xFF050914),
        ) else Finish(
            Color(0xFF8B9BB4), Color(0xFF4D5C73), Color(0xFF303C53), Color(0xFF1F2738),
            Color(0xFF202B40), Color(0xFFB5CBE7), Color(0xFF030712),
        )
    }

    // Keep the light source and its reflection on the H constant across categories.
    val tint = when (category) {
        TagCategory.KEYS -> Color(0xFFFFD5AB)
        TagCategory.BAG -> Color(0xFF719EE7)
        TagCategory.WALLET -> Color(0xFF87CFBA)
        TagCategory.REMOTE -> Color(0xFFCF90DE)
        TagCategory.OTHER -> return material
    }
    val amount = if (online) .095f else .045f
    return material.copy(
        face = lerp(material.face, tint, amount),
        shade = lerp(material.shade, tint, amount),
        wall = lerp(material.wall, tint, amount * .5f),
    )
}

private fun Modifier.hardwareShell(material: Finish, palette: GlassPalette, online: Boolean) = drawWithCache {
    val side = size.minDimension * .78f
    val base = Offset((size.width - side) / 2f, (size.height - side) / 2f - .018f * side)
    fun at(x: Float, y: Float) = base + Offset(x * side, y * side)
    val radius = side * (6.2f / 31.5f) // R6.2 mm corner in R1.2 31.5 × 31.5 × 7.7 mm shell.
    val body = Size(side, side)
    val corner = CornerRadius(radius)
    val inset = side * (.52f / 31.5f)
    val face = Size(side - 2 * inset, side - 2 * inset)
    val faceRadius = CornerRadius(radius - inset)
    val origin = base + Offset(inset, inset)
    val day = palette.isLight

    // A narrow contact shadow sits inside a softer, tinted reflection on the glass.
    val contact = at(.51f, 1.04f)
    val shadow = Brush.radialGradient(
        0f to material.contact, .55f to material.contact.copy(alpha = .54f),
        1f to material.contact.copy(alpha = 0f),
        center = contact, radius = .60f * side,
    )
    val wall = Brush.horizontalGradient(
        0f to material.wall, .09f to material.shade, .26f to material.wall,
        .63f to material.wall, .89f to material.shade, 1f to material.wall,
        startX = base.x, endX = base.x + side,
    )
    val bevel = Brush.linearGradient(
        0f to material.wall, .14f to material.key, .36f to material.shade,
        .55f to material.wall, .72f to material.face, .86f to material.shade, 1f to material.wall,
        start = base, end = at(.86f, 1f),
    )
    val enamel = Brush.radialGradient(
        0f to material.key, .30f to lerp(material.key, material.face, .46f),
        .65f to material.face, 1f to material.shade,
        center = at(.29f, .08f), radius = side * 1.04f,
    )
    // The soft band tracks the diagonal reflection in the wallpaper's crystal H.
    val reflection = Brush.linearGradient(
        0f to material.key.copy(alpha = 0f),
        .37f to material.key.copy(alpha = 0f),
        .49f to material.key.copy(alpha = if (day) .46f else .28f),
        .68f to material.key.copy(alpha = 0f),
        1f to palette.lowerAmbient.copy(alpha = .22f),
        start = base, end = at(.72f, 1.10f),
    )
    val sideLight = Brush.horizontalGradient(
        0f to material.wall.copy(alpha = .22f),
        .045f to material.key.copy(alpha = .32f),
        .16f to material.key.copy(alpha = 0f),
        .84f to material.key.copy(alpha = 0f),
        .965f to material.key.copy(alpha = .16f),
        1f to material.wall.copy(alpha = .34f),
        startX = origin.x, endX = origin.x + face.width,
    )
    val roll = Brush.verticalGradient(
        0f to material.key.copy(alpha = .85f), .06f to material.key.copy(alpha = 0f),
        .80f to material.wall.copy(alpha = 0f), .94f to material.wall.copy(alpha = .12f),
        1f to material.wall.copy(alpha = .54f),
        startY = origin.y, endY = origin.y + face.height,
    )
    // Keep the brushed bronze grain at pixel scale, even on high-density screens.
    val grain = if (online && palette.season == AppSeason.AUTUMN) Brush.verticalGradient(
        0f to material.key.copy(alpha = .020f), .16f to material.wall.copy(alpha = .021f),
        .33f to material.key.copy(alpha = .015f), .55f to material.wall.copy(alpha = .012f),
        .70f to material.key.copy(alpha = .010f), .84f to material.wall.copy(alpha = .016f),
        1f to material.key.copy(alpha = .020f),
        startY = origin.y, endY = origin.y + 7f, tileMode = TileMode.Repeated,
    ) else null
    val hairline = Stroke(side * .006f)
    val logo = monogramPath(at(.5f, .445f), side * .286f)
    val specular = lerp(material.glint, Color.White, if (online) .87f else .35f)
    val cut = Brush.verticalGradient(
        listOf(material.engraving, material.shade, specular),
        startY = at(0f, .30f).y, endY = at(0f, .59f).y,
    )
    val cutStroke = Stroke(side * .013f)
    val engraving = Brush.linearGradient(
        0f to material.engraving, .32f to lerp(material.engraving, material.glint, .36f),
        .46f to material.glint, .52f to specular, .57f to material.glint,
        .75f to material.engraving, 1f to material.glint,
        start = at(.38f, .29f), end = at(.62f, .60f),
    )
    val port = at(.5f, .5f + 8.001f / 31.5f)
    val bore = side * (.5f / 31.5f) // Ø1.00 mm acoustic throat (+ 0.18 mm 45° flare) in 31.5 mm shell.
    val chamfer = Brush.verticalGradient(
        listOf(material.engraving, material.glint, specular),
        startY = port.y - bore, endY = port.y + bore,
    )
    val led = at(.5f, .16f)
    onDrawBehind {
        scale(1f, .19f, pivot = contact) {
            drawCircle(shadow, side * .60f, contact, alpha = if (day) .22f else .46f)
        }
        scale(.78f, .068f, pivot = contact) {
            drawCircle(shadow, side * .60f, contact, alpha = if (day) .37f else .72f)
        }
        drawRoundRect(wall, at(0f, .031f), body, corner)
        drawRoundRect(bevel, base, body, corner)
        drawRoundRect(enamel, origin, face, faceRadius)
        drawRoundRect(reflection, origin, face, faceRadius, alpha = if (online) 1f else .38f)
        if (grain != null) drawRoundRect(grain, origin, face, faceRadius)
        drawRoundRect(sideLight, origin, face, faceRadius)
        drawRoundRect(roll, origin, face, faceRadius)
        drawRoundRect(material.key, origin, face, faceRadius, alpha = .56f, style = hairline)
        if (day) drawRoundRect(material.wall, base, body, corner, alpha = .42f, style = hairline)

        drawPath(logo, cut, style = cutStroke)
        drawPath(logo, engraving, alpha = if (online) 1f else .78f)
        drawCircle(chamfer, bore * 1.36f, port)
        drawCircle(Color(0xFF202126), bore, port)
        drawCircle(Color(0xFF07080A), bore * .74f, port - Offset(0f, bore * .15f))
        drawCircle(material.engraving, side * .013f, led, alpha = .58f)
        if (online) drawCircle(if (day) palette.positive else Color.White, side * .0095f, led)
    }
}

@Composable
fun HuangTagHardwareRender(
    category: TagCategory,
    isRinging: Boolean,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalGlassPalette.current
    val material = remember(palette.season, category, isOnline) {
        palette.season.finish(category, isOnline)
    }
    // Fade the assembled shell as one layer so its sidewall cannot bleed through the face.
    val opacity = if (isOnline) 1f else if (palette.isLight) .78f else .91f
    Box(modifier) {
        Box(Modifier.matchParentSize().alpha(opacity).hardwareShell(material, palette, isOnline))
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
