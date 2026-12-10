package org.localprint.mobile;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.IOException;

final class UsbPdfPreview {
    final String name;
    final int pages;
    final Bitmap firstPage;
    final File file;

    private UsbPdfPreview(String name, int pages, Bitmap firstPage, File file) {
        this.name = name;
        this.pages = pages;
        this.firstPage = firstPage;
        this.file = file;
    }

    Bundle encode() {
        Bundle data = new Bundle();
        data.putString("name", name);
        data.putInt("pages", pages);
        data.putParcelable("image", firstPage);
        data.putString("file", file.getAbsolutePath());
        return data;
    }

    static UsbPdfPreview decode(Bundle data) {
        String path = data.getString("file");
        return path == null ? null : new UsbPdfPreview(data.getString("name"), data.getInt("pages"),
                data.getParcelable("image"), new File(path));
    }

    static UsbPdfPreview read(Context context, Uri uri) throws IOException {
        String name = "PDF 文档";
        try (Cursor rows = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (rows != null && rows.moveToFirst() && !rows.isNull(0)) name = rows.getString(0);
        } catch (UnsupportedOperationException ignored) { /* A display name is optional. */ }
        File file = DocumentReader.cache(context, uri, ".pdf");
        try {
            Pages pages = new Pages(context, null, file);
            return new UsbPdfPreview(name, pages.count, pages.render(0, 440, false), file);
        } catch (IOException | RuntimeException failure) {
            file.delete();
            throw failure;
        }
    }
}
