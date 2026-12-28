# Huang-Tag R1.1 硬件工程

这是一块 CR2032 供电的 CH592F 蓝牙寻物器。物料和板型按 **100 µH NR3015、0.8 mm 双层板、29 mm 外框** 设计。交付状态为首板打样数据，尚未投板、上电或实测射频。

- 下单先看 [嘉立创操作与首件检查](../jlcpcb/README_JLCPCB.md)，制造文件在 [jlcpcb](../jlcpcb/)。
- 编辑使用 [huang_tag.kicad_pro](huang_tag.kicad_pro)，或下载 [完整 KiCad 8 工程包](HuangTag_KiCad8.zip)。同目录的 [原理图](huang_tag.kicad_sch)、[PCB](huang_tag.kicad_pcb)、符号库、封装库和两个库表可一起迁移。
- 直接审阅 [原理图 PDF](verification/schematic.pdf)、[Gerber 三视图](../jlcpcb/gerber_preview.png) 和 [装配预览](verification/assembly_preview.png)。
- `bom.csv` 是用户提供的原始输入。L1、D1 的原料号与规格冲突，已经在生产表和工程中修正。[变更依据](../jlcpcb/README_JLCPCB.md#下单前先核对三颗料)和 L2 脉冲限制请同步给负责固件和采购的人员。

## 嘉立创EDA 专业版打开工程

直接打开 [PCB/HuangTag.eprj2](../HuangTag.eprj2) 即可查看原理图、板图和 PZ1 蜂鸣片。下面的导入步骤仅供单独转换 KiCad 源文件时使用。

1. 将 [HuangTag_KiCad8.zip](HuangTag_KiCad8.zip) 作为工程文件，保留 `HuangTag.pretty`、`HuangTag.kicad_sym`、`fp-lib-table` 和 `sym-lib-table`。已在独立目录解压并用 KiCad 8.0.9 重新检查。
2. 在支持 KiCad 8 的版本中，从开始页导入 KiCad 工程 ZIP。若客户端仅支持较旧版本，选择[格式转换助手](https://prodocs.lceda.cn/cn/import-export/easyeda-pro-format-converter/)，以解压后的同一文件夹为输入，导入转换结果。不同版本兼容范围见[中文说明](https://prodocs.lceda.cn/cn/import-export/import-kicad/)及[英文说明](https://prodocs.lceda.cn/en/import-export/import-kicad/)。
3. 导入后检查板厚、左右缺口、覆铜重算、底面扣片、EP 九窗和自定义天线 NT1。NT1 是带净空的印制铜结构，射频侧与 GND 在此处直流连接。转换器若丢失自定义铜形状或网络连接器，停止使用转换结果制板。生产以本工程已核对的 Gerber 为准。

KiCad 版保留 J1、J2 两个焊盘，它们对应原生工程中 PZ1 的两脚。器件零度焊脚参考 [嘉立创EDA](https://lceda.cn/) / [EasyEDA](https://easyeda.com/) 官方库、[CH592F 数据手册](https://doc.chipmall.com/datasheet/rev_2412260612_wch-jiangsu-qin-heng-ch592f_c98144110.pdf)与器件图纸。项目库由本地生成器按毫米尺寸绘制。

## 复核与坐标来源

| 检验 | 结果文件 |
|---|---|
| KiCad 8.0.9 DRC，含全部走线错误与原理图一致性 | [drc.rpt](verification/drc.rpt) |
| ERC、引脚网表、原生贴片坐标 | [erc.rpt](verification/erc.rpt) · [nets.xml](verification/nets.xml) · [positions.csv](verification/positions.csv) |
| 成品铜网、布线间距、阻焊、钢网、钻孔和压缩包 SHA-256 | [fabrication.json](verification/fabrication.json) |
| 机械碰撞、外壳和板体网格、装配间隙、实际器件坐标 | [cad_sync.txt](verification/cad_sync.txt) · [fit.json](verification/fit.json) |

14 个功能网络和 16 个独立的未接脚均参加检查。成品校验按实际铜多边形和镀孔建图，先证明倒 F 短路臂接地，再在内存中切开 NT1，检查所有功能网无意外互连、无开路。这个测试不会改变生产文件。Gerbonara 1.6.3 对 KiCad 的 Excellon 文件中位于头结束符之后的 G90 给出位置提示。回读的 33 个孔已逐个比对坐标及孔径，归档保留 KiCad 原始钻孔数据。

机械输入来自 [`3D/source/dimensions.json`](../../3D/source/dimensions.json)。放置微调独立保存在生成器的 `CHANGES`，板中心为 (0, 0)，朝天线为 +Y。与最初位置相比，Y1、C4、C6、R1、D1 和 PZ+ 移位，Q1、L2 调整角度。BT1 采用图纸定义的非对称焊翼。原始 CAD 脚本曾对 C6 放宽净空检查，本工程对 C6 同样执行净空要求。音腔 Ø17 mm 内无顶面器件或露铜焊盘，允许阻焊覆盖的平面走线和铺铜。旧 DXF 是机械参考，铣边以导出的真圆弧 GKO 为准。

## 本机复查

在 PowerShell 中进入本目录运行 `./check.ps1`。脚本会复查当前 KiCad 文件、已发布的制板包和贴片表，再执行 [6 项测试](verification/tests.txt)。检查输出写入 `.work/check/`，不重新生成 PCB。不含在交付 ZIP 中的 `.work/` 是本机临时缓存，保留了 KiCad 8 校验工具和 Python 依赖。迁移时无需复制该目录，按下节安装工具即可。不要从临时目录选取生产文件。

## 重新生成

在本目录运行。需要 Python 3.12、[requirements.txt](requirements.txt) 中的依赖、KiCad 8 的命令行工具及其配套的 pcbnew Python 环境。完整重建会覆盖生成的工程、项目库和生产文件，手改版本请另存。KiCad 打开工程无需运行脚本。

```powershell
python -m pip install -r requirements.txt
python -B generate_kicad_and_jlcpcb.py --geometry-only
python -B generate_kicad_and_jlcpcb.py
python -B verify_fabrication.py
python -B -m unittest -v test_fabrication
```

若 KiCad 装在非默认目录，可在当前终端设置 `KICAD_CLI` 与 `KICAD_PYTHON` 两个可执行文件的完整路径。Windows 示例为 `C:\Program Files\KiCad\8.0\bin\kicad-cli.exe` 和同目录的 `python.exe`。

- `generate_kicad_and_jlcpcb.py` 定义器件和布线，执行几何检查，调用 KiCad 生成并回读生产包。仅几何检查不会执行铺铜或导出。
- `generate_kicad_project.py` 创建库、原理图和板文件。`fill_board.py` 由 KiCad 自带的 Python 调用。
- `verify_assembly.py` 将原 CAD 脚本和修正后的尺寸副本置于 `.work/fit`，运行相同的 `python -B 3D/source/generate_cad_and_pcb_sync.py`，不重写原 CAD 文件或外壳输出。
- `verify_fabrication.py` 独立解析发布包，检查 Gerber、Excellon、BOM 和 CPL。`test_fabrication.py` 覆盖成品及五种故障，故障仅加入内存副本或临时 CSV。
