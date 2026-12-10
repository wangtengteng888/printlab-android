package org.localprint.mobile;

final class PtouchProfile {
    enum Transfer { RLE, RAW, BIT_IMAGE }

    private static final PtouchProfile PT_18 = pt(16, 180, 18, true);
    private static final PtouchProfile PT_24 = pt(16, 180, 24, true);
    private static final PtouchProfile PT_36 = pt(48, 360, 36, true);
    private static final PtouchProfile PT_PC = new PtouchProfile(Transfer.BIT_IMAGE, 3, 180, 24, true, false);
    private static final PtouchProfile QL_MANUAL = new PtouchProfile(Transfer.RAW, 90, 300, 62, false, true);
    private static final PtouchProfile QL_AUTO = new PtouchProfile(Transfer.RAW, 90, 300, 62, true, false);

    final Transfer transfer;
    final int rowBytes, dpi, tapeMm;
    final boolean autoCut, cutMark;

    private PtouchProfile(Transfer transfer, int rowBytes, int dpi, int tapeMm, boolean autoCut, boolean cutMark) {
        this.transfer = transfer;
        this.rowBytes = rowBytes;
        this.dpi = dpi;
        this.tapeMm = tapeMm;
        this.autoCut = autoCut;
        this.cutMark = cutMark;
    }

    private static PtouchProfile pt(int rowBytes, int dpi, int tapeMm, boolean autoCut) {
        return new PtouchProfile(Transfer.RLE, rowBytes, dpi, tapeMm, autoCut, false);
    }

    static PtouchProfile find(String model) {
        switch (model) {
            case "1500PC": return pt(14, 180, 24, false);
            case "2420PC": return pt(16, 180, 24, false);
            case "1950VP": return pt(14, 180, 18, true);
            case "1960": return pt(12, 180, 18, true);
            case "18R": case "1950": return PT_18;
            case "2300": case "2450DX": case "2500PC": case "2600": case "2610": return PT_24;
            case "550A": return pt(16, 180, 36, true);
            case "3600": case "9200DX": case "9200PC": case "9400": case "9500PC": case "9600": return PT_36;
            case "PC": return PT_PC;
            case "QL-500": return QL_MANUAL;
            case "QL-550": case "QL-650TD": return QL_AUTO;
            default: return null;
        }
    }

    int dots(float mm) { return Math.round(mm * dpi / 25.4f); }
    int feedDots() { return transfer == Transfer.RAW ? 35 : 0; }
    int rows() { return dots(50) - 2 * feedDots(); }

    String description() {
        String limit = transfer == Transfer.BIT_IMAGE ? " · 仅单页 PDF，每行 24 点" : "";
        return "Brother 标签 · 黑白 " + dpi + " dpi · 请装 " + tapeMm + " mm 连续标签带 · 每页一枚 50 mm 标签" + limit;
    }
}
