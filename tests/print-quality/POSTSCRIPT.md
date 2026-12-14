# PostScript 彩色和灰阶打印用例

样本基于打印工坊的公共打印质量用例，增加三个亮度接近的红、绿、蓝色块，避免把同一灰度的不同色相误当成色彩保留。每页同时有两张带浅灰坐标轴和网格的图表、三条细矢量线、6／8／10 pt 小字、灰阶、黑白色块和四边框。混合样本按 A4、Letter 顺序各打印一页。

## 复跑

在离线模拟器里安装待测 APK，通过模拟 USB 抓取完整 PostScript 作业。已确认支持彩色的 HP M153–M154 路线用 `--mode color`，未知彩色能力的 PostScript 路线用 `--mode gray`。每个模式分别用 A4、Letter 和混合样本执行一次。

```powershell
python -B check_ps_color.py ps-color-a4.pdf capture.prn --mode color --ghost 'C:/tools/gswin64c.exe' --output a4-color.json
```

本机使用 Ghostscript WASM 时，可将 `--ghost` 替换为 `--wasm render_ps.cjs`。Node 需能加载 `@jspawn/ghostscript-wasm`。脚本将作业输入 Ghostscript，以 300 dpi 独立解码为 RGB；对本版的 ASCIIHex 和 RunLength 图像数据也核对解压长度与结束字节。退出码 0 表示样本通过，1 表示至少一项质量检查失败。结果 JSON 记录本次 PDF、实际作业摘要和逐页结果。

## PDF/X 离线打样

此工具供开发者检查需要 App 转换的印前文件。它在电脑上按原文档的 CMYK 输出意图分色，再把合成图转换为 300 dpi 的 sRGB 图像 PDF。打印工坊可以把生成的文件当作普通 PDF 打印。工具不会保留可编辑文字、签名、交互表单或独立专色版，不能用于交付印刷母版。

本次使用 Python 3.12、Pillow 12.2.0、pypdf 6.21.0、PyMuPDF 2.0、Node.js 24 和 `@jspawn/ghostscript-wasm` 0.0.2。两个同名的 Python 和 CJS 文件放在同一目录。以下前两行安装电脑端依赖，建议使用独立的测试环境。准备好后，最后一行可断网运行。请只处理可信的测试文件。

```powershell
python -m pip install Pillow==12.2.0 pypdf==6.21.0 PyMuPDF==2.0
npm install --no-save @jspawn/ghostscript-wasm@0.0.2
python -B prepare_pdfx_proof.py source.pdf local-proof.pdf
```

源文件需包含一个带 CMYK 配置文件的 PDF/X 输出意图。输出文件名必须未使用。运行后先核对页数、纸型、颜色、批注和小字。若渲染器报告不支持的内容，请逐页核对差异。较大文档可能超过电脑内存限制。屏幕上的 RGB 样张无法证明打印机能准确还原专色和纸面颜色。

分色工具生成 CMYK 合成图。脚本优先使用图像中的 ICC 配置，缺失时使用源 PDF 的 CMYK 输出配置，以相对色度和黑点补偿转换到 sRGB。这个过程只模拟了颜色外观。打印机最终如何映射墨色仍需核对纸面。

## 放行口径

- 纸型顺序与页数一致，核对四边框及纸面尺寸。
- 彩色模式三个色块保持各自的色相，灰度模式输出相应中性灰。纯白区保持白色，灰阶保有层次。
- 浅灰线、坐标轴、网格和曲线分别核对连续度。小字核对可见字格、笔画和字腔。
- Android USB 提交、Ghostscript 数字解码和真实纸面分别记录。每条出纸路线和固件以对应设备的结果为准。

用 `python -B make_ps_fixtures.py` 可从同目录的公共 `make_fixtures.py` 重新生成三份合成 PDF。
