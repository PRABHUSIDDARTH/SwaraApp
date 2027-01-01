package com.psthetech.swara.voice.match;

import androidx.annotation.NonNull;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

/**
 * Spells Indic-script words the way song tags usually spell them in Latin letters ("सिंह" ->
 * "singh"). Written for {@link PhoneticKey}, not for display: it favours everyday spelling over
 * a reversible scheme.
 *
 * <p>The nine scripts from Devanagari to Malayalam share one 128-character layout in Unicode, so
 * a single table indexed by the low seven bits serves them all; the differences are handled below.
 */
public final class IndicLatin {
    private static final int BENGALI = 1, GURMUKHI = 2, GUJARATI = 3, TAMIL = 5, MALAYALAM = 8;

    private static final int CANDRABINDU = 0x01, ANUSVARA = 0x02, VISARGA = 0x03, NUKTA = 0x3C, VIRAMA = 0x4D;
    private static final int KA = 0x15, NGA = 0x19, CA = 0x1A, JA = 0x1C, NYA = 0x1E, TTA = 0x1F, DDA = 0x21,
            DDHA = 0x22, NNA = 0x23, TA = 0x24, NA = 0x28, NNNA = 0x29, PA = 0x2A, PHA = 0x2B, MA = 0x2E,
            YA = 0x2F, RA = 0x30, RRA = 0x31, LA = 0x32, LLA = 0x33, VA = 0x35, HA = 0x39;

    /** From 0x05. */
    private static final String[] VOWELS = {"a", "aa", "i", "i", "u", "u", "ri", "li", "e", "e", "e", "ai",
            "o", "o", "o", "au"};
    /** From 0x15. */
    private static final String[] CONSONANTS = {"k", "kh", "g", "gh", "n", "ch", "chh", "j", "jh", "n",
            "t", "th", "d", "dh", "n", "t", "th", "d", "dh", "n", "n", "p", "ph", "b", "bh", "m",
            "y", "r", "r", "l", "l", "zh", "v", "sh", "sh", "s", "h"};
    /** From 0x3E. */
    private static final String[] MATRAS = {"aa", "i", "i", "u", "u", "ri", "ri", "e", "e", "e", "ai",
            "o", "o", "o", "au"};
    /** Malayalam letters that carry no vowel, from 0x7A. */
    private static final int[] CHILLU = {NNA, NA, RA, LA, LLA, KA};

    private IndicLatin() {}

    /** One sound. {@code letter} is the consonant's place in the shared layout, or -1 for a vowel. */
    private static final class Sound {
        String text;
        final int letter;
        final boolean schwa;

        Sound(String text, int letter, boolean schwa) {
            this.text = text;
            this.letter = letter;
            this.schwa = schwa;
        }

        boolean vowel() { return letter < 0; }
    }

    public static boolean isIndic(int c) {
        return c >= 0x0900 && c <= 0x0D7F;
    }

    public static boolean containsIndic(@NonNull String s) {
        for (int i = 0; i < s.length(); i++) if (isIndic(s.charAt(i))) return true;
        return false;
    }

    public static boolean containsTamil(@NonNull String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) >> 7 == 0x0B80 >> 7) return true;
        return false;
    }

    /** Leaves everything outside the nine scripts as it is. */
    @NonNull
    public static String toLatin(@NonNull String input) {
        String s = Normalizer.normalize(input, Normalizer.Form.NFC)
                .replace("\u200C", "").replace("\u200D", "");
        StringBuilder out = new StringBuilder(s.length() * 2);
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (!isIndic(c) || c == 0x0964 || c == 0x0965) { // the last two are full stops
                out.append(c);
                i++;
                continue;
            }
            int end = i;
            while (end < s.length() && s.charAt(end) >> 7 == c >> 7) end++;
            word(s, i, end, (c - 0x0900) >> 7, out);
            i = end;
        }
        return out.toString();
    }

    private static void word(String s, int from, int to, int script, StringBuilder out) {
        List<Sound> sounds = sounds(s, from, to, script);
        for (int i = 0; i < sounds.size(); i++) { // "ng" on its own, as in "coming"
            int after = i + 1 < sounds.size() ? sounds.get(i + 1).letter : -2;
            if (sounds.get(i).letter == NGA && (after < KA || after > NGA)) sounds.get(i).text = "ng";
        }
        if (script == TAMIL) voiceTamil(sounds);
        if (script <= GUJARATI) {
            dropFinalSchwa(sounds);
            if (script != BENGALI) dropMiddleSchwas(sounds);
        }
        for (Sound sound : sounds) out.append(sound.text);
    }

    private static List<Sound> sounds(String s, int from, int to, int script) {
        List<Sound> out = new ArrayList<>(2 * (to - from));
        int i = from;
        while (i < to) {
            int o = s.charAt(i) & 0x7F;
            i++;
            int next = i < to ? s.charAt(i) & 0x7F : -1;
            if (script == GURMUKHI && o == 0x70) o = ANUSVARA; // tippi
            if (script == GURMUKHI && o == 0x5C) o = DDA;      // hard r, written "d" as in "Kudi"

            if (script == TAMIL && o == VISARGA) {
                if (next == PA) i = consonant(s, i + 1, to, "f", PHA, out);
            } else if (o == CANDRABINDU || o == ANUSVARA) {
                nasal(out, o, next, script);
            } else if (script == BENGALI && o == 0x13 && next == YA) { // ওয় is how Bengali writes w
                i++;
                if (i < to && (s.charAt(i) & 0x7F) == NUKTA) i++;
                i = consonant(s, i, to, "v", VA, out);
            } else if (o >= 0x05 && o <= 0x14) {
                out.add(new Sound(VOWELS[o - 0x05], -1, false));
            } else if (o == JA && next == VIRAMA && i + 1 < to && (s.charAt(i + 1) & 0x7F) == NYA) {
                i = consonant(s, i + 2, to, script <= GUJARATI ? "gy" : "gn", JA, out); // gyaan, gnana
            } else if (o >= KA && o <= HA) {
                String text;
                if (next == NUKTA) {
                    i++;
                    text = withNukta(o, script);
                } else {
                    text = plain(o, script, out);
                }
                i = consonant(s, i, to, text, o, out);
            } else if (script == MALAYALAM && o >= 0x7A) {
                int letter = CHILLU[o - 0x7A];
                out.add(new Sound(CONSONANTS[letter - KA], letter, false));
                if (next == VIRAMA) i++; // ൻ്റ, another spelling of ന്റ
            } else if (script == BENGALI && o == 0x4E) {
                out.add(new Sound("t", TA, false));
            } else if (script == BENGALI && (o == 0x70 || o == 0x71)) { // Assamese r and w
                i = consonant(s, i, to, o == 0x70 ? "r" : "v", o == 0x70 ? RA : VA, out);
            } else if (o >= 0x66 && o <= 0x6F) {
                out.add(new Sound(String.valueOf((char) ('0' + o - 0x66)), HA, false));
            }
            // Anything left (visarga, avagraha, addak, length marks) is not needed for a key.
        }
        return out;
    }

    /** Adds the consonant and whatever vowel follows it; returns the next position to read. */
    private static int consonant(String s, int i, int to, String text, int letter, List<Sound> out) {
        out.add(new Sound(text, letter, false));
        int o = i < to ? s.charAt(i) & 0x7F : -1;
        if (o == VIRAMA) return i + 1;
        if (o >= 0x3E && o < 0x3E + MATRAS.length) {
            out.add(new Sound(MATRAS[o - 0x3E], -1, false));
            return i + 1;
        }
        out.add(new Sound("a", -1, true));
        return i;
    }

    private static String withNukta(int o, int script) {
        if (o == JA) return "z";
        if (o == PHA) return "f";
        // ड़ is spelled "d" in Hindi and Punjabi titles (Dhadkan, Kudi) but "r" in Bengali (Bari).
        if (o == DDA || o == DDHA) return script == BENGALI ? "r" : "d";
        return CONSONANTS[o - KA];
    }

    private static String plain(int o, int script, List<Sound> before) {
        Sound last = before.isEmpty() ? null : before.get(before.size() - 1);
        int joinedTo = last == null ? -1 : last.letter;
        if (script == BENGALI && o == YA && joinedTo < 0) return "j";
        if (script == MALAYALAM) {
            if (o == NYA) return joinedTo == NYA ? "" : "nj";
            if (o == CA && joinedTo == NYA) last.text = "n";
            // "ente", "maattam": this letter is a t after n and when doubled.
            if (o == RRA && joinedTo == NA) return "t";
            if (o == RRA && joinedTo == RRA) return last.text = "t";
        }
        return CONSONANTS[o - KA];
    }

    private static void nasal(List<Sound> out, int sign, int next, int script) {
        boolean stop = next >= KA && next <= MA;
        String text;
        if (script == BENGALI && sign == ANUSVARA && !stop) {
            text = "ng";
        } else if (script <= GUJARATI) {
            text = next == HA ? "ng" : next >= PA && next <= MA || next == VA ? "m" : "n";
        } else {
            // In the south the sign is a full m unless a k, ch, t or d sound follows.
            text = next >= KA && next < PA ? "n" : "m";
        }
        out.add(new Sound(text, "m".equals(text) ? MA : NA, false));
    }

    /** Tamil writes k/g, t/d, p/b and ch/s/j alike; the neighbours decide which is heard. */
    private static void voiceTamil(List<Sound> sounds) {
        for (int i = 0; i < sounds.size(); i++) {
            Sound sound = sounds.get(i);
            int before = i > 0 ? sounds.get(i - 1).letter : -2;
            int after = i + 1 < sounds.size() ? sounds.get(i + 1).letter : -2;
            boolean doubled = before == sound.letter || after == sound.letter;
            boolean nasalBefore = before == NGA || before == NYA || before == NNA || before == NA
                    || before == NNNA || before == MA;
            boolean voiced = !doubled && (nasalBefore || before == -1 && after == -1);
            switch (sound.letter) {
                case KA: if (voiced) sound.text = "g"; break;
                case CA: sound.text = doubled ? "ch" : nasalBefore ? "j" : "s"; break;
                case TTA: if (voiced) sound.text = "d"; break;
                case TA: if (voiced) sound.text = "d"; break;
                case PA: if (voiced) sound.text = "b"; break;
                case NYA: if (before == -2) sound.text = "gn"; break;
                case RRA:
                    if (after == RRA) sound.text = "t";         // vetri
                    else if (before == NNNA) sound.text = "dr"; // indru
                    break;
                default: break;
            }
        }
    }

    /** "राम" is said "raam", but "मित्र" keeps its last vowel. */
    private static void dropFinalSchwa(List<Sound> sounds) {
        int last = sounds.size() - 1;
        if (last < 2 || !sounds.get(last).schwa) return;
        boolean earlierVowel = false;
        for (int i = 0; i < last - 1; i++) earlierVowel |= sounds.get(i).vowel();
        if (!earlierVowel) return;
        int letter = sounds.get(last - 1).letter;
        Sound before = sounds.get(last - 2);
        boolean liquid = letter == YA || letter == RA || letter == LA || letter == VA
                || letter == NA || letter == MA;
        if (!before.vowel() && liquid && before.letter != letter) return;
        if (letter == YA && before.text.equals("i")) return; // priya
        sounds.remove(last);
    }

    /** "रहमान" is said "rahman": a short a between vowel+consonant and consonant+vowel is silent. */
    private static void dropMiddleSchwas(List<Sound> sounds) {
        for (int i = sounds.size() - 3; i >= 2; i--) {
            if (sounds.get(i).schwa && !sounds.get(i - 1).vowel() && sounds.get(i - 2).vowel()
                    && !sounds.get(i + 1).vowel() && sounds.get(i + 2).vowel()) {
                sounds.remove(i);
            }
        }
    }
}
