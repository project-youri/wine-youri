package org.projectyouri.winehost;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;

/**
 * Game icons: reads the icon resources out of a Windows .exe (PNG or plain bitmap icons), keeps the result
 * in files/icons, and returns null when the program has none that can be decoded.
 */
final class Icons {
    private Icons() { }

    static Bitmap forExe(Context c, String exePath) {
        File dir = new File(c.getFilesDir(), "icons");
        File cache = new File(dir, "v2-" + Integer.toHexString(exePath.hashCode()) + ".png");
        File none = new File(dir, "v2-" + Integer.toHexString(exePath.hashCode()) + ".none");
        if (cache.exists()) return BitmapFactory.decodeFile(cache.getPath());
        if (none.exists()) return null;
        dir.mkdirs();
        Bitmap bmp = null;
        boolean failed = false;
        try { bmp = extract(new File(exePath)); } catch (Throwable ignored) { failed = true; }
        try {
            if (bmp == null) { if (!failed) none.createNewFile(); return null; }
            try (FileOutputStream o = new FileOutputStream(cache)) { bmp.compress(Bitmap.CompressFormat.PNG, 100, o); }
        } catch (Throwable ignored) { }
        return bmp;
    }

    private static final class Sec { long va, size, raw; }

    private static int u16(byte[] b, int o) { return (b[o] & 255) | (b[o + 1] & 255) << 8; }
    private static long u32(byte[] b, int o) { return (u16(b, o) | (long) u16(b, o + 2) << 16) & 0xffffffffL; }

    private static byte[] read(RandomAccessFile f, long pos, int n) throws Exception {
        byte[] b = new byte[n];
        f.seek(pos);
        f.readFully(b);
        return b;
    }

    private static Bitmap extract(File exe) throws Exception {
        try (RandomAccessFile f = new RandomAccessFile(exe, "r")) {
            byte[] dos = read(f, 0, 64);
            long pe = u32(dos, 0x3c);
            byte[] hd = read(f, pe, 24);
            int nsec = u16(hd, 6), optSize = u16(hd, 20);
            byte[] opt = read(f, pe + 24, optSize);
            boolean plus = u16(opt, 0) == 0x20b;
            int ddOff = plus ? 112 : 96;
            long rsrcRva = u32(opt, ddOff + 16);
            if (rsrcRva == 0) return null;
            byte[] st = read(f, pe + 24 + optSize, nsec * 40);
            List<Sec> secs = new ArrayList<>();
            for (int i = 0; i < nsec; i++) {
                Sec s = new Sec();
                s.size = Math.max(u32(st, i * 40 + 8), u32(st, i * 40 + 16));
                s.va = u32(st, i * 40 + 12);
                s.raw = u32(st, i * 40 + 20);
                secs.add(s);
            }
            // raw pointer is normally below the RVA, so the delta is negative: track "found" separately
            long base = 0;
            boolean found = false;
            for (Sec s : secs) if (rsrcRva >= s.va && rsrcRva < s.va + s.size) { base = s.raw - s.va; found = true; }
            if (!found) return null;
            long root = rsrcRva + base;

            // level 1: find the RT_ICON (3) directory
            long iconDir = findEntry(f, root, root, 3);
            if (iconDir < 0) return null;
            Bitmap best = null;
            int bestW = 0;
            byte[] ih = read(f, iconDir, 16);
            int count = u16(ih, 12) + u16(ih, 14);
            byte[] ents = read(f, iconDir + 16, count * 8);
            for (int i = 0; i < Math.min(count, 40); i++) {
                long off = u32(ents, i * 8 + 4);
                if ((off & 0x80000000L) == 0) continue;
                long langDir = root + (off & 0x7fffffffL);
                byte[] lh = read(f, langDir, 16);
                if (u16(lh, 12) + u16(lh, 14) == 0) continue;
                byte[] le = read(f, langDir + 16, 8);
                long dataOff = u32(le, 4);
                if ((dataOff & 0x80000000L) != 0) continue;
                byte[] de = read(f, root + dataOff, 16);
                long rva = u32(de, 0);
                int size = (int) u32(de, 4);
                if (size <= 0 || size > 600000) continue;
                long file = -1;
                for (Sec s : secs) if (rva >= s.va && rva < s.va + s.size) file = rva - s.va + s.raw;
                if (file < 0 || file + size > f.length()) continue;
                byte[] data = read(f, file, size);
                Bitmap b = decode(data);
                if (b != null && b.getWidth() > bestW) { bestW = b.getWidth(); best = b; }
            }
            return best;
        }
    }

    /** Offset (file) of the sub directory with the given numeric id, or -1. */
    private static long findEntry(RandomAccessFile f, long dir, long root, int id) throws Exception {
        byte[] h = read(f, dir, 16);
        int named = u16(h, 12), ids = u16(h, 14);
        byte[] e = read(f, dir + 16, (named + ids) * 8);
        for (int i = named; i < named + ids; i++) {
            if ((int) u32(e, i * 8) == id) {
                long off = u32(e, i * 8 + 4);
                return (off & 0x80000000L) != 0 ? root + (off & 0x7fffffffL) : -1;
            }
        }
        return -1;
    }

    private static Bitmap decode(byte[] d) {
        if (d.length > 8 && (d[0] & 255) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G')
            return BitmapFactory.decodeByteArray(d, 0, d.length);
        if (d.length < 40) return null;
        int hs = (int) u32(d, 0), w = (int) u32(d, 4), h = (int) u32(d, 8) / 2, bpp = u16(d, 14);
        long compression = u32(d, 16);
        int used = (int) u32(d, 32);
        if (hs < 40 || w <= 0 || w > 512 || h <= 0 || compression != 0) return null;
        if (bpp != 32 && bpp != 24 && bpp != 8 && bpp != 4) return null;
        int pal = bpp <= 8 ? (used > 0 ? used : 1 << bpp) : 0;
        int palOff = hs, pix = hs + pal * 4;
        int stride = ((w * bpp + 31) / 32) * 4;
        int maskStride = ((w + 31) / 32) * 4;
        int maskOff = pix + stride * h;
        if (pix + stride * h > d.length) return null;
        int[] px = new int[w * h];
        boolean anyAlpha = false;
        for (int y = 0; y < h; y++) {
            int row = pix + (h - 1 - y) * stride;
            for (int x = 0; x < w; x++) {
                int argb;
                if (bpp == 32) {
                    int o = row + x * 4;
                    int a = d[o + 3] & 255;
                    if (a != 0) anyAlpha = true;
                    argb = a << 24 | (d[o + 2] & 255) << 16 | (d[o + 1] & 255) << 8 | (d[o] & 255);
                } else if (bpp == 24) {
                    int o = row + x * 3;
                    argb = 0xff000000 | (d[o + 2] & 255) << 16 | (d[o + 1] & 255) << 8 | (d[o] & 255);
                } else {
                    int idx = bpp == 8 ? d[row + x] & 255 : ((d[row + x / 2] & 255) >> (x % 2 == 0 ? 4 : 0)) & 15;
                    int o = palOff + idx * 4;
                    argb = 0xff000000 | (d[o + 2] & 255) << 16 | (d[o + 1] & 255) << 8 | (d[o] & 255);
                }
                px[y * w + x] = argb;
            }
        }
        if (bpp != 32 || !anyAlpha) {
            for (int y = 0; y < h; y++) {
                int row = maskOff + (h - 1 - y) * maskStride;
                for (int x = 0; x < w; x++) {
                    boolean transparent = row + x / 8 < d.length && ((d[row + x / 8] >> (7 - x % 8)) & 1) != 0;
                    if (bpp == 32) px[y * w + x] |= 0xff000000;
                    if (transparent) px[y * w + x] = 0;
                }
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }
}
