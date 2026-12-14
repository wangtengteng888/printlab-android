# 兼容性与验证状态

打印工坊根据设备标识和打印机报告的打印格式，选择 APK 内的编码器与机型配置。共享同一种打印格式的设备可以使用同一个编码器。

## 历史实机记录

以下型号在小米 Pad 上使用 0.8.4 默认 APK，通过 USB OTG 打印并确认出纸，现场没有下载驱动。

| 实测型号 | 作业格式 |
| --- | --- |
| HP LaserJet Pro M329 | PCL 5 |
| HP Laser MFP 111nw | URF，经 IPP over USB 提交 |
| HP Color LaserJet M153–M154 | PostScript |

## 离线软件验证口径

0.9.35-rc1 在 9 批测试中回放 3,143 条标识，按品牌和型号键去重后，2,247 / 2,289 款至少一次提交成功，约 98.17%。这是固定目录在模拟环境中的结果，实际兼容性还取决于固件、接口和纸张。HP 111nw 使用单独的 IPP over USB 用例。本版三台 HP 的实机验收待完成。

[逐标识记录](tests/usb-offline/results/catalogue.csv) · [42 款未匹配型号](tests/usb-offline/results/remaining.csv) · [复测步骤](tests/usb-offline/README.md)

测试使用默认 APK，在干净安装、无驱动缓存且断网的 Android 模拟器中回放打印机的 USB 设备标识。通过条件是完成设备识别、确认「使用普通」、本地生成 PDF 打印作业、写入模拟 USB 接口。模拟验证记录覆盖识别和作业发送，实体打印机的接单与出纸另行记录。


## 仅模拟验证的 Epson 机型

下列 15 个设备标识在 0.9.16 默认 APK 中能完成识别、选择「使用普通」、本地生成作业和模拟 USB 提交。验收在清空应用数据、断网的 Android 模拟器中完成，每个用例提交同一份双页 Letter 测试 PDF。接收端核对了 ESC/P-R 作业、纸张几何、页数和色块。**这些记录的验证级别为仅模拟验证，实机接单和出纸待验证。**

| 设备标识 | 验证状态 |
| --- | --- |
| L362 Series | 仅模拟验证 |
| L365 Series | 仅模拟验证 |
| L366 Series | 仅模拟验证 |
| L456 Series | 仅模拟验证 |
| EPSON ME 10 | 仅模拟验证 |
| EPSON ME 32 | 仅模拟验证 |
| EPSON ME 330 | 仅模拟验证 |
| EPSON ME 33 | 仅模拟验证 |
| EPSON STYLUS N10 N11 | 仅模拟验证 |
| PX-045A Series | 仅模拟验证 |
| PX-402A | 仅模拟验证 |
| EPSON STYLUS NX110 | 仅模拟验证 |
| EPSON STYLUS T27 | 仅模拟验证 |
| T12 T22 N11 | 仅模拟验证 |
| XP-100 Series | 仅模拟验证 |

对 L362、L365、L366、L456、PX-045A 和 XP-100 另做了厂商滤镜试验。Epson Linux 滤镜在普通纸、Letter、360 dpi 彩色模式下生成 ESC/P2 作业。打印工坊在上表中的模拟作业使用 ESC/P-R，两项记录分别对应各自的输出协议。

PX-402A 的 Epson 打印规格列出 A6 到 A4 及照片纸，US Letter 条目出现在扫描规格。此型号的模拟 Letter 作业仍需实体纸型验证。 [Epson PX-402A 官方规格](https://www.epson.jp/products/back/hyou/printer/px402a.htm)
