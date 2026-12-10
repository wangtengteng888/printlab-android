package org.localprint.mobile;

import android.text.Html;
import java.io.*;
import java.nio.charset.Charset;
import java.util.Properties;
import javax.mail.*;
import javax.mail.internet.*;

final class EmailBody {
    static String read(byte[] bytes) throws Exception {
        MimeMessage message=new MimeMessage(Session.getInstance(new Properties()),new ByteArrayInputStream(bytes));
        StringBuilder result=new StringBuilder();
        if (message.getSubject()!=null) result.append(message.getSubject()).append('\n');
        if (message.getFrom()!=null) result.append("发件人　").append(InternetAddress.toUnicodeString(message.getFrom())).append('\n');
        Address[] to=message.getRecipients(Message.RecipientType.TO);
        if (to!=null) result.append("收件人　").append(InternetAddress.toUnicodeString(to)).append('\n');
        if (message.getSentDate()!=null) result.append("日期　").append(java.text.DateFormat.getDateTimeInstance().format(message.getSentDate())).append('\n');
        result.append('\n').append(body(message,0));
        return result.toString();
    }
    private static String body(MimePart part,int depth) throws Exception {
        if (depth>30) throw new IOException("邮件嵌套层数过多。");
        if (Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition()) || part.getFileName()!=null) return "附件　"+part.getFileName()+"\n";
        if (part.isMimeType("multipart/*")) {
            MimeMultipart group=new MimeMultipart(new MimePartDataSource(part));
            StringBuilder text=new StringBuilder();
            for (int i=0;i<group.getCount();i++) {
                MimeBodyPart child=(MimeBodyPart)group.getBodyPart(i);
                if (part.isMimeType("multipart/alternative") && child.isMimeType("text/plain")) return body(child,depth+1);
                String s=body(child,depth+1);
                if (!s.isEmpty()) text.append(s).append('\n');
            }
            return text.toString();
        }
        if (part.isMimeType("text/plain") || part.isMimeType("text/html")) {
            String charset=new ContentType(part.getContentType()).getParameter("charset");
            Charset cs=Charset.forName(charset==null?"UTF-8":MimeUtility.javaCharset(charset));
            try (InputStream in=part.getInputStream()) {
                String text=new String(DocumentReader.bytes(in,12*1024*1024),cs);
                return part.isMimeType("text/html")?Html.fromHtml(text).toString():text;
            }
        }
        return "";
    }
}