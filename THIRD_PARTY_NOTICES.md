# 第三方声明 · Third-party notices

项目根目录的 MIT 许可适用于打印工坊自有代码。第三方组件及参考资料适用各自的条款。

## PDFBox-Android

USB 打印预览使用 PDFBox-Android 2.0.27.0 读取 PDF 结构、合并可打印批注，并处理旧版 Android 的页面坐标。构建从 Maven Central 获取该组件，将其 Java 类和资源打入 APK。许可与声明随包存放在 `assets/third-party/pdfbox-android/`。[上游源码](https://github.com/TomRoush/PdfBox-Android/tree/v2.0.27.0) · [许可](third-party/pdfbox-android/LICENSE.txt) · [声明](third-party/pdfbox-android/NOTICE.txt)

## 随 APK 构建的 Eclipse Jakarta Mail for Android 组件

应用使用 Maven Central 上的 `com.sun.mail:android-mail:1.6.7` 和 `com.sun.mail:android-activation:1.6.7`。构建保留下列组件随附的版权、许可证与声明，并在对应的 `assets/third-party/` 子目录提供源码入口。源码可按 [Eclipse Public License 2.0](https://www.eclipse.org/legal/epl-2.0/) 取得。

| 组件 | 对应版本源码 |
| --- | --- |
| Android Mail 1.6.7 | [android-mail-1.6.7-sources.jar](https://repo.maven.apache.org/maven2/com/sun/mail/android-mail/1.6.7/android-mail-1.6.7-sources.jar) |
| Android Activation 1.6.7 | [android-activation-1.6.7-sources.jar](https://repo.maven.apache.org/maven2/com/sun/mail/android-activation/1.6.7/android-activation-1.6.7-sources.jar) |

## 机型标识和打印参数的参考资料

Epson 参考机型文件和测试滤镜取自公开的厂商源包。仓库中的 [Epson 机型数据](data/escpr/README.md)收录型号标识、验证过的参数和来源摘要。厂商 PPD 和滤镜作为本地验证输入单独取得，适用源包内的许可和文件声明。 [Epson ESC/P-R 源包与许可说明](https://sources.debian.org/data/main/e/epson-inkjet-printer-escpr/1.7.17-4/debian/copyright)

Foomatic 的公开 IEEE 1284 设备标识用于核对设备报告的厂商、型号和命令集。 [Foomatic 上游许可说明](https://github.com/OpenPrinting/foomatic-db/blob/master/COPYING)
