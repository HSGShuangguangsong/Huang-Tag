# Huang-Tag R1.1 · CH592F 烧录、响铃与无线升级

先用浏览器打开 [烧录接线与使用.html](烧录接线与使用.html)。四个页面分别说明首次烧录、PZ1 装配、手机响铃与无线升级。接线页点击焊盘名可高亮位置。需要把程序带到另一台电脑时，可解压本地生成的 [上手包](dist/HuangTag_R11_Starter_1.4.zip)，从 `00_烧录接线与使用.html` 开始。

| 目的 | 使用的文件 | 用法 |
|---|---|---|
| 查看整板 | [HuangTag.eprj2](../../../PCB/HuangTag.eprj2) | 嘉立创 EDA 专业版打开 `PCB` 目录下的主工程，搜索 PZ1 |
| 第一次烧录或救援 | [HuangTag_R11_USB_1.4.hex](dist/HuangTag_R11_USB_1.4.hex) | WCHISPTool 选 CH592、USB 下载，使用 HEX 原有地址 |
| 安装手机端 | [Huang-Tag.apk](../../Huang-Tag.apk) | Android 8 及以上，测试签名 |
| 已有项目签名固件的标签升级 | [HuangTag_R11_1.4.bin](dist/ota/HuangTag_R11_1.4.bin) | 手机「标签固件升级」选择文件 |
| 让手机联网取包 | [firmware.json](dist/ota/firmware.json) | 与其指定的签名 BIN 放在同一 HTTPS 目录，或用局域网工具 |

当前建议首烧 1.4（含默认 +4 dBm / 低电自动降 0 dBm 发射功率、跨手机 DataFlash 名称同步与清空广播同步、150 ms 防抖落盘）。旧的 `dist/HuangTag_Factory_Merged.hex` 是 1.0 测试基线，`dist/ota/HuangTag_R11_1.1.bin` 是早期已发布的签名包，回归测试使用这两份文件。使用 1.4 首烧后无需再通过蓝牙写入同版。不要把 HEX、APK、WCH 示例的裸 BIN 互换。

## 组装和首次烧录

**先取下 CR2032 并断开所有电源。板上没有 5 V 转 3.3 V 稳压器，3V3 触点直通电池正极。严禁把 USB 的 VBUS 接到板子，也不能同时装电池和外供电。** 使用短的 USB 数据线转接板、独立的限流稳压 3.3 V 电源、弹簧针或临时焊线。普通 USB 转串口线的 TX/RX 不能替代 USB D+/D−。必要时可把接线图与 HEX 交给代烧工厂。

背面金属电池弹片朝向自己，天线空白端向上，`CR2032 + OUT` 在下方。5 个圆焊盘直径 1.2 mm，每列中心距 2.0 mm，两列横向间隔 23.2 mm，右列第一针比左列第一针低 0.4 mm。

| 位置 | 丝印 | 作用 | 接线 |
|---|---|---|---|
| 左上 | UDM / TP3 | PB10 | USB D− |
| 左中 | UDP / TP4 | PB11 | USB D+ |
| 左下 | BOOT / TP5 | PB22 | 断电时临时短接 GND |
| 右上 | 3V3 / TP1 | VBAT | 限流稳压 3.3 V 正极 |
| 右下 | GND / TP2 | 地 | 外部电源负极和 USB GND 共地 |

1. 断电接好上表。检查 3V3 与地无短路，隔离 5 V 线，保持 BOOT 拉低，再上电。
2. 在 [沁恒 WCHISPTool](https://www.wch.cn/downloads/WCHISPTool_Setup_exe.html) 中选 CH592 和 USB 下载。选择代码文件 `HuangTag_R11_USB_1.4.hex`，开启下载校验。保留系统 ISP、PB22 下载入口和应用程序写入自身 CodeFlash 的能力，勿改保护位或另填 BIN 偏移。
3. 工具检测到 USB 设备后，下载并核对成功记录。没有识别时断电重试，检查数据线、USB 极性、共地、引导脚和 32 MHz 晶振。参考 [CH592 评估板说明 §4.3](https://github.com/openwch/ch592/blob/main/EVT/PUB/CH592EVT%20Evaluation%20Board%20Manual.pdf)。开发板的电源电路与本板不同。
4. 校验完成后断开外供和 USB，去掉 BOOT 短接与所有探针。手焊 PZ1 并检查两根引线，再安装电池。
5. BT1 是 [MY-2032-16 弹片](https://jlcpcb.com/partdetail/MYOUNG-MY_203216/C2902340)。从开口平推 CR2032 到中央，有文字和“+”的一面贴着金属弹片，另一面接 PCB 的圆形金色负极。装好电池再合壳。纽扣电池应远离儿童。

## 轻薄发声组件

PZ1 是两线无源压电片，标称 Ø15 mm、厚度不超过 0.40 mm、谐振约 4 kHz。它与电池分居板子两面，适配 29 × 29 × 0.8 mm 板和 33.2 × 33.2 × 9.0 mm 标称外壳。参考了 [华为 Tag 拆解中腔体内的压电陶瓷发声结构](https://www.52audio.com/archives/145546.html)。这里用两根细绝缘引线连接，装配见 [带线 STEP 模型](../../../3D/output/HuangTag_PZ1_D15_Wired.step)。

- 打样候选为 [PZT Electronic Ceramic 的 FT-15T-4.5A1](https://www.piezoelements.com/Content/upload/pdf/202114239/Piezoelectric-Element.pdf?rnd=84)。指定该厂家并索取两根预焊细绝缘引线，按随货图纸复核。该规格的外径为 15 ± 0.1 mm，片厚 0.16 ± 0.03 mm，谐振 4.5 ± 0.5 kHz，最大输入 30 V 峰峰值。工程中的 0.40 mm 表示片体预留空间。合壳后先比较 4000、4500、5000 Hz 的短响，按实际响度微调。
- [上盖 STL](../../../3D/output/huang_tag_top_shell.stl) 的圆槽直径为 15.4 mm。按片体最大外径 15.1 mm 计算，居中时单边约余 0.15 mm，尚未计入打印、粘胶和定位误差。先干装，确认振膜平整、焊点和引线不受挤压，再粘外缘。不可强行压入。
- PZ1 在嘉立创项目中有独立元件、焊盘、装配层和三维参考。工厂 SMT 表不含上盖、压电片和电池。选片时核对外径公差、总厚度、引线焊点高度及允许驱动电压。
- 在上盖圆槽内沿外缘固定，留出中间振动区域和出音孔。引线从右上槽引出。按器件极性把 1 脚接 PZ+（L2 旁的 PZ_SW），2 脚接 PZ−（D1 下的 GND）。旧版图纸中的 J1/J2 对应同一组接线点。焊接时须断电。
- 实装核对 R1.1 电感和钳位二极管。L1 为 10 µH C281107，L2 为 100 µH C42427990，D1 为 22 V C2891786。Pin 28 / PA12 使用 PWM4，经 AO3400A 和升压回路驱动。初始高电平 4 µs，禁止改用 50% 长占空比驱动。首件先测栅极、漏极波形及峰值电流，确认没有进入电感饱和或超出元器件额定值。
- 手机端开始扫描，按编号选中目标标签，点「一键响铃」。三组各 3 声，单声 80 ms，组内静音 90 ms，组间静音 650 ms，标称 2.56 s 后静音。点「停止响铃」或者链路断开都会让固件停止输出。雷达档位独立开启。合壳后通过「调节蜂鸣频率」试听 2500–5500 Hz。

## 无线更新

CH592F 的无线侧是 BLE。手机负责联网，下载后靠近标签传输。没有手机或网关在附近时标签无法直接访问互联网。标签签名密钥与 Android APK 签名是两套独立凭据。

1. 用手机连接指定的真实标签，停止响铃，检查空载电压 2800–3600 mV。更新期间保持屏幕在应用内，避免离开蓝牙范围或取出电池。
2. 在详情页点「标签固件升级 → 检查标签更新」。手机检查板型、长度、SHA-256、两份 P-256 签名、版本号和目标标签，然后由用户确认。也可离线选择本项目的签名 BIN。
3. 局域网方式可运行 [一键开启 WiFi 更新服务](../../android/一键开启WiFi更新服务.bat)，要求安装 Python 3。手机与电脑连接同一可信 Wi-Fi，在标签页面更改地址为窗口显示的 `http://电脑局域网IPv4:8080/firmware.json`。只允许私网或本机直连的 HTTP，公网使用 HTTPS。下载后关闭窗口。若系统询问防火墙访问，只考虑当前受信任的专用网络。
4. 默认 [云端标签清单](https://raw.githubusercontent.com/HSGShuangguangsong/Huang-Tag/main/code/firmware/ch592f_tag/dist/ota/firmware.json) 以已发布版本为准。如果线上版本较旧，可以选择本地签名包或使用局域网工具。以后发布时先上传新 BIN，确认能下载再替换清单，保留旧 BIN 以兼容缓存。使用相对文件名，避免重定向。APK 清单 `update_manifest.json` 只用于更新手机应用。
5. 断连或传输失败时保持供电，等待引导程序返回正常模式。空闲约 40 秒退出，最长约 10 分钟。先核对版本再重试。首次启动没有确认时，下次正常上电优先选择旧的有效程序。没有任何有效槽、升级引导程序需要更新或密钥丢失时，用 USB 首烧文件恢复。没有断点续传。

## 固件实现与兼容范围

| 区域 | 地址范围 | 用途 |
|---|---|---|
| 复位入口 | 0x00000–0x00FFF | 跳到项目引导程序 |
| A | 0x01000–0x0FFFF | 56 KiB 应用，末尾 4 KiB 为签名头及试运行、确认记录 |
| WCH BLE ROM | 0x10000–0x3FFFF | 固定协议栈镜像 |
| B | 0x40000–0x4EFFF | 56 KiB 应用及 4 KiB 记录 |
| 保留 | 0x4F000–0x4FFFF | OTA 不写入 |
| 项目引导程序 | 0x50000–0x6FFFF | 校验、选择应用、维护模式 |

OTA 不写系统 BootLoader、DataFlash、InfoFlash、BLE ROM、复位入口或当前已确认的应用。USB 文件已合并复位入口、签名应用、BLE ROM 和项目引导程序。应用与引导程序独立启动，不能用通用 WCH 示例覆盖本布局。参考 [CH592 芯片手册](https://github.com/openwch/ch592/blob/main/Datasheet/CH592DS1_zh.PDF) 和 [沁恒 SDK](https://github.com/openwch/ch592)。

- 正常广播名称 HuangTag，厂商号 0xFFFF，载荷依次为 HT、版本、标志、电量、mV 小端、1 m 参考 RSSI、短 ID 小端。标准电池 180F/2A19，FF10 下 FF11 蜂鸣、FF12 遥测、FF13 维护触发、FF14 硬件别名读写（`[cat(1B), utf8(0..18B)]` 写入 CH592F DataFlash 并通过 Scan Response `0x16` Service Data 同步给所有手机）。首页默认命令为 `06 03 A0 0F`，即模式 6、3 秒预算、4000 Hz，用户调谐后频率会变化。
- FF13 写入 ASCII `OTA!` 后标签重启为 HuangTag-OTA。维护模式广播 FEE0、厂商帧 HO 与原 MAC 后四字节的小端数据，地址首字节异或 0x02，用于区分系统的 GATT 缓存。手机只连接匹配的设备，结束后还要从原地址 FF12 读回版本。
- FEE1 先写后读。命令为 84 查询、85 提交签名头、81 擦除、80 写入、82 逐片校验、83 提交。地址单位 16 字节，小端，受 MTU 和 Flash 页边界限制。每次读回应答 20 字节，校验指令和地址回显。具体格式见 `BOOT/ht_ota.h` 与 `BOOT/ht_ota.c`。
- 每个发布包包含两个槽各自链接的镜像，每份前面有 128 字节 HTF1 头，包含目标板 HT11、芯片 CH592F、槽地址、长度、版本、ABI、摘要和签名。启动时校验后试运行，应用在服务注册并正常广播或连接后约 1.4 秒确认。验证签名不能替代设备所有权绑定。当前附近兼容客户端仍可发响铃或申请维护模式，产品化前应增加授权机制。

## 修改程序与发布

Windows 下从本目录运行。建议 Python 3.12。第一次构建下载并校验固定版本的 WCH SDK、Mbed TLS 和 RISC-V GCC。也可设 `HT_GCC` 指向兼容的 WCH 编译器。音序在 `APP/buzzer_pwm.c`，广告、调度和静音在 `APP/huang_tag.c`，Gatt 属性在 `APP/huang_tag_profile.c`，参数在 `APP/include/huang_tag_config.h`。

Windows 下改完应用后，直接双击 [一键生成蓝牙升级包.bat](一键生成蓝牙升级包.bat) 即可自动递增版本并生成新的签名 OTA 包（不会覆盖既有首烧文件），也可在命令行运行：

```powershell
python -m pip install -r requirements.txt
python tools/build.py --next-ota
python tests/test_release_version.py
python tests/test_server.py
python tools/serve.py
```

构建器会拒绝用不同内容覆盖同版本 USB/OTA 镜像。日常改完应用直接用 `python tools/build.py --next-ota` 自动升到下一版（序号采用主版本 × 256 + 次版本），无需重烧引导程序。需要新的首烧 USB 镜像时显式指定更高版本，例如 `python tools/build.py --factory 1.5 --ota 1.5`。打包工具要求 USB、OTA、网页下载链接及 APK 清单保持一致，换版本时同步修改指南。

双击入口与命令行二选一。先同步最新已发布的 `dist/ota/`，同一时间只由一台电脑生成新版本。双击后按 Y 启动本机更新服务，按 N 仅生成文件。服务启动时读取一次文件，再次构建后须重启服务。局域网更新无需重新打包 APK。只有准备包含同版本 HEX 的整套上手包时才运行 `python tools/pack_release.py`。升级引导程序本身仍要通过 USB。

**先离线备份签名密钥。** 本机私钥受 Windows 当前账户 DPAPI 保护，存于 `.local`，不在上手包和版本库中。同一台电脑的其他账户或重装系统后可能无法再取用。使用 `python tools/keys.py backup E:\HuangTag-release.pem` 备份到外接介质，在本机提示中设置口令并分开保管。恢复时运行 `python tools/keys.py restore E:\HuangTag-release.pem`，工具会比对已有公钥。不要把私钥或备份放在更新服务器或上传到仓库。已有标签不能通过换公钥继续升级。

## 验证边界

- `python tests/run.py` 使用宿主 C 编译器运行真实协议、签名和蜂鸣代码，模拟 Flash、电压及寄存器接口。可用 `HT_ZIG` 指定 Zig 可执行文件，或 `CC` 指定 GCC。生成的 `.build/bridge` 供 Android 单测发送真实 Kotlin 数据帧。
- 安装可选的 `unicorn==2.1.4` 后运行 `python tests/check_rv32.py`，需要同版本的 USB、OTA 和构建产生的 ELF。校验发布字节并运行 RV32 两槽代码，模拟 BLE/TMOS 外部调用和寄存器。核对 FF11 到 PWM4 的路径以及 FF12 回报。
- `python tests/test_server.py` 仅在本机回环地址检查清单、文件摘要和访问范围。测试不上传数据。
- `python tests/test_kit.py` 会解压上手包、核对内容并运行包内的更新服务。先运行 `python tests/run.py` 生成 C 测试程序。再运行 `python tests/test_kit.py --with-gradle`，让 Android 代码从解压包下载和验证固件，并通过模拟链路把下载的固件交给实际 C 引导程序。该测试要求本机已缓存 Gradle 依赖，覆盖 A、B 两个写入方向及 MTU 23 和 147。
- 尚未在实物上检验 USB 枚举、晶振起振、蜂鸣响度、功耗、天线范围、断电恢复或手机 BLE 时序。请用首板逐项确认，再做批量生产。
