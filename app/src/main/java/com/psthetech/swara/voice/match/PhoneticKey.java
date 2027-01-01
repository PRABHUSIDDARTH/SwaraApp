package com.psthetech.swara.voice.match;

import android.os.Build;
import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;
import androidx.annotation.Nullable;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Sound-alike key for matching spoken names against transliterated library tags.
 * Never returns null ("" for null/blank input).
 */
public final class PhoneticKey {

    private static final String CONS = "[bcdfghjklmnpqrstvwxyz]";
    private static final Pattern MARKS = Pattern.compile("\\p{M}");
    private static final Pattern NON_ALPHA = Pattern.compile("[^a-z ]");
    private static final Pattern SPACES = Pattern.compile(" +");
    private static final Pattern E_BETWEEN_CONS = Pattern.compile("(?<=" + CONS + ")e(?=" + CONS + ")");
    private static final Pattern H_AFTER_CONS = Pattern.compile("(?<=" + CONS + ")h");
    private static final Pattern DOUBLED = Pattern.compile("(.)\\1+");
    private static final Pattern TRAILING_H = Pattern.compile("h$");
    private static final Pattern TRAILING_Y = Pattern.compile("y$");

    private PhoneticKey() {}

    @NonNull
    public static String of(@Nullable String input) {
        if (input == null) return "";
        // Our own speller on every version: Android's keeps vowels nobody says ("arijita simha").
        if (IndicLatin.containsIndic(input)) input = IndicLatin.toLatin(input);
        if (Build.VERSION.SDK_INT >= 29 && input.codePoints().anyMatch(cp -> cp >= 0x0D80 && cp <= 0x0DFF)) {
            input = SinhalaTransliteration.toLatin(input);
        }
        String s = Normalizer.normalize(input, Normalizer.Form.NFD);
        s = MARKS.matcher(s).replaceAll("");
        s = NON_ALPHA.matcher(s.toLowerCase(Locale.ROOT)).replaceAll("").trim();
        if (s.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (String word : SPACES.split(s)) {
            String k = keyWord(word);
            if (k.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(k);
        }
        return out.toString();
    }

    /** Key with the word breaks removed, for matching run-together / split-up speech. */
    @NonNull
    public static String joined(@Nullable String key) {
        return key == null ? "" : key.replace(" ", "");
    }

    /**
     * Key with sounds that Tamil script does not tell apart merged (k/g, t/d, p/b, ch/s/j), for
     * comparing when either side was written in Tamil.
     */
    @NonNull
    static String merged(@NonNull String key) {
        return key.replace('g', 'k').replace('d', 't').replace('b', 'p').replace('f', 'p')
                .replace('c', 's').replace('j', 's');
    }

    /**
     * Only the consonants, as an English recogniser confuses them: it writes "Aadukalam" as "odd
     * column". Starts with "a" when the name starts with a vowel. For a "did you mean", not proof.
     */
    @NonNull
    static String consonants(@Nullable String input) {
        if (input == null) return "";
        String s = IndicLatin.containsIndic(input) ? IndicLatin.toLatin(input) : input;
        s = MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("");
        s = NON_ALPHA.matcher(s.toLowerCase(Locale.ROOT)).replaceAll("").trim();
        s = s.replaceAll("mn\\b", "m").replaceAll("\\bkn", "n");
        s = SPACES.matcher(s).replaceAll("");
        if (s.isEmpty()) return "";
        s = s.replace("zh", "l").replace("sh", "s").replace("ch", "s").replace("ph", "p")
                .replaceAll("c(?=[eiy])", "s").replace('c', 'k').replace('q', 'k').replace("x", "ks")
                .replace('z', 's').replace('j', 's').replace('w', 'v').replace('g', 'k').replace('d', 't')
                .replace('b', 'p').replace('f', 'p');
        s = s.replaceAll("^h+", "");
        if (s.isEmpty()) return "";
        boolean vowel = "aeiou".indexOf(s.charAt(0)) >= 0;
        s = DOUBLED.matcher(s.replaceAll("[aeiouyh]", "")).replaceAll("$1");
        return vowel ? "a" + s : s;
    }

    @RequiresApi(29)
    private static final class SinhalaTransliteration {
        private static final ThreadLocal<android.icu.text.Transliterator> LATIN =
                ThreadLocal.withInitial(() -> android.icu.text.Transliterator.getInstance("Any-Latin"));

        static String toLatin(String input) {
            return LATIN.get().transliterate(input);
        }
    }

    private static String keyWord(String w) {
        // Digraphs
        w = w.replace("zh", "l").replace("th", "t").replace("dh", "d")
                .replace("ph", "f").replace("sh", "s").replace("ch", "c")
                .replace("kh", "k").replace("gh", "g").replace("bh", "b")
                .replace('w', 'v');
        // Vowels
        w = w.replace("aa", "a").replace("ee", "i").replace("ii", "i")
                .replace("oo", "u").replace("uu", "u").replace("ai", "e");
        w = E_BETWEEN_CONS.matcher(w).replaceAll("a");
        // Drop h after a consonant, collapse doubled letters, drop trailing h
        w = H_AFTER_CONS.matcher(w).replaceAll("");
        w = DOUBLED.matcher(w).replaceAll("$1");
        w = TRAILING_H.matcher(w).replaceAll("");
        // Trailing y sounds like i (Thalapathy / Talapati); minimal adjustment to brief rules
        w = TRAILING_Y.matcher(w).replaceAll("i");
        // Indian-name folding (applied last): Anirudh / An-erode / Anirud sound alike
        w = w.replace('e', 'i').replace('o', 'u');
        w = TRAILING_H.matcher(w).replaceAll("");
        w = DOUBLED.matcher(w).replaceAll("$1");
        return w;
    }
}
