package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * All apps: search field, a row of the most used apps, the grid and an
 * alphabet strip on the right. Dragging an icon out puts it on the home screen.
 * While searching: an answer (a sum, money, a number to call), the apps, and under them people,
 * settings and the web.
 */
final class DrawerView extends BlurScene {
    interface Host {
        void onLaunch(Apps.Entry e, View v);

        void onLongPress(Apps.Entry e, View v, float rawX, float rawY);

        void onWebSearch(String query);

        void onOpenSettings();
    }

    private final Apps apps;
    private final Store store;
    private final Host host;
    private final LinearLayout col;
    private final EditText search;
    private final TextView web;
    private final TextView empty;
    /** What the search finds besides apps: answers above them, contacts and settings below. */
    private final LinearLayout quick, found;
    /** Everything under the apps while searching; scrolls. */
    private final android.widget.ScrollView rest;
    private final LinearLayout sug;
    private final FrameLayout body;
    private final GridView grid;
    private final Scrubber scrub;
    private final Adapter adapter = new Adapter();
    private final Map<String, Drawable> icons = new HashMap<>();
    private List<Apps.Entry> shown = new ArrayList<>();
    private int iconPx;
    private int columns = 5;
    private float lastRawX, lastRawY;

    DrawerView(Context c, Apps apps, Store store, Host host) {
        super(c);
        this.apps = apps;
        this.store = store;
        this.host = host;
        iconPx = U.dp(c, 56);
        setClickable(true);   // touches on empty space must not reach the hidden home screen
        // focus rests on the list itself: an EditText that is the first focusable view takes it when
        // the list appears, and the keyboard came up although "open the keyboard" was off
        setFocusable(true);
        setFocusableInTouchMode(true);

        col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        addView(col, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        search = new EditText(c);
        search.setHint("Поиск");
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setPadding(U.dp(c, 16), 0, U.dp(c, 16), 0);
        search.setCompoundDrawablePadding(U.dp(c, 12));
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable s) { refresh(); }
        });
        // the settings icon at the right end of the search field
        search.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_UP
                    && ev.getX() > search.getWidth() - search.getPaddingRight() - U.dp(c, 40)) {
                host.onOpenSettings();
                return true;
            }
            return ev.getActionMasked() == MotionEvent.ACTION_DOWN
                    && ev.getX() > search.getWidth() - search.getPaddingRight() - U.dp(c, 40);
        });
        search.setOnEditorActionListener((v, action, ev) -> {
            // a hardware keyboard calls this for Enter down and up: act once; and an empty field
            // launched the first app of the alphabet
            if (ev != null && ev.getAction() != android.view.KeyEvent.ACTION_UP) return true;
            if (query().isEmpty()) return true;
            if (!shown.isEmpty()) host.onLaunch(shown.get(0), search);
            else if (call != null) openResult(call);
            else host.onWebSearch(search.getText().toString().trim());
            return true;
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, U.dp(c, 48));
        sl.leftMargin = sl.rightMargin = U.dp(c, 12);
        col.addView(search, sl);

        quick = card();
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        ql.topMargin = U.dp(c, 8);
        ql.leftMargin = ql.rightMargin = U.dp(c, 12);
        col.addView(quick, ql);

        LinearLayout below = new LinearLayout(c);
        below.setOrientation(LinearLayout.VERTICAL);
        found = card();
        below.addView(found, new LinearLayout.LayoutParams(ql));
        web = new TextView(c);
        web.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        web.setSingleLine(true);
        web.setEllipsize(android.text.TextUtils.TruncateAt.END);
        web.setPadding(U.dp(c, 16), 0, U.dp(c, 16), 0);
        web.setGravity(Gravity.CENTER_VERTICAL);
        web.setCompoundDrawablePadding(U.dp(c, 12));
        web.setOnClickListener(v -> host.onWebSearch(search.getText().toString().trim()));
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ql);
        wl.height = U.dp(c, 44);
        below.addView(web, wl);
        empty = new TextView(c);
        empty.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
        empty.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        empty.setPadding(U.dp(c, 24), U.dp(c, 32), U.dp(c, 24), U.dp(c, 8));
        empty.setVisibility(GONE);
        below.addView(empty, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        rest = new android.widget.ScrollView(c);
        rest.setVerticalScrollBarEnabled(false);
        rest.setOverScrollMode(OVER_SCROLL_NEVER);
        rest.setClipToPadding(false);
        rest.setVisibility(GONE);
        rest.addView(below);
        rest.setOnTouchListener((v, e) -> {
            restDragged = e.getActionMasked() == MotionEvent.ACTION_MOVE;
            return false;
        });
        rest.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            if (restDragged) hideKeyboard();   // it lies over the lower rows
            if (WallLayer.showing) repaintGlass();
        });

        sug = new LinearLayout(c);
        sug.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        gl.topMargin = U.dp(c, 16);
        gl.rightMargin = U.dp(c, 18);
        col.addView(sug, gl);

        body = new FrameLayout(c);
        grid = new GridView(c);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setVerticalScrollBarEnabled(false);
        grid.setOverScrollMode(OVER_SCROLL_NEVER);
        grid.setClipToPadding(false);
        // icons scrolling up fade out under the frequent row instead of being cut off by a line
        grid.setVerticalFadingEdgeEnabled(true);
        grid.setFadingEdgeLength(U.dp(c, 36));
        grid.setAdapter(adapter);
        grid.setOnTouchListener((v, e) -> {
            lastRawX = e.getRawX();
            lastRawY = e.getRawY();
            return false;
        });
        grid.setOnItemClickListener((p, v, pos, id) -> host.onLaunch(shown.get(pos), v));
        grid.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int state) {
                if (state == SCROLL_STATE_TOUCH_SCROLL) hideKeyboard();
            }
            @Override public void onScroll(AbsListView v, int first, int visible, int total) {
                if (WallLayer.showing) repaintGlass();
            }
        });
        grid.setOnItemLongClickListener((p, v, pos, id) -> {
            host.onLongPress(shown.get(pos), v, lastRawX, lastRawY);
            return true;
        });
        LayoutParams gp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        gp.rightMargin = U.dp(c, 18);
        body.addView(grid, gp);
        scrub = new Scrubber(c);
        body.addView(scrub, new LayoutParams(U.dp(c, 22), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bl.topMargin = U.dp(c, 16);
        col.addView(body, bl);
        col.addView(rest, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        reskin();
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(getContext());
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(0, U.dp(getContext(), 4), 0, U.dp(getContext(), 4));
        l.setVisibility(GONE);
        return l;
    }

    private final Runnable ratesCame = this::refresh;

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        Search.onRates = ratesCame;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (Search.onRates == ratesCame) Search.onRates = null;
    }

    /** Colors follow the wallpaper: call after Look changes. */
    void reskin() {
        Context c = getContext();
        rp = Ramp.wall(c);
        // graphite veil in the wallpaper's own lightness, so the glass icons keep their contrast
        int pct = store.drawerBg();
        setBackgroundColor(U.alpha(rp.bg, WallLayer.showing ? pct * 0xF0 / 100 : 0x80 + pct * 0x70 / 100));
        // glass like the search widget on the home screen
        search.setBackground(new GlassBg(c, 0f, U.dp(c, 24), 0f, false));
        quick.setBackground(new GlassBg(c, 0f, U.dp(c, 24), 0f, false));
        found.setBackground(new GlassBg(c, 0f, U.dp(c, 24), 0f, false));
        search.setTextColor(rp.t1);
        search.setHintTextColor(rp.muted);
        search.setCompoundDrawables(tinted(c, R.drawable.ui_search, rp.muted), null,
                tinted(c, R.drawable.ui_settings, rp.t2), null);
        web.setBackground(new GlassBg(c, 0f, U.dp(c, 24), 0f, false));
        web.setTextColor(rp.t1);
        web.setCompoundDrawables(tinted(c, R.drawable.ui_search, rp.accent), null, null, null);
        icons.clear();
        quick.setTag(null);   // the rows are made again, in the new colours
        found.setTag(null);
        refresh();
    }

    private Ramp rp;

    private static Drawable tinted(Context c, int res, int color) {
        Drawable d = c.getDrawable(res).mutate();
        d.setTint(color);
        int px = U.dp(c, 20);
        d.setBounds(0, 0, px, px);
        return d;
    }

    private void label(TextView t) {
        t.setTextColor(rp.t1);
        t.setShadowLayer(0, 0, 0, 0);
    }

    void setInsets(int l, int t, int r, int b) {
        Context c = getContext();
        col.setPadding(l + U.dp(c, 4), t + U.dp(c, 12), r + U.dp(c, 2), 0);
        bottom = b + U.dp(c, 16);
        scrub.setPadding(0, U.dp(c, 4), 0, bottom);
        shape();
    }

    private boolean listMode, restDragged;
    private int bottom;

    /**
     * While searching the apps take a few rows at the top and everything else goes under them: people
     * are found a moment later, and their rows used to push the apps away from under the finger.
     */
    private void shape() {
        boolean searching = !query().isEmpty();
        LinearLayout.LayoutParams bl = (LinearLayout.LayoutParams) body.getLayoutParams();
        int h = 0;
        if (searching) {
            int across = listMode ? 1 : columns, rows = (shown.size() + across - 1) / across;
            int most = (listMode ? 4 : 2) + (found.getVisibility() == VISIBLE ? 0 : 1);
            h = Math.min(rows, most) * cellHeight();
        }
        float w = searching ? 0f : 1f;
        if (bl.height != h || bl.weight != w) {
            bl.height = h;
            bl.weight = w;
            body.setLayoutParams(bl);
        }
        int pad = searching ? 0 : bottom;
        if (grid.getPaddingBottom() != pad) grid.setPadding(0, 0, 0, pad);
        body.setVisibility(searching && shown.isEmpty() ? GONE : VISIBLE);
        rest.setVisibility(searching ? VISIBLE : GONE);
        // room to scroll the lowest rows out from under the keyboard
        rest.setPadding(0, 0, 0, Math.max(bottom, getHeight() * 2 / 5));
    }

    private int cellHeight() {
        return listMode ? Math.round(iconPx * 0.82f) + U.dp(getContext(), 20) : iconPx + U.dp(getContext(), 36);
    }

    /** Fills a card with rows; the same rows as before stay as they are. */
    private void rows(LinearLayout card, List<Search.Result> list) {
        StringBuilder key = new StringBuilder();
        for (Search.Result r : list) key.append(r.kind).append('|').append(r.title).append('|').append(r.sub).append('\n');
        if (key.toString().equals(card.getTag())) return;
        card.setTag(key.toString());
        card.removeAllViews();
        card.setVisibility(list.isEmpty() ? GONE : VISIBLE);
        Context c = getContext();
        for (final Search.Result r : list) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(U.dp(c, 16), U.dp(c, 10), U.dp(c, 16), U.dp(c, 10));
            android.widget.ImageView ic = new android.widget.ImageView(c);
            int res = r.kind == Search.CONTACT || r.kind == Search.ASK ? R.drawable.ui_person
                    : r.kind == Search.CALL ? R.drawable.ui_call
                    : r.kind == Search.SETTING ? R.drawable.ui_settings : R.drawable.ui_equals;
            if (r.photo != null) {
                ic.setImageBitmap(r.photo);
                ic.setClipToOutline(true);
                ic.setOutlineProvider(new android.view.ViewOutlineProvider() {
                    @Override public void getOutline(View v, android.graphics.Outline o) {
                        o.setOval(0, 0, v.getWidth(), v.getHeight());
                    }
                });
                ic.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            } else {
                Drawable d = c.getDrawable(res).mutate();
                d.setTint(rp.accent);
                ic.setImageDrawable(d);
                ic.setScaleType(android.widget.ImageView.ScaleType.CENTER);
                android.graphics.drawable.GradientDrawable circ = new android.graphics.drawable.GradientDrawable();
                circ.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                circ.setColor(U.alpha(rp.accent, 0x26));
                ic.setBackground(circ);
            }
            row.addView(ic, new LinearLayout.LayoutParams(U.dp(c, 36), U.dp(c, 36)));
            LinearLayout txt = new LinearLayout(c);
            txt.setOrientation(LinearLayout.VERTICAL);
            txt.setPadding(U.dp(c, 14), 0, 0, 0);
            TextView t1 = new TextView(c);
            t1.setText(r.title);
            t1.setTextColor(rp.t1);
            t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, r.kind == Search.ANSWER ? 20 : 15);
            t1.setSingleLine(true);
            t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if (r.kind == Search.ANSWER) t1.setFontFeatureSettings("tnum");
            txt.addView(t1);
            if (r.sub != null && !r.sub.isEmpty()) {
                TextView t2 = new TextView(c);
                t2.setText(r.sub);
                t2.setTextColor(rp.muted);
                t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                t2.setSingleLine(true);
                t2.setEllipsize(android.text.TextUtils.TruncateAt.END);
                txt.addView(t2);
            }
            row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(U.alpha(rp.t1, 0x14)), null, null));
            row.setOnClickListener(v -> openResult(r));
            card.addView(row);
        }
    }

    private void openResult(Search.Result r) {
        Context c = getContext();
        switch (r.kind) {
            case Search.ANSWER: {
                if (!r.title.startsWith("= ")) {   // the rates have not loaded: once more
                    Search.retryRates();
                    refresh();
                    return;
                }
                // the bare number, the way other apps take it: no gaps between thousands, no currency
                String gap = String.valueOf(java.text.DecimalFormatSymbols.getInstance().getGroupingSeparator());
                String v = r.title.substring(2).replaceAll(" [A-Z]{3}$", "").replace(gap, "");
                android.content.ClipboardManager cm = c.getSystemService(android.content.ClipboardManager.class);
                if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("fuzkafx", v));
                android.widget.Toast.makeText(c, "Скопировано: " + v, android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            case Search.ASK:
                if (c instanceof android.app.Activity) {
                    ((android.app.Activity) c).requestPermissions(
                            new String[]{android.Manifest.permission.READ_CONTACTS}, Launcher.ASK_CONTACTS);
                }
                return;
            default:
                if (r.intent == null) {
                    host.onOpenSettings();
                    return;
                }
                try {
                    c.startActivity(r.intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (RuntimeException e) {
                    android.widget.Toast.makeText(c, "Не открывается", android.widget.Toast.LENGTH_SHORT).show();
                }
        }
    }

    /** List view of the app list: icon on the left, the name beside it. */
    private View listRow(Context c, View convert, Drawable d, Apps.Entry e) {
        TextView t;
        int px = Math.round(iconPx * 0.82f);
        if (convert instanceof TextView && "row".equals(convert.getTag())) {
            t = (TextView) convert;
        } else {
            t = new TextView(c);
            t.setTag("row");
            t.setGravity(android.view.Gravity.CENTER_VERTICAL);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
            t.setCompoundDrawablePadding(U.dp(c, 16));
            t.setPadding(U.dp(c, 16), 0, U.dp(c, 16), 0);
            t.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cellHeight()));
        }
        d.setBounds(0, 0, px, px);
        t.setCompoundDrawables(d, null, null, null);
        t.setText(e.label);
        t.setTypeface(Look.labelFont);
        t.setTextColor(rp.t1);
        return t;
    }

    private boolean sized;

    void setIconPx(int px, int cols) {
        int nc = U.clamp(cols, 4, 6);
        boolean list = store.drawerStyle() == 1;
        // the home screen rebuilds on every change: the app list only when its own sizes changed
        if (sized && px == iconPx && nc == columns && list == listMode) return;
        sized = true;
        iconPx = px;
        columns = nc;
        listMode = list;
        grid.setNumColumns(listMode ? 1 : columns);
        icons.clear();
        refresh();
    }

    /** Notification dots changed. */
    void invalidateIcons() {
        grid.invalidateViews();
        for (int i = 0; i < sug.getChildCount(); i++) sug.getChildAt(i).invalidate();
    }

    /** Glass moved over the wallpaper: redraw the tiles without rebinding anything. */
    void repaintGlass() {
        if (getVisibility() != VISIBLE) return;
        search.invalidate();
        web.invalidate();
        quick.invalidate();
        found.invalidate();
        for (int i = 0; i < grid.getChildCount(); i++) grid.getChildAt(i).invalidate();
        for (int i = 0; i < sug.getChildCount(); i++) sug.getChildAt(i).invalidate();
    }

    boolean atTop() {
        return !grid.canScrollVertically(-1) && (rest.getVisibility() != VISIBLE || !rest.canScrollVertically(-1));
    }

    private String query() {
        return search.getText().toString().trim().toLowerCase(Locale.getDefault());
    }

    /** Re-read the app list and apply the current search text. */
    void refresh() {
        long t0 = Perf.now();
        refreshNow();
        Perf.job("Список приложений: обновление", Perf.since(t0));
    }

    /** The apps' icons were made for this state of the app list (see Apps.version). */
    private int iconsOf = -1;
    /** The phone number typed, for the keyboard's search key. */
    private Search.Result call;
    /** People found last: they stay until those for the new text have been read, so the rows do not blink. */
    private List<Search.Result> people = new ArrayList<>();
    private Runnable lookup;

    private void refreshNow() {
        if (iconsOf != apps.version) {
            // an app was updated or renamed: its old picture must not come back from here
            iconsOf = apps.version;
            icons.clear();
        }
        final String typed = search.getText().toString().trim();
        final boolean searching = !typed.isEmpty();
        final boolean byUse = store.drawerSort() == 1;
        final Map<String, ?> use = searching || byUse ? store.usageAll() : null;
        List<Apps.Entry> all;
        if (searching) {
            // hidden apps stay off the list and the home screen, but search still finds them
            all = Names.find(apps.all(), typed, e -> e.label.toString(), e -> count(use, e.key));
        } else {
            all = apps.visible();
            if (byUse) {
                all = new ArrayList<>(all);
                Collections.sort(all, (a, b) -> count(use, b.key) - count(use, a.key));   // stable: A-Z within
            }
        }
        final List<Apps.Entry> out = all;
        shown = out;
        adapter.notifyDataSetChanged();

        final List<Search.Result> answers = new ArrayList<>(), more = new ArrayList<>();
        call = null;
        if (searching) {
            for (Search.Result r : Search.find(getContext(), typed)) {
                (r.kind == Search.ANSWER || r.kind == Search.CALL ? answers : more).add(r);
                if (r.kind == Search.CALL) call = r;
            }
        }
        if (lookup != null) removeCallbacks(lookup);
        if (searching && Search.wantsContacts(typed) && Search.contactsAllowed(getContext())) {
            // contacts are read on another thread (a big phone book made typing stutter) and join
            // the rows when they arrive, if the text is still the same
            final String low = typed.toLowerCase(Locale.getDefault());
            people.removeIf(r -> !(" " + r.title).toLowerCase(Locale.getDefault()).contains(" " + low));
            final Context app = getContext().getApplicationContext();
            lookup = () -> {
                final Runnable mine = lookup;
                new Thread(() -> {
                    final List<Search.Result> got = Search.contacts(app, typed);
                    post(() -> {
                        if (lookup != mine) return;
                        people = got;
                        showFound(more, answers.isEmpty() && out.isEmpty());
                    });
                }, "contacts").start();
            };
            postDelayed(lookup, 120);   // not for every letter of a word typed fast
        } else {
            lookup = null;
            people = new ArrayList<>();
        }
        rows(quick, answers);
        showFound(more, searching && answers.isEmpty() && out.isEmpty());
        if (searching) {
            web.setText("Найти в интернете «" + typed + "»");
            empty.setTextColor(rp.t2);
            empty.setText("Среди приложений нет «" + typed + "»");
            rest.scrollTo(0, 0);
            grid.setSelection(0);
        }
        buildSuggestions(searching ? null : all);

        List<String> letters = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        if (!searching && !byUse) {
            String last = "";
            for (int i = 0; i < out.size(); i++) {
                String s = out.get(i).label.toString().trim();
                String ch = s.isEmpty() ? "#" : s.substring(0, 1).toUpperCase(Locale.getDefault());
                if (!Character.isLetter(ch.charAt(0))) ch = "#";
                if (!ch.equals(last)) {
                    letters.add(ch);
                    starts.add(i);
                    last = ch;
                }
            }
        }
        scrub.set(letters, starts);
    }

    /** People first, then settings; alone: nothing else was found. */
    private void showFound(List<Search.Result> more, boolean alone) {
        List<Search.Result> list = new ArrayList<>(people);
        list.addAll(more);
        rows(found, list);
        empty.setVisibility(alone && list.isEmpty() ? VISIBLE : GONE);
        shape();
    }

    private void buildSuggestions(List<Apps.Entry> all) {
        sug.removeAllViews();
        if (all == null || !store.suggestions()) {
            sug.setVisibility(GONE);
            return;
        }
        final Map<String, ?> use = store.usageAll();
        List<Apps.Entry> top = new ArrayList<>();
        for (Apps.Entry e : all) if (count(use, e.key) > 0) top.add(e);
        Collections.sort(top, (a, b) -> count(use, b.key) - count(use, a.key));
        if (top.isEmpty()) {
            sug.setVisibility(GONE);
            return;
        }
        Context c = getContext();
        for (int i = 0; i < columns; i++) {
            View v;
            if (i < top.size()) {
                final Apps.Entry e = top.get(i);
                TextView t = U.iconView(c, apps.icon(e), e.label, iconPx, true);
                label(t);
                U.pressable(t);
                t.setOnTouchListener((x, ev) -> {
                    lastRawX = ev.getRawX();
                    lastRawY = ev.getRawY();
                    return false;
                });
                t.setOnClickListener(x -> host.onLaunch(e, x));
                t.setOnLongClickListener(x -> {
                    host.onLongPress(e, x, lastRawX, lastRawY);
                    return true;
                });
                v = t;
            } else {
                v = new View(c);
            }
            sug.addView(v, new LinearLayout.LayoutParams(0, iconPx + U.dp(c, 30), 1f));
        }
        sug.setVisibility(VISIBLE);
    }

    private static int count(Map<String, ?> use, String key) {
        Object o = use.get(key);
        return o instanceof Integer ? (Integer) o : 0;
    }

    /** Open the keyboard once on the next open (swipe down to search). */
    boolean searchOnce;

    /** The drawer finished opening. */
    void onOpened() {
        boolean once = searchOnce;
        searchOnce = false;
        if (!store.autoKeyboard() && !once) {
            search.clearFocus();
            requestFocus();
            return;
        }
        search.requestFocus();
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(search, 0);
    }

    /** Called when the drawer is closed: forget the search and hide the keyboard. */
    void reset() {
        if (search.getText().length() > 0) search.setText("");
        else refresh();
        search.clearFocus();
        requestFocus();
        hideKeyboard();
        grid.setSelection(0);
    }

    void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(getWindowToken(), 0);
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            Apps.Entry e = shown.get(pos);
            Context c = parent.getContext();
            Drawable d = icons.get(e.key);
            if (d == null) {
                d = apps.icon(e);
                icons.put(e.key, d);
            }
            if (listMode) return listRow(c, convert, d, e);
            TextView t;
            if (convert instanceof TextView && !"row".equals(convert.getTag())) {
                t = (TextView) convert;
                U.bindIcon(t, d, e.label, iconPx, true);
            } else {
                t = U.iconView(c, d, e.label, iconPx, true);
            }
            label(t);
            int h = cellHeight();
            ViewGroup.LayoutParams lp = t.getLayoutParams();
            if (lp == null || lp.height != h) {
                t.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h));
            }
            return t;
        }
    }

    /** Alphabet strip: slide a finger over it to jump to a letter. */
    private final class Scrubber extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private List<String> letters = new ArrayList<>();
        private List<Integer> starts = new ArrayList<>();
        private int active = -1;

        Scrubber(Context c) {
            super(c);
            p.setTextAlign(Paint.Align.CENTER);
        }

        void set(List<String> l, List<Integer> s) {
            letters = l;
            starts = s;
            active = -1;
            setVisibility(l.size() > 3 ? VISIBLE : INVISIBLE);
            invalidate();
        }

        private float step() {
            float h = getHeight() - getPaddingTop() - getPaddingBottom();
            return Math.min(U.dp(getContext(), 20), h / Math.max(1, letters.size()));
        }

        @Override
        protected void onDraw(Canvas c) {
            if (letters.isEmpty()) return;
            float st = step();
            p.setTextSize(Math.min(U.dp(getContext(), 11), st * 0.85f));
            float x = getWidth() / 2f;
            for (int i = 0; i < letters.size(); i++) {
                p.setColor(i == active ? rp.accent : rp.muted);
                c.drawText(letters.get(i), x, getPaddingTop() + st * (i + 0.75f), p);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (letters.isEmpty()) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    getParent().requestDisallowInterceptTouchEvent(true);
                    // fall through
                case MotionEvent.ACTION_MOVE: {
                    int i = U.clamp((int) ((e.getY() - getPaddingTop()) / step()), 0, letters.size() - 1);
                    if (i != active) {
                        active = i;
                        grid.setSelection(starts.get(i));
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        invalidate();
                    }
                    return true;
                }
                default:
                    active = -1;
                    invalidate();
                    return true;
            }
        }
    }
}
