package com.fuzkafx.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The launcher's own widgets, drawn on the same glass as the icons: clock, date, battery, search,
 * music and weather. They scale with the cells they are given.
 */
final class BuiltinView extends View {
    static final String CLOCK = "clock", DATE = "date", BATTERY = "battery", SEARCH = "search",
            MUSIC = "music", WEATHER = "weather", STACK = "stack";
    static final String[] KINDS = {STACK, CLOCK, DATE, BATTERY, SEARCH, MUSIC, WEATHER};
    /** What a stack can hold. */
    static final String[] STACKABLE = {WEATHER, MUSIC, CLOCK, DATE, BATTERY};

    static String title(String kind) {
        switch (kind) {
            case CLOCK: return "Часы";
            case DATE: return "Дата";
            case BATTERY: return "Батарея";
            case MUSIC: return "Сейчас играет";
            case WEATHER: return "Погода";
            case STACK: return "Стопка виджетов";
            default: return "Поиск";
        }
    }

    /** Default size in cells for a grid this wide. */
    static int[] span(String kind, int cols) {
        switch (kind) {
            case CLOCK: return new int[]{Math.min(4, cols), 2};
            case SEARCH: return new int[]{cols, 1};
            case MUSIC: return new int[]{Math.min(4, cols), 1};
            case STACK: return new int[]{Math.min(4, cols), 2};
            default: return new int[]{2, 2};
        }
    }

    final String kind;
    private final boolean panel, frost;
    /** Drawn on somebody else's glass plate (a page of a stack). */
    boolean onPlate;
    /** Called when music starts to play (a stack turns to it), not at every news from the player. */
    Runnable onPlaying;

    /** Takes this widget's own settings (text size, plate density). */
    void setOpts(org.json.JSONObject o) {
        opts = o == null ? new org.json.JSONObject() : o;
        minute = -1;
        applyPlate();
        invalidate();
    }

    private void applyPlate() {
        if (!panel) return;
        int pl = opts.optInt("plate", -1);
        float rad = U.dp(getContext(), SEARCH.equals(kind) ? 26 : 28);
        GlassBg bg = pl >= 0 ? GlassBg.plate(getContext(), rad, pl / 40f)   // same scale as the dock's glass
                : new GlassBg(getContext(), 0f, rad, 0f, false);
        bg.frost = frost;
        setBackground(bg);
    }

    private float textK() {
        return U.clamp(opts.optInt("textPct", 100), 50, 200) / 100f;
    }

    /** This widget's own settings (Item.opts); never null. */
    org.json.JSONObject opts = new org.json.JSONObject();

    /** A tapped music widget's player, to start playing as soon as it shows up (package, until). */
    static String pendingPlay;
    static long pendingUntil;
    private final Runnable weatherCb = () -> {
        readPlace();
        invalidate();
    };
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private final Path path = new Path();
    private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
    private final Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Drawable searchIcon;
    private int level = -1;
    private boolean charging;
    private boolean registered;
    private final BroadcastReceiver tick = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(i.getAction())) {
                if (!readBattery(i)) return;   // the temperature or the voltage: nothing new to show
            } else {
                minute = -1;
            }
            invalidate();
        }
    };

    /** panel: on a glass plate (true) or straight on the wallpaper (false). */
    BuiltinView(Context c, String kind, boolean panel, boolean frost) {
        super(c);
        this.kind = kind;
        this.panel = panel;
        this.frost = frost;
        applyPlate();
        searchIcon = SEARCH.equals(kind) ? c.getDrawable(R.drawable.ui_search).mutate() : null;
        setContentDescription(title(kind));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (MUSIC.equals(kind)) {
            attachMusic();
            return;
        }
        if (WEATHER.equals(kind)) {
            readPlace();
            Weather.listen(weatherCb);
            Weather.refresh(getContext());
            return;
        }
        IntentFilter f = new IntentFilter();
        if (BATTERY.equals(kind)) {
            f.addAction(Intent.ACTION_BATTERY_CHANGED);
        } else if (!SEARCH.equals(kind)) {
            f.addAction(Intent.ACTION_TIME_TICK);
            f.addAction(Intent.ACTION_TIME_CHANGED);
            f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            f.addAction(Intent.ACTION_DATE_CHANGED);
        } else {
            return;
        }
        Intent sticky = getContext().registerReceiver(tick, f);
        registered = true;
        if (sticky != null && Intent.ACTION_BATTERY_CHANGED.equals(sticky.getAction())) readBattery(sticky);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE || !isAttachedToWindow()) return;
        if (WEATHER.equals(kind)) readPlace();
        // back from the settings where notification access was just given: connect now
        if (MUSIC.equals(kind) && msm == null) {
            attachMusic();
            invalidate();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        detachMusic();
        if (WEATHER.equals(kind)) Weather.unlisten(weatherCb);
        if (registered) {
            getContext().unregisterReceiver(tick);
            registered = false;
        }
    }

    /** For a picture of the home screen: what it would show, without staying in touch with anything. */
    void still() {
        if (WEATHER.equals(kind)) readPlace();
        if (!BATTERY.equals(kind)) return;
        Intent i = getContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i != null) readBattery(i);
    }

    /** Whether what the widget shows has changed. */
    private boolean readBattery(Intent i) {
        int wasLevel = level;
        boolean wasCharging = charging;
        int l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        level = l < 0 || s <= 0 ? -1 : Math.round(l * 100f / s);
        int st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
        return level != wasLevel || charging != wasCharging;
    }

    // ------------------------------------------------- what is shown, kept between frames

    /** The words of the clock and the date: put together once a minute, not on every frame of a scroll. */
    private long minute = -1;
    private String time, date, weekday, month, day, hours, minutes, hour;
    private ClockFace face;

    private void readClock() {
        long m = System.currentTimeMillis() / 60_000;
        if (m == minute) return;
        minute = m;
        Locale loc = Locale.getDefault();
        Date now = new Date();
        Calendar cal = Calendar.getInstance();
        time = DateFormat.getTimeFormat(getContext()).format(now);
        date = new SimpleDateFormat("EEEE, d MMMM", loc).format(now);
        weekday = new SimpleDateFormat("EEEE", loc).format(now);
        month = new SimpleDateFormat("LLLL", loc).format(now);
        day = String.valueOf(cal.get(Calendar.DAY_OF_MONTH));
        int h = cal.get(DateFormat.is24HourFormat(getContext()) ? Calendar.HOUR_OF_DAY : Calendar.HOUR);
        if (h == 0 && !DateFormat.is24HourFormat(getContext())) h = 12;
        hours = String.format(loc, "%02d", h);
        // the clock of one's own: 9:41, or 09:41 where the phone's format has the zero; two lines always have it
        hour = opts.optInt("style", -1) == 1 || time.startsWith("0") ? hours : String.valueOf(h);
        minutes = String.format(loc, "%02d", cal.get(Calendar.MINUTE));
    }

    /** The weather has no place to be for: no city typed in, and the phone's place not allowed. */
    private boolean noPlace;
    private long loadedAt = -1;
    private String loadedText;

    private void readPlace() {
        noPlace = !Weather.allowed(getContext()) && new Store(getContext()).weatherCity().isEmpty();
    }

    /** When the weather shown was loaded, as a time of day. */
    private String loadedAt() {
        long at = Weather.fetchedAt();
        if (at != loadedAt) {
            loadedAt = at;
            loadedText = DateFormat.getTimeFormat(getContext()).format(new Date(at));
        }
        return loadedText;
    }

    private String degrees(Weather.Now w) {
        return Math.round(opts.optBoolean("fahrenheit", false) ? w.temp * 9f / 5f + 32f : w.temp) + "°";
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setContentDescription(spoken());
    }

    /** The widget in words for a screen reader: it said only "Часы" and never the time. */
    String spoken() {
        String t = title(kind);
        switch (kind) {
            case CLOCK:
                readClock();
                return t + ": " + time + ", " + date;
            case DATE:
                readClock();
                return t + ": " + date;
            case BATTERY:
                return level < 0 ? t : t + ": " + level + "%" + (charging ? ", заряжается" : "");
            case WEATHER: {
                Weather.Now w = Weather.now;
                if (w == null || noPlace) return t;
                return t + ": " + degrees(w) + ", " + w.what + (opts.optBoolean("place", true) ? ", " + w.place : "");
            }
            case MUSIC: {
                if (md == null) return t + ": ничего";
                CharSequence name = md.getText(MediaMetadata.METADATA_KEY_TITLE);
                CharSequence who = md.getText(MediaMetadata.METADATA_KEY_ARTIST);
                return t + ": " + (name == null ? "" : name) + (who == null ? "" : ", " + who)
                        + (isPlaying(pstate) ? "" : ", пауза");
            }
            default:
                return t;
        }
    }

    // ---------------------------------------------------------------- music

    /** Every music widget on the screen: a cover that has come is drawn by all of them. */
    private static final List<BuiltinView> PLAYERS = new ArrayList<>();
    /** Whether music plays, and how many times it has started: the same for all the widgets. */
    private static boolean musicOn;
    private static int musicStarts;
    /** The start this widget knows of: one built anew does not take music that plays on for new. */
    private int startSeen = musicStarts;

    private MediaSessionManager msm;
    private MediaController ctrl;
    private final MediaController.Callback ctrlCb = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState s) {
            pstate = s;
            invalidate();
            noteMusic();
        }
        @Override public void onMetadataChanged(MediaMetadata m) {
            md = m;
            noteKey = null;
            invalidate();
        }
    };
    private final MediaSessionManager.OnActiveSessionsChangedListener sessions = this::pickSession;
    private float touchX, touchY;

    private static boolean isPlaying(PlaybackState s) {
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    /** Players tell their state every few seconds while they play: only the start of music counts. */
    private void noteMusic() {
        boolean on = isPlaying(pstate);
        if (on && !musicOn) musicStarts++;
        musicOn = on;
        if (!on || startSeen == musicStarts) return;
        startSeen = musicStarts;
        if (onPlaying != null) onPlaying.run();
    }

    private void attachMusic() {
        try {
            msm = getContext().getSystemService(MediaSessionManager.class);
            android.content.ComponentName cn = new android.content.ComponentName(getContext(), NotifService.class);
            msm.addOnActiveSessionsChangedListener(sessions, cn);
            pickSession(msm.getActiveSessions(cn));
            if (!PLAYERS.contains(this)) PLAYERS.add(this);
        } catch (SecurityException e) {
            msm = null;   // needs notification access
        }
    }

    private void detachMusic() {
        PLAYERS.remove(this);
        if (msm != null) msm.removeOnActiveSessionsChangedListener(sessions);
        if (ctrl != null) ctrl.unregisterCallback(ctrlCb);
        msm = null;
        ctrl = null;
        md = null;
        pstate = null;
    }

    /** Opens a player; with autoplay its music starts as soon as its session shows up. */
    private void openPlayer(String pkg, boolean autoplay) {
        Intent in = getContext().getPackageManager().getLaunchIntentForPackage(pkg);
        if (in == null) return;
        if (autoplay) {
            pendingPlay = pkg;
            pendingUntil = System.currentTimeMillis() + 15000;
            // players that keep no session until asked: the play key goes to the newest one
            postDelayed(() -> {
                if (pendingPlay == null || System.currentTimeMillis() > pendingUntil) return;
                // the play key goes to whoever played last: only when no other player holds a session,
                // or a different app would start playing
                try {
                    if (msm == null) return;
                    for (MediaController m : msm.getActiveSessions(
                            new android.content.ComponentName(getContext(), NotifService.class))) {
                        if (!pkg.equals(m.getPackageName())) return;
                    }
                } catch (RuntimeException e) {
                    return;
                }
                android.media.AudioManager am = getContext().getSystemService(android.media.AudioManager.class);
                if (am == null) return;
                am.dispatchMediaKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,
                        android.view.KeyEvent.KEYCODE_MEDIA_PLAY));
                am.dispatchMediaKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,
                        android.view.KeyEvent.KEYCODE_MEDIA_PLAY));
                pendingPlay = null;
            }, 3500);
        }
        try {
            getContext().startActivity(in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) {
        }
    }

    private static void playNow(MediaController m) {
        if (!isPlaying(m.getPlaybackState())) m.getTransportControls().play();
    }

    private void pickSession(List<MediaController> list) {
        if (ctrl != null) ctrl.unregisterCallback(ctrlCb);
        ctrl = null;
        md = null;
        pstate = null;
        noteKey = null;
        if (list != null) {
            // the player a tap just opened: start it as soon as its session is there
            if (pendingPlay != null && System.currentTimeMillis() < pendingUntil) {
                for (MediaController m : list) {
                    if (pendingPlay.equals(m.getPackageName())) {
                        playNow(m);
                        pendingPlay = null;
                        break;
                    }
                }
            }
            // whoever is playing right now, else the chosen player, else the most recent session
            String mine = opts.optString("app", "");
            for (MediaController m : list) {
                if (isPlaying(m.getPlaybackState())) {
                    ctrl = m;
                    break;
                }
            }
            if (ctrl == null && !mine.isEmpty()) {
                for (MediaController m : list) {
                    if (mine.equals(m.getPackageName())) {
                        ctrl = m;
                        break;
                    }
                }
            }
            if (ctrl == null && !list.isEmpty()) ctrl = list.get(0);
        }
        if (ctrl != null) {
            ctrl.registerCallback(ctrlCb);
            // read once here and then kept up to date by the callback: asking the session on every
            // frame sent its whole metadata, cover included, across processes each time
            md = ctrl.getMetadata();
            pstate = ctrl.getPlaybackState();
        }
        post(() -> {
            invalidate();
            if (msm != null) noteMusic();
        });
    }

    /** The current session's metadata and state, cached (see pickSession). */
    private MediaMetadata md;
    private PlaybackState pstate;
    /** The cover taken from the player's notification, and what it was taken for. */
    private Drawable noteArt;
    private String noteKey;
    private long noteAt;

    /** The notification's cover for this track; looked up again only when notifications change. */
    private Drawable notificationArt(String pkg, String title) {
        String key = pkg + "|" + title + "|" + NotifService.version;
        long t = SystemClock.uptimeMillis();
        if (key.equals(noteKey)) return noteArt;
        if (t - noteAt < 1000) {
            postInvalidateDelayed(1000);   // players that touch their notification all the time: once a second
            return noteArt;
        }
        noteKey = key;
        noteAt = t;
        noteArt = NotifService.mediaArt(getContext(), pkg);
        return noteArt;
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) {
        touchX = e.getX();
        touchY = e.getY();
        return super.onTouchEvent(e);
    }

    /** A tap the widget handles itself (music buttons, weather permission); false: open intent(). */
    boolean tap() {
        if (WEATHER.equals(kind)) readPlace();
        if (WEATHER.equals(kind) && noPlace) {
            if (getContext() instanceof android.app.Activity) {
                ((android.app.Activity) getContext()).requestPermissions(
                        new String[]{android.Manifest.permission.ACCESS_COARSE_LOCATION}, Launcher.ASK_PLACE);
            }
            return true;
        }
        if (WEATHER.equals(kind)) {
            float d = getResources().getDisplayMetrics().density;
            float[] s = refreshSpot(getWidth(), getHeight(), d);
            if (Math.hypot(touchX - s[0], touchY - s[1]) < Math.max(s[2] * 2.2f, 26 * d)) {
                // refresh: with location on, a fresh fix (turn it on, tap, turn it off again)
                Weather.refresh(getContext(), true);
                performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
                invalidate();
                return true;
            }
        }
        if (WEATHER.equals(kind) && Weather.now == null) {
            Weather.refresh(getContext(), true);   // not loaded yet: a tap tries again
            invalidate();
            return true;
        }
        if (!MUSIC.equals(kind)) return false;
        if (msm == null) {
            try {
                getContext().startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) {
            }
            return true;
        }
        String app = opts.optString("app", "");
        boolean auto = opts.optBoolean("autoplay", true);
        float W = getWidth(), d = getResources().getDisplayMetrics().density, H = getHeight();
        float pad = Math.min(16 * d, H * 0.2f);
        float art = H >= 96 * d ? Math.min(H - 2 * pad, 132 * d) : Math.min(H - 2 * pad, 64 * d);
        float[] g = musicButtons(W, H, art, pad, d);
        float btn = g[1];
        float bx = ctrl != null ? g[0] : W;
        boolean onButtons = ctrl != null && touchX >= bx && touchX < bx + btn * 3f
                && Math.abs(touchY - g[2]) < Math.max(btn * 0.75f, 24 * d);
        if (!onButtons) {
            // the widget itself: the chosen player (or the one playing), playing at once if wanted
            if (!app.isEmpty() && (ctrl == null || !app.equals(ctrl.getPackageName()))) {
                openPlayer(app, auto);
                return true;
            }
            if (ctrl == null) return true;
            android.app.PendingIntent pi = ctrl.getSessionActivity();
            try {
                if (pi != null) pi.send();
                else openPlayer(ctrl.getPackageName(), false);
            } catch (android.app.PendingIntent.CanceledException ignored) {
            }
            if (auto) playNow(ctrl);
            return true;
        }
        float third = btn;
        int b = (int) ((touchX - bx) / third);
        MediaController.TransportControls tc = ctrl.getTransportControls();
        if (b <= 0) tc.skipToPrevious();
        else if (b == 1) {
            if (isPlaying(ctrl.getPlaybackState())) tc.pause();
            else tc.play();
        } else tc.skipToNext();
        performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
        return true;
    }

    /** The weather's refresh button: a round arrow in the top right corner (spins while loading). */
    private float[] refreshSpot(float W, float H, float d) {
        float r = Math.min(11 * d, Math.min(W, H) * 0.1f);
        return new float[]{W - 12 * d - r, 12 * d + r, r};
    }

    private void drawRefresh(Canvas c, float W, float H, int ink, float d) {
        float[] s = refreshSpot(W, H, d);
        float cx = s[0], cy = s[1], r = s[2];
        p.clearShadowLayer();
        // no plate under it: a thin arrow in the same soft ink as the place name
        int quiet = U.alpha(ink, 0x80);
        float rr = r * 0.62f;
        float spin = Weather.busy() ? (System.currentTimeMillis() % 900) / 900f * 360f : 0f;
        c.save();
        c.rotate(spin, cx, cy);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.2f * d, r * 0.11f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(quiet);
        arc.set(cx - rr, cy - rr, cx + rr, cy + rr);
        c.drawArc(arc, -50, 280, false, p);
        // an open arrow head (two short strokes) where the arc ends, like the launcher's line icons
        double a = Math.toRadians(-50);
        float ax = cx + (float) Math.cos(a) * rr, ay = cy + (float) Math.sin(a) * rr;
        float h = rr * 0.62f;
        c.drawLine(ax, ay, ax - h, ay - h * 0.12f, p);
        c.drawLine(ax, ay, ax + h * 0.12f, ay - h, p);
        c.restore();
        if (Weather.fetchedAt() > 0 && !Weather.busy()) {
            float tsz = Math.min(10.5f * d, H * 0.09f);
            text(c, loadedAt(), cx - rr - 6 * d, cy + tsz * 0.36f, tsz, regular, U.alpha(ink, 0x73), Paint.Align.RIGHT);
        }
        if (Weather.busy()) postInvalidateDelayed(32);
    }

    /** Where the three music buttons are: x of the first, the width of each, their centre y. */
    private float[] musicButtons(float W, float H, float art, float pad, float d) {
        boolean tall = H >= 96 * d;
        if (tall) {
            float tx = pad + art + 8 * d;
            float bw = Math.min(56 * d, (W - pad - tx) / 3f);
            float top = (H - art) / 2f;
            return new float[]{tx, bw, top + art - bw / 2f};
        }
        float btn = Math.min(40 * d, H * 0.6f);
        return new float[]{W - pad * 0.5f - btn * 3f, btn, H / 2f};
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Covers given by address only, the last few of them. */
    private static final Map<String, Bitmap> COVERS = new LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) {
            return size() > 4;
        }
    };
    /** Addresses not to be asked again before this time (uptime, ms): they are being read, or gave nothing. */
    private static final Map<String, Long> COVER_WAIT = new HashMap<>();

    /** The cover at an address: read in the background once, null until it is there. */
    private Bitmap cover(final String uri) {
        Bitmap have = COVERS.get(uri);
        if (have != null) return have;
        long now = SystemClock.uptimeMillis();
        Long wait = COVER_WAIT.get(uri);
        if (wait != null && now < wait) return null;
        // at most once a minute: without the pause a cover that would not load was asked for again
        // on every frame, one thread after another for as long as the widget was in sight
        if (COVER_WAIT.size() > 40) COVER_WAIT.clear();
        COVER_WAIT.put(uri, now + 60_000);
        final Context app = getContext().getApplicationContext();
        final int px = U.dp(app, 132);   // the largest it is drawn
        new Thread(() -> {
            final Bitmap b = readCover(app, uri, px);
            if (b == null) return;
            MAIN.post(() -> {
                COVERS.put(uri, b);
                COVER_WAIT.remove(uri);
                for (BuiltinView v : PLAYERS) v.invalidate();
            });
        }, "music-art").start();
        return null;
    }

    /** The picture at an address, about px large: whole covers are up to 3000 x 3000, 36 MB each. */
    private static Bitmap readCover(Context app, String uri, int px) {
        HttpURLConnection con = null;
        try {
            Uri u = Uri.parse(uri);
            if ("http".equals(u.getScheme()) || "https".equals(u.getScheme())) {
                con = (HttpURLConnection) new URL(uri).openConnection();
                con.setConnectTimeout(8000);
                con.setReadTimeout(8000);
            }
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            try (InputStream in = con != null ? con.getInputStream() : app.getContentResolver().openInputStream(u)) {
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) {
                    all.write(buf, 0, n);
                    if (all.size() > 16 << 20) return null;   // no cover is that big
                }
            }
            byte[] data = all.toByteArray();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            o.inJustDecodeBounds = false;
            o.inSampleSize = 1;
            while (Math.max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= px) o.inSampleSize *= 2;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Exception | OutOfMemoryError e) {
            return null;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    private static final Map<String, String> APP_NAMES = new HashMap<>();

    private String appLabel(String pkg) {
        String name = APP_NAMES.get(pkg);
        if (name != null) return name;
        try {
            android.content.pm.PackageManager pm = getContext().getPackageManager();
            name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            name = pkg;
        }
        APP_NAMES.put(pkg, name);
        return name;
    }

    private void drawMusic(Canvas c, float W, float H, int ink, int soft, float d) {
        float pad = Math.min(16 * d, H * 0.2f);
        float art = Math.min(H - 2 * pad, 64 * d);
        MediaMetadata md = ctrl == null ? null : this.md;
        Bitmap bmp = null;
        String title = msm == null ? "Нужен доступ к уведомлениям" : "Ничего не играет";
        String sub = msm == null ? "Нажмите, чтобы разрешить" : "Включите музыку в любом плеере";
        String chosen = opts.optString("app", "");
        if (msm != null && ctrl == null && !chosen.isEmpty()) {
            title = appLabel(chosen);
            sub = opts.optBoolean("autoplay", true) ? "Нажмите — включится музыка" : "Нажмите, чтобы открыть";
        }
        Drawable artD = null;
        if (md != null) {
            bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (bmp == null) bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (bmp == null) bmp = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            if (bmp == null) {
                // a cover given by address only: loaded once in the background
                String uri = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
                if (uri == null) uri = md.getString(MediaMetadata.METADATA_KEY_ART_URI);
                if (uri == null) uri = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
                if (uri != null) bmp = cover(uri);
            }
            CharSequence t = md.getText(MediaMetadata.METADATA_KEY_TITLE);
            if (bmp == null && ctrl != null) artD = notificationArt(ctrl.getPackageName(), String.valueOf(t));
            CharSequence a = md.getText(MediaMetadata.METADATA_KEY_ARTIST);
            if (t != null) title = t.toString();
            sub = a != null ? a.toString() : "";
        }
        boolean tall = H >= 96 * d;
        if (tall) art = Math.min(H - 2 * pad, 132 * d);
        float top = (H - art) / 2f;
        arc.set(pad, top, pad + art, top + art);
        p.clearShadowLayer();
        if (bmp != null || artD != null) {
            path.rewind();
            path.addRoundRect(arc, art * 0.2f, art * 0.2f, Path.Direction.CW);
            c.save();
            c.clipPath(path);
            if (bmp != null) {
                c.drawBitmap(bmp, null, arc, p);
            } else {
                artD.setBounds(Math.round(arc.left), Math.round(arc.top), Math.round(arc.right), Math.round(arc.bottom));
                artD.draw(c);
            }
            c.restore();
        } else {
            p.setStyle(Paint.Style.FILL);
            p.setColor(U.alpha(ink, 0x1F));
            c.drawRoundRect(arc, art * 0.24f, art * 0.24f, p);
            text(c, "♪", arc.centerX(), arc.centerY() + art * 0.15f, art * 0.42f, regular, soft, Paint.Align.CENTER);
        }
        boolean hasCtrl = ctrl != null;
        if (hasCtrl && title.trim().isEmpty()) title = appLabel(ctrl.getPackageName());
        float[] g = musicButtons(W, H, art, pad, d);   // x of the first button, its width, centre y
        float tx = pad + art + 14 * d;
        float tw = (tall || !hasCtrl ? W - pad : g[0]) - tx - 6 * d;
        float ts = Math.min(17 * d, tall ? H * 0.16f : H * 0.22f);
        float ss = Math.min(13 * d, tall ? H * 0.12f : H * 0.18f);
        float gap = 4 * d;
        float block = ts + gap + ss;
        // a tall widget: title and artist on top, the buttons under them; a low one: all in a row
        float y0 = tall && hasCtrl ? top + 2 * d : H / 2f - block / 2f;
        text(c, ellipsize(title, medium, ts, tw), tx, y0 + ts * 0.82f, ts, medium, ink, Paint.Align.LEFT);
        text(c, ellipsize(sub, regular, ss, tw), tx, y0 + ts + gap + ss * 0.82f, ss, regular, soft, Paint.Align.LEFT);
        if (!hasCtrl) return;
        boolean playing = isPlaying(pstate);
        float third = g[1], bx = g[0], cy = g[2], s = Math.min(third, 34 * d) * 0.3f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(ink);
        for (int i = 0; i < 3; i++) {
            float cx = bx + third * (i + 0.5f);
            if (i == 1 && playing) {
                c.drawRoundRect(cx - s * 0.8f, cy - s, cx - s * 0.25f, cy + s, s * 0.2f, s * 0.2f, p);
                c.drawRoundRect(cx + s * 0.25f, cy - s, cx + s * 0.8f, cy + s, s * 0.2f, s * 0.2f, p);
                continue;
            }
            float dir = i == 0 ? -1f : 1f;
            float k = i == 1 ? 1.15f : 0.85f;
            path.rewind();
            path.moveTo(cx - dir * s * 0.7f * k, cy - s * k);
            path.lineTo(cx + dir * s * 0.9f * k, cy);
            path.lineTo(cx - dir * s * 0.7f * k, cy + s * k);
            path.close();
            c.drawPath(path, p);
            if (i != 1) c.drawRect(cx + dir * s * 0.9f * k, cy - s * k, cx + dir * s * 1.15f * k, cy + s * k, p);
        }
    }

    private String ellipsize(String s, Typeface tf, float size, float w) {
        p.setTypeface(tf);
        p.setTextSize(size * textK());
        if (p.measureText(s) <= w) return s;
        int n = p.breakText(s, true, w - p.measureText("…"), null);
        return s.substring(0, Math.max(0, n)) + "…";
    }

    private void drawAnalog(Canvas c, float W, float H, int ink, int soft, float d) {
        float R = Math.min(W, H) * 0.4f, cx = W / 2f, cy = H / 2f;
        Calendar cal = Calendar.getInstance();
        float m = cal.get(Calendar.MINUTE), h = cal.get(Calendar.HOUR) + m / 60f;
        p.clearShadowLayer();
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 12; i++) {
            double a = Math.toRadians(i * 30);
            float r1 = R * (i % 3 == 0 ? 0.8f : 0.86f);
            p.setColor(i % 3 == 0 ? ink : soft);
            c.drawCircle(cx + (float) Math.sin(a) * r1, cy - (float) Math.cos(a) * r1, i % 3 == 0 ? 2.6f * d : 1.6f * d, p);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(ink);
        p.setStrokeWidth(4 * d);
        double ha = Math.toRadians(h * 30);
        c.drawLine(cx, cy, cx + (float) Math.sin(ha) * R * 0.48f, cy - (float) Math.cos(ha) * R * 0.48f, p);
        p.setStrokeWidth(2.6f * d);
        double ma = Math.toRadians(m * 6);
        c.drawLine(cx, cy, cx + (float) Math.sin(ma) * R * 0.7f, cy - (float) Math.cos(ma) * R * 0.7f, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Look.dotColor);
        c.drawCircle(cx, cy, 3.5f * d, p);
    }

    /** What a tap opens. */
    Intent intent() {
        switch (kind) {
            case CLOCK: return new Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS);
            case DATE: return new Intent(Intent.ACTION_VIEW,
                    Uri.parse("content://com.android.calendar/time/" + System.currentTimeMillis()));
            case BATTERY: return new Intent(Intent.ACTION_POWER_USAGE_SUMMARY);
            case WEATHER: return Weather.forecast(getContext());
            default: return null;
        }
    }

    private int ink() {
        int o = opts.optInt("ink", 0);
        if (o == 1) return 0xFFFFFFFF;
        if (o == 2) return 0xFF1B1B1F;
        return panel || onPlate ? Look.onGlass : Look.labelColor;
    }

    private int clockStyle() {
        int s = opts.optInt("style", -1);
        return s >= 0 ? s : Look.clockStyle;
    }

    private void text(Canvas c, String s, float x, float y, float size, Typeface tf, int color, Paint.Align align) {
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(tf);
        p.setTextSize(size * textK());
        p.setColor(color);
        p.setTextAlign(align);
        if (!panel && !onPlate && Look.labelLight) p.setShadowLayer(U.dp(getContext(), 3), 0, U.dp(getContext(), 1), 0x66000000);
        else p.clearShadowLayer();
        c.drawText(s, x, y, p);
    }

    /** Largest text size at which s fits into maxW, capped at maxSize. */
    private float fit(String s, Typeface tf, float maxW, float maxSize) {
        p.setTypeface(tf);
        // measured at the size it will be drawn (the widget's text size option scales it): at
        // 150-200% the time ran off both edges
        p.setTextSize(maxSize * textK());
        float w = p.measureText(s);
        return w <= maxW ? maxSize : maxSize * maxW / w;
    }

    @Override
    protected void onDraw(Canvas c) {
        float W = getWidth(), H = getHeight();
        if (W <= 0 || H <= 0) return;
        int ink = ink();
        int soft = U.alpha(ink, 0xB3);
        float d = getResources().getDisplayMetrics().density;
        if (CLOCK.equals(kind) || DATE.equals(kind)) readClock();
        switch (kind) {
            case CLOCK: {
                if (clockStyle() == 2) {
                    int hand = ClockFace.own(opts) ? ClockFace.color(opts, ink) : ink;
                    drawAnalog(c, W, H, hand, U.alpha(hand, 0xB3), d);
                    break;
                }
                if (ClockFace.own(opts)) {
                    if (face == null) face = new ClockFace(this);
                    face.draw(c, opts, ink, panel || onPlate, hour, minutes, date);
                    break;
                }
                if (clockStyle() == 1) {   // two lines: hours over minutes
                    float ts2 = Math.min(H * 0.36f, fit("00", light, W * 0.8f, H * 0.36f));
                    float gap2 = ts2 * 0.06f;
                    float top2 = (H - ts2 * 0.74f * 2 - gap2) / 2f;
                    text(c, hours, W / 2f, top2 + ts2 * 0.74f, ts2, medium, ink, Paint.Align.CENTER);
                    text(c, minutes, W / 2f, top2 + ts2 * 0.74f * 2 + gap2, ts2, light, Look.dotColor, Paint.Align.CENTER);
                    break;
                }
                float pad = 24 * d;
                float ts = fit(time, light, W - 2 * pad, H * 0.38f);
                float ds = Math.min(fit(date, regular, W - 2 * pad, 17 * d), ts * 0.3f + 6 * d);
                float gap = ts * 0.12f;
                float block = ts * 0.74f + gap + ds;   // digits have no descenders: cap height only
                float top = (H - block) / 2f;
                text(c, time, W / 2f, top + ts * 0.74f, ts, light, ink, Paint.Align.CENTER);
                text(c, date, W / 2f, top + ts * 0.74f + gap + ds * 0.9f, ds, regular, soft, Paint.Align.CENTER);
                break;
            }
            case DATE: {
                float pad = 16 * d;
                float ws = fit(weekday, medium, W - 2 * pad, Math.min(15 * d, H * 0.13f));
                float ns = fit(day, light, W - 2 * pad, H * 0.46f);
                float ms = fit(month, regular, W - 2 * pad, Math.min(15 * d, H * 0.13f));
                float gap = H * 0.05f;
                float block = ws + gap + ns * 0.74f + gap + ms;
                float y = (H - block) / 2f + ws * 0.85f;
                text(c, weekday, W / 2f, y, ws, medium, Look.dotColor, Paint.Align.CENTER);
                y += gap + ns * 0.74f;
                text(c, day, W / 2f, y, ns, light, ink, Paint.Align.CENTER);
                y += gap + ms * 0.85f;
                text(c, month, W / 2f, y, ms, regular, soft, Paint.Align.CENTER);
                break;
            }
            case BATTERY: {
                float size = Math.min(W, H) * 0.62f;
                float stroke = Math.max(3 * d, size * 0.085f);
                float cx = W / 2f, cy = H / 2f;
                arc.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f);
                p.clearShadowLayer();
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(stroke);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setColor(U.alpha(ink, 0x33));
                c.drawOval(arc, p);
                int lv = Math.max(0, level);
                p.setColor(lv <= 15 && !charging ? 0xFFE5484D : charging ? Look.dotColor : ink);
                c.drawArc(arc, -90, 360f * lv / 100f, false, p);
                String s = level < 0 ? "–" : String.valueOf(level);
                float ts = size * 0.36f;
                text(c, s, cx, cy + ts * 0.36f - (charging ? ts * 0.12f : 0), ts, regular, ink, Paint.Align.CENTER);
                if (charging) {
                    float cs = Math.max(9 * d, size * 0.11f);
                    text(c, "заряд", cx, cy + ts * 0.36f + cs * 0.9f, cs, regular, soft, Paint.Align.CENTER);
                }
                break;
            }
            case MUSIC:
                drawMusic(c, W, H, ink, soft, d);
                break;
            case STACK: {   // only its picture in the widget list; on the home screen it is a StackView
                float ts = Math.min(15 * d, H * 0.2f);
                text(c, "Погода · Музыка · Часы", W / 2f, H / 2f, ts, medium, ink, Paint.Align.CENTER);
                p.setStyle(Paint.Style.FILL);
                for (int i = 0; i < 3; i++) {
                    p.setColor(i == 0 ? ink : soft);
                    c.drawCircle(W / 2f + (i - 1) * 9 * d, H / 2f + ts * 1.1f, 2.5f * d, p);
                }
                break;
            }
            case WEATHER: {
                Weather.Now w = Weather.now;
                float in = W - 20 * d;   // long words get smaller instead of running over the edges
                if (noPlace) {
                    String ask = "Нажмите, чтобы разрешить";
                    text(c, "Погода", W / 2f, H / 2f - 2 * d, Math.min(16 * d, H * 0.16f), medium, ink, Paint.Align.CENTER);
                    text(c, ask, W / 2f, H / 2f + 16 * d, fit(ask, regular, in, Math.min(12 * d, H * 0.12f)), regular, soft,
                            Paint.Align.CENTER);
                } else if (w == null) {
                    String st = Weather.status != null ? Weather.status : "Погода…";
                    text(c, st, W / 2f, H / 2f + 5 * d, fit(st, regular, in, Math.min(15 * d, H * 0.15f)), regular, soft,
                            Paint.Align.CENTER);
                    if (Weather.status != null) {
                        String again = "Нажмите, чтобы обновить";
                        text(c, again, W / 2f, H / 2f + 24 * d, fit(again, regular, in, Math.min(12 * d, H * 0.12f)), regular,
                                soft, Paint.Align.CENTER);
                    }
                } else {
                    String temp = degrees(w);
                    float ts = fit(temp, light, W * 0.7f, H * 0.42f);
                    float cs = Math.min(13 * d, H * 0.13f);
                    float block = ts * 0.74f + cs * 2.6f;
                    float y = (H - block) / 2f + ts * 0.74f;
                    text(c, temp, W / 2f, y, ts, light, ink, Paint.Align.CENTER);
                    text(c, w.what, W / 2f, y + cs * 1.5f, fit(w.what, medium, in, cs), medium, ink, Paint.Align.CENTER);
                    if (opts.optBoolean("place", true)) {
                        text(c, w.place, W / 2f, y + cs * 2.8f, fit(w.place, regular, in, cs * 0.92f), regular, soft, Paint.Align.CENTER);
                    }
                }
                if (!noPlace) drawRefresh(c, W, H, ink, d);
                break;
            }
            default: {
                // a kind this version does not know (a copy from a newer one): an empty plate, no crash
                if (searchIcon == null) break;
                float ic = Math.min(22 * d, H * 0.4f);
                float pad = Math.min(20 * d, H * 0.35f);
                searchIcon.setTint(soft);
                searchIcon.setBounds(Math.round(pad), Math.round((H - ic) / 2f), Math.round(pad + ic), Math.round((H + ic) / 2f));
                searchIcon.draw(c);
                float ts = Math.min(16 * d, H * 0.3f);
                text(c, "Поиск приложений", pad + ic + 12 * d, H / 2f + ts * 0.36f, ts, regular, soft, Paint.Align.LEFT);
            }
        }
    }
}
