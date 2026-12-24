package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * "Вид стола": a glass card over the home screen that changes how it looks while it is in sight. Every
 * change is there at once and is kept; "Отмена" takes all of them back. Only black, white and glass on
 * the card itself: it has to go with whatever colour is being tried.
 */
final class DeskPanel extends LinearLayout {
    static final String STYLE = "style", COLOUR = "colour", SHAPE = "shape", DOCK = "dock", EFFECTS = "effects";
    private static final String[] IDS = {STYLE, COLOUR, SHAPE, DOCK, EFFECTS};
    private static final String[] NAMES = {"Стиль", "Цвет", "Форма", "Док", "Эффекты"};
    private static final int[] ICONS = {R.drawable.ui_spark, R.drawable.ui_drop, R.drawable.ui_shape, R.drawable.ui_dock, R.drawable.ui_layers};

    private final HomeRoot home;
    private final Store store;
    private final Kit k;
    private final Ramp rp;
    private final FrameLayout body;
    private final List<ScrollView> tabs = new ArrayList<>();
    private final List<View> buttons = new ArrayList<>();
    private final List<Runnable> syncs = new ArrayList<>();
    /** The names beside the sliders, as wide as this (dp), and the words under the buttons at the bottom. */
    private static final int NAME = 106;
    private final List<TextView> names = new ArrayList<>(), words = new ArrayList<>();
    private final List<Mini.Tiles> pictures = new ArrayList<>();
    private int at = -1;
    /** Everything the panel can change, as it was when it opened. */
    private final Map<String, Object> kept;
    private boolean changed;
    private Mini mini;
    private Mini.Wall wall;

    DeskPanel(HomeRoot home, String tab) {
        super(home.getContext());
        this.home = home;
        store = home.store;
        kept = store.keep(Styles.PANEL);
        Context c = getContext();
        rp = Ramp.plain();
        k = new Kit(c, rp);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setOrientation(VERTICAL);
        setClickable(true);
        setAccessibilityPaneTitle("Вид стола");
        setBackground(new GlassPanel(c, rp, 34));
        setElevation(k.dp(12));
        setClipToOutline(true);
        addView(header(), Kit.lp(Kit.MATCH, Kit.WRAP, 0));
        body = new FrameLayout(c);
        addView(body, Kit.lp(Kit.MATCH, k.dp(210), 0));
        styleTab();
        colourTab();
        shapeTab();
        dockTab();
        effectsTab();
        addView(bar(), Kit.lp(Kit.MATCH, Kit.WRAP, 0));
        Kit.even(names, 15, k.dp(NAME - 4));
        sync();
        show(tab);
    }

    // ---------------------------------------------------------------- the card

    private View header() {
        FrameLayout h = new FrameLayout(k.c);
        h.setPadding(k.dp(6), k.dp(6), k.dp(6), 0);
        TextView title = k.text("Вид стола", 17, rp.t1, 600);
        Kit.fit(title, 11, 17);
        title.setGravity(Gravity.CENTER);
        title.setAccessibilityHeading(true);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(Kit.MATCH, Kit.WRAP, Gravity.CENTER);
        tl.leftMargin = tl.rightMargin = k.dp(96);
        h.addView(title, tl);
        h.addView(word("Отмена", 400, () -> home.closeLook(false)), new FrameLayout.LayoutParams(Kit.WRAP, Kit.WRAP, Gravity.START | Gravity.CENTER_VERTICAL));
        h.addView(word("Готово", 600, () -> home.closeLook(true)), new FrameLayout.LayoutParams(Kit.WRAP, Kit.WRAP, Gravity.END | Gravity.CENTER_VERTICAL));
        return h;
    }

    private TextView word(String s, int weight, Runnable run) {
        TextView t = k.text(s, 16, rp.t1, weight);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(k.dp(44));
        t.setMaxLines(1);
        t.setPadding(k.dp(14), 0, k.dp(14), 0);
        t.setBackground(k.press(0, k.dp(22)));
        t.setOnClickListener(v -> run.run());
        Kit.role(t, "android.widget.Button");
        return t;
    }

    private View bar() {
        LinearLayout b = new LinearLayout(k.c);
        b.setPadding(k.dp(8), k.dp(4), k.dp(8), k.dp(8));
        for (int i = 0; i < IDS.length; i++) {
            final int n = i;
            View t = tabButton(ICONS[i], NAMES[i], () -> {
                if (n != at) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                show(IDS[n]);
                home.lookTab(IDS[n]);
            });
            Kit.role(t, "android.app.ActionBar$Tab");
            buttons.add(t);
            b.addView(t, Kit.lp(0, Kit.WRAP, 1f));
        }
        b.addView(tabButton(R.drawable.ui_settings, "Ещё", () -> {
            home.closeLook(true);
            home.L.showSettings();
        }), Kit.lp(0, Kit.WRAP, 1f));
        return b;
    }

    private View tabButton(int icon, String name, Runnable run) {
        LinearLayout v = k.column();
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.setPadding(0, k.dp(2), 0, k.dp(2));
        ImageView i = new ImageView(k.c);
        i.setImageDrawable(k.icon(icon, rp.t2, 22));
        i.setScaleType(ImageView.ScaleType.CENTER);
        v.addView(i, Kit.lp(k.dp(50), k.dp(30), 0));
        TextView t = k.text(name, 11, rp.t2, 500);
        t.setMaxLines(1);
        words.add(t);
        t.setGravity(Gravity.CENTER);
        v.addView(t, k.wide(2));
        v.setContentDescription(name);
        v.setOnClickListener(x -> run.run());
        U.pressable(v);
        return v;
    }

    /** Opens the tab with this name. */
    void show(String id) {
        int n = 0;
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) n = i;
        if (n == at) return;
        final boolean first = at < 0;
        at = n;
        for (int i = 0; i < tabs.size(); i++) {
            View v = tabs.get(i);
            v.animate().cancel();
            v.setVisibility(i == n ? VISIBLE : GONE);
            if (i != n) continue;
            v.setAlpha(first ? 1f : 0f);
            if (!first) v.animate().alpha(1f).setDuration(Motion.fast()).start();
        }
        for (int i = 0; i < buttons.size(); i++) {
            ViewGroup b = (ViewGroup) buttons.get(i);
            ImageView pic = (ImageView) b.getChildAt(0);
            pic.setImageDrawable(k.icon(ICONS[i], i == n ? rp.t1 : rp.t2, 22));
            pic.setBackground(i == n ? Kit.round(U.alpha(rp.t1, rp.dark ? 0x2B : 0x1A), k.dp(15)) : null);
            ((TextView) b.getChildAt(1)).setTextColor(i == n ? rp.t1 : rp.t2);
            Kit.chosen(b, i == n);
        }
        draw();
    }

    String shown() { return IDS[at]; }

    /**
     * Takes its place on a screen of this size: at the bottom, on a screen on its side at the right end.
     * Returns the height of the card.
     */
    int place(int W, int H, int l, int t, int r, int b) {
        int m = k.dp(8);
        boolean side = side(W, H);
        int w = side ? Math.min(k.dp(400), (W - l - r) * 6 / 10) : Math.min(W - l - r - 2 * m, k.dp(460));
        int room = H - t - b - 2 * m, tall = 0;
        Kit.even(words, 11, (w - k.dp(16)) / words.size() - k.dp(2));
        for (ScrollView s : tabs) {
            View list = s.getChildAt(0);
            list.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            tall = Math.max(tall, list.getMeasuredHeight());
        }
        body.getLayoutParams().height = 0;
        measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int rest = getMeasuredHeight();
        // the home screen has to stay in sight: on an upright screen the card takes little more than half of it
        body.getLayoutParams().height = Math.max(k.dp(80), Math.min(tall, (side ? room : Math.round(room * 0.56f)) - rest));
        body.requestLayout();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, rest + body.getLayoutParams().height,
                side ? Gravity.RIGHT | Gravity.CENTER_VERTICAL : Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.setMargins(l + m, t + m, r + m, b + m);
        setLayoutParams(lp);
        return lp.height;
    }

    static boolean side(int W, int H) { return W > H * 1.15f; }

    // ---------------------------------------------------------------- the parts of a tab

    private LinearLayout tab() {
        LinearLayout l = k.column();
        l.setPadding(k.dp(14), k.dp(4), k.dp(14), k.dp(2));
        ScrollView s = new ScrollView(k.c);
        s.setVerticalScrollBarEnabled(false);
        s.setOverScrollMode(OVER_SCROLL_NEVER);
        s.addView(l);
        s.setVisibility(GONE);
        body.addView(s, new FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH));
        tabs.add(s);
        return l;
    }

    /** One of several looks, by pictures. */
    private List<Kit.Tile> tiles(LinearLayout to, String[] names, int cols, IntSupplier get, IntConsumer set) {
        Kit.Grid g = new Kit.Grid(k.c, cols, k.dp(4), k.dp(8));
        List<Kit.Tile> all = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            final int n = i;
            Kit.Tile t = new Kit.Tile(k, names[i], 48);
            t.setOnClickListener(v -> {
                t.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                set.accept(n);
            });
            t.choose(i == get.getAsInt(), false);
            g.addView(t);
            all.add(t);
        }
        to.addView(g, k.wide(0));
        syncs.add(() -> {
            int now = get.getAsInt();
            for (int i = 0; i < all.size(); i++) if (all.get(i).isSelected() != (i == now)) all.get(i).choose(i == now, true);
        });
        return all;
    }

    /** Name, slider and value in one line. */
    private View slider(String name, int min, int max, String unit, IntSupplier get, IntConsumer set) {
        LinearLayout r = k.line();
        TextView t = k.text(name, 15, rp.t1);
        t.setMaxLines(1);
        names.add(t);
        t.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        r.addView(t, Kit.lp(k.dp(NAME), Kit.WRAP, 0));
        TextView v = k.text("", 14, rp.t2);
        Kit.fit(v, 6, 14);
        v.setGravity(Gravity.END);
        v.setFontFeatureSettings("tnum");
        v.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        Slider s = new Slider(k, name, min, max, get.getAsInt(), unit, rp.fill, U.alpha(rp.t1, 0x33), n -> {
            v.setText(n + unit);
            set.accept(n);
        }, this::settled);
        r.addView(s, Kit.lp(0, Kit.WRAP, 1f));
        r.addView(v, Kit.lp(k.dp(52), Kit.WRAP, 0));
        syncs.add(() -> {
            s.set(get.getAsInt());
            v.setText(s.value() + unit);
        });
        return r;
    }

    /** A place where one of several rows shows, whichever fits what is chosen above. */
    private FrameLayout slot(LinearLayout to) {
        FrameLayout f = new FrameLayout(k.c);
        f.setMinimumHeight(k.dp(44));
        to.addView(f, k.wide(4));
        return f;
    }

    private void into(FrameLayout slot, View v, BooleanSupplier when) {
        slot.addView(v, new FrameLayout.LayoutParams(Kit.MATCH, Kit.WRAP, Gravity.CENTER_VERTICAL));
        syncs.add(() -> v.setVisibility(when.getAsBoolean() ? VISIBLE : GONE));
    }

    private TextView hint(String words) {
        TextView t = k.text(words, 14, rp.t2);
        t.setGravity(Gravity.CENTER);
        t.setPadding(k.dp(8), 0, k.dp(8), 0);
        return t;
    }

    /** On or off, as a word on a plate. */
    private TextView chip(String name, BooleanSupplier on, Runnable flip) {
        TextView t = k.text(name, 15, rp.t1, 500);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(k.dp(38));
        t.setMaxLines(1);
        t.setPadding(k.dp(16), 0, k.dp(16), 0);
        t.setOnClickListener(v -> {
            t.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            flip.run();
        });
        Kit.role(t, "android.widget.ToggleButton");
        syncs.add(() -> {
            boolean now = on.getAsBoolean();
            t.setTextColor(now ? (rp.dark ? 0xFF171717 : 0xFFFFFFFF) : rp.t1);
            t.setBackground(k.press(now ? rp.fill : U.alpha(rp.t1, rp.dark ? 0x24 : 0x14), k.dp(19)));
            t.setStateDescription(now ? "Включено" : "Выключено");
        });
        return t;
    }

    // ---------------------------------------------------------------- the tabs

    private void styleTab() {
        LinearLayout l = tab();
        List<Kit.Tile> t = tiles(l, Styles.NAMES, 5, () -> Styles.current(store), i -> {
            if (i == Styles.PACK) {
                pack();
                return;
            }
            store.putBack(Styles.style(i));
            tap(HomeRoot.ICONS | HomeRoot.GLASS);
        });
        pictures.add(Mini.styles(k, store, t));
        FrameLayout s = slot(l);
        BooleanSupplier glass = () -> store.iconStyle() == 0;
        into(s, slider("Матовость", 0, 100, " %", store::frost, v -> {
            store.setFrost(v);
            slide(HomeRoot.GLASS);
        }), () -> glass.getAsBoolean() && store.glassMode() == 1);
        into(s, slider("Преломление", 0, 100, " %", store::refract, v -> {
            store.setRefract(v);
            slide(HomeRoot.GLASS);
        }), () -> glass.getAsBoolean() && store.glassMode() != 1);
        into(s, plates(), () -> store.iconStyle() == 1);
        Kit.Segments logos = new Kit.Segments(k, new String[]{"Авто", "Белые", "Тёмные", "Цветные"}, store.logoMode(), v -> {
            store.setLogoMode(v);
            tap(HomeRoot.COLOUR | HomeRoot.GLASS);
        });
        syncs.add(() -> logos.select(store.logoMode(), true));
        into(s, logos, () -> store.iconStyle() == 3);
        into(s, hint("Родные значки приложений, форма у всех одна"), () -> store.iconStyle() == 2);
        LinearLayout pack = k.line();
        TextView name = k.text("", 15, rp.t1, 500);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        pack.addView(name, Kit.lp(0, Kit.WRAP, 1f));
        pack.addView(chip("Сменить", () -> false, this::pack), Kit.lp(Kit.WRAP, Kit.WRAP, 0));
        syncs.add(() -> {
            if (store.iconStyle() != 4) return;
            String now = IconPacks.installed(k.c).get(store.iconPack());
            name.setText(now == null ? "Набор не выбран" : now);
        });
        into(s, pack, () -> store.iconStyle() == 4);
    }

    private View plates() {
        Kit.Segments s = new Kit.Segments(k, Styles.PLATES, store.plates(), v -> {
            store.setPlates(v);
            tap(HomeRoot.COLOUR | HomeRoot.GLASS);
        });
        syncs.add(() -> s.select(store.plates(), true));
        return s;
    }

    /** The icon packs: the only one there is at once, several to choose from, none: where to get them. */
    private void pack() {
        Map<String, String> there = IconPacks.installed(k.c);
        if (there.isEmpty()) {
            SettingsActivity.noPacks(home.L);
            return;
        }
        if (there.size() == 1 || store.iconStyle() != 4 && there.containsKey(store.iconPack())) {
            final String pkg = there.size() == 1 ? there.keySet().iterator().next() : store.iconPack();
            IconPacks.ready(k.c, pkg, () -> {
                if (closing) return;
                store.setIconPack(pkg);
                store.setIconStyle(4);
                tap(HomeRoot.ICONS | HomeRoot.GLASS);
            });
            return;
        }
        SettingsActivity.choosePack(home.L, store, () -> tap(HomeRoot.ICONS | HomeRoot.GLASS));
    }

    private void colourTab() {
        LinearLayout l = tab();
        Kit.Grid g = new Kit.Grid(k.c, 6, k.dp(2), k.dp(4));
        List<Kit.Swatch> all = new ArrayList<>();
        for (int i = 0; i < Styles.COLORS.length + 2; i++) {
            final int n = i;
            Kit.Swatch s;
            if (i == 0) s = new Kit.Swatch(k, "Из обоев", Kit.palette(k.c));
            else if (i <= Styles.COLORS.length) s = new Kit.Swatch(k, Styles.COLOR_NAMES[i - 1], Styles.COLORS[i - 1]);
            else {
                s = new Kit.Swatch(k, "Свой цвет", Kit.RAINBOW);
                s.sign(k.c.getDrawable(R.drawable.ui_plus).mutate());
            }
            s.setLayoutParams(new ViewGroup.LayoutParams(k.dp(46), k.dp(46)));
            s.setMinimumHeight(k.dp(46));
            s.setOnClickListener(v -> {
                s.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (n > Styles.COLORS.length) {
                    ownColour();
                    return;
                }
                if (n == 0) store.setColorSource(0);
                else Styles.pick(store, Styles.COLORS[n - 1]);
                tap(HomeRoot.COLOUR | HomeRoot.GLASS);
            });
            g.addView(s);
            all.add(s);
        }
        l.addView(g, k.wide(0));
        syncs.add(() -> {
            int now = store.colorSource() == 0 ? 0 : all.size() - 1;
            for (int i = 0; i < Styles.COLORS.length; i++) if (store.colorSource() == 1 && Styles.COLORS[i] == store.seedColor()) now = i + 1;
            for (int i = 0; i < all.size(); i++) if (all.get(i).isSelected() != (i == now)) all.get(i).choose(i == now, true);
        });

        LinearLayout r = k.line();
        TextView t = k.text("Красить", 15, rp.t1);
        t.setMaxLines(1);
        names.add(t);
        r.addView(t, Kit.lp(k.dp(NAME), Kit.WRAP, 0));
        Kit.Flow f = new Kit.Flow(k.c, k.dp(8));
        f.addView(chip("Стекло", () -> Styles.paintsGlass(store), () -> {
            store.setTint(Styles.paintsGlass(store) ? 1 : 0);
            tap(HomeRoot.GLASS);
        }));
        TextView logos = chip("Логотипы", () -> Styles.paintsLogos(store), () -> {
            store.setLogoMode(Styles.paintsLogos(store) ? 0 : 3);
            tap(HomeRoot.COLOUR | HomeRoot.GLASS);
        });
        syncs.add(() -> logos.setVisibility(Styles.hasLogos(store) ? VISIBLE : GONE));
        f.addView(logos);
        r.addView(f, Kit.lp(0, Kit.WRAP, 1f));
        l.addView(r, k.wide(8));
        FrameLayout s = slot(l);
        into(s, slider("Насыщенность", 5, 80, " %", store::tintPct, v -> {
            store.setTintPct(v);
            slide(HomeRoot.GLASS);
        }), () -> Styles.paintsGlass(store));
        into(s, plates(), () -> !Styles.paintsGlass(store) && store.iconStyle() == 1);
        into(s, hint("Этого же цвета точки уведомлений и кнопки"), () -> !Styles.paintsGlass(store) && store.iconStyle() != 1);
    }

    /** Any colour at all, on the home screen while it is being chosen. */
    private void ownColour() {
        final Map<String, Object> was = store.keep("colorSource", "seedColor", "tint", "logoMode");
        final ColorPicker cp = new ColorPicker(k.c, store.seedColor(), Ramp.system(k.c));
        cp.onColor(c -> {
            Styles.pick(store, c);
            slide(HomeRoot.COLOUR | HomeRoot.GLASS);
        });
        animate().alpha(0f).setDuration(Motion.fast()).start();   // the window with the wheel lies in the same place
        new OneDialog(home.L, "Свой цвет").content(cp).seeThrough().buttons("Отмена", "Готово", () -> {
            Styles.pick(store, cp.color());
            tap(HomeRoot.COLOUR | HomeRoot.GLASS);
        }, false).onDismiss(ok -> {
            animate().alpha(1f).setDuration(Motion.medium()).start();
            if (ok) return;
            store.putBack(was);
            tap(HomeRoot.COLOUR | HomeRoot.GLASS);
        }).show();
    }

    private void shapeTab() {
        LinearLayout l = tab();
        List<Kit.Tile> t = tiles(l, Shapes.NAMES, 4, store::shape, i -> {
            store.setShape(i);
            tap(HomeRoot.GLASS);
        });
        pictures.add(new Mini.Tiles(t, i -> Collections.singletonMap("shape", i), Mini.Tiles.ICON));
        slot(l).addView(slider("Размер", 70, 140, " %", store::iconPct, v -> {
            store.setIconPct(v);
            slide(HomeRoot.SIZE);
        }));
    }

    private void dockTab() {
        LinearLayout l = tab();
        Kit.Segments s = new Kit.Segments(k, new String[]{"Стекло", "Без фона", "Спрятан"}, store.dockStyle(), v -> {
            store.setDockStyle(v);
            tap(HomeRoot.SIZE | HomeRoot.GLASS);
        });
        syncs.add(() -> s.select(store.dockStyle(), true));
        l.addView(s, k.wide(2));
        BooleanSupplier there = () -> store.dockStyle() != 2, plate = () -> store.dockStyle() == 0;
        LinearLayout n = k.line();
        n.setMinimumHeight(k.dp(44));
        n.addView(k.text("Значков в ряду", 15, rp.t1), Kit.lp(0, Kit.WRAP, 1f));
        Kit.Stepper st = new Kit.Stepper(k, "значков в доке", 3, 7, store.dockCols(), v -> {
            store.setDockCols(v);
            tap(HomeRoot.PLACES);
        });
        syncs.add(() -> st.set(store.dockCols()));
        n.addView(st);
        l.addView(n, k.wide(4));
        View h = slider("Высота", 64, 120, "", store::dockHeight, v -> {
            store.setDockHeight(v);
            slide(HomeRoot.SIZE);
        }), m = slider("Отступ снизу", 0, 40, "", store::dockMargin, v -> {
            store.setDockMargin(v);
            slide(HomeRoot.SIZE);
        }), r = slider("Скругление", 0, 48, "", store::dockRadius, v -> {
            store.setDockRadius(v);
            slide(HomeRoot.GLASS);
        });
        l.addView(h);
        l.addView(m);
        l.addView(r);
        TextView gone = hint("Док спрятан, на столе больше места");
        gone.setPadding(0, k.dp(40), 0, 0);
        l.addView(gone, k.wide(0));
        syncs.add(() -> {
            for (View v : new View[]{n, h, m}) v.setVisibility(there.getAsBoolean() ? VISIBLE : GONE);
            r.setVisibility(plate.getAsBoolean() ? VISIBLE : GONE);
            gone.setVisibility(there.getAsBoolean() ? GONE : VISIBLE);
        });
    }

    private void effectsTab() {
        LinearLayout l = tab();
        List<Kit.Tile> t = tiles(l, SettingsActivity.TURNS, 5, store::pageEffect, i -> {
            store.setPageEffect(i);
            changed = true;
            sync();
            home.turnDemo();
        });
        for (int i = 0; i < t.size(); i++) t.get(i).pic.show(new SettingsActivity.Turn(i, rp.t1));
        l.addView(slider("Параллакс", 0, 100, " %", () -> store.parallax() ? store.parallaxPct() : 0, v -> {
            store.setParallax(v > 0);
            if (v > 0) store.setParallaxPct(v);
            slide(0);
            home.L.parallaxChanged();
        }), k.wide(6));
        l.addView(slider("Глубина", 0, 100, " %", store::depthPct, v -> {
            store.setDepthPct(v);
            slide(0);
        }));
        l.addView(slider("Затемнение", 0, 80, " %", store::homeDim, v -> {
            store.setHomeDim(v);
            slide(0);
        }));
    }

    // ---------------------------------------------------------------- changes

    /** Something was chosen with a tap: the home screen turns into it softly. */
    private void tap(int what) {
        changed = true;
        home.tuneSoftly(what);
        settled();
    }

    /** A slider is on its way: the home screen follows on the next frame. */
    private void slide(int what) {
        changed = true;
        home.tune(what);
    }

    private void settled() {
        sync();
        if (mini != null) mini.forget();
        for (Mini.Tiles t : pictures) t.again();
        removeCallbacks(next);
        postDelayed(next, 260);   // the home screen first, the small pictures after it
    }

    private void sync() {
        for (Runnable r : syncs) r.run();
    }

    boolean changed() { return changed; }

    /** All settings of the panel as they were when it opened. */
    void takeBack() { store.putBack(kept); }

    // ---------------------------------------------------------------- the small pictures

    private void draw() {
        removeCallbacks(next);
        postOnAnimation(next);
    }

    private final Runnable next = new Runnable() {
        @Override public void run() {
            if (!isAttachedToWindow()) return;
            if (home.lookMoves()) {   // the card or the home screen is still on its way
                postDelayed(this, 60);
                return;
            }
            // the tab in sight first
            Mini.Tiles t = STYLE.equals(shown()) ? pictures.get(0) : SHAPE.equals(shown()) ? pictures.get(1) : null;
            if (t == null) return;
            if (mini == null) {
                mini = new Mini(k.c, Apps.like(home.L), Mini.screen(home.L));
                wall = Mini.Wall.now(k.c);
            }
            long until = SystemClock.uptimeMillis() + 5;
            do {
                if (!mini.work(until) && !t.next(mini, wall)) return;
            } while (SystemClock.uptimeMillis() < until);
            postOnAnimation(this);
        }
    };

    /** The wallpaper is another one. */
    void newWall() {
        wall = Mini.Wall.now(k.c);
        for (Mini.Tiles t : pictures) t.again();
        draw();
    }

    // ---------------------------------------------------------------- the finger

    private final int slop;
    private VelocityTracker speed;
    private float downX, downY;
    private boolean dragged;
    boolean closing;

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (closing) return true;   // on its way out it keeps the touches: they fell through to the icons
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (speed != null) speed.recycle();
            speed = VelocityTracker.obtain();
            downX = e.getRawX();
            downY = e.getRawY();
            dragged = false;
        }
        // on the screen, not in the card: the card itself moves under the finger
        MotionEvent raw = MotionEvent.obtain(e);
        raw.setLocation(e.getRawX(), e.getRawY());
        if (speed != null) speed.addMovement(raw);
        raw.recycle();
        return super.dispatchTouchEvent(e);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE) maybeDrag(e);
        return dragged;
    }

    /** A swipe down takes the card along, unless the tab under the finger can still scroll up. */
    private void maybeDrag(MotionEvent e) {
        if (dragged || side(home.getWidth(), home.getHeight())) return;
        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
        if (dy <= slop || dy <= Math.abs(dx) * 1.5f || tabs.get(at).getScrollY() > 0) return;
        dragged = true;
        downY += slop;
        home.lookStop();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_MOVE) {
            maybeDrag(e);
            if (dragged) home.lookDown(Math.max(0f, e.getRawY() - downY));
        } else if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) && dragged) {
            dragged = false;
            speed.computeCurrentVelocity(1000);
            float v = a == MotionEvent.ACTION_UP ? speed.getYVelocity() : 0f;
            boolean away = v > k.dp(500) || v > -k.dp(200) && getTranslationY() > getHeight() * 0.35f;
            home.lookLet(away, v);
        }
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(next);
        if (speed != null) speed.recycle();
        speed = null;
    }
}
