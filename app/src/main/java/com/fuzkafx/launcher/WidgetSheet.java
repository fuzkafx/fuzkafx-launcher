package com.fuzkafx.launcher;

import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/** Bottom sheet with every widget, its preview and size in cells. */
final class WidgetSheet extends Sheet {
    interface Pick {
        void pick(AppWidgetProviderInfo info);
    }

    interface PickBuiltin {
        void pick(String kind);
    }

    private static final int OWN = BuiltinView.KINDS.length;

    private final Ramp rp;
    private final int cols;
    private final List<AppWidgetProviderInfo> list;
    private final List<String> titles;
    /** Rows on the list: negative = own widget (-1 - index), else index in `list`. */
    private final List<Integer> shown = new ArrayList<>();
    /** Previews made small once; they are read on another thread (big pictures made the list stutter). */
    private final Map<AppWidgetProviderInfo, Bitmap> previews = new HashMap<>();
    private final ExecutorService loader = Executors.newSingleThreadExecutor();

    WidgetSheet(Context c, List<AppWidgetProviderInfo> list, List<String> titles,
                int insetB, int maxH, final Pick pick, final PickBuiltin pickOwn, int cols,
                final Runnable dismiss) {
        super(c, "Виджеты", insetB, dismiss);
        rp = Ramp.system(c);
        this.cols = cols;
        this.list = list;
        this.titles = titles;
        filter("");

        final EditText search = new EditText(c);
        search.setHint("Поиск виджетов и приложений");
        search.setSingleLine(true);
        search.setTextColor(rp.t1);
        search.setHintTextColor(rp.muted);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        GradientDrawable sb = new GradientDrawable();
        sb.setCornerRadius(U.dp(c, 24));
        sb.setColor(U.alpha(rp.t1, 0x12));
        search.setBackground(sb);
        Drawable si = c.getDrawable(R.drawable.ui_search).mutate();
        si.setTint(rp.t2);
        si.setBounds(0, 0, U.dp(c, 20), U.dp(c, 20));
        search.setCompoundDrawables(si, null, null, null);
        search.setCompoundDrawablePadding(U.dp(c, 10));
        search.setPadding(U.dp(c, 16), 0, U.dp(c, 16), 0);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, U.dp(c, 48));
        sl.setMargins(U.dp(c, 20), 0, U.dp(c, 20), U.dp(c, 8));
        panel.addView(search, sl);

        final ListView lv = new ListView(c);
        lv.setDivider(null);
        lv.setSelector(new RippleDrawable(ColorStateList.valueOf(U.alpha(rp.t1, 0x14)), null, null));
        final Rows rows = new Rows();
        lv.setAdapter(rows);
        lv.setOnItemClickListener((p, v, pos, id) -> {
            dismiss.run();
            int k = shown.get(pos);
            if (k < 0) pickOwn.pick(BuiltinView.KINDS[-1 - k]);
            else pick.pick(list.get(k));
        });
        lv.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScroll(AbsListView v, int first, int visible, int total) {}
            @Override public void onScrollStateChanged(AbsListView v, int state) {
                if (state == SCROLL_STATE_TOUCH_SCROLL) hideKeyboard();   // it covers the lower rows
            }
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable s) {
                filter(s.toString().trim());
                rows.notifyDataSetChanged();
                lv.setSelection(0);
            }
        });
        int rowH = U.dp(c, 80);
        // the grip, title and search above take ~120dp and the navigation bar below takes insetB:
        // the list gets only what is left, or its last rows could not be reached
        int listH = Math.min((OWN + list.size()) * rowH, Math.max(rowH * 3, maxH - U.dp(c, 140) - insetB));
        panel.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listH));
    }

    /** Rows whose app or widget name has this text; when none has, the way app names are searched. */
    private void filter(String text) {
        shown.clear();
        String q = text.toLowerCase(Locale.getDefault());
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < OWN; i++) all.add(-1 - i);
        for (int i = 0; i < list.size(); i++) all.add(i);
        for (int k : all) if (name(k).toLowerCase(Locale.getDefault()).contains(q)) shown.add(k);
        if (shown.isEmpty()) shown.addAll(Names.find(all, text, this::name, k -> 0));
    }

    private String name(int k) {
        return k < 0 ? BuiltinView.title(BuiltinView.KINDS[-1 - k]) + " fuzkafx" : titles.get(k);
    }

    private static final class Holder {
        ImageView preview;
        TextView name, size;
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return i; }
        @Override public long getItemId(int i) { return i; }
        // each of the launcher's own widgets keeps its row with a live miniature
        @Override public int getViewTypeCount() { return OWN + 1; }
        @Override public int getItemViewType(int pos) { return shown.get(pos) < 0 ? -1 - shown.get(pos) : OWN; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            int k = shown.get(pos);
            if (k < 0) return convert != null ? convert : ownRow(BuiltinView.KINDS[-1 - k]);
            View row = convert != null ? convert : row();
            Holder h = (Holder) row.getTag();
            AppWidgetProviderInfo info = list.get(k);
            String full = titles.get(k);
            int cut = full.indexOf(" — ");
            String app = cut < 0 ? full : full.substring(0, cut);
            h.name.setText(cut < 0 ? full : full.substring(cut + 3));
            Context c = getContext();
            int w = info.targetCellWidth > 0 ? info.targetCellWidth
                    : Math.max(1, Math.round(info.minWidth / (float) U.dp(c, 72)));
            int t = info.targetCellHeight > 0 ? info.targetCellHeight
                    : Math.max(1, Math.round(info.minHeight / (float) U.dp(c, 88)));
            h.size.setText(app + " · " + w + " × " + t);
            preview(h.preview, info);
            return row;
        }
    }

    private void preview(final ImageView iv, final AppWidgetProviderInfo info) {
        iv.setTag(info);
        Bitmap b = previews.get(info);
        iv.setImageBitmap(b);
        if (b != null || previews.containsKey(info)) return;
        final Context app = getContext().getApplicationContext();
        final int dpi = getResources().getDisplayMetrics().densityDpi, w = U.dp(app, 72), h = U.dp(app, 48);
        try {
            loader.execute(() -> {
                if (iv.getTag() != info) return;   // scrolled past already
                Bitmap made = null;
                try {
                    Drawable d = info.loadPreviewImage(app, dpi);
                    if (d == null) d = info.loadIcon(app, dpi);
                    made = small(d, w, h);
                } catch (RuntimeException | OutOfMemoryError ignored) {
                }
                final Bitmap got = made;
                post(() -> {
                    previews.put(info, got);
                    if (iv.getTag() == info) iv.setImageBitmap(got);
                });
            });
        } catch (RejectedExecutionException ignored) {   // the sheet is closing
        }
    }

    /** The picture drawn into w x h at most, keeping its proportions. */
    private static Bitmap small(Drawable d, int w, int h) {
        if (d == null) return null;
        float iw = d.getIntrinsicWidth(), ih = d.getIntrinsicHeight();
        if (iw <= 0 || ih <= 0) iw = ih = h;
        float k = Math.min(w / iw, h / ih);
        int bw = Math.max(1, Math.round(iw * k)), bh = Math.max(1, Math.round(ih * k));
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, bw, bh);
        d.draw(new Canvas(b));
        return b;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        loader.shutdownNow();
    }

    private LinearLayout base(FrameLayout well, int wellColor, Holder h) {
        Context c = getContext();
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(U.dp(c, 24), U.dp(c, 8), U.dp(c, 24), U.dp(c, 8));
        GradientDrawable wb = new GradientDrawable();
        wb.setCornerRadius(U.dp(c, 12));
        wb.setColor(wellColor);
        well.setBackground(wb);
        row.addView(well, new LinearLayout.LayoutParams(U.dp(c, 88), U.dp(c, 64)));
        LinearLayout txt = new LinearLayout(c);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.setPadding(U.dp(c, 16), 0, 0, 0);
        h.name = new TextView(c);
        h.name.setSingleLine(true);
        h.name.setEllipsize(TextUtils.TruncateAt.END);
        h.name.setTextColor(rp.t1);
        h.name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        h.size = new TextView(c);
        h.size.setTextColor(rp.muted);
        h.size.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        h.size.setFontFeatureSettings("tnum");
        txt.addView(h.name);
        txt.addView(h.size);
        row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setTag(h);
        return row;
    }

    private View row() {
        Context c = getContext();
        Holder h = new Holder();
        FrameLayout well = new FrameLayout(c);
        h.preview = new ImageView(c);
        h.preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        int p = U.dp(c, 8);
        il.setMargins(p, p, p, p);
        well.addView(h.preview, il);
        return base(well, rp.raised, h);
    }

    /** A row for one of the launcher's own widgets, with a live miniature. */
    private View ownRow(String kind) {
        Context c = getContext();
        Holder h = new Holder();
        FrameLayout well = new FrameLayout(c);
        well.addView(new BuiltinView(c, kind, false, false), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        // the colour stands in for the wallpaper under the glass
        View row = base(well, Look.labelLight ? 0xFF2B2D33 : 0xFFDADCE2, h);
        h.name.setText(BuiltinView.title(kind));
        int[] sp = BuiltinView.span(kind, cols);
        h.size.setText("fuzkafx, стекло · " + sp[0] + " × " + sp[1]);
        return row;
    }
}
