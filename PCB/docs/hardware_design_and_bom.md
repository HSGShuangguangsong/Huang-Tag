# Huang-Tag R1.2D 超薄主板与装配

[嘉立创 EDA 专业版工程](../HuangTag.eprj2) · [中文原理图](../kicad/verification/schematic_JLCEDA.png) · [商城采购表](../HuangTag_LCSC.csv) · [KiCad 8 原理图](../kicad/verification/schematic.pdf) · [下单指南](../jlcpcb/README_JLCPCB.md) · [配套旋锁外壳](../../3D/README.md)

R1.2D 保留 CH592F、标准 CR2032、Ø15 mm PZ1 和 R1.1 的 USB 及蓝牙升级接口。成品设计外廓为 31.50 × 31.50 × 7.70 mm，圆角 R6.20。以下为首板设计数据。量产前要实测电流、射频、响度、锁盖寿命与电池夹可靠性。

## 本次改版及制板入口

单板保留 R1.1 的芯片引脚和烧录点。U1 位于 (−2.70,+5.40)，Y1 采用 3225 四脚晶体，中心 (+4.86,+4.31)。Y1.1 与射频串联电阻 C6.2 的铜间距为 0.31，阻焊桥 0.26，全板最小阻焊桥 0.15。全板过孔均 ≥ Ø0.60/0.30，最小单边焊环 0.15。单位为 mm。

**首板按现有 BOM 装 C6 的 0 Ω，C10、C11 留空。** R1.2D 将倒 F 天线短路臂 NT1 移至 (+5.10,+7.25)，与馈电臂中心距 1.71 mm，开路折返端延伸至 (−4.15,+10.05)。含馈线近似模型在 40 个 BLE 信道中心的最差 S11 从 R1.2C 的 −2.26 dB 改善到 −6.25 dB。详见[仿真条件、不同长度对比和首板验证](antenna.md)。实际通信距离、效率和手握衰减尚待测量。

- 参考 [WCH 参考电路](https://github.com/openwch/ch592/blob/main/EVT/PUB/CH592SCH.pdf)及[蓝牙电路与布局注意事项](https://github.com/openwch/ch592/blob/main/EVT/PUB/蓝牙芯片的电路及PCB设计的重要注意事项.pdf)。新增 C9 靠近 U1.22 并接地，C5 仍为 1 µF。C6 两侧增加 C10、C11 两个 0402 对地匹配位。首板两处都留空，钢网不开窗，BOM 和 CPL 不下料。装壳后用实物调试匹配，未实测天线阻抗。
- 国内代贴按[四拼下单指南](../jlcpcb/README_JLCPCB.md)使用同目录的 Gerber、BOM、CPL。请比对[整拼预览](../jlcpcb/Panel_2x2/panel_preview.png)和[四拼回读报告](../kicad/verification/panel.json)。需工厂确认薄板支撑、铣边和 U1 中心焊盘过孔防吸锡工艺。

## 先确认蜂鸣片

购买截图中**第二款带红黑线的 [福声 FT-15T-6.0A1-26，C56374388](https://item.szlcsc.com/60749743.html)**。搜索时直接粘贴 C 编号，核对型号末尾的 -26。[立创国际站的同一料号](https://www.lcsc.com/zh-CN/product-detail/C56374388.html)也可核对。上面那款 C48542887 是裸片，缺少预焊的引线。两款请勿混用。

![元件面定位、红黑两线和前壳装配](PZ1_wiring.png)

- **红线**从陶瓷面银电极接到 PZ1.1（PZ+），位于 L2 左侧，板心坐标 (+7.34,+1.24)。该点是脉冲节点 PZ_SW，不能接到 3V3。
- **黑线**从黄铜基片接到 PZ1.2（PZ−），位于 Q1 与 D1 之间，坐标 (+9.75,−5.50)，接 GND。D1 在黑线焊盘下方，其阴极色环向右对准 K。
- PZ1 在两个工程中均为一个两引脚元件。板上两个 1.50 × 1.50 mm 方形金色焊盘只供手焊，不开钢网。**整片装在 H 前壳**，黄铜平面朝出声孔，陶瓷和引线朝 PCB。专业版的 Ø15 圆片是库内示意模型，实际弯线与装配上限见[带线 STEP](../../3D/output/HuangTag_PZ1_D15_Wired.step)。采购以型号和 C 编号为准。
- 先取下电池完成 USB 首烧，断开电源。用前壳比对焊点和 35° 引线槽，取出板和圆片，在板面可见时预弯、试长、剪短并手焊两根线。不要直接照模型中心线长度剪线。无胶试合，确认不会夹线，再只给黄铜片外缘薄涂胶，放入前壳台阶。保持中间振膜、出音孔和出线槽通畅。随后放入 PCB，最后装电池、旋锁后盖。见[试装步骤](../../3D/README.md)。
- [福声规格书](https://atta.szlcsc.com/upload/public/pdf/source/20261030/93B251A09BE9722F415373256215AB6A.pdf)给出 30 mm 红黑引线、总片厚 0.20 ±0.05、直径 15 ±0.10、自由电容 15 nF ±30%、自由谐振 6.0 ±0.5 kHz，输入须低于 30 Vpp。装配设计按绝缘外径 ≤0.60、陶瓷面下焊点突出 ≤0.50、焊点半径 ≤0.45、座面误差预算 0.04 核算。**这些装配限值需要量来料**，厂家未保证线外径和焊点尺寸。若超限，先返工或换合格来料，不可强压合壳。
- [引线验证](../../3D/output/piezo_fit.json)按图纸同心度 0.60 保守取全径向偏移，检查电极边界和绝缘。板在最靠前止挡时，线到板面最小 0.075，线到器件最小 0.10125（R1），到壳最小 0.130，两线间最小 0.1971。上述数值来自几何模型，未包含全部成形、胶层与打印误差。

## 采购与贴装

2026-12-28 北京时间 21:37:35 至 21:37:38 逐项核对了 14 个立创编号和对应厂家型号，商城页面均显示有货。PZ1 当时显示可售 5 片，5 片为一个销售单位。**5 片只够一拼四台，余一片备用。先确认带线款有货，两拼八台需至少八片。** 商城及贴片库存独立变化。[核对快照](../kicad/verification/parts.json)记录时间、商城参数、规格书页码和文件指纹。totalStockNumber 是当时可售件数，和 SMT 料库分开统计，未锁库存。

[HuangTag_LCSC.csv](../HuangTag_LCSC.csv) 是全套散料采购清单，每台共 18 件，含 16 颗正面器件、背面 BT1 和外接 PZ1。五板数量按商城销售单位向上取整，未加损耗。若选择代贴，只补买未贴装物料和每台一枚标准 CR2032，避免重复采购。**贴片上传专用 [BOM 与 CPL](../jlcpcb/README_JLCPCB.md)**。NT1、五个测试焊盘和 PCB 电池负极触点都是板上铜结构，单独购买的电池、胶和打印件另计。

单位均为 mm。板载件限高按器件上限，另计 0.10 焊料。PZ1 只列片厚，走线另验。垂直余量按元件面 Z=5.40 到内顶 Z=7.10 计算。最近壳距是三维包络到壳体的最短距离，含音腔环和筋位。BT1 单独向后盖内底计算。位置按名义装配，表中没有扣除壳体打印误差。

| 位号 | 厂商型号及图纸 | 封装与规格 | 立创编号 | 限高 | 垂直余量 | 最近壳距 |
|---|---|---|---|---:|---:|---:|
| U1 | [CH592F](https://atta.szlcsc.com/upload/public/pdf/source/20261214/D1A66E945D59A053D3A269E745D2E8AC.pdf) | QFN-28(4x4)，BLE 5.4 RISC-V MCU，512 KB Flash，内置 DC-DC / USB ISP | [C39831287](https://item.szlcsc.com/41555136.html) | 0.80 | 0.80 | 0.3738 |
| Y1 | [XTM32032000JT00351006](https://atta.szlcsc.com/upload/public/pdf/source/20250915/88540FAA2C23A826F884550317606482.pdf) | SMD3225-4P，32 MHz，12 pF，常温 ±10 ppm，ESR ≤30 Ω，温稳按商城 ±30 ppm | [C37635387](https://item.szlcsc.com/39361319.html) | 0.80 | 0.80 | 0.4028 |
| L1 | [MGFL1608F100MT-LF](https://atta.szlcsc.com/upload/public/pdf/source/20181108/C281110_7C95BC468F539A9AC0023224EE202377.pdf) | 0603，10 µH，400 mA，DCR ≤ 0.55 Ω 降压功率电感 | [C281107](https://item.szlcsc.com/267440.html) | 0.95 | 0.65 | 0.6500 |
| L2 | [FNR3012S101MT](https://atta.szlcsc.com/upload/public/pdf/source/20190327/C167925_9EFF0AABC4CA629C2CC95961DBF7D39D.pdf) | SMD,3x3mm，100 µH，±20%，Isat 典型 230 mA，3.0×3.0×1.2 mm 磁胶屏蔽电感 | [C167741](https://item.szlcsc.com/179124.html) | 1.20 | 0.40 | 0.4000 |
| Q1 | [AO3400A](https://www.aosmd.com/sites/default/files/res/package/SOT23.pdf) | SOT-23，30 V，5.7 A（VGS=10 V），48 mΩ@2.5 V N 沟道 MOSFET | [C20917](https://item.szlcsc.com/21629.html) | 1.25 | 0.35 | 0.3500 |
| D1 | [BZT52C22](https://atta.szlcsc.com/upload/public/pdf/source/20210901/8FC2376A01E96D0346FF8B134DC7A446.pdf) | SOD-123，22 V，500 mW 稳压钳位二极管 | [C2891786](https://item.szlcsc.com/3119705.html) | 1.25 | 0.35 | 0.3500 |
| R1 | [0402WGF1003TCE](https://atta.szlcsc.com/upload/public/pdf/source/20200306/C422600_1E6D84923E4A46A82E41ADD87F860B5C.pdf) | 0402，100 kΩ，±1% 贴片电阻 | [C25741](https://item.szlcsc.com/26484.html) | 0.40 | 1.20 | 0.5139 |
| C1、C2、C7、C8 | [GRM187R60J226ME15D](https://atta.szlcsc.com/upload/public/pdf/source/20221018/AE33A061041C91F623F47E5EC66E292D.pdf) | 0603，22 µF，6.3 V，X5R 薄型 0603 储能电容（4 颗共 88 µF） | [C710887](https://item.szlcsc.com/749159.html) | 0.80 | 0.80 | 0.8000 |
| C3 | [CL05A475MP5NRNC](https://mm.digikey.com/Volume0/opasdata/d220001/medias/docus/863/CL05A475MP5NRNC_Spec.pdf) | 0402，4.7 µF，10 V，X5R DC-DC 输出滤波电容 | [C23733](https://item.szlcsc.com/24469.html) | 0.65 | 0.95 | 0.9500 |
| C4、C5 | [CL05A105KA5NQNC](https://media.digikey.com/pdf/Data%20Sheets/Samsung%20PDFs/CL05A105KA5NQNC.pdf) | 0402，1 µF，25 V，X5R VINTA / VIO33 退耦电容 | [C52923](https://item.szlcsc.com/53938.html) | 0.60 | 1.00 | 1.0000 |
| C6 | [0402WGF0000TCE](https://atta.szlcsc.com/upload/public/pdf/source/20200306/C422600_1E6D84923E4A46A82E41ADD87F860B5C.pdf) | 0402，0 Ω 天线串联跳线电阻 | [C17168](https://item.szlcsc.com/17853.html) | 0.40 | 1.20 | 1.2000 |
| C9 | [CL05B104KO5NNNC](https://atta.szlcsc.com/upload/public/pdf/source/20160218/1457707763339.pdf) | 0402，100 nF，16 V，X7R，±10%，U1.22 VDCIA 本地退耦 | [C1525](https://item.szlcsc.com/1877.html) | 0.55 | 1.05 | 1.0500 |
| BT1 | [MY-2032-16](https://atta.szlcsc.com/upload/public/pdf/source/20210930/D6634C49589B241C532A0F2526DF284C.pdf) | CR2032 背面超薄金属电池扣片（标称 3.75 mm，上限 3.95 mm） | [C2902340](https://item.szlcsc.com/3154547.html) | 3.95 | 0.15 | 0.1500 |
| PZ1 | [FT-15T-6.0A1-26](https://atta.szlcsc.com/upload/public/pdf/source/20261030/93B251A09BE9722F415373256215AB6A.pdf) | Ø15 mm 带线无源压电陶瓷蜂鸣片（片厚 0.20±0.05 mm，自由谐振 6.0±0.5 kHz，装配验收线径≤0.60 mm） | [C56374388](https://item.szlcsc.com/60749743.html) | 0.25 | 至板面 0.75 | 座面贴合 |

- C4、C5 均用三星 CL05A105KA5NQNC。第 7 位厚度码对应 0.50 ± 0.10，按上限 0.60 校验。C5 在 VIO33 与 GND 之间，C4 在 VINTA 与 GND 之间。两种贴片表均使用相同配置。
- C1、C2、C7、C8 在 VBAT 与 GND 间并联。村田 GRM187R60J226ME15D 厚度 0.70 ± 0.10，标称总计 88 µF。四颗方案兼顾可用面积和容量。直流偏压、温度和公差会改变有效容量，未实测漏电和蜂鸣时的压降。应测整板待机电流，并在新电池与低电量下分别记录 VBAT 波形。
- L2 按长江微电 FNR3012S 第 2 页图 2 制作，外形 3.0 ± 0.2，两个 0.80 × 2.70 焊盘中心距 2.30，净距 1.50。第 5 页 101MT 行列出 Isat 0.21 / 0.23 A，商城标称 230 mA，Irms 典型 290 mA，DCR 最大 3.718 Ω。厂家表头将首个电流列标为 Max，不能把 210 mA 写成全温保证下限。按现有 4 µs 脉宽，用 I≈V·t/L 估算，3.0 V、100 µH 时约 120 mA，3.3 V、80 µH 时约 165 mA。该估算假设每周期从零起流，首板要量电感峰流、退磁、Q1 漏极过冲和实际脉宽。禁止直接改成长占空比连续驱动。
- BT1 保留 MY-2032-16。图纸高度 3.75 ± 0.20，扣片厚度标称 0.25。扣脚中心距 22.90，左右焊盘分别为 3 × 5 和 3 × 3.5，按元件面透视。对比[美阳 MY-2032-12，C964833](https://atta.szlcsc.com/upload/public/pdf/source/20201218/C964833_8D2DD5FC6B310B5B4EFEF4B683694189.pdf)，外高 3.60，内高标注 3.30，按图纸通用公差下限为 3.10。该扣片更宽、焊盘不同，对 3.20 厚电池的插拔力缺少实测依据。当前方案优先保留装配余量。
- BT1 下方中心 Ø13 为电池负极触点。CR2032 是 Ø20 × 3.20 一次电池，禁止充电。金属扣片为正极，两侧焊脚相通。
- Q1 按 [AOS 的 AO3400A 电气规格](https://www.aosmd.com/sites/default/files/res/datasheets/AO3400A.pdf)和封装图核对，G、S、D 依次为 1、2、3 脚。D1 为永裕泰 BZT52C22，商城编号 C2891786。厂家推荐焊盘 0.80 × 1.00、中心距 3.24，本板留手焊余量，采用 1.00 × 1.20、中心距 3.30。平台提示同名替代料时要复核电气、封装、高度和方向。

## 主板与 Z 向堆叠

以电池盖外平面为 Z=0，朝 H 面为正。PCB 中心为 XY 原点，从元件面看天线朝 +Y。FR-4 两层，28 × 28，板角 R7.20，异形边两定位缺口 R0.85，中心分别在 (−14,+3.5) 和 (+14,−0.5)。机械基准统一来自 [dimensions.json](../../3D/source/dimensions.json)。

| 结构 | Z 范围或位置 mm | 装配关系 |
|---|---|---|
| 后盖平面 | 0–0.60 | 箭头和防滑纹凹入 0.10 |
| 扣片最大包络含焊料 | 0.75–4.80 | 3.95 + 0.10，名义板位到内底余 0.15 |
| CR2032 | 1.60–4.80 | 在扣片内部，正极向外，圆心 (0,−3.20) |
| 分型缝、后盖支承面 | 2.50、4.74 | 后盖四个台阶，板背留 0.06 |
| PCB | 4.80–5.40 | 成品厚 0.60，背面五点烧录 |
| 前壳支承面 | 5.46 | 四角肩台与两条支撑筋，板面留 0.06 |
| 顶面元件含焊料 | 5.40–6.75 | Q1、D1 最高，到壳顶余 0.35 |
| 音腔环下缘 | 5.60 | Ø17，距板面 0.20 |
| PZ1 片体 | 6.15–6.40 | 中心 (0,−5.50)，两根线从 35° 槽出线 |
| 有效声腔 | 6.40–7.10 | Ø13.4 × 0.70，名义 98.71827 mm³ |
| 前盖平面 | 7.10–7.70 | 出音孔 (0,−8.001)，喉径 1.00，H 下最薄 0.50 |

夹持间距 0.72。[嘉立创成品板厚公差](https://jlcpcb.com/capabilities/Capab)按小于 1 mm 时 ±0.10 核算，最厚 0.70 的板只余 0.02。板落到后盖止挡时，最高扣片加焊料距内底还剩 0.09。板到前壳止挡时，元件净空可能再减 0.06。打印收缩、板翘、焊料堆积和贴装误差要在实物上量测。薄板装电池时用前壳支承，沿板面推入，避免悬空按压板心。

## 电路、首次烧录和后续升级

- U1.3 VDCID 与 U1.22 VDCIA 同接 VDC_BUS，C3 滤波，C9 在 VDCIA 旁就近去耦，L1 另一端接 U1.4 VSW。U1.5 接 VBAT，U1.20 接 VINTA，U1.29 中央接地盘有 4 个接地过孔。Y1 接 U1.18、19。
- U1.28 PA12/PWM4 驱动 Q1，R1 负责栅极下拉。L2 一端接 VBAT，另一端与 Q1 漏极、D1 阴极和 PZ1.1 共接 PZ_SW。D1 阳极及 PZ1.2 接地。两套工程统一使用 PZ1.1 和 PZ1.2。PZ1 不经过回流焊。引线需照 [STEP](../../3D/output/HuangTag_PZ1_D15_Wired.step) 越过 R1 并避开 Q1 和 D1，装机前检查绝缘。
- U1.21 ANT 经 C6 的 0 Ω 接倒 F 天线。NT1 是天线短路臂到地的设计连接。Y=+7.80 至 +14.00 仅保留天线，背面无铜。电池上沿 Y=+6.80，离净空线 1.00。板厚、天线到边缘距离和外壳均有变化，需在合盖后实测匹配、RSSI 和通信距离。

| 烧录盘 | 板心坐标 mm，元件面透视 | 芯片或电源 | 到电池外圆最近距离 mm |
|---|---|---|---:|
| TP1 / 3V3 | −11.6，+5.8 | VBAT | 4.0821 |
| TP2 / GND | −11.6，+3.8 | GND | 2.9486 |
| TP3 / UDM | +11.6，+6.2 | PB10 / U1.13 / USB D− | 4.3307 |
| TP4 / UDP | +11.6，+4.2 | PB11 / U1.12 / USB D+ | 3.1595 |
| TP5 / BOOT | +11.6，+2.2 | PB22 / U1.17 | 2.1955 |

五个焊盘均为背面 Ø1.20，最靠近天线的焊盘边缘到净空线仍有 1.00。背面朝自己、天线向上时，左列自上而下 UDM、UDP、BOOT，右列 3V3、GND。

1. 取出电池。断电接线，USB 只接 D−、D+、GND，隔离 USB 5 V。TP1 直接连电池正极，只接限流稳压 3.3 V，所有地共接。断电时先把 BOOT 接 GND，再上电。
2. 在 [WCHISPTool](https://www.wch.cn/downloads/WCHISPTool_Setup_exe.html) 中选择 CH592 和 USB，载入完整仓库下的 `code/firmware/ch592f_tag/dist/HuangTag_R11_USB_1.4.hex`，按文件原地址下载并校验。保留系统 ISP、PB22 入口与固件自写能力。单独的硬件包不含程序。
3. 断电并撤去短接和探针，装好压电片再装电池。后续手机联网下载签名升级包，靠近标签通过 BLE 写入。完整仓库的 `code/firmware/ch592f_tag/README.md` 列出升级和恢复步骤。U1 含 EP 的 29 个脚、5 个烧录点与原板网表逐项一致。尚未在 R1.2D 实物上验证首烧和 OTA。

## 首板的响铃验收

板上驱动仍用 PA12/PWM4、100 µH L2 和 22 V D1。固件源码的旧电感注释不适用于本版，元件按本表。当前配置默认 4000 Hz，可调 2500–5500 Hz，导通脉宽 4 µs。声腔计算值 4043.68 Hz 和压电片自由谐振 6000 Hz 是不同的量。当前调节范围只能到达自由谐振公差带的下沿，合盖后的实际声压需实测。

1. 先用限流供电，在 PZ+ 对 PZ− 上确认峰峰值低于 30 V。检查 Q1 漏源峰值留有裕量，测 L2 峰流和退磁。D1 标称 22 V 不能代替过冲实测。
2. 保持脉宽不变，在同一距离、朝向和电池条件下短响，比较 4000、4500、5000、5500 Hz 的声压、供电压降及电流，再选可接受的频率。不要单靠加长导通时间提高音量。
3. 测裸板与合壳的 BLE 距离、待机电流、低电量响铃和 OTA。以上均为待做的实物测试。

## 核查记录

[联合校验 JSON](../kicad/verification/release.json) 包含外观参数、Z 堆叠基准、完整贴片用料与验证快照。

[KiCad DRC](../kicad/verification/drc.rpt) · [ERC](../kicad/verification/erc.rpt) · [生产包回读](../kicad/verification/fabrication.json) · [嘉立创专业版复开](../kicad/verification/easyeda.json) · [装配间隙](../kicad/verification/fit.json) · [转动干涉检查](../../3D/output/lock_report.json)

嘉立创专业版 4.1.126 复开同哈希副本后，原理图错误和警告均为 0，严格 PCB DRC 为 0，飞线为 0。已按真实库名核对 13 种板载料，未禁用标准化检查。共 26 个板图对象，含 18 个采购位号、C10 与 C11 两个空贴位、5 个烧录点和 NT1。[三维复核](../kicad/verification/model_fit.json)检查了 U1 方向、D1 色环和落脚、BT1 扣脚与 PZ1 座面。三维库模型用于定位，限高按图纸和焊料余量核算。
