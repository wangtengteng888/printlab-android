package org.localprint.mobile;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract.CommonDataKinds;
import android.provider.ContactsContract.Contacts;
import android.provider.ContactsContract.Data;
import java.util.LinkedHashSet;

final class ContactDetails {
    static String describe(Context context, Uri contact, String name) {
        LinkedHashSet<String> lines = new LinkedHashSet<>();
        if (name!=null) lines.add(name);
        Uri details = Uri.withAppendedPath(contact,Contacts.Data.CONTENT_DIRECTORY);
        try (Cursor c = context.getContentResolver().query(details,new String[]{Data.MIMETYPE,Data.DATA1},null,null,null)) {
            if (c!=null) while (c.moveToNext()) {
                String mime=c.getString(0), value=c.getString(1);
                if (value==null || value.trim().isEmpty()) continue;
                if (CommonDataKinds.Phone.CONTENT_ITEM_TYPE.equals(mime)) lines.add("电话　"+value);
                if (CommonDataKinds.Email.CONTENT_ITEM_TYPE.equals(mime)) lines.add("邮箱　"+value);
                if (CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE.equals(mime)) lines.add("地址　"+value);
                if (CommonDataKinds.Organization.CONTENT_ITEM_TYPE.equals(mime)) lines.add("单位　"+value);
            }
        } catch (SecurityException e) {
            lines.add("联系人提供方仅允许读取显示名称。");
        }
        return android.text.TextUtils.join("\n",lines);
    }
}