package com.fuzkafx.launcher;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * An open folder, laid out like One UI: a wide panel over the blurred home screen,
 * the name large at the top left, a "+" to add apps and the apps in four columns.
 */
final class FolderPopup extends FrameLayout {
    final Item folder;
    private final HomeRoot home;
    private final LinearLayout panel;
    private final ScrollView scroll;
    private final GridLayout grid;

    FolderPopup(final HomeRoot home, final Item folder, int screenW, int maxH) {
        super(home.getContext());
        this.home = home;
        this.folder = folder;
        Context c = getContext();
        Ramp rp = Ramp.system(c);
        setBackgroundColor(rp.dark ? 0x40000000 : 0x26FFFFFF);
        setClickable(true);
        setOnClickListener(v -> home.closeFolder());

        int side = U.dp(c, 24);
        int panelW = screenW - 2 * side;
        panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        // clear frosted glass: the blurred wallpaper right behind it, lighter, with a bright rim. (The
        // lens glass of the icons magnified the wallpaper on a panel this big into a different picture.)
        GlassPanel glass = new GlassPanel(c, rp, Surface.FOLDER, folder.color);
        glass.clear = true;
        panel.setBackground(glass);
        panel.setPadding(0, U.dp(c, 8), 0, U.dp(c, 20));
        panel.setClickable(true);

        // header: name on the left, add button on the right
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(U.dp(c, 24), 0, U.dp(c, 12), 0);
        TextView title = new TextView(c);
        title.setText(folder.title);
        title.setTextColor(rp.t1);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setOnClickListener(v -> home.renameFolder(folder));
        head.addView(title, new LinearLayout.LayoutParams(0, U.dp(c, 64), 1f));
        ImageView add = new ImageView(c);
        Drawable plus = c.getDrawable(R.drawable.ui_plus).mutate();
        plus.setTint(rp.t1);
        add.setImageDrawable(plus);
        add.setScaleType(ImageView.ScaleType.CENTER);
        add.setBackground(new RippleDrawable(ColorStateList.valueOf(U.alpha(rp.t1, 0x1F)), null, null));
        add.setContentDescription("Добавить приложения");
        add.setOnClickListener(v -> home.editFolderApps(folder));
        ImageView paint = new ImageView(c);
        Drawable pal = c.getDrawable(R.drawable.ui_wallpaper).mutate();
        pal.setTint(folder.color == 0 ? rp.t1 : folder.color);
        paint.setImageDrawable(pal);
        paint.setScaleType(ImageView.ScaleType.CENTER);
        paint.setBackground(new RippleDrawable(ColorStateList.valueOf(U.alpha(rp.t1, 0x1F)), null, null));
        paint.setContentDescription("Цвет папки");
        paint.setOnClickListener(v -> home.pickFolderColor(folder));
        head.addView(paint, new LinearLayout.LayoutParams(U.dp(c, 48), U.dp(c, 48)));
        head.addView(add, new LinearLayout.LayoutParams(U.dp(c, 48), U.dp(c, 48)));
        panel.addView(head);

        grid = new GridLayout(c);
        int columns = U.clamp(home.store.folderCols(), 3, 5);
        grid.setColumnCount(columns);
        int cellW = (panelW - 2 * U.dp(c, 8)) / columns;
        int iconPx = Math.min(U.dp(c, 60), Math.round(cellW * 0.72f));
        int cellH = iconPx + U.dp(c, 40);
        for (String key : folder.kids) {
            final Apps.Entry e = home.apps.get(key);
            if (e == null) continue;
            Drawable ic = home.apps.icon(e);
            ((GlassBg) ic).frost = false;   // the panel is a solid card, not the wallpaper
            TextView t = U.iconView(c, ic, e.label, iconPx, true);
            t.setTextColor(rp.t1);
            t.setShadowLayer(0, 0, 0, 0);
            t.setTag(key);
            U.pressable(t);
            t.setOnClickListener(v -> {
                home.closeFolder();
                home.L.launch(e, v);
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = cellW;
            lp.height = cellH;
            grid.addView(t, lp);
        }
        int rows = (int) Math.ceil(folder.kids.size() / (float) columns);
        int gridH = Math.min(rows * cellH, Math.max(cellH, maxH - U.dp(c, 200)));
        scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        // icons scrolling under the title fade out instead of being cut by a line
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(U.dp(c, 28));
        scroll.addView(grid);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, gridH);
        sl.leftMargin = sl.rightMargin = U.dp(c, 8);
        panel.addView(scroll, sl);
        addView(panel, new LayoutParams(panelW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    /** Grows out of the folder icon at (x, y). */
    void show(final float x, final float y) {
        setAlpha(0f);
        panel.setScaleX(0.3f);
        panel.setScaleY(0.3f);
        panel.setAlpha(0f);
        for (int i = 0; i < grid.getChildCount(); i++) {
            grid.getChildAt(i).setAlpha(0f);
            grid.getChildAt(i).setScaleX(0.6f);
            grid.getChildAt(i).setScaleY(0.6f);
        }
        panel.post(() -> {
            if (closing) return;   // shut again before the first frame: this would have undone the closing
            panel.setPivotX(x - panel.getLeft());
            panel.setPivotY(y - panel.getTop());
            animate().alpha(1f).setInterpolator(Motion.EASE).setDuration(Motion.medium()).start();
            // the panel grows out of the folder tile, then the icons come out one after another
            panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setInterpolator(Motion.EASE)
                    .setUpdateListener(an -> repaint())   // the glass follows the panel as it grows
                    .setDuration(Motion.slow()).start();
            for (int i = 0; i < grid.getChildCount(); i++) {
                View k = grid.getChildAt(i);
                k.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(Motion.fast() / 2 + U.ms(16L * i))
                        .setInterpolator(Motion.EASE).setDuration(Motion.medium()).start();
            }
        });
    }

    private boolean closing;

    /** The panel's glass and the glass icons on it, drawn again (the wallpaper behind moved). */
    void repaint() {
        panel.invalidate();
        for (int i = 0; i < grid.getChildCount(); i++) grid.getChildAt(i).invalidate();
    }

    static int mix(int a, int b, float f) {
        int ra = (a >> 16) & 0xFF, ga = (a >> 8) & 0xFF, ba = a & 0xFF;
        int rb = (b >> 16) & 0xFF, gb = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | Math.round(ra + (rb - ra) * f) << 16 | Math.round(ga + (gb - ga) * f) << 8
                | Math.round(ba + (bb - ba) * f);
    }

    /** Shrinks back into the folder icon at (x, y), then calls done. */
    void hide(final float x, final float y, final Runnable done) {
        closing = true;
        panel.setPivotX(x - panel.getLeft());
        panel.setPivotY(y - panel.getTop());
        panel.animate().cancel();
        animate().cancel();
        // icons gather toward the tile first, the panel follows them in
        for (int i = 0; i < grid.getChildCount(); i++) {
            View k = grid.getChildAt(i);
            k.animate().cancel();
            k.animate().alpha(0f).scaleX(0.5f).scaleY(0.5f).setStartDelay(0)
                    .setInterpolator(Motion.EASE_IN).setDuration(Motion.fast()).start();
        }
        panel.animate().scaleX(0.25f).scaleY(0.25f).alpha(0f).setInterpolator(Motion.EASE_IN)
                .setUpdateListener(an -> repaint())
                .setDuration(Motion.medium()).start();
        animate().alpha(0f).setInterpolator(Motion.EASE_IN).setDuration(Motion.medium()).withEndAction(done).start();
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        return !closing && super.dispatchTouchEvent(e);
    }

    private long lastReorder;

    RectF panelRect() {
        RectF r = home.rectOf(panel);
        float m = U.dp(getContext(), 12);
        r.inset(-m, -m);
        return r;
    }

    /** While an icon is dragged inside the folder: it takes the place under the finger, the rest slide over. */
    void reorder(View kid, float x, float y) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastReorder < U.ms(260)) return;   // let the icons finish sliding first
        View over = kidAt(x, y);
        if (over == null || over == kid) return;
        lastReorder = now;
        int to = grid.indexOfChild(over);
        int from = grid.indexOfChild(kid);
        if (to < 0 || from < 0 || to == from) return;
        final int n = grid.getChildCount();
        final View[] kids = new View[n];
        final int[][] was = new int[n][];
        for (int i = 0; i < n; i++) {
            kids[i] = grid.getChildAt(i);
            was[i] = new int[]{kids[i].getLeft(), kids[i].getTop()};
        }
        ViewGroup.LayoutParams lp = kid.getLayoutParams();
        GridLayout.LayoutParams fresh = new GridLayout.LayoutParams();
        fresh.width = lp.width;
        fresh.height = lp.height;
        grid.removeView(kid);
        grid.addView(kid, to, fresh);
        String key = (String) kid.getTag();
        folder.kids.remove(key);
        folder.kids.add(Math.min(to, folder.kids.size()), key);
        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        grid.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                grid.getViewTreeObserver().removeOnPreDrawListener(this);
                for (int i = 0; i < n; i++) {
                    View v = kids[i];
                    float dx = was[i][0] - v.getLeft(), dy = was[i][1] - v.getTop();
                    if (dx == 0 && dy == 0) continue;
                    v.animate().cancel();
                    v.setTranslationX(dx);
                    v.setTranslationY(dy);
                    // no delay: the opening animation left each icon a start delay of up to 400 ms
                    v.animate().translationX(0f).translationY(0f).setStartDelay(0)
                            .setInterpolator(Motion.EASE).setDuration(U.ms(220)).start();
                }
                return true;
            }
        });
    }

    /** App icon under (x, y) in HomeRoot coordinates, for dragging it out. */
    View kidAt(float x, float y) {
        // icons scrolled under the title are not there for the finger
        if (!home.rectOf(scroll).contains(x, y)) return null;
        for (int i = 0; i < grid.getChildCount(); i++) {
            View v = grid.getChildAt(i);
            RectF r = home.rectOf(v);
            if (r.contains(x, y)) return v;
        }
        return null;
    }
}
