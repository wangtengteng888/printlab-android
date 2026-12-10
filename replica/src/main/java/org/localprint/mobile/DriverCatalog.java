package org.localprint.mobile;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** A catalog chooses among encoders already present in the app. */
final class DriverCatalog {
    static final int MAX_BYTES = 1024 * 1024;
    final List<Profile> profiles;
    private final Map<String, Profile> byModel = new HashMap<>(), byId = new HashMap<>();

    static final class Profile {
        final String id, name, format;
        final List<String> models;
        final int mode, width;
        Profile(String id, String name, String format, List<String> models, int width) throws IOException {
            if (id == null || !id.matches("[a-z0-9][a-z0-9._-]{0,63}") || name == null || models == null || models.isEmpty())
                throw new IOException("机型配置缺少有效 ID、名称或型号别名");
            if ("pdf".equals(format) && width == -1) mode = 0;
            else if (width == 384 || width == 576 || width == 832) {
                if ("escpos".equals(format)) mode = 1;
                else if ("zpl".equals(format)) mode = 2;
                else throw new IOException("不支持的打印语言或纸宽配置");
            } else throw new IOException("不支持的打印语言或纸宽配置");
            this.id = id; this.name = name; this.format = format; this.width = width;
            this.models = Collections.unmodifiableList(models);
        }
        String label() {
            return name + " · " + format.toUpperCase(Locale.ROOT) + (mode == 0 ? "" : " · " + width + " 点");
        }
    }
    static String normalized(String value) { return value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT); }
    Profile findModel(String model) { return byModel.get(normalized(model)); }
    Profile findId(String id) { return byId.get(id); }

    private DriverCatalog(List<Profile> entries) throws IOException {
        for (Profile p : entries) {
            if (byId.put(p.id, p) != null) throw new IOException("机型 ID 重复");
            for (String alias : p.models)
                if (byModel.put(normalized(alias), p) != null) throw new IOException("型号别名重复");
        }
        profiles = Collections.unmodifiableList(entries);
    }

    static DriverCatalog parse(byte[] body) throws IOException {
        if (body.length > MAX_BYTES) throw new IOException("目录超过 1 MiB");
        List<Profile> entries = new ArrayList<>();
        HashSet<String> fields = new HashSet<>();
        try (JsonReader r = new JsonReader(new InputStreamReader(new ByteArrayInputStream(body),
                StandardCharsets.UTF_8.newDecoder()))) {
            r.setLenient(false);
            r.beginObject();
            while (r.hasNext()) {
                String key = unique(r, fields);
                if ("schema".equals(key)) {
                    if (integer(r) != 1) throw new IOException("未支持的目录版本");
                } else if ("profiles".equals(key)) {
                    r.beginArray();
                    while (r.hasNext()) {
                        if (entries.size() >= 4096) throw new IOException("目录超过 4096 个配置");
                        entries.add(readProfile(r));
                    }
                    r.endArray();
                } else throw new IOException("未知目录字段 " + key);
            }
            r.endObject();
            if (!fields.contains("schema") || entries.isEmpty() || r.peek() != JsonToken.END_DOCUMENT)
                throw new IOException("目录为空或结构不完整");
        } catch (IllegalStateException | NumberFormatException e) { throw new IOException("目录 JSON 字段类型无效", e); }
        return new DriverCatalog(entries);
    }

    private static Profile readProfile(JsonReader r) throws IOException {
        String id = null, name = null, format = null;
        List<String> models = null;
        int width = -1;
        HashSet<String> fields = new HashSet<>();
        r.beginObject();
        while (r.hasNext()) {
            String key = unique(r, fields);
            switch (key) {
                case "id": id = text(r); break;
                case "name": name = text(r); break;
                case "format": format = text(r); break;
                case "width":
                    width = integer(r);
                    if (width <= 0) throw new IOException("纸宽必须为正数");
                    break;
                case "models":
                    models = new ArrayList<>();
                    r.beginArray();
                    while (r.hasNext()) {
                        if (models.size() >= 128) throw new IOException("单项配置超过 128 个型号别名");
                        models.add(text(r));
                    }
                    r.endArray(); break;
                default: throw new IOException("未知机型字段 " + key);
            }
        }
        r.endObject();
        return new Profile(id, name, format, models, width);
    }
    private static String unique(JsonReader r, Set<String> seen) throws IOException {
        String k = r.nextName();
        if (!seen.add(k)) throw new IOException("JSON 字段重复 " + k);
        return k;
    }
    private static int integer(JsonReader r) throws IOException {
        if (r.peek() != JsonToken.NUMBER) throw new IOException("字段需要整数");
        return r.nextInt();
    }
    private static String text(JsonReader r) throws IOException {
        if (r.peek() != JsonToken.STRING) throw new IOException("字段需要文本");
        String value = r.nextString().trim();
        if (value.isEmpty() || value.length() > 160 || value.matches("(?s).*\\p{Cc}.*"))
            throw new IOException("文本为空、过长或包含控制字符");
        return value;
    }
}