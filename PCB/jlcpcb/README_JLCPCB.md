# Huang-Tag R1.2B 嘉立创下单指南

[嘉立创 EDA 专业版完整工程](../HuangTag.eprj2) · [Gerber 三视图](gerber_preview.png) · [器件与装配公差](../docs/hardware_design_and_bom.md)

**查看整板**请打开 [HuangTag.eprj2](../HuangTag.eprj2)。专业版原理图第 05 区可以看到 PZ1，板图中搜索 PZ1 可找到两个方盘。制板、代贴选用以下配套文件。

本版为 28 × 28 × 0.60 mm 两层板，配 [7.70 mm 旋锁壳](../../3D/README.md)。先做少量首板。确认薄板支撑、QFN 盘中孔处理和极性预览后再放行。尚未下单、焊接或上电。

## 选择上传文件

制板上传 [HuangTag_Gerber.zip](HuangTag_Gerber.zip)。贴片只选下表中的同一行。两种方案都已统一 C5 和四颗储能电容。[商城采购表](../HuangTag_LCSC.csv)含手焊物料，不能直接上传为 SMT BOM。

| 工艺 | BOM | 坐标文件 | 后续手工装配 |
|---|---|---|---|
| 顶面 15 颗，优先 | [BOM_JLCPCB.csv](BOM_JLCPCB.csv) | [CPL_JLCPCB.csv](CPL_JLCPCB.csv) | BT1、PZ1、电池 |
| 双面 16 颗 | [BOM_JLCPCB_BothSides.csv](BOM_JLCPCB_BothSides.csv) | [CPL_JLCPCB_BothSides.csv](CPL_JLCPCB_BothSides.csv) | PZ1、电池 |

C1/C2/C7/C8 用村田 C710887，0603、22 µF、6.3 V、X5R。C4/C5 同用三星 C52923，1 µF、25 V、0402、X5R。C6 是 C17168 的 0 Ω 跳线。L1 为 C281107，L2 为 **C167741 FNR3012S101MT**，D1 为 **C2891786 22 V SOD-123**。L2 高度上限 1.20 mm。若平台缺料，代换前必须复查电参数、焊盘和高度。PZ1 固定在前壳，手焊两根线。压电片、电池、天线短接 NT1 及烧录盘无需机器贴装。

**单独采购每板一片 [FUET FT-15T-6.0A1-26，C56374388](https://item.szlcsc.com/60749743.html)** 和一枚 CR2032。PZ1 是 30 mm 红黑引线款，贴片库存和商城现货分开核对。专业版全工程 BOM 会列出 PZ1，上传贴片表请用上表对应文件，切勿把 PZ1 作为第 17 颗贴片件。单面方案还需手焊 BT1。元件面天线向上时，PZ+ 在 L2 左边，接红线。PZ− 在 Q1 与 D1 之间，接黑线。见[接线图](../docs/PZ1_wiring.png)。

## 制板与贴片工艺

1. 选双层 FR-4、成品厚度 **0.60 mm**、外层铜 1 oz、白字、常规阻焊，优先沉金。中心电池负极触点要平整。若选择无铅喷锡，先确认触点平整度。不能随套餐加厚到 0.80 或 1.60 mm。见[嘉立创薄板说明](https://jlcpcb.com/resources/pcb-thickness)。
2. 单板外框 28 × 28，圆角 R7.20，普通 CNC 铣边。元件面朝上、天线向上，左缺口 Y=+3.50，右缺口 Y=−0.50，半径均 0.85。确认铣刀能加工直径 1.70 的半圆缺口。优先精密外形公差，分板后去净残边。不要让工艺连接点占用缺口和天线端。
3. 0.60 mm 板需确认印刷和贴片用载具。若单板低于套餐尺寸，由工厂代拼板、添加光学点与工艺边，同步复制单板坐标。不要自行偏移或镜像 CPL。以[贴片工艺能力](https://jlcpcb.com/capabilities/pcb-assembly-capabilities)、[薄板载具说明](https://jlcpcb.com/help/article/pcb-assembly-fixtures)和国内下单页的报价为准。
4. U1 是间距 0.40 mm 的 QFN28，EP 有 4 个 Ø0.30 接地孔。正面钢网分九窗并避开孔心，背面过孔盖油。请工厂确认盘中孔防吸锡处理，先询[树脂塞孔盖铜](https://jlcpcb.com/help/article/via-in-pad-pofv-guide)是否适用于该板层数与厚度。普通盖油不能保证填孔，工艺不可用时先评估防吸锡方案和首件焊接质量。
5. 背面 Ø13 负极盘和五个 Ø1.20 探针盘只开阻焊窗，禁止上锡膏。顶面 PZ+ 和 PZ− 也不开钢网。

| 压缩包中的文件 | 复核内容 |
|---|---|
| HuangTag-F_Cu.gtl、HuangTag-B_Cu.gbl | 双面 GND 铺铜，Y ≥ 7.80 仅正面 IFA，背面无铜 |
| HuangTag-F_Mask.gts、HuangTag-B_Mask.gbs | 最小阻焊桥 0.15 mm，检查电池负极开窗 |
| HuangTag-F_Silkscreen.gto、HuangTag-B_Silkscreen.gbo | 检查 1 脚点、K、PZ+/PZ−、电池极性、NO 5V! 和烧录标记 |
| HuangTag-F_Paste.gtp、HuangTag-B_Paste.gbp | 正面 68 窗，背面仅 2 个扣脚窗，单面贴片不用背面钢网 |
| HuangTag-Edge_Cuts.gko | 单一闭合板框，四圆角和两缺口 |
| HuangTag-PTH.drl | Excellon 镀通孔 33 个，其中 31 × Ø0.30、2 × Ø0.35 mm |

## 贴片预览

CPL 以顶面观察，板外接框左下角为 (0,0)，单位 mm，XY 等于板心坐标加 (14,14)。旋转角已经和 KiCad 导出位置表逐项比较。平台封装库零度可能不同，放行前按焊盘功能核对首件确认图。

| 位号 | X，Y | 层、角度 | 识别方向 |
|---|---|---|---|
| U1 | 14.00，19.40 | Top 270° | 1 脚左上，1 至 7 沿左边向下，EP 居中 |
| Y1 | 19.28，19.25 | Top 270° | 左上 1、右下 3 为晶振信号，左下 2、右上 4 接地 |
| Q1 | 24.80，11.20 | Top 180° | 左上 G、左下 S、右侧单脚 D |
| D1 | 24.78，6.35 | Top 180° | 阴极色环向右，对 K，接 PZ+ |
| L2 | 24.20，15.60 | Top 90° | 长焊盘左右排列，左接 PZ+、右接 VBAT |
| BT1 | 14.00，10.80 | Bottom 0° | 实际翻到背面看，左短脚、右开叉长脚 |

## 收板检查

- 断电查 3V3 对地无短路，U1.3 与 U1.22 直通，U1.29 与电池负极和 TP_GND 连通。C6 装入后 ANT 经倒 F 短路臂对地直通属于设计连接。
- 取出电池再用 3.3 V 限流电源和 USB 数据线首烧。**禁止把 USB 5 V 接到 TP1。** 见[五点接线和首烧](../docs/hardware_design_and_bom.md)。
- 首先测振荡器、空闲电流和响铃时的 VBAT、L2 电流、Q1 漏极峰值。检查 PZ1 两端电压低于 30 Vpp。压电片自由谐振 6.0 ±0.5 kHz，驱动默认为 4 kHz，首板在 4.0 至 5.5 kHz 内测声压。之后检查裸板与合盖状态的 BLE 距离，在合盖状态验证响度和 OTA。空壳、空板、带电池整机分三次试合，不可用旋锁强压变形。
- [KiCad 检查](../kicad/verification/drc.rpt)和[生产包回读](../kicad/verification/fabrication.json)均已通过。专业版 [复开检查](../kicad/verification/easyeda.json)无 PCB DRC 违规、无飞线，原理图错误、警告均为 0。双工程独立铺铜、阻焊与字形处理有差异，板框、孔位、钢网和功能网络复核一致。生产文件整套使用本目录的同版数据。

## 文件复核结果

KiCad 工程包在独立目录解压后通过 DRC、ERC 和原理图一致性检查。[生产 Gerber](HuangTag_Gerber.zip)回读得到 14 条功能网络，最小异网铜间距正面 0.17468 mm、背面 0.20050 mm，最小铜到板边 0.3005 mm。嘉立创专业版导出复核值分别为 0.17468、0.20248 mm。两套文件的板框、孔与钢网几何一致。软件生成的覆铜圆角和字形有差别。生产请使用本目录中同一版压缩包，不要拼取另一个工程的单层文件。

专业版导出的含表层三维板体显示 0.624 mm。下单仍填成品板厚 **0.60 mm**。D1 在本版板心坐标为 (+10.78,−7.65)，CPL 为 (24.78,6.35)。不要混用早期坐标文件。[三维方向检查](../kicad/verification/model_fit.json)已确认阴极标记靠右，U1 的 1 脚圆点在左上。
