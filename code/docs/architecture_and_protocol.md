# Huang-Tag 系统架构与通信协议规范 (v1.0)

本文档定义 **CH592F 固件**、**原生 Android App** 以及 **后续 ESP32 房间级扫描网关** 共用的全部通信协议、电池电压算法、声学驱动策略与 BLE OTA 无线升级架构。

---

## 1. 系统总体架构

```mermaid
flowchart LR
    subgraph TAG["Huang-Tag (33.2x33.2x8.4mm, CR2032)"]
        BAT["CR2032 3V\n+ 2x47uF 低漏电电容"] --> MCU["CH592F\nBLE 5.4 + 内部VBAT ADC"]
        MCU -- "PA12 PWM4 (4.0kHz)" --> BOOST["4.7mH电感 + AO3400A\n15-25Vpp 升压驱动"]
        BOOST --> PIEZO["Ø15mm 压电陶瓷片\n+ 4.0kHz 亥姆霍兹音腔"]
        MCU -- "ANT 2.4GHz" --> PCBANT["板载 PCB 倒F天线"]
    end

    subgraph PHONE["Android 手机 (Android 8~16)"]
        SCAN["BLE 扫描器\n直读广播电量(mV/%)与RSSI"]
        GATT["GATT 客户端\n倒车雷达节奏控铃 + 频扫寻峰"]
        OTA["WCH BLE OTA 引擎\n无线刷入 .bin 固件"]
    end

    subgraph FUTURE["后期扩展(硬件无需改动)"]
        ESP["各房间 ESP32 网关\n被动监听同一广播包上报房间位置"]
    end

    PCBANT <--> SCAN
    PCBANT <--> GATT
    PCBANT <--> OTA
    PCBANT -. "广播包原生兼容" .-> ESP
```

---

## 2. BLE 广播包格式（免连接直读电量 + 兼容未来 ESP32 网关）

为了兼顾 **6~12 个月超长续航** 与 **寻物响应速度**：
- **常规待机广播间隔**：`1000 ms`（平均电流约 12–18 μA，CR2032 220mAh 理论续航 10~15 个月）。
- **连接期间通信间隔**：`45 ms ~ 90 ms`（既能流畅更新 RSSI 与倒车雷达蜂鸣节奏，又不浪费电量）。
- **广播载荷（31 字节以内）** 携带实时电量与状态，App 与未来 ESP32 网关**无需建立连接**即可看到所有 Tag 的精确电量与信号强弱：

| 字节偏移 | 长度 | AD Type / 字段 | 示例值 | 说明 |
| :---: | :---: | :--- | :--- | :--- |
| 0–2 | 3 | `0x01` Flags | `02 01 06` | LE General Discoverable |
| 3–12 | 10 | `0x09` Complete Local Name | `09 09 "HuangTag"` | 8 字节设备名（可识别） |
| 13–14 | 2 | `0xFF` Length & Type | `0D FF` | Manufacturer Specific Data (12 字节内容) |
| 15–16 | 2 | Company ID (LE) | `FF FF` | 自定义测试厂商 ID |
| 17–18 | 2 | Magic `"HT"` | `48 54` | Huang-Tag 协议帧头 |
| 19 | 1 | Protocol Version | `0x01` | 协议版本 v1 |
| 20 | 1 | Status Flags | `0x04` | `bit0`: 正在响铃；`bit1`: 低电报警(<20%)；`bit2`: 支持 BLE OTA |
| 21 | 1 | Battery Percent | `0..100` | 计算后的电池剩余百分比 |
| 22–23 | 2 | Battery Voltage (mV, LE) | `A4 0B` (2980 mV) | 内部 `CH_INTE_VBAT` 实测电压（毫伏） |
| 24 | 1 | Calibrated TX Power @1m | `C5` (-59 dBm) | 1 米参考 RSSI（有符号 `int8`），用于估距 |
| 25–26 | 2 | Short Tag ID (LE) | `3A 9F` | 由芯片 MAC 后两字节派生的唯一短 ID |

---

## 3. GATT 服务与特征值定义

### 3.1 标准电池服务（Battery Service）
- **Service UUID**: `0000180F-0000-1000-8000-00805F9B34FB`
- **Battery Level (`0x2A19`)**: `READ | NOTIFY`，1 字节 `uint8`（`0~100%`），通用蓝牙调试工具（如 nRF Connect）也能直接识别电量。

### 3.2 Huang-Tag 寻物与控制服务
- **Service UUID**: `0000FF10-0000-1000-8000-00805F9B34FB`

| 特征值 UUID | 名称 | 权限 | 数据格式 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `0xFF11` | **Buzzer Control** | `WRITE` / `WRITE_NO_RESP` / `READ` | 4 字节：`[mode, timeout_s, freq_lo, freq_hi]` | `mode`: `0`=静音, `1`=慢滴(远), `2`=中滴(近), `3`=快滴(很近), `4`=急促滴(就在手边), `5`=单声提示, `6`=强提醒三连音；<br>`timeout_s`: 超时自动静音秒数（防断连耗干电池，默认 30s）；<br>`freq_hz`: `0`=默认 4000Hz，填 `2500..5500` 可实时扫频寻找 3D 外壳最响谐振点！ |
| `0xFF12` | **Telemetry** | `READ` / `NOTIFY` | 8 字节：`[mv_lo, mv_hi, pct, buzz_mode, freq_lo, freq_hi, fw_maj, fw_min]` | 一次性返回精确毫伏电压、电量百分比、当前响铃模式、默认谐振频率、固件版本号 |
| `0xFF13` | **OTA Command** | `WRITE` | 4 字节魔数：`4F 54 41 21` (`"OTA!"`) | 校验通过后，固件进入 **BLE OTA 引导模式** |
| `0xFF14` | **Hardware Alias (跨手机信息串流)** | `READ` / `WRITE` | `1..19` 字节：`[category(1B), utf8_name(0..18B)]` | `category`: `0`=钥匙, `1`=背包, `2`=钱包, `3`=遥控器, `4`=物品；`utf8_name` 最多 18 字节（6 个汉字）。写入后延迟 150 ms（或断连空闲时）持久化至 CH592F DataFlash（CRC32 校验，断电与 OTA 均保留），并持续通过 Scan Response `0x16` Service Data（UUID `0xFF10`，含空名称清空同步）向周围手机广播，任意手机扫描或连接即可同步最新硬件名称与分类 |

### 3.3 BLE OTA 升级服务（IAP 引导模式激活）
- **Service UUID**: `0000FEE0-0000-1000-8000-00805F9B34FB`
- **OTA Channel (`0xFEE1`)**: `WRITE_NO_RESP | NOTIFY`
- 协议帧兼容沁恒官方 `CH592 OTA_IAP` 指令集：
  - `0x80` (`CMD_IAP_PROM`)：按 16/240 字节块写入 Flash
  - `0x81` (`CMD_IAP_ERASE`)：按 4KB 扇区擦除目标分区
  - `0x82` (`CMD_IAP_VERIFY`)：校验写入数据
  - `0x83` (`CMD_IAP_END`)：校验完成，更新引导标志并重启运行新固件
  - `0x84` (`CMD_IAP_INFO`)：查询当前分区 (`ImageA` / `ImageB`)、块大小与引导版本

---

## 4. CR2032 扁平电池精准测电策略

CR2032 放电曲线平缓且内阻随老化增大（新电池 10~20 Ω，末期 >50 Ω），直接盲采电压会跳动剧烈。本方案采用三层防抖设计：

1. **零外接元件采样**：使用 CH592F 内部通道 `CH_INTE_VBAT`（通道 14）对比内部 1.05 V 基准 `VINTA`，不接任何外部电阻分压网络，**静态漏电为 0 μA**。
2. **严格避开蜂鸣器重载时刻**：仅在蜂鸣器关闭且静止超过 2 秒后执行采样，连续采样 8 次去掉最大最小值求均值，并配合滑动低通滤波；常规待机下每 **30 分钟** 更新一次广播电压，刚连接手机时主动补采一次。
3. **非线性分段查表映射百分比**：

| 空载实测电压 (mV) | 对应剩余电量 (%) | 状态说明 |
| :---: | :---: | :--- |
| ≥ 3050 mV | 100% | 全新电池 |
| 2950 mV | 85% | 电压平台期前段 |
| 2880 mV | 65% | 电压平台期中段 |
| 2800 mV | 45% | 电压平台期后段 |
| 2700 mV | 25% | 进入下降拐点 |
| 2550 mV | 10% | 低电预警（广播置 `lowBattery` 位） |
| ≤ 2350 mV | 0% | 建议立即更换（仍留余量防止欠压重启） |

---

## 5. 「倒车雷达式」寻物交互与防掉压脉冲设计

- **最大音量恒定**：PWM 始终工作在 4.0 kHz 谐振频率、50% 占空比，靠物理距离实现「越近越响」。
- **RSSI 节奏分级**（Android 端对 RSSI 做指数平滑 EMA `alpha = 0.30` 后自动下发档位，带 3 dB 滞回防抖）：
  - `RSSI < -78 dBm`（远 / 隔墙）：**慢滴**（响 80 ms / 停 1120 ms）
  - `-78 ~ -65 dBm`（中 / 同房间）：**中滴**（响 80 ms / 停 520 ms）
  - `-65 ~ -52 dBm`（近 / 1~2 米内）：**快滴**（响 70 ms / 停 180 ms）
  - `RSSI > -52 dBm`（就在手边 / <0.5 米）：**急促滴**（响 60 ms / 停 70 ms）
- **防 CR2032 掉压复位**：每次发声脉冲严格限制在 `60~80 ms` 内，给板载 `2 × 47 µF` 低漏电储能电容充足回充时间，即便在电量只剩 15% 时也不会触发 MCU 欠压复位。

---

## 6. 512 KB Flash 无线蓝牙 OTA 分区布局（CH592F）

| Flash 地址范围 | 大小 | 分区名 | 作用 |
| :--- | :---: | :--- | :--- |
| `0x00000000 ~ 0x00000FFF` | 4 KB | `JumpIAP` | 上电入口跳板，读 DataFlash 标志决定启动 App 还是 IAP |
| `0x00001000 ~ 0x00037FFF` | 220 KB | `ImageA (App)` | 主业务固件（BLE 栈 + 测电 + 蜂鸣器 + 控制服务） |
| `0x00038000 ~ 0x00067FFF` | 192 KB | `ImageB (Backup)` | 蓝牙 OTA 接收缓存区（收满校验无误后再覆写，断电不"变砖"！） |
| `0x00068000 ~ 0x0006FFFF` | 32 KB | `IAP Bootloader` | 独立微型 BLE OTA 引导程序（含 `0xFEE0` 服务，永不擦除） |
| `0x00070000 ~ 0x00077FFF` | 32 KB | `DataFlash` | 存储 OTA 升级标志、自定义谐振频率、设备名、校准参数 |
| `0x00078000 ~ 0x0007FFFF` | 32 KB | 出厂 Boot/Info | WCH 芯片内置只读 USB ISP 引导与出厂校准信息 |

> **防变砖机制**：哪怕蓝牙 OTA 传到一半电池掉了、手机断连了，重启后 `JumpIAP` 发现 `ImageB` 校验未完成，会直接停留在 `IAP Bootloader` 继续广播 `HuangTag-OTA`，随时重新连接续刷，**永远不会刷成砖**！
