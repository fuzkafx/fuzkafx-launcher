package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Wallpaper picker: the launcher's own wallpapers as miniatures, plus the way to the gallery. */
final class WallSheet extends Sheet {
    interface Pick {
        void pick(int index);
    }

    WallSheet(Context c, int insetB, final Pick pick, final Runnable gallery, final Runnable film,
              final Runnable dismiss) {
        super(c, "Обои", insetB, dismiss);
        Ramp rp = Ramp.system(c);

        TextView note = new TextView(c);
        note.setText("Нарисованы под стеклянные значки");
        note.setTextColor(rp.muted);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        note.setPadding(U.dp(c, 24), 0, U.dp(c, 24), U.dp(c, 12));
        panel.addView(note);

        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipToPadding(false);
        hs.setPadding(U.dp(c, 16), 0, U.dp(c, 16), 0);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(row);
        final int tw = U.dp(c, 104), th = U.dp(c, 216), rad = U.dp(c, 16);
        ViewOutlineProvider round = new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), rad);
            }
        };

        // a picture and a film from the gallery first
        for (int k = 0; k < 2; k++) {
            final int own = k;
            LinearLayout g = tile(c, rp, k == 0 ? "Из галереи" : "Живые");
            FrameLayout gbox = new FrameLayout(c);
            GradientDrawable gb = new GradientDrawable();
            gb.setCornerRadius(rad);
            gb.setColor(rp.raised);
            gb.setStroke(Math.max(1, U.dp(c, 1)), rp.hair);
            gbox.setBackground(gb);
            ImageView gi = new ImageView(c);
            android.graphics.drawable.Drawable ic = c.getDrawable(k == 0 ? R.drawable.ui_wallpaper : R.drawable.ui_film).mutate();
            ic.setTint(rp.t2);
            gi.setImageDrawable(ic);
            gi.setScaleType(ImageView.ScaleType.CENTER);
            gbox.addView(gi, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            g.addView(gbox, 0, new LinearLayout.LayoutParams(tw, th));
            g.setOnClickListener(v -> {
                dismiss.run();
                if (own == 0) gallery.run();
                else film.run();
            });
            row.addView(g);
        }

        for (int i = 0; i < Walls.NAMES.length; i++) {
            final int idx = i;
            LinearLayout t = tile(c, rp, Walls.NAMES[i]);
            ImageView iv = new ImageView(c);
            iv.setImageBitmap(Walls.render(i, tw / 2, th / 2, false));
            iv.setScaleType(ImageView.ScaleType.FIT_XY);
            iv.setOutlineProvider(round);
            iv.setClipToOutline(true);
            t.addView(iv, 0, new LinearLayout.LayoutParams(tw, th));
            t.setOnClickListener(v -> pick.pick(idx));
            row.addView(t);
        }
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.bottomMargin = U.dp(c, 16);
        panel.addView(hs, hl);
    }

    private static LinearLayout tile(Context c, Ramp rp, String name) {
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(U.dp(c, 8), 0, U.dp(c, 8), 0);
        TextView label = new TextView(c);
        label.setText(name);
        label.setTextColor(rp.t2);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        label.setPadding(0, U.dp(c, 8), 0, U.dp(c, 4));
        t.addView(label);
        U.pressable(t);
        return t;
    }
}
