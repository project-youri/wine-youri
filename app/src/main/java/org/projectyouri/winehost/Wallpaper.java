package org.projectyouri.winehost;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.io.File;
import java.io.InputStream;
import java.nio.ByteBuffer;

/** The picture behind the Windows desktop: a still image, or an animated GIF or WebP. */
public final class Wallpaper {
    private static final int FRAME_MS = 66;
    private HandlerThread thread;

    private static File file(Context c) {
        return new File(c.getFilesDir(), "wallpaper/desktop");
    }

    public static boolean isSet(Context c) {
        return file(c).isFile();
    }

    /** Keeps the file as it is, so an animation stays animated. Returns false when it is not a picture. */
    public static boolean set(Context c, Uri uri) {
        File to = file(c), part = new File(to.getPath() + ".part");
        to.getParentFile().mkdirs();
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            java.nio.file.Files.copy(in, part.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(part));
            return part.renameTo(to);
        } catch (Exception e) {
            Log.w("winehost", "wallpaper not set: " + e);
            part.delete();
            return false;
        }
    }

    public static void remove(Context c) {
        file(c).delete();
    }

    /** Call after Wine's screen has its size. */
    void start(Context c) {
        File f = file(c);
        long size = Native.displaySize();
        if (thread != null || !f.isFile() || size == 0) return;
        int w = (int) (size >> 32), h = (int) size;
        thread = new HandlerThread("wallpaper");
        thread.start();
        Handler handler = new Handler(thread.getLooper());
        handler.post(() -> {
            try {
                Drawable picture = ImageDecoder.decodeDrawable(ImageDecoder.createSource(f), (decoder, info, source) -> {
                    // cover the screen: scale by the larger ratio, the rest is cut off at the edges
                    float k = Math.max(w / (float) info.getSize().getWidth(), h / (float) info.getSize().getHeight());
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    decoder.setTargetSize(Math.max(1, Math.round(info.getSize().getWidth() * k)),
                            Math.max(1, Math.round(info.getSize().getHeight() * k)));
                });
                int pw = picture.getIntrinsicWidth(), ph = picture.getIntrinsicHeight();
                picture.setBounds((w - pw) / 2, (h - ph) / 2, (w - pw) / 2 + pw, (h - ph) / 2 + ph);
                Bitmap frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(frame);
                ByteBuffer pixels = ByteBuffer.allocateDirect(frame.getByteCount());
                boolean animated = picture instanceof AnimatedImageDrawable;
                if (animated) ((AnimatedImageDrawable) picture).start();
                handler.post(new Runnable() {
                    @Override public void run() {
                        canvas.drawColor(0xff000000);
                        picture.draw(canvas);
                        pixels.rewind();
                        frame.copyPixelsToBuffer(pixels);
                        Native.wallpaper(pixels, w, h);
                        if (animated) handler.postDelayed(this, FRAME_MS);
                    }
                });
            } catch (Throwable t) {
                Log.w("winehost", "wallpaper not shown: " + t);
            }
        });
    }

    void stop() {
        if (thread != null) thread.quit();
        thread = null;
    }
}
