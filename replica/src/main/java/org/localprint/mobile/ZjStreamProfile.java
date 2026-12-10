package org.localprint.mobile;

final class ZjStreamProfile {
    enum Format { MONO_1, MONO_2, CP1025, STRIPED }

    private static final ZjStreamProfile MONO_1 = new ZjStreamProfile(Format.MONO_1, 1, 16);
    private static final ZjStreamProfile MONO_2 = new ZjStreamProfile(Format.MONO_2, 2, 0);
    private static final ZjStreamProfile CP1025 = new ZjStreamProfile(Format.CP1025, 1, 0);
    private static final ZjStreamProfile STRIPED = new ZjStreamProfile(Format.STRIPED, 1, 16);

    final Format format;
    final int horizontalSamples, maxAdaptiveX;

    private ZjStreamProfile(Format format, int horizontalSamples, int maxAdaptiveX) {
        this.format = format;
        this.horizontalSamples = horizontalSamples;
        this.maxAdaptiveX = maxAdaptiveX;
    }

    static ZjStreamProfile find(String model, String command) {
        if (model.startsWith("HP ")) model = model.substring(3);
        switch (model) {
            case "LASERJET M1319": return command.equals("ACL") ? MONO_1 : null;
            case "LASERJET PROFESSIONAL P1606DN": return command.equals("ACL") ? MONO_2 : null;
            case "LASERJET PROFESSIONAL P1102": return command.equals("ZJS,PJL,ACL,HTTP") ? MONO_2 : null;
            case "LASERJET CP1025NW": return command.equals("ZJS,PJL,ACL") ? CP1025 : null;
            case "COLOR LASERJET 1600":
            case "COLOR LASERJET 2600N": return command.equals("ACL") ? STRIPED : null;
            case "COLOR LASERJET CP1215": return command.equals("ZJS,HBS,PJL,ACL,HTTP") ? STRIPED : null;
            default: return null;
        }
    }

    boolean striped() { return format == Format.STRIPED; }
    int width(boolean letter) { return (striped() ? (letter ? 4928 : 4784) : (letter ? 4908 : 4768)) * horizontalSamples; }
    int height(boolean letter) { return striped() ? (letter ? 6440 : 6848) : (letter ? 6408 : 6824); }
    String resolution() { return horizontalSamples == 2 ? "1200×600 dpi" : "600 dpi"; }
}
