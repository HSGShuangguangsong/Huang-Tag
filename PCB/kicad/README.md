# Huang-Tag R1.2D 超薄硬件工程

这是一块 CR2032 供电的 CH592F 蓝牙寻物器。物料和板型按 **100 µH FNR3012S、0.60 mm 双层板、28 mm 外框** 设计。交付状态为首板打样数据，尚未投板、上电或实测射频。

- 下单先看 [嘉立创操作与首件检查](../jlcpcb/README_JLCPCB.md)，制造文件在 [jlcpcb](../jlcpcb/)。
- 编辑使用 [huang_tag.kicad_pro](huang_tag.kicad_pro)，或下载 [完整 KiCad 8 工程包](HuangTag_KiCad8.zip)。同目录的 [原理图](huang_tag.kicad_sch)、[PCB](huang_tag.kicad_pcb)、符号库、封装库和两个库表可一起迁移。
- 直接审阅 [原理图 PDF](verification/schematic.pdf)、[Gerber 三视图](../jlcpcb/gerber_preview.png) 和 [装配预览](verification/assembly_preview.png)。
- [设计 BOM](bom.csv) 与 [商城核查快照](verification/parts.json) 对应当前主板。贴片使用 jlcpcb 目录内配对的 BOM 和 CPL。详见 [用料和机械公差](../docs/hardware_design_and_bom.md)。

## 嘉立创EDA 专业版打开工程

直接打开 [PCB/HuangTag.eprj2](../HuangTag.eprj2) 即可查看原理图、板图和 PZ1 蜂鸣片。下面的导入步骤仅供单独转换 KiCad 源文件时使用。

1. 将 [HuangTag_KiCad8.zip](HuangTag_KiCad8.zip) 作为工程文件，保留 `HuangTag.pretty`、`HuangTag.kicad_sym`、`fp-lib-table` 和 `sym-lib-table`。已在独立目录解压并用 KiCad 8.0.9 重新检查。
2. 在支持 KiCad 8 的版本中，从开始页导入 KiCad 工程 ZIP。若客户端仅支持较旧版本，选择[格式转换助手](https://prodocs.lceda.cn/cn/import-export/easyeda-pro-format-converter/)，以解压后的同一文件夹为输入，导入转换结果。不同版本兼容范围见[中文说明](https://prodocs.lceda.cn/cn/import-export/import-kicad/)及[英文说明](https://prodocs.lceda.cn/en/import-export/import-kicad/)。
3. 导入后检查板厚、左右缺口、覆铜重算、底面扣片、EP 九窗和自定义天线 NT1。NT1 是带净空的印制铜结构，射频侧与 GND 在此处直流连接。转换器若丢失自定义铜形状或网络连接器，停止使用转换结果制板。生产以本工程已核对的 Gerber 为准。

两个工程均用 PZ1 表示 [FT-15T-6.0A1-26](https://item.szlcsc.com/60749743.html)，引脚 1 接 PZ_SW，2 接 GND。[带线 STEP](HuangTag_PZ1_D15_Wired.step) 和 PZ_DISC_15MM_WIRED 封装已包含在工程压缩包。PZ1 保留在设计 BOM，两个方盘不印锡膏，排除在机器贴片坐标以外。详见[接线图](../docs/PZ1_wiring.png)。器件零度焊脚参考 [嘉立创EDA](https://lceda.cn/) / [EasyEDA](https://easyeda.com/) 官方库、[CH592F 数据手册](https://doc.chipmall.com/datasheet/rev_2412260612_wch-jiangsu-qin-heng-ch592f_c98144110.pdf)与器件图纸。项目库由本地生成器按毫米尺寸绘制。

## 复核与坐标来源

在本目录运行 `python -B verify_rf.py` 会复算[天线报告](verification/rf_screen.json)。它使用[归档的 openEMS 输入及端口数据](verification/rf_ports.zip)检查十组网格的金属连通性和 40 个 BLE 信道中心的反射系数，同时核对 R1.2D 走线、关键接地过孔和板厚。详见[模型与首件验证](../docs/antenna.md)。修改天线、地铜、板材、结构或装配后应重新求解。旧波形不能代表改动后的结构。

| 检验 | 结果文件 |
|---|---|
| KiCad 8.0.9 DRC，含全部走线错误与原理图一致性 | [drc.rpt](verification/drc.rpt) |
| ERC、引脚网表、原生贴片坐标 | [erc.rpt](verification/erc.rpt) · [nets.xml](verification/nets.xml) · [positions.csv](verification/positions.csv) |
| 成品铜网、布线间距、阻焊、钢网、钻孔和压缩包 SHA-256 | [fabrication.json](verification/fabrication.json) |
| 机械碰撞、外壳和板体网格、装配间隙、实际器件坐标 | [cad_sync.txt](verification/cad_sync.txt) · [fit.json](verification/fit.json) |

14 个功能网络和 16 个独立的未接脚均参加检查。成品校验按实际铜多边形和镀孔建图，先证明倒 F 短路臂接地，再在内存中切开 NT1，检查所有功能网无意外互连、无开路。这个测试不会改变生产文件。Gerbonara 1.6.3 对 KiCad 的 Excellon 文件中位于头结束符之后的 G90 给出位置提示。回读的 35 个孔已逐个比对坐标及孔径，归档保留 KiCad 原始钻孔数据。

机械输入统一来自 [3D/source/dimensions.json](../../3D/source/dimensions.json)，板心为 (0,0)，+Y 指向天线。C4/C5 同为 1 µF，C1、C2、C7、C8 并联标称 88 µF。Y1 为 3225 的 32 MHz 晶体，最大 ESR 30 Ω。C9 旁路 U1.22，C10、C11 仅留射频匹配焊盘。嘉立创专业版原生工程单独保存，[原生复核记录](verification/easyeda.json)包含原理图、PCB 检查结果和工程哈希。当前复开时原理图 0 错误、0 警告，PCB 0 违规、0 飞线。KiCad 生成器不会更新原生工程，改板后须重新同步复核。

[联合交付数据 release.json](verification/release.json) 汇总安卓显示尺寸、器件和各项检查。完成电气、外壳及专业版检查后，在本目录运行 python -B verify_release.py 比对快照与交付文件。它不代替原生编辑器 DRC 和实体试装。

## 本机复查

在 PowerShell 中进入本目录运行 `./check.ps1`。脚本会复查当前 KiCad 文件、已发布的制板包、贴片表、采购快照及联合校验数据，再执行 [29 项测试](verification/tests.txt)。检查输出写入 `.work/check/`，不重新生成 PCB。不含在交付 ZIP 中的 `.work/` 是本机临时缓存，保留了 KiCad 8 校验工具和 Python 依赖。迁移时无需复制该目录，按下节安装工具即可。不要从临时目录选取生产文件。

## 重新生成

在本目录运行。需要 Python 3.12、[requirements.txt](requirements.txt) 中的依赖、KiCad 8 的命令行工具及其配套的 pcbnew Python 环境。完整重建会覆盖生成的工程、项目库和生产文件，手改版本请另存。KiCad 打开工程无需运行脚本。

```powershell
python -m pip install -r requirements.txt
python -B check_selection.py
python -B generate_kicad_and_jlcpcb.py --geometry-only
python -B generate_kicad_and_jlcpcb.py
python -B verify_fabrication.py
python -B -m unittest -v test_fabrication test_selection
```

若 KiCad 装在非默认目录，可在当前终端设置 `KICAD_CLI` 与 `KICAD_PYTHON` 两个可执行文件的完整路径。Windows 示例为 `C:\Program Files\KiCad\8.0\bin\kicad-cli.exe` 和同目录的 `python.exe`。

- `generate_kicad_and_jlcpcb.py` 定义器件和布线，执行几何检查，调用 KiCad 生成并回读生产包。仅几何检查不会执行铺铜或导出。
- `generate_kicad_project.py` 创建库、原理图和板文件。`fill_board.py` 由 KiCad 自带的 Python 调用。
- `verify_assembly.py` 将当前 CAD 脚本和同一份尺寸数据置于 `.work/fit`，运行相同的 `python -B 3D/source/generate_cad_and_pcb_sync.py`，不重写原 CAD 文件或外壳输出。
- `build_panel.py --build` 从已核验的单板 CAM 和贴片表生成[客供四拼](../jlcpcb/Panel_2x2/)，自动回读。仅复验时运行 `python -B build_panel.py`。它核对每块图形、工艺边、铣槽、孔位、坐标、位号与数量。见[四拼报告](verification/panel.json)。
- `verify_fabrication.py` 独立解析发布包，检查 Gerber、Excellon、BOM 和 CPL。`test_fabrication.py` 覆盖成品、C5 与储能配置、封装、固件引脚及多种故障，故障仅加入内存副本或临时 CSV。

## 采购、装配与复开验证

- [14 种物料选型](verification/parts.json)包含厂商型号、PDF 页码、规格书摘要及 SHA-256。运行 python -B check_selection.py 可离线比较采购表、设计 BOM 与 PZ1 装配尺寸。带 --refresh 会联网重新读取商品页，并在全部检查通过后更新库存及采购 CSV。库存变更后按当次结果复核，图纸有修订时需重新核对尺寸。若商城返回验证页，保留原快照，在浏览器打开商品页核对。
- [29 项回归](verification/tests.txt)覆盖成品铜网、天线和 USB 断短路、C5、错误旋转、旧封装混入、新旧蜂鸣片混用、正负极互换、挤线及贴装误选。Gerbonara 的 G90 语句位置提示保留在日志，35 个镀孔的孔径和位置已逐个核对。
- [KiCad 8 解压复测](verification/kicad_archive.json)针对发布的工程 ZIP。解压到独立目录后对主板运行 kicad-cli pcb drc --all-track-errors --schematic-parity --exit-code-violations 和 kicad-cli sch erc --exit-code-violations，检查库表、20 个文件、焊盘和引线模型。
- 专业版复核使用本地工程副本，分别打开板图和原理图，再读库属性、PCB 全部图元及两份 JLCEDA_PRO 网表，并从板图导出 Gerber 和包含元件的 STEP。verify_native.py 以同名前缀的 .pcb.json、.sch.json、.zip 为输入，默认使用 [R1.1 固件引脚基准](verification/firmware_pins_R11.json)。verify_models.py 输入专业版导出的整板 STEP，检查三维方向和落脚。两者只有带 --publish 才写入正式报告。编辑器原始捕获文件和第三方三维库缓存未随生产包分发。
- 检查电气、机械和专业版报告后运行 python -B verify_release.py --check 校验总表。若主动重建，先重新捕获并验证对应数据，再运行不带 --check 的版本生成新报告。修改后的原生工程要重新保存、复开，不能沿用旧哈希。
- 运行 python -B draw_piezo.py 可从当前板、Gerber 和引线报告重绘中文接线图，需系统已安装微软雅黑、思源黑体或 Noto Sans CJK SC。

## 整套硬件包

运行 `python -B verify_kicad_archive.py` 可在独立目录解压 21 个工程文件，逐个核对后运行 KiCad 8 DRC、原理图一致性检查与 ERC。加 `--publish` 会更新 [解压复测记录](verification/kicad_archive.json)。重建工程时生成器自动执行该检查。

运行 `python -B package_release.py` 可生成 `PCB/HuangTag_R12D.zip`。脚本只收入硬件、配套旋锁壳及其源文件、图纸和验证报告。解压复测涵盖 SHA-256、文档内相对链接、KiCad、Gerber、采购表、29 项测试和离线查看器。全部通过后才替换交付包。[下单说明](../jlcpcb/README_JLCPCB.md)列出了四拼和单板各自的制板包与贴片表，上传时选择一套。
