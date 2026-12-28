# Huang-Tag · 10° 旋锁外壳

**前壳带 H，后盖带箭头。** 两件配套打印。PCB 与蜂鸣片放在前壳，转动后盖时，导线留在原位。外壳接缝不用胶水或螺丝。旧版的直插外壳与这版不通用。

[打开合盖演示](HuangTag_3D.html#lock) · [FDM 打印文件](HuangTag_print.3mf) · [双实体 STEP](output/HuangTag.step)

双击本目录的 `HuangTag_3D.html`，点「旋锁演示」。可以拖动进度条，也可以播放开盖动作。「内部」视图中的橙色标出锁耳与滑槽，蓝色标出弹性定位片与凹槽。颜色仅供识别，实际是两个整体零件。浏览器需支持 WebGL 2，静态图保存在 `output`。

## 怎么合盖和开盖

1. **对齐。** 把带 H 的一面朝下放在软垫上，背面朝向自己。找侧壁上的三角标记，将后盖的短线对准三角，同时让较宽的锁耳对准宽槽。此时两件外壳相差约 10°。
2. **放平。** 让四角锁耳同时落入槽口。四边都贴合后再转。若有一角翘起，提起重对，不要硬压。
3. **锁紧。** 扶住前壳，按住后盖防滑纹，沿背面箭头顺时针转约 10°。两条短线连成一条、四边齐平即到位。到止挡后不要继续拧。
4. **换电池。** 保持 H 面朝下，逆时针回转至短线对准三角，再垂直提起后盖。前壳保持平放，防止 PCB 掉出或拉扯引线。不要撬接缝。

## 选择打印件

| 用途 | 文件 | 首件检查 |
| --- | --- | --- |
| 普通 FDM | [已排版的 3MF](HuangTag_print.3mf) 或 [独立 STL](output/FDM/) | `Base` 是带锁耳的后盖，`Cover` 是带 H 的前壳，外表面朝下。 |
| 光固化或外协 | [前壳](output/huang_tag_top_shell.stl) 和 [后盖](output/huang_tag_bottom_shell.stl) | 选有韧性的材料。完整曲面按设备另设朝向和支撑，避免支撑残留在滑槽内。 |
| 编辑和预览 | [STEP](output/HuangTag.step) · [GLB](output/HuangTag.glb) · [正面](output/HuangTag_front.png) · [斜视](output/HuangTag_angle.png) | 外形 33.2 × 33.2 × 9 mm，四角 R8.75，前后壳肩部圆弧分别为 R2.20 和 R2.25。 |

3MF 仅保存几何和摆放。按毫米、100% 比例导入，选择实际机型和材料。FDM 首件建议先用有韧性的 PETG、0.10 mm 层高和已校准的流量。检查 0.8 mm 厚的两片弹舌是否有连续挤出线，锁耳下沿、盲槽上沿及浅刻箭头是否成形。清除毛刺、拉丝或支撑，不要削薄锁耳。优先试打空壳，确认多次开合均顺畅、没有松脱、发白或开裂，再放入电子件。

## 首次装配

- 确认试装成功。断电后装 Ø15 mm 蜂鸣片，固定在前壳圆槽的外缘，避开振膜中央和 Ø1.8 mm 声孔。陶瓷面及引线朝 PCB。导线沿侧槽走到 PZ+ 和 PZ−，留出装配余量，避开四角轨道。两根线仍需焊接，壳体旋锁不代替电连接。
- 让 PCB 元件面朝 H、金属电池夹朝后盖，按左右不对称缺口对准前壳定位筋。电池背面金属夹一侧朝上，装好 CR2032 后检查 PCB 是否平稳。锁耳背面的台阶和前壳内的限位面共同限制板的上下移动。[PCB 占位件](output/huang_tag_pcb_dummy.stl) 仅供试装。
- 这版为可拆样件，未做防水、跌落或儿童防开启验证。请妥善保管纽扣电池，儿童不可接触。若壳体可直接拔开、定位片有裂纹或会自行松脱，先取出电池并停止使用。

## 核验与建模

[装配剖面](output/assembly_preview.png) · [静态间隙](output/fit_report.json) · [旋转检查](output/lock_report.json)

四个锁耳由轴向入口进入盲槽，转动到止挡后由台阶阻挡直接拔出。锁耳名义径向咬合 0.59 mm，轴向活动余量 0.10 mm。两片弹性定位片在转动中让位、在闭合位置回到凹槽。检查采用两套已导出 STL 的 16 个高度和 51 个转角，估算最大径向让位约 0.14 mm。检查只覆盖标称几何，不包含打印误差、材料变形、扭矩或寿命验证。

在 `source` 目录使用 Python 3.12 独立环境重新生成。直接使用成品文件无需安装这些依赖。

```powershell
python -m pip install -r requirements.txt
python generate_cad_and_pcb_sync.py
python verify_lock.py
python render_shell.py --width 1440 --spp 144
python build_viewer.py
python verify_prints.py
```

`shell_model.py` 中的 `SPLIT`、`TURN`、`CORNERS` 和锁槽参数定义新版接缝。沿用 `dimensions.json` 的 PCB、电池、音腔基准，其中旧版止口、分缝、撬口参数不再生效。仅更新 GLB 和离线预览时，可把渲染命令改为 `python render_shell.py --view none`。

[OpenSCAD](source/huang_tag_enclosure.scad) 可单独打开。`part_view="insert"` 显示入槽姿态，`assembled` 显示锁紧姿态，`exploded` 为分解图，`print_plate` 为摆盘。组合预览在接缝处额外留 0.01 mm 以分离网格，实际打印选单件或摆盘。设置 `fdm=true` 选用 FDM 外轮廓。修改时同步维护两份源文件。
