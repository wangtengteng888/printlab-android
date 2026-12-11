package org.localprint.driver.postscript;

import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.IOException;

/** Uses the same renderer source as the companion package when its provider cannot start. */
public final class HostPostScript {
    private HostPostScript() {}
    public static int write(File input, File output) throws IOException {
        return write(input, output, false);
    }

    public static int write(File input, File output, boolean color) throws IOException {
        try (ParcelFileDescriptor source=ParcelFileDescriptor.open(input,ParcelFileDescriptor.MODE_READ_ONLY);
             ParcelFileDescriptor target=ParcelFileDescriptor.open(output,ParcelFileDescriptor.MODE_WRITE_ONLY
                     | ParcelFileDescriptor.MODE_TRUNCATE)) {
            return PostScriptRenderer.write(source, target, color);
        }
    }
}
