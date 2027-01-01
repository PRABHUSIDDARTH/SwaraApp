package com.psthetech.swara.voice.match;

import androidx.annotation.NonNull;

import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.voice.intent.VoiceIntent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Finds the best song / artist / album for a play intent and grades its confidence. */
public final class LibraryVoiceMatcher {

    static final double HIGH_MIN = 0.85;
    static final double LEAD_MIN = 0.10;
    static final double RANK_MIN = 0.60;
    static final double CATEGORY_BONUS = 0.10;
    static final int MAX_RANKED = 4;
    static final double EXACT_TITLE_BONUS = 0.01;
    static final int JOINED_MIN_LEN = 5;
    /** Keeps a match that needed Tamil's merged letters just behind one that did not. */
    static final double MERGED_PENALTY = 0.02;
    private static final double EPS = 1e-9;
    // Together these stay below HIGH_MIN: 0.6 + 5 * 0.03 + 0.09.
    private static final int SOUNDS_MIN_LEN = 3, SOUNDS_NEAR_LEN = 4;
    private static final double SOUNDS_LETTER = 0.03, SOUNDS_VOWELS = 0.09, SOUNDS_OFF = 0.3, SOUNDS_MAX_OFF = 0.17;

    /** What people call an artist, mapped to words that appear in the tag. */
    private static final java.util.Map<String, String> NICKNAMES = new java.util.HashMap<>();
    static {
        nickname("rahman", "arr", "a r r", "isai puyal", "isaipuyal", "இசைப்புயல்", "இசை புயல்");
        nickname("ilaiyaraaja", "raja sir", "isaignani", "isai gnani", "maestro", "இசைஞானி", "இசை ஞானி");
        nickname("balasubrahmanyam", "spb", "s p b");
        nickname("devi sri prasad", "dsp", "d s p", "rockstar dsp");
        nickname("prakash kumar", "gvp", "g v p", "gv", "g v");
        nickname("harris jayaraj", "harris");
        nickname("yuvan shankar raja", "u1", "yuvan");
        nickname("santhosh narayanan", "sana", "santhosh");
    }

    private static void nickname(String name, String... spoken) {
        for (String s : spoken) NICKNAMES.put(s, name);
    }

    private LibraryVoiceMatcher() {}

    @NonNull
    public static MatchResult match(VoiceIntent intent, LibraryIndex index) {
        if (intent == null || index == null) return MatchResult.none();
        VoiceIntent.Type type = intent.getType();
        if (type != VoiceIntent.Type.PLAY_ANY && type != VoiceIntent.Type.PLAY_ARTIST
                && type != VoiceIntent.Type.PLAY_ALBUM && type != VoiceIntent.Type.PLAY_PLAYLIST) {
            return MatchResult.none();
        }
        String rawNorm = com.psthetech.swara.voice.intent.IntentParser.normalize(intent.getQuery());
        if (rawNorm.isEmpty()) return MatchResult.none();
        String qKey = PhoneticKey.of(rawNorm);
        String[] qTokens = qKey.split(" ");

        List<Candidate> scored;
        String nickname = NICKNAMES.get(rawNorm);
        if (nickname != null) {
            MatchResult byName = match(new VoiceIntent(type, nickname, intent.isArtistThenAlbum()), index);
            if (!byName.ranked.isEmpty()) return byName;
        }
        if (type == VoiceIntent.Type.PLAY_ARTIST) {
            // Artist first; only fall back to albums when no artist is a plausible match.
            scored = rank(index, qKey, qTokens, rawNorm, MatchKind.ARTIST, true);
            if (intent.isArtistThenAlbum() && (scored.isEmpty() || scored.get(0).score < HIGH_MIN)) {
                // "play workout songs": a playlist by just that name beats an artist somewhat like it.
                List<Candidate> lists = rank(index, qKey, qTokens, rawNorm, MatchKind.PLAYLIST, false);
                if (!lists.isEmpty() && lists.get(0).score >= HIGH_MIN) scored = lists;
            }
            if (intent.isArtistThenAlbum() && (scored.isEmpty() || scored.get(0).score < RANK_MIN)) {
                scored = rank(index, qKey, qTokens, rawNorm, MatchKind.ALBUM, true);
                // "pyaar ka gaana" reads like an artist's song but may be a title: take a sure one.
                if (scored.isEmpty() || scored.get(0).score < RANK_MIN) {
                    scored = rank(index, qKey, qTokens, rawNorm, MatchKind.SONG, false);
                    if (!scored.isEmpty() && scored.get(0).score < HIGH_MIN) return MatchResult.none();
                }
            }
        } else if (type == VoiceIntent.Type.PLAY_PLAYLIST) {
            scored = rank(index, qKey, qTokens, rawNorm, MatchKind.PLAYLIST, true);
        } else if (type == VoiceIntent.Type.PLAY_ALBUM) {
            scored = rank(index, qKey, qTokens, rawNorm, MatchKind.ALBUM, true);
        } else {
            scored = withoutSingles(rank(index, qKey, qTokens, rawNorm, null, false));
        }
        if (scored.isEmpty() || scored.get(0).score < RANK_MIN) return MatchResult.none();

        double top = scored.get(0).score;
        double second = scored.size() > 1 ? scored.get(1).score : 0.0;
        Confidence c;
        if (top >= HIGH_MIN) {
            // Exact-title bonus may break a near-tie only when no other candidate is also an exact match.
            boolean exactWin = top > 1.0 + EPS && second <= 1.0 + EPS && top - second >= EXACT_TITLE_BONUS - EPS;
            c = (exactWin || top - second >= LEAD_MIN - EPS) ? Confidence.HIGH : Confidence.AMBIGUOUS;
        } else {
            c = Confidence.MEDIUM;
        }
        List<Candidate> ranked = new ArrayList<>();
        for (Candidate cand : scored) {
            if (cand.score < RANK_MIN || ranked.size() >= MAX_RANKED) break;
            ranked.add(cand);
        }
        return new MatchResult(c, ranked);
    }

    /** A single is tagged as a song and as an album of one; asking which is meant helps nobody. */
    private static List<Candidate> withoutSingles(List<Candidate> scored) {
        java.util.Set<Song> songs = new java.util.HashSet<>();
        for (Candidate c : scored) if (c.kind == MatchKind.SONG && c.score >= HIGH_MIN) songs.add(c.songs.get(0));
        scored.removeIf(c -> c.kind == MatchKind.ALBUM && c.songs.size() == 1 && songs.contains(c.songs.get(0)));
        return scored;
    }

    /**
     * For a name that was not recognised well: entries whose consonants agree, or nearly do when the
     * name is long. Never better than {@link Confidence#MEDIUM}, so it is asked about, not played.
     */
    @NonNull
    public static MatchResult soundsLike(VoiceIntent intent, LibraryIndex index) {
        String said = PhoneticKey.consonants(intent.getQuery());
        if (said.replace("a", "").length() < SOUNDS_MIN_LEN) return MatchResult.none();
        String key = PhoneticKey.joined(PhoneticKey.of(intent.getQuery()));
        MatchKind only = intent.getType() == VoiceIntent.Type.PLAY_ALBUM ? MatchKind.ALBUM
                : intent.getType() == VoiceIntent.Type.PLAY_PLAYLIST ? MatchKind.PLAYLIST : null;
        List<Candidate> found = new ArrayList<>();
        for (LibraryIndex.Entry e : index.entries()) {
            if (only != null && e.kind != only) continue;
            double score = 0;
            for (String name : e.sounds()) {
                int letters = name.replace("a", "").length();
                if (letters < SOUNDS_MIN_LEN || name.charAt(0) != said.charAt(0)) continue;
                double off = mishearing(said, name) / Math.max(said.length(), name.length());
                if (off > 0 && letters < SOUNDS_NEAR_LEN || off > SOUNDS_MAX_OFF) continue;
                score = Math.max(score, RANK_MIN + SOUNDS_LETTER * Math.min(letters, 5) - SOUNDS_OFF * off);
            }
            if (score == 0) continue;
            score += SOUNDS_VOWELS * similarity(key, PhoneticKey.joined(PhoneticKey.of(e.shown)));
            found.add(new Candidate(e.kind, e.key, e.shown, e.detail, score, e.songs));
        }
        if (found.isEmpty()) return MatchResult.none();
        Collections.sort(found, (a, b) -> Double.compare(b.score, a.score));
        return new MatchResult(Confidence.MEDIUM, found.subList(0, Math.min(MAX_RANKED, found.size())));
    }

    /**
     * Edit distance between two {@link PhoneticKey#consonants}, where what English listeners really
     * mix up costs less: "article on" and "or the column" for Aadukalam, "pond valley" for Pon Vizhi.
     */
    private static double mishearing(String said, String name) {
        int n = said.length(), m = name.length();
        double[][] d = new double[n + 1][m + 1];
        for (int i = 1; i <= n; i++) d[i][0] = d[i - 1][0] + slip(said, i - 1);
        for (int j = 1; j <= m; j++) d[0][j] = d[0][j - 1] + slip(name, j - 1);
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                char a = said.charAt(i - 1), b = name.charAt(j - 1);
                double swap = a == b ? 0 : isPair(a, b, 'm', 'n') ? 0.3 : isPair(a, b, 'l', 'r') ? 0.5
                        : isPair(a, b, 'p', 'v') ? 0.5 : 1;
                d[i][j] = Math.min(d[i - 1][j - 1] + swap,
                        Math.min(d[i - 1][j] + slip(said, i - 1), d[i][j - 1] + slip(name, j - 1)));
            }
        }
        return d[n][m];
    }

    private static boolean isPair(char a, char b, char x, char y) {
        return a == x && b == y || a == y && b == x;
    }

    /** What it costs for one side to have this consonant and the other not. */
    private static double slip(String s, int i) {
        char c = s.charAt(i);
        if (c == 'r') return 0.4;                                      // "ar" for a long a
        if (c == 't' && i > 0 && s.charAt(i - 1) == 'n') return 0.4;   // "pond" for "pon"
        return c == 'k' ? 0.7 : 1;                                     // a soft g is easily missed
    }

    private static boolean firstLetterMatches(String qKey, LibraryIndex.Entry e) {
        String qj = PhoneticKey.joined(qKey);
        if (qj.isEmpty()) return false;
        if (startsSame(qj, String.join(" ", e.tokens))) return true;
        for (List<String> vt : e.variantTokens) {
            if (startsSame(qj, String.join(" ", vt))) return true;
        }
        return false;
    }

    private static boolean startsSame(String qj, String key) {
        String cj = PhoneticKey.joined(key);
        return !cj.isEmpty() && cj.charAt(0) == qj.charAt(0);
    }

    private static List<Candidate> rank(LibraryIndex index, String qKey, String[] qTokens, String rawNorm,
                                         MatchKind only, boolean bonus) {
        List<Candidate> scored = new ArrayList<>();
        boolean nativeQuery = IndicLatin.containsIndic(rawNorm), tamil = IndicLatin.containsTamil(rawNorm);
        String mergedKey = PhoneticKey.merged(qKey);
        String[] mergedTokens = mergedKey.split(" ");
        for (LibraryIndex.Entry e : index.entries()) {
            if (only != null && e.kind != only) continue;
            // Across scripts the spelling can never be equal, so the same sound counts as exact.
            boolean exact = rawNorm.equals(e.normalizedName) || rawNorm.equals(e.spokenName)
                    || !qKey.isEmpty() && qKey.equals(e.fullKey) && (nativeQuery || IndicLatin.containsIndic(e.normalizedName));
            double score = exact ? 1.0 : qKey.isEmpty() ? 0.0 : score(qKey, qTokens, e);
            boolean sameStart = false;
            if (!exact && !qKey.isEmpty() && (tamil || e.tamil)) {
                LibraryIndex.Entry merged = e.merged();
                score = Math.max(score, score(mergedKey, mergedTokens, merged) - MERGED_PENALTY);
                sameStart = firstLetterMatches(mergedKey, merged);
            }
            if (score <= 0) continue;
            if (bonus) score = Math.min(1.0, score + CATEGORY_BONUS);
            if (score < HIGH_MIN && !sameStart && !firstLetterMatches(qKey, e)) score = Math.min(score, RANK_MIN - 0.01);
            if (exact) score += EXACT_TITLE_BONUS;
            scored.add(new Candidate(e.kind, e.key, e.shown, e.detail, score, e.songs));
        }
        Collections.sort(scored, (a, b) -> {
            if (Math.abs(a.score - b.score) > EPS) return Double.compare(b.score, a.score);
            return Integer.compare(tieOrder(a.kind), tieOrder(b.kind));
        });
        return scored;
    }

    /** SONG > ALBUM > ARTIST, used only on equal scores (artist first for explicit artist intents is moot: one kind). */
    private static int tieOrder(MatchKind k) {
        switch (k) {
            case SONG: return 0;
            case ALBUM: return 1;
            default: return 2;
        }
    }

    private static double score(String qKey, String[] qTokens, LibraryIndex.Entry e) {
        double best = scoreTokens(qKey, qTokens, e, e.tokens);
        for (List<String> vt : e.variantTokens) {
            best = Math.max(best, scoreTokens(qKey, qTokens, e, vt));
        }
        return best;
    }

    private static double scoreTokens(String qKey, String[] qTokens, LibraryIndex.Entry e,
                                      List<String> tokens) {
        String fullKey = String.join(" ", tokens);
        if (fullKey.isEmpty()) return 0;
        if (e.kind == MatchKind.ARTIST) {
            // Query-side initials: drop single letters ("a r") and the entry's own initials.
            List<String> kept = new ArrayList<>();
            for (String q : qTokens) {
                if (q.length() == 1) continue;
                if (!e.initials.contains(q)) kept.add(q);
            }
            if (kept.isEmpty()) return 0;
            qTokens = kept.toArray(new String[0]);
            qKey = String.join(" ", kept);
        }
        double sim = similarity(qKey, fullKey);
        double best = Math.max(sim, coverage(qTokens, tokens));
        String qj = PhoneticKey.joined(qKey), cj = PhoneticKey.joined(fullKey);
        if (qTokens.length != tokens.size() && qj.length() >= JOINED_MIN_LEN && cj.length() >= JOINED_MIN_LEN) {
            best = Math.max(best, similarity(qj, cj));
        }
        return best;
    }

    private static double coverage(String[] qTokens, List<String> cTokens) {
        if (cTokens.isEmpty()) return 0;
        for (String q : qTokens) {
            boolean used = false;
            for (String c : cTokens) {
                if (lev(q, c) <= 1) { used = true; break; }
            }
            if (!used) return 0;
        }
        int covered = 0;
        for (String c : cTokens) {
            for (String q : qTokens) {
                if (lev(q, c) <= 1) { covered++; break; }
            }
        }
        return (double) covered / cTokens.size();
    }

    private static double similarity(String a, String b) {
        int max = Math.max(a.length(), b.length());
        if (max == 0) return 0;
        return 1.0 - (double) lev(a, b) / max;
    }

    public static int levenshtein(String a, String b) { return lev(a, b); }

    static int lev(String a, String b) {
        int n = a.length(), m = b.length();
        if (n == 0) return m;
        if (m == 0) return n;
        int[] prev = new int[m + 1], cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            for (int j = 1; j <= m; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[m];
    }
}
