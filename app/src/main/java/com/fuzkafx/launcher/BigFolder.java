package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * A large folder, like One UI 9: any size from 1 x 2 up (a square, a long strip, a column), its
 * apps right on it and opened with one tap. As many as fit are shown; when there are more, the
 * last place shows the rest in miniature and opens the folder.
 */
final class BigFolder extends LinearLayout {
    interface Host {
        void launch(Apps.Entry e, View from);

        void open(Item folder, View from);
    }

    private final Grid grid;

    BigFolder(Context c, Item f, Apps apps, boolean label, Host host) {
        super(c);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        grid = new Grid(c);
        if (Look.bigPlate == 0) {
            GlassBg plate = GlassBg.plate(c, U.dp(c, Look.bigRadius), Look.bigGlass / 40f);
            plate.rimInside = true;
            plate.frost = true;   // the plate is a lens over the wallpaper too
            if (f.color != 0) plate.tintOverride = f.color;
            grid.plate = plate;
            plate.setCallback(grid);
        }
        addView(grid, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        List<Apps.Entry> list = new ArrayList<>();
        for (String k : f.kids) {
            Apps.Entry e = apps.get(k);
            if (e != null) list.add(e);
        }
        for (int i = 0; i < Math.min(list.size(), 40); i++) {
            final Apps.Entry e = list.get(i);
            ImageView iv = new ImageView(c);
            Drawable d = apps.icon(e);
            lens((GlassBg) d);
            iv.setImageDrawable(d);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setContentDescription(e.label);
            U.pressable(iv);
            iv.setOnClickListener(v -> host.launch(e, v));
            grid.addView(iv);
        }
        // the "more" place: the apps that do not fit, in miniature (filled in when the size is known)
        grid.more = new ImageView(c);
        grid.more.setScaleType(ImageView.ScaleType.FIT_CENTER);
        U.pressable(grid.more);
        grid.more.setOnClickListener(v -> host.open(f, this));
        grid.addView(grid.more);
        grid.list = list;
        grid.apps = apps;
        if (label) {
            TextView t = new TextView(c);
            t.setText(f.title);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setGravity(Gravity.CENTER);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Look.labelSp);
            U.styleLabel(t);
            t.setPadding(0, U.dp(c, 4), 0, 0);
            t.setOnClickListener(v -> host.open(f, this));
            addView(t, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private void lens(GlassBg g) { grid.lens(g); }

    private int spanW, spanH, iconPx, lineH;
    private boolean labelled;

    /**
     * Home screen use: the folder spans spanW x spanH cells whose icons are iconPx big. The plate
     * then lines up with the icons around it (edges where the neighbours' icons are), instead of
     * filling the whole cells with their label room.
     */
    void setCells(int spanW, int spanH, int iconPx, boolean labels) {
        this.spanW = spanW;
        this.spanH = spanH;
        this.iconPx = iconPx;
        this.labelled = labels;
        requestLayout();
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        if (iconPx > 0 && spanW > 0 && spanH > 0) {
            int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
            int inset = U.dp(getContext(), 2);
            float cw = (w + 2f * inset) / spanW, ch = (h + 2f * inset) / spanH;
            if (lineH == 0) {   // measured once, not on every layout pass
                TextView probe = new TextView(getContext());
                probe.setTextSize(TypedValue.COMPLEX_UNIT_SP, Look.labelSp);
                lineH = probe.getLineHeight();
            }
            int text = labelled ? U.dp(getContext(), 4) + lineH : 0;
            int side = Math.max(0, Math.round((cw - iconPx) / 2f) - inset);
            int vert = Math.max(0, Math.round((ch - iconPx - text) / 2f) - inset);
            // without a name under the folder the label room of the last row stays empty too
            int bottom = vert + (getChildCount() > 1 ? 0 : text);
            setPadding(side, vert, side, bottom);
        }
        super.onMeasure(ws, hs);
    }

    /** The look has changed: the same views take it on. icons: the icons themselves are other ones now. */
    void restyle(boolean icons) {
        if (grid.plate instanceof GlassBg) ((GlassBg) grid.plate).restyle(U.dp(getContext(), Look.bigRadius), Look.bigGlass / 40f);
        for (int i = 0; i < grid.getChildCount(); i++) {
            ImageView v = (ImageView) grid.getChildAt(i);
            if (icons && v != grid.more) {
                Drawable d = grid.apps.icon(grid.list.get(i));
                lens((GlassBg) d);
                v.setImageDrawable(d);
            } else if (v.getDrawable() instanceof GlassBg) {
                lens((GlassBg) v.getDrawable());
                ((GlassBg) v.getDrawable()).restyle();
            }
        }
        if (icons) {   // the ones that do not fit are drawn into one picture: it is made again too
            grid.shownMoreFor = -1;
            grid.requestLayout();
        }
        repaint();
    }

    /** The light on the glass moved (tilt): repaint the plate and the small icons. */
    void repaint() {
        grid.invalidate();
        for (int i = 0; i < grid.getChildCount(); i++) grid.getChildAt(i).invalidate();
    }

    /** "+N" on a small glass plate: how many more apps the folder holds. */
    private static final class Count extends GlassBg {
        private final String text;
        private final android.graphics.Paint tp = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        Count(Context c, String text) {
            super(c, 0.3f, 0f, 0.04f, true);
            this.text = text;
            tp.setColor(0xFFFFFFFF);
            tp.setTextAlign(android.graphics.Paint.Align.CENTER);
            tp.setTypeface(android.graphics.Typeface.create(Look.labelFont, android.graphics.Typeface.BOLD));
            tp.setShadowLayer(4f, 0f, 1f, 0x55000000);
        }

        @Override
        public void draw(Canvas c) {
            super.draw(c);
            android.graphics.Rect b = getBounds();
            tp.setTextSize(b.height() * (text.length() > 3 ? 0.3f : 0.36f));
            c.drawText(text, b.exactCenterX(), b.exactCenterY() - (tp.descent() + tp.ascent()) / 2f, tp);
        }
    }

    /** Icons on an even grid that fills the plate, with room at the edges for its rounded corners. */
    private static final class Grid extends ViewGroup {
        Drawable plate;
        ImageView more;
        List<Apps.Entry> list;
        Apps apps;
        private int gc = 1, gr = 1, shownMoreFor = -1;

        Grid(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        /** The icon's own glass: a lens over the wallpaper and the folder's glass, or only a rim on the folder's. */
        void lens(GlassBg g) {
            g.frost = Look.bigLens;
            g.under = Look.bigLens && plate instanceof GlassBg ? (GlassBg) plate : null;
        }

        private int pad(int w, int h) {
            // never less than the corner needs, so icons stay inside the rounded plate
            int corner = Math.round(U.dp(getContext(), Look.bigRadius) * 0.3f);
            return Math.max(Math.max(U.dp(getContext(), 8), corner), Math.round(Math.min(w, h) * Look.bigPad / 100f));
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
            setMeasuredDimension(w, h);
            int pad = pad(w, h);
            int iw = Math.max(1, w - 2 * pad), ih = Math.max(1, h - 2 * pad);
            // cells about the size of a third of a home cell pair: as many as fit, columns and rows
            float per = new float[]{2.2f, 3f, 4f}[U.clamp(Look.bigCells, 0, 2)];
            float target = Math.max(U.dp(getContext(), Look.bigCells == 2 ? 34 : 44), Math.min(iw, ih) / per);
            if (Math.min(iw, ih) < target * 1.5f) target = Math.min(iw, ih);   // a strip: one row or column
            gc = Math.max(1, Math.round(iw / target));
            gr = Math.max(1, Math.round(ih / target));
            int cell = Math.min(iw / gc, ih / gr);
            int icon = Math.round(cell * Look.bigIconPct / 100f);
            int apps = getChildCount() - 1;   // the last child is "more"
            int places = gc * gr;
            // by the folder's real size: only the first 40 apps have views, the rest must still be
            // reachable through "more" (a tall folder with 40+ places hid them)
            int total = list != null ? list.size() : apps;
            boolean overflow = total > places;
            int shown = Math.min(apps, overflow ? places - 1 : total);
            for (int i = 0; i < apps; i++) getChildAt(i).setVisibility(i < shown ? VISIBLE : GONE);
            more.setVisibility(overflow ? VISIBLE : GONE);
            if (overflow && shownMoreFor != shown) {
                shownMoreFor = shown;
                List<Drawable> minis = new ArrayList<>();
                List<String> pkgs = new ArrayList<>();
                for (int i = shown; i < list.size(); i++) {
                    minis.add(this.apps.mini(list.get(i)));
                    pkgs.add(list.get(i).pkgKey);
                }
                if (Look.bigMore == 1) {
                    Count n = new Count(getContext(), "+" + (list.size() - shown));
                    lens(n);
                    more.setImageDrawable(n);
                } else {
                    FolderIcon fi = new FolderIcon(getContext(), minis, pkgs, 0);
                    lens(fi);
                    more.setImageDrawable(fi);
                }
                more.setContentDescription("Ещё " + (list.size() - shown));
            }
            for (int i = 0; i < getChildCount(); i++) {
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(icon, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(icon, MeasureSpec.EXACTLY));
            }
        }

        @Override
        protected void onLayout(boolean ch, int l, int t, int r, int b) {
            int w = r - l, h = b - t;
            int pad = pad(w, h);
            int iw = w - 2 * pad, ih = h - 2 * pad;
            float cw = iw / (float) gc, chh = ih / (float) gr;
            int k = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() != VISIBLE) continue;
                int col = k % gc, row = k / gc;
                k++;
                int cx = Math.round(pad + col * cw + (cw - v.getMeasuredWidth()) / 2f);
                int cy = Math.round(pad + row * chh + (chh - v.getMeasuredHeight()) / 2f);
                v.layout(cx, cy, cx + v.getMeasuredWidth(), cy + v.getMeasuredHeight());
            }
            if (plate != null) plate.setBounds(0, 0, w, h);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (plate != null) plate.draw(c);
        }

        @Override
        protected boolean verifyDrawable(Drawable who) {
            return who == plate || super.verifyDrawable(who);
        }
    }
}
