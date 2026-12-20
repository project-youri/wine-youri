package org.projectyouri.winehost;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** A mouse cursor: one or more frames, the point of the image that is the pointer, and how long each frame shows. */
final class CursorImage {
    final Bitmap[] frames;
    final int[] delayMs;
    final int hotX, hotY;

    private CursorImage(Bitmap[] frames, int[] delayMs, int hotX, int hotY) {
        this.frames = frames;
        this.delayMs = delayMs;
        this.hotX = hotX;
        this.hotY = hotY;
    }

    /** The arrow used when no custom cursor is chosen. */
    static CursorImage arrow() {
        Bitmap b = Bitmap.createBitmap(24, 32, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Path p = new Path();
        p.moveTo(1, 1); p.lineTo(1, 24); p.lineTo(7, 18); p.lineTo(11, 28); p.lineTo(15, 26); p.lineTo(11, 17); p.lineTo(19, 17); p.close();
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(0xFFFFFFFF);
        c.drawPath(p, fill);
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(1.6f);
        line.setColor(0xFF000000);
        c.drawPath(p, line);
        return new CursorImage(new Bitmap[] { b }, new int[] { 1000 }, 1, 1);
    }

    /** Reads a cursor from a .ani, .cur, .ico or .png file, or from a .zip holding one (the normal pointer is picked). */
    static CursorImage load(InputStream in) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        return parse(o.toByteArray());
    }

    private static CursorImage parse(byte[] d) throws Exception {
        if (d.length > 4 && d[0] == 'P' && d[1] == 'K') return fromZip(d);
        if (d.length > 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F' && d[8] == 'A' && d[9] == 'C') return ani(d);
        if (d.length > 8 && (d[0] & 0xff) == 0x89 && d[1] == 'P') {
            Bitmap b = BitmapFactory.decodeByteArray(d, 0, d.length);
            if (b == null) throw new Exception("not an image");
            return new CursorImage(new Bitmap[] { b }, new int[] { 1000 }, 0, 0);
        }
        return cur(d, 0, d.length);
    }

    private static CursorImage fromZip(byte[] d) throws Exception {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(d));
        ZipEntry e;
        byte[] best = null, first = null;
        int bestScore = -1;
        while ((e = z.getNextEntry()) != null) {
            String name = e.getName().toLowerCase();
            if (e.isDirectory() || !(name.endsWith(".ani") || name.endsWith(".cur") || name.endsWith(".png"))) continue;
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = z.read(buf)) > 0) o.write(buf, 0, n);
            byte[] data = o.toByteArray();
            if (first == null) first = data;
            int score = name.contains("normal") ? 3 : (name.contains("pointer") || name.contains("arrow") || name.contains("default")) ? 2 : 0;
            if (score > bestScore) { bestScore = score; best = data; }
        }
        byte[] pick = best != null ? best : first;
        if (pick == null) throw new Exception("no cursor in the zip");
        return parse(pick);
    }

    private static int u16(byte[] d, int o) { return (d[o] & 0xff) | ((d[o + 1] & 0xff) << 8); }
    private static int u32(byte[] d, int o) { return u16(d, o) | (u16(d, o + 2) << 16); }

    private static CursorImage ani(byte[] d) throws Exception {
        List<byte[]> icons = new ArrayList<>();
        int jif = 6;
        int[] rate = null, seq = null;
        int pos = 12;
        while (pos + 8 <= d.length) {
            String id = new String(d, pos, 4, "ISO-8859-1");
            int size = u32(d, pos + 4);
            int body = pos + 8;
            if (size < 0 || body + size > d.length) size = d.length - body;
            if (id.equals("anih")) jif = Math.max(1, u32(d, body + 28));
            else if (id.equals("rate")) { rate = new int[size / 4]; for (int i = 0; i < rate.length; i++) rate[i] = u32(d, body + i * 4); }
            else if (id.equals("seq ")) { seq = new int[size / 4]; for (int i = 0; i < seq.length; i++) seq[i] = u32(d, body + i * 4); }
            else if (id.equals("LIST") && new String(d, body, 4, "ISO-8859-1").equals("fram")) {
                int q = body + 4, end = body + size;
                while (q + 8 <= end) {
                    int s = u32(d, q + 4);
                    if (new String(d, q, 4, "ISO-8859-1").equals("icon")) {
                        byte[] ic = new byte[Math.min(s, d.length - (q + 8))];
                        System.arraycopy(d, q + 8, ic, 0, ic.length);
                        icons.add(ic);
                    }
                    q += 8 + s + (s & 1);
                }
            }
            pos = body + size + (size & 1);
        }
        if (icons.isEmpty()) throw new Exception("no frames in the animated cursor");
        int steps = seq != null ? seq.length : icons.size();
        Bitmap[] frames = new Bitmap[steps];
        int[] delay = new int[steps];
        int hx = 0, hy = 0;
        CursorImage[] decoded = new CursorImage[icons.size()];
        for (int i = 0; i < steps; i++) {
            int idx = seq != null ? Math.max(0, Math.min(icons.size() - 1, seq[i])) : i;
            if (decoded[idx] == null) decoded[idx] = cur(icons.get(idx), 0, icons.get(idx).length);
            frames[i] = decoded[idx].frames[0];
            if (i == 0) { hx = decoded[idx].hotX; hy = decoded[idx].hotY; }
            int j = rate != null && i < rate.length ? rate[i] : jif;
            delay[i] = Math.max(16, j * 1000 / 60);
        }
        return new CursorImage(frames, delay, hx, hy);
    }

    /** A .cur or .ico file: the first image, with its hot spot (0,0 for an icon). */
    private static CursorImage cur(byte[] d, int base, int len) throws Exception {
        if (len < 22 || u16(d, base + 2) > 2 || u16(d, base + 2) < 1) throw new Exception("not a cursor file");
        int e = base + 6;
        int hotX = u16(d, e + 4), hotY = u16(d, e + 6);
        if (u16(d, base + 2) == 1) { hotX = 0; hotY = 0; }
        int size = u32(d, e + 8), off = base + u32(d, e + 12);
        if (off + size > base + len) size = base + len - off;
        Bitmap b;
        if (size > 8 && (d[off] & 0xff) == 0x89 && d[off + 1] == 'P') b = BitmapFactory.decodeByteArray(d, off, size);
        else b = dib(d, off);
        if (b == null) throw new Exception("this cursor format is not supported");
        return new CursorImage(new Bitmap[] { b }, new int[] { 1000 }, hotX, hotY);
    }

    private static Bitmap dib(byte[] d, int off) throws Exception {
        int hdr = u32(d, off);
        int w = u32(d, off + 4);
        int h = Math.abs(u32(d, off + 8)) / 2;
        int bpp = u16(d, off + 14);
        int used = u32(d, off + 32);
        if (w <= 0 || h <= 0 || w > 512 || h > 512) throw new Exception("bad cursor size");
        if (bpp != 32 && bpp != 24 && bpp != 8 && bpp != 4 && bpp != 1) throw new Exception("unsupported colour depth " + bpp);
        int pal = bpp <= 8 ? (used == 0 ? 1 << bpp : used) : 0;
        int palOff = off + hdr, pix = palOff + pal * 4;
        int stride = ((w * bpp + 31) / 32) * 4;
        int maskOff = pix + stride * h, mstride = ((w + 31) / 32) * 4;
        int[] px = new int[w * h];
        boolean alphaUsed = false;
        for (int y = 0; y < h; y++) {
            int row = pix + (h - 1 - y) * stride;
            for (int x = 0; x < w; x++) {
                int c;
                if (bpp == 32) {
                    int p = row + x * 4;
                    int a = d[p + 3] & 0xff;
                    if (a != 0) alphaUsed = true;
                    c = (a << 24) | ((d[p + 2] & 0xff) << 16) | ((d[p + 1] & 0xff) << 8) | (d[p] & 0xff);
                } else if (bpp == 24) {
                    int p = row + x * 3;
                    c = 0xFF000000 | ((d[p + 2] & 0xff) << 16) | ((d[p + 1] & 0xff) << 8) | (d[p] & 0xff);
                } else {
                    int idx;
                    if (bpp == 8) idx = d[row + x] & 0xff;
                    else if (bpp == 4) idx = ((d[row + (x >> 1)] & 0xff) >> ((x & 1) == 0 ? 4 : 0)) & 0xf;
                    else idx = ((d[row + (x >> 3)] & 0xff) >> (7 - (x & 7))) & 1;
                    int p = palOff + idx * 4;
                    c = 0xFF000000 | ((d[p + 2] & 0xff) << 16) | ((d[p + 1] & 0xff) << 8) | (d[p] & 0xff);
                }
                px[y * w + x] = c;
            }
        }
        if (bpp != 32 || !alphaUsed) {
            for (int y = 0; y < h; y++) {
                int m = maskOff + (h - 1 - y) * mstride;
                for (int x = 0; x < w; x++) {
                    boolean transparent = ((d[m + (x >> 3)] & 0xff) >> (7 - (x & 7)) & 1) != 0;
                    int i = y * w + x;
                    px[i] = transparent ? 0 : (px[i] | 0xFF000000);
                }
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }
}
