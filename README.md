# Huang-Tag 蓝牙寻物器

常用文件都放在各自文件夹的第一层。点文件名打开，网页浏览仓库时可在文件页选择下载原文件。

| 文件夹 | 直接使用的文件 | 怎么用 |
| --- | --- | --- |
| [code](code/) | **[Huang-Tag.apk](code/Huang-Tag.apk)** | 传到安卓手机安装，打开蓝牙后选择附近的标签，点「一键响铃」，支持国内网络免代理一键检查更新与观看卡通说明视频。 |
| [PCB](PCB/) | **[HuangTag.eprj2](PCB/HuangTag.eprj2)** | 用嘉立创EDA 专业版直接打开 R1.2B 超薄本地工程，查看原理图、PCB 和三维装配。搜索 `PZ1` 可查看蜂鸣片与 `PZ+/PZ−` 焊盘。 |
| [3D](3D/) | **[HuangTag_print.3mf](3D/HuangTag_print.3mf)** | 用 FDM 切片软件打开 R1.2B 超薄旋锁外壳（31.5 × 31.5 × 7.7 mm），按毫米、100% 比例导入后选择打印机和耗材。 |

想先看外壳，可在浏览器打开 [离线旋转与旋锁预览](3D/HuangTag_3D.html)，也可直接看 [正面图](3D/output/HuangTag_front.png)、[斜视图](3D/output/HuangTag_angle.png) 和 [装配剖面图](3D/output/assembly_preview.png)。

## code · 手机端与标签程序

- 手机端 **Huang-Tag v3.1-LiquidGlass-H** 支持 Android 8.0 起的各类安卓/鸿蒙机型，内置全片「黄Tag」中文配音卡通教学宣传片，四季玻璃卡片硬件比例与 31.5 × 31.5 × 7.7 mm 超薄机身 1:1 同步。源码和构建方法见 [Android 工程说明](code/android/HuangTagApp/README.md)。
- 手机应用更新使用 [安卓更新清单](code/android/update_manifest.json) 和同目录的版本化 APK，内置国内多线路免代理加速。运行 [上手包打包脚本](code/firmware/ch592f_tag/tools/pack_release.py) 可从校验通过的版本包同步 `code/Huang-Tag.apk` 与离线上手包。
- CH592F 标签首次触点烧录请看 [接线和烧录图](code/firmware/ch592f_tag/烧录接线与使用.html)。完成首烧后，后续可通过手机靠近标签直接蓝牙无线 OTA 升级固件。详见 [固件说明](code/firmware/ch592f_tag/README.md)、[标签固件清单](code/firmware/ch592f_tag/dist/ota/firmware.json) 和 [蓝牙协议](code/docs/architecture_and_protocol.md)。

## PCB · R1.2B 超薄电路板与嘉立创下单资料

- 编辑和查看主板请直接打开 [嘉立创EDA 专业版工程](PCB/HuangTag.eprj2)（亦提供独立归档 [完整硬件与外壳工程包](PCB/HuangTag_R12B.zip)、[KiCad 8 工程](PCB/kicad/README.md) 及 [板图三视图](PCB/jlcpcb/gerber_preview.png)）。
- 制板与 SMT 下单请按 [嘉立创下单指南](PCB/jlcpcb/README_JLCPCB.md) 上传 [Gerber 制板包](PCB/jlcpcb/HuangTag_Gerber.zip) 及配对的 [单面 15 颗 / 双面 16 颗贴片 BOM 与 CPL](PCB/jlcpcb/)。全套 13 种立创商城核验物料（含 `C4/C5` 统一 `1 µF`、4×`22 µF` 0603 储能、`1.2 mm` 超薄屏蔽电感 `FNR3012S` 及手工购买的带线压电蜂鸣片 `FT-15T-6.0A1-26 / C56374388`）汇总在 [立创商城采购清单](PCB/HuangTag_LCSC.csv)，压电片焊接见 [蜂鸣片中文接线图](PCB/docs/PZ1_wiring.png) 与 [硬件与公差说明](PCB/docs/hardware_design_and_bom.md)。
- 板外形为 **28.0 × 28.0 × 0.60 mm** 双层 FR-4（建议沉金）。全量校验记录见 [联合校验报告](PCB/kicad/verification/release.json)、[嘉立创复开校验](PCB/kicad/verification/easyeda.json)、[KiCad DRC](PCB/kicad/verification/drc.rpt)、[ERC](PCB/kicad/verification/erc.rpt) 与 [生产文件回读](PCB/kicad/verification/fabrication.json)。

## 3D · R1.2B 7.7 mm 超薄旋锁外壳

- 外壳尺寸为 **31.50 × 31.50 × 7.70 mm**（圆角 R6.20，比 AirTag 更小更薄，较 9.0 mm 初版外壳体积减少 **25.09%**），保留标准 CR2032 电池，背面顺时针旋转 10° 免螺丝锁紧。普通 FDM 打印选上表的 3MF，分件 STL 在 [output/FDM](3D/output/FDM/)。
- 光固化或高精度打样用完整曲面的 [上盖 STL](3D/output/huang_tag_top_shell.stl)、[底壳 STL](3D/output/huang_tag_bottom_shell.stl) 或 [双实体 STEP](3D/output/HuangTag.step)，压电片引线包络见 [带线 STEP](3D/output/HuangTag_PZ1_D15_Wired.step)。[PCB 占位件](3D/output/huang_tag_pcb_dummy.stl) 仅供试装。
- 参数化几何统一由 [dimensions.json](3D/source/dimensions.json) 驱动。打印与装配前请阅读 [3D 打印与装配说明](3D/README.md)、[静态间隙报告](3D/output/fit_report.json) 和 [旋锁干涉报告](3D/output/lock_report.json)。首板仍需实物验证松紧、合盖响度与蓝牙射频距离。
