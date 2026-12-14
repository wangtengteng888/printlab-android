package org.localprint.mobile;

import java.util.*;
import java.util.regex.*;

final class UsbIppFormat {
    static final String PDF = "application/pdf", PS = "application/postscript";
    static final String URF = "image/urf", PWG = "image/pwg-raster", JPEG = "image/jpeg";
    final String mime, media;
    final int dpi, width, height;
    final boolean rgb;
    final boolean alsoPdf;

    private UsbIppFormat(String mime, String media, int dpi, int width, int height) {
        this(mime, media, dpi, width, height, false);
    }
    private UsbIppFormat(String mime, String media, int dpi, int width, int height, boolean rgb) {
        this(mime, media, dpi, width, height, rgb, false);
    }
    private UsbIppFormat(String mime, String media, int dpi, int width, int height, boolean rgb, boolean alsoPdf) {
        this.mime = mime; this.media = media; this.dpi = dpi; this.width = width; this.height = height;
        this.rgb = rgb;
        this.alsoPdf = alsoPdf;
    }

    static UsbIppFormat pdf() { return new UsbIppFormat(PDF, "", 0, 0, 0); }

    static UsbIppFormat select(UsbIppMessage.Reply r) {
        Set<String> formats = new HashSet<>();
        for (String value : r.values("document-format-supported")) formats.add(value.toLowerCase(Locale.ROOT));
        List<String> defaults = r.values("media-default");
        String media = defaults.isEmpty() ? "" : defaults.get(0);
        UsbIppFormat ordinary = ordinaryUrf(r, formats);
        if (ordinary != null && formats.contains(PDF))
            return new UsbIppFormat(ordinary.mime, ordinary.media, ordinary.dpi,
                    ordinary.width, ordinary.height, ordinary.rgb, true);
        if (ordinary != null) return ordinary;
        if (formats.contains(PDF)) return pdf();
        if (formats.contains(PWG) && r.values("pwg-raster-document-type-supported").contains("sgray_8")) {
            UsbIppFormat f = raster(PWG, media, r.values("pwg-raster-document-resolution-supported"));
            if (f != null) return f;
        }
        if (formats.contains(PS)) return new UsbIppFormat(PS,"",0,0,0);
        return formats.contains(JPEG) ? new UsbIppFormat(JPEG,"",150,0,0) : null;
    }

    private static UsbIppFormat ordinaryUrf(UsbIppMessage.Reply reply, Set<String> formats) {
        List<String> capabilities = new ArrayList<>(reply.values("urf-supported"));
        boolean deviceUrf = false;
        for (String id : reply.values("printer-device-id")) {
            for (String field : id.split(";")) {
                String[] kv = field.split(":", 2);
                if (kv.length != 2) continue;
                String key = kv[0].trim();
                if (key.equalsIgnoreCase("URF") && capabilities.isEmpty()) capabilities.add(kv[1]);
                if (key.equalsIgnoreCase("CMD") || key.equalsIgnoreCase("COMMAND SET"))
                    for (String cmd : kv[1].split(",")) if (cmd.trim().equalsIgnoreCase("URF")) deviceUrf = true;
            }
        }
        if (!formats.contains(URF) && !(formats.isEmpty() && (deviceUrf || !capabilities.isEmpty()))) return null;
        Set<String> tokens = new HashSet<>();
        for (String value : capabilities)
            for (String token : value.toUpperCase(Locale.ROOT).split(",")) tokens.add(token.trim());
        boolean rgb = !tokens.contains("W8") && tokens.contains("SRGB24");
        if (!tokens.isEmpty() && !tokens.contains("W8") && !rgb) return null;
        List<String> resolutions = new ArrayList<>();
        for (String token : tokens) if (token.startsWith("RS")) resolutions.addAll(Arrays.asList(token.substring(2).split("-")));
        if (resolutions.isEmpty()) resolutions.addAll(reply.values("printer-resolution-default"));
        if (resolutions.isEmpty()) resolutions.addAll(reply.values("printer-resolution-supported"));
        if (resolutions.isEmpty()) resolutions.add("300");
        List<String> papers = new ArrayList<>(reply.values("media-default"));
        papers.addAll(reply.values("media-supported"));
        if (papers.isEmpty()) papers.add("iso_a4_210x297mm");
        for (String paper : papers) {
            UsbIppFormat f = raster(URF, paper, resolutions);
            if (f != null) return rgb ? new UsbIppFormat(URF, paper, f.dpi, f.width, f.height, true) : f;
        }
        return null;
    }

    private static UsbIppFormat raster(String mime, String media, List<String> resolutions) {
        Matcher size = Pattern.compile(".*_([0-9.]+)x([0-9.]+)(mm|in)$").matcher(media);
        if (!size.matches()) return null;
        int dpi = Integer.MAX_VALUE;
        try {
            for (String v : resolutions) {
                int n;
                try { n = Integer.parseInt(v); } catch (NumberFormatException ignored) { continue; }
                if (n >= 150 && n <= 1200) dpi = Math.min(dpi,n);
            }
            if (dpi == Integer.MAX_VALUE) return null;
            double factor = size.group(3).equals("mm") ? dpi / 25.4 : dpi;
            long w = Math.round(Double.parseDouble(size.group(1)) * factor);
            long h = Math.round(Double.parseDouble(size.group(2)) * factor);
            if (w < 1 || h < 1 || w > 16000 || h > 24000) return null;
            return new UsbIppFormat(mime,media,dpi,(int)w,(int)h);
        } catch (NumberFormatException ignored) { return null; }
    }
}
