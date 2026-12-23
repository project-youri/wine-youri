package org.projectyouri.winehost;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** The custom mouse cursor chosen in Settings: kept as a copy of the picked file in the app's own folder. */
public final class CursorStore {
    private static File file(Context c) { return new File(c.getFilesDir(), "cursor/custom.bin"); }

    /** "Default" or "Custom", for the Settings row. */
    public static String name(Context c) { return file(c).isFile() ? "Custom" : "Default"; }

    public static void reset(Context c) { file(c).delete(); }

    /** Checks that the file is a usable cursor, then keeps it. Returns null on success or the reason it failed. */
    public static String save(Context c, Uri uri) {
        try {
            try (InputStream in = c.getContentResolver().openInputStream(uri)) { CursorImage.load(in); }
            File f = file(c);
            f.getParentFile().mkdirs();
            try (InputStream in = c.getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(f)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            return null;
        } catch (Throwable t) {
            return String.valueOf(t.getMessage());
        }
    }

    /** The chosen cursor, or the built-in arrow. */
    static CursorImage load(Context c) {
        File f = file(c);
        if (!f.isFile()) return CursorImage.arrow();
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            return CursorImage.load(in);
        } catch (Throwable t) {
            android.util.Log.w("winehost", "saved cursor not readable: " + t);
            return CursorImage.arrow();
        }
    }

    /** One image per pointer shape: the pack's own where it has one, a built-in drawing otherwise. */
    static CursorImage[] loadShapes(Context c) {
        CursorImage[] out = new CursorImage[CursorImage.SHAPES];
        File f = file(c);
        if (f.isFile()) try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            out = CursorImage.pack(in);   // finds nothing when the file is a single cursor
        } catch (Throwable t) {
            android.util.Log.w("winehost", "cursor pack not readable: " + t);
        }
        out[CursorImage.ARROW] = load(c);
        for (int i = 1; i < out.length; i++) if (out[i] == null) out[i] = CursorImage.drawn(i);
        return out;
    }

    private CursorStore() { }
}
