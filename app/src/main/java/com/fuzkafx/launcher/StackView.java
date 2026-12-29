package com.fuzkafx.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * A stack of the launcher's widgets on one glass plate, like the iPhone's Smart Stack: swipe
 * sideways to go through them (weather, music, clock ...), dots show where you are, and it can
 * turn the pages by itself.
 */
final class StackView extends FrameLayout {
    interface Tap {
        void tap(BuiltinView v);
    }

    final List<BuiltinView> pages = new ArrayList<>();
    private float pos;          // current page, fractional while moving
    private int current;
    private final int slop;
    private float downX, downY, startPos;
    private boolean swiping;
    private VelocityTracker vt;
    private ValueAnimator anim;
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean auto;
    private final Runnable turn = new Runnable() {
        @Override public void run() {
            if (!isAttachedToWindow() || pages.size() < 2) return;
            // only while the home screen is on screen: no animations behind other apps
            if (!swiping && getWindowVisibility() == VISIBLE && isShown()) goTo((current + 1) % pages.size());
            postDelayed(this, 9000);
        }
    };

    StackView(Context c, Item it, boolean panel, final Tap tap) {
        super(c);
        setWillNotDraw(false);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        if (panel) {
            int pl = it.opts.optInt("plate", -1);
            GlassBg plate = pl >= 0 ? GlassBg.plate(c, U.dp(c, 28), pl / 40f) : new GlassBg(c, 0f, U.dp(c, 28), 0f, false);
            plate.rimInside = true;
            setBackground(plate);
        }
        setClipToOutline(true);
        List<String> kinds = kinds(it);
        for (String k : kinds) {
            final BuiltinView bv = new BuiltinView(c, k, false, false);
            bv.onPlate = panel;   // it sits on the stack's glass: inks like a widget with its own plate
            org.json.JSONObject o = it.opts.optJSONObject("o_" + k);
            if (o != null) bv.setOpts(o);
            bv.setOnClickListener(v -> tap.tap(bv));
            if (BuiltinView.MUSIC.equals(k) && it.opts.optBoolean("smart", true)) {
                // music starts somewhere: the stack turns to it, like the iPhone's Smart Stack
                final int idx = pages.size();
                bv.onPlaying = () -> {
                    if (current != idx && !swiping) goTo(idx);
                };
            }
            pages.add(bv);
            addView(bv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
        current = U.clamp(it.opts.optInt("page", 0), 0, Math.max(0, pages.size() - 1));
        pos = current;
        auto = it.opts.optBoolean("auto", false);
        place();
    }

    static List<String> kinds(Item it) {
        List<String> out = new ArrayList<>();
        JSONArray a = it.opts.optJSONArray("kinds");
        if (a != null) for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        if (out.isEmpty()) {
            out.add(BuiltinView.WEATHER);
            out.add(BuiltinView.MUSIC);
            out.add(BuiltinView.CLOCK);
        }
        return out;
    }

    BuiltinView currentPage() {
        return pages.isEmpty() ? null : pages.get(current);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (auto) postDelayed(turn, 9000);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(turn);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        place();
    }

    private void place() {
        int W = Math.max(1, getWidth());
        for (int i = 0; i < pages.size(); i++) {
            View v = pages.get(i);
            float off = i - pos;
            v.setTranslationX(off * W);
            v.setVisibility(Math.abs(off) < 1.01f ? VISIBLE : INVISIBLE);
            // the next one comes in a little smaller and fainter, like a card from a stack
            float k = 1f - 0.06f * Math.min(1f, Math.abs(off));
            v.setScaleX(k);
            v.setScaleY(k);
            v.setAlpha(1f - 0.5f * Math.min(1f, Math.abs(off)));
        }
        invalidate();
    }

    void goTo(int page) {
        goTo(page, 0f);
    }

    /** v: the finger's speed when it let go, in pages per second. */
    private void goTo(int page, float v) {
        page = U.clamp(page, 0, pages.size() - 1);
        current = page;
        if (anim != null) anim.cancel();
        anim = Motion.spring(pos, page, v, Motion.PAGES, 0.5f / Math.max(1, getWidth()));
        anim.addUpdateListener(a -> {
            pos = (float) a.getAnimatedValue();
            place();
        });
        if (v == 0f) anim.start();
        else Motion.go(anim);
        Object tag = getTag();
        if (tag instanceof Item) {
            try {
                ((Item) tag).opts.put("page", page);
            } catch (org.json.JSONException ignored) {
            }
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                swiping = false;
                return false;
            case MotionEvent.ACTION_MOVE:
                float dx = e.getX() - downX, dy = e.getY() - downY;
                // a sideways swipe is ours before the pages behind take it (they wait for a full slop)
                if (pages.size() > 1 && Math.abs(dx) > slop * 0.5f && Math.abs(dx) > Math.abs(dy) * 1.3f) {
                    swiping = true;
                    startPos = pos;
                    downX = e.getX();   // from here on it follows the finger: no jump by the way made so far
                    if (anim != null) anim.cancel();
                    getParent().requestDisallowInterceptTouchEvent(true);
                    if (vt != null) vt.recycle();
                    vt = VelocityTracker.obtain();
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!swiping) return super.onTouchEvent(e);
        if (vt != null) vt.addMovement(e);
        int W = Math.max(1, getWidth());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE: {
                float p = startPos - (e.getX() - downX) / W;
                // past the first and last card it resists
                if (p < 0) p = p * 0.3f;
                if (p > pages.size() - 1) p = pages.size() - 1 + (p - pages.size() + 1) * 0.3f;
                pos = p;
                place();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                float v = 0;
                if (vt != null) {
                    vt.computeCurrentVelocity(1000);
                    v = vt.getXVelocity();
                    vt.recycle();
                    vt = null;
                }
                int target = Math.round(pos);
                if (v < -600) target = (int) Math.floor(pos) + 1;
                else if (v > 600) target = (int) Math.ceil(pos) - 1;
                swiping = false;
                int was = current;
                goTo(target, -v / W);
                if (current != was) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                return true;
            }
        }
        return true;
    }

    @Override
    protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        if (pages.size() < 2) return;
        float d = getResources().getDisplayMetrics().density;
        float r = 2.6f * d, gap = 9 * d;
        float x0 = getWidth() / 2f - (pages.size() - 1) * gap / 2f, y = getHeight() - 9 * d;
        for (int i = 0; i < pages.size(); i++) {
            float a = 1f - Math.min(1f, Math.abs(i - pos));
            dot.setColor(U.alpha(Look.onGlass, Math.round(0x55 + 0xAA * a)));
            c.drawCircle(x0 + i * gap, y, r + a * 0.8f * d, dot);
        }
    }
}
