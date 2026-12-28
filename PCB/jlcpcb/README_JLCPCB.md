# Huang-Tag R1.1 嘉立创制板与贴片

**先下首板。** 制板上传 [HuangTag_Gerber.zip](HuangTag_Gerber.zip)。这是 29 mm 单板数据。不要把 KiCad 工程压缩包、坐标表或图片混入 Gerber。先看 [正反面与透视图](gerber_preview.png) 和 [装配复核图](../kicad/verification/assembly_preview.png)。

## 文件配对

| 方案 | BOM | 贴片坐标 | 其余工序 |
|---|---|---|---|
| 顶面贴片，13 颗 | [BOM_JLCPCB.csv](BOM_JLCPCB.csv) | [CPL_JLCPCB.csv](CPL_JLCPCB.csv) | 手焊背面 BT1 的两翼 |
| 双面贴片，14 颗 | [BOM_JLCPCB_BothSides.csv](BOM_JLCPCB_BothSides.csv) | [CPL_JLCPCB_BothSides.csv](CPL_JLCPCB_BothSides.csv) | 核实背面夹具、吸取与方向 |

**两种 SMT 方案都要另备 CR2032 和 PZ1。** 在 `PCB` 目录的 [嘉立创EDA 专业版工程](../HuangTag.eprj2) 搜索 PZ1。它安装在上盖，靠两根引线连接板上 PZ+ 和 PZ−。KiCad 里这两个焊盘分别叫 J1 和 J2。它们与 TP1–TP5 测试点、印制天线部件 NT1 都无需贴片。BT1 中央的 Ø13 mm 接触盘属于 PCB，C1、C2 共用一行料号，数量按位号计。

PZ1 要用 Ø15 mm 的无源压电片，片体厚度上限 0.40 mm。打样可询 [PZT Electronic Ceramic 的 FT-15T-4.5A1](https://www.piezoelements.com/Content/upload/pdf/202114239/Piezoelectric-Element.pdf?rnd=84) 并要求预焊两根细绝缘线。实际采购前核对厂家、极性和焊点高度。见 [接线和试装图](../../code/firmware/ch592f_tag/烧录接线与使用.html#speaker)。

## 下单前先核对三颗料

这里的两份生产 BOM 已按器件参数和封装修正两项。`../kicad/bom.csv` 保留原始输入，**请勿用它导入贴片系统**。

| 位号 | 数据核对 | 生产表选型 |
|---|---|---|
| L1 | 原 [C1046](https://jlcpcb.com/partdetail/Sunlord-SDFL2012S100KTF/C1046) 为 0805、15 mA，封装和额定电流不符 | [C281107](https://jlcpcb.com/partdetail/microgate-MGFL1608F100MTLF/C281107)，MGFL1608F100MT-LF，0603，10 µH，400 mA，550 mΩ |
| D1 | 原 [C8062](https://jlcpcb.com/partdetail/ST_Semtech-ZMM5V6M/C8062) 为 LL-34、5.6 V，不能用作本板的 22 V 钳位 | [C2891786](https://jlcpcb.com/partdetail/YONGYUTAI-BZT52C22/C2891786)，BZT52C22，SOD-123，22 V，500 mW |
| L2 | 保留 [C42427990](https://item.szlcsc.com/44447605.html)，型号 ZENR3015T101M-100uH | 100 µH，3 × 3 × 1.5 mm，额定 210 mA、饱和 230 mA。焊盘按[规格书](https://datasheet.lcsc.com/datasheet/pdf/fdd354a9007292cd6f21133396deaaa2.pdf?productCode=C42427990)做成 0.8 × 2.7 mm，净距 1.5 mm |

**响铃前确认驱动。** 旧文档的 4.7 mH、50% 占空比与这块板不匹配。100 µH 在 3 V、9 µs 下，从零电流起算、忽略电阻的电流增量约 270 mA，已超过标称饱和电流。首板先保持 PA12 低电平，用限流电源和示波器从短脉冲开始，检查电感电流、Q1 漏极峰值及供电跌落，验证限流、关断和最小间歇。不能只限制每次响铃的毫秒数。尚未进行实物波形、音量或续航测试。

## 下单参数与 CAM 检查

1. 选 FR-4、双层板、成品厚度 **0.8 mm**、外层 1 oz、绿色阻焊、白色丝印、普通铣边。电池负极直接接触裸盘，优先选平整沉金。不得为迁就套餐改成 1.6 mm。
2. 检查成品为 **29.0 × 29.0 mm**，四角 R7.4。天线向上，顶面朝眼睛，左边半圆防呆缺口圆心比板中心高 3.5 mm，右侧低 0.5 mm，半径均为 1.25 mm。外形由 6 条直线和 6 段真圆弧组成，防呆口由外形铣出。
3. 核对压缩包中 9 份 RS-274X 图形与 1 份公制 Excellon 文件。除轮廓外，各层图形都以顶面投影为准，**无需手工镜像底层**。

| 文件 | 功能 | 复核要点 |
|---|---|---|
| `HuangTag-F_Cu.gtl`、`HuangTag-B_Cu.gbl` | 双面铜 | GND 覆铜，天线窗口背面无铜，正面只有倒 F 天线 |
| `HuangTag-F_Mask.gts`、`HuangTag-B_Mask.gbs` | 阻焊开窗 | 5 个 Ø1.2 mm ISP 盘和中央负极盘露铜，天线盖油 |
| `HuangTag-F_Paste.gtp`、`HuangTag-B_Paste.gbp` | 钢网 | 正面 64 个开口，EP 分九窗。底面仅两个扣片焊脚，单面贴片不做底面钢网 |
| `HuangTag-F_Silkscreen.gto`、`HuangTag-B_Silkscreen.gbo` | 丝印 | 1 脚圆点、阴极条、PZ 极性、ISP 名称和 NO 5V! |
| `HuangTag-Edge_Cuts.gko` | 闭合外形 | 两处非对称定位口不能削掉 |
| `HuangTag-PTH.drl` | 镀通孔 | 共 33 孔，31 × Ø0.30 mm、2 × Ø0.35 mm，全部为过孔 |

4. U1 的 EP 内有 4 个 Ø0.30 mm 接地孔。背面无阻焊开窗，顶面锡膏窗避开孔心。**下单时请工厂确认盘中孔防吸锡工艺**，优先评估树脂塞孔并盖铜磨平。普通盖油不能保证填孔，若 2 层薄板套餐不支持该工艺，先让工厂确认钢网、过孔处理和首件检查方案。[嘉立创盘中孔工艺说明](https://jlcpcb.com/help/article/via-in-pad-pofv-guide)
5. 确认工厂支持 0.40 mm 间距 QFN、0.8 mm 薄板和所选表面处理。经济型套餐并非所有厚度都支持沉金。若选择标准贴片或双面贴片时单板小于平台尺寸要求，选**由工厂代拼板和加工艺边**，让工厂同步复制贴片坐标并加光学点。不要自行移动原点。分板后清理连接点并量外框，避免拼板残边顶住卡槽。请以[贴片能力表](https://jlcpcb.com/capabilities/pcb-assembly-capabilities)和本地报价页为准。
6. 禁止在天线窗口、电池负极、ISP 焊盘上加订单号、二维码或测试铜皮。保留净空边界，Y ≥ +7.8 mm，按 Gerber 原点即 Y ≥ 22.3 mm。不要自动修掉天线短路臂，NT1 的接地是设计所需。

## 贴片预览的方向与坐标

原点为板外接方框左下角。单位 mm，X 向右、Y 向上，CPL = 以板心为原点的 CAD 坐标各加 14.5。两面坐标均从顶面投影。角度按[嘉立创坐标文件规则](https://jlcpcb.com/help/article/pick-place-file-for-pcb-assembly)逆时针为正。已和 KiCad 导出的 [positions.csv](../kicad/verification/positions.csv) 逐项核对。不同物料库的[零度方向可能不同](https://jlcpcb.com/help/article/pcb-assembly-faqs-part-2)，线上预览以实际焊脚覆盖和极性为准。

| 位号 | X / Y | 角度 | 预览中必须看到 |
|---|---|---|---|
| U1 | 14.50 / 19.90 | 270° | 顶面左上 1 脚圆点，1–7 沿左侧向下，EP 在中间 |
| Y1 | 19.78 / 19.75 | 270° | 左上 1、右下 3 为晶振信号，左下 2、右上 4 接地 |
| Q1 | 25.30 / 11.70 | 180° | 左上 G、左下 S，右侧单脚 D |
| D1 | 25.28 / 7.90 | 180° | 阴极色环向右，对 K 标志并连接 PZ+ |
| L2 | 24.70 / 16.10 | 90° | 两个端子左右排列，长焊盘竖向，左接 PZ+、右接 VBAT |
| BT1 | 14.50 / 11.30 | Bottom 0° | 翻到背面看，左边短脚、右边开叉长脚，短盘 3 × 3.5，长盘 3 × 5，中心距 22.9 |

扣片按 [MY-2032-16 机械图](https://datasheet.lcsc.com/datasheet/pdf/c1b7d36663d5572c4b087c1d9eb43d0f.pdf?productCode=C2902340)布置。机械输入中两翼是对称占位。实板采用厂商不对称焊盘，板心对应位置保持不变。向代工厂索取首件位号极性确认图，核对后再放行。

## 收板与试装

- 裸板先查电源无短路，U1.3 与 U1.22 直通，U1.29 连中央负极和 TP_GND。未装 C6 时天线侧对地直通，芯片侧与天线侧应断开。C6 贴 0 Ω 后，ANT 对地测到直流通路符合倒 F 结构。
- **禁止 5 V 接 TP_3V3。** 它直连电池正极，无充电保护或稳压器。外供测试先取出一次电池。USB 首烧时使用限流稳压 3.3 V 电源、共地，先在断电状态下将 BOOT 暂接 GND。TP_UDM 接 USB D−，TP_UDP 接 USB D+，断开 USB VBUS。背面朝眼睛、天线向上，左列从上至下是 UDM、UDP、BOOT，右列为 3V3、GND。
- 中央 Ø13 mm 盘保持平整无锡，CR2032 正极朝外接扣片。先检查扣片无翘起，再试装底盖。CAD 按 3.9 mm 高度留 0.10 mm 间隙，若扣片达到 3.95 mm，未计焊料时只剩 0.05 mm。用首件核对实际打印收缩、板厚、扣片和焊点高度。
- 压电片装在上盖，细线从音腔导线槽引出后焊到 J1/PZ+ 与 J2/PZ−。保持 Ø17 mm 音腔投影无凸起元件和锡堆，避开定位筋。装电池、闭壳后测试 32 MHz 启振、USB、待机电流、蜂鸣负载与 2.4 GHz 天线匹配。天线为打样几何，尚未做装机阻抗或射频性能实测。
- 要用 KiCad 编辑时参考[工程和导入说明](../kicad/README.md)。要复查软件结果，可看 [KiCad DRC](../kicad/verification/drc.rpt)、[ERC](../kicad/verification/erc.rpt)、[Gerber 回读](../kicad/verification/fabrication.json)和[装配间隙](../kicad/verification/fit.json)。
