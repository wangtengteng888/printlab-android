# Epson 兼容性数据

`escpr-model-name-sources.csv` 将 386 个机型标识关联到 Epson 机型文件的字段和 SHA-256。`escpr-mode-facts.csv` 保存经过软件验证的纸型、分辨率、墨色和纸盒配置。`escpr-legacy-unlabelled-sources.csv` 记录了 50 个由 IEEE 1284 未标记字段识别的旧机型名称来源。

## 复算生成表

在仓库根目录使用 Python 3.10 或更高版本运行以下命令。

```powershell
python tools/regenerate_escpr_catalog.py data/escpr/escpr-model-name-sources.csv data/escpr/escpr-mode-facts.csv replica/src/main/java/org/localprint/mobile/EscprModels.java
```

## 核对厂商型号字段

把 [Epson 1.4.1](https://archive.debian.org/debian/pool/main/e/epson-inkjet-printer-escpr/epson-inkjet-printer-escpr_1.4.1.orig.tar.gz)、[1.4.5](https://old-releases.ubuntu.com/ubuntu/pool/universe/e/epson-inkjet-printer-escpr/epson-inkjet-printer-escpr_1.4.5.orig.tar.gz) 和 [1.7.17](https://deb.debian.org/debian/pool/main/e/epson-inkjet-printer-escpr/epson-inkjet-printer-escpr_1.7.17.orig.tar.gz) 的源包放进本地目录。脚本读取其中的厂商字段并生成对照表。

```powershell
python tools/verify_vendor_name_sources.py replica/src/main/java/org/localprint/mobile/EscprModels.java C:\vendor-sources verified-models.csv
```

将 `verified-models.csv` 与 `escpr-model-name-sources.csv` 比对。`PF-70 SERIES` 和 `PX-S05 SERIES` 是数据表中明示的后缀别名。上游资料的许可见[第三方声明](../../THIRD_PARTY_NOTICES.md)。
