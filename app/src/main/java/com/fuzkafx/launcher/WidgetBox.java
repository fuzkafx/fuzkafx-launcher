package com.fuzkafx.launcher;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.graphics.Outline;
import android.os.Bundle;
import android.util.SizeF;
import android.util.SparseIntArray;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;

import java.util.ArrayList;

/**
 * Another app's widget, fitted to the place it has on this home screen:
 * - its edges stand where the launcher's own widgets have theirs (Android adds 8 dp of air);
 * - its app is told the true size, so it can send the layout made for it;
 * - in a place smaller than it can live in it is drawn smaller as a whole, not cut off;
 * - a square plate gets the round corners of its neighbours;
 * - its own plate gives way to the launcher's glass (see onGlass);
 * - its Material colours are the launcher's palette, its light or dark version is by the wallpaper.
 */
final class WidgetBox extends AppWidgetHostView {
    /** Makes these for the home screen. */
    static final class Host extends AppWidgetHost {
        Host(Context c, int id) {
            super(c, id);
        }

        @Override
        protected AppWidgetHostView onCreateView(Context c, int id, AppWidgetProviderInfo info) {
            return new WidgetBox(c);
        }
    }

    /** A widget is not drawn smaller than this: past it the words cannot be read, cutting off is the lesser evil. */
    private static final float LEAST = 0.55f;
    static final int RADIUS = 28;

    WidgetBox(Context c) {
        super(c);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), U.dp(getContext(), RADIUS));
            }
        });
        paint();
    }

    @Override
    public void setAppWidget(int id, AppWidgetProviderInfo info) {
        super.setAppWidget(id, info);
        setPadding(0, 0, 0, 0);
    }

    // ---------------------------------------------------------------- size

    /** How much smaller than life the widget is drawn, 1 when it has room enough. */
    private float shrink = 1f;

    /** The smallest place (pixels) the widget says it can live in; 0 when it does not say. */
    private static int least(int resize, int normal, boolean canResize) {
        if (canResize && resize > 0) return Math.min(resize, normal > 0 ? normal : resize);
        return Math.max(0, normal);
    }

    static float shrinkFor(AppWidgetProviderInfo i, int w, int h) {
        if (i == null || w <= 0 || h <= 0) return 1f;
        int mw = least(i.minResizeWidth, i.minWidth, (i.resizeMode & AppWidgetProviderInfo.RESIZE_HORIZONTAL) != 0);
        int mh = least(i.minResizeHeight, i.minHeight, (i.resizeMode & AppWidgetProviderInfo.RESIZE_VERTICAL) != 0);
        float k = 1f;
        if (mw > w) k = Math.min(k, w / (float) mw);
        if (mh > h) k = Math.min(k, h / (float) mh);
        return k > 0.97f ? 1f : Math.max(LEAST, k);
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
        boolean exact = MeasureSpec.getMode(ws) == MeasureSpec.EXACTLY && MeasureSpec.getMode(hs) == MeasureSpec.EXACTLY;
        shrink = exact ? shrinkFor(getAppWidgetInfo(), w, h) : 1f;
        if (shrink == 1f) {
            super.onMeasure(ws, hs);
            return;
        }
        super.onMeasure(MeasureSpec.makeMeasureSpec(Math.round(w / shrink), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.round(h / shrink), MeasureSpec.EXACTLY));
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        // the widget is laid out in the room it needs, and all of it is then scaled into its place
        super.onLayout(changed, l, t, l + Math.round((r - l) / shrink), t + Math.round((b - t) / shrink));
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (shrink == 1f && v.getScaleX() == 1f) continue;
            v.setPivotX(-v.getLeft());
            v.setPivotY(-v.getTop());
            v.setScaleX(shrink);
            v.setScaleY(shrink);
        }
        onGlass();
        tell(Math.round((r - l) / shrink), Math.round((b - t) / shrink));
        boolean square = put.isEmpty() && squarePlate(r - l, b - t);
        if (square != getClipToOutline()) setClipToOutline(square);
    }

    private int toldW, toldH;

    /** The app learns how much room its widget has: it answers with the layout made for that. */
    private void tell(int w, int h) {
        if (w <= 0 || h <= 0 || w == toldW && h == toldH || getAppWidgetId() <= 0) return;
        toldW = w;
        toldH = h;
        float d = getResources().getDisplayMetrics().density;
        final Bundle o = size(w / d, h / d);
        final int id = getAppWidgetId();
        post(() -> {
            try {
                AppWidgetManager.getInstance(getContext()).updateAppWidgetOptions(id, o);
            } catch (RuntimeException ignored) {   // its app has just been removed
            }
        });
    }

    /** What a widget reads about its size: dp, the same upright and on the side - the grid turns with the phone. */
    static Bundle size(float w, float h) {
        Bundle o = new Bundle();
        o.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, (int) w);
        o.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, (int) w);
        o.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, (int) h);
        o.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, (int) h);
        ArrayList<SizeF> one = new ArrayList<>();
        one.add(new SizeF(w, h));
        o.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, one);
        return o;
    }

    /** How many cells a new widget takes: what it asks for, and never less than it can live in. */
    static int cells(int asked, int minResize, int min, float cell, int most) {
        int n = asked > 0 ? asked : (int) Math.ceil(min / cell);
        if (minResize > 0) n = Math.max(n, (int) Math.ceil(minResize / cell - 0.1f));
        return U.clamp(n, 1, most);
    }

    // ---------------------------------------------------------------- look

    /** Its plate fills the whole place and does not round itself: corners are for the launcher to make. */
    private boolean squarePlate(int w, int h) {
        if (getChildCount() == 0) return false;
        View plate = findViewById(android.R.id.background);
        if (plate == null) plate = getChildAt(0);
        // the plate is often a level or two further in
        for (int i = 0; i < 3 && plate.getBackground() == null && !plate.getClipToOutline()
                && plate instanceof ViewGroup && ((ViewGroup) plate).getChildCount() == 1; i++) plate = ((ViewGroup) plate).getChildAt(0);
        if (plate.getClipToOutline() || plate.getBackground() == null) return false;
        return plate.getWidth() * shrink >= w * 0.98f && plate.getHeight() * shrink >= h * 0.98f;
    }

    // ---------------------------------------------------------------- glass

    /** Not on glass: the plate the app has drawn. */
    static final int ITS_OWN = -2;
    private int stand = ITS_OWN;
    /** Set while the widget is drawn into a picture that brings glass of its own. */
    static boolean bare;
    /** The glass put into this widget, and what was there before. */
    private final java.util.LinkedHashMap<View, Sheet> put = new java.util.LinkedHashMap<>();

    /** A view's own background or picture, and the glass in its place (null: it is just taken away). */
    private static final class Sheet {
        android.graphics.drawable.Drawable was, picture, clear;
        Glass glass;
    }

    /** The launcher's glass under a widget: its corners also cut what the widget draws. */
    static final class Glass extends GlassBg {
        private final float rad;

        Glass(Context c, float rad) {
            super(c, 0f, rad, 0f, false);
            this.rad = rad;
            rimInside = true;
        }

        @Override
        public void draw(android.graphics.Canvas c) {
            if (!bare) super.draw(c);
        }

        @Override
        public void getOutline(Outline o) {
            o.setRoundRect(getBounds(), rad);
        }
    }

    /** ITS_OWN, -1 for glass as dense as the icons', or the density in percent. */
    void stand(int on) {
        if (on == stand) return;
        takeOff();
        stand = on;
        onGlass();
        requestLayout();
    }

    /** The whole widget lies on one sheet of glass, as large as itself. */
    boolean onSheet() {
        for (java.util.Map.Entry<View, Sheet> e : put.entrySet()) {
            if (e.getValue().glass != null) return e.getKey().getWidth() * shrink >= getWidth() * 0.95f && e.getKey().getHeight() * shrink >= getHeight() * 0.95f;
        }
        return false;
    }

    void repaint() {
        for (java.util.Map.Entry<View, Sheet> e : put.entrySet()) if (e.getValue().glass != null) e.getKey().invalidate();
    }

    void restyle() {
        for (Sheet s : put.values()) if (s.glass != null) s.glass.restyle();
        repaint();
    }

    private void takeOff() {
        for (java.util.Map.Entry<View, Sheet> e : put.entrySet()) {
            View v = e.getKey();
            Sheet s = e.getValue();
            if (s.glass == null ? v.getBackground() == null : v.getBackground() == s.glass) v.setBackground(s.was);
            if (s.picture != null && ((android.widget.ImageView) v).getDrawable() == s.clear) ((android.widget.ImageView) v).setImageDrawable(s.picture);
        }
        put.clear();
    }

    @Override
    public void updateAppWidget(android.widget.RemoteViews rv) {
        super.updateAppWidget(rv);
        if (put != null) onGlass();   // null: called by the parent's constructor; an update puts the app's plate back
    }

    /**
     * The widget's own plate is found and the launcher's glass put exactly in its place. A widget
     * without a plate (words on the wallpaper) gets a sheet as large as itself, unless it is a
     * picture from edge to edge. Safe to call again: what is done already stays.
     */
    private void onGlass() {
        if (stand == ITS_OWN || getWidth() <= 0 || getHeight() <= 0 || getChildCount() == 0
                || getChildAt(0).getWidth() <= 0) return;   // a new content is not laid out yet
        // views that are gone, or were given their own background again by an update
        java.util.Iterator<java.util.Map.Entry<View, Sheet>> it = put.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<View, Sheet> e = it.next();
            View v = e.getKey();
            boolean here = v == this || inside(v);
            boolean kept = v.getBackground() == e.getValue().glass
                    && (e.getValue().picture == null || ((android.widget.ImageView) v).getDrawable() == e.getValue().clear);
            if (here && kept) continue;
            if (v == this && v.getBackground() == e.getValue().glass) setBackground(null);
            it.remove();
        }
        java.util.List<View> plates = new ArrayList<>();
        boolean[] photo = {false};
        look(getChildAt(0), plates, photo);
        if (!plates.isEmpty() && put.containsKey(this)) {   // the app's plate has come (it was still loading)
            setBackground(null);
            put.remove(this);
        }
        java.util.List<android.graphics.RectF> glass = new ArrayList<>();
        for (java.util.Map.Entry<View, Sheet> e : put.entrySet()) if (e.getValue().glass != null) glass.add(place(e.getKey()));
        for (View v : plates) {
            android.graphics.RectF p = place(v);
            boolean over = false, same = false;
            for (android.graphics.RectF g : glass) {
                if (!g.contains(p.centerX(), p.centerY())) continue;
                over = true;
                same |= p.width() >= g.width() * 0.9f && p.height() >= g.height() * 0.9f;
            }
            if (over && !same) continue;   // a card or a field on the plate: part of the widget
            Sheet s = new Sheet();
            s.was = v.getBackground();
            boolean image = plain(s.was) && v instanceof android.widget.ImageView;
            if (image) {
                s.picture = ((android.widget.ImageView) v).getDrawable();
                // as large as the picture was: a view sized by it must not collapse
                android.graphics.drawable.GradientDrawable clear = new android.graphics.drawable.GradientDrawable();
                clear.setSize(s.picture.getIntrinsicWidth(), s.picture.getIntrinsicHeight());
                clear.setColor(0);
                s.clear = clear;
            }
            if (!over) {
                s.glass = glass(v, image ? s.picture : s.was);
                glass.add(p);
            }
            if (image) ((android.widget.ImageView) v).setImageDrawable(s.clear);
            v.setBackground(s.glass);   // a second plate right on the first one is only taken away
            put.put(v, s);
        }
        if (glass.isEmpty() && !photo[0]) {
            Sheet s = new Sheet();
            s.glass = glass(this, null);
            setBackground(s.glass);
            put.put(this, s);
        }
    }

    private android.graphics.RectF place(View v) {
        spot.set(0, 0, v.getWidth(), v.getHeight());
        if (v != this) offsetDescendantRectToMyCoords(v, spot);
        return new android.graphics.RectF(spot);
    }

    private boolean inside(View v) {
        for (android.view.ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) if (p == this) return true;
        return false;
    }

    private final android.graphics.Rect spot = new android.graphics.Rect();

    /** How much of the widget this view covers: across and down, 0..1. */
    private float[] share(View v) {
        spot.set(0, 0, v.getWidth(), v.getHeight());
        offsetDescendantRectToMyCoords(v, spot);
        return new float[]{spot.width() * shrink / getWidth(), spot.height() * shrink / getHeight()};
    }

    /** The plates in this branch: large enough to be the ground everything else stands on. */
    private void look(View v, java.util.List<View> plates, boolean[] photo) {
        if (v.getVisibility() != VISIBLE || v.getWidth() <= 0 || v.getHeight() <= 0) return;
        float[] at = share(v);
        // a search bar is as wide as its widget and half as high; a strip down the side the other way round
        boolean large = at[0] >= 0.8f && at[1] >= 0.35f || at[1] >= 0.8f && at[0] >= 0.35f;
        if (!large) return;   // nothing in it can be larger
        if (!put.containsKey(v)) {
            android.graphics.drawable.Drawable b = v.getBackground();
            if (b instanceof android.graphics.drawable.BitmapDrawable) photo[0] = true;
            else if (!plain(b)) plates.add(v);
            else if (v instanceof android.widget.ImageView && ((android.widget.ImageView) v).getDrawable() != null) {
                if (ground((android.widget.ImageView) v)) plates.add(v);
                else photo[0] = true;
            }
        }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) look(((ViewGroup) v).getChildAt(i), plates, photo);
    }

    /** A drawn shape (not a photo) laid under other views: a plate made of a picture. */
    private static boolean ground(android.widget.ImageView v) {
        if (v.getDrawable() instanceof android.graphics.drawable.BitmapDrawable || !(v.getParent() instanceof ViewGroup)) return false;
        ViewGroup p = (ViewGroup) v.getParent();
        for (int i = p.indexOfChild(v) + 1; i < p.getChildCount(); i++) if (p.getChildAt(i).getVisibility() == VISIBLE) return true;
        return false;
    }

    /** Nothing to see in this background: none, clear, or only the ripple of a tap. */
    private static boolean plain(android.graphics.drawable.Drawable d) {
        if (d == null) return true;
        if (d instanceof android.graphics.drawable.ColorDrawable) return ((android.graphics.drawable.ColorDrawable) d).getColor() >>> 24 < 8;
        if (d instanceof android.graphics.drawable.RippleDrawable) {
            android.graphics.drawable.RippleDrawable r = (android.graphics.drawable.RippleDrawable) d;
            for (int i = 0; i < r.getNumberOfLayers(); i++) {
                if (r.getId(i) != android.R.id.mask && !plain(r.getDrawable(i))) return false;
            }
            return true;
        }
        if (d instanceof Glass) return true;
        if (d instanceof android.graphics.drawable.StateListDrawable) return plain(d.getCurrent());
        return false;
    }

    private Glass glass(View v, android.graphics.drawable.Drawable was) {
        float rad = U.dp(getContext(), RADIUS);
        float[] at = v == this ? new float[]{1f, 1f} : share(v);
        if (at[1] < 0.95f && was != null) {   // a bar keeps the corners it was drawn with
            Outline o = new Outline();
            if (was.getBounds().isEmpty()) was.setBounds(0, 0, v.getWidth(), v.getHeight());   // not drawn yet
            was.getOutline(o);
            if (o.getRadius() > 0f) rad = o.getRadius();
        }
        if (v != this) rad /= shrink;   // the content is scaled down with its corners
        rad = Math.min(rad, Math.min(v.getWidth(), v.getHeight()) / 2f);
        Glass g = new Glass(getContext(), rad);
        if (stand >= 0) g.density(stand / 40f);
        // Its words were chosen for its plate. Where they would drown in this wallpaper the glass
        // keeps some of the plate's lightness or darkness under them.
        int words = words(this);
        if (words != 0) {
            float l = Look.luminance(words);
            if (l < 0.4f && Look.labelLight) g.tintOverride = 0xFFFFFFFF;
            else if (l > 0.7f && Look.dark()) g.tintOverride = 0xFF000000;
        }
        return g;
    }

    /** The colour of the largest words in the widget, 0 when it has none. */
    private static int words(View v) {
        android.widget.TextView t = largest(v, null);
        return t == null ? 0 : t.getCurrentTextColor();
    }

    private static android.widget.TextView largest(View v, android.widget.TextView best) {
        if (v.getVisibility() != VISIBLE) return best;
        if (v instanceof android.widget.TextView) {
            android.widget.TextView t = (android.widget.TextView) v;
            return t.length() > 0 && (best == null || t.getTextSize() > best.getTextSize()) ? t : best;
        }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) best = largest(((ViewGroup) v).getChildAt(i), best);
        return best;
    }

    private String painted = "";

    /** The palette and the wallpaper as they are now; the widget is drawn anew when they are other ones. */
    void paint() {
        boolean own = Look.ownPalette;
        String now = Look.dark() + "|" + (own ? Look.accent(500) + "|" + Look.accent(100) : "");
        if (now.equals(painted)) return;
        boolean first = painted.isEmpty();
        painted = now;
        try {
            setOnLightBackground(Look.dark());
            if (own) setColorResources(colors());
            else if (!first) resetColorResources();
        } catch (RuntimeException e) {
            android.util.Log.w("fuzkafx", "widget colours: " + e);
        }
    }

    private static final int[] A1 = {android.R.color.system_accent1_50, android.R.color.system_accent1_100,
            android.R.color.system_accent1_200, android.R.color.system_accent1_300, android.R.color.system_accent1_400,
            android.R.color.system_accent1_500, android.R.color.system_accent1_600, android.R.color.system_accent1_700,
            android.R.color.system_accent1_800, android.R.color.system_accent1_900};
    private static final int[] A2 = {android.R.color.system_accent2_50, android.R.color.system_accent2_100,
            android.R.color.system_accent2_200, android.R.color.system_accent2_300, android.R.color.system_accent2_400,
            android.R.color.system_accent2_500, android.R.color.system_accent2_600, android.R.color.system_accent2_700,
            android.R.color.system_accent2_800, android.R.color.system_accent2_900};
    private static final int[] N1 = {android.R.color.system_neutral1_50, android.R.color.system_neutral1_100,
            android.R.color.system_neutral1_200, android.R.color.system_neutral1_300, android.R.color.system_neutral1_400,
            android.R.color.system_neutral1_500, android.R.color.system_neutral1_600, android.R.color.system_neutral1_700,
            android.R.color.system_neutral1_800, android.R.color.system_neutral1_900};

    /** The launcher's palette in the places where widgets look for the system's: accents, and greys with a hint of them. */
    private static SparseIntArray colors() {
        SparseIntArray m = new SparseIntArray();
        for (int i = 0; i < 10; i++) {
            int c = Look.accent(i == 0 ? 50 : i * 100);
            m.put(A1[i], c);
            m.put(A2[i], grey(c, 0.55f));
            m.put(N1[i], grey(c, 0.9f));
        }
        return m;
    }

    /** This much of the colour taken out, as light as before. */
    static int grey(int c, float much) {
        int l = Math.round(255 * Look.luminance(c));
        int r = Math.round(((c >> 16) & 0xFF) * (1 - much) + l * much), g = Math.round(((c >> 8) & 0xFF) * (1 - much) + l * much),
                b = Math.round((c & 0xFF) * (1 - much) + l * much);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }
}
