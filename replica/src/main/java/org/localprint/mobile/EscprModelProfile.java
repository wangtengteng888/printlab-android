package org.localprint.mobile;

/** An ESC/P-R mode validated for the specified device IDs. */
final class EscprModelProfile {
    static final EscprModelProfile LETTER_COLOR = new EscprModelProfile(false, true, 360, false, 255);
    final boolean a4, letter, monochrome;
    final int dpi, tray, medium;
    final EscprPhotoPaper photo;

    EscprModelProfile(boolean a4, boolean letter, int dpi, boolean monochrome, int tray) {
        this(a4, letter, dpi, monochrome, tray, null, 0);
    }

    EscprModelProfile(EscprPhotoPaper photo, int medium, int tray) {
        this(false, false, 360, false, tray, photo, medium);
    }

    private EscprModelProfile(boolean a4, boolean letter, int dpi, boolean monochrome, int tray,
                              EscprPhotoPaper photo, int medium) {
        this.a4 = a4;
        this.letter = letter;
        this.dpi = dpi;
        this.monochrome = monochrome;
        this.tray = tray;
        this.photo = photo;
        this.medium = medium;
    }

    String description() {
        if (photo != null) return "Epson ESC/P-R · " + photo.label + " · 彩色单面 · 360 dpi";
        String paper = a4 && letter ? "A4/Letter · 按 PDF 首页纸型" : a4 ? "A4" : "Letter";
        return "Epson ESC/P-R · " + (monochrome ? "灰度" : "彩色") + "单面 · " + dpi + " dpi · " + paper;
    }
}
