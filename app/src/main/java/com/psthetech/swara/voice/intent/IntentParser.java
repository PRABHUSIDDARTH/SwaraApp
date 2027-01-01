package com.psthetech.swara.voice.intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.psthetech.swara.voice.intent.VoiceIntent.Type;
import com.psthetech.swara.voice.match.IndicLatin;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Rule-based parser turning a speech transcript into a {@link VoiceIntent}. */
public final class IntentParser {
    /** Fillers before the command verb only. */
    private static final Pattern LEAD_FILLERS = Pattern.compile("^(?:(?:can you|could you|please|the|some|me) )+");
    /** Fillers directly after "play" only; never inside the query. */
    private static final Pattern PLAY_FILLERS = Pattern.compile("^(?:(?:please|some|me) )+");
    private static final Pattern LEAD_PLAY = Pattern.compile("^play ");
    /** Moonshine often hears "play" as one of these; only honoured when a query follows. */
    private static final Pattern MISHEARD_PLAY = Pattern.compile("^(?:player|played|plays|pray|flay) (?=.)");
    private static final Pattern PAUSE = Pattern.compile("^(?:pause|stop)(?: the)?(?: music| song)?(?: please)?$");
    private static final Pattern RESUME = Pattern.compile("^(?:resume|play|continue)$");
    private static final Pattern NEXT = Pattern.compile("^(?:play )?(?:the )?(?:next|skip)(?: song| one| this| this song)?$");
    private static final Pattern PREVIOUS = Pattern.compile("^(?:play )?(?:the )?(?:previous|go back)(?: song)?$");
    private static final Pattern BY = Pattern.compile("^(?:play )?songs by (.+)$");
    private static final Pattern ALBUM = Pattern.compile("^(.+) (?:movie|film|padam|album)(?: songs)?$");
    /** "play my gym playlist", "play the playlist called gym", "play playlist gym", "play my playlist". */
    private static final Pattern LIST = Pattern.compile(
            "^(?:play )?(?:(?:the|my|d) )?(.+?) (?:playlist|play list)(?: songs)?$");
    private static final Pattern LIST_NAMED = Pattern.compile(
            "^(?:play )?(?:(?:the|my|a) )?(?:playlist|play list)(?: (?:called|named))? (.+)$");
    private static final Pattern LIST_ANY = Pattern.compile("^play (?:(?:the|my|a) )?(?:playlists?|play list)$");
    private static final Pattern FAVOURITES = Pattern.compile("^play (?:all )?(?:(?:the|my) )?"
            + "(?:favou?rites?|liked)(?: (?:songs?|tracks?|music|playlist|play list))?$");
    private static final Pattern PLAY_SONGS = Pattern.compile("^play (.+) songs$");
    private static final Pattern PLAY = Pattern.compile("^play (.+)$");

    /** Names a song outright, so a title that is also a command ("Next") can be asked for. */
    private static final Pattern NAMED_SONG = Pattern.compile(
            "^play (?:(?:(?:the|a) )?(?:song|track) (?:called|named)|the (?:song|track)) (.+)$");

    private IntentParser() {}

    /**
     * Indian-language wording in native or Latin script, where the verb comes last: "X paatu
     * podu", "X के गाने चलाओ". Null when the phrase has none.
     */
    @Nullable
    private static VoiceIntent parseIndic(String s) {
        String[] raw = VoiceLexicon.split(s);
        String[] w = VoiceLexicon.split(VoiceLexicon.fold(s));
        boolean nativeScript = IndicLatin.containsIndic(s);
        int from = 0, to = w.length;
        if (nativeScript) {
            for (int k; (k = VoiceLexicon.opens(VoiceLexicon.PLEASE, w, from, to)) > 0; ) from += k;
        }
        for (int k; (k = VoiceLexicon.closes(VoiceLexicon.PLEASE, w, from + 1, to)) > 0; ) to -= k;
        if (from >= to) return null;

        // "play pannu", "चलाओ": a verb and nothing else.
        if (VoiceLexicon.is(VoiceLexicon.PLAY_VERB, w, from, to)
                || VoiceLexicon.is(VoiceLexicon.RESUME, w, from, to)) return new VoiceIntent(Type.RESUME, "");
        int play = VoiceLexicon.opens(VoiceLexicon.PLAY_LOAN, w, from, to);
        if (play > 0) {
            // "play X" keeps the whole title; Latin text goes on to the English rules.
            return nativeScript ? playNative(raw, w, from + play, to) : null;
        }
        int song = songAtStart(w, from, to);
        if (VoiceLexicon.is(VoiceLexicon.PAUSE, w, from, to)
                || VoiceLexicon.is(VoiceLexicon.PAUSE, w, from + song, to)) return new VoiceIntent(Type.PAUSE, "");

        int verb = VoiceLexicon.closes(VoiceLexicon.PLAY_VERB, w, from, to);
        if (verb == 0 && nativeScript && w[to - 1].equals("play")) verb = 1;
        to -= verb;
        if (verb > 0 && songAtEnd(w, from, to) == to - from) return new VoiceIntent(Type.RESUME, "");
        VoiceIntent skip = skip(w, from, to, nativeScript, verb > 0);
        if (skip != null) return skip;
        VoiceIntent collection = collection(raw, w, from, to, nativeScript, verb > 0);
        if (collection != null || verb == 0) return collection;
        return new VoiceIntent(Type.PLAY_ANY,
                VoiceLexicon.join(raw, from, to - songAtEnd(w, from, to)), false);
    }

    /** What follows a leading "play" when something in the phrase is in a native script. */
    private static VoiceIntent playNative(String[] raw, String[] w, int from, int to) {
        if (to - from > 2 && w[from].equals("songs") && w[from + 1].equals("by")) return null;
        while (from < to - 1 && (w[from].equals("some") || w[from].equals("me") || w[from].equals("please"))) from++;
        VoiceIntent skip = skip(w, from, to, true, false);
        if (skip != null) return skip;
        VoiceIntent collection = collection(raw, w, from, to, true, true);
        return collection != null ? collection
                : new VoiceIntent(Type.PLAY_ANY, VoiceLexicon.join(raw, from, to), false);
    }

    /** "next song" and "previous song", or null. */
    @Nullable
    private static VoiceIntent skip(String[] w, int from, int to, boolean nativeScript, boolean verb) {
        int song = songAtEnd(w, from, to);
        // In Latin script a lone "agla" may well be a name, so the word for "song" is needed.
        if (song == 0 && !nativeScript) return null;
        if (VoiceLexicon.is(VoiceLexicon.NEXT, w, from, to - song)) return new VoiceIntent(Type.NEXT, "");
        if (VoiceLexicon.is(VoiceLexicon.PREVIOUS, w, from, to - song)) return new VoiceIntent(Type.PREVIOUS, "");
        if (verb) return null; // could be the song "Next"
        if (VoiceLexicon.is(VoiceLexicon.NEXT_LOAN, w, from, to - song)) return new VoiceIntent(Type.NEXT, "");
        if (VoiceLexicon.is(VoiceLexicon.PREVIOUS_LOAN, w, from, to - song)) return new VoiceIntent(Type.PREVIOUS, "");
        return null;
    }

    /** "X movie songs", "X's songs", "the song called X"; null when the phrase is just a title. */
    @Nullable
    private static VoiceIntent collection(String[] raw, String[] w, int from, int to,
                                          boolean nativeScript, boolean verb) {
        boolean songs = w[to - 1].equals("songs");
        // Plain "songs" is English, so in Latin it only counts with an Indic verb: "anirudh songs podu".
        if (songs && !nativeScript && !verb) return null;
        int song = songAtEnd(w, from, to);
        int end = to - song;
        if (song > 0) {
            int called = VoiceLexicon.closes(VoiceLexicon.CALLED, w, from, end);
            if (called > 0 && end - called > from) {
                return new VoiceIntent(Type.PLAY_ANY, VoiceLexicon.join(raw, from, end - called), false);
            }
        }
        int list = VoiceLexicon.closes(VoiceLexicon.PLAYLIST, w, from + 1, end);
        if (list > 0) return new VoiceIntent(Type.PLAY_PLAYLIST, VoiceLexicon.join(raw, from, end - list), false);
        int of = song > 0 ? VoiceLexicon.closes(VoiceLexicon.OF, w, from + 1, end) : 0;
        int movie = VoiceLexicon.closes(VoiceLexicon.MOVIE, w, from + 1, end - of);
        if (movie > 0) {
            return new VoiceIntent(Type.PLAY_ALBUM, VoiceLexicon.join(raw, from, end - of - movie), false);
        }
        if (song == 0 || end == from) return null;
        if (of > 0) return new VoiceIntent(Type.PLAY_ARTIST, VoiceLexicon.join(raw, from, end - of), true);
        String owner = VoiceLexicon.withoutOfEnding(raw[end - 1]);
        if (owner != null) {
            String before = VoiceLexicon.join(raw, from, end - 1);
            return new VoiceIntent(Type.PLAY_ARTIST, before.isEmpty() ? owner : before + " " + owner, true);
        }
        // A plural means the artist: "arijit singh gaane".
        return songs || VoiceLexicon.is(VoiceLexicon.SONGS, w, end, to)
                ? new VoiceIntent(Type.PLAY_ARTIST, VoiceLexicon.join(raw, from, end), true) : null;
    }

    private static int songAtStart(String[] w, int from, int to) {
        return Math.max(VoiceLexicon.opens(VoiceLexicon.SONG, w, from, to),
                Math.max(VoiceLexicon.opens(VoiceLexicon.SONGS, w, from, to),
                        Math.max(VoiceLexicon.opens(VoiceLexicon.MUSIC, w, from, to), w[from].equals("songs") ? 1 : 0)));
    }

    private static int songAtEnd(String[] w, int from, int to) {
        if (from >= to) return 0;
        return Math.max(VoiceLexicon.closes(VoiceLexicon.SONG, w, from, to),
                Math.max(VoiceLexicon.closes(VoiceLexicon.SONGS, w, from, to),
                        Math.max(VoiceLexicon.closes(VoiceLexicon.MUSIC, w, from, to),
                                w[to - 1].equals("songs") ? 1 : 0)));
    }

    public static VoiceIntent parse(String transcript) {
        return parseCommand(withoutWake(normalize(transcript)));
    }

    private static VoiceIntent parseCommand(String s) {
        s = LEAD_FILLERS.matcher(s).replaceFirst("");
        if (s.isEmpty()) return new VoiceIntent(Type.UNKNOWN, "");
        s = MISHEARD_PLAY.matcher(s).replaceFirst("play ");

        VoiceIntent indic = parseIndic(s);
        if (indic != null) return indic;

        if (PAUSE.matcher(s).matches()) return new VoiceIntent(Type.PAUSE, "");
        if (RESUME.matcher(s).matches()) return new VoiceIntent(Type.RESUME, "");
        if (NEXT.matcher(s).matches()) return new VoiceIntent(Type.NEXT, "");
        if (PREVIOUS.matcher(s).matches()) return new VoiceIntent(Type.PREVIOUS, "");

        Matcher m = NAMED_SONG.matcher(s);
        if (m.matches()) return new VoiceIntent(Type.PLAY_ANY, m.group(1), false);
        m = BY.matcher(s);
        if (m.matches()) return new VoiceIntent(Type.PLAY_ARTIST, m.group(1), false);
        if (LIST_ANY.matcher(s).matches()) return new VoiceIntent(Type.PLAY_PLAYLIST, "", false);
        if (FAVOURITES.matcher(s).matches()) return new VoiceIntent(Type.PLAY_PLAYLIST, "favourites", false);
        m = LIST_NAMED.matcher(s);
        if (m.matches()) return new VoiceIntent(Type.PLAY_PLAYLIST, m.group(1), false);
        m = LIST.matcher(s);
        if (m.matches() && !m.group(1).equals("play")) return new VoiceIntent(Type.PLAY_PLAYLIST, m.group(1), false);
        m = ALBUM.matcher(s);
        if (m.matches()) {
            String q = LEAD_PLAY.matcher(m.group(1)).replaceFirst("");
            if (!q.isEmpty() && !q.equals("play")) return new VoiceIntent(Type.PLAY_ALBUM, q, false);
        }
        m = PLAY_SONGS.matcher(s);
        if (m.matches()) return new VoiceIntent(Type.PLAY_ARTIST, stripPlayFillers(m.group(1)), true);
        m = PLAY.matcher(s);
        if (m.matches()) return new VoiceIntent(Type.PLAY_ANY, stripPlayFillers(m.group(1)), false);
        return new VoiceIntent(Type.UNKNOWN, "");
    }

    /** NEXT or PREVIOUS when the whole phrase is a borrowed word for it, else null. */
    @Nullable
    public static Type borrowedSkip(@NonNull String query) {
        String[] w = VoiceLexicon.split(VoiceLexicon.fold(normalize(query)));
        if (VoiceLexicon.is(VoiceLexicon.NEXT_LOAN, w, 0, w.length)) return Type.NEXT;
        return VoiceLexicon.is(VoiceLexicon.PREVIOUS_LOAN, w, 0, w.length) ? Type.PREVIOUS : null;
    }

    /** Normalized transcript with the wake phrase and leading fillers removed. */
    public static String stripLeading(String transcript) {
        return LEAD_FILLERS.matcher(withoutWake(normalize(transcript))).replaceFirst("");
    }

    private static String withoutWake(String s) {
        String[] w = VoiceLexicon.split(VoiceLexicon.fold(s));
        if (w.length == 0) return s;
        // "a sarah ..." is ordinary English; only a real greeting lets a misheard name through.
        // "ok" counts only here: the user has already tapped the mic, so it cannot wake anything.
        if (w[0].equals("ok") || w[0].equals("okay")) w[0] = "hey";
        boolean greeting = w[0].equals("hey") || w[0].equals("hi");
        int k = VoiceLexicon.wakeEnd(w, 0, greeting ? VoiceLexicon.Name.ANY : VoiceLexicon.Name.LIKELY);
        if (k == 0) return s;
        String rest = VoiceLexicon.join(VoiceLexicon.split(s), k, w.length);
        // "हे स्वर की देवी" is a hymn, not a call: the word for a note needs a command after it.
        boolean hymn = VoiceLexicon.isNote(w[k - 1]) && !rest.isEmpty()
                && parseCommand(rest).getType() == Type.UNKNOWN;
        return hymn ? s : rest;
    }

    private static String stripPlayFillers(String q) {
        String r = PLAY_FILLERS.matcher(q).replaceFirst("");
        return r.isEmpty() ? q : r;
    }

    public static String normalize(String in) {
        return VoiceLexicon.clean(in);
    }
}
