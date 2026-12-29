package com.fuzkafx.launcher;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

final class U {
    private U() {}

    /**
     * A picture from a content address, sampled down to about maxSide on its long side (a camera
     * photo at full size does not fit in memory) and turned upright (EXIF rotation).
     */
    static android.graphics.Bitmap decodeUpright(Context c, android.net.Uri uri, int maxSide) throws java.io.IOException {
        android.content.ContentResolver cr = c.getContentResolver();
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (java.io.InputStream in = cr.openInputStream(uri)) {
            android.graphics.BitmapFactory.decodeStream(in, null, o);
        }
        if (o.outWidth <= 0 || o.outHeight <= 0) throw new java.io.IOException("не картинка");
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2;
        android.graphics.BitmapFactory.Options d = new android.graphics.BitmapFactory.Options();
        d.inSampleSize = sample;
        android.graphics.Bitmap b;
        try (java.io.InputStream in = cr.openInputStream(uri)) {
            b = android.graphics.BitmapFactory.decodeStream(in, null, d);
        }
        if (b == null) throw new java.io.IOException("не картинка");
        android.graphics.Matrix m = new android.graphics.Matrix();
        try (java.io.InputStream in = cr.openInputStream(uri)) {
            int or = in == null ? 1 : new android.media.ExifInterface(in)
                    .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
            switch (or) {
                case 2: m.setScale(-1, 1); break;
                case 3: m.setRotate(180); break;
                case 4: m.setRotate(180); m.postScale(-1, 1); break;
                case 5: m.setRotate(90); m.postScale(-1, 1); break;
                case 6: m.setRotate(90); break;
                case 7: m.setRotate(-90); m.postScale(-1, 1); break;
                case 8: m.setRotate(-90); break;
                default:
            }
        } catch (Exception ignored) {
            // no EXIF in this format: as it is
        }
        if (m.isIdentity()) return b;
        return android.graphics.Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static boolean night(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | (clamp(a, 0, 255) << 24);
    }

    /** "1 значок", "3 значка", "5 значков". */
    static String count(int n, String one, String few, String many) {
        int ten = n % 10, hundred = n % 100;
        return n + " " + (ten == 1 && hundred != 11 ? one : ten >= 2 && ten <= 4 && (hundred < 12 || hundred > 14) ? few : many);
    }

    static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Icon with an optional label underneath: the building block of every icon on screen. */
    static TextView iconView(Context c, Drawable icon, CharSequence label, int iconPx, boolean showLabel) {
        TextView t = new IconView(c);
        t.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setCompoundDrawablePadding(dp(c, 4));
        t.setPadding(dp(c, 2), 0, dp(c, 2), 0);
        styleLabel(t);
        bindIcon(t, icon, label, iconPx, showLabel);
        return t;
    }

    static void styleLabel(TextView t) {
        t.setTextColor(Look.labelColor);
        t.setTypeface(Look.labelFont);
        if (Look.labelLight) t.setShadowLayer(dp(t.getContext(), 3), 0, dp(t.getContext(), 1), 0x73000000);
        else t.setShadowLayer(0, 0, 0, 0);
    }

    static void bindIcon(TextView t, Drawable icon, CharSequence label, int iconPx, boolean showLabel) {
        if (icon != null) icon.setBounds(0, 0, iconPx, iconPx);
        t.setCompoundDrawables(null, icon, null, null);
        t.setText(showLabel ? label : "");
        t.setContentDescription(label);
        // an empty label still takes a line of text under the icon and pushes it up
        // off centre (the dock): without a label the text line shrinks to nothing
        if (showLabel) {
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Look.labelSp);
            t.setCompoundDrawablePadding(dp(t.getContext(), 4));
            t.setIncludeFontPadding(true);
        } else {
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 1);
            t.setCompoundDrawablePadding(0);
            t.setIncludeFontPadding(false);
        }
    }

    /** An animation duration scaled by the speed setting. */
    static long ms(long base) {
        return Math.round(base * Look.speed);
    }

    /** Shrinks the view a little while it is pressed. */
    static void pressable(View v) {
        StateListAnimator sla = new StateListAnimator();
        sla.addState(new int[]{android.R.attr.state_pressed}, scale(v, 0.92f, 90));
        sla.addState(new int[0], scale(v, 1f, 140));
        v.setStateListAnimator(sla);
    }

    private static AnimatorSet scale(View v, float s, long ms) {
        AnimatorSet set = new AnimatorSet();
        set.playTogether(ObjectAnimator.ofFloat(v, View.SCALE_X, s), ObjectAnimator.ofFloat(v, View.SCALE_Y, s));
        set.setDuration(ms);
        return set;
    }

    /**
     * Icon with its label, centred as a block in whatever height it gets.
     * A TextView always draws its top drawable at the top padding and centres only
     * the text, so the icon has to be pushed down by hand.
     */
    static final class IconView extends TextView {
        IconView(Context c) {
            super(c);
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int top = 0;
            if (MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY) {
                Drawable d = getCompoundDrawables()[1];
                int content = d == null ? 0 : d.getBounds().height();
                if (getText().length() > 0) content += getCompoundDrawablePadding() + getLineHeight();
                top = Math.max(0, (MeasureSpec.getSize(hSpec) - content) / 2);
            }
            if (top != getPaddingTop()) setPadding(getPaddingLeft(), top, getPaddingRight(), 0);
            super.onMeasure(wSpec, hSpec);
        }
    }

    /**
     * Asks for a picture: the phone's photo window (all photos and albums), then its gallery, then
     * the files window, whichever this phone has. False if it has none of them.
     */
    static boolean pickPicture(android.app.Activity a, int req) { return pick(a, req, false); }

    /** The same for a video. */
    static boolean pickFilm(android.app.Activity a, int req) { return pick(a, req, true); }

    private static boolean pick(android.app.Activity a, int req, boolean film) {
        String type = film ? "video/*" : "image/*";
        android.content.Intent[] ways = {
                new android.content.Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).setType(type),
                new android.content.Intent(android.content.Intent.ACTION_PICK)
                        .setDataAndType(film ? android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                                : android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, type),
                new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).setType(type)
                        .addCategory(android.content.Intent.CATEGORY_OPENABLE)};
        for (android.content.Intent i : ways) {
            try {
                a.startActivityForResult(i, req);
                return true;
            } catch (RuntimeException noSuchWindow) {
                // the next one
            }
        }
        return false;
    }
}
