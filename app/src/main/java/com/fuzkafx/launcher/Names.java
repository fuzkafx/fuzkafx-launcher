package com.fuzkafx.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/**
 * Finds apps by name the way people type them: from the start of any word ("маркет" finds "Play Маркет"),
 * in Russian letters for an English name ("телеграм", "ютуб", "вк") and the other way round, by the
 * first letters of the words, in the wrong keyboard layout ("ntktuhfv") and with a slip of the finger.
 */
final class Names {
    private Names() {}

    /** A name in the forms it is compared in. */
    private static final class Form {
        /** Letters and digits only, lower case; the same in Latin letters; its consonants as they sound. */
        final String flat, latin, sound;
        /** The first letter of each word, in Latin letters. */
        final String initials;
        /** Where words begin in each of the three. */
        final int[] flatAt, latinAt, soundAt;

        Form(String raw) {
            int n = raw.length();
            boolean[] start = new boolean[n + 1];
            StringBuilder f = new StringBuilder(n), l = new StringBuilder(n + 8), in = new StringBuilder();
            List<Integer> fa = new ArrayList<>(), la = new ArrayList<>();
            char before = ' ';
            for (int i = 0; i < n; i++) {
                char ch = raw.charAt(i);
                if (Character.isLetterOrDigit(ch)) {
                    // a new word: after a space or a sign, a capital after a small letter (YouTube),
                    // a digit after a letter (Office365)
                    boolean first = !Character.isLetterOrDigit(before);
                    start[i] = first || Character.isUpperCase(ch) && Character.isLowerCase(before)
                            || Character.isDigit(ch) != Character.isDigit(before);
                    if (start[i]) {
                        fa.add(f.length());
                        la.add(l.length());
                    }
                    char low = plain(ch);
                    f.append(low);
                    String t = latin(low);
                    if (start[i] && !t.isEmpty()) in.append(t.charAt(0));
                    l.append(t);
                }
                before = ch;
            }
            flat = f.toString();
            latin = l.toString();
            initials = in.toString().replace('c', 'k');
            flatAt = ints(fa);
            latinAt = ints(la);
            StringBuilder s = new StringBuilder(n);
            List<Integer> sa = new ArrayList<>();
            for (int i = 0; i < n; ) {
                if (!Character.isLetterOrDigit(raw.charAt(i))) {
                    i++;
                    continue;
                }
                int e = i;
                while (e < n && Character.isLetterOrDigit(raw.charAt(e))) e++;
                sa.add(s.length());
                sound(raw, i, e, start, s);
                i = e;
            }
            sound = s.toString();
            soundAt = ints(sa);
        }

        private static int[] ints(List<Integer> l) {
            int[] out = new int[l.size()];
            for (int i = 0; i < out.length; i++) out[i] = l.get(i);
            return out;
        }
    }

    private static final Map<String, Form> FORMS = new HashMap<>();

    private static Form form(String name) {
        Form f = FORMS.get(name);
        if (f == null) {
            if (FORMS.size() > 1500) FORMS.clear();
            FORMS.put(name, f = new Form(name));
        }
        return f;
    }

    private static final class Hit<T> {
        final T what;
        final int rank, used;

        Hit(T what, int rank, int used) {
            this.what = what;
            this.rank = rank;
            this.used = used;
        }
    }

    /** What fits the text, best first; among equally good ones those opened more often come first. */
    static <T> List<T> find(List<T> all, String typed, Function<T, String> name, ToIntFunction<T> used) {
        Form q = new Form(typed), other = new Form(otherLayout(typed));
        List<Hit<T>> hits = new ArrayList<>();
        for (int stage = 0; stage < 5 && hits.isEmpty(); stage++) {
            Form f = stage == 2 || stage == 4 ? other : q;
            if (f.flat.isEmpty() || f == other && other.flat.equals(q.flat)) continue;
            for (T t : all) {
                Form n = form(name.apply(t));
                int r = stage == 0 || stage == 2 ? rank(n, f) : stage == 1 ? shortSound(n, f) : slip(n, f);
                if (r >= 0) hits.add(new Hit<>(t, r, used.applyAsInt(t)));
            }
        }
        Collections.sort(hits, (a, b) -> a.rank != b.rank ? Integer.compare(a.rank, b.rank) : Integer.compare(b.used, a.used));
        List<T> out = new ArrayList<>(hits.size());
        for (Hit<T> h : hits) out.add(h.what);
        return out;
    }

    /** The whole name, its beginning, the beginning of a word, first letters, a part, and only then by ear. */
    private static int rank(Form n, Form q) {
        boolean lat = !q.latin.isEmpty();
        if (n.flat.equals(q.flat) || lat && n.latin.equals(q.latin)) return 0;
        if (n.flat.startsWith(q.flat) || lat && n.latin.startsWith(q.latin)) return 1;
        if (word(n.flat, n.flatAt, q.flat) >= 0 || lat && word(n.latin, n.latinAt, q.latin) >= 0) return 2;
        if (q.flat.length() > 1 && lat && n.initials.length() > 1
                && n.initials.startsWith(q.latin.replace('c', 'k'))) return 3;
        if (n.flat.contains(q.flat)) return 4;
        if (q.sound.length() < 3) return -1;
        int at = word(n.sound, n.soundAt, q.sound);
        if (at < 0) return -1;
        // two or three consonants alone say little ("игры" and "Agar"): the letters must be alike too
        char v = q.sound.charAt(0);
        int heard = q.sound.length() - (v == 'a' || v == 'y' ? 1 : 0);
        boolean sure = heard > 3 || heard == 3 && end(n, at) == at + q.sound.length();
        if (!sure && off(q.latin, n) * 5 > q.latin.length() * 3) return -1;
        return n.sound.equals(q.sound) ? 5 : at == 0 ? 6 : 7;
    }

    /** "зум" is Zoom, not everything of Samsung; while the word is still short, its beginning will do ("ют"). */
    private static int shortSound(Form n, Form q) {
        if (q.sound.length() != 2) return -1;
        for (int at : n.soundAt) {
            if (!n.sound.startsWith(q.sound, at)) continue;
            if (end(n, at) == at + 2) return 0;
            if (q.flat.length() < 3) return 1;
        }
        return -1;
    }

    /** Where the word that begins at this place of the name's sound ends. */
    private static int end(Form n, int at) {
        for (int a : n.soundAt) if (a > at) return a;
        return n.sound.length();
    }

    /** One wrong, missing or extra letter; two in a long word. */
    private static int slip(Form n, Form q) {
        int len = q.latin.length();
        if (len < 4) return -1;
        int off = off(q.latin, n);
        return off <= (len < 7 ? 1 : 2) ? off : -1;
    }

    /** The first word of s that begins with q, or -1. */
    private static int word(String s, int[] at, String q) {
        for (int a : at) if (s.startsWith(q, a)) return a;
        return -1;
    }

    /** How many letters to change, add or drop to make q the beginning of one of the name's words. */
    private static int off(String q, Form n) {
        int best = q.length();
        for (int at : n.latinAt) {
            if (at >= n.latin.length()) continue;
            char a = q.charAt(0), b = n.latin.charAt(at);
            if (a != b && !alike(a, b, "ck vw sz iy ae ch hk gj ey")) continue;   // people get the first letter right
            best = Math.min(best, off(q, n.latin, at));
        }
        return best;
    }

    private static boolean alike(char a, char b, String pairs) {
        return pairs.contains(a < b ? "" + a + b : "" + b + a);
    }

    private static int off(String q, String s, int from) {
        int m = q.length(), n = Math.min(s.length() - from, m + 3);
        int[] row = new int[n + 1];
        for (int j = 0; j <= n; j++) row[j] = j;
        for (int i = 1; i <= m; i++) {
            int diag = row[0];
            row[0] = i;
            for (int j = 1; j <= n; j++) {
                int up = row[j];
                char a = q.charAt(i - 1), b = s.charAt(from + j - 1);
                int same = diag + (a == b || alike(a, b, "ck vw sz iy") ? 0 : 1);
                row[j] = Math.min(same, Math.min(up, row[j - 1]) + 1);
                diag = up;
            }
        }
        int best = m;
        for (int v : row) best = Math.min(best, v);
        return best;
    }

    // ---------------------------------------------------------------- letters

    private static char plain(char ch) {
        ch = Character.toLowerCase(ch);
        return ch == 'ё' ? 'е' : ch;
    }

    private static final String CYR = "абвгдежзийклмнопрстуфхцчшщъыьэюяәғқңөұүһіїєґ";
    private static final String[] LAT = {"a", "b", "v", "g", "d", "e", "zh", "z", "i", "y", "k", "l", "m", "n", "o", "p",
            "r", "s", "t", "u", "f", "h", "ts", "ch", "sh", "sch", "", "y", "", "e", "yu", "ya",
            "a", "g", "k", "n", "o", "u", "u", "h", "i", "i", "e", "g"};

    private static String latin(char low) {
        int i = CYR.indexOf(low);
        if (i >= 0) return LAT[i];
        if (low > 0x7F && Character.isLetter(low)) {
            // é, ü, ş: the letter without its sign
            char base = java.text.Normalizer.normalize(String.valueOf(low), java.text.Normalizer.Form.NFD).charAt(0);
            if (base < 0x80) return String.valueOf(base);
        }
        return String.valueOf(low);
    }

    /**
     * The consonants of one word as they are heard, whichever alphabet it is written in: "ютуб" and
     * "YouTube" are both "ytb", "ватсап" and "WhatsApp" both "vtsp". A vowel at the start is an "a".
     */
    private static void sound(String w, int from, int to, boolean[] start, StringBuilder out) {
        int begin = out.length();
        char last = 0;   // the consonant right before: doubled ones are heard once
        for (int i = from; i < to; i++) {
            char a = Character.toLowerCase(w.charAt(i));
            // letter pairs are read together only inside one word: not the t and h of GitHub
            char b = i + 1 < to && !start[i + 1] ? Character.toLowerCase(w.charAt(i + 1)) : 0;
            char c = b != 0 && i + 2 < to && !start[i + 2] ? Character.toLowerCase(w.charAt(i + 2)) : 0;
            boolean first = i == from;
            String s = null;
            switch (a) {
                case 'б': s = "b"; break;
                case 'в': s = "v"; break;
                case 'г': case 'ғ': case 'ґ': s = "g"; break;
                case 'д':
                    s = b == 'ж' ? "g" : "d";
                    if (b == 'ж') i++;
                    break;
                case 'ж': case 'з': case 'с': s = "s"; break;
                case 'к': case 'қ': s = "k"; break;
                case 'л': s = "l"; break;
                case 'м': s = "m"; break;
                case 'н': case 'ң': s = "n"; break;
                case 'п': s = "p"; break;
                case 'р': s = "r"; break;
                case 'т': s = "t"; break;
                case 'ф': s = "f"; break;
                case 'х': case 'һ': s = "h"; break;
                case 'ц': s = "ts"; break;
                case 'ч': s = "c"; break;
                case 'ш': case 'щ': s = "w"; break;
                case 'ъ': case 'ь': continue;
                case 'й': case 'ю': case 'я': case 'ё': case 'ї': case 'є': case 'y': s = first ? "y" : null; break;
                case 'c':
                    if (b == 'h') {
                        s = c == 'r' ? "h" : "c";
                        i++;
                    } else {
                        s = b == 'e' || b == 'i' || b == 'y' ? "s" : "k";
                    }
                    break;
                case 't':
                    s = "t";
                    if (b == 'c' && c == 'h') {
                        s = "c";
                        i += 2;
                    } else if (b == 'h') {
                        i++;
                    }
                    break;
                case 's':
                    s = b == 'h' ? "w" : "s";
                    if (b == 'h') i++;
                    break;
                case 'p':
                    s = b == 'h' ? "f" : "p";
                    if (b == 'h') i++;
                    break;
                case 'w':
                    s = "v";
                    if (b == 'h') i++;
                    break;
                case 'g':
                    if (b == 'h' && c == 't') {   // light
                        i++;
                        continue;
                    }
                    s = "g";
                    break;
                case 'd':
                    s = b == 'g' ? "g" : "d";
                    if (b == 'g') i++;
                    break;
                case 'q':
                    s = b == 'u' ? "kv" : "k";
                    if (b == 'u') i++;
                    break;
                case 'x':
                    // Xbox is said "икс", Xiaomi with an s
                    s = !first ? "ks" : b != 0 && "aeiouy".indexOf(b) >= 0 ? "s" : "aks";
                    break;
                case 'j': s = "g"; break;
                case 'z': s = "s"; break;
                case 'b': case 'f': case 'h': case 'k': case 'l': case 'm': case 'n': case 'r': case 'v':
                    s = String.valueOf(a);
                    break;
                default:
                    if (Character.isDigit(a)) s = String.valueOf(a);
                    else if (first) s = "a";
            }
            if (s == null || s.equals("a") || s.equals("y")) {
                if (s != null) out.append(s);
                last = 0;
                continue;
            }
            for (int k = 0; k < s.length(); k++) {
                char ch = s.charAt(k);
                if (ch != last || Character.isDigit(ch)) out.append(ch);
                last = ch;
            }
        }
        if (out.length() == begin && to > from) out.append('a');
    }

    private static final String EN_KEYS = "`qwertyuiop[]asdfghjkl;'zxcvbnm,.", RU_KEYS = "ёйцукенгшщзхъфывапролджэячсмитьбю";

    /** The same keys pressed with the other keyboard layout on: "ntktuhfv" - "телеграм", "нщгегиу" - "youtube". */
    static String otherLayout(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = Character.toLowerCase(s.charAt(i));
            int e = EN_KEYS.indexOf(ch), r = RU_KEYS.indexOf(ch);
            b.append(e >= 0 ? RU_KEYS.charAt(e) : r >= 0 ? EN_KEYS.charAt(r) : ch);
        }
        return b.toString().toLowerCase(Locale.ROOT);
    }
}
