package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import java.util.List;

/** Glass tile with the logos of the first four apps in a 2 x 2 grid. */
final class FolderIcon extends GlassBg {
    private final List<Drawable> logos;
    private final List<String> pkgs;

    private final int color;

    FolderIcon(Context c, List<Drawable> logos, List<String> pkgs, int color) {
        this(c, logos, pkgs, color, -1);
    }

    FolderIcon(Context c, List<Drawable> logos, List<String> pkgs, int color, int shape) {
        super(c, Look.radius, 0f, 0.03f, true);
        shaped = true;
        shapeOverride = shape;
        this.logos = logos;
        // each app once: two icons of one package counted its notifications twice
        this.pkgs = new java.util.ArrayList<>(new java.util.LinkedHashSet<>(pkgs));
        this.color = color;
        tintOverride = color;
    }

    private final android.graphics.Paint plate = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

    @Override
    public void draw(Canvas c) {
        if (Look.iconStyle == 1 && color == 0) {
            plate.setColor(Look.plate);
            c.drawPath(tile(), plate);
        } else {
            super.draw(c);   // the folder's own colour is tintOverride: painted over the glass
        }
        if (Look.folderTile == 2) {
            drawStack(c);
        } else {
            drawGrid(c, Look.folderTile == 1 ? 3 : 2);
        }
        drawBadge(c);
    }

    /** Stack: the first app large, the next two peeking out behind it. */
    private void drawStack(Canvas c) {
        Rect b = getBounds();
        float s = b.width();
        int n = Math.min(3, logos.size());
        for (int i = n - 1; i >= 0; i--) {
            float size = s * (i == 0 ? 0.82f : 0.62f);
            float cx = b.left + s / 2f + (i == 1 ? -s * 0.17f : i == 2 ? s * 0.17f : 0f);
            float cy = b.top + b.height() / 2f + (i == 0 ? s * 0.05f : -s * 0.06f);
            Drawable d = logos.get(i);
            d.setBounds(Math.round(cx - size / 2f), Math.round(cy - size / 2f), Math.round(cx + size / 2f),
                    Math.round(cy + size / 2f));
            d.setAlpha(i == 0 ? 255 : 150);
            d.draw(c);
            d.setAlpha(255);
        }
    }

    private void drawGrid(Canvas c, int per) {
        Rect b = getBounds();
        float s = b.width();
        float area = s * (per == 3 ? 0.72f : 0.66f);
        float left = b.left + (s - area) / 2f;
        float top = b.top + (b.height() - area) / 2f;
        float cell = area / per;
        float size = cell * 1.55f;
        int n = Math.min(per * per, logos.size());
        for (int i = 0; i < n; i++) {
            float cx = left + (i % per) * cell + cell / 2f;
            float cy = top + (i / per) * cell + cell / 2f;
            Drawable d = logos.get(i);
            d.setBounds(Math.round(cx - size / 2f), Math.round(cy - size / 2f),
                    Math.round(cx + size / 2f), Math.round(cy + size / 2f));
            d.draw(c);
        }
    }

    private void drawBadge(Canvas c) {
        if (!Look.dots) return;
        int total = 0;
        for (String p : pkgs) total += NotifService.count(p);
        if (total > 0) drawDot(c, total);
    }
}
