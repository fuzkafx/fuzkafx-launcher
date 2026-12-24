package com.fuzkafx.launcher;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Tracks which apps have notifications, for the dots on their icons. */
public final class NotifService extends NotificationListenerService {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Reading every notification of the phone takes a while: never on the thread that draws. */
    private static final ExecutorService READER = Executors.newSingleThreadExecutor(r -> new Thread(r, "notifications"));
    /** Called on the main thread when a dot appears, goes or changes its number. */
    static volatile Runnable onChange;

    /** App (package, with the profile's number for second copies: Apps.Entry.pkgKey) -> how many are waiting. */
    private static final Map<String, Integer> COUNTS = new ConcurrentHashMap<>();
    /** The large icon (the cover) of each app's media notification. */
    private static final Map<String, Icon> MEDIA = new ConcurrentHashMap<>();
    private static Icon artIcon;
    private static Drawable artDrawable;
    /** Goes up with every look through the notifications: who caches something from them looks again. */
    static volatile int version;

    static boolean has(String app) {
        return COUNTS.containsKey(app);
    }

    /** How many notifications the app has waiting. */
    static int count(String app) {
        Integer n = COUNTS.get(app);
        return n == null ? 0 : n;
    }

    /**
     * The picture of an app's media notification (its large icon is the cover): players that put no
     * cover into their media session (SoundCloud) still show it there.
     */
    static Drawable mediaArt(Context c, String pkg) {
        // from the last look at the notifications: no system call from the music widget's drawing
        Icon ic = MEDIA.get(pkg);
        if (ic == null) return null;
        if (ic == artIcon && artDrawable != null) return artDrawable;
        try {
            artDrawable = ic.loadDrawable(c);
            artIcon = ic;
            return artDrawable;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private volatile boolean connected;
    private boolean waiting;

    @Override
    public void onListenerConnected() {
        connected = true;
        look();
    }

    @Override
    public void onListenerDisconnected() {
        connected = false;
        COUNTS.clear();
        MEDIA.clear();
        notifyChange();
        try {
            // some phones drop the listener to save memory and never bring it back by themselves
            requestRebind(new ComponentName(this, NotifService.class));
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        look();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        look();
    }

    /**
     * Players and downloads post their notification again and again: one look per 150 ms at most.
     * (It used to be put off with each new one, so a busy download kept the dots from changing.)
     */
    private void look() {
        if (waiting) return;
        waiting = true;
        MAIN.postDelayed(() -> {
            waiting = false;
            READER.execute(this::read);
        }, 150);
    }

    private void read() {
        final Map<String, Integer> counts = new HashMap<>();
        final Map<String, Icon> media = new HashMap<>();
        try {
            StatusBarNotification[] all = getActiveNotifications();
            if (all == null) return;
            for (StatusBarNotification s : all) {
                Notification no = s.getNotification();
                if (no == null) continue;
                if (no.extras != null && no.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
                        && no.getLargeIcon() != null) {
                    media.put(s.getPackageName(), no.getLargeIcon());
                }
                if (!s.isClearable() || (no.flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
                String app = s.getPackageName() + Apps.suffix(this, s.getUser());
                Integer was = counts.get(app);
                counts.put(app, (was == null ? 0 : was) + Math.max(1, no.number));
            }
        } catch (RuntimeException e) {
            return;   // disconnected meanwhile
        }
        MAIN.post(() -> {
            if (connected) take(counts, media);
        });
    }

    private void take(Map<String, Integer> counts, Map<String, Icon> media) {
        version++;
        MEDIA.keySet().retainAll(media.keySet());
        for (Map.Entry<String, Icon> m : media.entrySet()) {
            // the same picture stays the same object, so the widget keeps its loaded copy
            Icon old = MEDIA.get(m.getKey());
            if (old == null || !sameIcon(old, m.getValue())) MEDIA.put(m.getKey(), m.getValue());
        }
        if (counts.equals(COUNTS)) return;
        COUNTS.keySet().retainAll(counts.keySet());
        COUNTS.putAll(counts);
        Runnable r = onChange;
        if (r != null) r.run();
    }

    private static boolean sameIcon(Icon a, Icon b) {
        if (a.getType() != b.getType()) return false;
        try {
            switch (a.getType()) {
                case Icon.TYPE_URI:
                case Icon.TYPE_URI_ADAPTIVE_BITMAP:
                    return a.getUri().equals(b.getUri());
                case Icon.TYPE_RESOURCE:
                    return a.getResPackage().equals(b.getResPackage()) && a.getResId() == b.getResId();
                default:
                    return false;   // pixels cannot be compared cheaply: a new picture each time
            }
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static void notifyChange() {
        MAIN.post(() -> {
            Runnable r = onChange;
            if (r != null) r.run();
        });
    }
}
