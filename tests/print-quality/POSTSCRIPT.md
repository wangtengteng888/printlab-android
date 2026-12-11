# PostScript 彩色和灰阶打印用例

样本基于打印工坊的公共打印质量用例，增加三个亮度接近的红、绿、蓝色块，避免把同一灰度的不同色相误当成色彩保留。每页同时有两张带浅灰坐标轴和网格的图表、三条细矢量线、6／8／10 pt 小字、灰阶、黑白色块和四边框。混合样本按 A4、Letter 顺序各打印一页。

## 复跑

在离线模拟器里安装待测 APK，通过模拟 USB 抓取完整 PostScript 作业。已确认支持彩色的 HP M153–M154 路线用 `--mode color`，未知彩色能力的 PostScript 路线用 `--mode gray`。每个模式分别用 A4、Letter 和混合样本执行一次。

```powershell
python -B check_ps_color.py ps-color-a4.pdf capture.prn --mode color --ghost 'C:/tools/gswin64c.exe' --output a4-color.json
```

本机使用 Ghostscript WASM 时，可将 `--ghost` 替换为 `--wasm render_ps.cjs`。Node 需能加载 `@jspawn/ghostscript-wasm`。脚本将作业输入 Ghostscript，以 300 dpi 独立解码为 RGB；对本版的 ASCIIHex 和 RunLength 图像数据也核对解压长度与结束字节。退出码 0 表示样本通过，1 表示至少一项质量检查失败。结果 JSON 记录本次 PDF、实际作业摘要和逐页结果。

## 放行口径

- 纸型顺序与页数一致，核对四边框及纸面尺寸。
- 彩色模式三个色块保持各自的色相，灰度模式输出相应中性灰。纯白区保持白色，灰阶保有层次。
- 浅灰线、坐标轴、网格和曲线分别核对连续度。小字核对可见字格、笔画和字腔。
- Android USB 提交、Ghostscript 数字解码和真实纸面分别记录。每条出纸路线和固件以对应设备的结果为准。

用 `python -B make_ps_fixtures.py` 可从同目录的公共 `make_fixtures.py` 重新生成三份合成 PDF。
