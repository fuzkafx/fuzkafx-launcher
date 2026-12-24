package com.fuzkafx.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import java.util.Random;

/**
 * Wallpapers drawn in code for the glass icons: soft fields of colour and layered
 * waves, so every tile has something different to blur and bend. Rendered at the
 * screen's own size, with a little noise against banding.
 */
final class Walls {
    private Walls() {}

    static final String[] NAMES = {"Глубина", "Закат", "Лёд", "Волны", "Лес", "Графит", "Персик", "Дюны", "Аврора", "Мята"};

    /** Top and bottom colour of the base gradient. */
    private static final int[][] BASE = {
            {0xFF101A4A, 0xFF05060D},
            {0xFF3A1648, 0xFF0E0714},
            {0xFFEEF3FA, 0xFFB9CAE6},
            {0xFF101C3A, 0xFF070B18},
            {0xFF0F2E26, 0xFF040A09},
            {0xFF2A2C31, 0xFF0C0D0F},
            {0xFFFCE9DC, 0xFFF0B9B4},
            {0xFFF0C9A0, 0xFF3A1C2E},
            {0xFF071A2C, 0xFF03060C},
            {0xFFE6F5EE, 0xFFA9D9CC}
    };

    /** Soft lights, five numbers each: x, y (0..1 of the picture), radius (of the width), colour, strength. */
    private static final float[][] BLOBS = {
            {0f, 0.1f, 1.5f, 0xFF2F4BD8, 0.9f, 1.1f, 0.45f, 1.3f, 0xFF0FA3B1, 0.75f, 0.2f, 1f, 1.4f, 0xFF6B2FD8, 0.7f},
            {1f, 0.05f, 1.5f, 0xFFFF7A3D, 0.95f, -0.1f, 0.4f, 1.3f, 0xFFE0337A, 0.8f, 0.8f, 0.95f, 1.4f, 0xFF4B2BC2, 0.75f},
            {0.1f, 0.1f, 1.4f, 0xFFFFFFFF, 0.95f, 1.1f, 0.5f, 1.2f, 0xFF8FB2F2, 0.8f, 0f, 1f, 1.3f, 0xFFBBA6EE, 0.75f},
            {0.8f, 0.1f, 1f, 0xFF3D6BFF, 0.6f},
            {0f, 0.05f, 1.5f, 0xFF1E8A5F, 0.85f, 1.1f, 0.55f, 1.2f, 0xFFB6C64A, 0.5f, 0.1f, 1f, 1.4f, 0xFF0E5C6B, 0.8f},
            {0.8f, 0.12f, 1.1f, 0xFF8E949E, 0.55f, 0.1f, 0.6f, 0.9f, 0xFF4A4F58, 0.6f},
            {1f, 0.05f, 1.4f, 0xFFFFC872, 0.85f, -0.1f, 0.45f, 1.2f, 0xFFF591A8, 0.8f, 0.9f, 1f, 1.3f, 0xFFBC95F0, 0.7f},
            {0.75f, 0.14f, 0.6f, 0xFFFFE7B8, 0.9f},
            {0.5f, -0.05f, 1f, 0xFF123A5E, 0.9f},
            {0.2f, 0.1f, 1.2f, 0xFFFFFFFF, 0.9f}
    };

    /** Waves, six numbers each: height (0..1), amplitude, period (widths), phase, colour, strength. */
    private static final float[][] WAVES = {
            {},
            {},
            {},
            {0.38f, 0.035f, 1.3f, 0.4f, 0xFF2E57D6, 0.55f, 0.5f, 0.04f, 1.1f, 2f, 0xFF1FA2C4, 0.5f, 0.63f, 0.03f, 1.6f, 4f, 0xFF7A4BE0, 0.5f, 0.77f, 0.035f, 1.2f, 1f, 0xFF0C1230, 0.8f},
            {},
            {0.55f, 0.05f, 1.4f, 0.5f, 0xFF3A3D44, 0.6f, 0.72f, 0.04f, 1.1f, 2.5f, 0xFF17181B, 0.8f},
            {},
            {0.42f, 0.03f, 1.5f, 0.2f, 0xFFE08E5A, 0.9f, 0.55f, 0.04f, 1.2f, 1.8f, 0xFFB8553F, 0.9f, 0.68f, 0.035f, 1.4f, 3.6f, 0xFF7A2E3F, 0.9f, 0.8f, 0.03f, 1.1f, 0.9f, 0xFF3A1830, 0.95f},
            {0.22f, 0.05f, 0.9f, 0f, 0xFF19C6A0, 0.45f, 0.3f, 0.06f, 1.3f, 1.5f, 0xFF3F7BEA, 0.4f, 0.4f, 0.05f, 1f, 3.2f, 0xFF8B4FE0, 0.4f, 0.62f, 0.03f, 1.5f, 0.8f, 0xFF050B16, 0.85f},
            {0.45f, 0.04f, 1.4f, 0.6f, 0xFF8FD3BF, 0.7f, 0.6f, 0.035f, 1.1f, 2.4f, 0xFF5DB7A8, 0.7f, 0.75f, 0.03f, 1.6f, 4.2f, 0xFF3C8F8C, 0.75f}
    };

    static Bitmap render(int idx, int w, int h, boolean noise) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, h, BASE[idx][0], BASE[idx][1], Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);

        float[] b = BLOBS[idx];
        for (int i = 0; i + 4 < b.length; i += 5) {
            int col = (int) b[i + 3] & 0x00FFFFFF;
            float a = b[i + 4];
            // alpha falls off as (1 - t)^2, in five stops
            int[] cols = new int[5];
            float[] at = {0f, 0.25f, 0.5f, 0.75f, 1f};
            for (int k = 0; k < 5; k++) {
                float f = (1f - at[k]) * (1f - at[k]) * a;
                cols[k] = col | Math.round(255 * f) << 24;
            }
            float r = b[i + 2] * w;
            p.setShader(new RadialGradient(b[i] * w, b[i + 1] * h, r, cols, at, Shader.TileMode.CLAMP));
            c.drawCircle(b[i] * w, b[i + 1] * h, r, p);
        }

        float[] wv = WAVES[idx];
        Path path = new Path();
        for (int i = 0; i + 5 < wv.length; i += 6) {
            float y0 = wv[i], amp = wv[i + 1], per = wv[i + 2], ph = wv[i + 3];
            int col = (int) wv[i + 4] & 0x00FFFFFF;
            float a = wv[i + 5];
            path.reset();
            path.moveTo(0, h);
            int steps = 48;
            for (int s = 0; s <= steps; s++) {
                float x = s / (float) steps;
                float y = y0 + amp * (float) Math.sin(x * 2 * Math.PI / per + ph);
                path.lineTo(x * w, y * h);
            }
            path.lineTo(w, h);
            path.close();
            // a crisp crest that melts into the layer below
            p.setShader(new LinearGradient(0, (y0 - amp) * h, 0, (y0 + amp + 0.45f) * h,
                    col | Math.round(255 * a) << 24, col, Shader.TileMode.CLAMP));
            c.drawPath(path, p);
        }

        if (noise) {
            Random rnd = new Random(idx * 7919L + 17);
            int[] px = new int[w];
            for (int y = 0; y < h; y++) {
                bmp.getPixels(px, 0, w, 0, y, w, 1);
                for (int x = 0; x < w; x++) {
                    int n = rnd.nextInt(5) - 2;
                    int v = px[x];
                    int r = clamp(((v >> 16) & 0xFF) + n), g = clamp(((v >> 8) & 0xFF) + n), bl = clamp((v & 0xFF) + n);
                    px[x] = 0xFF000000 | r << 16 | g << 8 | bl;
                }
                bmp.setPixels(px, 0, w, 0, y, w, 1);
            }
        }
        return bmp;
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : Math.min(v, 255);
    }
}
