package com.fuzkafx.launcher;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Everything the search field finds besides apps: a sum worked out ("2+2", "10% от 500"), money in
 * another currency ("100 usd в тенге"), a phone number to call, contacts and the phone's own settings.
 */
final class Search {
    private Search() {}

    static final int ANSWER = 0, CONTACT = 1, SETTING = 2, ASK = 3, CALL = 4;

    static final class Result {
        final int kind;
        final String title, sub;
        final Intent intent;     // what a tap opens (null: copy the title, or the launcher's own settings)
        final Bitmap photo;

        Result(int kind, String title, String sub, Intent intent, Bitmap photo) {
            this.kind = kind;
            this.title = title;
            this.sub = sub;
            this.intent = intent;
            this.photo = photo;
        }
    }

    /** True when the query is one contacts are searched for: a name, or a part of a number. */
    static boolean wantsContacts(String raw) {
        String q = raw.trim();
        if (q.length() < 2) return false;
        return !Character.isDigit(q.charAt(0)) && q.charAt(0) != '+' || NUMBER.matcher(q).matches() && digits(q).length() >= 4;
    }

    /** Everything that is known at once; contacts take longer and are read by contacts(). */
    static List<Result> find(Context c, String raw) {
        List<Result> out = new ArrayList<>();
        String q = raw.trim();
        if (q.isEmpty()) return out;
        Result call = phone(q);
        Result money = currency(c, q);
        if (money != null) out.add(money);
        else if (call == null || digits(q).length() < 10) {   // 8-701-123-45-67 is no sum
            Result sum = calc(q);
            if (sum != null) out.add(sum);
        }
        if (call != null) out.add(call);
        if (q.length() >= 2 && !Character.isDigit(q.charAt(0))) {
            if (!contactsAllowed(c) && !new Store(c).contactsRefused()) {
                out.add(new Result(ASK, "Искать и в контактах", "Нажмите, чтобы разрешить", null, null));
            }
            List<Result> set = settings(q);
            out.addAll(set.isEmpty() ? settings(Names.otherLayout(q)) : set);
        }
        return out;
    }

    // ---------------------------------------------------------------- phone number

    private static final Pattern NUMBER = Pattern.compile("^\\+?[\\d\\s\\u00A0()\\-]+$");
    private static final java.util.Set<String> SHORT = new java.util.HashSet<>(
            java.util.Arrays.asList("112", "101", "102", "103", "104", "911"));

    private static String digits(String s) {
        return s.replaceAll("\\D", "");
    }

    /** A phone number typed into the search: a row that opens the dialler with it. */
    static Result phone(String q) {
        if (!NUMBER.matcher(q).matches()) return null;
        String d = digits(q);
        boolean plus = q.startsWith("+");
        if (d.length() > 15 || !SHORT.contains(d) && d.length() < (plus ? 8 : 5)) return null;
        // "2025-1990" is a sum; numbers are written with dashes only in the usual groups
        if (q.indexOf('-') >= 0 && d.length() < 10 && !q.matches("\\d{2,3}-\\d{2}-\\d{2}")) return null;
        String num = (plus ? "+" : "") + d;
        String nice = android.telephony.PhoneNumberUtils.formatNumber(num, Locale.getDefault().getCountry());
        return new Result(CALL, "Позвонить " + (nice == null ? num : nice), "Откроется набор номера",
                new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", num, null)), null);
    }

    // ---------------------------------------------------------------- calculator

    private static final Pattern MATHY = Pattern.compile("^[\\d\\s.,+\\-*/×÷:^%()]+$");

    static Result calc(String q) {
        q = q.replaceAll("(?i)%\\s*(?:от|of)\\s+", "%*")                             // 10% от 500
                .replaceAll("(?<=[\\d)])\\s*[xXхХ]\\s*(?=[\\d(])", "*")                // 5 x 3
                .replaceAll("(?<=\\d)[ \\u00A0\\u202F](?=\\d{3}(?!\\d))", "");        // 1 000
        if (!MATHY.matcher(q).matches() || !q.matches(".*\\d.*[+\\-*/×÷:^%].*\\d.*")) return null;
        try {
            Parser p = new Parser(q.replace(',', '.').replace('×', '*').replace('÷', '/').replace(':', '/'));
            double v = p.expr();
            p.skip();
            if (p.i != p.s.length() || Double.isNaN(v) || Double.isInfinite(v)) return null;
            String r = format(v);
            return new Result(ANSWER, "= " + r, "Нажмите, чтобы скопировать", null, null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String format(double v) {
        DecimalFormatSymbols sy = new DecimalFormatSymbols(Locale.getDefault());
        DecimalFormat f = new DecimalFormat(Math.abs(v) >= 1e12 ? "0.######E0" : "#,##0.########", sy);
        return f.format(v);
    }

    /** expr := term (('+'|'-') term)*; term := factor (('*'|'/') factor)*; factor := unary ('^' factor)? ['%']. */
    private static final class Parser {
        final String s;
        int i;
        /** The term just read was a bare percentage. */
        private boolean pct;

        Parser(String s) {
            this.s = s;
        }

        void skip() {
            while (i < s.length() && s.charAt(i) == ' ') i++;
        }

        boolean eat(char ch) {
            skip();
            if (i < s.length() && s.charAt(i) == ch) {
                i++;
                return true;
            }
            return false;
        }

        double expr() {
            double v = term();
            while (true) {
                boolean plus = eat('+');
                if (!plus && !eat('-')) return v;
                double t = term();
                if (pct) t *= v;   // 200+10% is 220, as on every calculator
                v = plus ? v + t : v - t;
            }
        }

        double term() {
            double v = factor();
            while (true) {
                if (eat('*')) v *= factor();
                else if (eat('/')) v /= factor();
                else return v;
                pct = false;
            }
        }

        double factor() {
            double v = unary();
            if (eat('^')) v = Math.pow(v, factor());
            pct = eat('%');
            return pct ? v / 100.0 : v;
        }

        double unary() {
            if (eat('-')) return -unary();
            if (eat('+')) return unary();
            if (eat('(')) {
                double v = expr();
                if (!eat(')')) throw new IllegalArgumentException("(");
                return v;
            }
            skip();
            int st = i;
            while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
            if (st == i) throw new IllegalArgumentException("number");
            return Double.parseDouble(s.substring(st, i));
        }
    }

    // ---------------------------------------------------------------- currency

    private static final Map<String, String> CUR = new HashMap<>();

    static {
        String[][] a = {
                {"USD", "usd", "$", "доллар", "долларов", "доллара", "бакс", "баксов", "dollar", "dollars"},
                {"EUR", "eur", "€", "евро", "euro"},
                {"RUB", "rub", "₽", "руб", "рубль", "рублей", "рубля", "р"},
                {"KZT", "kzt", "₸", "тенге", "тг", "tenge"},
                {"GBP", "gbp", "£", "фунт", "фунтов", "pound"},
                {"CNY", "cny", "¥", "юань", "юаней", "yuan"},
                {"TRY", "try", "₺", "лира", "лир"},
                {"UAH", "uah", "₴", "гривна", "гривен"},
                {"BYN", "byn", "бел", "белрубль"},
                {"UZS", "uzs", "сум", "сумов"},
                {"KGS", "kgs", "сом", "сомов"},
                {"AED", "aed", "дирхам", "дирхамов"},
                {"JPY", "jpy", "иена", "иен", "yen"},
                {"KRW", "krw", "вона", "вон", "won"},
                {"GEL", "gel", "лари"},
                {"AMD", "amd", "драм", "драмов"},
        };
        for (String[] row : a) for (int k = 1; k < row.length; k++) CUR.put(row[k], row[0]);
        // the same words in "100 евро в рублях": the ending is any of these
        String[][] stems = {{"доллар", "USD"}, {"бакс", "USD"}, {"рубл", "RUB"}, {"фунт", "GBP"}, {"юан", "CNY"}, {"лир", "TRY"},
                {"гривн", "UAH"}, {"сум", "UZS"}, {"сом", "KGS"}, {"дирхам", "AED"}, {"иен", "JPY"}, {"йен", "JPY"}, {"вон", "KRW"},
                {"драм", "AMD"}, {"белрубл", "BYN"}};
        for (String[] st : stems) {
            for (String end : new String[]{"", "а", "ы", "и", "у", "я", "ь", "ов", "ей", "ах", "ях", "ам", "ям"}) CUR.putIfAbsent(st[0] + end, st[1]);
        }
    }

    private static final Pattern MONEY = Pattern.compile(
            "^\\s*([\\d\\s\\u00A0.,]+)\\s*([\\p{L}$€₽₸£¥₺₴]+)\\s*(?:(?:в|во|to|in|->|=|>)\\s*([\\p{L}$€₽₸£¥₺₴]+))?\\s*$");

    private static String code(String w) {
        return w == null ? null : CUR.get(w.toLowerCase(Locale.ROOT));
    }

    /** The currency people around here think in: from the phone's region, tenge if unknown. */
    private static String home() {
        try {
            String c = java.util.Currency.getInstance(Locale.getDefault()).getCurrencyCode();
            if (c != null && !c.isEmpty()) return c;
        } catch (RuntimeException ignored) {
        }
        return "KZT";
    }

    static Result currency(Context c, String q) {
        // "$100" is "100$"
        q = q.trim().replaceFirst("^([$€₽₸£¥₺₴])\\s*([\\d\\s\\u00A0.,]*\\d)", "$2$1 ");
        Matcher m = MONEY.matcher(q.toLowerCase(Locale.ROOT));
        if (!m.matches()) return null;
        String from = code(m.group(2));
        if (from == null) return null;
        String to = m.group(3) != null ? code(m.group(3)) : null;
        if (m.group(3) != null && to == null) return null;
        if (to == null) to = from.equals(home()) ? "USD" : home();
        double amount;
        try {
            amount = Double.parseDouble(m.group(1).replaceAll("[\\s\\u00A0]", "").replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
        Map<String, Double> rates = rates(c);
        if (rates == null) {
            return new Result(ANSWER, format(amount) + " " + from + " → " + to,
                    loading ? "Загружаю курс…" : "Курс не загрузился: нет сети", null, null);
        }
        Double rf = rates.get(from), rt = rates.get(to);
        if (rf == null || rt == null) return null;
        double v = amount / rf * rt;
        return new Result(ANSWER, "= " + format(Math.round(v * 100) / 100.0) + " " + to,
                format(amount) + " " + from + " · курс на " + rateDate(c), null, null);
    }

    private static Map<String, Double> cached;
    private static boolean loading;
    private static long triedAt;
    /** Runs when the rates have come, or have not (the app list that is on the screen sets it). */
    static Runnable onRates;

    /** Asked again by a tap. */
    static void retryRates() {
        triedAt = 0;
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("rates", Context.MODE_PRIVATE);
    }

    private static String rateDate(Context c) {
        long t = sp(c).getLong("at", 0);
        return android.text.format.DateFormat.getMediumDateFormat(c).format(t);
    }

    /** Rates against USD: from memory, the saved copy, or fetched (open.er-api.com, free, no key). */
    private static Map<String, Double> rates(Context c) {
        SharedPreferences sp = sp(c);
        long age = System.currentTimeMillis() - sp.getLong("at", 0);
        if (cached == null) {
            String json = sp.getString("json", null);
            if (json != null) cached = parse(json);
        }
        long now = android.os.SystemClock.elapsedRealtime();
        if ((cached == null || age > 12 * 3600_000L) && !loading && (triedAt == 0 || now - triedAt > 30_000)) {
            triedAt = now;   // without a network: not again for every letter typed
            fetch(c.getApplicationContext());
        }
        return cached;
    }

    private static Map<String, Double> parse(String json) {
        try {
            JSONObject r = new JSONObject(json).getJSONObject("rates");
            Map<String, Double> m = new HashMap<>();
            java.util.Iterator<String> it = r.keys();
            while (it.hasNext()) {
                String k = it.next();
                m.put(k, r.getDouble(k));
            }
            return m;
        } catch (Exception e) {
            return null;
        }
    }

    private static void fetch(final Context app) {
        loading = true;
        new Thread(() -> {
            String body = null;
            HttpURLConnection con = null;
            try {
                con = (HttpURLConnection) new URL("https://open.er-api.com/v6/latest/USD").openConnection();
                con.setConnectTimeout(8000);
                con.setReadTimeout(8000);
                try (InputStream in = con.getInputStream()) {
                    body = Backup.read(in);
                }
            } catch (Exception e) {
                android.util.Log.w("fuzkafx", "rates: " + e);
            } finally {
                if (con != null) con.disconnect();
            }
            final String b = body;
            new Handler(Looper.getMainLooper()).post(() -> {
                loading = false;
                Map<String, Double> m = b == null ? null : parse(b);
                if (m != null) {
                    cached = m;
                    sp(app).edit().putString("json", b).putLong("at", System.currentTimeMillis()).apply();
                }
                if (onRates != null) onRates.run();
            });
        }, "rates").start();
    }

    // ---------------------------------------------------------------- contacts

    static boolean contactsAllowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    /** People by name or number, with their pictures: off the main thread. */
    static List<Result> contacts(Context c, String q) {
        List<Result> out = people(c, q);
        String other = Names.otherLayout(q);
        return out.isEmpty() && q.length() > 2 && Character.isLetter(q.charAt(0)) && !other.equals(q) ? people(c, other) : out;
    }

    private static List<Result> people(Context c, String q) {
        List<Result> out = new ArrayList<>();
        String[] cols = {ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI};
        // the contacts' own filter: any letter case in any alphabet ("иван" finds "Иван"; SQL LIKE
        // only ignores the case of Latin letters), and %/_ in the text are not wildcards
        Uri filter = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(q));
        try (Cursor cur = c.getContentResolver().query(filter, cols, null, null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")) {
            java.util.Set<Long> seen = new java.util.HashSet<>();
            while (cur != null && cur.moveToNext() && out.size() < 4) {
                long id = cur.getLong(0);
                if (!seen.add(id)) continue;
                Uri uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, String.valueOf(id));
                String photo = cur.getString(3);
                out.add(new Result(CONTACT, cur.getString(1), cur.getString(2),
                        new Intent(Intent.ACTION_VIEW, uri), picture(c, photo)));
            }
        } catch (RuntimeException ignored) {
        }
        return out;
    }

    private static Bitmap picture(Context c, String uri) {
        if (uri == null) return null;
        try (InputStream in = c.getContentResolver().openInputStream(Uri.parse(uri))) {
            return BitmapFactory.decodeStream(in);
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- phone settings

    /** Name, words people search with, the settings screen. */
    private static final String[][] SETTINGS = {
            {"Все настройки", "настройки settings параметры", Settings.ACTION_SETTINGS},
            {"Wi-Fi", "wifi вайфай вай-фай интернет сеть беспроводн", Settings.ACTION_WIFI_SETTINGS},
            {"Bluetooth", "bluetooth блютуз блютус наушники", Settings.ACTION_BLUETOOTH_SETTINGS},
            {"Мобильная сеть", "мобильн сим sim интернет данные роуминг 4g 5g lte", Settings.ACTION_NETWORK_OPERATOR_SETTINGS},
            {"Точка доступа", "точка доступа раздать модем hotspot tethering", "android.settings.TETHER_SETTINGS"},
            {"Режим полёта", "полет полёт самолет самолёт airplane", Settings.ACTION_AIRPLANE_MODE_SETTINGS},
            {"Экран", "экран яркость дисплей тёмн темн тема шрифт display", Settings.ACTION_DISPLAY_SETTINGS},
            {"Обои", "обои wallpaper фон", Settings.ACTION_DISPLAY_SETTINGS},
            {"Звук и вибрация", "звук громкость вибрац мелоди рингтон sound", Settings.ACTION_SOUND_SETTINGS},
            {"Уведомления", "уведомлен notification", "android.settings.NOTIFICATION_SETTINGS"},
            {"Не беспокоить", "не беспокоить dnd тишина", "android.settings.ZEN_MODE_SETTINGS"},
            {"Батарея", "батарея аккумулятор заряд энергосбереж battery", Intent.ACTION_POWER_USAGE_SUMMARY},
            {"Приложения", "приложени программ apps удалить", Settings.ACTION_APPLICATION_SETTINGS},
            {"Хранилище", "память хранилище место storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS},
            {"Местоположение", "местоположен геолокац gps локац location", Settings.ACTION_LOCATION_SOURCE_SETTINGS},
            {"Безопасность", "безопасност блокировк пароль отпечат лицо pin биометр", Settings.ACTION_SECURITY_SETTINGS},
            {"Конфиденциальность", "конфиденциальн разрешени приватн privacy", Settings.ACTION_PRIVACY_SETTINGS},
            {"Аккаунты", "аккаунт учетн учётн google samsung account", Settings.ACTION_SYNC_SETTINGS},
            {"Язык и клавиатура", "язык клавиатур ввод language", Settings.ACTION_INPUT_METHOD_SETTINGS},
            {"Дата и время", "дата время часов пояс time", Settings.ACTION_DATE_SETTINGS},
            {"Специальные возможности", "специальн возможност доступност accessibility", Settings.ACTION_ACCESSIBILITY_SETTINGS},
            {"NFC и оплата", "nfc оплата бесконтакт pay", Settings.ACTION_NFC_SETTINGS},
            {"Для разработчиков", "разработчик developer отладка usb", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS},
            {"О телефоне", "о телефоне версия android модель about", Settings.ACTION_DEVICE_INFO_SETTINGS},
            {"Обновление ПО", "обновлени прошивк update", "android.settings.SYSTEM_UPDATE_SETTINGS"},
            {"Главный экран (fuzkafx)", "лаунчер launcher главный экран рабочий стол значки иконки fuzkafx", "fuzkafx"},
    };

    static List<Result> settings(String q) {
        List<Result> out = new ArrayList<>();
        String l = q.toLowerCase(Locale.getDefault());
        for (String[] s : SETTINGS) {
            if (out.size() >= 3) break;
            boolean hit = s[0].toLowerCase(Locale.getDefault()).contains(l);
            // a keyword at the start of a longer query only counts for real words: "озон" is not "о"
            // (О телефоне), "нетфликс" is not "не" (Не беспокоить)
            if (!hit) for (String w : s[1].split(" ")) if (w.startsWith(l) || (l.length() >= 3 && w.length() >= 4 && l.startsWith(w))) hit = true;
            if (!hit) continue;
            boolean own = "fuzkafx".equals(s[2]);
            out.add(new Result(SETTING, s[0], own ? "Настройки лаунчера" : "Настройки телефона", own ? null : new Intent(s[2]), null));
        }
        return out;
    }
}
