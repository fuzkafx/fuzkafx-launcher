package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

/** Colour picker: a hue ring around a saturation/brightness square, plus the HEX code. */
final class ColorPicker extends LinearLayout {
    interface Cb {
        void color(int c);
    }

    private final float[] hsv = new float[3];
    private final Wheel wheel;
    private final EditText hex;
    private final View swatch;
    private boolean typing;
    private Cb cb;

    ColorPicker(Context c, int start, Ramp rp) {
        super(c);
        setOrientation(VERTICAL);
        Color.colorToHSV(start, hsv);
        wheel = new Wheel(c);
        addView(wheel, new LayoutParams(LayoutParams.MATCH_PARENT, U.dp(c, 260)));
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        swatch = new View(c);
        row.addView(swatch, new LayoutParams(U.dp(c, 40), U.dp(c, 40)));
        hex = new EditText(c);
        hex.setSingleLine(true);
        hex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        hex.setTextColor(rp.t1);
        hex.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        hex.setTypeface(android.graphics.Typeface.MONOSPACE);
        hex.setBackground(null);
        hex.setPadding(U.dp(c, 16), 0, 0, 0);
        hex.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable e) {
                if (typing) return;
                String t = e.toString().trim().replace("#", "");
                if (t.length() != 6) return;
                try {
                    Color.colorToHSV(0xFF000000 | Integer.parseInt(t, 16), hsv);
                    wheel.invalidate();
                    update(false);
                } catch (NumberFormatException ignored) {
                }
            }
        });
        row.addView(hex, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        LayoutParams rl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rl.topMargin = U.dp(c, 12);
        addView(row, rl);
        update(true);
    }

    void onColor(Cb cb) {
        this.cb = cb;
    }

    int color() {
        return Color.HSVToColor(hsv);
    }

    private void update(boolean text) {
        int col = color();
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(col);
        g.setStroke(Math.max(1, U.dp(getContext(), 1)), 0x33000000);
        swatch.setBackground(g);
        if (text) {
            typing = true;
            hex.setText(String.format("#%06X", col & 0xFFFFFF));
            typing = false;
        }
        if (cb != null) cb.color(col);
    }

    private final class Wheel extends View {
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sq = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private int grab;   // 1 ring, 2 square

        Wheel(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float R = Math.min(cx, cy) - U.dp(getContext(), 8);
            float th = U.dp(getContext(), 22);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(th);
            int[] hues = new int[13];
            for (int i = 0; i < 13; i++) hues[i] = Color.HSVToColor(new float[]{i * 30f % 360f, 1f, 1f});
            ring.setShader(new SweepGradient(cx, cy, hues, null));
            c.drawCircle(cx, cy, R - th / 2f, ring);
            float half = (R - th - U.dp(getContext(), 14)) / (float) Math.sqrt(2);
            box.set(cx - half, cy - half, cx + half, cy + half);
            int pure = Color.HSVToColor(new float[]{hsv[0], 1f, 1f});
            sq.setShader(new LinearGradient(box.left, 0, box.right, 0, 0xFFFFFFFF, pure, Shader.TileMode.CLAMP));
            c.drawRoundRect(box, U.dp(getContext(), 8), U.dp(getContext(), 8), sq);
            sq.setShader(new LinearGradient(0, box.top, 0, box.bottom, 0x00000000, 0xFF000000, Shader.TileMode.CLAMP));
            c.drawRoundRect(box, U.dp(getContext(), 8), U.dp(getContext(), 8), sq);
            // knobs
            double a = Math.toRadians(hsv[0]);
            float kr = th / 2f - U.dp(getContext(), 2);
            drawKnob(c, cx + (float) Math.cos(a) * (R - th / 2f), cy + (float) Math.sin(a) * (R - th / 2f), kr, pure);
            drawKnob(c, box.left + hsv[1] * box.width(), box.top + (1f - hsv[2]) * box.height(), kr, color());
        }

        private void drawKnob(Canvas c, float x, float y, float r, int fill) {
            knob.setStyle(Paint.Style.FILL);
            knob.setColor(fill);
            c.drawCircle(x, y, r, knob);
            knob.setStyle(Paint.Style.STROKE);
            knob.setStrokeWidth(U.dp(getContext(), 3));
            knob.setColor(0xFFFFFFFF);
            c.drawCircle(x, y, r, knob);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                getParent().requestDisallowInterceptTouchEvent(true);
                grab = box.contains(x, y) ? 2 : 1;
            }
            if (grab == 1) {
                float deg = (float) Math.toDegrees(Math.atan2(y - cy, x - cx));
                hsv[0] = (deg + 360f) % 360f;
            } else {
                hsv[1] = U.clamp((x - box.left) / box.width(), 0f, 1f);
                hsv[2] = U.clamp(1f - (y - box.top) / box.height(), 0f, 1f);
            }
            invalidate();
            update(true);
            return true;
        }
    }
}
