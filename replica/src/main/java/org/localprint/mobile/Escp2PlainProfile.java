package org.localprint.mobile;

/** Fixed monochrome plain-paper modes verified against the named models. */
enum Escp2PlainProfile {
    L210(180, 180, 180, 2880, 0x10),
    OFFICE(120, 128, 360, 5760, 0x11),
    PHOTO_900(120, 48, 360, 2880, 0x12),
    COMPACT(120, 90, 360, 5760, 0x10),
    STYLUS_S21(120, 90, 360, 5760, 0x10),
    ARTISAN_50(90, 90, 90, 5760, 0x33, -90),
    EP_302(180, 180, 180, 5760, 0x31, -180),
    B42WD(120, 128, 360, 5760, 0x11, -384),
    PX_1200(120, 128, 360, 5760, 0x11, -384),
    L_355_550_555(180, 180, 0x11, -358, 198, 0x21, -1),
    WF_2010(180, 180, 0x11, -358, 198, 0x21, 0),
    ME_10_100(120, 90, 0x10, -267, 138, 0x23, 1),
    XP_30_102(120, 127, 0x11, -381, 216, 0x21, 1),
    PX_105(180, 180, 360, 1440, 0x11, -358, 198, 0x21, 0, 4),
    PX_K701_751F(150, 152, 600, 600, 0x11, -604, -67, 0x52, -1, 4),
    CX5400(180, 180, 180, 2880, 0x10);

    final int verticalDpi, bandRows, positionDpi, unitBase, dotSize, topTicks;
    final int sheetBottomExtension, mediaMode, secondaryInk, packetPaddingFrames;

    Escp2PlainProfile(int verticalDpi, int bandRows, int positionDpi, int unitBase, int dotSize) {
        this(verticalDpi, bandRows, positionDpi, unitBase, dotSize, 0);
    }

    Escp2PlainProfile(int verticalDpi, int bandRows, int positionDpi, int unitBase, int dotSize, int topTicks) {
        this(verticalDpi, bandRows, positionDpi, unitBase, dotSize, topTicks, 0, 0, -1, 0);
    }

    Escp2PlainProfile(int verticalDpi, int bandRows, int dotSize, int topTicks,
                      int sheetBottomExtension, int mediaMode, int secondaryInk) {
        this(verticalDpi, bandRows, 360, 1440, dotSize, topTicks, sheetBottomExtension, mediaMode, secondaryInk, 2);
    }

    Escp2PlainProfile(int verticalDpi, int bandRows, int positionDpi, int unitBase, int dotSize, int topTicks,
                      int sheetBottomExtension, int mediaMode, int secondaryInk, int packetPaddingFrames) {
        this.verticalDpi = verticalDpi;
        this.bandRows = bandRows;
        this.positionDpi = positionDpi;
        this.unitBase = unitBase;
        this.dotSize = dotSize;
        this.topTicks = topTicks;
        this.sheetBottomExtension = sheetBottomExtension;
        this.mediaMode = mediaMode;
        this.secondaryInk = secondaryInk;
        this.packetPaddingFrames = packetPaddingFrames;
    }

    static Escp2PlainProfile find(String model) {
        switch (model) {
            case "L355 SERIES":
            case "L550 SERIES":
            case "L555 SERIES": return L_355_550_555;
            case "WF-2010 SERIES": return WF_2010;
            case "ME-10 SERIES":
            case "ME-100 SERIES": return ME_10_100;
            case "XP-102 103 SERIES":
            case "XP-30 33 SERIES": return XP_30_102;
            case "PX-105 SERIES": return PX_105;
            case "PX-K701 SERIES":
            case "PX-K751F SERIES": return PX_K701_751F;
            case "L210 SERIES":
            case "L130 SERIES":
            case "L310 SERIES": return L210;
            case "EPSON ME OFFICE 85ND":
            case "EPSON ME OFFICE 82WD":
            case "PX-204":
            case "PX-203":
            case "WORKFORCE 60": return OFFICE;
            case "STYLUS PHOTO 900": return PHOTO_900;
            case "EPSON ME 320":
            case "EPSON STYLUS NX115":
            case "STYLUS NX215":
            case "EPSON STYLUS SX110":
            case "EPSON STYLUS SX115":
            case "EPSON STYLUS TX110":
            case "EPSON STYLUS TX111":
            case "EPSON STYLUS TX112":
            case "EPSON STYLUS TX113":
            case "EPSON STYLUS TX115":
            case "EPSON STYLUS TX117":
            case "EPSON STYLUS TX119":
            case "TX120 NX120":
            case "EPSON STYLUS TX120":
            case "EPSON STYLUS TX121":
            case "NX130 TX130":
            case "EPSON STYLUS TX130":
            case "TX133 TX135":
            case "EPSON STYLUS TX125": return COMPACT;
            case "EPSON STYLUS S21":
            case "EPSON STYLUS T21":
            case "EPSON STYLUS T24":
            case "EPSON STYLUS NX125 NX127":
            case "EPSON STYLUS S22":
            case "EPSON STYLUS SX125":
            case "EPSON STYLUS SX130":
            case "T13_T22E":
            case "EPSON STYLUS T25":
            case "EPSON STYLUS T22": return STYLUS_S21;
            case "ARTISAN 50":
            case "L800":
            case "EPSON STYLUS PHOTO T50":
            case "EPSON STYLUS PHOTO T60":
            case "EPSON STYLUS PHOTO P50": return ARTISAN_50;
            case "EP-302": return EP_302;
            case "EPSON STYLUS OFFICE B42WD": return B42WD;
            case "PX-1200":
            case "WF-7010 SERIES":
            case "WF-7011 SERIES":
            case "WF-7015 SERIES":
            case "WF-7018 SERIES": return PX_1200;
            case "L110 SERIES":
            case "L300 SERIES":
            case "L132 SERIES":
            case "L220 SERIES":
            case "L222 SERIES":
            case "L312 SERIES":
            case "L360 SERIES":
            case "M100 SERIES":
            case "M105 SERIES":
            case "L350 SERIES": return CX5400;
            default: return null;
        }
    }
}
