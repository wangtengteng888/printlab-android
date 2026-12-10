package org.localprint.mobile;

enum QpdlProfile {
    PHASER_6110(false, false), CLP_320(true, false), CLP_360(true, true),
    ML_1610(1, false), ML_2010(2, false), DELL_1110(1, true);

    final boolean banded, pageTrailer;
    final int gdiVersion;
    final boolean dellRuns;

    QpdlProfile(boolean banded, boolean pageTrailer) {
        this.banded = banded;
        this.pageTrailer = pageTrailer;
        this.gdiVersion = 0;
        this.dellRuns = false;
    }

    QpdlProfile(int gdiVersion, boolean dellRuns) {
        this.gdiVersion = gdiVersion;
        this.dellRuns = dellRuns;
        this.banded = false;
        this.pageTrailer = false;
    }

    static QpdlProfile find(String maker, String model, String command) {
        if (command.equals("GDI")) {
            if (maker.equals("SAMSUNG") && model.equals("ML-1610")) return ML_1610;
            if (maker.equals("SAMSUNG") && model.equals("ML-2010")) return ML_2010;
            if (maker.equals("DELL") && model.equals("LASER PRINTER 1110")) return DELL_1110;
        }
        if (!command.equals("SPLC")) return null;
        if (maker.equals("XEROX") && model.equals("PHASER 6110")) return PHASER_6110;
        if (maker.equals("SAMSUNG") && model.equals("CLP-320 SERIES")) return CLP_320;
        if (maker.equals("SAMSUNG") && model.equals("CLP-360 SERIES")) return CLP_360;
        return null;
    }
}
