package com.fuzkafx.launcher;

import android.app.Activity;
import android.app.NotificationManager;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimation;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The launcher's settings: a list like on an iPhone, coloured signs on the left, the present value on
 * the right, a search at the bottom. What the home screen looks like is chosen by pictures: here, in
 * the themes, or in the panel right over the home screen (DeskPanel).
 */
public final class SettingsActivity extends Activity implements Pages.Host {
    private Store store;
    private Ramp rp;
    private Kit k;
    private Pages pages;

    private FrameLayout root;
    private ScrollView scroll;
    private LinearLayout list;
    /** Lies over the top of the page: the bar with the name, and under it the example that stays in sight. */
    private LinearLayout head;
    private FrameLayout bar;
    private TextView barTitle;
    private ImageView back;
    private FrameLayout preview;
    /** The page fades away under the search field. */
    private View veil;
    private LinearLayout find;
    private EditText query;
    private ImageView wipe;
    private ScrollView foundBox;
    private LinearLayout found;

    /** The open page (see PAGES), null for the first one. */
    private String section;
    /** How far the page was scrolled before the screen turned or the dark theme came on, -1: a new page. */
    private int turnedY = -1;
    private boolean switching;
    private Apps previewApps;
    private Mini mini;
    private Mini.Wall wall;
    private PickMenu menu;
    private int insetB, imeB;

    /** Each page: its name in the bar and the page it is opened from. */
    private static final String[][] PAGES = {
            {"themes", "Темы", null}, {"icons", "Значки", null}, {"shine", "Блик и кромка", "icons"},
            {"colors", "Цвета", null}, {"fonts", "Подписи", null}, {"home", "Главный экран", null},
            {"layout", "Макет", "home"}, {"dock", "Док", null}, {"drawer", "Список приложений", null},
            {"lock", "Экран блокировки", null}, {"folders", "Папки и виджеты", null}, {"gestures", "Жесты и эффекты", null},
            {"blur", "Точная настройка", "gestures"}, {"access", "Доступы и копия", null},
            {"dev", "Для разработчика", "access"}};

    private static String[] pageOf(String id) {
        for (String[] p : PAGES) if (p[0].equals(id)) return p;
        return null;
    }

    // ------------------------------------------------------------------ the frame

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        Look.update(this, store);
        Backup.watch(this);
        if (state != null) {
            section = state.getString("section");
            turnedY = state.getInt("y", -1);
            themeAt = state.getInt("theme", -1);
            themeWalls = state.getBoolean("themeWalls");
            // what the screen was opened for is done already
            getIntent().removeExtra("section");
        }
        if (pageOf(section) == null) section = null;
        skin();
        root = new FrameLayout(this);
        setContentView(root);   // the window's bars can only be asked for once it has a view
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarContrastEnforced(false);

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        list = k.column();
        scroll.addView(list);
        root.addView(scroll);
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> onScrolled(y));

        foundBox = new ScrollView(this);
        foundBox.setVerticalScrollBarEnabled(false);
        foundBox.setOverScrollMode(View.OVER_SCROLL_NEVER);
        foundBox.setClipToPadding(false);
        foundBox.setVisibility(View.GONE);
        found = k.column();
        foundBox.addView(found);
        foundBox.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_MOVE && imeB > insetB) hideKeyboard();   // it lies over the lower rows
            return false;
        });
        root.addView(foundBox);

        head = k.column();
        bar = new FrameLayout(this);
        back = new ImageView(this);
        bar.addView(back, new FrameLayout.LayoutParams(k.dp(44), k.dp(44), Gravity.CENTER_VERTICAL | Gravity.START));
        barTitle = k.text("", 18, rp.t1, 600);
        Kit.fit(barTitle, 12, 18);
        barTitle.setGravity(Gravity.CENTER);
        barTitle.setAccessibilityHeading(true);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(Kit.MATCH, Kit.WRAP, Gravity.CENTER);
        tl.leftMargin = tl.rightMargin = k.dp(56);
        bar.addView(barTitle, tl);
        head.addView(bar, Kit.lp(Kit.MATCH, k.dp(56), 0));
        LinearLayout.LayoutParams bl = (LinearLayout.LayoutParams) bar.getLayoutParams();
        bl.leftMargin = bl.rightMargin = k.dp(14);
        preview = new FrameLayout(this);
        preview.setClipToOutline(true);
        head.setClickable(true);   // the page under it does not get its touches
        root.addView(head, new FrameLayout.LayoutParams(Kit.MATCH, Kit.WRAP, Gravity.TOP));

        buildFind();
        paint();

        root.setOnApplyWindowInsetsListener((v, in) -> {
            Insets s = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            root.setPadding(s.left, s.top, s.right, 0);
            insetB = s.bottom;
            if (!imeMoves) keyboard(in.getInsets(WindowInsets.Type.ime()).bottom);
            room();
            return WindowInsets.CONSUMED;
        });
        root.setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(WindowInsetsAnimation.Callback.DISPATCH_MODE_STOP) {
            @Override public void onPrepare(WindowInsetsAnimation a) {
                if ((a.getTypeMask() & WindowInsets.Type.ime()) != 0) imeMoves = true;
            }
            @Override public WindowInsets onProgress(WindowInsets in, List<WindowInsetsAnimation> running) {
                if (imeMoves) keyboard(in.getInsets(WindowInsets.Type.ime()).bottom);
                return in;
            }
            @Override public void onEnd(WindowInsetsAnimation a) {
                if ((a.getTypeMask() & WindowInsets.Type.ime()) == 0) return;
                imeMoves = false;
                WindowInsets in = root.getRootWindowInsets();
                if (in != null) keyboard(in.getInsets(WindowInsets.Type.ime()).bottom);
                // put away with nothing typed: the search is over, or "Back" would first have to leave the field
                if (in != null && imeB == 0 && query.length() == 0) query.clearFocus();
                room();
            }
        });
        build();
    }

    private boolean imeMoves;

    /** The colours of the page: the phone's dark mode and the palette. */
    private void skin() {
        rp = Ramp.system(this);
        k = new Kit(this, rp);
    }

    private void paint() {
        root.setBackgroundColor(rp.page);
        foundBox.setBackgroundColor(rp.page);
        barTitle.setTextColor(rp.t1);
        back.setImageDrawable(k.icon(R.drawable.ui_back, rp.t1, 24));
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setBackground(k.press(rp.group, k.dp(22)));
        back.setContentDescription("Назад");
        back.setOnClickListener(v -> onBackPressed());
        WindowInsetsController c = getWindow().getInsetsController();
        int dark = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        if (c != null) c.setSystemBarsAppearance(rp.dark ? 0 : dark, dark);
    }

    /** Room under the page for the navigation bar, and for the search field where there is one. */
    private void room() {
        int b = insetB + k.dp(28) + (section == null ? k.dp(68) : 0);
        scroll.setPadding(0, 0, 0, b);
        foundBox.setPadding(0, k.dp(8), 0, Math.max(insetB, imeB) + k.dp(84));
        FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) find.getLayoutParams();
        int m = insetB + k.dp(12);
        if (l.bottomMargin != m) {
            l.bottomMargin = m;
            find.setLayoutParams(l);
        }
        veil.getLayoutParams().height = insetB + k.dp(12 + 52 + 26);
        veil.requestLayout();
    }

    private void keyboard(int height) {
        imeB = height;
        find.setTranslationY(-Math.max(0, height - insetB));
        veil.setTranslationY(find.getTranslationY());
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("section", section);
        out.putInt("y", scroll.getScrollY());
        out.putInt("theme", carousel == null ? themeAt : carousel.currentPage());
        out.putBoolean("themeWalls", themeWalls);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);   // a page asked for while the settings are already open
    }

    private boolean started;

    @Override
    protected void onResume() {
        super.onResume();
        String want = getIntent().getStringExtra("section");
        getIntent().removeExtra("section");
        previewApps = null;   // apps may have come and gone while the settings were in the background
        mini = null;
        wall = null;
        Look.update(this, store);
        WallLayer live = WallLayer.current;
        WallLayer.news = wallCame;
        // the permission for the wallpaper has just been given: the launcher itself is not in front to read it
        if (live != null && !live.active() && WallLayer.canRead()) live.reload(Look.labelLight ? 0x66000000 : 0x4DFFFFFF);
        if (want != null && pageOf(want) != null) {
            section = want;
            turnedY = -1;
            build();
        } else if (started && carousel != null) {
            themeAt = themeShown;
            build();   // the look may have been changed on the home screen meanwhile: it is a card of its own then
        } else if (started) {
            showPreview();
            pages.sync(false);
            pictures();
        }
        started = true;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (WallLayer.news == wallCame) WallLayer.news = null;
    }

    private final Runnable wallCame = () -> {
        wall = null;
        showPreview();
        pictures();
    };

    @Override
    protected void onDestroy() {
        super.onDestroy();
        root.removeCallbacks(nextPicture);
        root.removeCallbacks(refresh);
        carousel = null;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (clockSheet != null) {
            closeClock();
            return;
        }
        if (menu != null && !menu.closing()) {
            menu.close();
            menu = null;
        } else if (query.length() > 0 || query.hasFocus()) {
            leaveSearch();
        } else if (section != null) {
            open(pageOf(section)[2], false);
        } else {
            super.onBackPressed();
        }
    }

    private void hideKeyboard() {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(), 0);
    }

    // ------------------------------------------------------------------ going from page to page

    @Override
    public void open(String page) { open(page, true); }

    private void open(final String page, boolean deeper) {
        open(page, deeper, null);
    }

    /** How far each page was scrolled when one went deeper from it. */
    private final Map<String, Integer> leftAt = new java.util.HashMap<>();

    /** The page gives way to the next one; then: what to do once it is there. */
    private void open(final String page, boolean deeper, final Runnable then) {
        if (switching) return;
        switching = true;
        closeMenu();
        if (deeper) leftAt.put(String.valueOf(section), scroll.getScrollY());
        final Integer place = deeper ? null : leftAt.remove(String.valueOf(page));
        final float d = k.dp(36) * (deeper ? 1 : -1);
        long out = Motion.fast();
        for (View v : new View[]{scroll, head}) v.animate().alpha(0f).translationX(-d).setInterpolator(Motion.EASE_IN).setDuration(out).start();
        for (View v : new View[]{find, veil}) v.animate().alpha(0f).setDuration(out).start();
        root.postDelayed(() -> {
            if (isDestroyed()) return;
            section = page;
            scroll.scrollTo(0, 0);   // build() keeps the place: a new page starts at its top
            if (place != null) turnedY = place;   // back where one came from
            build();
            for (View v : new View[]{scroll, head}) {
                v.setTranslationX(d);
                v.animate().alpha(1f).translationX(0f).setInterpolator(Motion.EASE).setDuration(Motion.medium()).start();
            }
            for (View v : new View[]{find, veil}) v.animate().alpha(1f).setDuration(Motion.medium()).start();
            root.postDelayed(() -> switching = false, Motion.medium() / 2);
            if (then != null) root.postDelayed(then, Motion.medium());   // once the page is laid out and has arrived
        }, out);
    }

    private void onScrolled(int y) {
        if (section != null) return;
        // the first page: its large title gives way to a small one in the bar
        float p = U.clamp((y - k.dp(34)) / (float) k.dp(18), 0f, 1f);
        bar.setAlpha(p);
        head.invalidate();   // its shade is as strong as the bar
        head.setVisibility(p > 0f ? View.VISIBLE : View.INVISIBLE);
    }

    /** The page as it is now, from nothing; keeps how far it was scrolled. */
    private void build() {
        final int y = turnedY >= 0 ? turnedY : scroll.getScrollY();
        turnedY = -1;
        root.removeCallbacks(nextPicture);
        carousel = null;
        tileSets.clear();
        list.removeAllViews();
        if (preview.getParent() != null) ((ViewGroup) preview.getParent()).removeView(preview);
        boolean first = section == null;
        String title = first ? "Настройки" : pageOf(section)[1];
        barTitle.setText(title);
        setTitle(title);
        back.setVisibility(first ? View.GONE : View.VISIBLE);
        find.setVisibility(first ? View.VISIBLE : View.GONE);
        veil.setVisibility(find.getVisibility());
        foundBox.setVisibility(View.GONE);
        head.setBackground(shade());
        bar.setAlpha(1f);
        head.setVisibility(View.VISIBLE);
        room();

        int example = example();
        boolean pinned = example > 0 && getResources().getConfiguration().screenHeightDp >= 600;
        if (example > 0) {
            preview.setBackground(null);
            LinearLayout.LayoutParams pl = Kit.lp(Kit.MATCH, k.dp(example), 0);
            pl.leftMargin = pl.rightMargin = k.dp(16);
            pl.topMargin = k.dp(pinned ? 4 : 0);
            pl.bottomMargin = k.dp(pinned ? 14 : 18);
            if (pinned) head.addView(preview, pl);
            else list.addView(preview, pl);
        }
        list.setPadding(0, first ? k.dp(8) : k.dp(60 + (pinned ? example + 14 : 0)), 0, 0);

        pages = new Pages(k, this);
        pages.start(list);
        page(section);
        if (first) {
            TextView meta = k.text("fuzkafx launcher " + version(), 13, rp.muted);
            meta.setGravity(Gravity.CENTER);
            list.addView(meta, k.wide(22));
        }
        pages.sync(false);
        showPreview();
        pictures();
        onScrolled(y);
        if (y > 0) scroll.post(() -> {
            scroll.scrollTo(0, y);
            onScrolled(scroll.getScrollY());
        });
    }

    private void page(String id) {
        pages.page(id);
        if (id == null) {
            hub();
            return;
        }
        switch (id) {
            case "themes": themesPage(); break;
            case "icons": iconsPage(); break;
            case "shine": shinePage(); break;
            case "colors": colorsPage(); break;
            case "fonts": fontsPage(); break;
            case "home": homePage(); break;
            case "layout": layoutPage(); break;
            case "dock": dockPage(); break;
            case "drawer": drawerPage(); break;
            case "folders": foldersPage(); break;
            case "gestures": gesturesPage(); break;
            case "blur": blurPage(); break;
            case "lock": lockPage(); break;
            case "access": accessPage(); break;
            default: devPage();
        }
    }

    /** The colour of the page, melting away at the lower edge: rows go under the bar without a line. */
    private Drawable shade() {
        final android.graphics.Paint p = new android.graphics.Paint();
        final int melt = k.dp(12), col = rp.page;
        return new Drawable() {
            @Override protected void onBoundsChange(android.graphics.Rect b) {
                p.setShader(new android.graphics.LinearGradient(0, b.bottom - melt, 0, b.bottom, col, U.alpha(col, 0), android.graphics.Shader.TileMode.CLAMP));
            }
            @Override public void draw(android.graphics.Canvas c) {
                p.setAlpha(Math.round(255 * bar.getAlpha()));
                c.drawRect(getBounds(), p);
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(android.graphics.ColorFilter f) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    // ------------------------------------------------------------------ changes

    private boolean pending;
    private final Runnable refresh = () -> {
        pending = false;
        Look.update(this, store);
        showPreview();
    };

    @Override
    public void changed(boolean settled) {
        if (settled) {
            root.removeCallbacks(refresh);
            refresh.run();
            pages.sync(true);
            pictures();
        } else if (!pending) {
            // a slider tells of itself on every frame: the example is put together again at most each 60 ms
            pending = true;
            root.postDelayed(refresh, 60);
        }
    }

    /** The palette is another one: the page's own switches and buttons are in its colour too. */
    private void repaint() {
        root.postDelayed(() -> {
            if (isDestroyed()) return;
            Look.update(this, store);
            skin();
            paint();
            find.setBackground(findPlate());
            build();
        }, U.ms(200));
    }

    @Override public FrameLayout over() { return root; }

    @Override
    public void menu(PickMenu m) {
        closeMenu();
        menu = m;
    }

    private void closeMenu() {
        if (menu != null) menu.close();
        menu = null;
    }

    // ------------------------------------------------------------------ the first page

    private void hub() {
        if (!pages.reading()) {
            TextView t = k.text("Настройки", 34, rp.t1, 700);
            t.setLetterSpacing(-0.02f);
            t.setPadding(k.dp(22), k.dp(6), k.dp(22), k.dp(14));
            t.setAccessibilityHeading(true);
            list.addView(t);
            list.addView(deskCard(), deskCardPlace());
        }
        pages.group(null);
        pages.go("Темы", R.drawable.ui_spark, 0xFF8A55D6, () -> {
            int t = Styles.theme(store);
            return t < 0 ? "Свой вид" : Styles.THEMES[t].name;
        }, () -> open("themes"));
        pages.go("Значки", R.drawable.ui_apps, 0xFF3478F6, () -> Styles.name(store), () -> open("icons"));
        pages.go("Цвета", R.drawable.ui_drop, 0xFFDB4F86, this::colorName, () -> open("colors"));
        pages.go("Подписи", R.drawable.ui_type, 0xFF6B7280, () -> store.labels() ? Look.FONTS[U.clamp(store.font(), 0, Look.FONTS.length - 1)]
                : "Скрыты", () -> open("fonts"));
        pages.group(null);
        pages.go("Главный экран", R.drawable.ui_phone, 0xFF5B57D9, () -> store.cols() + " × " + store.rows(), () -> open("home"));
        pages.go("Док", R.drawable.ui_dock, 0xFF1287A0, () -> store.dockStyle() == 2 ? "Спрятан" : U.count(store.dockCols(), "значок", "значка", "значков"),
                () -> open("dock"));
        pages.go("Список приложений", R.drawable.ui_list, 0xFFD9731A, () -> store.homeOnly() ? "Выключен" : store.drawerStyle() == 1 ? "Список" : "Сетка",
                () -> open("drawer"));
        pages.go("Папки и виджеты", R.drawable.ui_folder, 0xFF2A9463, () -> new String[]{"2 × 2", "3 × 3", "Стопка"}[U.clamp(store.folderTile(), 0, 2)],
                () -> open("folders"));
        pages.go("Экран блокировки", R.drawable.ui_lock, 0xFF2F7FA8, null, () -> open("lock"));
        pages.group(null);
        pages.go("Жесты и эффекты", R.drawable.ui_swipe, 0xFFD6524A, null, () -> open("gestures"));
        Pages.Row access = pages.go("Доступы и копия", R.drawable.ui_save, 0xFF4A5160, null, () -> open("access"));
        if (!pages.reading()) badge(access);
    }

    private String colorName() {
        if (store.colorSource() == 0) return "Из обоев";
        for (int i = 0; i < Styles.COLORS.length; i++) if (Styles.COLORS[i] == store.seedColor()) return Styles.COLOR_NAMES[i];
        return String.format("#%06X", store.seedColor() & 0xFFFFFF);
    }

    /** How many of the permissions someone would miss are not given yet. */
    private int missing() {
        int n = 0;
        if (!isDefault()) n++;
        if (!WallLayer.canRead()) n++;
        if (store.dots() && !notifGranted()) n++;
        return n;
    }

    /** A red number at the row of the permissions, as long as something is missing. */
    private void badge(Pages.Row row) {
        LinearLayout line = (LinearLayout) row.view;
        TextView b = k.text("", 14, 0xFFFFFFFF, 600);
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(k.dp(24));
        b.setPadding(k.dp(7), k.dp(2), k.dp(7), k.dp(2));
        b.setBackground(Kit.round(0xFFC9303C, k.dp(12)));
        line.addView(b, line.getChildCount() - 1);
        missingBadge = () -> {
            int n = missing();
            b.setVisibility(n == 0 ? View.GONE : View.VISIBLE);
            b.setText(String.valueOf(n));
            line.setStateDescription(n == 0 ? null : "Не хватает доступов: " + n);
        };
        missingBadge.run();
    }

    private Runnable missingBadge;
    private Kit.Pic deskPic;

    private LinearLayout.LayoutParams deskCardPlace() {
        LinearLayout.LayoutParams l = Kit.lp(Kit.MATCH, Kit.WRAP, 0);
        l.leftMargin = l.rightMargin = k.dp(16);
        l.bottomMargin = k.dp(14);
        return l;
    }

    /** The home screen in small, and the way to set it up where it is. */
    private View deskCard() {
        LinearLayout card = k.line();
        card.setBackground(k.press(rp.group, k.dp(26)));
        card.setPadding(k.dp(14), k.dp(14), k.dp(16), k.dp(14));
        Mini.Screen s = Mini.screen(this);
        int pw = k.dp(62), ph = U.clamp(Math.round(pw * s.h / (float) s.w), k.dp(100), k.dp(140));
        deskPic = new Kit.Pic(k, pw, ph, k.dp(13));
        card.addView(deskPic, Kit.lp(pw, ph, 0));
        LinearLayout w = k.column();
        w.addView(k.text("Вид стола", 20, rp.t1, 600));
        TextView what = k.text("Стиль, цвет, форма, док и эффекты: меняются прямо на рабочем столе", 15, rp.t2);
        what.setLineSpacing(0, 1.08f);
        what.setPadding(0, k.dp(3), 0, k.dp(10));
        w.addView(what);
        TextView go = k.button("Настроить", true, this::openDesk);
        go.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        w.addView(go, Kit.lp(Kit.WRAP, Kit.WRAP, 0));
        LinearLayout.LayoutParams wl = Kit.lp(0, Kit.WRAP, 1f);
        wl.leftMargin = k.dp(16);
        card.addView(w, wl);
        card.setContentDescription("Вид стола: настроить прямо на рабочем столе");
        Kit.role(card, "android.widget.Button");
        card.setOnClickListener(v -> openDesk());
        return card;
    }

    /** The panel over the home screen. */
    private void openDesk() {
        startActivity(new Intent(this, Launcher.class).putExtra(Launcher.LOOK, "style"));
    }

    // ------------------------------------------------------------------ search

    private void buildFind() {
        veil = new View(this);
        root.addView(veil, new FrameLayout.LayoutParams(Kit.MATCH, 0, Gravity.BOTTOM));
        find = k.line();
        find.setElevation(k.dp(6));
        find.setPadding(k.dp(16), 0, k.dp(6), 0);
        find.setBackground(findPlate());
        find.addView(k.iconView(R.drawable.ui_search, rp.t2, 22));
        query = new EditText(this);
        android.graphics.Paint hp = new android.graphics.Paint();
        hp.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17, getResources().getDisplayMetrics()));
        String hint = "Поиск по настройкам";
        query.setHint(hp.measureText(hint) * 1.05f < getResources().getDisplayMetrics().widthPixels - k.dp(150) ? hint : "Поиск");
        query.setContentDescription(hint);
        query.setBackground(null);
        query.setTextColor(rp.t1);
        query.setHintTextColor(rp.t2);
        query.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        query.setSingleLine(true);
        query.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        query.setPadding(k.dp(12), 0, k.dp(8), 0);
        find.addView(query, Kit.lp(0, Kit.MATCH, 1f));
        wipe = k.circle(R.drawable.ui_close, "Очистить", rp.t2, 0, 44, this::leaveSearch);
        wipe.setVisibility(View.GONE);
        find.addView(wipe);
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable e) { search(e.toString().trim()); }
        });
        query.setOnEditorActionListener((v, a, e) -> {
            hideKeyboard();
            return true;
        });
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(Kit.MATCH, k.dp(52), Gravity.BOTTOM);
        l.leftMargin = l.rightMargin = k.dp(16);
        root.addView(find, l);
        root.setFocusableInTouchMode(true);   // the field does not take the keyboard up by itself
    }

    private Drawable findPlate() {
        GradientDrawable g = Kit.round(rp.dark ? 0xFF26282E : 0xFFFFFFFF, k.dp(26));
        g.setStroke(Math.max(1, k.dp(1) / 2), rp.dark ? 0x24FFFFFF : 0x14000000);
        veil.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{rp.page, rp.page, U.alpha(rp.page, 0)}));
        return g;
    }

    private void leaveSearch() {
        query.setText("");
        query.clearFocus();
        hideKeyboard();
    }

    private List<Pages.Hit> index;

    /** Every row of every page, read through once a search begins (what is there depends on the settings). */
    private List<Pages.Hit> index() {
        if (index != null) return index;
        List<Pages.Hit> all = new ArrayList<>();
        Pages keep = pages;
        pages = new Pages(k, this);
        pages.read(all);
        for (String[] p : PAGES) {
            pages.page(p[0]);
            pages.custom(p[1], null, null).whole();
            page(p[0]);
        }
        pages.tip("Обои", "картинка фон сменить", "Удерживайте пустое место на столе, затем «Обои»");
        pages.tip("Добавить виджет", "часы погода музыка батарея", "Удерживайте пустое место на столе, затем «Виджеты»");
        pages.tip("Переименовать приложение", "имя название", "Удерживайте значок, затем «Переименовать»");
        pages.tip("Свой значок для приложения", "картинка иконка сменить", "Удерживайте значок, затем «Сменить значок»");
        pages.tip("Скрыть одно приложение", "спрятать", "Удерживайте значок в списке приложений, затем «Скрыть»");
        pages.tip("Цвет папки", "покрасить", "Удерживайте папку, затем «Цвет»");
        pages.tip("Размер большой папки", "растянуть", "Удерживайте папку, затем «Изменить» и тяните за края");
        pages.tip("Город для погоды", "виджет геолокация", "Удерживайте виджет погоды, затем «Настроить»");
        pages = keep;
        index = all;
        return all;
    }

    /** By the whole text first, then by every word of it wherever it stands. */
    static List<Pages.Hit> search(List<Pages.Hit> all, String q) {
        Set<Pages.Hit> out = new LinkedHashSet<>(Names.find(all, q, h -> h.title, h -> 0));
        List<Pages.Hit> left = all;
        for (String word : q.split("\\s+")) if (!word.isEmpty()) left = Names.find(left, word, h -> h.title + " " + h.words, h -> 0);
        out.addAll(left);
        return new ArrayList<>(out);
    }

    private void search(String q) {
        wipe.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
        if (q.isEmpty()) {
            index = null;
            foundBox.setVisibility(View.GONE);
            return;
        }
        List<Pages.Hit> hits = search(index(), q);
        found.removeAllViews();
        foundBox.scrollTo(0, 0);
        foundBox.setVisibility(View.VISIBLE);
        room();
        if (hits.isEmpty()) {
            TextView none = k.text("Ничего не нашлось", 17, rp.t2);
            none.setGravity(Gravity.CENTER);
            found.addView(none, k.wide(80));
            return;
        }
        LinearLayout box = k.column();
        box.setBackground(Kit.round(rp.group, k.dp(26)));
        box.setClipToOutline(true);
        int n = Math.min(hits.size(), 40);
        for (int i = 0; i < n; i++) {
            final Pages.Hit h = hits.get(i);
            LinearLayout r = k.column();
            r.setPadding(k.dp(18), k.dp(11), k.dp(18), k.dp(11));
            r.addView(k.text(h.title, 17, rp.t1));
            r.addView(k.text(h.hint != null ? h.hint : crumbs(h.page), 14, rp.t2));
            if (h.page != null) {
                r.setBackground(k.press(0, 0));
                Kit.role(r, "android.widget.Button");
                r.setOnClickListener(v -> {
                    leaveSearch();
                    open(h.page, true, () -> flash(h.title));
                });
            }
            box.addView(r);
            if (i == n - 1) continue;
            View line = new View(this);
            line.setBackgroundColor(rp.line);
            LinearLayout.LayoutParams ll = Kit.lp(Kit.MATCH, Math.max(1, k.dp(1) / 2), 0);
            ll.leftMargin = k.dp(18);
            box.addView(line, ll);
        }
        LinearLayout.LayoutParams bl = k.wide(4);
        bl.leftMargin = bl.rightMargin = k.dp(16);
        found.addView(box, bl);
    }

    private static String crumbs(String page) {
        String[] p = pageOf(page);
        return p[2] == null ? p[1] : pageOf(p[2])[1] + " › " + p[1];
    }

    /** The row the search led to: brought into sight, and it lights up. */
    private void flash(String title) {
        if (carousel != null) for (int i = 0; i < cards.size(); i++) if (themeTitle(i).equals(title)) carousel.snapToPage(i, true);
        Pages.Row r = pages.find(title);
        if (r == null) return;
        int[] a = new int[2], b = new int[2];
        r.view.getLocationInWindow(a);
        list.getLocationInWindow(b);
        int top = a[1] - b[1], room = scroll.getHeight() - list.getPaddingTop();
        int to = Math.min(top - list.getPaddingTop() - Math.max(0, (room - r.view.getHeight()) / 3),
                list.getHeight() + scroll.getPaddingBottom() - scroll.getHeight());
        android.animation.ValueAnimator go = Motion.spring(scroll.getScrollY(), Math.max(0, to), 0f, Motion.PAGES, 0.5f);
        go.addUpdateListener(x -> scroll.scrollTo(0, Math.round((float) x.getAnimatedValue())));
        go.start();
        final GradientDrawable glow = Kit.round(rp.fill, k.dp(12));
        glow.setAlpha(0);
        r.view.setForeground(glow);
        android.animation.ValueAnimator v = android.animation.ValueAnimator.ofFloat(0f, 1f, 0.3f, 1f, 0f);
        v.setStartDelay(260);
        v.setDuration(1300);
        v.addUpdateListener(x -> glow.setAlpha(Math.round(0x38 * (float) x.getAnimatedValue())));
        v.start();
    }

    // ------------------------------------------------------------------ icons

    private void iconsPage() {
        pages.group(null);
        pages.tiles("Стиль значков", Styles.NAMES, 5, 48, () -> Styles.current(store), i -> {
            if (i != Styles.PACK) {
                store.putBack(Styles.style(i));
                return;
            }
            Map<String, String> there = IconPacks.installed(this);
            final String pkg = there.size() == 1 ? there.keySet().iterator().next() : store.iconPack();
            if (!there.containsKey(pkg)) pickPack();
            else IconPacks.ready(this, pkg, () -> {
                if (isDestroyed()) return;
                store.setIconPack(pkg);
                store.setIconStyle(4);
                changed(true);
            });
        }, t -> tileSets.add(Mini.styles(k, store, t))).words("стекло тематические иконки вид");
        pages.go("Набор значков", () -> {
            Map<String, String> packs = IconPacks.installed(this);
            String cur = packs.get(store.iconPack());
            return cur != null ? cur : packs.isEmpty() ? "Не установлен" : "Выбрать";
        }, this::pickPack).when(() -> store.iconStyle() == 4).words("иконпак");

        pages.group("Форма");
        pages.tiles("Форма значков", Shapes.NAMES, 4, 52, store::shape, store::setShape,
                t -> tileSets.add(new Mini.Tiles(t, i -> java.util.Collections.singletonMap("shape", i), Mini.Tiles.ICON))).words("круглые квадратные скругление");

        pages.group("Стекло");
        // shown order: clear, lens, frosted; stored values 2, 0, 1
        final int[] modes = {2, 0, 1};
        pages.menu("Тип стекла", new String[]{"Прозрачное", "Линза", "Матовое"}, () -> store.glassMode() == 2 ? 0 : store.glassMode() == 0 ? 1 : 2,
                v -> store.setGlassMode(modes[v])).words("размытое преломление");
        pages.menu("Цвет стекла", new String[]{"Из палитры", "Без цвета", "Дымчатое", "Свой цвет"}, store::tint, v -> {
            store.setTint(v);
            if (v == 3) pickColor("Цвет стекла", store.tintColor(), store::setTintColor);
        }).words("тонировка оттенок");
        pages.go("Выбрать цвет стекла", () -> String.format("#%06X", store.tintColor() & 0xFFFFFF),
                () -> pickColor("Цвет стекла", store.tintColor(), store::setTintColor)).when(() -> store.tint() == 3);
        pages.slider("Насыщенность цвета", 5, 80, " %", store::tintPct, store::setTintPct).when(() -> Styles.paintsGlass(store));
        pages.slider("Матовость", 0, 100, " %", store::frost, store::setFrost).when(() -> store.glassMode() == 1).words("размытие");
        pages.slider("Преломление", 0, 100, " %", store::refract, store::setRefract).when(() -> store.glassMode() != 1).words("искажение обоев линза");
        pages.slider("Плотность стекла", 0, 100, "", store::glass, store::setGlass).words("прозрачность заливка");
        pages.go("Блик и кромка", () -> SHINE[U.clamp(store.shineStyle(), 0, SHINE.length - 1)], () -> open("shine"));

        pages.group("Значок");
        pages.slider("Размер значков", 70, 140, " %", store::iconPct, store::setIconPct).words("крупнее мельче больше меньше");
        pages.menu("Цвет логотипов", new String[]{"Авто, по обоям", "Белый", "Тёмный", "Из палитры"}, store::logoMode, store::setLogoMode)
                .when(() -> Styles.hasLogos(store));
        pages.toggle("Силуэт вместо цветного значка", store::autoGlyph, store::setAutoGlyph).words("одноцветный логотип монохром");
        pages.foot("Силуэт — для приложений, у которых нет готового логотипа. Свою картинку для одного приложения можно поставить на столе: "
                + "удерживайте значок, затем «Сменить значок».");

        pages.group(null);
        pages.go("Картинка обоев", null, () -> {
            if (!U.pickPicture(this, REQ_WALL_PIC)) toast("Нет приложения для выбора картинки");
        }).words("фон галерея");
        pages.go("Живые обои", () -> WallLayer.liveSet(this) ? "Стоят" : "", () -> {
            if (!U.pickFilm(this, REQ_WALL_PIC)) toast("Нет приложения для выбора видео");
        }).words("видео анимация двигаются gif гиф");
        pages.menu("Когда двигаются", new String[]{"Всегда", "Кроме энергосбережения", "Первые 10 секунд"}, store::liveWhen, v -> {
            store.setLiveWhen(v);
            if (WallLayer.current != null) WallLayer.current.setLiveWhen(v);
        }).when(() -> WallLayer.liveSet(this)).words("живые обои батарея заряд");
        if (!pages.reading() && (WallLayer.current == null || !WallLayer.current.active())) {
            String why = WallLayer.lastError != null ? WallLayer.lastError : "обои ещё не прочитаны";
            pages.foot("Стекло сейчас не видит обоев: " + why + ". Выберите картинку из галереи, и лаунчер поставит её на главный экран, "
                    + "или дайте доступ к обоям в «Доступах».");
        } else {
            pages.foot("Картинка или видео из галереи станут обоями главного экрана. Видео играет без звука и замирает, когда "
                    + "открыт список приложений или другое приложение.");
        }
    }

    private static final String[] SHINE = {"Мягкий", "Дуга сверху", "Свечение в углу", "Полоса", "Ровная кромка", "Почти без блика"};

    private void shinePage() {
        pages.group(null);
        pages.menu("Блик", SHINE, store::shineStyle, store::setShineStyle).words("отблеск свет");
        pages.slider("Яркость блика", 0, 100, " %", store::shinePct, store::setShinePct);
        pages.slider("Толщина кромки", 40, 250, " %", store::rimPct, store::setRimPct).words("рамка обводка край");
        pages.toggle("Блик следует за наклоном", store::shineFollow, store::setShineFollow).words("гироскоп");
        pages.foot("Свет на стекле смещается, когда наклоняешь телефон.");
    }

    /** No icon pack is installed: where to get one; also from the panel over the home screen. */
    static void noPacks(Activity a) {
        new OneDialog(a, "Наборов значков нет")
                .message("Установите любой набор из Play Маркета (подойдут те, что работают с Nova и Lawnchair), потом вернитесь сюда.")
                .buttons("Закрыть", "Открыть Маркет", () -> {
                    try {
                        a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=icon%20pack&c=apps")));
                    } catch (RuntimeException e) {
                        Toast.makeText(a, "На этом телефоне нет магазина приложений", Toast.LENGTH_LONG).show();
                    }
                }, false)
                .show();
    }

    private void pickPack() {
        if (IconPacks.installed(this).isEmpty()) noPacks(this);
        else choosePack(this, store, () -> changed(true));
    }

    /** Which of the installed icon packs; also from the panel over the home screen. */
    static void choosePack(Activity a, Store store, Runnable then) {
        Map<String, String> packs = IconPacks.installed(a);
        String[] pk = packs.keySet().toArray(new String[0]), names = packs.values().toArray(new String[0]);
        if (pk.length == 0) return;
        new OneDialog(a, "Набор значков").choices(names, Arrays.asList(pk).indexOf(store.iconPack()), w -> IconPacks.ready(a, pk[w], () -> {
            if (a.isDestroyed()) return;
            store.setIconPack(pk[w]);
            store.setIconStyle(4);
            then.run();
        })).buttons("Отмена", null, null, false).show();
    }

    private interface ColorCb { void set(int c); }

    private void pickColor(String title, int start, ColorCb cb) {
        final ColorPicker cp = new ColorPicker(this, start, rp);
        new OneDialog(this, title).content(cp).buttons("Отмена", "Готово", () -> {
            cb.set(cp.color());
            changed(true);
        }, false).show();
    }

    // ------------------------------------------------------------------ colours

    private void colorsPage() {
        pages.group(null);
        if (pages.reading()) {
            pages.custom("Цвет палитры", null, null).words("синий зелёный красный розовый фиолетовый жёлтый из обоев свой акцент");
        } else {
            Swatches s = new Swatches();
            pages.custom("Цвет палитры", s.view, s::sync);
        }
        pages.foot("Из этого цвета собрана палитра: плашки стиля «Палитра», точки уведомлений, переключатели и кнопки.");
        pages.group("Куда его положить");
        pages.toggle("Красить стекло", () -> Styles.paintsGlass(store), v -> store.setTint(v ? 0 : 1)).words("цветное тонировка");
        pages.slider("Насыщенность стекла", 5, 80, " %", store::tintPct, store::setTintPct).when(() -> Styles.paintsGlass(store));
        pages.toggle("Красить логотипы", () -> Styles.paintsLogos(store), v -> store.setLogoMode(v ? 3 : 0)).when(() -> Styles.hasLogos(store));
        pages.segments("Плашки значков", Styles.PLATES, store::plates, store::setPlates)
                .when(() -> store.iconStyle() == 1).words("палитра фон");
    }

    /** The palette's colours as circles: from the wallpaper, the ready ones, one's own. */
    private final class Swatches {
        final Kit.Grid view = new Kit.Grid(SettingsActivity.this, 6, k.dp(2), k.dp(8));
        private final List<Kit.Swatch> all = new ArrayList<>();

        Swatches() {
            view.setPadding(k.dp(12), k.dp(14), k.dp(12), k.dp(14));
            put(new Kit.Swatch(k, "Из обоев", Kit.palette(SettingsActivity.this)), () -> store.setColorSource(0));
            for (int i = 0; i < Styles.COLORS.length; i++) {
                final int c = Styles.COLORS[i];
                put(new Kit.Swatch(k, Styles.COLOR_NAMES[i], c), () -> Styles.pick(store, c));
            }
            Kit.Swatch own = new Kit.Swatch(k, "Свой цвет", Kit.RAINBOW);
            own.sign(getDrawable(R.drawable.ui_plus).mutate());
            put(own, null);
        }

        private void put(Kit.Swatch s, Runnable set) {
            s.setLayoutParams(new ViewGroup.LayoutParams(k.dp(48), k.dp(48)));
            s.setMinimumHeight(k.dp(48));
            view.addView(s);
            all.add(s);
            s.setOnClickListener(v -> {
                s.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (set == null) {
                    pickColor("Свой цвет", store.seedColor(), c -> {
                        Styles.pick(store, c);
                        repaint();
                    });
                    return;
                }
                set.run();
                changed(true);
                repaint();
            });
        }

        void sync() {
            int at = store.colorSource() == 0 ? 0 : all.size() - 1;
            for (int i = 0; i < Styles.COLORS.length; i++) if (store.colorSource() == 1 && Styles.COLORS[i] == store.seedColor()) at = i + 1;
            for (int i = 0; i < all.size(); i++) if (all.get(i).isSelected() != (i == at)) all.get(i).choose(i == at, true);
        }
    }

    // ------------------------------------------------------------------ labels, home screen, dock, app list

    private void fontsPage() {
        pages.group(null);
        pages.toggle("Подписи под значками", store::labels, store::setLabels).words("названия имена скрыть");
        pages.toggle("Подписи в доке", store::dockLabels, store::setDockLabels).words("названия");
        pages.slider("Размер подписей", 10, 16, " sp", store::labelSp, store::setLabelSp).words("шрифт крупнее");
        pages.menu("Цвет подписей", new String[]{"Авто, по обоям", "Белый", "Тёмный", "Свой цвет"}, store::labelColor, v -> {
            store.setLabelColor(v);
            if (v == 3) pickColor("Цвет подписей", store.labelCustom(), store::setLabelCustom);
        });
        pages.go("Выбрать цвет подписей", () -> String.format("#%06X", store.labelCustom() & 0xFFFFFF),
                () -> pickColor("Цвет подписей", store.labelCustom(), store::setLabelCustom)).when(() -> store.labelColor() == 3);
        pages.group("Шрифт");
        pages.tiles("Шрифт подписей", Look.FONTS, 3, 60, store::font, store::setFont, t -> {
            for (int i = 0; i < t.size(); i++) t.get(i).pic.show(new Letters(Look.font(i), rp.t1, k.dp(24)));
        }).words("гарнитура");
        pages.foot("Этим шрифтом написаны подписи значков и номер страницы.");
    }

    /** "Аа" in a typeface. */
    private static final class Letters extends Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        Letters(Typeface f, int color, float size) {
            p.setTypeface(f);
            p.setColor(color);
            p.setTextSize(size);
            p.setTextAlign(android.graphics.Paint.Align.CENTER);
        }

        @Override public void draw(android.graphics.Canvas c) {
            c.drawText("Аа", getBounds().exactCenterX(), getBounds().exactCenterY() - (p.ascent() + p.descent()) / 2f, p);
        }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter f) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private static final int[][] GRIDS = {{4, 5}, {4, 6}, {5, 5}, {5, 6}, {5, 7}, {6, 6}, {6, 7}};

    private void homePage() {
        pages.group(null);
        pages.go("Макет", () -> store.homeOnly() ? "Без списка" : "Со списком", () -> open("layout")).words("только главный экран приложения");
        String[] names = new String[GRIDS.length];
        for (int i = 0; i < names.length; i++) names[i] = GRIDS[i][0] + " × " + GRIDS[i][1];
        pages.menu("Сетка", names, () -> {
            for (int i = 0; i < GRIDS.length; i++) if (GRIDS[i][0] == store.cols() && GRIDS[i][1] == store.rows()) return i;
            return 3;
        }, i -> {
            Backup.safety(this);
            store.setGrid(GRIDS[i][0], GRIDS[i][1]);
        }).words("столбцы строки размер экрана колонки ряды");
        pages.menu("Индикатор страниц", new String[]{"Полоска", "Точки", "Скрыт", "Номер", "Линия"}, store::pageIndicator, store::setPageIndicator);

        pages.group("Уведомления");
        pages.toggle("Точки на значках", () -> store.dots() && notifGranted(), v -> {
            store.setDots(v);
            if (v && !notifGranted()) openPage(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        }).words("уведомления счётчик бейдж непрочитанные");
        pages.segments("Вид точки", new String[]{"Точка", "Число"}, store::badge, store::setBadge).when(() -> store.dots() && notifGranted());

        pages.group("Приложения");
        pages.go("Скрытые приложения", () -> store.hidden().isEmpty() ? "Нет" : String.valueOf(store.hidden().size()), this::pickHidden).words("спрятать");
        pages.toggle("Новые сразу на экран", store::addNewApps, store::setAddNewApps).words("установка значок добавлять");
        pages.toggle("Закрепить значки", store::lockLayout, store::setLockLayout).words("заблокировать раскладку");
        pages.foot("Закреплённые значки и виджеты нельзя случайно сдвинуть или убрать.");

        pages.group("Экран");
        pages.toggle("Поворот экрана", store::landscape, store::setLandscape).words("альбомный режим горизонтальный");
        pages.toggle("Скрыть строку состояния", store::hideStatusBar, store::setHideStatusBar).words("статус бар часы сверху");
        pages.toggle("Лента Google слева", store::discover, store::setDiscover).words("discover новости");
        pages.foot("Лента открывается свайпом вправо на первом экране, в приложении Google: встроить её в другой лаунчер Google не даёт.");
    }

    private void layoutPage() {
        if (pages.reading()) return;
        final boolean[] want = {store.homeOnly()};
        final String[] names = {"Со списком", "Без списка"};
        final String[] what = {"Все приложения — в списке по свайпу вверх, на столе только нужные.",
                "Все приложения лежат на столе, как на iPhone. Свайп вверх открывает поиск."};
        LinearLayout two = k.line();
        two.setGravity(Gravity.TOP);
        LinearLayout[] cards = new LinearLayout[2];
        TextView apply = k.button("Применить", true, () -> {
            Backup.safety(this);
            store.setHomeOnly(want[0]);
            toast(want[0] ? "Все приложения будут на главном экране" : "Список приложений вернулся: свайп вверх");
            open("home", false);
        });
        for (int i = 0; i < 2; i++) {
            final int n = i;
            LinearLayout c = cards[i] = k.column();
            c.setPadding(k.dp(12), k.dp(16), k.dp(12), k.dp(16));
            c.addView(new LayoutMock(this, i == 1), Kit.lp(Kit.MATCH, k.dp(230), 0));
            TextView t = k.text(names[i], 16, rp.t1, 600);
            t.setGravity(Gravity.CENTER);
            c.addView(t, k.wide(10));
            TextView w = k.text(what[i], 14, rp.t2);
            w.setGravity(Gravity.CENTER);
            c.addView(w, k.wide(6));
            c.setContentDescription(names[i] + ". " + what[i]);
            Kit.role(c, "android.widget.RadioButton");
            U.pressable(c);
            c.setOnClickListener(v -> {
                want[0] = n == 1;
                c.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                markLayout(cards, want[0], apply);
            });
            LinearLayout.LayoutParams cl = Kit.lp(0, Kit.MATCH, 1f);
            cl.leftMargin = k.dp(i == 0 ? 16 : 6);
            cl.rightMargin = k.dp(i == 0 ? 6 : 16);
            two.addView(c, cl);
        }
        list.addView(two, k.wide(4));
        LinearLayout.LayoutParams al = Kit.lp(Kit.MATCH, Kit.WRAP, 0);
        al.setMargins(k.dp(16), k.dp(18), k.dp(16), 0);
        apply.setMinHeight(k.dp(50));
        apply.setBackground(k.press(rp.fill, k.dp(25)));
        list.addView(apply, al);
        markLayout(cards, want[0], apply);
    }

    private void markLayout(LinearLayout[] cards, boolean homeOnly, View apply) {
        for (int i = 0; i < 2; i++) {
            boolean on = homeOnly == (i == 1);
            GradientDrawable g = Kit.round(rp.group, k.dp(26));
            if (on) g.setStroke(k.dp(3), rp.fill);
            cards[i].setBackground(g);
            Kit.chosen(cards[i], on);
        }
        apply.setVisibility(homeOnly == store.homeOnly() ? View.INVISIBLE : View.VISIBLE);
    }

    private void dockPage() {
        pages.group(null);
        pages.segments("Вид дока", new String[]{"Стекло", "Без фона", "Спрятан"}, store::dockStyle, store::setDockStyle).words("убрать панель");
        pages.step("Значков", 3, 7, store::dockCols, store::setDockCols).when(() -> store.dockStyle() != 2).words("количество");
        pages.menu("Ширина", new String[]{"Во всю ширину", "По значкам"}, store::dockWidth, store::setDockWidth).when(() -> store.dockStyle() != 2);
        pages.toggle("Подписи", store::dockLabels, store::setDockLabels).when(() -> store.dockStyle() != 2);
        pages.group("Размер");
        pages.slider("Высота", 64, 120, " dp", store::dockHeight, store::setDockHeight).when(() -> store.dockStyle() != 2);
        pages.slider("Размер значков в доке", 60, 130, " %", store::dockIconPct, store::setDockIconPct).when(() -> store.dockStyle() != 2);
        pages.slider("Отступ снизу", 0, 40, " dp", store::dockMargin, store::setDockMargin).when(() -> store.dockStyle() != 2);
        pages.group("Подложка");
        pages.slider("Скругление дока", 0, 48, " dp", store::dockRadius, store::setDockRadius).when(() -> store.dockStyle() == 0).words("углы");
        pages.slider("Плотность стекла дока", 0, 100, "", store::dockGlass, store::setDockGlass).when(() -> store.dockStyle() == 0).words("прозрачность");
    }

    private void drawerPage() {
        pages.group(null);
        pages.segments("Вид списка", new String[]{"Сетка", "Список"}, store::drawerStyle, store::setDrawerStyle);
        pages.menu("Колонки", new String[]{"Как на экране", "4", "5", "6"}, () -> store.drawerCols() == 0 ? 0 : store.drawerCols() - 3,
                v -> store.setDrawerCols(v == 0 ? 0 : v + 3)).when(() -> store.drawerStyle() == 0);
        pages.menu("Порядок", new String[]{"По алфавиту", "Сначала частые"}, store::drawerSort, store::setDrawerSort).words("сортировка");
        pages.slider("Затемнение списка", 0, 100, " %", store::drawerBg, store::setDrawerBg).words("фон поиск");
        pages.group(null);
        pages.toggle("Частые сверху", store::suggestions, store::setSuggestions).words("популярные недавние предложения");
        pages.toggle("Сразу открывать клавиатуру", store::autoKeyboard, store::setAutoKeyboard).words("поиск");
        pages.go("Скрытые приложения", () -> store.hidden().isEmpty() ? "Нет" : String.valueOf(store.hidden().size()), this::pickHidden);
    }

    // ------------------------------------------------------------------ folders and widgets

    private void foldersPage() {
        pages.group("Папки");
        pages.tiles("Плитка папки", new String[]{"2 × 2", "3 × 3", "Стопка"}, 3, 60, store::folderTile, store::setFolderTile,
                t -> tileSets.add(new Mini.Tiles(t, i -> java.util.Collections.singletonMap("folderTile", i), Mini.Tiles.FOLDER)));
        pages.menu("Колонок в открытой папке", new String[]{"3", "4", "5"}, () -> store.folderCols() - 3, v -> store.setFolderCols(v + 3));
        pages.foot("Цвет папки: удерживайте её на столе, затем «Цвет».");

        pages.group("Большие папки");
        pages.segments("Подложка папки", new String[]{"Стекло", "Без подложки"}, store::bigPlate, store::setBigPlate);
        pages.slider("Скругление папки", 8, 56, " dp", store::bigRadius, store::setBigRadius).when(() -> store.bigPlate() == 0).words("углы");
        pages.slider("Плотность стекла папки", 0, 100, "", store::bigGlass, store::setBigGlass).when(() -> store.bigPlate() == 0).words("прозрачность");
        pages.toggle("Стекло значков искажает фон", store::bigLens, store::setBigLens).words("преломление линза в папке иконки обои");
        pages.menu("Значков в ряду", new String[]{"Меньше, крупнее", "Обычно", "Больше, мельче"}, store::bigCells, store::setBigCells);
        pages.slider("Размер значков в папке", 50, 95, " %", store::bigIconPct, store::setBigIconPct);
        pages.slider("Отступ от краёв", 4, 20, " %", store::bigPad, store::setBigPad).words("поля");
        pages.menu("Последнее место", new String[]{"Мелкие значки", "Число «+N»"}, store::bigMore, store::setBigMore);
        pages.toggle("Название под папкой", store::bigLabel, store::setBigLabel);
        pages.foot("Чтобы папка стала большой, удерживайте её, затем «Изменить», и тяните за края: квадрат, полоска или столбик.");

        pages.group("Виджеты лаунчера");
        pages.tiles("Часы", new String[]{"Цифры", "Две строки", "Стрелки"}, 3, 60, store::clockStyle, store::setClockStyle,
                t -> tileSets.add(new Mini.Tiles(t, i -> java.util.Collections.singletonMap("clockStyle", i), Mini.Tiles.CLOCK))).words("виджет время циферблат");
        pages.foot("Текст и цвета каждого виджета: удерживайте его на столе, затем «Настроить».");

        pages.group("Виджеты приложений");
        pages.toggle("Стеклянная подложка", store::widgetGlass, store::setWidgetGlass).words("фон плашка сторонние виджеты чужие прозрачный");
        pages.foot("Вместо плашки самого приложения. Для одного виджета: удерживайте его на столе, затем «Подложка». "
                + "Добавить виджет: удерживайте пустое место на столе, затем «Виджеты».");
    }

    // ------------------------------------------------------------------ the lock screen

    /** The settings of the widgets for the lock screen, and one of them changed. */
    private org.json.JSONObject lockLook() { return LockWidgets.look(this); }

    private void lookOfLock(String key, Object v) {
        try {
            store.setLockLook(lockLook().put(key, v).toString());
        } catch (org.json.JSONException ignored) {
        }
        LockWidgets.update(this);
    }

    private void lockPage() {
        pages.group("Обои блокировки");
        pages.menu("Картинка", new String[]{"Как на столе", "Своя"}, store::lockSrc, v -> {
            if (v == 0 || LockWall.own(this).exists()) store.setLockSrc(v);
            else if (!U.pickPicture(this, REQ_LOCK_PIC)) toast("Нет приложения для выбора картинки");
        }).words("фон обои экран блокировки lock screen");
        pages.go("Другая картинка", null, () -> {
            if (!U.pickPicture(this, REQ_LOCK_PIC)) toast("Нет приложения для выбора картинки");
        }).when(() -> store.lockSrc() == 1).words("галерея фото");
        pages.slider("Размытие обоев блокировки", 0, 100, " %", store::lockBlur, store::setLockBlur).words("мягкость матовые");
        pages.slider("Затемнение обоев блокировки", 0, 80, " %", store::lockDim, store::setLockDim).words("темнее");
        pages.act("Поставить на экран блокировки", R.drawable.ui_check, false, () -> lockJob("Ставлю обои…", () -> {
            LockWall.set(this, store);
            return "Готово: посмотрите на экран блокировки";
        }, null));

        pages.group("Видео на блокировке");
        pages.go("Выбрать видео", () -> LockFilm.file(this).exists() ? "Выбрано" : "", () -> {
            if (!U.pickFilm(this, REQ_LOCK_FILM)) toast("Нет приложения для выбора видео");
        }).words("живые обои анимация");
        pages.act("Поставить видео", R.drawable.ui_film, false, this::putFilm).when(() -> LockFilm.file(this).exists());
        pages.foot("Откроется окно телефона: выберите в нём «Экран блокировки». Если там есть только главный экран, поставьте это видео "
                + "средствами Samsung: удерживайте экран блокировки, затем «Обои» и «Галерея» (ролик до 15 секунд).");

        pages.group("Часы, дата и погода");
        pages.go("Настроить часы", () -> ClockFace.FACES[U.clamp(lockLook().optInt("face", 1), 0, ClockFace.FACES.length - 1)], this::lockClock)
                .words("шрифт толщина цвет вытянуть высокие айфон iphone цифры дата блокировка");
        pages.toggle("Подложка под стекло", () -> lockLook().optBoolean("plate", false), v -> lookOfLock("plate", v)).words("фон плашка");
        pages.toggle("Город под погодой", () -> lockLook().optBoolean("place", true), v -> lookOfLock("place", v));

        pages.group(null);
        pages.go("Открыть Good Lock", null, this::openLockStar).words("lockstar локстар гуд лок виджеты");
        pages.foot("Good Lock, затем LockStar: включите его, откройте правку экрана блокировки и добавьте виджеты «fuzkafx: часы», «fuzkafx: дата» "
                + "и «fuzkafx: погода». Вид меняется здесь и сразу виден там. Цифры вытягиваются по высоте рамки, которую вы задали в LockStar. Стекло на блокировке "
                + "нарисованное: обои оно не искажает.\n\nУбрать часы Samsung: в LockStar нажмите на них, откройте «Стиль», в самом конце списка перейдите в ClockFace и сохраните там "
                + "пустой циферблат.");
    }

    private ClockSheet clockSheet;

    /** The same sheet as for the clock on the home screen. */
    private void lockClock() {
        if (clockSheet != null) return;
        final org.json.JSONObject o = lockLook();
        clockSheet = new ClockSheet(this, o, 1.5f, root.getHeight(), insetB, new ClockSheet.Host() {
            @Override public void changed(boolean done) {
                if (!done) return;
                store.setLockLook(o.toString());
                LockWidgets.update(SettingsActivity.this);
                pages.sync(true);
                showPreview();
            }

            @Override public void stretch() {}

            @Override public Boolean plate() { return null; }

            @Override public void setPlate(boolean on) {}

            @Override public void colour(int start, java.util.function.IntConsumer pick) { pickColor("Цвет часов", start, pick::accept); }
        }, this::closeClock);
        root.addView(clockSheet, new FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH));
        clockSheet.show();
    }

    private void closeClock() {
        if (clockSheet == null) return;
        final ClockSheet s = clockSheet;
        clockSheet = null;
        s.hide(() -> root.removeView(s));
    }

    private void openLockStar() {
        for (String p : new String[]{"com.samsung.systemui.lockstar", "com.samsung.android.goodlock"}) {
            Intent i = getPackageManager().getLaunchIntentForPackage(p);
            if (i == null) continue;
            openPage(i);
            return;
        }
        toast("Good Lock не найден: он есть в Galaxy Store");
    }

    private void putFilm() {
        toast("Выберите «Экран блокировки»");
        if (!LockFilm.choose(this)) toast("На этом телефоне нет окна живых обоев");
    }

    /** Something slow with a picture or a video; `then` when it went well. */
    private void lockJob(String start, java.util.concurrent.Callable<String> job, Runnable then) {
        if (start != null) toast(start);
        new Thread(() -> {
            String said;
            boolean good = true;
            try {
                said = job.call();
            } catch (Throwable e) {
                good = false;
                said = "Не получилось" + (e.getMessage() == null ? "" : ": " + e.getMessage());
            }
            final String m = said;
            final boolean ok = good;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (m != null) toast(m);
                pages.sync(true);
                lockSource = null;
                showPreview();
                if (ok && then != null) then.run();
            });
        }, "lock-screen").start();
    }

    private ImageView lockPic;
    /** The picture before softening, small: read once, the sliders only work on it. */
    private android.graphics.Bitmap lockSource;
    private int lockSourceOf = -1, lockGen;

    /** The lock screen as it will be: its picture, softened and darkened, and the widgets as Android draws them. */
    private void lockPreview() {
        if (lockPic == null || lockPic.getParent() != preview || preview.getChildCount() == 0) {
            preview.removeAllViews();
            preview.setBackground(Kit.round(0xFF20242C, k.dp(26)));
            lockPic = new ImageView(this);
            lockPic.setScaleType(ImageView.ScaleType.CENTER_CROP);
            preview.addView(lockPic, new FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH));
            lockSource = null;
        }
        while (preview.getChildCount() > 1) preview.removeViewAt(1);
        try {
            LinearLayout row = k.line();
            row.setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10));
            LinearLayout.LayoutParams a = Kit.lp(0, Kit.MATCH, 2f), b = Kit.lp(0, Kit.MATCH, 1f);
            b.leftMargin = k.dp(8);
            FrameLayout clock = new FrameLayout(this), weather = new FrameLayout(this);
            android.os.Bundle size = new android.os.Bundle();
            size.putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 200);
            size.putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 216);
            clock.addView(LockWidgets.clock(this, lockLook(), size).apply(this, clock));
            weather.addView(LockWidgets.weather(this).apply(this, weather));
            row.addView(clock, a);
            row.addView(weather, b);
            preview.addView(row, new FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH));
        } catch (RuntimeException e) {
            android.util.Log.w("fuzkafx", "lock preview: " + e);
        }
        final int gen = ++lockGen, src = store.lockSrc(), soft = store.lockBlur(), dim = store.lockDim();
        final android.graphics.Bitmap had = lockSourceOf == src ? lockSource : null;
        new Thread(() -> {
            android.graphics.Bitmap s = had, out = null;
            try {
                if (s == null) {
                    s = LockWall.source(this, src);
                    if (s != null) s = android.graphics.Bitmap.createScaledBitmap(s, 420, Math.max(1, Math.round(420f * s.getHeight() / s.getWidth())), true);
                }
                if (s != null) out = LockWall.made(s, soft, dim);
            } catch (RuntimeException | OutOfMemoryError e) {
                android.util.Log.w("fuzkafx", "lock picture: " + e);
            }
            final android.graphics.Bitmap from = s, pic = out;
            runOnUiThread(() -> {
                if (gen != lockGen || lockPic == null) return;
                lockSource = from;
                lockSourceOf = src;
                lockPic.setImageBitmap(pic);
            });
        }, "lock-picture").start();
    }

    // ------------------------------------------------------------------ gestures and effects

    static final String[] TURNS = {"Обычное", "Куб", "Стопка", "Затухание", "Карусель"};

    private void gesturesPage() {
        pages.group("Жесты");
        pages.menu("Свайп вниз", new String[]{"Уведомления", "Поиск приложений", "Ничего"}, store::swipeDown, store::setSwipeDown).words("шторка");
        pages.toggle("Свайп вверх по значку", store::iconSwipe, store::setIconSwipe).words("быстрое действие");
        pages.foot("Быстрое действие приложения: камера откроет селфи, мессенджер — последний чат. Какое именно, выбирается в меню значка.");
        pages.group(null);
        pages.toggle("Боковая панель", store::edgePanel, v -> {
            store.setEdgePanel(v);
            EdgeService.sync(this, true);
        }).words("край экрана edge избранное");
        pages.foot("Полоска у края экрана в любом приложении: свайп от неё открывает избранное. Удерживайте полоску, чтобы перенести её выше, "
                + "ниже или на другой край.");

        pages.group("Листание экранов");
        pages.tiles("Листание", TURNS, 5, 48, store::pageEffect, store::setPageEffect, t -> {
            for (int i = 0; i < t.size(); i++) t.get(i).pic.show(new Turn(i, rp.t1));
        }).words("эффект анимация страниц перелистывание");

        pages.group("Движение");
        pages.toggle("Параллакс", store::parallax, store::setParallax).words("наклон гироскоп");
        pages.slider("Сила параллакса", 10, 100, " %", store::parallaxPct, store::setParallaxPct).when(store::parallax);
        pages.slider("Глубина значков", 0, 100, " %", store::depthPct, store::setDepthPct).when(store::parallax).words("логотип парит");
        pages.toggle("Прокрутка обоев", store::wallScroll, store::setWallScroll).words("широкие листание");
        pages.menu("Скорость анимаций", new String[]{"Плавно", "Обычно", "Быстро"}, store::animSpeed, store::setAnimSpeed);
        pages.foot("При наклоне значки и обои сдвигаются в разные стороны. Широкие обои (16:9, 4:3) сдвигаются и при листании экранов.");

        pages.group("Размытие и затемнение");
        pages.toggle("Размытие", store::blur, store::setBlur).words("блюр");
        pages.slider("Сила размытия", 10, 100, " %", store::blurPct, store::setBlurPct).when(store::blur).words("блюр");
        pages.go("Точная настройка", null, () -> open("blur")).words("затемнение поиск папка меню обои");
        pages.foot("Размываются обои за списком приложений и рабочий стол за папкой.");
    }

    /** How the pages turn, in two strokes: the page that leaves and the one that comes. */
    static final class Turn extends Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path q = new android.graphics.Path();
        private final int kind, ink;

        Turn(int kind, int ink) {
            this.kind = kind;
            this.ink = ink;
        }

        /** A page: left and right edge, its height there (shares of the tile), how solid. */
        private void page(android.graphics.Canvas c, float l, float r, float hl, float hr, float a) {
            float s = getBounds().width(), x = getBounds().left, y = getBounds().exactCenterY();
            q.reset();
            q.moveTo(x + l * s, y - hl * s);
            q.lineTo(x + r * s, y - hr * s);
            q.lineTo(x + r * s, y + hr * s);
            q.lineTo(x + l * s, y + hl * s);
            q.close();
            p.setColor(U.alpha(ink, Math.round(255 * a)));
            p.setStrokeWidth(s * 0.06f);
            p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            p.setStyle(android.graphics.Paint.Style.FILL_AND_STROKE);
            c.drawPath(q, p);
        }

        @Override
        public void draw(android.graphics.Canvas c) {
            switch (kind) {
                case 1: page(c, 0.21f, 0.47f, 0.19f, 0.26f, 0.9f); page(c, 0.55f, 0.79f, 0.26f, 0.19f, 0.45f); break;
                case 2: page(c, 0.52f, 0.76f, 0.17f, 0.17f, 0.4f); page(c, 0.24f, 0.55f, 0.25f, 0.25f, 0.95f); break;
                case 3: page(c, 0.22f, 0.47f, 0.24f, 0.24f, 0.9f); page(c, 0.55f, 0.79f, 0.24f, 0.24f, 0.2f); break;
                case 4: page(c, 0.17f, 0.29f, 0.15f, 0.18f, 0.45f); page(c, 0.38f, 0.62f, 0.25f, 0.25f, 0.95f); page(c, 0.71f, 0.83f, 0.18f, 0.15f, 0.45f); break;
                default: page(c, 0.21f, 0.46f, 0.24f, 0.24f, 0.9f); page(c, 0.55f, 0.79f, 0.24f, 0.24f, 0.45f);
            }
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter f) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private void blurPage() {
        pages.group("Затемнение");
        pages.slider("За списком и поиском", 0, 100, " %", store::drawerBg, store::setDrawerBg).words("затемнение");
        pages.slider("За папкой", 0, 90, " %", store::folderDim, store::setFolderDim).words("затемнение");
        pages.slider("Обои на столе", 0, 80, " %", store::homeDim, store::setHomeDim).words("затемнение обоев темнее");
        pages.group("Размытие");
        pages.slider("За папкой и меню", 0, 100, " %", store::folderBlur, store::setFolderBlur).words("размытие блюр");
    }

    // ------------------------------------------------------------------ permissions, copies

    private void accessPage() {
        pages.group("Доступы");
        pages.access("Основной лаунчер", "Открывается кнопкой «Домой»", R.drawable.ui_home, this::isDefault, this::requestHome).words("по умолчанию главный экран");
        pages.access("Обои", "Стекло, параллакс, размытие, автокопия", R.drawable.ui_wallpaper, WallLayer::canRead, () -> Launcher.openWallAccess(this))
                .words("все файлы разрешение");
        pages.access("Уведомления", "Точки и числа, обложки музыки", R.drawable.ui_bell, this::notifGranted,
                () -> openPage(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))).words("разрешение");
        pages.access("Контакты", "Люди в поиске", R.drawable.ui_person, () -> Search.contactsAllowed(this), () -> openPage(new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())))).words("разрешение");
        pages.go("Работа в фоне", () -> Oem.skin(), () -> Oem.openBackground(this)).words("батарея автозапуск не выгружать");
        String note = Oem.note();
        pages.foot(note != null ? note : "Если точки уведомлений или боковая панель пропадают, снимите с лаунчера ограничения батареи.");

        pages.group("Резервная копия");
        pages.act("Сохранить в файл", R.drawable.ui_save, false, () -> saveFile("fuzkafx-home.json", REQ_SAVE)).words("экспорт бэкап перенос");
        pages.act("Восстановить из файла", R.drawable.ui_open, false, () -> openFile("*/*", REQ_OPEN)).words("импорт бэкап вернуть");
        if (Backup.hasAuto()) {
            pages.act("Восстановить автокопию", R.drawable.ui_open, false, () -> confirmRestore(Backup.readAuto()));
        }
        final String undo = Backup.readUndo(this);
        if (undo != null) {
            long at = Backup.savedAt(undo);
            pages.go("Вернуть как было", () -> at == 0 ? "" : when(at), () -> new OneDialog(this, "Вернуть как было")
                    .message("Стол и настройки станут такими, какими были до последнего сброса, темы, смены сетки или восстановления.")
                    .buttons("Отмена", "Вернуть", () -> {
                        if (Backup.restore(this, undo)) finish();
                    }, false).show()).words("отменить сброс тема");
        }
        pages.foot(WallLayer.canRead() ? "Автокопия обновляется сама при каждом изменении и лежит в Documents/fuzkafx."
                : "Автокопия включится вместе с доступом к обоям.");

        pages.group(null);
        if (Crash.last(this) != null) {
            pages.act("Отправить отчёт о сбое", R.drawable.ui_report, false, () -> Crash.share(this)).words("ошибка вылет");
        }
        pages.go("Для разработчика", null, () -> open("dev"));
        pages.act("Сбросить главный экран", R.drawable.ui_trash, true, () -> new OneDialog(this, "Сбросить главный экран")
                .message("Значки вернутся на места по умолчанию. Папки и виджеты будут удалены.")
                .buttons("Отмена", "Сбросить", () -> {
                    Backup.safety(this);
                    store.setResetRequested(true);
                    finish();
                }, true).show()).words("очистить заново");
    }

    private String when(long at) {
        java.util.Date d = new java.util.Date(at);
        return (android.text.format.DateUtils.isToday(at) ? "" : DateFormat.format("d MMM", d) + ", ") + DateFormat.getTimeFormat(this).format(d);
    }

    private void devPage() {
        pages.group(null);
        pages.toggle("Замеры производительности", store::perfOn, v -> {
            store.setPerfOn(v);
            Perf.setOn(v || store.perfOverlay());
        });
        pages.toggle("Счётчик кадров на экране", store::perfOverlay, v -> {
            store.setPerfOverlay(v);
            Perf.setOn(v || store.perfOn());
        }).words("fps");
        pages.go("Результаты", null, () -> {
            final String r = Perf.report(this);
            new OneDialog(this, "Результаты замеров").message(r).buttons("Сбросить", "Скопировать", () -> {
                android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
                if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("fuzkafx замеры", r));
            }, false).onNegative(Perf::reset).show();
        });
        pages.foot("Включите замеры, попользуйтесь столом пару минут и откройте результаты: кадры в покое и в движении, время запуска и тяжёлых "
                + "операций. Счётчик сам добавляет один кадр в секунду.");
        pages.group("Видеочип");
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            pages.toggle("Стекло на видеочипе", store::gpuGlass, store::setGpuGlass).words("gpu");
        }
        pages.toggle("Размытие в половинном размере", store::halfBlur, store::setHalfBlur).words("gpu блюр");
        pages.foot("С ними всё выглядит так же, а работает легче. Выключите, если стекло или размытие вдруг рисуется неправильно.");
    }

    // ------------------------------------------------------------------ themes

    private Pager carousel;
    private int themeAt = -1;
    /** The pictures (and the button) are with the wallpapers of the themes, not with the one that is set. */
    private boolean themeWalls;
    /** The cards: the themes, before them the look someone has set up by hand, if there is one (null). */
    private final List<Styles.Theme> cards = new ArrayList<>();
    private final List<Kit.Pic> themePics = new ArrayList<>();
    private boolean[] themeDone = new boolean[0];
    private TextView themeName, themeWhat, themeSet, themeBack;
    private int themeShown;
    /** The card that was on before the last theme was put on here, and whether the wallpaper was one's own then. */
    private int wasAt = -1;
    private boolean wasOwnWall;

    private void themesPage() {
        if (!pages.reading()) {
            Kit.Segments s = new Kit.Segments(k, new String[]{"Мои обои", "Обои темы"}, themeWalls ? 1 : 0, i -> {
                themeWalls = i == 1;
                nameTheme();
                pictures();
            });
            LinearLayout.LayoutParams sl = k.wide(2);
            sl.leftMargin = sl.rightMargin = k.dp(16);
            list.addView(s, sl);
            buildCarousel();
        } else {
            for (Styles.Theme t : Styles.THEMES) pages.custom("Тема «" + t.name + "»", null, null).words(t.what);
        }
        pages.group("Файл с видом");
        pages.act("Сохранить в файл", R.drawable.ui_save, false, () -> saveFile("fuzkafx-theme.json", REQ_THEME_SAVE)).words("тема экспорт поделиться");
        pages.act("Поставить из файла", R.drawable.ui_open, false, () -> openFile("*/*", REQ_THEME_OPEN)).words("тема импорт");
        pages.foot("В файле значки, цвета, шрифт, док и папки, без обоев. Его можно отправить другу.");
    }

    private void buildCarousel() {
        Mini.Screen scr = Mini.screen(this);
        int tall = U.clamp(Math.round(getResources().getDisplayMetrics().heightPixels * 0.47f), k.dp(220), k.dp(440));
        int wide = Math.round(tall * scr.w / (float) scr.h), gap = k.dp(18);
        carousel = new Pager(this);
        LinearLayout strip = new LinearLayout(this);
        strip.setClipChildren(false);
        carousel.addView(strip);
        carousel.setClipToPadding(false);
        carousel.setClipChildren(false);
        int side = (getResources().getDisplayMetrics().widthPixels - root.getPaddingLeft() - root.getPaddingRight() - wide) / 2;
        carousel.setPadding(side, k.dp(8), side, k.dp(8));
        carousel.setPageWidth(wide + gap);
        wasAt = -1;
        cards.clear();
        if (Styles.theme(store) < 0 || Styles.own(this) != null) cards.add(null);
        cards.addAll(Arrays.asList(Styles.THEMES));
        themePics.clear();
        themeDone = new boolean[cards.size()];
        for (int i = 0; i < cards.size(); i++) {
            final int n = i;
            Kit.Pic p = new Kit.Pic(k, wide, tall, k.dp(30));
            p.setContentDescription(themeTitle(i));
            Kit.role(p, "android.widget.Button");
            p.setOnClickListener(v -> carousel.snapToPage(n, true));
            LinearLayout.LayoutParams l = Kit.lp(wide, tall, 0);
            if (i > 0) l.leftMargin = gap;
            strip.addView(p, l);
            themePics.add(p);
        }
        LinearLayout.LayoutParams cl = Kit.lp(Kit.MATCH, tall + k.dp(16), 0);
        cl.topMargin = k.dp(10);
        list.addView(carousel, cl);

        themeName = k.text("", 21, rp.t1, 600);
        themeName.setGravity(Gravity.CENTER);
        list.addView(themeName, k.wide(8));
        themeWhat = k.text("", 15, rp.t2);
        themeWhat.setGravity(Gravity.CENTER);
        themeWhat.setPadding(k.dp(24), k.dp(2), k.dp(24), 0);
        list.addView(themeWhat, k.wide(0));
        LinearLayout act = k.line();
        act.setGravity(Gravity.CENTER);
        themeBack = k.button("Вернуть прежний", false, this::undoTheme);
        LinearLayout.LayoutParams bl = Kit.lp(Kit.WRAP, Kit.WRAP, 0);
        bl.rightMargin = k.dp(10);
        act.addView(themeBack, bl);
        themeSet = k.button("Поставить", true, this::askTheme);
        act.addView(themeSet);
        LinearLayout.LayoutParams al = k.wide(14);
        al.bottomMargin = k.dp(20);
        list.addView(act, al);

        themeShown = U.clamp(themeAt >= 0 ? themeAt : themeOn(), 0, cards.size() - 1);
        themeAt = -1;
        final Pager c = carousel;
        c.setOnScroll(this::turnThemes);
        c.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                c.removeOnLayoutChangeListener(this);
                c.snapToPage(themeShown, false);
                turnThemes();
            }
        });
        nameTheme();
    }

    /** The card of the look that is on now. */
    private int themeOn() {
        int t = Styles.theme(store);
        return t < 0 ? 0 : cards.indexOf(Styles.THEMES[t]);
    }

    private String themeTitle(int i) { return cards.get(i) == null ? "Свой вид" : "Тема «" + cards.get(i).name + "»"; }

    /** The nearer to the middle, the larger and clearer; the words are those of the one in the middle. */
    private void turnThemes() {
        if (carousel == null) return;
        float pos = carousel.position();
        for (int i = 0; i < themePics.size(); i++) {
            float off = Math.min(1f, Math.abs(i - pos));
            View v = themePics.get(i);
            v.setScaleX(1f - 0.1f * off);
            v.setScaleY(1f - 0.1f * off);
            v.setAlpha(1f - 0.35f * off);
        }
        int now = carousel.currentPage();
        if (now == themeShown) return;
        themeShown = now;
        carousel.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        nameTheme();
    }

    private void nameTheme() {
        if (carousel == null) return;
        Styles.Theme t = cards.get(themeShown);
        boolean on = themeShown == themeOn() && (t == null || !themeWalls);
        themeName.setText(t == null ? "Свой вид" : t.name);
        themeWhat.setText(t == null ? (on ? "Каким стол настроен сейчас" : "Каким стол был до темы")
                : t.what);
        themeSet.setText(on ? "Стоит сейчас" : "Поставить");
        themeSet.setEnabled(!on);
        themeSet.setTextColor(on ? rp.t2 : 0xFFFFFFFF);
        themeSet.setBackground(k.press(on ? U.alpha(rp.t1, rp.dark ? 0x1F : 0x12) : rp.fill, k.dp(22)));
        themeBack.setVisibility(wasAt >= 0 && themeShown != wasAt ? View.VISIBLE : View.GONE);
    }

    /** "Поставить". A wallpaper that could not be put aside is not replaced without a word: it would be gone for good. */
    private void askTheme() {
        final int card = themeShown;
        boolean walls = themeWalls && cards.get(card) != null;
        WallLayer live = WallLayer.current;
        if (!walls || WallLayer.themed(this) || live != null && live.active()) {
            putTheme(card, walls);
            return;
        }
        new OneDialog(this, "Сменить обои?")
                .message("Нынешние обои лаунчер прочитать не может, поэтому вернуть их потом не сумеет: придётся ставить "
                        + "заново в настройках телефона. Тема без обоев поставится, если выбрать наверху «Мои обои».")
                .buttons("Отмена", "Сменить", () -> putTheme(card, true), false).show();
    }

    /** This card becomes the look of the home screen; walls: with the wallpaper of the theme. */
    private void putTheme(int card, boolean walls) {
        final Styles.Theme t = cards.get(card);
        boolean ownWall = !WallLayer.themed(this);
        Backup.safety(this);
        Styles.keepOwn(this, store);
        wasAt = themeOn();
        wasOwnWall = ownWall;
        Map<String, Object> sets = t != null ? t.sets : Styles.own(this) == null ? null : Styles.read(Styles.own(this));
        if (sets != null) store.putBack(sets);
        themeSet.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        if (walls) themeWall(t);
        else if (t == null && !ownWall) ownWall();
        else lookChanged();
    }

    /** Back to the card (and the wallpaper) from before the last one that was put on. */
    private void undoTheme() {
        int at = wasAt;
        if (at < 0 || carousel == null) return;
        Styles.Theme t = cards.get(at);
        boolean ownWall = wasOwnWall, themed = WallLayer.themed(this);
        carousel.snapToPage(at, true);
        putTheme(at, false);
        if (t != null && ownWall && themed) ownWall();
        else if (t != null && !ownWall) themeWall(t);
        wasAt = -1;
        nameTheme();
    }

    /** The settings are other ones: this page and its own colours follow, without being built anew. */
    private void lookChanged() {
        Look.update(this, store);
        if (Ramp.system(this).fill != rp.fill) {
            skin();
            paint();
            find.setBackground(findPlate());
        }
        pages.sync(false);
        nameTheme();
    }

    private void themeWall(final Styles.Theme t) {
        final Mini.Screen s = Mini.screen(this);
        setWall("Ставлю обои…", () -> {
            WallLayer.adoptTheme(this, Walls.render(t.wall, s.w, s.h, true));
            return "Тема и обои стоят";
        }, "Тема стоит, а обои поставить не получилось");
    }

    private void ownWall() {
        setWall("Возвращаю обои…", () -> WallLayer.bringBack(getApplicationContext()) ? "Прежние вид и обои вернулись"
                : "Вид вернулся, а прежние обои лаунчер прочитать не мог", "Вид вернулся, а обои поставить не получилось");
    }

    private void setWall(String start, final java.util.concurrent.Callable<String> job, final String failed) {
        toast(start);
        lookChanged();
        new Thread(() -> {
            String msg;
            try {
                msg = job.call();
            } catch (Throwable e) {
                msg = failed;
            }
            wallIsSet(msg);
        }, "theme-wallpaper").start();
    }

    private void wallIsSet(final String msg) {
        runOnUiThread(() -> {
            if (isDestroyed()) return;
            toast(msg);
            WallLayer live = WallLayer.current;
            if (live != null) live.reload(Look.labelLight ? 0x66000000 : 0x4DFFFFFF);
            lookChanged();
        });
    }

    // ------------------------------------------------------------------ pictures in the tiles

    private final List<Mini.Tiles> tileSets = new ArrayList<>();

    private Mini mini() {
        if (mini == null) mini = new Mini(this, apps(), Mini.screen(this));
        return mini;
    }

    private Mini.Wall wall() {
        if (wall == null) wall = Mini.Wall.now(this);
        return wall;
    }

    private boolean deskDone;

    /** The pictures of this page are drawn again, a few on each turn of the loop: the page itself is never held up. */
    private void pictures() {
        root.removeCallbacks(nextPicture);
        deskDone = section != null;
        if (mini != null) mini.forget();
        for (Mini.Tiles t : tileSets) t.again();
        java.util.Arrays.fill(themeDone, false);
        if (missingBadge != null && section == null) missingBadge.run();
        root.postDelayed(nextPicture, switching ? Motion.medium() : 0);
    }

    private final Runnable nextPicture = new Runnable() {
        @Override public void run() {
            if (isDestroyed()) return;
            if (carousel != null && carousel.moving()) {   // a picture takes longer than a frame: not while the cards are on their way
                root.postDelayed(this, 60);
                return;
            }
            long until = SystemClock.uptimeMillis() + 7;
            do {
                if (!mini().work(until) && !onePicture()) return;
            } while (SystemClock.uptimeMillis() < until);
            root.postDelayed(this, 10);
        }
    };

    /** Asks for the next picture; false when there is none left, or it waits for its wallpaper. */
    private boolean onePicture() {
        if (!deskDone) {
            deskDone = true;
            mini().desk(null, wall(), false, deskPic.size(), deskPic::show);
            return true;
        }
        for (Mini.Tiles t : tileSets) if (t.next(mini(), wall())) return true;
        if (carousel == null) return false;
        int at = carousel.currentPage(), best = -1;
        for (int i = 0; i < themeDone.length; i++) if (!themeDone[i] && (best < 0 || Math.abs(i - at) < Math.abs(best - at))) best = i;
        if (best < 0) return false;
        final int n = best;
        themeDone[n] = true;
        final Styles.Theme t = cards.get(n);
        if (!themeWalls || t == null) {
            showTheme(n, wall(), false);
            return true;
        }
        final Pager mine = carousel;
        final Mini.Screen s = Mini.screen(this);
        new Thread(() -> {
            final Mini.Wall w = Mini.Wall.drawn(t.wall, s.w / 2, s.h / 2);
            root.post(() -> {
                if (isDestroyed() || carousel != mine || !themeWalls) return;
                showTheme(n, w, true);
                root.postDelayed(nextPicture, 10);
            });
        }, "theme-picture").start();
        return false;
    }

    private void showTheme(int i, Mini.Wall w, boolean ownPalette) {
        Styles.Theme t = cards.get(i);
        String own = t == null && Styles.theme(store) >= 0 ? Styles.own(this) : null;
        Kit.Pic to = themePics.get(i);
        mini().desk(t != null ? t.sets : own != null ? Styles.read(own) : null, w, ownPalette, to.size(), to::show);
    }

    // ------------------------------------------------------------------ the example over the page

    /** How tall the example of this page is, dp; 0: it has none. */
    private int example() {
        if (section == null) return 0;
        // the names under the icons are as large as the phone's text: the example grows with them
        float line = 1.35f * getResources().getConfiguration().fontScale * ("fonts".equals(section) ? 16 : store.labelSp());
        int more = store.labels() ? Math.max(0, Math.round(line - 16)) : 0;
        switch (section) {
            case "icons": case "shine": case "colors": case "fonts": return 168 + more;
            case "dock": case "folders": return 188 + more;
            case "lock": return 236;
            case "home": case "drawer": return 200 + 2 * more;
            default: return 0;
        }
    }

    /** A slice of the home screen on the wallpaper, made again on every change. */
    private void showPreview() {
        if (preview.getParent() == null) return;
        if ("lock".equals(section)) {
            lockPreview();
            return;
        }
        preview.removeAllViews();
        Mini.Wall w = wall();
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, w.tones(this));
        bg.setCornerRadius(k.dp(26));
        preview.setBackground(bg);
        // with access to the wallpaper the example stands on the real one, and the glass shows it
        if (w.sharp != null) preview.addView(new PreviewWall(this, w.sharp, w.frost), new FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH));

        Apps apps = apps();
        apps.recolor();
        List<Apps.Entry> pick = new ArrayList<>();
        for (Item it : store.load()) {
            if (it.type != Item.APP) continue;
            Apps.Entry e = apps.get(it.comp);
            if (e != null && !pick.contains(e)) pick.add(e);
            if (pick.size() == 21) break;
        }
        for (Apps.Entry e : apps.visible()) {
            if (pick.size() >= 21) break;
            if (!pick.contains(e) && apps.hasLogo(e)) pick.add(e);
        }
        // each page shows what its own settings change
        if ("folders".equals(section)) folderPreview(apps, pick);
        else if ("drawer".equals(section)) drawerPreview(apps, pick);
        else if ("home".equals(section)) homePreview(apps, pick);
        else iconPreview(apps, pick);
    }

    private void iconPreview(Apps apps, List<Apps.Entry> pick) {
        int n = Math.min(4, pick.size());
        int iconPx = Math.round(k.dp(52) * store.iconPct() / 100f);
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < n; i++) {
            Apps.Entry e = pick.get(i);
            row.addView(U.iconView(this, apps.icon(e), e.label, iconPx, store.labels()), Kit.lp(0, Kit.WRAP, 1f));
        }
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(Kit.MATCH, Kit.WRAP, Gravity.TOP);
        // icons made larger take the air above them, not the dock's place
        rl.setMargins(k.dp(12), Math.max(k.dp(4), k.dp(16) - (iconPx - k.dp(52)) / 2), k.dp(12), 0);
        preview.addView(row, rl);

        // the dock as it is set up: style, number of icons, width, height, corners, margin, glass
        final float z = 0.74f;   // the example is smaller than the screen
        LinearLayout dock = new LinearLayout(this);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setPadding(k.dp(6), 0, k.dp(6), 0);
        if (store.dockStyle() == 0) dock.setBackground(GlassBg.plate(this, k.dp(store.dockRadius() * z), store.dockGlass() / 40f));
        int dn = Math.min(store.dockCols(), pick.size() - n);
        int dockH = k.dp(store.dockHeight() * z);
        // same rule as the real dock: as big as the icons above, times the dock size setting
        int dockPx = Math.min(Math.round(iconPx * store.dockIconPct() / 100f), dockH - k.dp(10));
        if (store.dockLabels()) dockPx = Math.min(dockPx, dockH - k.dp(26));
        for (int i = 0; i < dn; i++) {
            Apps.Entry e = pick.get(n + i);
            dock.addView(U.iconView(this, apps.icon(e), e.label, Math.max(1, dockPx), store.dockLabels()), Kit.lp(0, Kit.MATCH, 1f));
        }
        int dockW = store.dockWidth() == 1 ? Math.round(dn * dockH * 0.92f) + k.dp(12) : Kit.MATCH;
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(dockW, dockH, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dl.setMargins(k.dp(12), 0, k.dp(12), k.dp(Math.max(4, store.dockMargin() * z)));
        if (dn > 0 && store.dockStyle() != 2) preview.addView(dock, dl);
    }

    /** Folders: a large folder as set up, a strip, a small folder tile and the clock widget. */
    private void folderPreview(Apps apps, List<Apps.Entry> pick) {
        BigFolder.Host none = new BigFolder.Host() {
            @Override public void launch(Apps.Entry e, View from) {}
            @Override public void open(Item folder, View from) {}
        };
        Item big = new Item(Item.FOLDER);
        big.title = "Большая папка";
        for (Apps.Entry e : pick) big.kids.add(e.key);
        LinearLayout row = k.line();
        row.setPadding(k.dp(14), k.dp(12), k.dp(14), k.dp(12));
        row.addView(new BigFolder(this, big, apps, Look.bigLabel && store.labels(), none), Kit.lp(k.dp(150), Kit.MATCH, 0));
        LinearLayout right = k.column();
        Item strip = new Item(Item.FOLDER);
        strip.title = "Полоска";
        for (int i = Math.min(4, pick.size()) - 1; i >= 0; i--) strip.kids.add(pick.get(pick.size() - 1 - i).key);
        right.addView(new BigFolder(this, strip, apps, Look.bigLabel && store.labels(), none), Kit.lp(Kit.MATCH, 0, 1f));
        LinearLayout bottom = k.line();
        Item small = new Item(Item.FOLDER);
        for (int i = 0; i < Math.min(9, pick.size()); i++) small.kids.add(pick.get(i).key);
        TextView tile = Mini.folderTile(this, small, apps, Math.round(k.dp(50) * store.iconPct() / 100f), store.labels());
        if (tile != null) bottom.addView(tile, Kit.lp(0, Kit.WRAP, 1f));
        bottom.addView(new BuiltinView(this, BuiltinView.CLOCK, true, true), Kit.lp(0, k.dp(74), 1.6f));
        right.addView(bottom, k.wide(8));
        LinearLayout.LayoutParams rl = Kit.lp(0, Kit.MATCH, 1f);
        rl.leftMargin = k.dp(14);
        row.addView(right, rl);
        preview.addView(row, new FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH));
    }

    /** App list: grid or list, its columns and how dense its background is. */
    private void drawerPreview(Apps apps, List<Apps.Entry> pick) {
        View shade = new View(this);
        shade.setBackgroundColor(U.alpha(Look.light ? 0xFF000000 : 0xFFF4F4F6, Math.round(store.drawerBg() * 2.4f)));
        preview.addView(shade, new FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH));
        LinearLayout box = k.column();
        box.setPadding(k.dp(12), k.dp(14), k.dp(12), k.dp(6));
        int ink = Look.light ? 0xFFFFFFFF : 0xFF111111;
        TextView search = k.text("Поиск", 14, U.alpha(ink, 0xAA));
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setPadding(k.dp(16), 0, k.dp(16), 0);
        search.setBackground(new GlassBg(this, 0f, k.dp(18), 0f, false));
        box.addView(search, Kit.lp(Kit.MATCH, k.dp(36), 0));
        if (store.drawerStyle() == 1) {
            for (int i = 0; i < Math.min(4, pick.size()); i++) {
                Apps.Entry e = pick.get(i);
                LinearLayout r = k.line();
                ImageView iv = new ImageView(this);
                iv.setImageDrawable(apps.icon(e));
                r.addView(iv, Kit.lp(k.dp(29), k.dp(29), 0));
                TextView t = k.text(e.label.toString(), 15, ink);
                t.setPadding(k.dp(14), 0, 0, 0);
                t.setSingleLine(true);
                r.addView(t);
                LinearLayout.LayoutParams l = Kit.lp(Kit.MATCH, k.dp(33), 0);
                l.topMargin = k.dp(3);
                box.addView(r, l);
            }
        } else {
            int cols = store.drawerCols() == 0 ? store.cols() : store.drawerCols();
            for (int rr = 0; rr < 2; rr++) box.addView(iconRow(apps, pick, rr * cols, cols, Math.min(k.dp(40), k.dp(240f / cols)), true, false), k.wide(11));
        }
        preview.addView(box, new FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH));
    }

    private LinearLayout iconRow(Apps apps, List<Apps.Entry> pick, int from, int cols, int px, boolean labels, boolean dot) {
        LinearLayout r = new LinearLayout(this);
        for (int i = from; i < from + cols; i++) {
            if (i >= pick.size()) {
                r.addView(new View(this), Kit.lp(0, 1, 1f));
                continue;
            }
            Apps.Entry e = pick.get(i);
            Drawable d = apps.icon(e);
            if (dot && i == 1 && d instanceof GlassIcon) ((GlassIcon) d).demoCount = 3;
            r.addView(U.iconView(this, d, e.label, px, labels), Kit.lp(0, Kit.WRAP, 1f));
        }
        return r;
    }

    /** Home screen: the grid's columns, labels, a notification badge and the page indicator. */
    private void homePreview(Apps apps, List<Apps.Entry> pick) {
        LinearLayout box = k.column();
        box.setPadding(k.dp(10), k.dp(14), k.dp(10), k.dp(10));
        int cols = store.cols();
        int px = Math.min(Math.round(k.dp(52) * store.iconPct() / 100f), k.dp(250f / cols));
        int rows = cols >= 6 && !store.labels() ? 3 : 2;
        for (int r = 0; r < rows; r++) box.addView(iconRow(apps, pick, r * cols, cols, px, store.labels(), store.dots()), k.wide(r == 0 ? 0 : 8));
        preview.addView(box, new FrameLayout.LayoutParams(Kit.MATCH, Kit.WRAP, Gravity.TOP));
        PageDots dots = new PageDots(this);
        dots.setStyle(store.pageIndicator());
        dots.set(3, 1f);
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(Kit.MATCH, k.dp(20), Gravity.BOTTOM);
        dl.bottomMargin = k.dp(8);
        preview.addView(dots, dl);
    }

    /** The installed apps for the example, with icons of their own: it tries looks the home screen does not have yet. */
    private Apps apps() {
        if (previewApps == null) previewApps = Apps.like(this);
        return previewApps;
    }

    // ------------------------------------------------------------------ files, system pages, answers

    private static final int REQ_SAVE = 11, REQ_OPEN = 12, REQ_THEME_SAVE = 13, REQ_THEME_OPEN = 14, REQ_WALL_PIC = 15, REQ_LOCK_PIC = 16, REQ_LOCK_FILM = 17;

    /** The system's window for choosing a file; phones without one said nothing and closed the settings. */
    private void openFile(String type, int req) {
        file(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(type), req);
    }

    private void saveFile(String name, int req) {
        file(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").putExtra(Intent.EXTRA_TITLE, name), req);
    }

    private void file(Intent i, int req) {
        try {
            startActivityForResult(i.addCategory(Intent.CATEGORY_OPENABLE), req);
        } catch (RuntimeException e) {
            toast("На телефоне нет окна выбора файлов: включите приложение «Файлы»");
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    /** Opens a page of the phone's settings, if this phone has it. */
    private void openPage(Intent i) {
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            toast("На этом телефоне такой страницы нет");
        }
    }

    private boolean notifGranted() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        return nm != null && nm.isNotificationListenerAccessGranted(new ComponentName(this, NotifService.class));
    }

    private boolean isDefault() {
        RoleManager rm = getSystemService(RoleManager.class);
        return rm != null && rm.isRoleHeld(RoleManager.ROLE_HOME);
    }

    /** When the system's "default home app" dialog was asked for (an answer within 0.6 s: never shown). */
    private long roleAskedAt;

    private void requestHome() {
        try {
            RoleManager rm = getSystemService(RoleManager.class);
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                roleAskedAt = SystemClock.uptimeMillis();
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 1);
                return;
            }
        } catch (RuntimeException ignored) {
        }
        Oem.openHomeSettings(this);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 1) {
            // the system's dialog was not shown at all (some skins): the user saying "no" in it
            // is not a reason to open another settings screen
            boolean neverShown = SystemClock.uptimeMillis() - roleAskedAt < 600;
            if (!isDefault() && (res != RESULT_CANCELED || neverShown)) Oem.openHomeSettings(this);
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            if (req == REQ_SAVE) {
                write(uri, Backup.export(this, true));
                toast("Копия сохранена");
            } else if (req == REQ_OPEN) {
                confirmRestore(read(uri));
            } else if (req == REQ_THEME_SAVE) {
                write(uri, Backup.exportKeys(this, "fuzkafx-theme", Styles.KEYS));
                toast("Вид сохранён");
            } else if (req == REQ_WALL_PIC) {
                toast("Ставлю обои…");
                WallLayer.adoptFrom(this, uri, this::wallIsSet);
            } else if (req == REQ_LOCK_PIC) {
                lockJob(null, () -> {
                    LockWall.keep(this, WallLayer.fit(U.decodeUpright(this, uri, 4000), this));
                    store.setLockSrc(1);
                    return null;
                }, null);
            } else if (req == REQ_LOCK_FILM) {
                lockJob("Готовлю видео…", () -> {
                    LockFilm.adopt(this, uri);
                    return null;
                }, this::putFilm);
            } else if (req == REQ_THEME_OPEN) {
                String json = read(uri);
                Backup.safety(this);   // "Вернуть как было" brings back the look from before the theme
                Styles.keepOwn(this, store);
                if (Backup.restoreKeys(this, "fuzkafx-theme", json, Styles.KEYS)) {
                    build();   // the look of the file is a card of its own now
                    toast("Вид из файла стоит");
                } else {
                    toast("Это не тема fuzkafx");
                }
            }
        } catch (Exception e) {
            toast("Не получилось: " + e.getMessage());
        }
    }

    private void write(Uri uri, String s) throws java.io.IOException {
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
            out.write(s.getBytes(StandardCharsets.UTF_8));
        }
    }

    private String read(Uri uri) throws java.io.IOException {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            return Backup.read(in);
        }
    }

    private void confirmRestore(final String json) {
        if (json == null) return;
        long at = Backup.savedAt(json);
        String when = at == 0 ? "" : " от " + DateFormat.getMediumDateFormat(this).format(at) + " " + DateFormat.getTimeFormat(this).format(at);
        new OneDialog(this, "Восстановить рабочий стол")
                .message("Значки, папки, виджеты и настройки заменятся копией" + when + ". Виджеты других приложений "
                        + "встанут на свои места; если система спросит, можно ли их показывать, разрешите. "
                        + "Нынешний стол вернёт «Вернуть как было».")
                .buttons("Отмена", "Восстановить", () -> {
                    Backup.safety(this);
                    if (Backup.restore(this, json)) finish();
                    else toast("Это не копия fuzkafx launcher");
                }, false)
                .show();
    }

    private void pickHidden() {
        final List<Apps.Entry> all = apps().all();
        final Set<String> hidden = store.hidden();
        String[] names = new String[all.size()];
        final boolean[] checked = new boolean[all.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = all.get(i).label.toString();
            checked[i] = hidden.contains(all.get(i).key);
        }
        new OneDialog(this, "Скрытые приложения").multi(names, checked).buttons("Отмена", "Готово", () -> {
            Set<String> out = new HashSet<>();
            for (int i = 0; i < checked.length; i++) if (checked[i]) out.add(all.get(i).key);
            store.setHidden(out);
            changed(true);
        }, false).show();
    }
}
