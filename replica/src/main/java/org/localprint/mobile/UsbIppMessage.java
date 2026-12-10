package org.localprint.mobile;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

final class UsbIppMessage {
    static final String PATH = "/ipp/print";
    static final int PRINT_JOB = 2, VALIDATE_JOB = 4, GET_JOBS = 10, GET_PRINTER_ATTRIBUTES = 11;
    private static final List<String> JOB_FIELDS = Arrays.asList("job-name","job-id","job-state","job-impressions-completed","job-media-sheets-completed");
    static final String[] FIELDS = {"document-format-supported", "printer-make-and-model",
            "media-default", "media-supported", "urf-supported", "printer-device-id",
            "printer-resolution-default", "printer-resolution-supported", "pwg-raster-document-type-supported",
            "pwg-raster-document-resolution-supported", "printer-state", "printer-state-reasons",
            "queued-job-count", "copies-default", "operations-supported"};
    private static final AtomicInteger NEXT = new AtomicInteger(1);
    final int id = NEXT.getAndIncrement();

    byte[] request(int operation, String format, String media) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(0x0101);
        out.writeShort(operation);
        out.writeInt(id);
        out.writeByte(1);
        IppClient.attribute(out, 0x47, "attributes-charset", "utf-8");
        IppClient.attribute(out, 0x48, "attributes-natural-language", "en");
        IppClient.attribute(out, 0x45, "printer-uri", "ipp://localhost" + PATH);
        if (operation == GET_JOBS) {
            IppClient.attribute(out, 0x42, "requesting-user-name", "localprint");
            IppClient.binary(out, 0x22, "my-jobs", 1, 1);
            IppClient.binary(out, 0x21, "limit", 10, 4);
            IppClient.attribute(out, 0x44, "which-jobs", "all");
            for (int i=0;i<JOB_FIELDS.size();i++)
                IppClient.attribute(out,0x44,i==0 ? "requested-attributes" : "",JOB_FIELDS.get(i));
        } else if (format == null) {
            for (int i = 0; i < FIELDS.length; i++)
                IppClient.attribute(out, 0x44, i == 0 ? "requested-attributes" : "", FIELDS[i]);
        } else {
            IppClient.attribute(out, 0x42, "requesting-user-name", "localprint");
            IppClient.attribute(out, 0x42, "job-name", "LocalPrint USB");
            IppClient.attribute(out, 0x49, "document-format", format);
            out.writeByte(2);
            IppClient.binary(out, 0x21, "copies", 1, 4);
            if (!media.isEmpty()) IppClient.attribute(out, 0x44, "media", media);
        }
        out.writeByte(3);
        return bytes.toByteArray();
    }

    static final class Reply {
        final Map<String,List<String>> attributes = new HashMap<>();
        final List<Map<String,String>> jobs = new ArrayList<>();
        String localJobSummary() {
            StringBuilder text=new StringBuilder();
            for (Map<String,String> job : jobs) {
                if (!"LocalPrint USB".equals(job.get("job-name"))) continue;
                text.append("\n作业 ").append(value(job,"job-id")).append("，IPP 状态 ").append(value(job,"job-state"))
                        .append("，已完成印面 ").append(value(job,"job-impressions-completed"))
                        .append("，已完成纸张 ").append(value(job,"job-media-sheets-completed"));
            }
            return text.length()==0 ? "队列未返回可关联的本地打印作业" : text.toString().trim();
        }
        private String value(Map<String,String> job,String key) {
            String v=job.get(key); return v==null ? "未知" : v;
        }
        int jobId, status;
        List<String> values(String key) {
            List<String> v = attributes.get(key);
            return v != null ? v : Collections.emptyList();
        }
    }

    static final class StatusException extends IOException {
        StatusException(int status) { super(String.format(Locale.ROOT,"IPP 状态 0x%04x",status)); }
    }
    Reply decode(byte[] bytes) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        in.readUnsignedShort();
        int status = in.readUnsignedShort();
        if (in.readInt() != id) throw new IOException("IPP 响应的请求编号不一致");
        if (status >= 0x100) throw new StatusException(status);
        Reply reply = new Reply();
        reply.status = status;
        int group = 0;
        Map<String,String> currentJob=null;
        String key = "";
        while (true) {
            int tag = in.readUnsignedByte();
            if (tag == 3) return reply;
            if (tag < 16) {
                group = tag; key = ""; currentJob=null;
                if (group==2 && reply.jobs.size()<10) { currentJob=new HashMap<>(); reply.jobs.add(currentJob); }
                continue;
            }
            byte[] name = new byte[in.readUnsignedShort()];
            in.readFully(name);
            if (name.length > 0) key = new String(name, StandardCharsets.US_ASCII);
            byte[] value = new byte[in.readUnsignedShort()];
            in.readFully(value);
            if (group == 2 && key.equals("job-id") && tag == 0x21 && value.length == 4)
                reply.jobId = ByteBuffer.wrap(value).getInt();
            if (currentJob==null && (group != 4 || !Arrays.asList(FIELDS).contains(key))) continue;
            if (currentJob!=null && !JOB_FIELDS.contains(key)) continue;
            String s;
            if (tag == 0x32 && value.length == 9) {
                ByteBuffer r = ByteBuffer.wrap(value);
                int x = r.getInt(), y = r.getInt();
                if (x != y || r.get() != 3) continue;
                s = Integer.toString(x);
            } else if ((tag == 0x21 || tag == 0x23) && value.length == 4) {
                s = Integer.toString(ByteBuffer.wrap(value).getInt());
            } else if (tag >= 0x41 && tag <= 0x49) {
                s = new String(value, StandardCharsets.UTF_8).trim();
            } else continue;
            if (currentJob!=null) {currentJob.put(key,s); continue;}
            List<String> values = reply.attributes.get(key);
            if (values == null) { values = new ArrayList<>(); reply.attributes.put(key, values); }
            values.add(s);
        }
    }
}
