package com.fuzkafx.launcher;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * Current weather for the weather widget: approximate location from the phone, the
 * forecast from Open-Meteo (free, no key, no account). Refreshed by itself every few hours.
 */
final class Weather {
    private Weather() {}

    static final class Now {
        final float temp;
        final String what, place;

        Now(float temp, String what, String place) {
            this.temp = temp;
            this.what = what;
            this.place = place;
        }
    }

    static volatile Now now;
    /** Why there is no weather yet, shown in the widget (null while loading or when shown). */
    static volatile String status;
    private static long fetchedAt;
    private static boolean busy;
    private static final java.util.List<Runnable> listeners = new java.util.ArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** Every weather widget (a stack can hold one too) is told when the weather changes. */
    static void listen(Runnable r) {
        if (!listeners.contains(r)) listeners.add(r);
    }

    static void unlisten(Runnable r) {
        listeners.remove(r);
    }

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    static void refresh(final Context c) {
        refresh(c, false);
    }

    static boolean busy() {
        return busy;
    }

    /** When the weather shown was loaded, 0: never. */
    static long fetchedAt() {
        return fetchedAt;
    }

    private static Context appCtx;
    /** A real fix that came after the rough guess was already being fetched: it replaces the guess. */
    private static Location pending;
    private static long retryDelay = 5 * 60_000L;
    /** When the last load failed (time since the phone started), 0: it did not. */
    private static long failedAt;
    private static boolean autoFixTried;
    /** After a failure: one retry at a time, and only while some widget shows the weather. */
    private static final Runnable RETRY = () -> {
        if (appCtx != null && !listeners.isEmpty()) refresh(appCtx, false);
    };

    /** The home screen came to the front: load again when the weather shown is old enough. */
    static void tick(Context c) {
        if (!listeners.isEmpty()) refresh(c, false);
    }

    /** The place the weather was last loaded for: used while location is off, so the city never jumps. */
    private static boolean loaded;
    private static boolean hasPlace;
    private static double lastLat, lastLon;
    /** Each load request has a number; answers to an older one are dropped. */
    private static int gen;
    private static boolean wantForce;
    /** Where the weather on the widget is for (any source: city, location, remembered place). */
    private static double shownLat = Double.NaN, shownLon = Double.NaN;

    /** The sites the widget can open, in the order of the setting. */
    static final String[] SITES = {"Яндекс Погода", "Gismeteo", "Google", "Weather.com", "AccuWeather",
            "meteoblue", "Windy", "Ventusky"};

    /** The forecast for the place on the widget, in the browser: hours, tomorrow, 10 days, a month. */
    static android.content.Intent forecast(Context c) {
        load(c.getApplicationContext());
        if (Double.isNaN(shownLat)) {
            android.content.SharedPreferences sp = c.getSharedPreferences("weather", Context.MODE_PRIVATE);
            if (sp.contains("slat")) {
                shownLat = Double.longBitsToDouble(sp.getLong("slat", 0));
                shownLon = Double.longBitsToDouble(sp.getLong("slon", 0));
            } else if (hasPlace) {
                shownLat = lastLat;
                shownLon = lastLon;
            }
        }
        Now n = now;
        String place = n != null && n.place != null && !n.place.isEmpty() ? n.place : new Store(c).weatherCity().trim();
        boolean at = !Double.isNaN(shownLat);
        String q;
        try {
            q = java.net.URLEncoder.encode(place.isEmpty() ? "" : place, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            q = "";
        }
        java.util.Locale L = java.util.Locale.US;
        double la = shownLat, lo = shownLon;
        String u;
        switch (new Store(c).weatherSite()) {
            case 1:   // Gismeteo opens its search for the town: the town is the first line there
                u = place.isEmpty() ? "https://www.gismeteo.kz/" : "https://www.gismeteo.kz/search/" + q + "/";
                break;
            case 2:
                u = "https://www.google.com/search?q=" + (place.isEmpty() ? "%D0%BF%D0%BE%D0%B3%D0%BE%D0%B4%D0%B0"
                        : "%D0%BF%D0%BE%D0%B3%D0%BE%D0%B4%D0%B0+" + q);
                break;
            case 3:
                u = at ? String.format(L, "https://weather.com/ru-RU/weather/tenday/l/%.4f,%.4f", la, lo)
                        : "https://weather.com/ru-RU/";
                break;
            case 4:
                u = place.isEmpty() ? "https://www.accuweather.com/ru/" : "https://www.accuweather.com/ru/search-locations?query=" + q;
                break;
            case 5:
                u = at ? String.format(L, "https://www.meteoblue.com/ru/weather/week/%.3f%s%.3f%s",
                        Math.abs(la), la >= 0 ? "N" : "S", Math.abs(lo), lo >= 0 ? "E" : "W")
                        : "https://www.meteoblue.com/ru/";
                break;
            case 6:
                u = at ? String.format(L, "https://www.windy.com/?%.3f,%.3f,9", la, lo) : "https://www.windy.com/";
                break;
            case 7:
                u = at ? String.format(L, "https://www.ventusky.com/?p=%.3f;%.3f;8", la, lo) : "https://www.ventusky.com/";
                break;
            default:
                u = at ? String.format(L, "https://yandex.kz/pogoda/?lat=%.4f&lon=%.4f", la, lo) : "https://yandex.kz/pogoda/";
        }
        return new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u));
    }
    private static String lastPlace = "";

    /** What was loaded before the phone put the launcher away. */
    static void recall(Context app) { load(app); }

    private static void load(Context app) {
        if (loaded) return;
        loaded = true;
        android.content.SharedPreferences sp = app.getSharedPreferences("weather", Context.MODE_PRIVATE);
        hasPlace = sp.contains("lat");
        lastLat = Double.longBitsToDouble(sp.getLong("lat", 0));
        lastLon = Double.longBitsToDouble(sp.getLong("lon", 0));
        lastPlace = sp.getString("place", "");
        if (now == null && sp.contains("temp")) {
            now = new Now(sp.getFloat("temp", 0), sp.getString("what", ""), sp.getString("shown", ""));
            fetchedAt = sp.getLong("at", 0);
        }
    }

    static int battery(Context app) {
        try {
            int v = app.getSystemService(android.os.BatteryManager.class)
                    .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
            return v <= 0 || v > 100 ? 100 : v;
        } catch (RuntimeException e) {
            return 100;
        }
    }

    private static void say(String s) {
        status = s;
        tell();
    }

    /**
     * force: the refresh button, always loads. Otherwise by itself: not more often than the interval
     * from the widget's settings and not when the battery is below the set level.
     */
    static void refresh(final Context c, boolean force) {
        final Context app = c.getApplicationContext();
        appCtx = app;
        load(app);
        if (busy) {
            // a forced load (new city, the button) while another is running: it runs right after,
            // instead of being dropped (the old place stayed on the widget for hours)
            if (force) wantForce = true;
            return;
        }
        final int my = ++gen;
        Store st = new Store(app);
        if (!force) {
            if (now != null && System.currentTimeMillis() - fetchedAt < st.weatherHours() * 3600_000L) return;
            // no internet: not another try each time the home screen comes back, a tap still tries at once
            if (failedAt != 0 && SystemClock.elapsedRealtime() - failedAt < 60_000) return;
            int min = st.weatherMinBattery();
            if (min > 0 && battery(app) < min) {
                if (now == null) say("Заряд ниже " + min + "%");
                return;
            }
        }
        MAIN.removeCallbacks(RETRY);
        status = null;
        String city = st.weatherCity().trim();
        if (!city.isEmpty()) {   // the user's own city: no location needed, always the same place
            fetch(app, 0, 0, false, city, st.weatherCountry().trim());
            return;
        }
        if (!allowed(c)) {
            tell();
            return;
        }
        LocationManager lm = app.getSystemService(LocationManager.class);
        boolean geoOn = false;
        try {
            geoOn = lm.isLocationEnabled();
        } catch (RuntimeException ignored) {
        }
        if (!geoOn) {
            // location is off: the weather is loaded for the place it was last loaded for, never for
            // a guess by the network address (that named a neighbouring town)
            if (hasPlace) fetch(app, lastLat, lastLon, true, null, null);
            else say("Включите геолокацию и обновите");
            return;
        }
        Location loc = null;
        try {
            for (String p : new String[]{LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER}) {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (loc == null || l.getTime() > loc.getTime())) loc = l;
            }
        } catch (SecurityException | IllegalArgumentException ignored) {
        }
        // A fresh fix is asked for by the refresh button, or once by itself when the phone remembers
        // no place at all: the launcher must not wake the location hardware on its own.
        boolean fresh = force || (loc == null && !hasPlace && !autoFixTried);
        if (!force) autoFixTried = true;
        final Location last = loc;
        final Runnable byLast = () -> {
            if (last != null) fetch(app, last.getLatitude(), last.getLongitude(), false, null, null);
            else if (hasPlace) fetch(app, lastLat, lastLon, true, null, null);
            else say("Место не определено, обновите ещё раз");
        };
        if (!fresh) {
            byLast.run();
            return;
        }
        busy = true;
        tell();
        final boolean[] done = {false}, fixed = {false};
        final Runnable fallback = () -> {
            if (done[0]) return;
            done[0] = true;
            busy = false;
            byLast.run();
        };
        MAIN.postDelayed(fallback, 12000);
        for (String p : new String[]{LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try {
                if (!LocationManager.FUSED_PROVIDER.equals(p) && !lm.isProviderEnabled(p)) continue;
                lm.getCurrentLocation(p, null, app.getMainExecutor(), l -> {
                    if (l == null || fixed[0]) return;   // the first provider to answer wins
                    if (my != gen) return;   // a newer request (a city set meanwhile) wins over this fix
                    fixed[0] = true;
                    MAIN.removeCallbacks(fallback);
                    if (!done[0]) {
                        done[0] = true;
                        busy = false;
                        fetch(app, l.getLatitude(), l.getLongitude(), false, null, null);
                    } else if (busy) {
                        pending = l;   // the last known place is still loading: this goes right after it
                    } else {
                        fetch(app, l.getLatitude(), l.getLongitude(), false, null, null);
                    }
                });
            } catch (SecurityException | IllegalArgumentException ignored) {
            }
        }
    }

    private static void tell() {
        if (appCtx != null) LockWidgets.update(appCtx);
        for (Runnable l : new java.util.ArrayList<>(listeners)) l.run();
    }

    private static JSONObject get(String url) throws Exception {
        HttpURLConnection g = (HttpURLConnection) new URL(url).openConnection();
        g.setConnectTimeout(8000);
        g.setReadTimeout(8000);
        try (InputStream in = g.getInputStream()) {
            return new JSONObject(Backup.read(in));
        } finally {
            g.disconnect();
        }
    }

    /** stored: the coordinates are the remembered ones, their remembered name is shown. */
    private static void fetch(final Context app, final double atLat, final double atLon, final boolean stored,
                              final String city, final String country) {
        busy = true;
        tell();
        final String oldPlace = lastPlace;
        new Thread(() -> {
            Now result = null;
            String why = null;
            double lat = atLat, lon = atLon;
            try {
                String place = stored ? oldPlace : "";
                if (city != null) {
                    JSONObject j = get("https://geocoding-api.open-meteo.com/v1/search?count=10&language=ru&name="
                            + java.net.URLEncoder.encode(city, "UTF-8"));
                    org.json.JSONArray rs = j.optJSONArray("results");
                    if (rs == null || rs.length() == 0) throw new IllegalStateException("город не найден");
                    JSONObject r0 = rs.getJSONObject(0);
                    if (country != null && !country.isEmpty()) {   // the same name in several countries
                        String want = country.toLowerCase(Locale.ROOT);
                        for (int i = 0; i < rs.length(); i++) {
                            JSONObject r = rs.getJSONObject(i);
                            if (r.optString("country", "").toLowerCase(Locale.ROOT).contains(want)
                                    || r.optString("country_code", "").equalsIgnoreCase(country)) {
                                r0 = r;
                                break;
                            }
                        }
                    }
                    lat = r0.getDouble("latitude");
                    lon = r0.getDouble("longitude");
                    place = r0.optString("name", city);
                }
                JSONObject cur = get(String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.3f"
                        + "&longitude=%.3f&current=temperature_2m,weather_code", lat, lon)).getJSONObject("current");
                if (city == null && !stored) try {
                    @SuppressWarnings("deprecation")
                    java.util.List<android.location.Address> a = new android.location.Geocoder(app, Locale.getDefault())
                            .getFromLocation(lat, lon, 1);
                    if (a != null && !a.isEmpty()) {
                        String l = a.get(0).getLocality();
                        place = l != null ? l : a.get(0).getAdminArea() != null ? a.get(0).getAdminArea() : "";
                    }
                } catch (Exception ignored) {
                }
                result = new Now((float) cur.getDouble("temperature_2m"), describe(cur.getInt("weather_code")), place);
            } catch (Exception e) {
                android.util.Log.w("fuzkafx", "weather: " + e);
                why = e instanceof java.net.UnknownHostException || e instanceof java.net.SocketTimeoutException
                        ? "Нет интернета" : e instanceof IllegalStateException ? "Город не найден" : "Погода не загрузилась";
            }
            final Now r = result;
            final String w = why;
            final double fLat = lat, fLon = lon;
            MAIN.post(() -> {
                busy = false;
                if (r != null) {
                    now = r;
                    status = null;
                    failedAt = 0;
                    fetchedAt = System.currentTimeMillis();
                    retryDelay = 5 * 60_000L;
                    shownLat = fLat;
                    shownLon = fLon;
                    android.content.SharedPreferences.Editor e = app.getSharedPreferences("weather", Context.MODE_PRIVATE)
                            .edit().putLong("slat", Double.doubleToLongBits(fLat)).putLong("slon", Double.doubleToLongBits(fLon))
                            .putFloat("temp", r.temp).putString("what", r.what).putString("shown", r.place)
                            .putLong("at", fetchedAt);
                    if (city == null && !stored) {   // a place the phone itself was at: remembered
                        hasPlace = true;
                        lastLat = fLat;
                        lastLon = fLon;
                        if (!r.place.isEmpty()) lastPlace = r.place;
                        e.putLong("lat", Double.doubleToLongBits(fLat)).putLong("lon", Double.doubleToLongBits(fLon))
                                .putString("place", lastPlace);
                    }
                    e.apply();
                } else {
                    status = w;
                    failedAt = SystemClock.elapsedRealtime();
                    // one retry, further and further apart, and none when no widget shows the weather
                    MAIN.removeCallbacks(RETRY);
                    if (!listeners.isEmpty()) MAIN.postDelayed(RETRY, retryDelay);
                    retryDelay = Math.min(retryDelay * 2, 30 * 60_000L);
                }
                if (wantForce) {
                    wantForce = false;
                    pending = null;   // the newer request decides the place now
                    refresh(app, true);
                } else if (pending != null) {
                    Location p = pending;
                    pending = null;
                    fetch(app, p.getLatitude(), p.getLongitude(), false, null, null);
                }
                tell();
            });
        }, "weather").start();
    }

    /** WMO weather codes in plain words. */
    static String describe(int code) {
        if (code == 0) return "Ясно";
        if (code <= 2) return "Переменная облачность";
        if (code == 3) return "Пасмурно";
        if (code <= 48) return "Туман";
        if (code <= 57) return "Морось";
        if (code <= 67) return "Дождь";
        if (code <= 77) return "Снег";
        if (code <= 82) return "Ливень";
        if (code <= 86) return "Снегопад";
        return "Гроза";
    }
}
