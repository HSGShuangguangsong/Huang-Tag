package com.huangtag.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huangtag.app.data.DiscoveredTag
import com.huangtag.app.data.OtaState
import com.huangtag.app.update.TagFirmwareSource

@Composable
internal fun FirmwarePanel(
    connected: Boolean, ringing: Boolean, tag: DiscoveredTag, currentVersion: String?,
    state: OtaState, initialUrl: String, onCheck: (String) -> Unit, onConfirm: () -> Unit,
    onPick: () -> Unit, onDismiss: () -> Unit,
) {
    val p = LocalGlassPalette.current
    var url by rememberSaveable(tag.address) { mutableStateOf(initialUrl) }
    var editUrl by rememberSaveable(tag.address) { mutableStateOf(false) }
    val available = connected && !ringing && tag.batteryMv in 2800..3600
    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Text("标签固件升级", fontWeight = FontWeight.SemiBold, color = p.inkStrong, fontSize = 16.sp)
        Text("标签 " + tag.shortIdHex + "  ·  " + (currentVersion?.let { "固件 $it" } ?: "连接后读取版本"),
            color = p.subtext, fontSize = 13.sp)
        when (state) {
            OtaState.Idle -> {
                Text(when {
                    !connected -> "请先连接这枚标签。"
                    ringing -> "请先停止响铃。"
                    !available -> "标签电压过低或读数异常，请检查电池。"
                    else -> "手机联网下载，确认后通过蓝牙写入。请让手机靠近标签。"
                }, color = p.subtext, fontSize = 13.sp)
                LiquidGlassButton(
                    onClick = { onCheck(url.trim()) }, enabled = available && url.isNotBlank(),
                    tint = p.accent, modifier = Modifier.fillMaxWidth(),
                ) { Text("检查标签更新", color = p.inkStrong, fontSize = 15.sp) }
                LiquidGlassButton(onClick = onPick, enabled = available, modifier = Modifier.fillMaxWidth()) {
                    Text("选择本地 .bin 文件", color = p.inkStrong, fontSize = 14.sp)
                }
                TextButton(onClick = { editUrl = !editUrl }) {
                    Text(when {
                        editUrl -> "收起地址"
                        url == TagFirmwareSource.DEFAULT_URL -> "更改下载地址 · 默认云端"
                        else -> "更改下载地址 · 自定义"
                    }, color = p.accent)
                }
                if (editUrl) {
                    OutlinedTextField(
                        value = url, onValueChange = { url = it.take(2048) },
                        label = { Text("固件清单地址", color = p.subtext) },
                        placeholder = { Text("https://…/firmware.json", color = p.muted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = p.inkStrong, unfocusedTextColor = p.ink,
                            focusedBorderColor = p.accent, unfocusedBorderColor = p.divider,
                            cursorColor = p.accent,
                        ),
                        maxLines = 4, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                    )
                    Text("也可以填同一 Wi-Fi 下电脑提供的 firmware.json 地址。验证成功后会记住地址。",
                        color = p.subtext, fontSize = 12.sp)
                    TextButton(onClick = { url = TagFirmwareSource.DEFAULT_URL }) {
                        Text("恢复默认地址", color = p.accent)
                    }
                }
            }
            is OtaState.Current -> {
                Text(
                    if (state.installed == state.offered) "已经是此来源的最新版本 " + state.installed
                    else "此来源提供 " + state.offered + "，低于标签的 " + state.installed + "，已保留当前版本。",
                    color = p.positive, fontSize = 14.sp,
                )
                LiquidGlassButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("返回升级选项", color = p.inkStrong)
                }
            }
            is OtaState.Preparing -> {
                Text(state.stage, color = p.ink)
                LiquidGlassButton(onClick = onDismiss) { Text("取消", color = p.ink) }
            }
            is OtaState.Ready -> {
                Text("${state.current}  →  ${state.version}", color = p.inkStrong,
                    fontWeight = FontWeight.SemiBold, fontSize = 21.sp)
                Text("签名已验证  ·  ${state.bytes} 字节  ·  ${tag.batteryMv} mV",
                    fontSize = 13.sp, color = p.positive)
                Text(if (available) "升级期间请保持供电和蓝牙连接，留在本页。"
                    else "请先连接原标签、停止响铃并检查电量。", color = p.subtext, fontSize = 13.sp)
                LiquidGlassButton(onClick = onConfirm, enabled = available, modifier = Modifier.fillMaxWidth(), tint = p.accent) {
                    Text("确认升级这枚标签", color = p.inkStrong)
                }
                TextButton(onClick = onDismiss) { Text("暂不升级", color = p.subtext) }
            }
            is OtaState.Error, is OtaState.Success -> {
                val success = state is OtaState.Success
                val text = if (state is OtaState.Success) state.message else (state as OtaState.Error).message
                Text(text, color = if (success) p.positive else p.danger, fontSize = 14.sp)
                LiquidGlassButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(if (success) "完成" else "返回升级选项", color = p.inkStrong)
                }
            }
            is OtaState.InProgress -> Unit // Displayed in FirmwareProgress.
        }
    }
}

@Composable
internal fun FirmwareProgress(tagName: String, state: OtaState.InProgress) {
    val view = LocalView.current
    DisposableEffect(view) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
    val p = LocalGlassPalette.current
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), contentAlignment = Alignment.Center) {
        LiquidGlassSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(tagName, color = p.subtext, fontSize = 15.sp)
                Text("升级中  ${(state.progress * 100).toInt()}%", color = p.inkStrong,
                    fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                GlassMeter(state.progress, p.accent)
                Text(state.stage, color = p.inkStrong)
                Text("请留在本页，保持标签供电。重启时蓝牙会短暂断开，手机会自动核对新版本。",
                    color = p.subtext, fontSize = 13.sp)
            }
        }
    }
}
