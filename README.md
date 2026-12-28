# Huang-Tag 蓝牙寻物器

常用文件都放在各自文件夹的第一层。点文件名打开，网页浏览仓库时可在文件页选择下载原文件。

| 文件夹 | 直接使用的文件 | 怎么用 |
| --- | --- | --- |
| [code](code/) | **[Huang-Tag.apk](code/Huang-Tag.apk)** | 传到安卓手机安装，打开蓝牙后选择附近的标签，点「一键响铃」。 |
| [PCB](PCB/) | **[HuangTag.eprj2](PCB/HuangTag.eprj2)** | 用嘉立创EDA 专业版打开本地工程，查看原理图、PCB 和三维装配。搜索 `PZ1` 可找到蜂鸣片。 |
| [3D](3D/) | **[HuangTag_print.3mf](3D/HuangTag_print.3mf)** | 用 FDM 切片软件打开，已排好上盖和底壳。按毫米、100% 比例导入，再选打印机和耗材。 |

想先看外壳，可在浏览器打开 [离线旋转预览](3D/HuangTag_3D.html)，也可直接看 [正面图](3D/output/HuangTag_front.png) 和 [斜视图](3D/output/HuangTag_angle.png)。

## code · 手机端与标签程序

- 手机端支持 Android 8.0 起的系统。当前安装包采用调试签名。源码和构建方法见 [Android 工程说明](code/android/HuangTagApp/README.md)。
- 手机应用更新使用 [安卓更新清单](code/android/update_manifest.json) 和同目录的版本化 APK。发布新版时请保留这一目录结构，并同步 `code/Huang-Tag.apk`。运行 [上手包打包脚本](code/firmware/ch592f_tag/tools/pack_release.py) 可从校验通过的版本包同步副本。
- CH592F 标签首次烧录请看 [接线和烧录图](code/firmware/ch592f_tag/烧录接线与使用.html)。完成首烧后，手机可从网络取固件，在标签蓝牙范围内更新。详见 [固件说明](code/firmware/ch592f_tag/README.md)、[标签固件清单](code/firmware/ch592f_tag/dist/ota/firmware.json) 和 [蓝牙协议](code/docs/architecture_and_protocol.md)。

## PCB · 电路板与生产资料

- 编辑主板请用 [嘉立创EDA 工程](PCB/HuangTag.eprj2)。`HuangTag_backup` 仅留历史文件。另有 [KiCad 8 工程](PCB/kicad/README.md) 和 [板图预览](PCB/jlcpcb/gerber_preview.png)。
- 下单时查阅 [嘉立创下单说明](PCB/jlcpcb/README_JLCPCB.md)，使用 [Gerber 制板包](PCB/jlcpcb/HuangTag_Gerber.zip) 以及 [配套 BOM 和贴片坐标](PCB/jlcpcb/)。CR2032 电池和上盖内的压电片需另备。
- 板外形为 29 × 29 × 0.8 mm。现有检查记录包括 [DRC](PCB/kicad/verification/drc.rpt)、[ERC](PCB/kicad/verification/erc.rpt) 和 [生产文件回读](PCB/kicad/verification/fabrication.json)。

## 3D · 外壳打印与修改

- 外壳尺寸为 33.2 × 33.2 × 9 mm。普通 FDM 打印选上表的 3MF，分件 STL 在 [output/FDM](3D/output/FDM/)。
- 光固化打样用完整曲面的 [上盖 STL](3D/output/huang_tag_top_shell.stl) 和 [底壳 STL](3D/output/huang_tag_bottom_shell.stl)。[PCB 占位件](3D/output/huang_tag_pcb_dummy.stl) 仅供试装。
- 修改外形可用 [双实体 STEP](3D/output/HuangTag.step) 或 [参数化源文件](3D/source/)。打印前查看 [装配图](3D/output/assembly_preview.png)、[间隙报告](3D/output/fit_report.json) 和 [打印说明](3D/README.md)。实物松紧、出声效果和射频表现仍需首件验证。
