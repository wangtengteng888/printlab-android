# 打印工坊 · PrintLab

打印工坊是一款安卓 USB 直连打印助手。用 USB OTG 把手机或平板接到打印机，即可在应用中选择、预览和打印 PDF。默认构建随包提供打印编码器和机型配置，已适配的打印机首次连接即可离线打印，无需下载驱动。

## 0.9.19 PostScript 彩色与细节修复

HP Color LaserJet M153–M154 通过 USB 打印时，现在用 300 dpi、每通道 8 位 RGB 生成 PostScript。其他普通 PostScript 机型使用 300 dpi、8 位灰度。新版保留色彩、浅灰网格和小字细节，并沿用原有的纸张尺寸和 USB 提交流程。

M153–M154 已完成本版彩色 A4 实机验收。断网模拟中，RGB 和灰度的六项质量用例均通过，共核对八页。目录回归覆盖 3,143 条 USB 标识，3,101 条完成模拟提交，42 条未匹配且零写入。 [PostScript 合成用例与验收方法](tests/print-quality/POSTSCRIPT.md)

## 0.9.18 打印质量修复

M329 专用和通用 PCL 5 的 USB 打印过去使用固定黑白阈值，导致部分报告的浅灰网格、坐标轴和小字边缘消失。新版保留细线和字形边缘，并用疏密不同的黑点表现灰阶，沿用 300 dpi 和 A4、Letter 的页面定位。

同一组模拟 USB 用例覆盖 A4、Letter、混合纸型、两种 PCL 5 路线。旧版六项未通过，新版六项均通过。另完成 3,143 条设备标识的断网回归，3,101 条完成模拟提交，42 条未匹配。此版本的 M329 实机纸面待验收。[合成测试页与打印作业核对](tests/print-quality/README.md)

## 0.9.17 打印修复

修复 USB 普通打印中 PCL 5 作业整体偏右、靠近右侧纸边的内容可能被裁切的问题。HP LaserJet Pro M329 的专用配置和通用 PCL 5 路径现在按 PCL 逻辑页宽计算横向居中位置。修复覆盖 A4 和 Letter，两种纸型继续使用各自的页面尺寸。

## 打印第一份 PDF

1. 在支持 USB Host 的 Android 6.0 或更新版本设备上安装应用。可按下方步骤构建调试 APK。
2. 打开「USB 直连打印」，连接打印机并允许 USB 访问。看到「使用普通」时，点一下确认打印方式。
3. 选择 PDF，核对首页预览、页数和目标打印机，再点「打印」。应用显示提交后，可到打印机查看出纸。

设备能否离线打印，与 USB 接口和固件报告的打印格式有关。查看[兼容性与验证状态](COMPATIBILITY.md)，了解实机记录、模拟验证范围和已知纸型限制。

## 从源码构建

在 Windows 上准备 JDK 17、Android SDK Platform 35、Build Tools 35.0.0 和 Platform Tools，并将 JDK 的 bin 目录加入 PATH。在仓库根目录执行：

```powershell
.\replica\build.ps1 -Sdk 'C:\Android\Sdk'
```

调试 APK 生成在 `replica/dist/localprint-debug.apk`。开发机首次构建时会从 Maven Central 获取固定版本的依赖并核对 SHA-256。将开启 USB 调试的 Android 设备接到电脑后，可安装自构建的 APK：

```powershell
& 'C:\Android\Sdk\platform-tools\adb.exe' install '.\replica\dist\localprint-debug.apk'
```

## 权限

USB PDF 打印只需允许应用访问当前打印机，并选取要打印的 PDF。邮件和网络打印入口使用网络权限，局域网 HTTP 打印端点允许明文 HTTP。蓝牙和可选插件安装各有权限。联系人、日历、通话记录及短信权限在选择相应的导入功能时请求。

## 许可

打印工坊的自有代码采用 [MIT License](LICENSE)。依赖和参考资料见[第三方声明](THIRD_PARTY_NOTICES.md)。
