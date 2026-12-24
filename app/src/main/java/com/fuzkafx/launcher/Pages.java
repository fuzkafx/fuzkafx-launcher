package com.fuzkafx.launcher;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Builds a page of settings out of rows in rounded groups. A row knows how to read its setting, so
 * after any change the page is brought up to date in place (sync): nothing is built again, rows that
 * make no sense at the moment fold away. The same page can be only read through for the search (index).
 */
final class Pages {
    interface Host {
        /** A setting was changed by a tap (false: a slider is on its way). */
        void changed(boolean settled);

        void open(String page);

        /** The view menus are laid over. */
        FrameLayout over();

        void menu(PickMenu m);
    }

    /** What the search can find: a row of some page, or a hint about something done elsewhere (page is null). */
    static final class Hit {
        final String page, title;
        String words = "", hint;

        Hit(String page, String title) {
            this.page = page;
            this.title = title;
        }
    }

    final class Row {
        final String title;
        final View view;
        private Runnable sync = () -> {};
        private BooleanSupplier when;
        private Hit hit;

        Row(String title, View view) {
            this.title = title;
            this.view = view;
        }

        /** Only there while this is so. */
        Row when(BooleanSupplier w) {
            when = w;
            if (hit != null && !w.getAsBoolean()) index.remove(hit);
            return this;
        }

        /** It stands for its whole page. */
        void whole() { if (hit != null) hit.hint = "Раздел"; }

        /** Other words people look for it by. */
        Row words(String w) {
            if (hit != null) hit.words += " " + w;
            return this;
        }
    }

    private static final class Card {
        final TextView head;
        final LinearLayout box;
        TextView foot;
        final List<Row> rows = new ArrayList<>();

        Card(TextView head, LinearLayout box) {
            this.head = head;
            this.box = box;
        }
    }

    final Kit k;
    private final Host host;
    /** The page being built, null while it is only read through. */
    private LinearLayout list;
    private List<Hit> index;
    private String page;
    private final List<Card> cards = new ArrayList<>();
    private Card card;

    Pages(Kit k, Host host) {
        this.k = k;
        this.host = host;
    }

    void start(LinearLayout list) {
        this.list = list;
        index = null;
        cards.clear();
        card = null;
    }

    /** From here on rows are only noted down for the search. */
    void read(List<Hit> into) {
        index = into;
    }

    void page(String id) { page = id; }

    boolean reading() { return index != null; }

    /** Something done outside the settings, with where to find it. */
    void tip(String title, String words, String hint) {
        if (index == null) return;
        Hit h = new Hit(null, title);
        h.words = words;
        h.hint = hint;
        index.add(h);
    }

    // ---------------------------------------------------------------- groups

    /** A new group; the rows that follow go into it. head: its title above it, or null. */
    void group(String head) {
        if (reading()) return;
        TextView t = null;
        if (head != null) {
            t = k.text(head, 14, k.rp.t2, 600);
            t.setPadding(k.dp(32), k.dp(6), k.dp(32), k.dp(8));
            t.setAccessibilityHeading(true);
            list.addView(t, k.wide(cards.isEmpty() ? 4 : 18));
        }
        LinearLayout box = k.column();
        box.setBackground(Kit.round(k.rp.group, k.dp(26)));
        box.setClipToOutline(true);
        LinearLayout.LayoutParams l = k.wide(head != null ? 0 : cards.isEmpty() ? 4 : 18);
        l.leftMargin = l.rightMargin = k.dp(16);
        list.addView(box, l);
        card = new Card(t, box);
        cards.add(card);
    }

    /** Words under the group. */
    void foot(String words) {
        if (reading() || card == null) return;
        TextView t = k.text(words, 14, k.rp.t2);
        t.setLineSpacing(0, 1.12f);
        t.setPadding(k.dp(32), k.dp(8), k.dp(32), 0);
        list.addView(t, k.wide(0));
        card.foot = t;
    }

    private Row add(Row r) {
        if (card == null) group(null);
        card.rows.add(r);
        card.box.addView(r.view, Kit.lp(Kit.MATCH, Kit.WRAP, 0));
        return r;
    }

    private Row note(String title) {
        Row r = new Row(title, null);
        r.hit = new Hit(page, title);
        index.add(r.hit);
        return r;
    }

    /** Every row as its setting is now. */
    void sync(boolean glide) {
        boolean moved = false;
        for (Card c : cards) for (Row r : c.rows) moved |= (r.when == null || r.when.getAsBoolean()) != (r.view.getVisibility() == View.VISIBLE);
        if (moved && glide && list.isLaidOut()) {
            AutoTransition t = new AutoTransition();
            t.setOrdering(android.transition.TransitionSet.ORDERING_TOGETHER);
            t.setDuration(Motion.medium());
            t.setInterpolator(Motion.EASE);
            // the rows only: what changes by itself (switches, tiles, the preview) has motion of its own
            for (Card c : cards) for (Row r : c.rows) t.excludeChildren(r.view, true);
            TransitionManager.beginDelayedTransition(list, t);
        }
        for (Card c : cards) {
            Row last = null;
            for (Row r : c.rows) {
                boolean on = r.when == null || r.when.getAsBoolean();
                r.view.setVisibility(on ? View.VISIBLE : View.GONE);
                if (!on) continue;
                r.sync.run();
                last = r;
            }
            for (Row r : c.rows) if (r.view instanceof Line) ((Line) r.view).last(r == last);
            int vis = last == null ? View.GONE : View.VISIBLE;
            c.box.setVisibility(vis);
            if (c.head != null) c.head.setVisibility(vis);
            if (c.foot != null) c.foot.setVisibility(vis);
        }
    }

    Row find(String title) {
        for (Card c : cards) for (Row r : c.rows) if (title.equals(r.title) && r.view.getVisibility() == View.VISIBLE) return r;
        return null;
    }

    // ---------------------------------------------------------------- rows

    /** A row with a hairline under it unless it is the last of its group. */
    private static final class Line extends LinearLayout {
        private final Paint p = new Paint();
        private final int inset;
        private boolean last;
        TextView name;

        Line(Kit k, int insetDp) {
            super(k.c);
            inset = k.dp(insetDp);
            p.setColor(k.rp.line);
            setGravity(Gravity.CENTER_VERTICAL);
        }

        void last(boolean on) {
            if (last == on) return;
            last = on;
            invalidate();
        }

        @Override
        protected void dispatchDraw(Canvas c) {
            super.dispatchDraw(c);
            int h = Math.max(1, U.dp(getContext(), 1) / 2);
            if (!last) c.drawRect(inset, getHeight() - h, getWidth(), getHeight(), p);
        }
    }

    private Drawable ripple() {
        return new RippleDrawable(ColorStateList.valueOf(U.alpha(k.rp.t1, 0x16)), null, new ColorDrawable(0xFFFFFFFF));
    }

    /** The name on the left; what is put after it stands at the right end. */
    private Line line(String title, int icon, int iconBg) {
        Line r = new Line(k, icon != 0 ? 60 : 16);
        r.setMinimumHeight(k.dp(icon != 0 ? 54 : 52));
        r.setPadding(k.dp(16), k.dp(6), k.dp(14), k.dp(6));
        if (icon != 0) {
            ImageView i = new ImageView(k.c);
            i.setImageDrawable(k.icon(icon, 0xFFFFFFFF, 20));
            i.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            int pad = k.dp(6);
            i.setPadding(pad, pad, pad, pad);
            i.setBackground(Kit.round(iconBg, k.dp(9)));
            LinearLayout.LayoutParams il = Kit.lp(k.dp(32), k.dp(32), 0);
            il.rightMargin = k.dp(12);
            r.addView(i, il);
        }
        r.name = k.text(title, 17, k.rp.t1);
        r.addView(r.name, Kit.lp(0, Kit.WRAP, 1f));
        return r;
    }

    /** What stands at the right of the name, or under it when it is long (or the text large). */
    private void beside(Line r, View v) {
        r.removeView(r.name);
        r.addView(new Kit.Pair(k, r.name, v, 0), Kit.lp(0, Kit.WRAP, 1f));
    }

    private TextView value() {
        TextView v = k.text("", 16, k.rp.t2);
        v.setMaxLines(2);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setPadding(0, 0, k.dp(2), 0);
        return v;
    }

    private ImageView arrow(int res) {
        ImageView a = k.iconView(res, k.rp.soft, 18);
        a.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return a;
    }

    Row toggle(String title, BooleanSupplier get, Consumer<Boolean> set) {
        if (reading()) return note(title);
        Line r = line(title, 0, 0);
        OneSwitch sw = new OneSwitch(k.c, k.rp);
        sw.setChecked(get.getAsBoolean(), false);
        LinearLayout.LayoutParams sl = Kit.lp(Kit.WRAP, Kit.WRAP, 0);
        sl.leftMargin = k.dp(10);
        r.addView(sw, sl);
        r.setBackground(ripple());
        r.setContentDescription(title);
        Kit.role(r, "android.widget.Switch");
        Row row = add(new Row(title, r));
        row.sync = () -> {
            if (sw.isChecked() != get.getAsBoolean()) sw.setChecked(get.getAsBoolean(), true);
            r.setStateDescription(sw.isChecked() ? "Включено" : "Выключено");
        };
        r.setOnClickListener(v -> {
            boolean on = !get.getAsBoolean();
            sw.setChecked(on, true);
            r.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            set.accept(on);
            host.changed(true);
        });
        return row;
    }

    /** One of a few named values: a menu opens at the row. */
    Row menu(String title, String[] names, IntSupplier get, IntConsumer set) {
        return menu(title, names, null, get, set);
    }

    Row menu(String title, String[] names, Typeface[] faces, IntSupplier get, IntConsumer set) {
        if (reading()) return note(title).words(String.join(" ", names));
        Line r = line(title, 0, 0);
        TextView v = value();
        beside(r, v);
        r.addView(arrow(R.drawable.ui_updown));
        r.setBackground(ripple());
        Kit.role(r, "android.widget.Spinner");
        Row row = add(new Row(title, r));
        row.sync = () -> {
            String now = names[U.clamp(get.getAsInt(), 0, names.length - 1)];
            v.setText(now);
            r.setContentDescription(title + ": " + now);
        };
        r.setOnClickListener(x -> host.menu(PickMenu.open(host.over(), r, k, title, names, faces, get.getAsInt(), n -> {
            if (n == get.getAsInt()) return;
            set.accept(n);
            host.changed(true);
        })));
        return row;
    }

    /** To another page, or something that is done; the present state at the right. */
    Row go(String title, Supplier<String> state, Runnable run) {
        return go(title, 0, 0, state, run);
    }

    Row go(String title, int icon, int iconBg, Supplier<String> state, Runnable run) {
        if (reading()) return note(title);
        Line r = line(title, icon, iconBg);
        TextView v = value();
        beside(r, v);
        r.addView(arrow(R.drawable.ui_chevron));
        r.setBackground(ripple());
        Kit.role(r, "android.widget.Button");
        Row row = add(new Row(title, r));
        row.sync = () -> {
            String now = state == null ? null : state.get();
            v.setText(now == null ? "" : now);
            r.setContentDescription(now == null || now.isEmpty() ? title : title + ": " + now);
        };
        r.setOnClickListener(x -> run.run());
        return row;
    }

    /** Something done with a tap, no page behind it. */
    Row act(String title, int icon, boolean danger, Runnable run) {
        if (reading()) return note(title);
        Line r = line(title, 0, 0);
        if (danger) r.name.setTextColor(k.rp.negative);
        if (icon != 0) r.addView(k.iconView(icon, danger ? k.rp.negative : k.rp.t2, 22));
        r.setBackground(ripple());
        Kit.role(r, "android.widget.Button");
        r.setOnClickListener(x -> run.run());
        return add(new Row(title, r));
    }

    Row slider(String title, int min, int max, String unit, IntSupplier get, IntConsumer set) {
        if (reading()) return note(title);
        Line r = new Line(k, 16);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(k.dp(16), k.dp(12), k.dp(16), k.dp(6));
        LinearLayout head = k.line();
        head.addView(k.text(title, 17, k.rp.t1), Kit.lp(0, Kit.WRAP, 1f));
        TextView v = k.text("", 16, k.rp.t2);
        v.setFontFeatureSettings("tnum");
        v.setPadding(k.dp(10), 0, 0, 0);
        head.addView(v);
        head.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);   // the slider says both
        r.addView(head, Kit.lp(Kit.MATCH, Kit.WRAP, 0));
        Slider s = new Slider(k, title, min, max, get.getAsInt(), unit, k.rp.fill, U.alpha(k.rp.t1, k.rp.dark ? 0x33 : 0x1F), n -> {
            v.setText(n + unit);
            set.accept(n);
            host.changed(false);
        }, () -> host.changed(true));
        r.addView(s, Kit.lp(Kit.MATCH, Kit.WRAP, 0));
        Row row = add(new Row(title, r));
        row.sync = () -> {
            s.set(get.getAsInt());
            v.setText(s.value() + unit);
        };
        return row;
    }

    Row step(String title, int min, int max, IntSupplier get, IntConsumer set) {
        if (reading()) return note(title);
        Line r = line(title, 0, 0);
        Kit.Stepper s = new Kit.Stepper(k, title, min, max, get.getAsInt(), n -> {
            set.accept(n);
            host.changed(true);
        });
        r.addView(s);
        Row row = add(new Row(title, r));
        row.sync = () -> s.set(get.getAsInt());
        return row;
    }

    /** Two or three values side by side. */
    Row segments(String title, String[] names, IntSupplier get, IntConsumer set) {
        if (reading()) return note(title).words(String.join(" ", names));
        Line r = new Line(k, 16);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(k.dp(14), k.dp(12), k.dp(14), k.dp(12));
        TextView t = k.text(title, 17, k.rp.t1);
        t.setPadding(k.dp(2), 0, 0, k.dp(10));
        r.addView(t, Kit.lp(Kit.MATCH, Kit.WRAP, 0));
        Kit.Segments s = new Kit.Segments(k, names, get.getAsInt(), n -> {
            set.accept(n);
            host.changed(true);
        });
        r.addView(s, Kit.lp(Kit.MATCH, Kit.WRAP, 0));
        Row row = add(new Row(title, r));
        row.sync = () -> s.select(get.getAsInt(), true);
        return row;
    }

    /** A choice shown as pictures. The tiles are handed to `made`, which fills them and may do it again. */
    Row tiles(String title, String[] names, int cols, int size, IntSupplier get, IntConsumer set, Consumer<List<Kit.Tile>> made) {
        if (reading()) return note(title).words(String.join(" ", names));
        Line r = new Line(k, 16);
        Kit.Grid g = new Kit.Grid(k.c, cols, k.dp(4), k.dp(12));
        g.setPadding(k.dp(10), k.dp(14), k.dp(10), k.dp(14));
        r.addView(g, Kit.lp(0, Kit.WRAP, 1f));
        List<Kit.Tile> all = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            final int n = i;
            Kit.Tile t = new Kit.Tile(k, names[i], size);
            t.choose(i == get.getAsInt(), false);
            t.setOnClickListener(v -> {
                t.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                set.accept(n);
                host.changed(true);
            });
            g.addView(t);
            all.add(t);
        }
        Row row = add(new Row(title, r));
        row.sync = () -> {
            int now = get.getAsInt();
            for (int i = 0; i < all.size(); i++) if (all.get(i).isSelected() != (i == now)) all.get(i).choose(i == now, true);
        };
        made.accept(all);
        return row;
    }

    /** Anything else as a row. */
    Row custom(String title, View v, Runnable sync) {
        if (reading()) return note(title);
        Row row = add(new Row(title, v));
        if (sync != null) row.sync = sync;
        return row;
    }

    /** Access to something of the phone's: what it gives, and whether it is there. */
    Row access(String title, String what, int icon, BooleanSupplier granted, Runnable open) {
        if (reading()) return note(title).words(what);
        Line r = new Line(k, 16 + 24 + 14);
        r.setMinimumHeight(k.dp(64));
        r.setPadding(k.dp(16), k.dp(10), k.dp(14), k.dp(10));
        r.addView(k.iconView(icon, k.rp.t2, 24));
        LinearLayout w = k.column();
        w.addView(k.text(title, 17, k.rp.t1));
        w.addView(k.text(what, 14, k.rp.t2));
        FrameLayout end = new FrameLayout(k.c);
        ImageView yes = new ImageView(k.c);
        yes.setImageDrawable(k.icon(R.drawable.ui_check, 0xFFFFFFFF, 18));
        yes.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int pad = k.dp(5);
        yes.setPadding(pad, pad, pad, pad);
        GradientDrawable dot = Kit.round(k.rp.dark ? 0xFF22845C : 0xFF1E8A5B, k.dp(14));
        yes.setBackground(dot);
        end.addView(yes, new FrameLayout.LayoutParams(k.dp(28), k.dp(28), Gravity.CENTER));
        TextView no = k.button("Включить", false, open);
        no.setTextColor(k.rp.accent);
        no.setPadding(k.dp(14), k.dp(6), k.dp(14), k.dp(6));
        no.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        end.addView(no, new FrameLayout.LayoutParams(Kit.WRAP, Kit.WRAP, Gravity.CENTER));
        // beside the words as long as they have room for whole words
        LinearLayout.LayoutParams wl = Kit.lp(0, Kit.WRAP, 1f);
        wl.leftMargin = k.dp(14);
        r.addView(new Kit.Pair(k, w, end, Math.round(150 * k.c.getResources().getDisplayMetrics().scaledDensity)), wl);
        r.setBackground(ripple());
        r.setOnClickListener(v -> open.run());
        Kit.role(r, "android.widget.Button");
        Row row = add(new Row(title, r));
        row.sync = () -> {
            boolean on = granted.getAsBoolean();
            yes.setVisibility(on ? View.VISIBLE : View.GONE);
            no.setVisibility(on ? View.GONE : View.VISIBLE);
            r.setContentDescription(title + ". " + what);
            r.setStateDescription(on ? "Есть" : "Нет, нажмите, чтобы включить");
        };
        return row;
    }
}
