# 安卓 USB PDF 打印内容自测

本套用例检查应用写入模拟 USB 的实际 PCL 5 和 PCL XL 字节。准备 Android 离线回放环境、GhostPCL 10.08.0 和带 NumPy、Pillow、PyMuPDF 的 Python 3.12。

## 输入与用法

- `quality-a4.pdf` 是一张 A4。
- `quality-letter.pdf` 是一张 Letter。
- `quality-mixed.pdf` 依次使用 A4 和 Letter。用例检查页数和纸型顺序。
- `make_fixtures.py` 可重新生成三份合成 PDF。复验历史结果使用同版工具和随附文件，并核对 SHA-256。

对 M329 专用 PCL 5 和通用 PCL 5 分别回放三份 PDF。每个用例从干净安装、无驱动缓存、断网开始，经识别、使用普通、本地生成、模拟 USB 提交，保存 `source.pdf`、`setup.json`、`guest-final.json`、`results.jsonl` 和对应 `.prn`。将三组记录放在同一目录下，子目录名分别为 `quality-a4`、`quality-letter`、`quality-mixed`。

```powershell
python -B .\compare_replays.py C:\qa\replay --ghost C:\tools\gpcl6win64.exe --output C:\qa\results
```

只核对一份已有的作业时，运行以下命令。命令退出码 1 表示至少一项检查未达标。

```powershell
python -B .\check_quality.py .\quality-a4.pdf C:\qa\output.prn --ghost C:\tools\gpcl6win64.exe --output C:\qa\a4.json
```

验证 PCL XL 浅灰线修复时，选择 Brother HL-5040 的 PCL XL 路线，传送 `quality-mixed.pdf`，把捕获的作业与该 PDF 一起交给 `check_quality.py`。两页均检查浅灰网格、坐标轴、细线、小字和留白。

## 检查项目

| 对象 | 判定 |
| --- | --- |
| 来源和作业 | 记录的输入 PDF 与合成件逐字节相同，作业哈希、长度和模拟 USB 写入结果匹配 |
| 纸型、页数和四边 | 解码页尺寸和顺序与输入一致，黑框每边墨点覆盖至少 99.5%，左右纸边距差不超过四个 300 dpi 栅格点 |
| RGB 图表 | 每页两张嵌入位图，各四轴和八条网格。轴线墨点覆盖至少 80%，网格最低覆盖率随源灰度调整。最长无墨间隔不超过 12 点。深色曲线沿参考轨迹覆盖至少 95%，最长无墨间隔不超过 8 点 |
| 矢量细线 | 0.20、0.35、0.50 pt 的三条细线，覆盖至少 40%，最长无墨间隔不超过 12 点 |
| 小字 | 6、8、10 pt 检查笔画对比度、可见字位和封闭字腔。至少 95% 的非空字符位置可见，保留至少 60% 的预期字腔，并限制单字位涂黑面积 |
| 灰阶和背景 | 对 10 级灰阶量测墨点密度，32 到 232 各级可区分，白色色块与空白区零墨点 |

测试输出记录原始测量值。小字指标适合检测消失的笔画和被堵住的字腔。纸面验收需接实体机检查墨粉、打印机固件处理、读字和网格可见性。

## 同时检查旋转、裁切和批注

在本目录运行 `python -B check_pdf_marks.py make marks.pdf`。四张 A4 页面都带有偏移的裁切框，旋转角依次为 0°、90°、180°、270°。每页有一个正文黑块、一个可打印批注、一个未勾选打印的批注和一个设为隐藏的可打印批注。

1. 分别通过 M329 PCL、通用 PCL、彩色和灰度 PostScript 打印这份 PDF。记录 Android 版本和实际使用的路线。
2. 用 GhostPCL 或 Ghostscript 把每份捕获的作业解码成四张 300 dpi 的整页 PNG，保留纸边，不做二次缩放。
3. 按页序传入解码图。M329 使用以下命令，通用 PCL 把 `m329` 换成 `generic`，两种 PostScript 都用 `ps`。

```powershell
python -B check_pdf_marks.py check m329 page-01.png page-02.png page-03.png page-04.png
```

脚本按页面角度和路线计算四个采样位置。正文和可打印批注的中心黑点占比均须达到 99%，另外两处须为零。任一页失败返回非零退出码。此用例检查位置和显示条件，不能代替批注文字、色彩或纸面质量检查。
