# Huang-Tag 蓝牙寻物器

常用文件都放在各自文件夹的第一层。点文件名打开，网页浏览仓库时可在文件页选择下载原文件。

| 文件夹 | 直接使用的文件 | 怎么用 |
| --- | --- | --- |
| [code](code/) | **[Huang-Tag.apk](code/Huang-Tag.apk)** | 传到安卓手机安装，打开蓝牙后选择附近的标签，点「一键响铃」，支持国内网络免代理一键检查更新与观看卡通说明视频。 |
| [PCB](PCB/) | **[HuangTag.eprj2](PCB/HuangTag.eprj2)** | 用嘉立创EDA 专业版直接打开 R1.2D 射频增强超薄本地工程，查看完整原理图、PCB 和三维装配；直接打样推荐用 [80×80 四拼生产包](PCB/jlcpcb/Panel_2x2/)。 |
| [3D](3D/) | **[HuangTag_print.3mf](3D/HuangTag_print.3mf)** | 用 FDM 切片软件打开 R1.2D 超薄旋锁外壳（31.5 × 31.5 × 7.7 mm），按毫米、100% 比例导入后选择打印机和耗材。 |

想先看外壳，可在浏览器打开 [离线旋转与旋锁预览](3D/HuangTag_3D.html)，也可直接看 [正面图](3D/output/HuangTag_front.png)、[斜视图](3D/output/HuangTag_angle.png) 和 [装配剖面图](3D/output/assembly_preview.png)。

## code · 手机端与标签程序

- 手机端 **Huang-Tag v3.3-LiquidGlass-H** 支持 Android 8.0 起的各类安卓/鸿蒙机型，内置**跨手机硬件名称与分类同步（信息串流）**：A 手机给 C/D 等硬件板重命名为“钥匙”后经串行队列逐块写入 CH592F DataFlash 并随广播同步（离线改名待靠近后自动补写），B 手机靠近扫描即可认出且首次连接后自动记住离线状态，再次改名或清空全手机即时刷新；同时内置全片「黄Tag」中文配音卡通教学宣传片，四季玻璃卡片硬件比例与 31.5 × 31.5 × 7.7 mm 超薄机身 1:1 同步。源码和构建方法见 [Android 工程说明](code/android/HuangTagApp/README.md)。
- 手机应用更新使用 [安卓更新清单](code/android/update_manifest.json) 和同目录的版本化 APK，内置国内多线路免代理加速。运行 [上手包打包脚本](code/firmware/ch592f_tag/tools/pack_release.py) 可从校验通过的版本包同步 `code/Huang-Tag.apk` 与离线上手包。
- CH592F 标签固件 **v1.4** 默认采用 **+4 dBm 增强发射功率**（低电 < 2.80 V 自动回退 0 dBm 并带 2.90 V 迟滞，同一次连接内功率恒定不跳变），并支持 **GATT `0xFF14` + DataFlash 持久化 + Scan Response `0x16` 跨手机名称与清空同步**。首次触点烧录请看 [接线和烧录图](code/firmware/ch592f_tag/烧录接线与使用.html)。完成首烧后，后续可通过手机靠近标签直接蓝牙无线 OTA 升级固件，电脑改完程序可直接双击 [一键生成蓝牙升级包.bat](code/firmware/ch592f_tag/一键生成蓝牙升级包.bat)。详见 [固件说明](code/firmware/ch592f_tag/README.md)、[标签固件清单](code/firmware/ch592f_tag/dist/ota/firmware.json) 和 [蓝牙协议](code/docs/architecture_and_protocol.md)。

## PCB · R1.2D 射频增强超薄电路板与嘉立创下单资料

- 编辑和查看主板请直接打开 [嘉立创EDA 专业版工程](PCB/HuangTag.eprj2)（亦提供独立归档 [完整硬件与外壳打样包](PCB/HuangTag_R12D.zip)、[中文原理图](PCB/kicad/verification/schematic_JLCEDA.png)、[单板三视图](PCB/jlcpcb/gerber_preview.png)、[四拼板预览](PCB/jlcpcb/Panel_2x2/panel_preview.png) 及 [KiCad 8 工程](PCB/kicad/README.md)）。
- **R1.2D 蓝牙射频专项优化**：保留高性价比 CH592F（接收灵敏度 −95 dBm，最高 +9 dBm），经 10 组三维 FDTD 电磁仿真（含馈线、外壳、CR2032 电池、加密网格与板材介电公差复算，详见 [天线与首板验证报告](PCB/docs/antenna.md) 与 [射频复算记录](PCB/kicad/verification/rf_screen.json)）重调顶部 2.4 GHz 倒 F 天线（开路折返末端延至 `x = −4.15 mm`，短路枝节 `NT1` 移至 `x = 5.10 mm` 形成 1.71 mm 馈短距），含馈线 40 信道最差 S11 由 R1.2C 的 −2.26 dB 改善至 **−6.25 dB**（2440 MHz −7.22 dB；边界激励 −8.81 dB），新增物料成本 0 元，电池扣片、烧录点与 7.7 mm 外壳完全兼容不变。
- 嘉立创国内标准 SMT 首板打样推荐按 [嘉立创下单指南](PCB/jlcpcb/README_JLCPCB.md) 直接上传 [四拼 Gerber](PCB/jlcpcb/Panel_2x2/HuangTag_2x2_Gerber.zip)、[四拼 BOM](PCB/jlcpcb/Panel_2x2/BOM_2x2_Top.csv) 和 [四拼 CPL](PCB/jlcpcb/Panel_2x2/CPL_2x2_Top.csv)（80 × 80 mm 同向 2×2 四拼，带工艺边/光学点/定位孔且避开天线与定位缺口）；单板文件亦保留在 [PCB/jlcpcb](PCB/jlcpcb/)。全套 14 种立创商城核验物料（含 `C9 = 100 nF` VDCIA 本地退耦、射频 π 型匹配空贴位 `C10/C11`、`3225` 低阻晶振 `C37635387`、`C4/C5 = 1 µF`、4×`22 µF` 0603 储能、`1.2 mm` 电感 `FNR3012S` 及手装带线蜂鸣片 `FT-15T-6.0A1-26 / C56374388`）汇总在 [立创商城采购清单](PCB/HuangTag_LCSC.csv)，压电片焊接见 [蜂鸣片中文接线图](PCB/docs/PZ1_wiring.png) 与 [硬件与公差说明](PCB/docs/hardware_design_and_bom.md)。
- 单板外形为 **28.0 × 28.0 × 0.60 mm** 双层 FR-4（绿油白字、沉金）。全量校验记录见 [联合校验报告](PCB/kicad/verification/release.json)、[嘉立创复开校验](PCB/kicad/verification/easyeda.json)、[四拼板回读](PCB/kicad/verification/panel.json)、[KiCad DRC](PCB/kicad/verification/drc.rpt)、[ERC](PCB/kicad/verification/erc.rpt) 与 [单板文件回读](PCB/kicad/verification/fabrication.json)。

## 3D · R1.2D 7.7 mm 超薄旋锁外壳

- 外壳尺寸为 **31.50 × 31.50 × 7.70 mm**（圆角 R6.20，比 AirTag 更小更薄，较 9.0 mm 初版外壳体积减少 **25.09%**），保留标准 CR2032 电池，背面顺时针旋转 10° 免螺丝锁紧。普通 FDM 打印选上表的 3MF，分件 STL 在 [output/FDM](3D/output/FDM/)。
- 光固化或高精度打样用完整曲面的 [上盖 STL](3D/output/huang_tag_top_shell.stl)、[底壳 STL](3D/output/huang_tag_bottom_shell.stl) 或 [双实体 STEP](3D/output/HuangTag.step)，压电片引线包络见 [带线 STEP](3D/output/HuangTag_PZ1_D15_Wired.step)。[PCB 占位件](3D/output/huang_tag_pcb_dummy.stl) 仅供试装。
- 参数化几何统一由 [dimensions.json](3D/source/dimensions.json) 驱动。打印与装配前请阅读 [3D 打印与装配说明](3D/README.md)、[静态间隙报告](3D/output/fit_report.json) 和 [旋锁干涉报告](3D/output/lock_report.json)。首板仍需实物验证松紧、合盖响度与蓝牙射频距离。
