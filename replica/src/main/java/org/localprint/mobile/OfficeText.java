package org.localprint.mobile;

import android.util.Xml;
import android.text.TextUtils;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.util.*;
import java.util.zip.*;

final class OfficeText {
    private static final int LIMIT=8*1024*1024;
    static String html(File f) throws Exception {
        try (ZipFile zip=new ZipFile(f)) {
            if (zip.getEntry("word/document.xml")!=null)
                return DocumentReader.plain(paragraphs(xml(zip,"word/document.xml"),false));
            if (zip.getEntry("content.xml")!=null)
                return DocumentReader.plain(paragraphs(xml(zip,"content.xml"),true));
            List<String> slides=parts(zip,"ppt/slides/slide");
            if (!slides.isEmpty()) {
                StringBuilder out=new StringBuilder("<style>section{page-break-after:always;white-space:pre-wrap}</style>");
                for (String slide:slides) {
                    out.append("<section>").append(TextUtils.htmlEncode(paragraphs(xml(zip,slide),false))).append("</section>");
                    check(out);
                }
                return out.toString();
            }
            List<String> sheets=parts(zip,"xl/worksheets/sheet");
            if (!sheets.isEmpty()) return sheets(zip,sheets);
            throw new IOException("无法识别文档结构。");
        }
    }
    private static void check(StringBuilder s) throws IOException {
        if (s.length()>LIMIT) throw new IOException("文档超出文字预览容量。");
    }
    private static XmlPullParser xml(ZipFile zip,String name) throws Exception {
        byte[] bytes;
        try (InputStream in=zip.getInputStream(zip.getEntry(name))) { bytes=DocumentReader.bytes(in,LIMIT); }
        XmlPullParser p=Xml.newPullParser();
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);
        p.setInput(new ByteArrayInputStream(bytes),null);
        return p;
    }
    private static String paragraphs(XmlPullParser p,boolean odf) throws Exception {
        StringBuilder out=new StringBuilder(); int paragraphDepth=0;
        for (int e=p.next();e!=XmlPullParser.END_DOCUMENT;e=p.next()) {
            String n=p.getName();
            if (e==XmlPullParser.START_TAG) {
                if ("p".equals(n) || (odf && "h".equals(n))) paragraphDepth=p.getDepth();
                if ("tab".equals(n)) out.append('\t');
                if ("br".equals(n) || "line-break".equals(n)) out.append('\n');
                if (odf && "s".equals(n)) out.append(' ');
                if (!odf && "t".equals(n)) out.append(p.nextText());
            } else if (e==XmlPullParser.TEXT && odf && paragraphDepth>0) out.append(p.getText());
            else if (e==XmlPullParser.END_TAG && p.getDepth()==paragraphDepth) { out.append('\n'); paragraphDepth=0; }
            check(out);
        }
        return out.toString();
    }
    private static List<String> parts(ZipFile zip,String prefix) {
        TreeMap<Integer,String> order=new TreeMap<>();
        Enumeration<? extends ZipEntry> entries=zip.entries();
        while(entries.hasMoreElements()) {
            String path=entries.nextElement().getName();
            if (!path.startsWith(prefix) || !path.endsWith(".xml")) continue;
            String id=path.substring(prefix.length(),path.length()-4);
            if (id.matches("[0-9]{1,8}")) order.put(Integer.parseInt(id),path);
        }
        return new ArrayList<>(order.values());
    }
    private static String sheets(ZipFile zip,List<String> parts) throws Exception {
        List<String> strings=new ArrayList<>(); StringBuilder item=new StringBuilder();
        if (zip.getEntry("xl/sharedStrings.xml")!=null) {
            XmlPullParser p=xml(zip,"xl/sharedStrings.xml");
            for (int e=p.next();e!=XmlPullParser.END_DOCUMENT;e=p.next()) {
                if (e==XmlPullParser.START_TAG && p.getName().equals("t")) item.append(p.nextText());
                if (e==XmlPullParser.END_TAG && p.getName().equals("si")) { strings.add(item.toString()); item.setLength(0); }
            }
        }
        StringBuilder out=new StringBuilder("<style>table{border-collapse:collapse;margin:.5em}td{border:1px solid #aaa;padding:.3em}section{page-break-before:always}</style>");
        for (String name:parts) {
            XmlPullParser p=xml(zip,name);
            out.append("<section>").append(name.substring(name.lastIndexOf('/')+1,name.length()-4)).append("</section><table>");
            String type="",colRef=""; int col=0;
            for (int e=p.next();e!=XmlPullParser.END_DOCUMENT;e=p.next()) {
                String n=p.getName();
                if (e==XmlPullParser.START_TAG && "row".equals(n)) { out.append("<tr>"); col=0; }
                if (e==XmlPullParser.START_TAG && "c".equals(n)) {
                    type=p.getAttributeValue(null,"t"); colRef=p.getAttributeValue(null,"r");
                    int next=0;
                    if (colRef!=null) for (int i=0;i<colRef.length() && colRef.charAt(i)>='A' && colRef.charAt(i)<='Z';i++)
                        next=Math.min(16384,next*26+colRef.charAt(i)-'A'+1);
                    if (next>col+1) out.append("<td colspan='").append(next-col-1).append("'></td>");
                    col=Math.max(col+1,next); item.setLength(0);
                }
                if (e==XmlPullParser.START_TAG && ("t".equals(n)||"v".equals(n))) item.append(p.nextText());
                if (e==XmlPullParser.END_TAG && "c".equals(n)) {
                    String value=item.toString();
                    if ("s".equals(type) && value.matches("[0-9]{1,8}")) {
                        int idx=Integer.parseInt(value); if (idx<strings.size()) value=strings.get(idx);
                    }
                    out.append("<td>").append(TextUtils.htmlEncode(value)).append("</td>");
                }
                if (e==XmlPullParser.END_TAG && "row".equals(n)) out.append("</tr>");
                check(out);
            }
            out.append("</table>");
        }
        return out.toString();
    }
}