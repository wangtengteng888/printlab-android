package org.localprint.mobile;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

final class UsbPrintLanguage {
    enum Driver { PCL, PCL5, PCLXL, PCL3GUI, PCL3, PCL3GUI6, PCL_LASER, XQX, ZJSTREAM, QPDL, LAVAFLOW, HBPL2, LIDIL, JETREADY, POSTSCRIPT, PDF, ESCP2, ESCPR, PTOUCH, UNKNOWN }

    static int rawPriority(int cls, int sub, int protocol, boolean bulkOut) {
        if (cls != 7 || sub != 1 || !bulkOut) return 0;
        if (protocol == 2) return 2;
        return protocol == 1 ? 1 : 0;
    }

    static String commands(byte[] response, int count) {
        return commands(deviceId(response, count));
    }

    static String deviceId(byte[] response, int count) {
        if (count < 2 || count > response.length) return "";
        int length = (response[0] & 255) * 256 + (response[1] & 255);
        if (length < 2 || length > count) {
            // Some printers misreport the length. Use only complete fields in this transfer.
            length = count;
            while (length > 2 && response[length - 1] != ';') length--;
        }
        return new String(response, 2, length - 2, StandardCharsets.US_ASCII);
    }

    static String commands(String id) { return field(id, "CMD", "COMMAND SET"); }

    private static String field(String id, String shortName, String fullName) {
        for (String field : id.split(";")) {
            String[] pair = field.split(":", 2);
            if (pair.length == 2 && (pair[0].trim().equalsIgnoreCase(shortName)
                    || pair[0].trim().equalsIgnoreCase(fullName)))
                return pair[1].trim().toUpperCase(Locale.ROOT);
        }
        return "";
    }

    static boolean m329(int vendor, int product) { return vendor == 0x03f0 && product == 0xdf2a; }

    private static String modelName(String id) { return field(id, "MDL", "MODEL").replaceAll("\\s+", " "); }

    static Escp2PlainProfile escp2PlainProfile(String id) {
        String model = modelName(id);
        if (!model.isEmpty()) return Escp2PlainProfile.find(model);
        String recovered = unlabelledEpsonModel(id);
        return recovered.startsWith("WF-") && Escp2PlainProfile.find(recovered) == Escp2PlainProfile.PX_1200
                ? Escp2PlainProfile.PX_1200 : null;
    }

    private static String unlabelledEpsonModel(String id) {
        if (!field(id, "MFG", "MANUFACTURER").equals("EPSON") || !field(id, "CLS", "CLASS").equals("PRINTER"))
            return "";
        String description = field(id, "DES", "DESCRIPTION").replaceAll("\\s+", " ");
        if (!description.startsWith("EPSON ")) return "";
        String describedModel = description.substring("EPSON ".length());
        boolean found = false;
        for (String raw : id.split(";")) {
            String part = raw.trim();
            int colon = part.indexOf(':');
            if (colon >= 0) {
                String key = part.substring(0, colon).trim();
                if (key.equalsIgnoreCase("MDL") || key.equalsIgnoreCase("MODEL")) return "";
            } else if (!part.isEmpty()) {
                if (found || !part.replaceAll("\\s+", " ").equalsIgnoreCase(describedModel)) return "";
                found = true;
            }
        }
        return found ? describedModel : "";
    }

    private static EscprModelProfile legacyEscprProfile(String id, String model) {
        return model.isEmpty() ? EscprLegacyModels.find(unlabelledEpsonModel(id), true)
                : EscprLegacyModels.find(model, false);
    }

    static EscprModelProfile escprProfile(String id) {
        String model = modelName(id);
        EscprModelProfile profile = EscprModels.find(model);
        return profile == null ? legacyEscprProfile(id, model) : profile;
    }

    static int pcl3GuiOrigin(String id) {
        String maker = field(id, "MFG", "MANUFACTURER");
        if (!maker.equals("HP") && !maker.equals("HEWLETT-PACKARD")) return 0;
        switch (modelName(id)) {
            case "OFFICEJET PRO 1170C SERIES":
            case "OFFICEJET R60":
            case "OFFICEJET R80":
            case "OFFICEJET T SERIES":
            case "PSC 500": return 25;
            case "OFFICEJET 5105":
            case "OFFICEJET G85":
            case "OFFICEJET G95":
            case "OFFICEJET K60":
            case "OFFICEJET K60XI":
            case "OFFICEJET K80":
            case "OFFICEJET K80XI":
            case "OFFICEJET V40":
            case "OFFICEJET V40XI":
            case "PHOTOSMART P1000":
            case "PHOTOSMART P1100":
            case "PSC 750":
            case "PSC 750XI": return 16;
            case "PSC 900 SERIES":
                String sku = field(id, "SKU", "SKU");
                return sku.equals("PSC 950") || sku.equals("PSC 950XI") ? 16 : 0;
            default: return 0;
        }
    }

    static int pcl3Mode9A4Width(String id) {
        switch (modelName(id)) {
            case "OFFICEJET PRO 1150C": return 2400;
            case "OFFICEJET SERIES 300":
            case "OFFICEJET SERIES 600":
            case "PRINTER/SCANNER/COPIER 300": return 2331;
            default: return 0;
        }
    }

    static Pcl3Gui6Profile pcl3Gui6Profile(String id) {
        return Pcl3Gui6Profile.find(modelName(id));
    }

    static Driver chooseForId(int vendor, int product, String id) {
        String cmd = commands(id);
        Driver existing = choose(vendor, product, cmd);
        if (existing != Driver.UNKNOWN) return existing;
        String maker = field(id, "MFG", "MANUFACTURER");
        String model = modelName(id);
        if ((maker.equals("HP") || maker.equals("HEWLETT-PACKARD")) && cmd.equals("ACL")
                && model.matches("(?:HP )?LASERJET (1022(?:N|NW)?|P2014|P2035)")) return Driver.PCL_LASER;
        if ((maker.equals("HP") || maker.equals("HEWLETT-PACKARD")) && cmd.equals("ACL")
                && model.matches("(?:HP )?LASERJET (M1005|M1120|PROFESSIONAL M1212NF)")) return Driver.XQX;
        if ((maker.equals("HP") || maker.equals("HEWLETT-PACKARD")) && ZjStreamProfile.find(model, cmd) != null)
            return Driver.ZJSTREAM;
        if ((maker.equals("HP") || maker.equals("HEWLETT-PACKARD")) && cmd.equals("LDL,MLC,PML,DYN")
                && model.matches("(OFFICEJET (4100|4200|4300|J3600)|PSC 1200) SERIES")) return Driver.LIDIL;
        if ((maker.equals("HP") || maker.equals("HEWLETT-PACKARD"))
                && ((model.equals("HP COLOR LASERJET 3500") && cmd.equals("PJL,PML,DW-PCL,JR4.0"))
                || (model.equals("HP COLOR LASERJET 3550") && cmd.equals("PJL,PML,DW-PCL,JR4.1")))) return Driver.JETREADY;
        if (QpdlProfile.find(maker, model, cmd) != null) return Driver.QPDL;
        if ((maker.equals("KONICA MINOLTA") && model.matches("MC(1600W|1680MF|1690MF)")
                && cmd.equals("ZJS,PJL,LAVAFLOW"))
                || (maker.equals("OKI DATA CORP") && model.equals("C110") && cmd.equals("GDI"))) return Driver.LAVAFLOW;
        if (maker.equals("FUJI XEROX") && model.equals("DOCUPRINT CM215") && cmd.equals("HBPL")) return Driver.HBPL2;
        if (maker.equals("BROTHER") && cmd.matches("(?:[^,]*,)*\\s*PT-CBP\\s*(?:,.*)?")
                && PtouchProfile.find(model) != null) return Driver.PTOUCH;
        if (pcl3GuiOrigin(id) != 0 && cmd.matches("(?:[^,]*,)*\\s*PCL\\s*(?:,.*)?")) return Driver.PCL3GUI;
        if ((maker.equals("HP") || maker.equals("HEWLETT-PACKARD")) && pcl3Mode9A4Width(id) != 0
                && cmd.matches("(?:[^,]*,)*\\s*PCL\\s*(?:,.*)?")) return Driver.PCL3;
        if ((maker.equals("HP") || maker.equals("HEWLETT-PACKARD")) && pcl3Gui6Profile(id) != null
                && cmd.matches("(?:[^,]*,)*\\s*PCL\\s*(?:,.*)?")) return Driver.PCL3GUI6;
        if (maker.equals("SAMSUNG")
                && model.matches("(M262X 282X|M267X 287X|M283X|M288X|ML-2950|SCX-470X|SCX-472X) SERIES")
                && cmd.matches("(?:[^,]*,)*\\s*PCL ?6\\s*(?:,.*)?")) return Driver.PCLXL;
        if (!maker.equals("EPSON")) return Driver.UNKNOWN;
        boolean escp2 = model.matches("XP-(200|410|205 207) SERIES");
        for (String token : cmd.split(",")) {
            String name = token.trim();
            if (name.equals("ESCPL2")) {
                if (escp2 || escp2PlainProfile(id) != null) return Driver.ESCP2;
                if (EscprModels.supportsEscpl2(model)) return Driver.ESCPR;
            }
            if (name.equals("ESCPR2")
                    && (EscprModels.supportsEscpr2(model) || legacyEscprProfile(id, model) != null)) return Driver.ESCPR;
        }
        return Driver.UNKNOWN;
    }

    static Driver choose(int vendor, int product, String commands) {
        boolean pdf = false, pcl5 = false, pclxl = false;
        for (String s : commands.split(",")) {
            String v = s.trim();
            if (v.matches("((ADOBE )?POSTSCRIPT|PS)( ?(LEVEL ?)?[23])?( EMULATION)?")) return Driver.POSTSCRIPT;
            if (v.equals("PDF") || v.matches("PDF ?[0-9]+(\\.[0-9]+)?")) pdf = true;
            if (v.matches("PCL ?5[EC]?( EMULATION)?")) pcl5 = true;
            if (v.matches("PCL ?XL( EMULATION)?")) pclxl = true;
        }
        if (pdf) return Driver.PDF;
        if (commands.isEmpty() && m329(vendor,product)) return Driver.PCL;
        if (pcl5) return Driver.PCL5;
        if (pclxl) return Driver.PCLXL;
        return Driver.UNKNOWN;
    }

    static PtouchProfile ptouchProfile(String id) { return PtouchProfile.find(modelName(id)); }

    static ZjStreamProfile zjStreamProfile(String id) { return ZjStreamProfile.find(modelName(id), commands(id)); }

    static QpdlProfile qpdlProfile(String id) {
        return QpdlProfile.find(field(id, "MFG", "MANUFACTURER"), modelName(id), commands(id));
    }
}
