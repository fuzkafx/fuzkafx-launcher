package com.fuzkafx.launcher;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** The picture of the lock screen: the home screen's or one of its own, softened and darkened as asked. */
final class LockWall {
    private LockWall() {}

    /** A picture of its own, chosen in the settings. */
    static File own(Context c) { return new File(c.getApplicationContext().getFilesDir(), "lock.jpg"); }

    static void keep(Context c, Bitmap b) throws IOException {
        File tmp = new File(c.getApplicationContext().getFilesDir(), "lock.jpg.tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            if (!b.compress(Bitmap.CompressFormat.JPEG, 93, o)) throw new IOException("копия не сохранилась");
        }
        if (!tmp.renameTo(own(c))) throw new IOException("копия не сохранилась");
    }

    /** The picture before anything is done to it; null when there is none the launcher may read. Off the main thread. */
    static Bitmap source(Context c, int src) {
        if (src == 1 && own(c).exists()) return WallLayer.decodeFitted(own(c), c);
        WallLayer l = WallLayer.current;
        if (l != null && l.sharp() != null) return l.sharp();
        return WallLayer.ownCopy(c).exists() ? WallLayer.decodeFitted(WallLayer.ownCopy(c), c) : null;
    }

    /** blur and dim: 0..100. */
    static Bitmap made(Bitmap s, int blur, int dim) {
        Bitmap soft = blur <= 0 ? s : soften(s, blur);
        Bitmap out = Bitmap.createBitmap(s.getWidth(), s.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawBitmap(soft, null, new android.graphics.Rect(0, 0, out.getWidth(), out.getHeight()), new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG));
        if (dim > 0) c.drawColor(U.alpha(0xFF000000, Math.round(255 * U.clamp(dim, 0, 100) / 100f)));
        return out;
    }

    /** The softness is a share of the width: a small picture and a large one come out the same. */
    static Bitmap soften(Bitmap s, int blur) {
        float spread = s.getWidth() * 0.055f * U.clamp(blur, 1, 100) / 100f;   // pixels of the picture
        float k = Math.min(1f, 6f / Math.max(1f, spread));
        int w = Math.max(24, Math.round(s.getWidth() * k)), h = Math.max(24, Math.round(s.getHeight() * k));
        return WallLayer.blurred(s, w, h, 3, Math.max(1, Math.round(spread * w / s.getWidth())));
    }

    static void set(Context c, Store s) throws IOException {
        Bitmap b = source(c, s.lockSrc());
        if (b == null) throw new IOException("нет картинки: поставьте обои через лаунчер или выберите свою");
        WallpaperManager.getInstance(c.getApplicationContext()).setBitmap(made(b, s.lockBlur(), s.lockDim()), null, true, WallpaperManager.FLAG_LOCK);
    }
}
