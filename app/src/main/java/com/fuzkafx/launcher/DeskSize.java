package com.fuzkafx.launcher;

import android.content.Context;

/** The measures of the home screen on a screen of this size: shared by the home screen itself and its pictures (Mini). */
final class DeskSize {
    /** Room at the sides of a page, above and below its cells. */
    final int padH, padV;
    /** The pages, the air above them and what the dock and the page indicator take below. */
    final int pageW, pageH, top, below;
    final int dockW, dockH, dockGap;
    /** Height of the page indicator, and how far it is from the bottom. */
    final int dotsH, dotsGap;
    final int icon, dockIcon;

    /** w and h: the room between the system bars. */
    DeskSize(Context c, Store s, int cols, int rows, int dockCols, int w, int h) {
        padH = U.dp(c, 8);
        padV = U.dp(c, 4);
        dockH = s.dockStyle() == 2 ? 0 : U.dp(c, s.dockHeight());
        dockGap = U.dp(c, s.dockMargin());
        int full = w - 2 * U.dp(c, 12);
        // compact: as wide as its icons need, centred
        dockW = s.dockWidth() == 1
                ? Math.min(full, Math.round(dockCols * U.dp(c, s.dockHeight()) * 0.92f) + U.dp(c, 16)) : full;
        dotsH = U.dp(c, 16);
        dotsGap = dockGap + dockH + U.dp(c, 4);
        below = dotsGap + dotsH + U.dp(c, 4);
        // a little air under the status bar: the tilt also lifts the pages a few pixels
        top = U.dp(c, 14);
        pageW = w;
        pageH = h - below - top;

        float cw = (pageW - 2f * padH) / cols;
        float ch = (pageH - 2f * padV) / rows;
        float scale = s.iconPct() / 100f;
        boolean lab = s.labels();
        icon = Math.max(1, Math.round(Math.min(Math.min(cw * 0.70f, ch * (lab ? 0.56f : 0.72f)) * scale,
                Math.min(cw * 0.94f, ch * (lab ? 0.74f : 0.94f)))));
        float dcw = (dockW - 2f * U.dp(c, 8)) / dockCols;
        float dch = U.dp(c, s.dockHeight()) - 2f * U.dp(c, 8);
        if (s.dockLabels()) {
            dch -= U.dp(c, 4) + s.labelSp() * c.getResources().getDisplayMetrics().scaledDensity * 1.35f;
        }
        // the dock's icons are as big as the ones on the pages (times the dock's own size setting),
        // only limited by the room the dock has
        dockIcon = Math.max(1, Math.round(Math.min(icon * (s.dockIconPct() / 100f), Math.min(dcw * 0.94f, dch))));
    }
}
