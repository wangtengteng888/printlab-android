package org.localprint.mobile;

import java.util.HashMap;
import java.util.Map;

/** ESC/P-R models verified against legacy IEEE 1284 records and reference jobs. */
final class EscprLegacyModels {
    private static final Map<String, EscprModelProfile> UNLABELLED = new HashMap<>();
    private static final EscprModelProfile A4_LETTER_360 = new EscprModelProfile(true, true, 360, false, 255);
    private static final EscprModelProfile A4_LETTER_360_MONO = new EscprModelProfile(true, true, 360, true, 255);

    static {
        add(A4_LETTER_360,
                "EPSON STYLUS PHOTO 1430|EPSON STYLUS PHOTO 1500|ARTISAN 1430|ARTISAN 630|ARTISAN 730|" +
                "ARTISAN 837|EPSON STYLUS NX530|EPSON STYLUS PHOTO TX730|WORKFORCE 545|WORKFORCE 645|WORKFORCE 845");
        add(new EscprModelProfile(true, false, 360, false, 255),
                "EPSON STYLUS OFFICE BX535WD|EPSON STYLUS OFFICE BX630FW|EPSON STYLUS OFFICE BX635FWD|EPSON STYLUS OFFICE BX935FWD|" +
                "EPSON ME OFFICE 940FW|EPSON STYLUS NX635|EPSON STYLUS PHOTO PX730|EPSON STYLUS PHOTO PX830|" +
                "EPSON STYLUS SX535WD|WF-7510 SERIES|WF-7511 SERIES|WF-7515 SERIES|WF-7520 SERIES|WF-7521 SERIES|WF-7525 SERIES");
        add(new EscprModelProfile(true, true, 300, false, 255),
                "WP-4010 SERIES|WP-4020 SERIES|WP-4023 SERIES|WP-4090 SERIES|WP-4092 SERIES|WP-4520 SERIES|" +
                "WP-4530 SERIES|WP-4533 SERIES|WP-4540 SERIES|WP-4590 SERIES|WP-4592 SERIES");
        add(new EscprModelProfile(true, false, 300, false, 255),
                "WP-4011 SERIES|WP-4015 SERIES|WP-4025 SERIES|WP-4091 SERIES|WP-4095 SERIES|WP-4511 SERIES|" +
                "WP-4515 SERIES|WP-4521 SERIES|WP-4525 SERIES|WP-4531 SERIES|WP-4535 SERIES|WP-4545 SERIES|WP-4595 SERIES");
    }

    private static void add(EscprModelProfile profile, String names) {
        for (String name : names.split("\\|")) UNLABELLED.put(name, profile);
    }

    static EscprModelProfile find(String name, boolean unlabelled) {
        if (!unlabelled) {
            switch (name) {
                case "PX-M650A SERIES":
                case "PX-M650F SERIES":
                case "L566 SERIES":
                    return A4_LETTER_360;
                case "PX-K150 SERIES":
                    return A4_LETTER_360_MONO;
                case "L362 SERIES":
                case "L365 SERIES":
                case "L366 SERIES":
                case "L456 SERIES":
                case "EPSON ME 10":
                case "EPSON ME 32":
                case "EPSON ME 330":
                case "EPSON ME 33":
                case "EPSON STYLUS N10 N11":
                case "PX-045A SERIES":
                case "PX-402A":
                case "EPSON STYLUS NX110":
                case "EPSON STYLUS T27":
                case "T12 T22 N11":
                case "XP-100 SERIES":
                    return EscprModelProfile.LETTER_COLOR;
                default:
                    break;
            }
        }
        return UNLABELLED.get(name);
    }
}
