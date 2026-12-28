package com.huangtag.app.ui

import android.net.Uri
import android.widget.VideoView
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import com.huangtag.app.update.GuideVideoState
import com.huangtag.app.update.UpdateManifest
import kotlinx.coroutines.delay
import java.io.File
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
    get() = statusBanner?.takeIf { it.isNotBlank() }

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
    updateDialogVisible: Boolean,
    inlineUpdateHint: String?,
    guideVideoState: GuideVideoState,
    currentVersionName: String,
    onSelectSeasonPreference: (SeasonPreference) -> Unit,
    onToggleEffects: (Boolean) -> Unit,
    onManualCheckUpdate: () -> Unit,
    onSaveManifestUrlAndCheck: (String) -> Unit,
    onDownloadCloudUpdate: (UpdateManifest) -> Unit,
    onInstallCloudUpdate: (String) -> Unit,
    onDismissUpdateDialog: () -> Unit,
    onPrepareGuideVideo: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onToggleScan: () -> Unit,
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
    firmwareUrl: String,
    onCheckFirmware: (String) -> Unit,
    onConfirmFirmware: () -> Unit,
    onPickOtaFirmware: () -> Unit,
    onDismissOta: () -> Unit,
) {
    var showDevicesSheet by rememberSaveable { mutableStateOf(false) }
    var showSeasonSheet by rememberSaveable { mutableStateOf(false) }
    var showVideoGuide by rememberSaveable { mutableStateOf(false) }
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
                        onToggleAutoRadar = onToggleAutoRadar,
                        onSendBuzzerMode = onSendBuzzerMode,
                        onFrequencyChange = onFrequencyChange,
                        onRefreshTelemetry = onRefreshTelemetry,
                        firmwareUrl = firmwareUrl,
                        onCheckFirmware = onCheckFirmware,
                        onConfirmFirmware = onConfirmFirmware,
                        onPickOtaFirmware = onPickOtaFirmware,
                        onDismissOta = onDismissOta,
                    )
                } else {
                    CosmicGlassHomeScreen(
                        art = seasonalArt,
                        season = season,
                        state = state,
                        effectsEnabled = effectsEnabled,
                        devicesSheetVisible = showDevicesSheet,
                        pagerState = pagerState,
                        currentVersionName = currentVersionName,
                        updateState = updateState,
                        inlineUpdateHint = inlineUpdateHint,
                        onOpenVideoGuide = {
                            showVideoGuide = true
                            onPrepareGuideVideo(false)
                        },
                        onOpenSeasonSheet = { showSeasonSheet = true },
                        onManualCheckUpdate = onManualCheckUpdate,
                        onOpenDevicesSheet = { showDevicesSheet = true },
                        onDismissDevicesSheet = { showDevicesSheet = false },
                        onRequestPermissions = onRequestPermissions,
                        onEnableBluetooth = onEnableBluetooth,
                        onToggleScan = onToggleScan,
                        onOpenTag = onOpenTag,
                        onSaveTagMeta = onSaveTagMeta,
                        onRemoveSavedTag = onRemoveSavedTag,
                    )
                }

                if (showSeasonSheet) {
                    GlassSeasonDialog(
                        activeSeason = season,
                        seasonPreference = seasonPreference,
                        effectsEnabled = effectsEnabled,
                        manifestUrl = manifestUrl,
                        currentVersionName = currentVersionName,
                        onSelectSeason = onSelectSeasonPreference,
                        onToggleEffects = onToggleEffects,
                        onSaveManifestUrlAndCheck = { url ->
                            showSeasonSheet = false
                            onSaveManifestUrlAndCheck(url)
                        },
                        onDismiss = { showSeasonSheet = false },
                    )
                }

                // 严格遵循：只有检测到新版本（或下载/安装阶段）才弹出更新卡片，无更新绝不弹窗
                // Never interrupt an in-progress tag flash with the app updater.
                if (updateDialogVisible && state.otaState !is OtaState.InProgress) {
                    GlassAppUpdateDialog(
                        updateState = updateState,
                        currentVersionName = currentVersionName,
                        onDownloadCloudUpdate = onDownloadCloudUpdate,
                        onInstallCloudUpdate = onInstallCloudUpdate,
                        onRetryCheck = onManualCheckUpdate,
                        onDismiss = onDismissUpdateDialog,
                    )
                }

                // 点击右上角 ▶ 播放图标或「使用说明视频」打开内置带配音的产品教学视频播放器
                if (showVideoGuide) {
                    GlassVideoGuideDialog(
                        videoState = guideVideoState,
                        onRetry = { onPrepareGuideVideo(true) },
                        onDismiss = { showVideoGuide = false },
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
    devicesSheetVisible: Boolean,
    pagerState: PagerState,
    currentVersionName: String,
    updateState: AppUpdateState,
    inlineUpdateHint: String?,
    onOpenVideoGuide: () -> Unit,
    onOpenSeasonSheet: () -> Unit,
    onManualCheckUpdate: () -> Unit,
    onOpenDevicesSheet: () -> Unit,
    onDismissDevicesSheet: () -> Unit,
    onRequestPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onToggleScan: () -> Unit,
    onOpenTag: (String, Boolean) -> Unit,
    onSaveTagMeta: (String, String, TagCategory) -> Unit,
    onRemoveSavedTag: (String) -> Unit,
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
            scanning = state.isScanning,
            ambient = effectsEnabled,
            devicesOpen = devicesSheetVisible,
            deviceCount = state.tags.size,
            scanLabel = scanLabel,
            updateState = updateState,
            currentVersionName = currentVersionName,
            onPlayGuide = onOpenVideoGuide,
            onScan = scanAction,
            onOpenSeason = onOpenSeasonSheet,
            onManualCheckUpdate = onManualCheckUpdate,
            onOpenDevices = onOpenDevicesSheet,
        )
    }
    val bannerMessage = inlineUpdateHint?.takeIf { it.isNotBlank() } ?: state.notice
    val needsAccess = !state.hasBlePermissions || !state.isBluetoothEnabled
    val tags = state.tags

    HomeStage(art, season, effectsEnabled, header, empty = tags.isEmpty()) { hardware, compact ->
        if (tags.isEmpty()) {
            EmptyHero(
                state = state,
                hardware = hardware,
                scanLabel = scanLabel,
                needsAccess = needsAccess,
                onScan = scanAction,
                bannerMessage = bannerMessage,
                compact = compact,
            )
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
                if (needsAccess) AccessButton(scanLabel, scanAction)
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
                bannerMessage?.let { StatusBannerChip(it) }
            }
        }
    }

    if (devicesSheetVisible) {
        GlassDevicesBottomSheet(
            tags = tags,
            isScanning = state.isScanning,
            scanLabel = scanLabel,
            onToggleScan = scanAction,
            onOpenTag = { addr, autoRing ->
                onDismissDevicesSheet()
                onOpenTag(addr, autoRing)
            },
            onRenameTag = { tag -> editingTag = tag },
            onDismiss = onDismissDevicesSheet,
        )
    }

    editingTag?.let { tag ->
        GlassEditTagDialog(
            initialName = tag.customName.orEmpty(),
            initialCategory = tag.category,
            onDismiss = { editingTag = null },
            onConfirm = { name, category ->
                onSaveTagMeta(tag.address, name, category)
                editingTag = null
            },
            onRemove = if (tag.isSaved) {
                {
                    onRemoveSavedTag(tag.address)
                    editingTag = null
                }
            } else null,
        )
    }
}

@Composable
private fun HomeStage(
    art: ImageBitmap,
    season: AppSeason,
    ambient: Boolean,
    header: @Composable () -> Unit,
    empty: Boolean = false,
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
                    verticalArrangement = if (empty) Arrangement.Top else Arrangement.SpaceBetween,
                ) {
                    Box(Modifier.fillMaxWidth().heightIn(min = stage * HeroClearance)) { header() }
                    if (empty) {
                        Box(
                            Modifier.fillMaxWidth().heightIn(min = (stage * (1f - HeroClearance) - 24.dp).coerceAtLeast(220.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            content(hardware, false)
                        }
                    } else {
                        content(hardware, false)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeader(
    season: AppSeason,
    scanning: Boolean,
    ambient: Boolean,
    devicesOpen: Boolean,
    deviceCount: Int,
    scanLabel: String,
    updateState: AppUpdateState,
    currentVersionName: String,
    onPlayGuide: () -> Unit,
    onScan: () -> Unit,
    onOpenSeason: () -> Unit,
    onManualCheckUpdate: () -> Unit,
    onOpenDevices: () -> Unit,
) {
    val p = LocalGlassPalette.current
    val hasNewUpdate = updateState is AppUpdateState.Available || updateState is AppUpdateState.ReadyToInstall
    val checkingUpdate = updateState is AppUpdateState.Checking || updateState is AppUpdateState.Downloading
    val updateLabel = when {
        hasNewUpdate -> "发现新版本，点击更新"
        checkingUpdate -> "正在检查更新"
        else -> "检查更新（当前 v${currentVersionName.substringBefore('-')}）"
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 8.dp)) {
        val compact = maxWidth < 360.dp
        val keyWidth = when {
            maxWidth < 300.dp -> 35.dp
            compact -> 38.dp
            else -> 41.dp
        }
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
                    // 右上角极简 5 键：视频说明 · 雷达扫描 | 四季背景 · 检查更新 · 已连接设备抽屉
                    ToolKey(Symbol.Play, "播放使用说明视频", false, keyWidth, onPlayGuide)
                    ToolKey(Symbol.Scan, scanLabel, scanning, keyWidth, onScan)
                    Box(Modifier.size(1.dp, 15.dp).background(p.divider))
                    ToolKey(season.symbol(), "切换季节背景（${season.badge}）", ambient, keyWidth, onOpenSeason)
                    ToolKey(Symbol.CloudUpdate, updateLabel, hasNewUpdate || checkingUpdate, keyWidth, onManualCheckUpdate)
                    ToolKey(
                        symbol = Symbol.Grid,
                        label = if (deviceCount > 0) "查看已连接的 $deviceCount 台设备" else "查看设备列表",
                        active = devicesOpen,
                        width = keyWidth,
                        badgeCount = deviceCount,
                        onClick = onOpenDevices,
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolKey(
    symbol: Symbol,
    label: String,
    active: Boolean,
    width: Dp,
    onClick: () -> Unit,
    badgeCount: Int = 0,
) {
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
            active && symbol == Symbol.CloudUpdate -> p.positive
            active && (symbol == Symbol.Blossom || symbol == Symbol.Sun || symbol == Symbol.Leaf) -> p.accent
            active -> p.inkStrong
            else -> p.subtext
        }
        LineIcon(
            symbol = symbol,
            size = if (view) 17.dp else 20.dp,
            color = iconTint,
            animate = active && symbol == Symbol.Scan,
        )
        if (badgeCount > 0) {
            val badgeBg = if (p.isLight) p.accent else p.positive
            val badgeInk = if (p.isLight) Color.White else Color(0xFF071A12)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 5.dp, end = 2.dp)
                    .size(width = if (badgeCount >= 10) 18.dp else 15.dp, height = 15.dp)
                    .background(badgeBg, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (badgeCount > 99) "99" else badgeCount.toString(),
                    color = badgeInk,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 10.sp,
                )
            }
        }
        if (active && !view) {
            val dot = if (symbol == Symbol.Scan || symbol == Symbol.CloudUpdate) p.positive else p.accent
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
                    tag.pendingHardwareSync -> "${tag.category.label}  ·  待同步写入硬件  ·  约 ${metersText(tag.estimatedMeters)} m"
                    tag.hardwareSynced && !tag.customName.isNullOrBlank() -> "${tag.category.label}  ·  硬件已同步  ·  约 ${metersText(tag.estimatedMeters)} m"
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
    animateIcon: Boolean = false,
) {
    val p = LocalGlassPalette.current
    LiquidGlassButton(
        onClick, modifier.heightIn(min = 50.dp), enabled, tint,
        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 11.dp),
    ) {
        LineIcon(symbol, size = 19.dp, color = p.inkStrong, animate = animateIcon)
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
private fun EmptyHero(
    state: TagUiState,
    hardware: Dp,
    scanLabel: String,
    needsAccess: Boolean,
    onScan: () -> Unit,
    bannerMessage: String?,
    compact: Boolean,
) {
    val p = LocalGlassPalette.current
    val shape = RoundedCornerShape(if (compact) 26.dp else 34.dp)
    val status: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LineIcon(Symbol.Scan, 17.dp, color = if (state.isScanning) p.positive else p.ink, animate = state.isScanning)
            Spacer(Modifier.width(6.dp))
            Text(
                if (state.isScanning) "正在扫描附近设备" else "暂未连接设备",
                color = p.ink,
                fontSize = 13.sp,
            )
        }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = if (compact) 6.dp else 18.dp),
    ) {
        LiquidGlassSurface(
            Modifier
                .width(if (compact) 252.dp else hardware + 65.dp)
                .glassPress(onScan, shape = shape),
            shape = shape,
            style = GlassStyle.FrostedHero,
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
                    Spacer(Modifier.height(4.dp))
                    status()
                }
            }
        }
        if (needsAccess) {
            Box(Modifier.widthIn(max = 260.dp)) {
                AccessButton(scanLabel, onScan)
            }
        }
        bannerMessage?.let {
            Box(Modifier.widthIn(max = 360.dp)) {
                StatusBannerChip(it)
            }
        }
    }
}

/**
 * 点击右上角 ⊞ 图标从底部平滑上拉的液态玻璃「设备管理」面板：
 * - 显示当前在线与已保存的设备数量；
 * - 支持直接点击每台设备的「重命名」，自由标注放置位置/用途（如客厅钥匙、通勤背包、卧室遥控器）；
 * - 支持在抽屉内一键发起雷达扫描、快捷响铃或进入设备详情页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GlassDevicesBottomSheet(
    tags: List<DiscoveredTag>,
    isScanning: Boolean,
    scanLabel: String,
    onToggleScan: () -> Unit,
    onOpenTag: (String, Boolean) -> Unit,
    onRenameTag: (DiscoveredTag) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalGlassPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val onlineCount = tags.count { it.isOnline }
    val sheetShape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        scrimColor = Color.Black.copy(alpha = if (p.isLight) 0.28f else 0.52f),
        dragHandle = null,
    ) {
        LiquidGlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.dialogBacking, sheetShape),
            shape = sheetShape,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 顶部居中拖拽手柄条
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(width = 40.dp, height = 4.5.dp)
                        .background(p.muted.copy(alpha = 0.5f), CircleShape),
                )

                // 标题与设备数量汇总 + 快捷扫描按钮
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "我的设备（${tags.size}）",
                            color = p.inkStrong,
                            fontSize = 18.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = when {
                                tags.isEmpty() -> "当前暂无已连接设备 · 点击扫描添加"
                                onlineCount > 0 -> "当前在线 $onlineCount 台 · 共管理 ${tags.size} 台设备"
                                else -> "已保存 ${tags.size} 台设备 · 当前均离线"
                            },
                            color = p.subtext,
                            fontSize = 12.5.sp,
                        )
                    }
                    LiquidGlassButton(
                        onClick = onToggleScan,
                        tint = if (isScanning) p.positive else p.accent,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 38.dp),
                    ) {
                        LineIcon(Symbol.Scan, size = 16.dp, color = p.inkStrong, animate = isScanning)
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (isScanning) "停止" else "扫描",
                            color = p.inkStrong,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                HorizontalDivider(color = p.divider)

                if (tags.isEmpty()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        HuangTagHardwareRender(TagCategory.KEYS, false, false, Modifier.size(72.dp))
                        Text("暂未发现 Huang-Tag 设备", color = p.inkStrong, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "点击上方或下方雷达按钮即可扫描附近设备，发现后可随时重命名备注使用位置。",
                            color = p.subtext,
                            fontSize = 12.5.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                        LiquidGlassButton(
                            onClick = onToggleScan,
                            tint = p.accent,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            LineIcon(Symbol.Scan, size = 18.dp, color = p.inkStrong, animate = isScanning)
                            Spacer(Modifier.width(7.dp))
                            Text(scanLabel, color = p.inkStrong, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        tags.forEach { tag ->
                            val rowShape = RoundedCornerShape(22.dp)
                            LiquidGlassSurface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .glassPress({ onOpenTag(tag.address, false) }, shape = rowShape),
                                shape = rowShape,
                                style = GlassStyle.FrostedHero,
                                accentGlow = if (tag.isRinging) p.warning else null,
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    HuangTagHardwareRender(
                                        category = tag.category,
                                        isRinging = tag.isRinging,
                                        isOnline = tag.isOnline,
                                        modifier = Modifier.size(48.dp),
                                    )
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Box(
                                                Modifier
                                                    .size(7.dp)
                                                    .background(if (tag.isOnline) p.positive else p.muted.copy(alpha = 0.55f), CircleShape),
                                            )
                                            Text(
                                                text = tag.title,
                                                color = p.inkStrong,
                                                fontSize = 15.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text(
                                            text = if (tag.isOnline) {
                                                val syncTag = when {
                                                    tag.pendingHardwareSync -> " · 待同步"
                                                    tag.hardwareSynced && !tag.customName.isNullOrBlank() -> " · 硬件同步"
                                                    else -> ""
                                                }
                                                "${tag.category.label}$syncTag · ${tag.batteryPercent}% · 约 ${metersText(tag.estimatedMeters)} m"
                                            } else {
                                                "${tag.category.label} · 离线 · ${formatAgo(tag.lastSeenMs)}"
                                            },
                                            color = if (tag.isLowBattery && tag.isOnline) p.danger else p.subtext,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    // 直接重命名按钮：方便随时修改设备名称与放置位置
                                    LiquidGlassButton(
                                        onClick = { onRenameTag(tag) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                                        modifier = Modifier.heightIn(min = 36.dp),
                                    ) {
                                        Icon(Icons.Default.Edit, "重命名设备", tint = p.ink, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("重命名", color = p.inkStrong, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    }
                                    if (tag.isOnline) {
                                        LiquidGlassIconButton(
                                            onClick = { onOpenTag(tag.address, true) },
                                            size = 36.dp,
                                        ) {
                                            LineIcon(Symbol.Bell, size = 16.dp, color = p.accent)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
            }
        }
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
    onToggleAutoRadar: () -> Unit,
    onSendBuzzerMode: (BuzzerMode) -> Unit,
    onFrequencyChange: (Int, Boolean) -> Unit,
    onRefreshTelemetry: () -> Unit,
    firmwareUrl: String,
    onCheckFirmware: (String) -> Unit,
    onConfirmFirmware: () -> Unit,
    onPickOtaFirmware: () -> Unit,
    onDismissOta: () -> Unit,
) {
    val p = LocalGlassPalette.current
    var showEdit by rememberSaveable(tag.address) { mutableStateOf(false) }
    var showAdvanced by rememberSaveable(tag.address) { mutableStateOf(false) }
    val updating = state.otaState is OtaState.InProgress
    val connected = state.connectionState == ConnectionState.CONNECTED && !updating
    val zoneColor = if (tag.isOnline) zoneGlowColor(tag.radarZone, p) else p.muted
    val ringing = state.autoRadarRinging || state.activeBuzzerMode != BuzzerMode.OFF

    if (updating) {
        FirmwareProgress(tag.title, state.otaState as OtaState.InProgress)
        return
    }
    if (state.otaState is OtaState.Success) {
        Dialog(onDismissRequest = onDismissOta) {
            LiquidGlassSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("标签已升级", color = p.positive, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Text(state.otaState.message, color = p.inkStrong, fontSize = 15.sp)
                    LiquidGlassButton(
                        onClick = { onDismissOta(); onReconnect() }, tint = p.accent,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("重新连接标签", color = p.inkStrong) }
                    LiquidGlassButton(onClick = onDismissOta, modifier = Modifier.fillMaxWidth()) {
                        Text("完成", color = p.inkStrong)
                    }
                }
            }
        }
    }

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
                        ToolKey(season.symbol(), "切换季节背景", effectsEnabled, 41.dp, onOpenSeasonSheet)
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

            LiquidGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp)) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassAction(
                        text = when {
                            state.connectionState == ConnectionState.CONNECTING -> "连接标签中…"
                            !connected -> "重新连接"
                            ringing -> "停止响铃"
                            else -> "让标签响铃"
                        },
                        symbol = if (connected) Symbol.Bell else Symbol.Scan,
                        onClick = {
                            if (!connected) onReconnect()
                            else onSendBuzzerMode(if (ringing) BuzzerMode.OFF else BuzzerMode.ALERT_TRIPLE)
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                        enabled = state.connectionState != ConnectionState.CONNECTING &&
                            state.connectionState != ConnectionState.DISCONNECTING,
                        tint = if (ringing) p.danger else p.accent,
                    )
                    if (connected) {
                        Text(
                            if (state.autoRadarRinging) "标签会随距离变化响铃，点上方按钮可停止。"
                            else "每次响三组短音，约 3 秒后自动停止。",
                            color = p.subtext, fontSize = 13.sp,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LiquidGlassButton(
                                onClick = { onSendBuzzerMode(BuzzerMode.SINGLE_CHIRP) },
                                modifier = Modifier.weight(1f), contentPadding = PaddingValues(8.dp),
                            ) { Text("滴一声", color = p.inkStrong, fontSize = 14.sp) }
                            LiquidGlassButton(
                                onClick = onToggleAutoRadar,
                                modifier = Modifier.weight(1f), contentPadding = PaddingValues(8.dp),
                                tint = if (state.autoRadarRinging) p.danger else null,
                            ) {
                                Text(if (state.autoRadarRinging) "关掉雷达" else "随距离加速",
                                    color = p.inkStrong, fontSize = 14.sp)
                            }
                        }
                    }
                    HorizontalDivider(color = p.divider)
                    GlassToggleSwitch(
                        label = "雷达触觉反馈", description = "开启随距离加速时，手机也会振动",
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
                        Text("调节蜂鸣频率", Modifier.weight(1f), color = p.inkStrong,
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
                            Text("松手后短响一声，手机会记住这枚标签的频率。", color = p.subtext, fontSize = 12.sp)
                        }
                    }
                }
            }

            LiquidGlassSurface(Modifier.fillMaxWidth()) {
                FirmwarePanel(
                    connected = connected, ringing = ringing, tag = tag,
                    currentVersion = state.telemetry?.firmwareVersion ?: tag.firmwareVersion,
                    state = state.otaState, initialUrl = firmwareUrl,
                    onCheck = onCheckFirmware, onConfirm = onConfirmFirmware,
                    onPick = onPickOtaFirmware, onDismiss = onDismissOta,
                )
            }
        },
    )

    if (showEdit) {
        GlassEditTagDialog(
            initialName = tag.customName.orEmpty(), initialCategory = tag.category, onDismiss = { showEdit = false },
            onConfirm = { name, cat ->
                onSaveMeta(name, cat)
                showEdit = false
            },
            onRemove = if (tag.isSaved) onRemoveSaved else null,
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
internal fun GlassMeter(progress: Float, tint: Color) {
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
 * 内置 Apple Liquid Glass 使用说明视频播放器（点击右上角 ▶ 打开）：
 * 首次从国内免代理高速节点缓存视频到本地，后续随时离线秒播；支持播放/暂停、重播与进度条拖动。
 */
@Composable
private fun GlassVideoGuideDialog(
    videoState: GuideVideoState,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalGlassPalette.current
    var isPlaying by remember { mutableStateOf(true) }
    var currentPosMs by remember { mutableIntStateOf(0) }
    var durationMs by remember { mutableIntStateOf(0) }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }

    LaunchedEffect(videoState, isPlaying, videoViewRef) {
        while (videoState is GuideVideoState.Ready && videoViewRef != null) {
            val vv = videoViewRef
            if (vv != null && vv.duration > 0) {
                durationMs = vv.duration
                currentPosMs = vv.currentPosition.coerceIn(0, vv.duration)
                isPlaying = vv.isPlaying
            }
            delay(250L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                videoViewRef?.stopPlayback()
            } catch (_: Exception) {
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        LiquidGlassSurface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 460.dp)
                .background(p.dialogBacking, RoundedCornerShape(30.dp)),
            shape = RoundedCornerShape(30.dp),
        ) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("黄Tag · 使用说明视频", color = p.inkStrong, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                        Text("卡通火柴人趣味宣传片 · 装电池、蓝牙适配与响铃寻物", color = p.subtext, fontSize = 11.5.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        LiquidGlassIconButton(onClick = onRetry, size = 38.dp) {
                            Icon(Icons.Default.Refresh, "重新拉取最新视频", tint = p.ink, modifier = Modifier.size(18.dp))
                        }
                        LiquidGlassIconButton(onClick = onDismiss, size = 38.dp) {
                            Icon(Icons.Default.Close, "关闭视频", tint = p.inkStrong, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                when (videoState) {
                    is GuideVideoState.Idle, is GuideVideoState.Downloading -> {
                        val prog = (videoState as? GuideVideoState.Downloading)?.progress ?: 0.15f
                        val dlText = if (videoState is GuideVideoState.Downloading && videoState.totalKb > 0) {
                            "正在从国内加速节点加载视频 (${videoState.downloadedKb} / ${videoState.totalKb} KB)..."
                        } else {
                            "正在加载使用说明视频（首次加载后本地自动缓存）..."
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(9f / 14f)
                                .clip(RoundedCornerShape(22.dp))
                                .background(if (p.isLight) Color(0x16000000) else Color(0xFF0A0C12)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                LineIcon(Symbol.Play, size = 42.dp, color = p.accent)
                                Text(dlText, color = p.ink, fontSize = 13.sp, textAlign = TextAlign.Center)
                                GlassMeter(prog, p.accent)
                            }
                        }
                    }

                    is GuideVideoState.Error -> {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(9f / 12f)
                                .clip(RoundedCornerShape(22.dp))
                                .background(if (p.isLight) Color(0x14000000) else Color(0xFF0A0C12)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                Modifier.padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(videoState.message, color = p.danger, fontSize = 13.sp, textAlign = TextAlign.Center)
                                LiquidGlassButton(onClick = onRetry, tint = p.accent) {
                                    Text("重新加载视频", color = p.inkStrong, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }

                    is GuideVideoState.Ready -> {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 520.dp)
                                .aspectRatio(9f / 16f, matchHeightConstraintsFirst = true)
                                .clip(RoundedCornerShape(22.dp))
                                .background(Color.Black),
                            contentAlignment = Alignment.Center,
                        ) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        setVideoURI(Uri.fromFile(File(videoState.localPath)))
                                        setOnPreparedListener { mp ->
                                            mp.isLooping = false
                                            durationMs = mp.duration
                                            start()
                                            isPlaying = true
                                        }
                                        setOnCompletionListener {
                                            isPlaying = false
                                            currentPosMs = durationMs
                                        }
                                        videoViewRef = this
                                    }
                                },
                                update = { vv ->
                                    videoViewRef = vv
                                },
                            )
                        }

                        if (durationMs > 0) {
                            Column(Modifier.fillMaxWidth()) {
                                GlassSlider(
                                    label = "视频播放进度",
                                    value = currentPosMs.toFloat(),
                                    range = 0f..durationMs.toFloat().coerceAtLeast(1f),
                                    tint = p.accent,
                                    onChange = { pos ->
                                        currentPosMs = pos.roundToInt()
                                        videoViewRef?.seekTo(currentPosMs)
                                    },
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(formatDurationMs(currentPosMs), color = p.subtext, fontSize = 11.5.sp)
                                    Text(formatDurationMs(durationMs), color = p.subtext, fontSize = 11.5.sp)
                                }
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LiquidGlassButton(
                                onClick = {
                                    val vv = videoViewRef ?: return@LiquidGlassButton
                                    if (vv.isPlaying) {
                                        vv.pause()
                                        isPlaying = false
                                    } else {
                                        if (durationMs > 0 && currentPosMs >= durationMs - 300) {
                                            vv.seekTo(0)
                                        }
                                        vv.start()
                                        isPlaying = true
                                    }
                                },
                                tint = p.accent,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(if (isPlaying) "暂停播放" else "继续播放", color = p.inkStrong, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                            LiquidGlassButton(
                                onClick = {
                                    videoViewRef?.let { vv ->
                                        vv.seekTo(0)
                                        vv.start()
                                        isPlaying = true
                                    }
                                },
                                modifier = Modifier.weight(0.72f),
                            ) {
                                Text("重播", color = p.ink, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatDurationMs(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
}

/**
 * 季节主题切换弹层（自动 / 春夏秋冬 + 动态落花/飘雪开关 + 可选高级更新源配置）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlassSeasonDialog(
    activeSeason: AppSeason,
    seasonPreference: SeasonPreference,
    effectsEnabled: Boolean,
    manifestUrl: String,
    currentVersionName: String,
    onSelectSeason: (SeasonPreference) -> Unit,
    onToggleEffects: (Boolean) -> Unit,
    onSaveManifestUrlAndCheck: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalGlassPalette.current
    val autoDetected = remember { AppSeason.currentCalendarSeason() }
    var showSourceUrl by rememberSaveable { mutableStateOf(false) }
    var urlText by rememberSaveable(manifestUrl) { mutableStateOf(manifestUrl) }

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

                Row(
                    Modifier.fillMaxWidth().clickable { showSourceUrl = !showSourceUrl }.padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("更新源地址（当前 v${currentVersionName.substringBefore('-')}）", color = p.subtext, fontSize = 12.sp)
                    Text(if (showSourceUrl) "收起" else "自定义", color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }

                AnimatedVisibility(visible = showSourceUrl) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = urlText,
                            onValueChange = { urlText = it },
                            singleLine = true,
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
                        LiquidGlassButton(
                            onClick = { onSaveManifestUrlAndCheck(urlText) },
                            tint = p.accent,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("保存地址并检查更新", color = p.inkStrong, fontSize = 13.sp)
                        }
                    }
                }

                LiquidGlassButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("完成", color = p.inkStrong, fontSize = 14.sp)
                }
            }
        }
    }
}

/**
 * 新版本更新弹窗（严格遵循：仅在发现新版本、下载中或待安装时才弹出；无更新时绝不打扰用户）。
 */
@Composable
private fun GlassAppUpdateDialog(
    updateState: AppUpdateState,
    currentVersionName: String,
    onDownloadCloudUpdate: (UpdateManifest) -> Unit,
    onInstallCloudUpdate: (String) -> Unit,
    onRetryCheck: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalGlassPalette.current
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
                        Text("发现新版本", color = p.inkStrong, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                        Text("当前版本：v$currentVersionName", color = p.subtext, fontSize = 12.sp)
                    }
                    LineIcon(Symbol.CloudUpdate, size = 23.dp, color = p.positive)
                }

                when (updateState) {
                    is AppUpdateState.Available -> {
                        Text("最新版本：v${updateState.manifest.versionName}", color = p.positive, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(updateState.manifest.changelog, color = p.ink, fontSize = 12.5.sp, lineHeight = 18.sp)
                        LiquidGlassButton(
                            onClick = { onDownloadCloudUpdate(updateState.manifest) },
                            tint = p.positive,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        ) {
                            LineIcon(Symbol.CloudUpdate, size = 18.dp, color = p.inkStrong)
                            Spacer(Modifier.width(7.dp))
                            Text("立即下载最新软件", color = p.inkStrong, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    is AppUpdateState.Downloading -> {
                        val sizeText = if (updateState.totalKb > 0) "${updateState.downloadedKb} / ${updateState.totalKb} KB" else "${updateState.downloadedKb} KB"
                        Text("正在从国内加速节点下载（$sizeText）...", color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        GlassMeter(updateState.progress, p.accent)
                    }
                    is AppUpdateState.ReadyToInstall -> {
                        Text("v${updateState.manifest.versionName} 下载并校验完成！", color = p.positive, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        LiquidGlassButton(
                            onClick = { onInstallCloudUpdate(updateState.apkPath) },
                            tint = p.positive,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        ) {
                            Text("立即安装新版 Huang-Tag", color = p.inkStrong, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    is AppUpdateState.Error -> {
                        Text(updateState.message, color = p.danger, fontSize = 12.5.sp, lineHeight = 18.sp)
                        LiquidGlassButton(onClick = onRetryCheck, tint = p.accent, modifier = Modifier.fillMaxWidth()) {
                            Text("重试", color = p.inkStrong, fontSize = 13.5.sp)
                        }
                    }
                    else -> Unit
                }

                LiquidGlassButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("稍后再说", color = p.subtext, fontSize = 14.sp)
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
                verticalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                Text("重命名与位置备注", color = p.inkStrong, fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                OutlinedTextField(
                    value = text,
                    onValueChange = { next ->
                        text = if (next.toByteArray(Charsets.UTF_8).size <= TagProtocol.ALIAS_MAX_UTF8_BYTES) {
                            next
                        } else {
                            TagProtocol.trimToMaxUtf8Bytes(next)
                        }
                    },
                    singleLine = true,
                    placeholder = { Text("例如：客厅钥匙、通勤背包、卧室遥控器", color = p.muted) },
                    supportingText = {
                        val usedBytes = TagProtocol.trimToMaxUtf8Bytes(text).toByteArray(Charsets.UTF_8).size
                        Text(
                            "写入标签硬件记忆，换一台手机靠近也能自动识别（$usedBytes/${TagProtocol.ALIAS_MAX_UTF8_BYTES} 字节，最多 6 个汉字）",
                            color = p.subtext,
                            fontSize = 11.5.sp,
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = p.inkStrong, unfocusedTextColor = p.ink,
                        focusedBorderColor = p.accent, unfocusedBorderColor = p.divider, cursorColor = p.accent,
                    ),
                    shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth(),
                )
                Text("常用位置快捷填入", color = p.subtext, fontSize = 12.5.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    listOf(
                        "客厅钥匙" to TagCategory.KEYS,
                        "家门钥匙" to TagCategory.KEYS,
                        "车钥匙" to TagCategory.KEYS,
                        "通勤背包" to TagCategory.BAG,
                        "卧室遥控器" to TagCategory.REMOTE,
                        "钱包卡包" to TagCategory.WALLET,
                    ).forEach { (preset, cat) ->
                        val active = text == preset
                        LiquidGlassButton(
                            onClick = {
                                text = preset
                                selectedCat = cat
                            },
                            tint = if (active) p.accent else null,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                preset,
                                color = if (active) p.inkStrong else p.subtext,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
                Text("分类与机身配色", color = p.subtext, fontSize = 12.5.sp)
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
private fun LineIcon(
    symbol: Symbol,
    size: Dp,
    color: Color = LocalGlassPalette.current.ink,
    animate: Boolean = false,
) {
    val stroke = remember { Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val sweepAngle = if (symbol == Symbol.Scan && animate) {
        val transition = rememberInfiniteTransition(label = "radarScanIcon")
        val deg by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 1750, easing = LinearEasing)),
            label = "radarSweepDeg",
        )
        deg
    } else {
        -42f
    }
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
                Symbol.Snow -> {
                    moveTo(12f, 12f)
                    lineTo(12f, 1.5f)
                    moveTo(9.2f, 4f)
                    lineTo(12f, 6.5f)
                    lineTo(14.8f, 4f)
                }
                Symbol.Blossom -> {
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
                    // 雷达转圈扫描图标：双层同心雷达环 + 扇形扫描波 + 旋转扫描指针 + 信号圆点
                    drawCircle(color, 9.2f, c, style = stroke)
                    drawCircle(color.copy(alpha = 0.42f), 5.0f, c, style = Stroke(1.35f, cap = StrokeCap.Round))
                    rotate(sweepAngle, c) {
                        drawArc(
                            color = color.copy(alpha = 0.24f),
                            startAngle = -68f,
                            sweepAngle = 68f,
                            useCenter = true,
                            topLeft = Offset(3.1f, 3.1f),
                            size = Size(17.8f, 17.8f),
                        )
                        line(12f, 12f, 20.6f, 12f)
                        drawCircle(color, 1.35f, Offset(17.2f, 8.2f))
                    }
                    drawCircle(color, 1.75f, c)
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
