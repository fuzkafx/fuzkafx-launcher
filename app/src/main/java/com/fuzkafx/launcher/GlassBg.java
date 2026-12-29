package com.fuzkafx.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Liquid-glass panel drawn in code: almost transparent body with a faint tint of
 * the wallpaper palette, a vertical sheen, a rim that catches light on two
 * opposite corners and (optionally) a specular highlight along the top edge.
 * Strength and variant come from Look (settings + wallpaper).
 */
class GlassBg extends Drawable {
    private final Paint darkP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tintP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint frostP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix frostM = new Matrix(), hostM = new Matrix();
    private android.graphics.Bitmap frostOf;
    /** Off for tiles that sit on an opaque card (folder panel, menus). */
    boolean frost = true;
    private int tintColor;
    private final Paint glowP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bandP = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Icon tiles follow the shape setting; panels (dock, widgets) stay rounded rectangles. */
    boolean shaped;
    /** A shape of its own (a folder's), -1: the shape setting. */
    int shapeOverride = -1;
    /** A colour of its own under the glass (a folder's), 0: none. */
    int tintOverride;
    private final Matrix lightM = new Matrix();
    private Shader rimShader;
    private final Path tile = new Path();
    private final Path spec = new Path();
    protected final RectF r = new RectF();
    private boolean subtle;
    private float k;
    /** The plate this tile lies on (an icon in a large folder): what shows through the tile has its colour too. */
    GlassBg under;
    /** This plate fills a view that cuts off all outside it: the rim lies wholly inside the edge. */
    boolean rimInside;
    private final Path rimLine = new Path();
    /** Glass of any outline, somewhere in its view: a figure of the clock. */
    private RectF part;
    private Path outline;
    /** The plate under it is the background of the same view. */
    boolean here;

    protected void cut(RectF box, Path outline) {
        part = box;
        this.outline = outline;
    }

    /** The light along the edge; a glass of its own outline draws it its own way. */
    protected void drawRim(Canvas c, Shader light, int alpha) {
        rimP.setAlpha(alpha);
        c.drawPath(rimInside ? rimLine : tile, rimP);
    }

    /** A plate with a density of its own (the dock, a large folder, a widget); all else follows the setting. */
    private boolean own;
    private final boolean withSpec;
    private final float radiusRel;
    private float radiusPx;
    private final float insetRel;

    GlassBg(Context c, float radiusRel, float radiusPx, float insetRel, boolean withSpec) {
        this.radiusRel = radiusRel;
        this.radiusPx = radiusPx;
        this.insetRel = insetRel;
        this.withSpec = withSpec;
        k = Look.glass;
        ink();
        rimP.setStyle(Paint.Style.STROKE);
        specP.setStyle(Paint.Style.STROKE);
        specP.setStrokeCap(Paint.Cap.ROUND);
    }

    /** A rounded plate with a density of its own, on the scale of Look.glass. */
    static GlassBg plate(Context c, float radiusPx, float density) {
        GlassBg g = new GlassBg(c, 0f, Math.max(1f, radiusPx), 0f, false);
        g.own = true;
        g.k = density;
        g.ink();
        return g;
    }

    /** A density of its own, on the scale of Look.glass. */
    void density(float d) {
        own = true;
        k = d;
        ink();
    }

    private void ink() {
        subtle = Look.light;
        // colour of the glass itself: none, the palette, or the user's own colour (set in onBoundsChange)
        tintColor = Look.tint == 3 ? Look.tintColor : Look.tint == 0 ? Look.accent(subtle ? 300 : 400) : 0;
        // smoky glass is dark by itself, whatever the density
        int smoke = Look.tint == 2 ? 0x55 : 0;
        darkP.setColor(U.alpha(0, Math.min(255, sc(subtle ? 0x2A : 0) + smoke)));
    }

    /** The look changed (the panel over the home screen): this glass takes it on without being made anew. */
    void restyle() {
        if (!own) k = Look.glass;
        ink();
        if (!getBounds().isEmpty()) onBoundsChange(getBounds());
    }

    /** The same for a plate with corners and a density of its own. */
    void restyle(float radiusPx, float density) {
        this.radiusPx = Math.max(1f, radiusPx);
        k = density;
        restyle();
    }

    private int sc(int a) {
        return U.clamp(Math.round(a * k), 0, 255);
    }

    private int w(int a) {
        return U.alpha(0xFFFFFF, sc(a));
    }

    @Override
    protected void onBoundsChange(Rect b) {
        float ins = Math.min(b.width(), b.height()) * insetRel;
        r.set(b.left + ins, b.top + ins, b.right - ins, b.bottom - ins);
        float rad = radiusPx > 0 ? radiusPx : r.width() * radiusRel;
        tile.reset();
        if (part != null) {
            r.set(part);
            tile.set(outline);
        } else if (radiusPx <= 0 && shaped) Shapes.into(tile, shapeOverride >= 0 ? shapeOverride : Look.shape, r);   // icon tiles take the chosen shape
        else tile.addRoundRect(r, rad, rad, Path.Direction.CW);

        int[] body = subtle
                ? new int[]{w(0x38), w(0x14), w(0x26)}
                : new int[]{w(0x80), w(0x4D), w(0x66)};
        fillP.setShader(new LinearGradient(0, r.top, 0, r.bottom, body,
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));

        int[] rim = subtle
                ? new int[]{0xE6FFFFFF, 0x2EFFFFFF, 0x1FFFFFFF, 0x99FFFFFF}
                : new int[]{0xFFFFFFFF, 0x66FFFFFF, 0x4DFFFFFF, 0xCCFFFFFF};
        rimP.setStrokeWidth(Math.max(1f, Math.min(r.width(), r.height()) * 0.017f));
        rimShader = new LinearGradient(r.left, r.top, r.right, r.bottom, rim,
                new float[]{0f, 0.35f, 0.65f, 1f}, Shader.TileMode.CLAMP);
        rimP.setShader(rimShader);
        if (tintColor != 0) {
            // coloured glass: the colour gathers towards the bottom, like in a thick piece of tinted glass
            int a = Math.round(255 * Look.tintAmt);
            tintP.setColor(0xFF000000);   // glass that had no colour until now left it see-through
            tintP.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                    new int[]{U.alpha(tintColor, Math.round(a * 0.55f)), U.alpha(tintColor, a)}, null,
                    Shader.TileMode.CLAMP));
        } else {
            tintP.setShader(null);
            tintP.setColor(0);
        }
        // the shine styles
        float s = Math.min(r.width(), r.height());
        rimP.setStrokeWidth(Math.max(1f, s * 0.014f * Look.rimW));
        switch (Look.shineStyle) {
            case 0:   // soft, like iOS: light concentrated on the top-left edge, a faint echo bottom-right
                rimShader = new LinearGradient(r.left, r.top, r.right, r.bottom,
                        new int[]{0xFFFFFFFF, 0x26FFFFFF, 0x0DFFFFFF, 0x26FFFFFF, 0xB3FFFFFF},
                        new float[]{0f, 0.28f, 0.5f, 0.72f, 1f}, Shader.TileMode.CLAMP);
                break;
            case 4:   // even edge
            case 5:   // almost none: a hairline
                rimShader = new LinearGradient(r.left, r.top, r.right, r.bottom,
                        Look.shineStyle == 4 ? 0x99FFFFFF : 0x40FFFFFF, Look.shineStyle == 4 ? 0x99FFFFFF : 0x40FFFFFF,
                        Shader.TileMode.CLAMP);
                break;
            default:
        }
        rimP.setShader(rimShader);
        if (rimInside) {
            // Drawn along the very edge, half of the rim was cut off on the straight sides and not on
            // the corners, which came out twice as thick. The half that was seen goes all the way round.
            float line = Math.max(1f, rimP.getStrokeWidth() / 2f), in = line / 2f;
            rimP.setStrokeWidth(line);
            rimLine.reset();
            rimLine.addRoundRect(r.left + in, r.top + in, r.right - in, r.bottom - in,
                    Math.max(0f, rad - in), Math.max(0f, rad - in), Path.Direction.CW);
        }
        glowP.setShader(new android.graphics.RadialGradient(r.left + r.width() * 0.3f, r.top + r.height() * 0.22f,
                r.width() * 0.55f, new int[]{0x8CFFFFFF, 0x26FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP));
        bandP.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                new int[]{0x00FFFFFF, 0x00FFFFFF, 0x59FFFFFF, 0x00FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.28f, 0.36f, 0.44f, 1f}, Shader.TileMode.CLAMP));

        if (withSpec) {
            float x0 = r.left + r.width() * 0.2f;
            float x1 = r.left + r.width() * 0.78f;
            spec.reset();
            spec.moveTo(x0, r.top + r.height() * 0.085f);
            spec.quadTo((x0 + x1) / 2f, r.top + r.height() * 0.04f, x1, r.top + r.height() * 0.06f);
            specP.setStrokeWidth(Math.max(1f, r.width() * 0.03f));
            specP.setShader(new LinearGradient(x0, 0, x1, 0,
                    new int[]{0x00FFFFFF, 0xB3FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.35f, 1f},
                    Shader.TileMode.CLAMP));
        }
        invalidateSelf();
    }

    @Override
    public void draw(Canvas c) {
        if (r.isEmpty()) return;
        WallLayer.stills = !c.isHardwareAccelerated();
        // clear and lens glass: the wallpaper through the lens mesh; frosted: its blurred copy
        if (Look.glassMode == 1) drawFrost(c);
        else drawRefraction(c);
        // the body is as dense as the density setting says, in every mode: at 0 nothing is painted
        // (clear glass), so the sliders of icons, dock, large folders and widgets all work
        c.drawPath(tile, darkP);
        if (tintOverride != 0) drawColor(c, tintOverride);
        if (tintColor != 0) c.drawPath(tile, tintP);   // coloured glass, only when chosen
        c.drawPath(tile, fillP);
        // one light for all glass: the bright rim corner and the highlight follow the tilt (if wanted)
        float lx = Look.shineFollow ? Look.lightX : 0f, ly = Look.shineFollow ? Look.lightY : 0f;
        int a = Math.round(255 * Math.min(1f, Look.shine));
        lightM.setTranslate(lx * r.width() * 0.35f, ly * r.height() * 0.35f);
        rimShader.setLocalMatrix(lightM);
        drawRim(c, rimShader, a);
        // the soft style (0) is all in the rim, like on the iPhone: no patch of light on the glass itself
        if (!withSpec || Look.shine <= 0f || Look.shineStyle < 1 || Look.shineStyle > 3) return;
        c.save();
        c.clipPath(tile);
        switch (Look.shineStyle) {
            case 1:   // an arc of light along the top
                c.translate(lx * r.width() * 0.10f, ly * r.height() * 0.035f);
                specP.setAlpha(a);
                c.drawPath(spec, specP);
                break;
            case 2:   // a soft glow in the top-left corner
                c.translate(lx * r.width() * 0.25f, ly * r.height() * 0.2f);
                glowP.setAlpha(a);
                c.drawRect(r.left - r.width(), r.top - r.height(), r.right + r.width(), r.bottom + r.height(), glowP);
                break;
            case 3:   // a diagonal band sweeping across
                c.translate(lx * r.width() * 0.4f, ly * r.height() * 0.4f);
                bandP.setAlpha(a);
                c.drawRect(r.left - r.width(), r.top - r.height(), r.right + r.width(), r.bottom + r.height(), bandP);
                break;
            default:
        }
        c.restore();
    }

    /** The tile outline, for styles that paint inside it. */
    protected android.graphics.Path tile() {
        return tile;
    }

    /** Something that shows the wallpaper behind glass tiles in its window. */
    interface Backdrop {
        android.graphics.Bitmap frostBitmap();
        /** Maps the frost bitmap onto the backdrop view's own coordinates. */
        Matrix frostMatrix();
        /** The wallpaper itself and how it maps, for clear liquid glass (may be null). */
        android.graphics.Bitmap sharpBitmap();
        Matrix sharpMatrix();
        android.view.View view();
        /** The shade that lies over the wallpaper right now. */
        default int shade() { return 0; }
    }

    static final java.util.ArrayList<Backdrop> BACKDROPS = new java.util.ArrayList<>();
    /** The wallpaper of a tree of views that is only drawn into a picture (Mini), never shown in a window. */
    static Backdrop studio;

    private final Paint sharpP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix baseM = new Matrix(), sharpM = new Matrix();
    private android.graphics.Bitmap sharpOf;

    /** The lens of the plate this tile lies on, in the tile's own coordinates: middle x, y, flat part x, y, band, mid, pull; band 0: none. */
    private final float[] plateLens = new float[7];

    /** What is behind an icon in a folder is the wallpaper as the folder's glass has already bent it. */
    private void plateLens(android.view.View host, float k) {
        float[] o = plateLens;
        o[4] = 0f;
        if (under == null || under.r.isEmpty()) return;
        float hw = under.r.width() / 2f, hh = under.r.height() / 2f, band = Math.min(hw, hh) * 0.95f;
        o[0] = under.r.centerX() - (here ? 0 : host.getLeft()) - (host.getWidth() - getBounds().width()) / 2f;
        o[1] = under.r.centerY() - (here ? 0 : host.getTop()) - (host.getHeight() - getBounds().height()) / 2f;
        o[2] = Math.max(0f, hw - band);
        o[3] = Math.max(0f, hh - band);
        o[4] = Math.max(1f, band);
        o[5] = 1f + 0.22f * k * Math.min(1f, band / Math.max(1f, Math.min(hw, hh)));
        o[6] = band * 0.62f * k;
    }

    /** The backdrop in this window (the launcher's wallpaper, or the settings preview), or null. */
    private Backdrop backdrop(android.view.View host) {
        android.view.View root = host.getRootView();
        if (studio != null && studio.view().getRootView() == root) return studio;
        if (BACKDROPS.isEmpty() || !host.isAttachedToWindow()) return null;
        Backdrop one = null;
        for (int i = 0; i < BACKDROPS.size(); i++) {
            Backdrop b = BACKDROPS.get(i);
            if (b.frostBitmap() == null || b.view().getRootView() != root) continue;
            // two in one window (a page of the settings giving way to the next): the one this glass stands on
            if (one == null || !beside(host, one) && beside(host, b)) one = b;
        }
        return one;
    }

    private static boolean beside(android.view.View host, Backdrop b) {
        android.view.ViewParent box = b.view().getParent();
        for (android.view.ViewParent p = host.getParent(); p != null; p = p.getParent()) if (p == box) return true;
        return false;
    }

    /**
     * A view's on-screen placement as a flat (affine) matrix: three corners taken through its
     * real transform. Pages lean in 3D with the tilt; a perspective matrix inside the glass shader
     * picked the wallpaper from the wrong place (dark tiles over bright parts).
     */
    private boolean flatToGlobal(android.view.View v, Matrix out) {
        Matrix full = fullM;
        full.reset();
        v.transformMatrixToGlobal(full);
        float w = Math.max(1, v.getWidth()), h = Math.max(1, v.getHeight());
        polySrc[0] = 0; polySrc[1] = 0; polySrc[2] = w; polySrc[3] = 0; polySrc[4] = 0; polySrc[5] = h;
        System.arraycopy(polySrc, 0, polyDst, 0, 6);
        full.mapPoints(polyDst);
        return out.setPolyToPoly(polySrc, 0, polyDst, 0, 3);
    }

    private final float[] polySrc = new float[6], polyDst = new float[6];
    private final Matrix fullM = new Matrix();

    /** The app list and the home screen while one slides over the other, else null (see WallLayer.asIf). */
    static android.view.View slidingList, slidingHome;
    /** How much bigger the home screen will be at the end of the slide than it is right now. */
    static float homeGrow = 1f;
    private boolean veilFull;

    /** Maps the backdrop's own coordinates into this drawable's: through the screen and the host view. */
    private boolean toLocal(Backdrop bd, android.view.View host, Matrix out) {
        int as = -1;
        if (slidingList != null && bd instanceof WallLayer) {
            for (android.view.ViewParent p = host.getParent(); p instanceof android.view.View; p = p.getParent()) {
                if (p == slidingList) as = 1;
                else if (p == slidingHome) as = 0;
                else continue;
                break;
            }
        }
        WallLayer.asIf = as;
        veilFull = as == 1;
        if (!flatToGlobal(bd.view(), out)) return false;
        if (!flatToGlobal(host, hostM)) return false;
        if (as == 0 && homeGrow != 1f) {
            // the home screen is still shrunk behind the list: its glass is placed where it will
            // stand at full size
            android.view.View h = slidingHome;
            hostM.postScale(homeGrow, homeGrow, h.getLeft() + h.getTranslationX() + h.getPivotX(),
                    h.getTop() + h.getTranslationY() + h.getPivotY());
        }
        if (!hostM.invert(hostM)) return false;
        out.postConcat(hostM);
        // the list is still on its way up: the glass shows what will be behind it once it has arrived
        if (as == 1) out.postTranslate(0, slidingList.getTranslationY());
        if (host.getBackground() != this) {
            // Where the view draws this drawable inside its own frame. No scroll here: a centred
            // one-line TextView keeps a scroll of about half a million pixels, and TextView cancels
            // it itself before drawing the icon. Taking it off once more sent every tile to the
            // wallpaper's left edge (flat horizontal streaks instead of what is behind the icon).
            float ox, oy;
            if (host instanceof android.widget.TextView) {
                android.widget.TextView t = (android.widget.TextView) host;
                android.graphics.drawable.Drawable[] cd = t.getCompoundDrawables();
                if (cd[0] == this) {
                    // as the left drawable (the app list as a list): at the left padding, centred in height
                    int vspace = t.getHeight() - t.getCompoundPaddingTop() - t.getCompoundPaddingBottom();
                    ox = t.getPaddingLeft();
                    oy = t.getCompoundPaddingTop() + (vspace - getBounds().height()) / 2f;
                } else {
                    int space = t.getWidth() - t.getCompoundPaddingLeft() - t.getCompoundPaddingRight();
                    ox = t.getCompoundPaddingLeft() + (space - getBounds().width()) / 2f;
                    oy = t.getPaddingTop();
                }
            } else {
                ox = (host.getWidth() - getBounds().width()) / 2f;
                oy = (host.getHeight() - getBounds().height()) / 2f;
            }
            out.postTranslate(-ox, -oy);
        }
        return true;
    }

    /** Frosted glass: the blurred wallpaper over the whole tile, a little magnified. */
    private void drawFrost(Canvas c) {
        if (Look.frost <= 0f || !frost || !(getCallback() instanceof android.view.View)) return;
        android.view.View host = (android.view.View) getCallback();
        Backdrop bd = backdrop(host);
        if (bd == null || !toLocal(bd, host, baseM)) return;
        if (frostOf != bd.frostBitmap()) {
            frostOf = bd.frostBitmap();
            frostP.setShader(new android.graphics.BitmapShader(frostOf, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
            cm.setSaturation(1.08f);
            frostP.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
        }
        frostM.set(bd.frostMatrix());
        frostM.postConcat(baseM);
        frostM.postScale(1.14f, 1.14f, r.centerX(), r.centerY());
        frostP.getShader().setLocalMatrix(frostM);
        frostP.setAlpha(Math.round(255 * Look.frost));
        c.drawPath(tile, frostP);
        // what lies over the wallpaper shows through frosted glass too (the app list's veil,
        // the dims): without it the tiles were lighter than everything around them
        int over = between(bd, host);
        if ((over >>> 24) == 0) return;
        c.save();
        c.clipPath(tile);
        c.drawColor(over);
        c.restore();
    }

    /**
     * Clear glass, like Apple's: the middle shows the wallpaper as it is, towards the edge the
     * picture behind is pulled outwards and bent (a magnified copy fading in to the rim), so
     * lines and colour borders curve where they cross the icon's edge and move faster there
     * when the phone tilts.
     */
    private void drawRefraction(Canvas c) {
        float k = Look.refract * (Look.glassMode == 0 ? 1.35f : 1f);
        if (k <= 0.01f || !frost || !(getCallback() instanceof android.view.View)) return;
        android.view.View host = (android.view.View) getCallback();
        Backdrop bd = backdrop(host);
        if (bd == null || bd.sharpBitmap() == null || !toLocal(bd, host, baseM)) return;
        if (sharpOf != bd.sharpBitmap()) {
            sharpOf = bd.sharpBitmap();
            sharpP.setShader(new android.graphics.BitmapShader(sharpOf, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        }
        sharpM.set(bd.sharpMatrix());
        sharpM.postConcat(baseM);
        plateLens(host, k);
        if (Look.gpuGlass && android.os.Build.VERSION.SDK_INT >= 33 && c.isHardwareAccelerated()
                && drawRefractionGpu(c, host, bd, k)) return;
        if (meshK != k || meshW != r.width() || meshH != r.height() || meshX != r.left || meshY != r.top
                || !java.util.Arrays.equals(meshPlate, plateLens)) buildMesh(k);
        sharpP.getShader().setLocalMatrix(sharpM);
        c.save();
        c.clipPath(tile);
        c.drawVertices(Canvas.VertexMode.TRIANGLES, meshV.length, meshV, 0, meshT, 0, null, 0,
                meshI, 0, meshI.length, sharpP);
        // what lies between the wallpaper and this glass must show through it as well: the blur and
        // darkening of the wallpaper (app list, open folder) and the veils of the panels it sits on
        if (bd instanceof WallLayer) {
            WallLayer wl = (WallLayer) bd;
            float soft = wl.blurNow() > 0f ? wl.softAlphaNow() : 0f;
            if (soft > 0f && wl.frostBitmap() != null) {
                if (frostOf != wl.frostBitmap()) {
                    frostOf = wl.frostBitmap();
                    frostP.setShader(new android.graphics.BitmapShader(frostOf, Shader.TileMode.CLAMP,
                            Shader.TileMode.CLAMP));
                }
                frostM.set(wl.frostMatrix());
                frostM.postConcat(baseM);
                frostP.getShader().setLocalMatrix(frostM);
                frostP.setAlpha(Math.round(255 * soft));
                c.drawVertices(Canvas.VertexMode.TRIANGLES, meshV.length, meshV, 0, meshT, 0, null, 0,
                        meshI, 0, meshI.length, frostP);
                frostP.setAlpha(255);
            }
        }
        int over = between(bd, host);
        if ((over >>> 24) != 0) c.drawColor(over);
        c.restore();
    }

    /** All that this glass lays over the wallpaper, as one colour: its body, its tint, a folder's colour. */
    private int body() {
        int c = darkP.getColor();
        if (tintOverride != 0) c = overlay(c, U.alpha(tintOverride, 0x8C));
        if (tintColor != 0) c = overlay(c, U.alpha(tintColor, Math.round(255 * Look.tintAmt * 0.78f)));
        return overlay(c, w(subtle ? 0x20 : 0x5C));
    }

    private static boolean holds(android.view.View p, android.view.View wall) {
        for (android.view.ViewParent q = wall.getParent(); q != null; q = q.getParent()) if (q == p) return true;
        return false;
    }

    /**
     * Everything that lies between the wallpaper and this glass, as one colour: the shades over the
     * wallpaper and the colour backgrounds of the views around the glass (the app list's veil).
     */
    private int between(Backdrop bd, android.view.View host) {
        int veil = under == null ? 0 : under.body();
        // up to (not including) the first view that also holds the wallpaper
        android.view.ViewParent p = host.getParent();
        while (p instanceof android.view.View && !holds((android.view.View) p, bd.view())) {
            android.view.View v = (android.view.View) p;
            if (v.getBackground() instanceof android.graphics.drawable.ColorDrawable) {
                int col = ((android.graphics.drawable.ColorDrawable) v.getBackground()).getColor();
                int a = Math.round(((col >>> 24) & 0xFF) * (veilFull ? 1f : v.getAlpha()));
                if (a > 0) veil = overlay(U.alpha(col, a), veil);   // it lies under those further in
            }
            p = v.getParent();
        }
        return overlay(bd.shade(), veil);
    }

    private static final int MESH = 20;
    private float[] meshV, meshT;
    private short[] meshI;
    /** The plate's lens the mesh was made with. */
    private final float[] meshPlate = new float[7];
    private float meshK = -1f, meshW, meshH, meshX, meshY;

    // ---------------------------------------------------------------- glass on the graphics chip

    /**
     * The same lens as buildMesh, worked out for every pixel by a small program on the graphics
     * chip: the tile is one fill with this program, instead of a clip mask, a mesh of 800
     * triangles and up to four more layers (blurred copy, dims, veils).
     */
    private static final String GLASS_SKSL =
            "uniform shader sharp;\n"
            + "uniform shader frost;\n"
            + "uniform float2 c;\n"
            + "uniform float2 inner;\n"
            + "uniform float band;\n"
            + "uniform float mid;\n"
            + "uniform float pull;\n"
            + "uniform float soft;\n"
            + "uniform half4 over;\n"
            + "uniform float4 plate;\n"    // the plate under this tile: its middle and flat part
            + "uniform float3 bend;\n"     // its band (0: no plate), mid, pull
            + "half4 main(float2 p) {\n"
            + "  float2 d = p - c;\n"
            + "  float2 q = clamp(d, -inner, inner);\n"
            + "  float2 v = d - q;\n"
            + "  float len = length(v);\n"
            + "  float t = clamp(len / band, 0.0, 1.0);\n"
            + "  float2 s = d / mid;\n"
            + "  if (len > 0.001) s += v / len * pull * t * t * t;\n"
            + "  float2 uv = c + s;\n"
            + "  if (bend.x > 0.0) {\n"
            + "    float2 e = uv - plate.xy;\n"
            + "    float2 w = e - clamp(e, -plate.zw, plate.zw);\n"
            + "    float l = length(w);\n"
            + "    float a = clamp(l / bend.x, 0.0, 1.0);\n"
            + "    uv = plate.xy + e / bend.y;\n"
            + "    if (l > 0.001) uv += w / l * bend.z * a * a * a;\n"
            + "  }\n"
            + "  half4 col = sharp.eval(uv);\n"
            + "  if (soft > 0.0) col = mix(col, frost.eval(uv), half(soft));\n"
            + "  col.rgb = over.rgb + col.rgb * (1.0 - over.a);\n"
            + "  return col;\n"
            + "}\n";
    private static Object gpuShader;   // android.graphics.RuntimeShader, one for all tiles
    private static boolean gpuBroken;
    private final Paint gpuP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix gpuFrostM = new Matrix();
    private android.graphics.BitmapShader gpuSharp, gpuFrost;
    private android.graphics.Bitmap gpuSharpOf, gpuFrostOf;

    @android.annotation.TargetApi(33)
    private boolean drawRefractionGpu(Canvas c, android.view.View host, Backdrop bd, float k) {
        if (gpuBroken) return false;
        android.graphics.RuntimeShader sh;
        try {
            if (gpuShader == null) gpuShader = new android.graphics.RuntimeShader(GLASS_SKSL);
            sh = (android.graphics.RuntimeShader) gpuShader;
        } catch (RuntimeException e) {
            gpuBroken = true;   // the program did not build here: the old way stays
            android.util.Log.w("fuzkafx", "gpu glass: " + e);
            return false;
        }
        if (gpuSharpOf != bd.sharpBitmap()) {
            gpuSharpOf = bd.sharpBitmap();
            gpuSharp = new android.graphics.BitmapShader(gpuSharpOf, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            gpuSharp.setFilterMode(android.graphics.BitmapShader.FILTER_MODE_LINEAR);
        }
        gpuSharp.setLocalMatrix(sharpM);
        float soft = 0f;
        android.graphics.Bitmap fb = null;
        if (bd instanceof WallLayer) {
            WallLayer wl = (WallLayer) bd;
            soft = wl.blurNow() > 0f ? wl.softAlphaNow() : 0f;
            fb = wl.frostBitmap();
            if (fb != null && soft > 0f) {
                gpuFrostM.set(wl.frostMatrix());
                gpuFrostM.postConcat(baseM);
            } else {
                soft = 0f;
            }
        }
        int over = between(bd, host);
        if (fb != null && gpuFrostOf != fb) {
            gpuFrostOf = fb;
            gpuFrost = new android.graphics.BitmapShader(fb, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            gpuFrost.setFilterMode(android.graphics.BitmapShader.FILTER_MODE_LINEAR);
        }
        if (gpuFrost != null) gpuFrost.setLocalMatrix(soft > 0f ? gpuFrostM : sharpM);
        float cx = r.centerX(), cy = r.centerY(), hw = r.width() / 2f, hh = r.height() / 2f;
        float band = Math.min(hw, hh) * 0.95f;
        float mid = 1f + 0.22f * k * Math.min(1f, band / Math.max(1f, Math.min(hw, hh)));
        sh.setFloatUniform("c", cx, cy);
        sh.setFloatUniform("inner", Math.max(0f, hw - band), Math.max(0f, hh - band));
        sh.setFloatUniform("band", Math.max(1f, band));
        sh.setFloatUniform("mid", mid);
        sh.setFloatUniform("pull", band * 0.62f * k);
        sh.setFloatUniform("soft", soft);
        float[] u = plateLens;
        sh.setFloatUniform("plate", u[0], u[1], u[2], u[3]);
        sh.setFloatUniform("bend", u[4], u[4] > 0f ? u[5] : 1f, u[4] > 0f ? u[6] : 0f);
        float oa = ((over >>> 24) & 0xFF) / 255f;
        // premultiplied: the overlay's colour already times its own alpha
        sh.setFloatUniform("over", ((over >> 16) & 0xFF) / 255f * oa, ((over >> 8) & 0xFF) / 255f * oa,
                (over & 0xFF) / 255f * oa, oa);
        sh.setInputShader("sharp", gpuSharp);
        sh.setInputShader("frost", gpuFrost != null ? gpuFrost : gpuSharp);
        gpuP.setShader(sh);
        c.drawPath(tile, gpuP);
        return true;
    }

    /** One colour that has the effect of laying a and then b over something (both with alpha). */
    static int overlay(int a, int b) {
        int ab = (b >>> 24) & 0xFF;
        if (ab == 0) return a;
        int aa = (a >>> 24) & 0xFF;
        if (aa == 0) return b;
        float fa = aa / 255f, fb = ab / 255f;
        float oa = 1f - (1f - fa) * (1f - fb);
        int r = Math.round((((b >> 16) & 0xFF) * fb + ((a >> 16) & 0xFF) * fa * (1f - fb)) / oa);
        int g = Math.round((((b >> 8) & 0xFF) * fb + ((a >> 8) & 0xFF) * fa * (1f - fb)) / oa);
        int bl = Math.round(((b & 0xFF) * fb + (a & 0xFF) * fa * (1f - fb)) / oa);
        return (Math.round(oa * 255) << 24) | (U.clamp(r, 0, 255) << 16) | (U.clamp(g, 0, 255) << 8) | U.clamp(bl, 0, 255);
    }

    /**
     * A lens, the way Apple's glass bends what is behind it: a grid over the tile where each point
     * shows the wallpaper from a displaced spot. The middle magnifies a little; towards the rim the
     * picture is pulled in from beyond the edge and squeezed, so straight lines curve along the
     * border, and anything moving behind the icon (tilt, pages) visibly warps as it passes.
     */
    private void buildMesh(float k) {
        meshK = k;
        meshW = r.width();
        meshH = r.height();
        meshX = r.left;
        meshY = r.top;
        System.arraycopy(plateLens, 0, meshPlate, 0, 7);
        float[] u = plateLens;
        int n = MESH + 1;
        if (meshV == null) {
            meshV = new float[n * n * 2];
            meshT = new float[n * n * 2];
            meshI = new short[MESH * MESH * 6];
            int q = 0;
            for (int j = 0; j < MESH; j++) {
                for (int i = 0; i < MESH; i++) {
                    short a = (short) (j * n + i), b = (short) (a + 1), c = (short) (a + n), d = (short) (c + 1);
                    meshI[q++] = a; meshI[q++] = b; meshI[q++] = c;
                    meshI[q++] = b; meshI[q++] = d; meshI[q++] = c;
                }
            }
        }
        float cx = r.centerX(), cy = r.centerY(), hw = r.width() / 2f, hh = r.height() / 2f;
        // the bent band along the edge is as deep as half the short side (all of a square icon),
        // so a long dock or folder bends at its edges and stays flat in its middle
        float band = Math.min(hw, hh) * 0.95f;
        float ix = Math.max(0f, hw - band), iy = Math.max(0f, hh - band);   // the flat inner rectangle
        float mid = 1f + 0.22f * k * Math.min(1f, band / Math.max(1f, Math.min(hw, hh)));
        float pull = band * 0.62f * k;     // how far beyond the edge the rim reaches, in pixels
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int o = (j * n + i) * 2;
                float x = r.left + r.width() * i / MESH, y = r.top + r.height() * j / MESH;
                meshV[o] = x;
                meshV[o + 1] = y;
                float px = x - cx, py = y - cy;
                // nearest point of the inner rectangle, and the way out from it to the rim
                float qx = U.clamp(px, -ix, ix), qy = U.clamp(py, -iy, iy);
                float vx = px - qx, vy = py - qy;
                float len = (float) Math.hypot(vx, vy);
                float t = U.clamp(len / band, 0f, 1f);
                float bend = t * t * t;   // flat inside, steep at the rim
                float sx = px / mid, sy = py / mid;
                if (len > 1e-3f) {
                    sx += vx / len * pull * bend;
                    sy += vy / len * pull * bend;
                }
                sx += cx;
                sy += cy;
                if (u[4] > 0f) {   // and once more through the plate
                    float dx = sx - u[0], dy = sy - u[1];
                    float ex = dx - U.clamp(dx, -u[2], u[2]), ey = dy - U.clamp(dy, -u[3], u[3]);
                    float el = (float) Math.hypot(ex, ey), et = U.clamp(el / u[4], 0f, 1f);
                    float far = el > 1e-3f ? u[6] * et * et * et / el : 0f;
                    sx = u[0] + dx / u[5] + ex * far;
                    sy = u[1] + dy / u[5] + ey * far;
                }
                meshT[o] = sx;
                meshT[o + 1] = sy;
            }
        }
    }

    /** Folder colour (One UI lets folders have one): a tint over the glass. */
    protected void drawColor(Canvas c, int color) {
        if (color == 0) return;
        Paint p = darkP;
        int old = p.getColor();
        p.setColor(U.alpha(color, 0x8C));
        c.drawPath(tile, p);
        p.setColor(old);
    }

    /** Notification dot in the top-right corner of the tile. */
    protected void drawDot(Canvas c) {
        drawDot(c, 0);
    }

    private static final android.graphics.Typeface COUNT =
            android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL);
    private static final RectF PILL = new RectF();

    /** With a count and the "number" badge style: a pill with the number in it. */
    protected void drawDot(Canvas c, int count) {
        if (Look.badge == 1 && count > 0) {
            String s = count > 99 ? "99+" : String.valueOf(count);
            float h = r.width() * 0.30f;
            Paint p = darkP;
            int old = p.getColor();
            p.setTextSize(h * 0.68f);
            p.setTypeface(COUNT);
            p.setTextAlign(Paint.Align.CENTER);
            float w = Math.max(h, p.measureText(s) + h * 0.56f);
            float right = r.right + h * 0.12f, top = r.top - h * 0.12f;
            RectF pill = PILL;
            pill.set(right - w, top, right, top + h);
            p.setColor(0x40000000);
            c.drawRoundRect(pill.left - 1, pill.top, pill.right + 1, pill.bottom + 2, h / 2f, h / 2f, p);
            p.setColor(0xFFE5484D);
            c.drawRoundRect(pill, h / 2f, h / 2f, p);
            p.setColor(0xFFFFFFFF);
            c.drawText(s, pill.centerX(), pill.centerY() + h * 0.24f, p);
            p.setColor(old);
            return;
        }
        float rad = r.width() * 0.105f;
        float cx = r.right - rad * 1.15f;
        float cy = r.top + rad * 1.15f;
        Paint p = darkP;
        int old = p.getColor();
        p.setColor(0x66000000);
        c.drawCircle(cx, cy, rad * 1.18f, p);
        p.setColor(Look.dotColor);
        c.drawCircle(cx, cy, rad, p);
        p.setColor(old);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter cf) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
