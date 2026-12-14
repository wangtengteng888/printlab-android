# USB 离线打印测试

这里提供三台 HP 的快速用例、跨协议回归和全目录回放。查看 [0.9.35-rc1 测试结果](RESULTS.md) 或 [实机验收表](PAPER.md)。只需要一张测试页时，下载 [A4-detail.pdf](A4-detail.pdf)。

## 在任意电脑上核对记录

在本目录使用 Python 3.11 或更新版本，保持断言开启。以下命令检查每条预期、参考记录、输入 PDF 哈希和型号统计，不启动 Android。

```powershell
python -B verify.py --plan hp-plan
python -B verify.py --plan regression
python -B verify.py --plan plan
```

## 在 Android 上重新运行

在 Windows 上使用 PowerShell 7。按[构建说明](../../README.md)构建默认 APK。另备 Android SDK 的 platform-tools、模拟器、可使用 su 的 API 25 default x86 镜像，以及专用 Python 环境中的 frida 16.5.9 和同版 frida-server-16.5.9-android-x86.xz。运行器会核对压缩包摘要。仓库不包含镜像或这些工具的二进制文件。

仅使用专用测试模拟器。运行器会关闭模拟器网络、卸载其上的 org.localprint.mobile，结束时关闭该模拟器。不要指定日常使用的 AVD。确保 5588、5589、27044 端口空闲。SDK、输出和镜像使用英文路径。在本目录运行以下命令并替换本机工具路径。

```powershell
$apk = (Resolve-Path ../../replica/dist/localprint-debug.apk).Path
$options = @{
  Apk = $apk
  ApkSha256 = (Get-FileHash $apk).Hash.ToLowerInvariant()
  Sdk = $env:ANDROID_HOME
  FridaServerXz = 'D:\QA\frida-server-16.5.9-android-x86.xz'
  LabRoot = 'D:\QA\runs'
}
& ./runner/Run-Suite.ps1 @options -Plan ./regression.json
```

日志首行 Replay folder 会给出新目录。把下方变量改为实际路径。只跑三台 HP 时，运行计划改为 [hp-plan.json](hp-plan.json)，验证参数也改为 hp-plan。

```powershell
$run = 'D:\QA\runs\a4-实际编号'
python -B verify.py --plan regression --run $run --apk $apk
```

要复用刚刚新建的测试环境，保持 PowerShell 会话，使用下列命令重放[全部目录标识](plan.json)。如果首次已经指定了既有环境，沿用其注册目录和名称。不要并发运行同一 AVD。

```powershell
$options.ReuseAvdHome = Join-Path $run 'avd'
$options.ReuseAvdName = (Get-Content "$run/details-urf/setup.json" -Raw | ConvertFrom-Json).avd
& ./runner/Run-Suite.ps1 @options -Plan ./plan.json
$full = 'D:\QA\runs\a4-第二次编号'
python -B verify.py --plan plan --run $full --apk $apk
```

脚本在测试应用进程中模拟 USB 设备、权限回调、能力及传输。每批重新安装并核对 APK，批内逐标识确认“使用普通”。批处理由测试脚本放入 PDF 并调用应用预览逻辑，再点击确认。系统文件选择器、跨应用分享、真实 OTG 信号和纸面需另测。相同内容的作业按哈希在批内复用一份落盘文件，每条保留提交记录。

## 解码图像和核对几何

在 [regression.json](regression.json) 的输出上使用 GhostPCL、Ghostscript、NumPy、Pillow 和 PyMuPDF。也可以安装 Node.js 和 @jspawn/ghostscript-wasm 0.0.2 代替 Ghostscript，省略 --ghost-ps。图像指标见 [PCL 用例](../print-quality/README.md)和 [PostScript 用例](../print-quality/POSTSCRIPT.md)。

```powershell
python -B check_outputs.py $run --ghost-pcl C:\tools\gpcl6win64.exe --ghost-ps C:\tools\gswin64c.exe --output "$run/quality"
& ./geometry/Run-Geometry.ps1 -Sdk $env:ANDROID_HOME
```

几何测试使用 JDK 17 的 Java2D 作为独立对照。若 PDFBox 不在默认构建缓存，追加 -Aar 和已校验的 pdfbox-android-2.0.27.0.aar 路径。测试输出放在 geometry/build。可用 `python -B make_detail.py` 生成不含外部 ICC 配置的网格页。它只有 PDF/X 检测标记，不用于印刷认证。重新生成 PDF 可能改变字节，复测时请使用随仓库提供的版本。

机型测试输入由公开设备标识、现场设备报告的打印参数和测试用合成应答组成。[第三方资料](../../THIRD_PARTY_NOTICES.md)列出参考来源。不同镜像、字体和渲染版本可能引起字节差异，出现差异时请检查输入、逐页解码和纸张参数，保留失败样本。
