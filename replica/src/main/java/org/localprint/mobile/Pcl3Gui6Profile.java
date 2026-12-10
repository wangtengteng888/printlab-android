package org.localprint.mobile;

/** Verified Format 6 raster modes. Photosmart 100 uses the photo-paper tray geometry. */
enum Pcl3Gui6Profile {
    RGB_OFFICE(4662, 6639, 4800, 6225, false, true),
    BLACK_OFFICE(4812, 6864, 4950, 6450, false, false),
    RGB_PHOTO(2483, 3300, 2483, 3300, true, true);

    final int a4Width, a4Height, letterWidth, letterHeight;
    final boolean photo, rgb;

    Pcl3Gui6Profile(int a4Width, int a4Height, int letterWidth, int letterHeight, boolean photo, boolean rgb) {
        this.a4Width = a4Width;
        this.a4Height = a4Height;
        this.letterWidth = letterWidth;
        this.letterHeight = letterHeight;
        this.photo = photo;
        this.rgb = rgb;
    }

    static Pcl3Gui6Profile find(String model) {
        switch (model) {
            case "DJ450":
            case "OFFICEJET 7100 SERIES":
            case "OFFICEJET D SERIES":
            case "PHOTOSMART 1115":
            case "PHOTOSMART 1218":
            case "PHOTOSMART 1315":
            case "PSC 2100 SERIES":
            case "PSC 2150 SERIES":
            case "PSC 2170 SERIES":
            case "PSC 2175 SERIES":
                return RGB_OFFICE;
            case "DESKJET 5700":
            case "DESKJET 6500":
            case "OFFICEJET 6100 SERIES":
            case "PHOTOSMART 7260":
            case "PHOTOSMART 7268":
            case "PHOTOSMART 7550":
            case "PHOTOSMART 7660":
            case "PHOTOSMART 7760":
            case "PHOTOSMART 7960":
            case "PHOTOSMART 7800 SERIES":
            case "PHOTOSMART 8000 SERIES":
            case "PHOTOSMART D5060 SERIES":
            case "PSC 1500 SERIES":
            case "PSC 2200 SERIES":
            case "PSC 2300 SERIES":
            case "PSC 2500 SERIES":
                return BLACK_OFFICE;
            case "PHOTOSMART 100":
                return RGB_PHOTO;
            default:
                return null;
        }
    }
}
