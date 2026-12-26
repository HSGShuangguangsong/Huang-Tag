# Huang-Tag CH592F 固件编译、首次 0 元 USB 烧录与后续蓝牙 OTA 指南

本目录包含 **沁恒 CH592F**（QFN28，BLE 5.4 RISC-V）的完整应用层 C 源码，严格对齐 [docs/architecture_and_protocol.md](file:///D:/Desktop/Huang-tag/docs/architecture_and_protocol.md) 与 [android/HuangTagApp](file:///D:/Desktop/Huang-tag/android/HuangTagApp)。

---

## 一、如何编译（MounRiver Studio + 官方 `openwch/ch592` SDK）

1. 从沁恒官网或 GitHub 下载官方 **CH592EVT** SDK（`https://github.com/openwch/ch592`）与免费 IDE **MounRiver Studio (MRS)**。
2. 在 SDK 中复制一份 `EVT/EXAM/BLE/OnlyUpdateApp_Peripheral` 示例工程（该工程自带 `JumpIAP`、`IAP` 引导工程和 `BLE LIB` 链接脚本，天然支持蓝牙 OTA 双区升级！）。
3. 将本目录 `APP/` 下的全部 `.c` 与 `APP/include/` 下的全部 `.h` 文件覆盖/加入该工程的 `APP/` 目录并重新编译：
   - 得到主应用固件 **`HuangTag_App.bin`**（用于后续手机蓝牙 OTA 升级！）
   - 按 WCH 官方 `OnlyUpdateApp` 说明将 `JumpIAP.hex` + `HuangTag_App.hex` + `IAP.hex` 合并为首次出厂镜像 **`HuangTag_Factory_Merged.hex`**。
   - **重要核对**：确保 `IAP` 引导工程的广播名设为 `HuangTag-OTA`、OTA 服务 UUID 为 `0xFEE0` / 特征值 `0xFEE1`（与安卓 App `WchOtaController.kt` 默认一致）。

---

## 二、首次空片 0 元免下载器 USB 烧录（仅此一次！）

> ⚠️ **安全铁律**：CH592F 的 `VIO33` 最高耐压 **3.6 V**！**严禁把电脑 USB 的红色 +5V 线接到 `TP_3V3` 焊盘！**

1. 在 PCB 背面电池扣片装入一颗 **CR2032 电池**（提供安全 3.0 V 供电）。
2. 剪开一根旧 USB 数据线，**把红色（+5V）剪掉并绝缘包好**，只用其余 3 根线临时点触/焊在 PCB 背面测试焊盘：
   - **黑线 (GND)** → `GND`
   - **白线 (D-)** → `UDM`
   - **绿线 (D+)** → `UDP`
3. 用镊子短接 `BOOT` 与 `GND`，把 USB 插上电脑，打开沁恒免费官方工具 **WCHISPTool** → 选择 `CH592` 系列 → 立即识别到 USB 设备。
4. 选入 `HuangTag_Factory_Merged.hex`，点击「下载」，3 秒完成。

---

## 三、第 2 次及以后：永久 100% 蓝牙无线烧录（BLE OTA）

首次刷完装进 3D 打印外壳后，**以后改声音频率、改电量曲线、改广播间隔，全部免拆壳**：
1. 在 MounRiver Studio 重新编译得到新的 `HuangTag_App.bin`，传到安卓手机。
2. 打开手机上的 **Huang-Tag 寻物 App** → 点开该 Tag → 展开「声腔扫频调谐 & 蓝牙无线烧录 (OTA)」→ 点击「选择 `.bin` 固件开始蓝牙 OTA 升级」。
3. Tag 会短滴一声自动重启进 IAP 引导区，手机自动完成擦除、分片写入与校验，约 10~20 秒自动重启运行新程序！
