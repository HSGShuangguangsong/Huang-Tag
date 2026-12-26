package com.huangtag.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.huangtag.app.R
import com.huangtag.app.data.AppSeason
import com.huangtag.app.data.BuzzerMode
import com.huangtag.app.data.ConnectionState
import com.huangtag.app.data.DiscoveredTag
import com.huangtag.app.data.OtaState
import com.huangtag.app.data.RadarZone
import com.huangtag.app.data.SeasonPreference
import com.huangtag.app.data.TagCategory
import com.huangtag.app.data.TagProtocol
import com.huangtag.app.data.TagUiState
import com.huangtag.app.update.AppUpdateState
import com.huangtag.app.update.UpdateManifest
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// Normalize legacy advertised names in presentation only. Never change BLE identifiers or user labels.
private val LegacyBrand = Regex("Huang[- ]?tag", RegexOption.IGNORE_CASE)
private fun String.branded() = replace(LegacyBrand, "Huang-Tag")
private val DiscoveredTag.title get() = customName?.takeIf { it.isNotBlank() } ?: displayName.branded()
private fun metersText(meters: Double) = String.format(Locale.US, "%.1f", meters)

private val TagUiState.notice: String?
    get() = statusBanner?.takeUnless { it.isBlank() || (demoModeEnabled && it.startsWith("已开启无硬件演示模式")) }

private fun AppSeason.symbol(): Symbol = when (this) {
    AppSeason.SPRING -> Symbol.Blossom
    AppSeason.SUMMER -> Symbol.Sun
    AppSeason.AUTUMN -> Symbol.Leaf
    AppSeason.WINTER -> Symbol.Snow
}

@Composable
fun HuangTagAppRoot(
    state: TagUiState,
    season: AppSeason,
    seasonPreference: SeasonPreference,
    effectsEnabled: Boolean,
    manifestUrl: String,
    updateState: AppUpdateState,
    currentVersionName: String,
    onSelectSeasonPreference: (SeasonPreference) -> Unit,
    onToggleEffects: (Boolean) -> Unit,
    onCheckCloudUpdate: (String) -> Unit,
    onDownloadCloudUpdate: (UpdateManifest) -> Unit,
    onInstallCloudUpdate: (String) -> Unit,
    onDismissUpdateState: () -> Unit,
    onRequestPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onToggleScan: () -> Unit,
    onToggleDemoMode: () -> Unit,
    onDemoRssiChange: (Int) -> Unit,
    onHapticToggle: (Boolean) -> Unit,
    onOpenTag: (String, Boolean) -> Unit,
    onCloseDetail: () -> Unit,
    onReconnect: () -> Unit,
    onSaveTagMeta: (String, String, TagCategory) -> Unit,
    onRemoveSavedTag: (String) -> Unit,
    onToggleAutoRadar: () -> Unit,
    onSendBuzzerMode: (BuzzerMode) -> Unit,
    onFrequencyChange: (Int, Boolean) -> Unit,
    onRefreshTelemetry: () -> Unit,
    onPickOtaFirmware: () -> Unit,
    onDismissOta: () -> Unit,
) {
    var isGridView by rememberSaveable { mutableStateOf(false) }
    var showSeasonSheet by rememberSaveable { mutableStateOf(false) }
    var showUpdateDialog by rememberSaveable { mutableStateOf(false) }
    val pagerState = rememberPagerState { state.tags.size }
    val seasonalArt = rememberSeasonalArt(season)
    val palette = remember(season) { season.toGlassPalette() }

    CompositionLocalProvider(LocalGlassPalette provides palette) {
        ProvideTextStyle(TextStyle(lineHeight = 1.34.em, color = palette.ink)) {
            Box(Modifier.fillMaxSize().background(palette.backdrop)) {
                val selectedTag = state.selectedTag
                if (selectedTag != null) {
                    BackHandler(onBack = onCloseDetail)
                    CosmicBackground(art = seasonalArt, season = season, ambientEnabled = effectsEnabled, showMonogram = false)
                    CosmicRadarDetailScreen(
                        tag = selectedTag,
                        state = state,
                        season = season,
                        effectsEnabled = effectsEnabled,
                        onOpenSeasonSheet = { showSeasonSheet = true },
                        onBack = onCloseDetail,
                        onReconnect = onReconnect,
                        onSaveMeta = { name, cat -> onSaveTagMeta(selectedTag.address, name, cat) },
                        onRemoveSaved = { onRemoveSavedTag(selectedTag.address) },
                        onHapticToggle = onHapticToggle,
                        onDemoRssiChange = onDemoRssiChange,
                        onToggleAutoRadar = onToggleAutoRadar,
                        onSendBuzzerMode = onSendBuzzerMode,
                        onFrequencyChange = onFrequencyChange,
                        onRefreshTelemetry = onRefreshTelemetry,
                        onPickOtaFirmware = onPickOtaFirmware,
                        onDismissOta = onDismissOta,
                    )
                } else {
                    CosmicGlassHomeScreen(
                        art = seasonalArt,
                        season = season,
                        state = state,
                        effectsEnabled = effectsEnabled,
                        isGridView = isGridView,
                        pagerState = pagerState,
                        currentVersionName = currentVersionName,
                        updateState = updateState,
                        onOpenSeasonSheet = { showSeasonSheet = true },
                        onOpenUpdateDialog = { showUpdateDialog = true },
                        onToggleViewMode = { isGridView = !isGridView },
                        onRequestPermissions = onRequestPermissions,
                        onEnableBluetooth = onEnableBluetooth,
                        onToggleScan = onToggleScan,
                        onToggleDemoMode = onToggleDemoMode,
                        onOpenTag = onOpenTag,
                        onSaveTagMeta = onSaveTagMeta,
                    )
                }

                if (showSeasonSheet) {
                    GlassSeasonDialog(
                        activeSeason = season,
                        seasonPreference = seasonPreference,
                        effectsEnabled = effectsEnabled,
                        currentVersionName = currentVersionName,
                        onSelectSeason = onSelectSeasonPreference,
                        onToggleEffects = onToggleEffects,
                        onOpenUpdate = {
                            showSeasonSheet = false
                            showUpdateDialog = true
                        },
                        onDismiss = { showSeasonSheet = false },
                    )
                }

                if (showUpdateDialog) {
                    GlassAppUpdateDialog(
                        manifestUrl = manifestUrl,
                        updateState = updateState,
                        currentVersionName = currentVersionName,
                        onCheckCloudUpdate = onCheckCloudUpdate,
                        onDownloadCloudUpdate = onDownloadCloudUpdate,
                        onInstallCloudUpdate = onInstallCloudUpdate,
                        onDismissUpdateState = onDismissUpdateState,
                        onDismiss = { showUpdateDialog = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun CosmicGlassHomeScreen(
    art: ImageBitmap,
    season: AppSeason,
    state: TagUiState,
    effectsEnabled: Boolean,
    isGridView: Boolean,
    pagerState: PagerState,
    currentVersionName: String,
    updateState: AppUpdateState,
    onOpenSeasonSheet: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onToggleViewMode: () -> Unit,
    onRequestPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onToggleScan: () -> Unit,
    onToggleDemoMode: () -> Unit,
    onOpenTag: (String, Boolean) -> Unit,
    onSaveTagMeta: (String, String, TagCategory) -> Unit,
) {
    val p = LocalGlassPalette.current
    var editingTag by remember { mutableStateOf<DiscoveredTag?>(null) }
    val scanAction = when {
        !state.hasBlePermissions -> onRequestPermissions
        !state.isBluetoothEnabled -> onEnableBluetooth
        else -> onToggleScan
    }
    val scanLabel = when {
        !state.hasBlePermissions -> "允许蓝牙权限"
        !state.isBluetoothEnabled -> "打开蓝牙"
        state.isScanning -> "停止扫描"
        else -> "开始扫描"
    }
    val header: @Composable () -> Unit = {
        HomeHeader(
            season = season,
            demo = state.demoModeEnabled,
            scanning = state.isScanning,
            ambient = effectsEnabled,
            grid = isGridView,
            scanLabel = scanLabel,
            onDemo = onToggleDemoMode,
            onScan = scanAction,
            onOpenSeason = onOpenSeasonSheet,
            onView = onToggleViewMode,
        )
    }
    val needsAccess = !state.hasBlePermissions || !state.isBluetoothEnabled
    val tags = state.tags
    if (isGridView && tags.isNotEmpty()) {
        CosmicBackground(art = art, season = season, ambientEnabled = effectsEnabled, showMonogram = false)
        Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            header()
            val cardMinWidth = (150.dp * LocalDensity.current.fontScale).coerceAtLeast(150.dp)
            LazyVerticalGrid(
                modifier = Modifier.weight(1f).widthIn(max = 1120.dp).fillMaxWidth(),
                columns = GridCells.Adaptive(cardMinWidth),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.notice?.let { message ->
                    item(span = { GridItemSpan(maxLineSpan) }) { StatusBannerChip(message) }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (needsAccess && !state.demoModeEnabled) {
                        AccessButton(scanLabel, scanAction)
                    } else {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("我的物品  ·  ${tags.count { it.isOnline }} 台在线", color = p.subtext, fontSize = 14.sp)
                            LiquidGlassButton(
                                onClick = onOpenUpdateDialog,
                                tint = if (updateState is AppUpdateState.Available || updateState is AppUpdateState.ReadyToInstall) p.positive else null,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 36.dp),
                            ) {
                                LineIcon(Symbol.CloudUpdate, size = 15.dp, color = p.inkStrong)
                                Spacer(Modifier.width(5.dp))
                                Text("检查更新", color = p.inkStrong, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
                items(tags, key = { it.address }) { tag ->
                    DeviceCard(
                        tag = tag, hardwareSize = 101.dp, grid = true,
                        onOpen = { onOpenTag(tag.address, false) },
                        onRing = { onOpenTag(tag.address, true) },
                    )
                }
            }
        }
    } else {
        HomeStage(art, season, effectsEnabled, header) { hardware, compact ->
            if (tags.isEmpty()) {
                EmptyHero(state, hardware, scanLabel, scanAction, onToggleDemoMode, currentVersionName, updateState, onOpenUpdateDialog, compact)
            } else {
                val page = pagerState.currentPage.coerceIn(tags.indices)
                val current = tags[page]
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    HorizontalPager(
                        state = pagerState,
                        key = { tags[it].address },
                        pageSpacing = 12.dp,
                        modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
                    ) { index ->
                        val tag = tags[index]
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            DeviceCard(
                                tag = tag, hardwareSize = hardware, grid = false, compact = compact,
                                onOpen = { onOpenTag(tag.address, false) },
                            )
                        }
                    }
                    PageIndicator(tags.size, page, compact || hardware < 110.dp)
                }
                ConsolePanel {
                    if (needsAccess && !current.isDemo) AccessButton(scanLabel, scanAction)
                    DeviceSummary(current, onEdit = { editingTag = current })
                    ActionPair(
                        first = { modifier ->
                            GlassAction(
                                text = "一键响铃", symbol = Symbol.Bell, enabled = current.isOnline,
                                onClick = { onOpenTag(current.address, true) }, modifier = modifier,
                            )
                        },
                        second = { modifier ->
                            GlassAction(
                                text = if (current.isOnline) "精准寻物" else "查看记录", symbol = Symbol.Scope,
                                onClick = { onOpenTag(current.address, false) }, modifier = modifier, tint = p.accent,
                            )
                        },
                    )
                    CheckUpdateGlassButton(
                        currentVersionName = currentVersionName,
                        updateState = updateState,
                        onClick = onOpenUpdateDialog,
                    )
                    state.notice?.let { StatusBannerChip(it) }
                }
            }
        }
    }

    editingTag?.let { tag ->
        GlassEditTagDialog(
            initialName = tag.title, initialCategory = tag.category,
            onDismiss = { editingTag = null },
            onConfirm = { name, category ->
                onSaveTagMeta(tag.address, name, category)
                editingTag = null
            },
        )
    }
}

@Composable
private fun HomeStage(
    art: ImageBitmap,
    season: AppSeason,
    ambient: Boolean,
    header: @Composable () -> Unit,
    content: @Composable (hardware: Dp, compact: Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val split = maxWidth >= 580.dp && (maxWidth >= maxHeight * .94f || maxWidth >= 800.dp)
        if (split) {
            CosmicBackground(art, season, ambient, showMonogram = true, split = true)
            Column(Modifier.fillMaxSize()) {
                header()
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(.54f).align(Alignment.End)) {
                    val compact = maxHeight < 394.dp
                    val hardware = if (compact) 64.dp else (maxHeight * .32f).coerceIn(116.dp, 172.dp)
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                            .heightIn(min = maxHeight).padding(bottom = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        content(hardware, compact)
                    }
                }
            }
        } else {
            val stage = maxHeight.coerceAtLeast(540.dp)
            val hardware = ((stage - 580.dp) * .26f + 98.dp).coerceIn(94.dp, 166.dp)
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                CosmicBackground(art, season, ambient, true, Modifier.fillMaxWidth().height(stage))
                Column(
                    Modifier.fillMaxWidth().heightIn(min = stage).padding(bottom = if (stage < 650.dp) 8.dp else 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(Modifier.fillMaxWidth().heightIn(min = stage * HeroClearance)) { header() }
                    content(hardware, false)
                }
            }
        }
    }
}

@Composable
private fun HomeHeader(
    season: AppSeason,
    demo: Boolean,
    scanning: Boolean,
    ambient: Boolean,
    grid: Boolean,
    scanLabel: String,
    onDemo: () -> Unit,
    onScan: () -> Unit,
    onOpenSeason: () -> Unit,
    onView: () -> Unit,
) {
    val p = LocalGlassPalette.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 8.dp)) {
        val compact = maxWidth < 350.dp
        val doubleView = maxWidth >= 322.dp
        val keyWidth = when {
            maxWidth < 290.dp -> 36.dp
            compact -> 39.dp
            else -> 43.dp
        }
        val viewWidth = if (compact) 34.dp else 37.dp
        val wordmarkSize = with(LocalDensity.current) { (if (compact) 14.dp else 15.dp).toSp() }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            LiquidGlassSurface(
                modifier = Modifier.weight(1f, fill = false), shape = CircleShape, style = GlassStyle.DarkPill,
            ) {
                Row(
                    Modifier.heightIn(min = 44.dp).padding(horizontal = if (compact) 10.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HuangTagMonogramGlyph(Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(
                        stringResource(R.string.app_name), color = p.inkStrong, fontSize = wordmarkSize,
                        fontWeight = FontWeight.SemiBold, letterSpacing = (-.35).sp, maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(7.dp))
            LiquidGlassSurface(shape = CircleShape, style = GlassStyle.DarkPill) {
                Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    ToolKey(Symbol.Play, if (demo) "退出演示" else "开启演示", demo, keyWidth, onDemo)
                    ToolKey(Symbol.Scan, scanLabel, scanning, keyWidth, onScan)
                    Box(Modifier.size(1.dp, 15.dp).background(p.divider))
                    ToolKey(season.symbol(), "季节主题与云端更新（${season.badge}）", ambient, keyWidth, onOpenSeason)
                    if (doubleView) {
                        ToolKey(Symbol.Card, "单卡视图", !grid, viewWidth) { if (grid) onView() }
                        ToolKey(Symbol.Grid, "网格视图", grid, viewWidth) { if (!grid) onView() }
                    } else {
                        ToolKey(
                            if (grid) Symbol.Card else Symbol.Grid, if (grid) "切换到单卡视图" else "切换到网格视图",
                            false, keyWidth, onView,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolKey(symbol: Symbol, label: String, active: Boolean, width: Dp, onClick: () -> Unit) {
    val p = LocalGlassPalette.current
    Box(
        Modifier.size(width, 44.dp).semantics {
            contentDescription = label
            selected = active
        }.glassPress(onClick),
        contentAlignment = Alignment.Center,
    ) {
        val view = symbol == Symbol.Card || symbol == Symbol.Grid
        if (active && view) {
            Box(Modifier.size(33.dp).liquidGlass(CircleShape, GlassStyle.ControlButton, p.accent, .65.dp, p))
        }
        val iconTint = when {
            active && (symbol == Symbol.Blossom || symbol == Symbol.Sun || symbol == Symbol.Leaf) -> p.accent
            active -> p.inkStrong
            else -> p.subtext
        }
        LineIcon(symbol, size = if (view) 17.dp else 20.dp, color = iconTint)
        if (active && !view) {
            val dot = if (symbol == Symbol.Scan) p.positive else p.accent
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(3.5.dp).background(dot, CircleShape))
        }
    }
}

@Composable
private fun PageIndicator(count: Int, page: Int, compact: Boolean) {
    val p = LocalGlassPalette.current
    if (count <= 1) {
        Spacer(Modifier.height(if (compact) 10.dp else 18.dp))
        return
    }
    Row(
        Modifier.height(if (compact) 17.dp else 31.dp)
            .semantics { contentDescription = "第 ${page + 1} 台，共 $count 台" },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val first = (page - 3).coerceIn(0, (count - 7).coerceAtLeast(0))
        repeat(minOf(count, 7)) { i ->
            val selected = i + first == page
            Box(
                Modifier.size(if (selected) 16.dp else 5.dp, 5.dp)
                    .background(if (selected) p.inkStrong else p.muted.copy(alpha = .45f), CircleShape),
            )
        }
    }
}

@Composable
private fun DeviceCard(
    tag: DiscoveredTag,
    hardwareSize: Dp,
    grid: Boolean,
    onOpen: () -> Unit,
    onRing: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    val p = LocalGlassPalette.current
    val shape = RoundedCornerShape(if (grid || compact) 26.dp else 34.dp)
    val fontScale = LocalDensity.current.fontScale
    val width = when {
        grid -> Modifier.fillMaxWidth()
        compact -> Modifier.width(164.dp + 88.dp * fontScale)
        else -> Modifier.width(maxOf(hardwareSize + 65.dp, 96.dp + 80.dp * fontScale))
    }
    LiquidGlassSurface(
        modifier = width.glassPress(onOpen, shape = shape),
        style = GlassStyle.FrostedHero, shape = shape,
        accentGlow = if (tag.isRinging) p.warning else null,
    ) {
        if (compact) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                HuangTagHardwareRender(tag.category, tag.isRinging, tag.isOnline, Modifier.size(hardwareSize))
                DeviceReading(tag, grid = false)
            }
        } else {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (grid) 14.dp else 17.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (grid) {
                    Text(tag.title, color = p.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HuangTagHardwareRender(tag.category, tag.isRinging, tag.isOnline, Modifier.size(hardwareSize))
                Spacer(Modifier.height(6.dp))
                DeviceReading(tag, grid)
                if (onRing != null) {
                    Spacer(Modifier.height(12.dp))
                    GlassAction("响铃", Symbol.Bell, onRing, Modifier.fillMaxWidth(), enabled = tag.isOnline)
                }
            }
        }
    }
}

@Composable
private fun DeviceReading(tag: DiscoveredTag, grid: Boolean) {
    val p = LocalGlassPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        GlassBatteryIcon(tag.batteryPercent, tag.isLowBattery, Modifier.size(11.dp, 17.dp))
        Spacer(Modifier.width(5.dp))
        Text("${tag.batteryPercent}%", color = if (tag.isLowBattery) p.danger else p.ink,
            fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Box(Modifier.padding(horizontal = if (grid) 7.dp else 12.dp).size(1.dp, 13.dp).background(p.divider))
        if (!grid && tag.isOnline) {
            LineIcon(if (tag.isRinging) Symbol.Bell else Symbol.Signal, size = 17.dp, color = p.ink)
            Spacer(Modifier.width(5.dp))
        }
        Text(
            when {
                !tag.isOnline -> "离线"
                tag.isRinging -> "响铃中"
                grid -> "${metersText(tag.estimatedMeters)} m"
                else -> "BLE"
            },
            color = if (tag.isOnline) p.ink else p.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun ActionPair(
    secondWeight: Float = 1f,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val required = with(LocalDensity.current) {
            val label = if (secondWeight > 1f) 84.sp else 56.sp
            10.dp + (label.toDp() + 42.dp) * (1f + 1f / secondWeight)
        }
        if (maxWidth < required) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                first(Modifier.weight(1f))
                second(Modifier.weight(secondWeight))
            }
        }
    }
}

@Composable
private fun ConsolePanel(content: @Composable () -> Unit) {
    LiquidGlassSurface(
        modifier = Modifier.widthIn(max = 500.dp).fillMaxWidth().padding(horizontal = 15.dp),
        shape = RoundedCornerShape(34.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            content()
        }
    }
}

@Composable
private fun DeviceSummary(tag: DiscoveredTag, onEdit: () -> Unit) {
    val p = LocalGlassPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = 4.dp, end = 6.dp)) {
            Text(tag.title, color = p.inkStrong, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    !tag.isOnline -> "离线  ·  ${formatAgo(tag.lastSeenMs)}"
                    tag.isLowBattery -> "电量偏低  ·  建议更换 CR2032"
                    else -> "${tag.category.label}  ·  约 ${metersText(tag.estimatedMeters)} m  ·  ${tag.smoothedRssi.roundToInt()} dBm"
                },
                color = if (tag.isLowBattery) p.danger else p.subtext, fontSize = 12.5.sp,
            )
        }
        LiquidGlassIconButton(onClick = onEdit) {
            Icon(Icons.Default.Edit, "编辑设备", tint = p.ink, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun GlassAction(
    text: String,
    symbol: Symbol,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    val p = LocalGlassPalette.current
    LiquidGlassButton(
        onClick, modifier.heightIn(min = 50.dp), enabled, tint,
        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 11.dp),
    ) {
        LineIcon(symbol, size = 19.dp, color = p.inkStrong)
        Spacer(Modifier.width(7.dp))
        Text(text, color = p.inkStrong, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun AccessButton(label: String, onClick: () -> Unit) {
    val p = LocalGlassPalette.current
    LiquidGlassButton(onClick, modifier = Modifier.fillMaxWidth(), tint = p.warning) {
        Text(label, fontSize = 14.sp, color = p.inkStrong, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun CheckUpdateGlassButton(
    currentVersionName: String,
    updateState: AppUpdateState,
    onClick: () -> Unit,
) {
    val p = LocalGlassPalette.current
    val hasNew = updateState is AppUpdateState.Available || updateState is AppUpdateState.ReadyToInstall
    val statusLabel = when (updateState) {
        is AppUpdateState.Checking -> "正在检查更新..."
        is AppUpdateState.Available -> "发现新版 v${updateState.manifest.versionName} · 点击下载"
        is AppUpdateState.Downloading -> "正在下载更新 ${(updateState.progress * 100).roundToInt()}%"
        is AppUpdateState.ReadyToInstall -> "新版已就绪 · 点击安装"
        else -> "检查更新  ·  v${currentVersionName.substringBefore('-')}"
    }
    LiquidGlassButton(
        onClick = onClick,
        tint = if (hasNew) p.positive else null,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
    ) {
        LineIcon(Symbol.CloudUpdate, size = 17.dp, color = if (hasNew) p.positive else p.inkStrong)
        Spacer(Modifier.width(7.dp))
        Text(
            text = statusLabel,
            color = p.inkStrong,
            fontSize = 13.sp,
            fontWeight = if (hasNew) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (hasNew) {
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(6.dp).background(p.positive, CircleShape))
        }
    }
}

@Composable
private fun EmptyHero(
    state: TagUiState,
    hardware: Dp,
    scanLabel: String,
    onScan: () -> Unit,
    onTryDemo: () -> Unit,
    currentVersionName: String,
    updateState: AppUpdateState,
    onOpenUpdateDialog: () -> Unit,
    compact: Boolean,
) {
    val p = LocalGlassPalette.current
    val status: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LineIcon(Symbol.Scan, 17.dp, color = p.ink)
            Spacer(Modifier.width(6.dp))
            Text(if (state.isScanning) "正在扫描" else "等待连接", color = p.ink, fontSize = 13.sp)
        }
    }
    LiquidGlassSurface(
        Modifier.width(if (compact) 252.dp else hardware + 65.dp),
        shape = RoundedCornerShape(if (compact) 26.dp else 34.dp), style = GlassStyle.FrostedHero,
    ) {
        if (compact) {
            Row(
                Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                HuangTagHardwareRender(TagCategory.KEYS, false, false, Modifier.size(hardware))
                status()
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                HuangTagHardwareRender(TagCategory.KEYS, false, false, Modifier.size(hardware))
                status()
            }
        }
    }
    if (compact) Spacer(Modifier.height(10.dp))
    ConsolePanel {
        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                when {
                    !state.hasBlePermissions -> "允许发现附近的设备"
                    !state.isBluetoothEnabled -> "蓝牙已关闭"
                    state.isScanning -> "正在寻找 Huang-Tag"
                    else -> "添加 Huang-Tag"
                },
                color = p.inkStrong, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            )
            Text(
                when {
                    !state.hasBlePermissions -> "授权后即可搜索附近的 Huang-Tag 并控制响铃。"
                    !state.isBluetoothEnabled -> "打开蓝牙以搜索设备，也可以先体验演示。"
                    else -> "装入 CR2032 电池，将设备靠近手机。"
                },
                color = p.subtext, fontSize = 13.sp,
            )
        }
        ActionPair(
            secondWeight = 1.28f,
            first = { GlassAction("演示", Symbol.Play, onTryDemo, it) },
            second = { GlassAction(scanLabel, Symbol.Scan, onScan, it, tint = p.accent) },
        )
        CheckUpdateGlassButton(
            currentVersionName = currentVersionName,
            updateState = updateState,
            onClick = onOpenUpdateDialog,
        )
        state.notice?.let { StatusBannerChip(it) }
    }
}

@Composable
private fun CosmicRadarDetailScreen(
    tag: DiscoveredTag,
    state: TagUiState,
    season: AppSeason,
    effectsEnabled: Boolean,
    onOpenSeasonSheet: () -> Unit,
    onBack: () -> Unit,
    onReconnect: () -> Unit,
    onSaveMeta: (String, TagCategory) -> Unit,
    onRemoveSaved: () -> Unit,
    onHapticToggle: (Boolean) -> Unit,
    onDemoRssiChange: (Int) -> Unit,
    onToggleAutoRadar: () -> Unit,
    onSendBuzzerMode: (BuzzerMode) -> Unit,
    onFrequencyChange: (Int, Boolean) -> Unit,
    onRefreshTelemetry: () -> Unit,
    onPickOtaFirmware: () -> Unit,
    onDismissOta: () -> Unit,
) {
    val p = LocalGlassPalette.current
    var showEdit by rememberSaveable(tag.address) { mutableStateOf(false) }
    var showAdvanced by rememberSaveable(tag.address) { mutableStateOf(false) }
    val connected = state.connectionState == ConnectionState.CONNECTED
    val zoneColor = if (tag.isOnline) zoneGlowColor(tag.radarZone, p) else p.muted
    val ringing = state.autoRadarRinging || state.activeBuzzerMode != BuzzerMode.OFF

    RadarLayout(
        header = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LiquidGlassIconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", Modifier.size(20.dp), tint = p.inkStrong)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(tag.title, color = p.inkStrong, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(state.connectionState.label, color = if (connected) p.positive else p.muted, fontSize = 12.sp)
                }
                LiquidGlassSurface(shape = CircleShape, style = GlassStyle.DarkPill) {
                    Row(Modifier.padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        ToolKey(season.symbol(), "季节主题与云端更新", effectsEnabled, 41.dp, onOpenSeasonSheet)
                        Box(Modifier.size(41.dp, 44.dp).glassPress({ showEdit = true }), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Edit, "编辑设备", Modifier.size(18.dp), tint = p.ink)
                        }
                        Box(
                            Modifier.size(41.dp, 44.dp).glassPress(if (connected) onRefreshTelemetry else onReconnect),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.Refresh, if (connected) "刷新设备数据" else "重新连接",
                                Modifier.size(21.dp), tint = p.ink)
                        }
                    }
                }
            }
        },
        radar = { diameter ->
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                HolographicGlassRadarOrb(tag, ringing, zoneColor, diameter)
                Text(
                    when {
                        !tag.isOnline -> "设备已离线"
                        tag.radarZone == RadarZone.IMMEDIATE -> "就在手边"
                        tag.radarZone == RadarZone.NEAR -> "非常接近"
                        tag.radarZone == RadarZone.MEDIUM -> "在你附近"
                        else -> "信号较弱"
                    },
                    color = p.inkStrong, fontWeight = FontWeight.SemiBold, fontSize = 21.sp,
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    when {
                        !tag.isOnline -> "上次发现  ·  ${formatAgo(tag.lastSeenMs)}"
                        !connected -> "正在使用广播信号估算距离"
                        ringing -> "留意响铃声，距离根据蓝牙信号估算"
                        else -> "缓慢移动手机，观察估算距离的变化"
                    },
                    color = p.subtext, fontSize = 13.sp, textAlign = TextAlign.Center,
                )
            }
        },
        controls = {
            state.notice?.let { StatusBannerChip(it) }
            if (tag.isDemo) {
                LiquidGlassSurface(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 9.dp)) {
                        Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("演示信号", color = p.ink, fontSize = 13.sp)
                            Text("${state.demoSimulatedRssi} dBm", color = p.subtext, fontSize = 13.sp)
                        }
                        GlassSlider(
                            label = "演示信号强度",
                            value = state.demoSimulatedRssi.toFloat(), range = -92f..-42f, tint = zoneColor,
                            onChange = { onDemoRssiChange(it.roundToInt()) },
                        )
                    }
                }
            }

            LiquidGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp)) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassAction(
                        text = when {
                            !connected -> "重新连接"
                            state.autoRadarRinging -> "停止雷达响铃"
                            else -> "开启倒车雷达响铃"
                        },
                        symbol = if (connected) Symbol.Bell else Symbol.Scan,
                        onClick = if (connected) onToggleAutoRadar else onReconnect,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                        enabled = state.connectionState != ConnectionState.CONNECTING &&
                            state.connectionState != ConnectionState.DISCONNECTING,
                        tint = if (state.autoRadarRinging) p.danger else p.accent,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(BuzzerMode.SINGLE_CHIRP, BuzzerMode.ALERT_TRIPLE, BuzzerMode.OFF).forEach { mode ->
                            LiquidGlassButton(
                                onClick = { onSendBuzzerMode(mode) }, enabled = connected,
                                modifier = Modifier.weight(1f), contentPadding = PaddingValues(5.dp),
                            ) {
                                Text(
                                    when (mode) {
                                        BuzzerMode.SINGLE_CHIRP -> "滴一声"
                                        BuzzerMode.ALERT_TRIPLE -> "三连音"
                                        else -> "静音"
                                    },
                                    color = p.inkStrong, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = p.divider)
                    GlassToggleSwitch(
                        label = "触觉反馈", description = "越靠近，手机振动越快",
                        checked = state.hapticEnabled, onCheckedChange = onHapticToggle,
                    )
                }
            }
            LiquidGlassSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        GlassBatteryIcon(tag.batteryPercent, tag.isLowBattery, Modifier.size(15.dp, 23.dp))
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text("CR2032 电池", color = p.inkStrong, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text(
                                if (tag.isLowBattery) "${tag.batteryMv} mV  ·  建议更换" else "${tag.batteryMv} mV",
                                color = if (tag.isLowBattery) p.danger else p.subtext, fontSize = 12.sp,
                            )
                        }
                        Text("${tag.batteryPercent}%", color = if (tag.isLowBattery) p.danger else p.inkStrong,
                            fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                    }
                    GlassMeter(tag.batteryPercent / 100f, if (tag.isLowBattery) p.danger else p.positive)
                }
            }

            LiquidGlassSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable { showAdvanced = !showAdvanced },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Build, null, Modifier.size(17.dp), tint = p.subtext)
                        Spacer(Modifier.width(10.dp))
                        Text("声腔调谐与固件升级", Modifier.weight(1f), color = p.inkStrong,
                            fontWeight = FontWeight.Medium, fontSize = 15.sp)
                        Text(if (showAdvanced) "收起" else "展开", color = p.subtext, fontSize = 13.sp)
                    }
                    AnimatedVisibility(visible = showAdvanced) {
                        Column(Modifier.padding(bottom = 12.dp)) {
                            HorizontalDivider(color = p.divider)
                            Spacer(Modifier.height(15.dp))
                            Text("声腔频率  ·  ${state.tunedFreqHz} Hz", color = p.ink, fontSize = 14.sp)
                            GlassSlider(
                                label = "声腔频率",
                                value = state.tunedFreqHz.toFloat(),
                                range = TagProtocol.MIN_FREQ_HZ.toFloat()..TagProtocol.MAX_FREQ_HZ.toFloat(),
                                enabled = connected, tint = p.accent,
                                onChange = { raw ->
                                    val hz = ((raw / 50f).roundToInt() * 50)
                                        .coerceIn(TagProtocol.MIN_FREQ_HZ, TagProtocol.MAX_FREQ_HZ)
                                    onFrequencyChange(hz, false)
                                },
                                onFinished = { onFrequencyChange(state.tunedFreqHz, true) },
                            )
                            Text("松开滑块后，Huang-Tag 会短响一声。", color = p.subtext, fontSize = 12.sp)
                            Spacer(Modifier.height(16.dp))
                            HorizontalDivider(color = p.divider)
                            Spacer(Modifier.height(16.dp))
                            Text("蓝牙固件升级（Tag OTA）", color = p.inkStrong, fontSize = 15.sp,
                                fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(7.dp))
                            Text("选择适用于 CH592F 主板的 .bin 文件，免拆壳蓝牙无线写入新固件。", color = p.subtext,
                                fontSize = 12.sp, lineHeight = 18.sp)
                            Spacer(Modifier.height(14.dp))
                            when (val ota = state.otaState) {
                                OtaState.Idle -> LiquidGlassButton(
                                    onClick = onPickOtaFirmware, enabled = connected, tint = p.accent,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("选择固件并升级", color = p.inkStrong, fontSize = 14.sp)
                                }
                                is OtaState.InProgress -> {
                                    Text(ota.stage.branded(), color = p.accent, fontSize = 13.sp)
                                    Spacer(Modifier.height(9.dp))
                                    GlassMeter(ota.progress, p.accent)
                                }
                                is OtaState.Success, is OtaState.Error -> {
                                    val success = ota is OtaState.Success
                                    val message = if (ota is OtaState.Success) ota.message else (ota as OtaState.Error).message
                                    Text(message.branded(), color = if (success) p.positive else p.danger, fontSize = 13.sp)
                                    Spacer(Modifier.height(10.dp))
                                    LiquidGlassButton(onClick = onDismissOta, modifier = Modifier.fillMaxWidth()) {
                                        Text(if (success) "完成" else "关闭提示", color = p.inkStrong, fontSize = 14.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    )

    if (showEdit) {
        GlassEditTagDialog(
            initialName = tag.title, initialCategory = tag.category, onDismiss = { showEdit = false },
            onConfirm = { name, cat ->
                onSaveMeta(name, cat)
                showEdit = false
            },
            onRemove = if (tag.isSaved && !tag.isDemo) onRemoveSaved else null,
        )
    }
}

@Composable
private fun RadarLayout(
    header: @Composable () -> Unit,
    radar: @Composable (Dp) -> Unit,
    controls: @Composable () -> Unit,
) {
    BoxWithConstraints(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        val spacing = Arrangement.spacedBy(12.dp)
        if (maxWidth >= 560.dp && (maxWidth >= maxHeight * .9f || maxWidth >= 768.dp)) {
            Column(Modifier.widthIn(max = 1080.dp).fillMaxSize().padding(top = 8.dp)) {
                header()
                Row(
                    Modifier.weight(1f).fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    BoxWithConstraints(Modifier.weight(.46f).fillMaxHeight()) {
                        val diameter = (maxHeight - 60.dp).coerceIn(202.dp, 310.dp).coerceAtMost(maxWidth)
                        Column(
                            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            radar(diameter)
                        }
                    }
                    Column(
                        Modifier.weight(.54f).verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
                        verticalArrangement = spacing,
                    ) {
                        controls()
                    }
                }
            }
        } else {
            val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.32f)
            val diameter = minOf((maxHeight - 534.dp).coerceIn(234.dp, 266.dp) * scale, maxWidth)
            Column(
                Modifier.widthIn(max = 540.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
                verticalArrangement = spacing,
            ) {
                header()
                radar(diameter)
                controls()
            }
        }
    }
}

@Composable
private fun StatusBannerChip(message: String) {
    val p = LocalGlassPalette.current
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        },
        shape = RoundedCornerShape(18.dp),
        style = GlassStyle.DarkPill,
        borderWidth = .62.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(Modifier.size(6.dp).background(p.warning, CircleShape))
            Text(
                text = message.branded(), color = p.subtext, fontSize = 12.sp,
                lineHeight = 18.sp, modifier = Modifier.weight(1f),
            )
        }
    }
}

/** 单层 Apple Liquid Glass 滑轨开关（亮暗双模式自适应 + 无障碍语义）。 */
@Composable
private fun GlassToggleSwitch(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val p = LocalGlassPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val fraction by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = .74f, stiffness = 560f),
        label = "glassSwitchThumb",
    )
    val pressure by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = .72f, stiffness = 960f),
        label = "glassSwitchPress",
    )
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(
                value = checked,
                interactionSource = interaction,
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = p.inkStrong, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(3.dp))
            Text(description, color = p.subtext, fontSize = 12.sp)
        }
        Box(
            Modifier.size(54.dp, 32.dp).liquidGlass(CircleShape, GlassStyle.DarkPill, palette = p)
                .drawWithCache {
                    val radius = (size.height / 2f - 3.dp.toPx()).coerceAtLeast(1f)
                    val travel = size.width - size.height
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    val rail = if (p.isLight) {
                        Brush.verticalGradient(
                            0f to p.positive.copy(alpha = .78f),
                            .55f to p.positive.copy(alpha = .92f),
                            1f to p.positive.copy(alpha = .74f),
                        )
                    } else {
                        Brush.verticalGradient(
                            0f to Color(0xB088C6AB), .55f to Color(0x914C876D), 1f to Color(0xBA71AD95),
                        )
                    }
                    val crystal = Brush.radialGradient(
                        0f to Color.White, .68f to Color(0xFFF3F6FC), 1f to Color(0xFFC2C9D6),
                        center = Offset(-.23f, -.38f) * radius, radius = radius * 1.43f,
                    )
                    val rim = Brush.linearGradient(
                        0f to Color.White, .52f to Color(0x40E4EDFF), 1f to Color.White,
                        start = Offset(-radius, -radius), end = Offset(radius, radius),
                    )
                    val edge = Stroke(.8.dp.toPx())
                    val shadowColor = if (p.isLight) Color(0x32000000) else Color(0x4D000000)
                    val shadowOffset = Offset(0f, 1.dp.toPx())
                    onDrawBehind {
                        val t = fraction.coerceIn(-.035f, 1.035f)
                        val squeeze = pressure.coerceIn(0f, 1f)
                        drawRect(rail, alpha = t.coerceIn(0f, 1f))
                        drawRect(Color.White, alpha = .10f * squeeze)
                        val dx = if (rtl) 1f - t else t
                        translate(size.height / 2f + travel * dx, size.height / 2f) {
                            scale(1f + squeeze * .105f, 1f - squeeze * .045f, pivot = Offset.Zero) {
                                drawCircle(shadowColor, radius * 1.07f, shadowOffset)
                                drawCircle(crystal, radius, Offset.Zero)
                                drawCircle(rim, radius, Offset.Zero, style = edge)
                            }
                        }
                    }
                },
        )
    }
}

@Composable
private fun GlassMeter(progress: Float, tint: Color) {
    val p = LocalGlassPalette.current
    Box(Modifier.fillMaxWidth().height(9.dp).liquidGlass(CircleShape, GlassStyle.DarkPill, borderWidth = .6.dp, palette = p)) {
        val barBrush = if (p.isLight) {
            Brush.verticalGradient(listOf(tint.copy(alpha = .78f), tint, tint.copy(alpha = .85f)))
        } else {
            Brush.verticalGradient(listOf(p.ink, tint, tint.copy(alpha = .58f)))
        }
        Box(
            Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(9.dp).clip(CircleShape).background(barBrush),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GlassSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    tint: Color,
    enabled: Boolean = true,
    onChange: (Float) -> Unit,
    onFinished: (() -> Unit)? = null,
) {
    val p = LocalGlassPalette.current
    val clamped = value.coerceIn(range.start, range.endInclusive)
    Slider(
        value = clamped, valueRange = range, enabled = enabled, onValueChange = onChange,
        onValueChangeFinished = onFinished,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }
            .graphicsLayer { alpha = if (enabled) 1f else .48f },
        thumb = {
            Box(
                Modifier.size(30.dp, 26.dp).liquidGlass(CircleShape, GlassStyle.ControlButton, tint, palette = p)
                    .background(Brush.verticalGradient(listOf(Color(0xFAFFFFFF), Color(0xB8E0E4F0)))),
            )
        },
        track = {
            GlassMeter((clamped - range.start) / (range.endInclusive - range.start), tint)
        },
    )
}

@Composable
private fun HolographicGlassRadarOrb(tag: DiscoveredTag, ringing: Boolean, accent: Color, diameter: Dp) {
    val p = LocalGlassPalette.current
    val ratio by animateFloatAsState(
        if (tag.isOnline) tag.radarZone.proximityRatio else 0f,
        animationSpec = tween(540), label = "proximity",
    )
    val density = LocalDensity.current
    val readout = with(density) { minOf(43.sp.toDp(), diameter * .162f).toSp() }
    val caption = with(density) { minOf(12.sp.toDp(), diameter * .059f).toSp() }
    val signal = with(density) { minOf(14.sp.toDp(), diameter * .063f).toSp() }

    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().drawWithCache {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension * .445f
            val lens = r * .72f
            val glow = Brush.radialGradient(
                0f to accent.copy(alpha = if (p.isLight) .14f else .11f),
                .71f to accent.copy(alpha = if (p.isLight) .20f else .17f),
                1f to Color.Transparent,
                center = c, radius = r * 1.13f,
            )
            val glass = if (p.isLight) {
                Brush.radialGradient(
                    0f to Color(0xF6FFFFFF),
                    .60f to Color(0xECFFFDFD),
                    .88f to p.lowerAmbient.copy(alpha = .28f),
                    1f to p.edgeContrast.copy(alpha = .26f),
                    center = c, radius = lens,
                )
            } else {
                Brush.radialGradient(
                    0f to Color(0xFA0D0F14), .58f to Color(0xF5191B23),
                    .84f to Color(0xE21C202A), .96f to accent.copy(alpha = .23f), 1f to Color(0xCD303440),
                    center = c, radius = lens,
                )
            }
            val top = c - Offset(lens, lens)
            val glint = Brush.radialGradient(
                0f to Color(if (p.isLight) 0x99FFFFFF else 0x6BFFFFFF),
                .65f to Color(0x0FFFFFFF),
                1f to Color.Transparent,
                center = c - Offset(.42f, .96f) * lens, radius = lens * .86f,
            )
            val rim = if (p.isLight) {
                Brush.linearGradient(
                    0f to Color.White, .30f to p.edgeContrast.copy(alpha = .42f),
                    .68f to accent.copy(alpha = .45f), 1f to Color.White,
                    start = top, end = c + Offset(lens, lens),
                )
            } else {
                Brush.linearGradient(
                    0f to Color.White, .27f to Color(0x83EBF1FF), .48f to Color(0x1ED6DDF4),
                    .75f to accent.copy(alpha = .39f), .92f to Color(0xD4FFFFFF), 1f to Color(0x3EFFFFFF),
                    start = top, end = c + Offset(lens, lens),
                )
            }
            val crescent = Brush.linearGradient(
                0f to Color.Transparent, .42f to Color(if (p.isLight) 0xAAFFFFFF else 0x72FFFFFF),
                .77f to accent.copy(alpha = .24f), 1f to Color.Transparent,
                start = Offset(c.x - lens, c.y), end = Offset(c.x + lens, c.y),
            )
            val mark = monogramPath(c, lens * 1.24f)
            val tick = .9.dp.toPx()
            val hairline = Stroke(.78.dp.toPx())
            val liquidRim = Stroke(1.35.dp.toPx())
            val broad = Stroke(3.4.dp.toPx(), cap = StrokeCap.Round)
            val arc = Brush.sweepGradient(
                0f to accent.copy(alpha = .66f), .78f to accent, 1f to if (p.isLight) accent else Color.White, center = c,
            )
            val dialStart = c - Offset(r, r)
            val dialSize = Size(2 * r, 2 * r)
            val trackBg = if (p.isLight) p.edgeContrast.copy(alpha = .22f) else Color(0x33CFD3DD)
            val innerTrack = if (p.isLight) p.edgeContrast.copy(alpha = .20f) else Color(0x32DDE0EA)
            val majorTick = if (p.isLight) p.ink.copy(alpha = .48f) else Color(0xB2F6F7FB)
            val minorTick = if (p.isLight) p.ink.copy(alpha = .22f) else Color(0x51DFE4F3)

            onDrawBehind {
                drawCircle(glow, r * 1.13f, c)
                drawCircle(trackBg, r, c, style = broad)
                drawCircle(innerTrack, r * .84f, c, style = hairline)
                repeat(60) { index ->
                    val theta = PI * index / 30
                    val unit = Offset(cos(theta).toFloat(), sin(theta).toFloat())
                    val major = index % 5 == 0
                    drawLine(
                        if (major) majorTick else minorTick,
                        c + unit * (r * if (major) .865f else .907f), c + unit * (r * .945f),
                        tick, StrokeCap.Round,
                    )
                }
                if (p.isLight) {
                    drawCircle(p.edgeContrast.copy(alpha = .16f), lens * 1.03f, c + Offset(0f, 3.dp.toPx()))
                }
                drawCircle(glass, lens, c)
                drawCircle(glint, lens, c)
                drawPath(mark, if (p.isLight) accent else Color.White, alpha = if (p.isLight) .085f else .075f)
                drawPath(mark, rim, alpha = if (p.isLight) .16f else .105f, style = hairline)
                drawCircle(rim, lens, c, style = liquidRim)
                drawCircle(rim, lens * .957f, c, alpha = .22f, style = hairline)
                drawArc(Color.White, 220f, 54f, false, top, Size(2 * lens, 2 * lens), alpha = .55f, style = liquidRim)
                val inner = lens * .909f
                drawArc(crescent, 19f, 126f, false, c - Offset(inner, inner), Size(2 * inner, 2 * inner), style = liquidRim)
                if (ratio > 0f) {
                    rotate(-90f, c) {
                        drawArc(arc, 0f, 360f * ratio, false, dialStart, dialSize, style = broad)
                    }
                    val angle = 2 * PI * ratio
                    val tip = c + Offset(sin(angle).toFloat(), -cos(angle).toFloat()) * r
                    drawCircle(accent, r * .082f, tip, alpha = .22f)
                    drawCircle(if (p.isLight) accent else Color.White, r * .036f, tip)
                }
            }
        })
        if (tag.isOnline) {
            val pulse = rememberInfiniteTransition(label = "radar")
            val duration = when (tag.radarZone) {
                RadarZone.IMMEDIATE -> 820
                RadarZone.NEAR -> 1170
                RadarZone.MEDIUM -> 1760
                RadarZone.FAR -> 2510
            }
            val phase by pulse.animateFloat(
                0f, 1f, infiniteRepeatable(tween(duration, easing = LinearEasing)), label = "sonar",
            )
            Box(Modifier.matchParentSize().graphicsLayer().drawWithCache {
                val wave = Stroke(if (ringing) 2.dp.toPx() else 1.1.dp.toPx())
                val radius = size.minDimension * .445f
                onDrawBehind {
                    val ease = sin(PI * phase).toFloat().coerceIn(0f, 1f)
                    drawCircle(
                        accent, radius * (.73f + .28f * phase),
                        alpha = ease * if (ringing) .68f else .34f, style = wave,
                    )
                }
            })
        }
        Column(
            Modifier.semantics(mergeDescendants = true) {},
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (tag.isOnline) "估算距离" else "设备离线", color = p.subtext,
                fontWeight = FontWeight.Medium, letterSpacing = .06.em, fontSize = caption,
            )
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.Center) {
                Text(
                    text = if (tag.isOnline) metersText(tag.estimatedMeters) else "—", maxLines = 1,
                    color = p.inkStrong, fontWeight = FontWeight.SemiBold, letterSpacing = (-.035).em,
                    fontSize = readout, lineHeight = 1.16.em,
                )
                if (tag.isOnline) {
                    Text(" m", Modifier.padding(bottom = diameter * .023f), color = p.ink,
                        fontSize = readout * .49f, fontWeight = FontWeight.Medium)
                }
            }
            Text(
                text = if (tag.isOnline) "${tag.smoothedRssi.roundToInt()} dBm" else "暂无信号",
                color = p.subtext, fontSize = signal, fontWeight = FontWeight.Medium,
            )
        }
    }
}

/**
 * 季节主题切换弹层（自动 / 春夏秋冬 + 动态落花/飘雪开关）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlassSeasonDialog(
    activeSeason: AppSeason,
    seasonPreference: SeasonPreference,
    effectsEnabled: Boolean,
    currentVersionName: String,
    onSelectSeason: (SeasonPreference) -> Unit,
    onToggleEffects: (Boolean) -> Unit,
    onOpenUpdate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalGlassPalette.current
    val autoDetected = remember { AppSeason.currentCalendarSeason() }

    Dialog(onDismissRequest = onDismiss) {
        LiquidGlassSurface(
            modifier = Modifier.fillMaxWidth().background(p.dialogBacking, RoundedCornerShape(28.dp)),
            shape = RoundedCornerShape(28.dp),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("四季画面与氛围", color = p.inkStrong, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                        Text("当前呈现：${activeSeason.label}", color = p.subtext, fontSize = 12.sp)
                    }
                    LineIcon(activeSeason.symbol(), size = 22.dp, color = p.accent)
                }

                LiquidGlassButton(
                    onClick = { onSelectSeason(SeasonPreference.AUTO) },
                    tint = if (seasonPreference == SeasonPreference.AUTO) p.accent else null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                ) {
                    Text(
                        text = "自动跟随当前季节（识别为${autoDetected.badge}）",
                        color = p.inkStrong,
                        fontSize = 13.sp,
                        fontWeight = if (seasonPreference == SeasonPreference.AUTO) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    listOf(
                        SeasonPreference.SPRING to Symbol.Blossom,
                        SeasonPreference.SUMMER to Symbol.Sun,
                        SeasonPreference.AUTUMN to Symbol.Leaf,
                        SeasonPreference.WINTER to Symbol.Snow,
                    ).forEach { (pref, sym) ->
                        val active = seasonPreference == pref
                        LiquidGlassButton(
                            onClick = { onSelectSeason(pref) },
                            tint = if (active) p.accent else null,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.heightIn(min = 42.dp).semantics { selected = active },
                        ) {
                            LineIcon(sym, size = 15.dp, color = if (active) p.accent else p.ink)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                pref.label,
                                color = if (active) p.inkStrong else p.subtext,
                                fontSize = 12.5.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }

                GlassToggleSwitch(
                    label = "动态季节飘落特效",
                    description = "当前：${activeSeason.effectLabel}",
                    checked = effectsEnabled,
                    onCheckedChange = onToggleEffects,
                )

                HorizontalDivider(color = p.divider)

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    LiquidGlassButton(onClick = onOpenUpdate, tint = p.accent, modifier = Modifier.weight(1f)) {
                        LineIcon(Symbol.CloudUpdate, size = 16.dp, color = p.inkStrong)
                        Spacer(Modifier.width(5.dp))
                        Text("检查更新 v${currentVersionName.substringBefore('-')}", color = p.inkStrong, fontSize = 13.sp)
                    }
                    LiquidGlassButton(onClick = onDismiss, modifier = Modifier.weight(0.75f)) {
                        Text("完成", color = p.subtext, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

/**
 * 专属一键「检查更新」液态玻璃弹窗：打开即自动联网检测最新版，发现新版本一键下载、校验并覆盖安装！
 */
@Composable
private fun GlassAppUpdateDialog(
    manifestUrl: String,
    updateState: AppUpdateState,
    currentVersionName: String,
    onCheckCloudUpdate: (String) -> Unit,
    onDownloadCloudUpdate: (UpdateManifest) -> Unit,
    onInstallCloudUpdate: (String) -> Unit,
    onDismissUpdateState: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalGlassPalette.current
    var urlText by rememberSaveable(manifestUrl) { mutableStateOf(manifestUrl) }
    var showSourceConfig by rememberSaveable { mutableStateOf(false) }

    // 点击「检查更新」打开弹窗时自动立即检查一次，实现真正的一键检测体验
    LaunchedEffect(Unit) {
        if ((updateState is AppUpdateState.Idle || updateState is AppUpdateState.UpToDate) && urlText.isNotBlank()) {
            onCheckCloudUpdate(urlText)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        LiquidGlassSurface(
            modifier = Modifier.fillMaxWidth().background(p.dialogBacking, RoundedCornerShape(28.dp)),
            shape = RoundedCornerShape(28.dp),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("软件在线更新", color = p.inkStrong, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                        Text("当前版本：v$currentVersionName", color = p.subtext, fontSize = 12.sp)
                    }
                    LineIcon(Symbol.CloudUpdate, size = 23.dp, color = p.accent)
                }

                when (val st = updateState) {
                    is AppUpdateState.Idle -> {
                        Text("点击下方按钮连接云端/局域网更新源检查最新版本。", color = p.subtext, fontSize = 13.sp)
                        LiquidGlassButton(
                            onClick = { onCheckCloudUpdate(urlText) },
                            tint = p.accent,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("立即检查更新", color = p.inkStrong, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    is AppUpdateState.Checking -> {
                        Text("正在连接 GitHub 云端检查新版 Huang-Tag...", color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        GlassMeter(0.45f, p.accent)
                    }
                    is AppUpdateState.UpToDate -> {
                        Text("当前已是最新版本（v${st.versionName}）", color = p.positive, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text("下次电脑端改完并打包新版本后，再次点击「检查更新」即可直接下载安装。", color = p.subtext, fontSize = 12.sp)
                        LiquidGlassButton(
                            onClick = { onCheckCloudUpdate(urlText) },
                            tint = p.accent,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("重新检查", color = p.inkStrong, fontSize = 13.5.sp)
                        }
                    }
                    is AppUpdateState.Available -> {
                        Text("发现新版本：v${st.manifest.versionName}", color = p.positive, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(st.manifest.changelog, color = p.ink, fontSize = 12.5.sp, lineHeight = 18.sp)
                        LiquidGlassButton(
                            onClick = { onDownloadCloudUpdate(st.manifest) },
                            tint = p.positive,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        ) {
                            LineIcon(Symbol.CloudUpdate, size = 18.dp, color = p.inkStrong)
                            Spacer(Modifier.width(7.dp))
                            Text("下载最新手机端软件", color = p.inkStrong, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    is AppUpdateState.Downloading -> {
                        val sizeText = if (st.totalKb > 0) "${st.downloadedKb} / ${st.totalKb} KB" else "${st.downloadedKb} KB"
                        Text("正在下载最新安装包（$sizeText）...", color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        GlassMeter(st.progress, p.accent)
                    }
                    is AppUpdateState.ReadyToInstall -> {
                        Text("v${st.manifest.versionName} 下载并安全校验完成！", color = p.positive, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        LiquidGlassButton(
                            onClick = { onInstallCloudUpdate(st.apkPath) },
                            tint = p.positive,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        ) {
                            Text("立即安装新版 Huang-Tag", color = p.inkStrong, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    is AppUpdateState.Error -> {
                        Text(st.message, color = p.danger, fontSize = 12.5.sp, lineHeight = 18.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LiquidGlassButton(onClick = onDismissUpdateState, modifier = Modifier.weight(1f)) {
                                Text("重置", color = p.subtext, fontSize = 13.sp)
                            }
                            LiquidGlassButton(
                                onClick = { onCheckCloudUpdate(urlText) },
                                tint = p.accent,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("重试检查", color = p.inkStrong, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }

                HorizontalDivider(color = p.divider)

                Row(
                    Modifier.fillMaxWidth().clickable { showSourceConfig = !showSourceConfig }.padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("更新源地址（云端 / Wi-Fi 局域网）", color = p.subtext, fontSize = 12.sp)
                    Text(if (showSourceConfig) "收起" else "修改", color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }

                AnimatedVisibility(visible = showSourceConfig || updateState is AppUpdateState.Error) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = urlText,
                            onValueChange = { urlText = it },
                            singleLine = true,
                            placeholder = { Text("https://.../update_manifest.json", color = p.muted, fontSize = 12.sp) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = p.inkStrong,
                                unfocusedTextColor = p.ink,
                                focusedBorderColor = p.accent,
                                unfocusedBorderColor = p.divider,
                                cursorColor = p.accent,
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "支持 Gitee/GitHub 云端直链或电脑局域网 Wi-Fi 地址，填好点「重试/重新检查」即自动记住。",
                            color = p.muted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                }

                LiquidGlassButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("关闭", color = p.subtext, fontSize = 14.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlassEditTagDialog(
    initialName: String,
    initialCategory: TagCategory,
    onDismiss: () -> Unit,
    onConfirm: (String, TagCategory) -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    val p = LocalGlassPalette.current
    var text by rememberSaveable { mutableStateOf(initialName) }
    var selectedCat by rememberSaveable { mutableStateOf(initialCategory) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        LiquidGlassSurface(
            modifier = Modifier.fillMaxWidth().background(p.dialogBacking, RoundedCornerShape(28.dp)),
            shape = RoundedCornerShape(28.dp),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("编辑物品", color = p.inkStrong, fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    placeholder = { Text("家门钥匙", color = p.muted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = p.inkStrong, unfocusedTextColor = p.ink,
                        focusedBorderColor = p.accent, unfocusedBorderColor = p.divider, cursorColor = p.accent,
                    ),
                    shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth(),
                )
                Text("分类与机身配色", color = p.subtext, fontSize = 13.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    TagCategory.entries.forEach { cat ->
                        val active = selectedCat == cat
                        LiquidGlassButton(
                            onClick = { selectedCat = cat }, tint = if (active) p.accent else null,
                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 7.dp),
                            modifier = Modifier.semantics { selected = active },
                        ) {
                            Text(cat.label, color = if (active) p.inkStrong else p.muted,
                                fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    LiquidGlassButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("取消", color = p.subtext, fontSize = 14.sp)
                    }
                    LiquidGlassButton(onClick = { onConfirm(text, selectedCat) }, tint = p.accent, modifier = Modifier.weight(1f)) {
                        Text("保存", color = p.inkStrong, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    }
                }
                if (onRemove != null) {
                    HorizontalDivider(color = p.divider)
                    LiquidGlassButton(
                        onClick = { if (confirmRemove) onRemove() else confirmRemove = true },
                        tint = if (confirmRemove) p.danger else null, modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Delete, null, tint = p.danger, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (confirmRemove) "确认移除此物品" else "从收藏移除", color = p.danger, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassBatteryIcon(percent: Int, isLow: Boolean, modifier: Modifier = Modifier) {
    val p = LocalGlassPalette.current
    val fill = when {
        isLow || percent < 20 -> p.danger
        percent < 45 -> p.warning
        else -> p.ink
    }
    Canvas(modifier = modifier) {
        val capH = size.height * 0.12f
        val capW = size.width * 0.44f
        drawRoundRect(
            color = fill.copy(alpha = 0.9f),
            topLeft = Offset((size.width - capW) / 2f, 0f),
            size = Size(capW, capH),
            cornerRadius = CornerRadius(2f, 2f),
        )
        val bodyTop = capH + 1.dp.toPx()
        val bodyH = size.height - bodyTop
        drawRoundRect(
            color = fill.copy(alpha = 0.9f),
            topLeft = Offset(0f, bodyTop),
            size = Size(size.width, bodyH),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = Stroke(width = 1.3.dp.toPx()),
        )
        val innerPad = 2.2.dp.toPx()
        val availH = (bodyH - innerPad * 2f).coerceAtLeast(1f)
        val fillH = (availH * (percent / 100f)).coerceAtLeast(2f)
        drawRoundRect(
            color = fill,
            topLeft = Offset(innerPad, bodyTop + innerPad + (availH - fillH)),
            size = Size((size.width - innerPad * 2f).coerceAtLeast(1f), fillH),
            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
        )
    }
}

private enum class Symbol { Play, Scan, Snow, Blossom, Sun, Leaf, Grid, Card, Bell, Scope, Signal, CloudUpdate }

/** Thin rounded strokes on a 24-unit grid, with no extended icon dependency. */
@Composable
private fun LineIcon(symbol: Symbol, size: Dp, color: Color = LocalGlassPalette.current.ink) {
    val stroke = remember { Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val shape = remember(symbol) {
        Path().apply {
            when (symbol) {
                Symbol.Play -> {
                    moveTo(9.9f, 8.1f)
                    lineTo(16.2f, 12f)
                    lineTo(9.9f, 15.9f)
                    close()
                }
                Symbol.Bell -> {
                    moveTo(4f, 17f)
                    cubicTo(4f, 15f, 6f, 15f, 6f, 10f)
                    cubicTo(6f, 1f, 18f, 1f, 18f, 10f)
                    cubicTo(18f, 15f, 20f, 15f, 20f, 17f)
                    close()
                    moveTo(10f, 20f)
                    cubicTo(11f, 22f, 13f, 22f, 14f, 20f)
                    moveTo(12f, 2f)
                    lineTo(12f, 3.3f)
                }
                Symbol.Scan -> {
                    moveTo(3f, 8f)
                    lineTo(3f, 6f)
                    quadraticTo(3f, 3f, 6f, 3f)
                    lineTo(8f, 3f)
                }
                Symbol.Snow -> {
                    moveTo(12f, 12f)
                    lineTo(12f, 1.5f)
                    moveTo(9.2f, 4f)
                    lineTo(12f, 6.5f)
                    lineTo(14.8f, 4f)
                }
                Symbol.Blossom -> {
                    // Single cherry petal rotated 5x around center (12, 12)
                    moveTo(12f, 10f)
                    cubicTo(9.2f, 7.6f, 9.2f, 3.4f, 11.2f, 2.4f)
                    lineTo(12f, 3.6f)
                    lineTo(12.8f, 2.4f)
                    cubicTo(14.8f, 3.4f, 14.8f, 7.6f, 12f, 10f)
                }
                Symbol.Leaf -> {
                    moveTo(5f, 19f)
                    cubicTo(5f, 10f, 10f, 4.5f, 19.5f, 4.5f)
                    cubicTo(19.5f, 14f, 14f, 19f, 5f, 19f)
                    close()
                }
                Symbol.CloudUpdate -> {
                    moveTo(6.8f, 17.5f)
                    cubicTo(4.0f, 17.5f, 2.5f, 15.6f, 2.5f, 13.2f)
                    cubicTo(2.5f, 11.1f, 4.0f, 9.4f, 6.1f, 9.1f)
                    cubicTo(6.8f, 6.1f, 9.4f, 4.2f, 12.4f, 4.2f)
                    cubicTo(15.8f, 4.2f, 18.6f, 6.6f, 19.0f, 9.8f)
                    cubicTo(20.6f, 10.3f, 21.6f, 11.7f, 21.6f, 13.4f)
                    cubicTo(21.6f, 15.6f, 19.9f, 17.5f, 17.4f, 17.5f)
                }
                else -> Unit
            }
        }
    }
    Canvas(Modifier.size(size)) {
        val c = Offset(12f, 12f)
        scale(this.size.minDimension / 24f, pivot = Offset.Zero) {
            fun line(a: Float, b: Float, x: Float, y: Float) {
                drawLine(color, Offset(a, b), Offset(x, y), stroke.width, StrokeCap.Round)
            }
            when (symbol) {
                Symbol.Play -> {
                    drawCircle(color, 9.3f, c, style = stroke)
                    drawPath(shape, color, style = Stroke(1.4f, join = StrokeJoin.Round))
                }
                Symbol.Scan -> {
                    repeat(4) { rotate(90f * it, c) { drawPath(shape, color, style = stroke) } }
                    line(4f, 12f, 20f, 12f)
                }
                Symbol.Snow -> repeat(6) { rotate(60f * it, c) { drawPath(shape, color, style = stroke) } }
                Symbol.Blossom -> {
                    repeat(5) { rotate(72f * it, c) { drawPath(shape, color, style = stroke) } }
                    drawCircle(color, 1.6f, c)
                }
                Symbol.Sun -> {
                    drawCircle(color, 4.4f, c, style = stroke)
                    repeat(8) { rotate(45f * it, c) { line(12f, 2.2f, 12f, 4.8f) } }
                }
                Symbol.Leaf -> {
                    drawPath(shape, color, style = stroke)
                    line(5f, 19f, 15.5f, 8.5f)
                }
                Symbol.Card -> {
                    drawRoundRect(color, Offset(6.5f, 3f), Size(11f, 18f), CornerRadius(2.7f), style = stroke)
                    line(2.4f, 7f, 2.4f, 17f)
                    line(21.6f, 7f, 21.6f, 17f)
                }
                Symbol.Grid -> repeat(4) {
                    val corner = Offset(2.7f + it % 2 * 11f, 2.7f + it / 2 * 11f)
                    drawRoundRect(color, corner, Size(7.6f, 7.6f), CornerRadius(1.9f), style = stroke)
                }
                Symbol.Bell -> drawPath(shape, color, style = stroke)
                Symbol.Scope -> {
                    drawCircle(color, 8.15f, c, style = stroke)
                    drawCircle(color, 2.1f, c)
                    repeat(4) { rotate(90f * it, c) { line(12f, 1.7f, 12f, 6.3f) } }
                }
                Symbol.Signal -> {
                    drawCircle(color, 1.7f, Offset(12f, 19f))
                    repeat(3) {
                        val r = 5.1f + 4.5f * it
                        drawArc(color, -132f, 84f, false, Offset(12f - r, 19f - r), Size(2 * r, 2 * r), style = stroke)
                    }
                }
                Symbol.CloudUpdate -> {
                    drawPath(shape, color, style = stroke)
                    line(12f, 11.5f, 12f, 19.8f)
                    line(9.2f, 17.2f, 12f, 20.0f)
                    line(14.8f, 17.2f, 12f, 20.0f)
                }
            }
        }
    }
}

private fun formatAgo(timestampMs: Long): String {
    if (timestampMs <= 0L) return "暂无记录"
    val diffSec = ((System.currentTimeMillis() - timestampMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60 -> "刚刚"
        diffSec < 3600 -> "${diffSec / 60} 分钟前"
        diffSec < 86400 -> "${diffSec / 3600} 小时前"
        else -> "${diffSec / 86400} 天前"
    }
}

private fun zoneGlowColor(zone: RadarZone, palette: GlassPalette) = when (zone) {
    RadarZone.FAR -> palette.accent
    RadarZone.MEDIUM -> palette.positive
    RadarZone.NEAR -> palette.warning
    RadarZone.IMMEDIATE -> palette.danger
}
