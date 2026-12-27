# Huang-Tag 极简低成本蓝牙寻物器（对标 HUAWEI Tag / AirTag）

全套软硬件与 3D 打印外壳工程已按你的要求清晰归档为 **`code/`** 与 **`PCB/`** 两大目录：

```text
D:\Desktop\Huang-tag\
├── code\                                  # 【软件与固件总目录】
│   ├── android\
│   │   ├── Huang-Tag-v2.6-LiquidGlass.apk # ★ 内置精细 3D 真人骨骼建模实操教学视频（还原硬币级 33mm 尺寸 + 自动清旧缓存）+ 国内免代理检查更新与下载（21/21 单测全过）
│   │   ├── update_manifest.json           # GitHub 云端（国内多镜像加速）/ 局域网实时热更新清单（含 SHA-256 校验）
│   │   ├── 一键开启WiFi更新服务.bat         # 可选：双击即可同 Wi-Fi 手机局域网更新
│   │   └── HuangTagApp\                   # 原生 Kotlin + Jetpack Compose 完整源码工程
│   ├── media\
│   │   ├── huang_tag_guide_3d_v2.mp4      # ★ 68 秒精细 3D 人物客厅双持实操配音教程（62 骨骼写实人物 + 真实 33.2mm 硬币级尺寸）
│   │   └── huang_tag_guide.mp4            # 同内容兼容入口视频（App 右上角 ▶ 按钮一键观看）
│   ├── firmware\
│   │   └── ch592f_tag\                    # 沁恒 CH592F BLE 5.4 + 内部测电 + 7us短脉宽反激升压 + BLE OTA 固件
│   └── docs\
│       └── architecture_and_protocol.md   # BLE 广播包(兼容未来ESP32网关)、GATT、电量曲线与 OTA 协议规范
│
└── PCB\                                   # 【嘉立创硬件制板与 3D 外壳总目录】
    ├── jlcpcb\                            # ★ 嘉立创直接下单包（KiCad 8.0.9 原生 0 ERC / 0 DRC / 0 未连接验证通过）
    │   ├── HuangTag_Gerber.zip            # 9 层 RS-274X Gerber + 33 孔 Excellon 钻孔（直接上传嘉立创）
    │   ├── BOM_JLCPCB.csv                 # 省钱推荐：正面 13 颗 SMT BOM（全部立创真实编号核验完毕）
    │   ├── CPL_JLCPCB.csv                 # 正面 13 颗 SMT 贴片坐标
    │   ├── BOM_JLCPCB_BothSides.csv       # 可选：正反双面 14 颗 SMT BOM（含背面 BT1 电池扣片）
    │   ├── CPL_JLCPCB_BothSides.csv       # 可选：正反双面 SMT 坐标
    │   ├── gerber_preview.png             # 4992×2106 高清正反面及 X-Ray 透视检验图
    │   └── README_JLCPCB.md               # 嘉立创下单参数与首板核对步骤
    ├── kicad\                             # 可编辑 KiCad 8 / 立创EDA 导入工程与验证报告
    │   ├── HuangTag_KiCad8.zip            # 含本地符号/封装库的完整 KiCad 8 打包工程
    │   ├── huang_tag.kicad_pro / .kicad_sch / .kicad_pcb
    │   ├── board_outline.dxf              # 29×29mm R7.4 + 非对称防呆缺口板框
    │   └── verification\                  # schematic.pdf、drc.rpt、erc.rpt、assembly_preview.png、6/6 回归测试
    ├── 3d_enclosure\                      # 与 PCB 1:1 严丝合缝配对的免支撑 3D 打印外壳（33.2×33.2×9.0 mm，底盖余量 0.45mm）
    │   ├── output\huang_tag_top_shell.stl     # 上盖（内置 4.06 kHz 亥姆霍兹共鸣腔 + Ø1.8 mm 出音孔）
    │   ├── output\huang_tag_bottom_shell.stl  # 下盖（非对称防呆定位筋 + 免工具撬槽）
    │   ├── output\huang_tag_pcb_dummy.stl     # 0.8 mm 试装模拟板
    │   ├── output\assembly_preview.png        # 机械装配与截面校验图
    │   ├── huang_tag_enclosure.scad           # OpenSCAD 参数化源码（可一键开关挂绳耳）
    │   └── dimensions.json                    # 唯一几何尺寸真源
    └── docs\
        └── hardware_design_and_bom.md     # 极简 14 颗器件硬件设计、BOM 修正与首次 0 元免下载器烧录指南
```

---

## 核心参数与已验证结果

| 维度 | 实测 / 设计落地成果 |
| :--- | :--- |
| **整机尺寸** | **33.2 × 33.2 × 9.0 mm**（PCB `29.0 × 29.0 × 0.8 mm` 2层板），与 AirTag / HUAWEI Tag 基本同级 |
| **BOM 成本** | 14 颗极简器件约 **5.2~6.8 元**（含 CR2032 与 3D 打印耗材约 **7~9 元**） |
| **嘉立创制板验证** | KiCad 8.0.9 原生 **ERC=0、DRC=0、未连接=0、原理图一致性=0**；14/14 网络 Gerber/钻孔反查连通；0 机械碰撞 |
| **发声与供电** | CR2032 + `CH_INTE_VBAT` 零漏电测压 + `100 µH (C42427990)` `7 µs` 短脉宽反激升压（210mA 安全不饱和）+ 4.06 kHz 共鸣音腔 |
| **蓝牙烧录 (BLE OTA)** | 首次：背面 5 个测试焊盘 0 元 USB 刷一次（⚠️**严禁接 5V！**）；第 2 次起：**100% 手机蓝牙无线烧录（双区防变砖）** |
| **安卓 App 实测** | 已编译 [Huang-Tag-v2.6-LiquidGlass.apk](file:///D:/Desktop/Huang-tag/code/android/Huang-Tag-v2.6-LiquidGlass.apk)（应用名 `Huang-Tag`，**21/21 单测全过**），内置全新 68 秒精细 3D 人物双持实操配音教程（真实 33.2mm 硬币级尺寸、右上角 `▶` 一键观看并支持刷新），纯净无假设备、无更新不弹窗、国内免代理直连检查更新与下载！ |
