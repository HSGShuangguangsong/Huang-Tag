# Huang-Tag Android 2.6-LiquidGlass-H

[安装 APK](../../Huang-Tag.apk) · [烧录和装配图](../../firmware/ch592f_tag/烧录接线与使用.html) · [CH592F 固件与协议](../../firmware/ch592f_tag/README.md)

手机通过蓝牙连接附近的 CH592F 标签。确定要找的那一枚，点 **一键响铃**，应用自动连接并发送短鸣指令。雷达和手机振动由用户单独开启。仅扫描或靠近不会触发发声。

## 使用

1. 安装 APK，打开蓝牙并授予权限。Android 8–11 需要定位权限和系统定位开关，Android 12 起使用附近设备权限。Android 13 起可以另行授权通知，拒绝通知仍能响铃和升级。
2. 在首页按标签编号选择设备。列表为空时点「开始扫描」。点击「一键响铃」即可听到三组短音。响铃中点「停止响铃」可提前结束。关闭详情页会断开 BLE，标签收到断连事件后静音。
3. 「滴一声」用于测试。「随距离加速」开启四档雷达，可配合手机振动。RSSI 经过 EMA 和 3 dB 滞回处理，显示的距离只用于判断趋势。
4. 调节蜂鸣频率时，松手会发短音。初始值 4000 Hz，每枚标签的设置分别保存在这台手机。列表只显示实际扫描到的设备。
5. 如果标签是空片，需先用 [USB 首烧 HEX](../../firmware/ch592f_tag/dist/HuangTag_R11_USB_1.2.hex) 写入程序。请先取出电池，切勿将 USB 5 V 直接接到板上。

## 两条更新通道

| 操作 | 清单 | 文件 | 结果 |
|---|---|---|---|
| 首页「检查更新」 | `update_manifest.json` | APK | 交给 Android 安装器，需相同应用签名 |
| 标签详情「标签固件升级」 | `firmware.json` | 已签名的 HTF1 BIN | 蓝牙写入目标标签，重启后核对版本 |

标签更新支持下列方式。

- **互联网**。连接实际标签，停止响铃，点「检查标签更新」。默认使用项目 [标签固件清单](https://raw.githubusercontent.com/HSGShuangguangsong/Huang-Tag/main/code/firmware/ch592f_tag/dist/ota/firmware.json)。应用会保留相同或更新的已装版本。若云端尚未发布本地的新版本，可以通过局域网或本地文件升级。
- **局域网**。同一个可信 Wi-Fi 下，在电脑双击 [一键开启 WiFi 更新服务](../一键开启WiFi更新服务.bat)，需要 Python 3。手机标签详情点「更改下载地址」，填工具显示的 `http://电脑IPv4:8080/firmware.json`。用于更新 APK 的地址以 `update_manifest.json` 结尾。不要把端口转发到公网。
- **离线**。将 [双槽签名固件](../../firmware/ch592f_tag/dist/ota/HuangTag_R11_1.2.bin) 传到手机，点「选择本地 .bin 文件」。下载或选文件只做准备和验证，点击「确认升级这枚标签」才会写入。

保持标签供电，电压范围 2800–3600 mV。手机需在蓝牙范围内并留在升级页面。应用验证签名、板型、长度和版本，查询引导程序选择的备用区，逐包检查应答。成功以原设备重启后读回指定版本为准。失败时请保留供电，等待约 40 秒重连核对。当前没有机主绑定，兼容的附近客户端也可控制响铃。

## Android Studio 构建

1. 使用 Android Studio 打开本目录 `code/android/HuangTagApp`。Gradle JDK 选 17，在 SDK Manager 安装 Android SDK Platform 35 与 Build Tools 35.0.0。需要真机调试时安装 Platform-Tools。
2. 等待 Gradle 同步。工程自带 Gradle 8.9 Wrapper，使用 Android Gradle Plugin 8.7.3、Kotlin 2.0.21、Compose Material 3。minSdk 26，compileSdk 与 targetSdk 为 35。Android 16 的运行兼容性需要真机确认。
3. 选择 app 模块构建 debug APK，或在本目录的 PowerShell 运行下面的命令。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

生成位置为 `app/build/outputs/apk/debug/app-debug.apk`。本地的 [Huang-Tag.apk](../../Huang-Tag.apk) 为调试签名，内容与 [更新清单](../update_manifest.json) 对应的版本化安装包一致。发布新版时同时更新这两个位置，或在更新清单和版本包就绪后运行 [上手包打包脚本](../../firmware/ch592f_tag/tools/pack_release.py) 同步安装包。其他电脑的默认调试证书可能不同，正式分发前应规划独立发布签名。不要把签名私钥放入仓库。

## 开发与测试

- `data/TagProtocol.kt` 与 `TagModels.kt` 负责 0xFFFF / HT 广播、遥测、蜂鸣和距离计算。
- `ble/TagBleManager.kt` 负责选中设备、GATT 操作队列、响铃、自动雷达和升级前复核。Android 13 起使用新的写入与回调签名。
- `update/FirmwareDownload.kt` 负责限定长度与来源。签名验证使用 `res/raw/huang_tag_signer.der`，须和固件目录中的 `signer.der` 一致。公网地址需 HTTPS，私网可用直连 IPv4 的 HTTP，固件下载不使用重定向。
- `ble/OtaTransfer.kt` 和 `WchOtaController.kt` 处理 0xFF13 维护请求、地址与厂商识别码匹配、FEE1 写后读、按 MTU 分片和版本回读。此协议要求本项目的引导程序。
- Android 单测直接读取相邻固件目录的发布包与公钥，保持仓库目录结构。先在固件工程运行 `python tests/run.py`，再运行 Android 单测，可联通 Kotlin 与 C 进行双向槽位升级测试。未构建主机端测试程序时该项会跳过。
- 代码和模拟验证不等同于实机验收。建议用两枚标签并排测试选中、响铃、停止、断连、低电提示和升级重连，再验证不同系统的权限与蓝牙时序。
