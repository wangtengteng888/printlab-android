package org.localprint.mobile;

/** Sheet and raster geometry for validated 360 dpi photo defaults. */
enum EscprPhotoPaper {
    L("L 型照片纸 · 有边距", 1261, 1800, 42, 42, 1177, 1716),
    L_BORDERLESS("L 型照片纸 · 无边距", 1261, 1800, -36, -42, 1333, 1912),
    FOUR_BY_SIX("4×6 英寸照片纸 · 有边距", 1440, 2160, 42, 42, 1356, 2076);

    final String label;
    final int sheetWidth, sheetHeight, left, top, width, height;

    EscprPhotoPaper(String label, int sheetWidth, int sheetHeight, int left, int top, int width, int height) {
        this.label = label;
        this.sheetWidth = sheetWidth;
        this.sheetHeight = sheetHeight;
        this.left = left;
        this.top = top;
        this.width = width;
        this.height = height;
    }
}
