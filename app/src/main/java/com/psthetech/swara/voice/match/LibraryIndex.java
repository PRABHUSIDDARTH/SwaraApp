package com.psthetech.swara.voice.match;

import androidx.annotation.NonNull;

import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.util.ArtistAliasResolver;
import com.psthetech.swara.util.ArtistIdentityHelper;
import com.psthetech.swara.util.ArtistNameTokens;
import com.psthetech.swara.util.MetadataNormalization;
import com.psthetech.swara.util.TagNoise;
import com.psthetech.swara.voice.intent.IntentParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Phonetic keys for every song, artist and album, computed once per library. */
public final class LibraryIndex {

    /** One indexable entity. Tokens exclude single letters / artist initials. */
    static final class Entry {
        final MatchKind kind;
        final String key;
        final String display;
        /** The name without tag noise, to show and to say. */
        final String shown;
        final String detail;
        final String normalizedName;
        final String spokenName;
        final String fullKey;
        final List<String> tokens;
        final List<Song> songs;
        /** Artist initials (e.g. "a", "r", "ar") that queries may omit or spell either way. */
        final Set<String> initials;
        /** Merged artists only: token lists of each credit spelling, so "Anirudh" fully matches. */
        List<List<String>> variantTokens = Collections.emptyList();
        /** Written in Tamil script, whose letters leave k/g, t/d and p/b open. */
        final boolean tamil;
        private Entry merged;
        private String[] sounds;

        Entry(MatchKind kind, String key, String display, String detail,
              List<String> tokens, List<Song> songs, Set<String> initials) {
            this.kind = kind;
            this.key = key;
            this.display = display;
            this.detail = detail;
            this.normalizedName = IntentParser.normalize(
                    kind == MatchKind.ALBUM ? TagNoise.stripAlbumNoise(display) : display);
            this.spokenName = kind == MatchKind.ARTIST || kind == MatchKind.PLAYLIST ? normalizedName
                    : IntentParser.normalize(TagNoise.spokenName(display));
            this.shown = kind == MatchKind.ARTIST || kind == MatchKind.PLAYLIST || display == null ? display : TagNoise.spokenName(display);
            this.tokens = tokens;
            this.fullKey = String.join(" ", tokens);
            this.songs = songs;
            this.initials = initials;
            this.tamil = display != null && IndicLatin.containsTamil(display);
        }

        /** {@link PhoneticKey#consonants} of the name with and without tag noise. Built on first use. */
        String[] sounds() {
            String[] s = sounds;
            if (s == null) {
                String all = PhoneticKey.consonants(display);
                String spoken = PhoneticKey.consonants(TagNoise.spokenName(display));
                sounds = s = all.equals(spoken) ? new String[] {all} : new String[] {spoken, all};
            }
            return s;
        }

        /** This entry with {@link PhoneticKey#merged} keys. Built on the first Tamil comparison. */
        Entry merged() {
            Entry m = merged;
            if (m == null) {
                m = new Entry(kind, key, display, detail, mergedKeys(tokens), songs, initials);
                List<List<String>> variants = new ArrayList<>();
                for (List<String> v : variantTokens) variants.add(mergedKeys(v));
                m.variantTokens = variants;
                merged = m;
            }
            return m;
        }

        private static List<String> mergedKeys(List<String> keys) {
            List<String> out = new ArrayList<>(keys.size());
            for (String k : keys) out.add(PhoneticKey.merged(k));
            return out;
        }
    }


    private final List<Entry> entries;

    private LibraryIndex(List<Entry> entries) {
        this.entries = entries;
    }

    /** A playlist, or anything else with a name and songs in order. */
    public static final class SongList {
        final String key;
        final List<String> names;
        final String detail;
        final List<Song> songs;

        /** @param names what it may be called, the name to show first. */
        public SongList(@NonNull String key, @NonNull List<String> names, @NonNull String detail,
                        @NonNull List<Song> songs) {
            this.key = key;
            this.names = names;
            this.detail = detail;
            this.songs = songs;
        }
    }

    /** This library with these playlists as well. */
    @NonNull
    public LibraryIndex withLists(@NonNull List<SongList> lists) {
        List<Entry> all = new ArrayList<>(entries);
        for (SongList l : lists) {
            String name = l.names.get(0);
            Entry e = new Entry(MatchKind.PLAYLIST, l.key, name, l.detail, tokensOf(name), l.songs, Collections.emptySet());
            List<List<String>> others = new ArrayList<>();
            for (String other : l.names.subList(1, l.names.size())) others.add(tokensOf(other));
            e.variantTokens = others;
            all.add(e);
        }
        return new LibraryIndex(all);
    }

    /** The playlists there are, for when nobody says which. */
    @NonNull
    public List<Candidate> lists() {
        List<Candidate> out = new ArrayList<>();
        for (Entry e : entries) {
            if (e.kind == MatchKind.PLAYLIST && !e.songs.isEmpty()) {
                out.add(new Candidate(e.kind, e.key, e.display, e.detail, 1, e.songs));
            }
        }
        return out;
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    List<Entry> entries() {
        return entries;
    }

    /** Significant (multi-letter) phonetic tokens of a phrase. */
    @NonNull
    static List<String> tokensOf(String phrase) {
        String key = PhoneticKey.of(phrase);
        List<String> out = new ArrayList<>();
        if (key.isEmpty()) return out;
        for (String t : key.split(" ")) {
            if (t.length() > 1) out.add(t);
        }
        return out;
    }

    @NonNull
    public static LibraryIndex build(List<Song> library) {
        return build(library, ArtistAliasResolver.identity());
    }

    @NonNull
    public static LibraryIndex build(List<Song> library, @NonNull ArtistAliasResolver resolver) {
        List<Entry> entries = new ArrayList<>();
        if (library == null) return new LibraryIndex(entries);

        Map<Long, List<Song>> albums = new LinkedHashMap<>();
        // Artists group by the letters of the canonical key, so "A.R." / "A. R." / "AR" collapse.
        Map<String, List<Song>> artistSongs = new LinkedHashMap<>();
        Map<String, Map<Long, Song>> artistDedup = new HashMap<>();
        Map<String, Map<String, Integer>> artistVariants = new HashMap<>();
        Map<String, String> mergedGroups = new HashMap<>();   // group key -> resolved artist key

        for (Song s : library) {
            if (s == null) continue;
            List<String> t = tokensOf(s.getTitle());
            entries.add(named(new Entry(MatchKind.SONG, String.valueOf(s.getId()), s.getTitle(),
                    s.getArtist() + (s.getAlbum() == null || s.getAlbum().isEmpty() ? "" : " · " + s.getAlbum()),
                    t, Collections.singletonList(s), Collections.emptySet())));

            if (s.getAlbumId() > 0 && !MetadataNormalization.isMissingAlbum(s.getAlbum())) {
                albums.computeIfAbsent(s.getAlbumId(), k -> new ArrayList<>()).add(s);
            }

            for (String name : ArtistIdentityHelper.extractArtists(s.getArtist())) {
                String canon = ArtistIdentityHelper.getCanonicalKey(name);
                if (canon.equals("unknown artist")) continue;
                String rk = resolver.resolve(canon);
                // Merged credits group by the resolved key; unmerged ones keep the token key.
                String gk = groupKey(name);
                if (!rk.equals(canon)) {
                    String target = resolver.displayName(rk);
                    gk = groupKey(target.equals(rk) ? rk : target);
                    mergedGroups.put(gk, rk);
                }
                Map<Long, Song> dedup = artistDedup.computeIfAbsent(gk, k -> new LinkedHashMap<>());
                if (dedup.putIfAbsent(s.getId(), s) == null) {
                    artistSongs.computeIfAbsent(gk, k -> new ArrayList<>()).add(s);
                }
                artistVariants.computeIfAbsent(gk, k -> new LinkedHashMap<>()).merge(name, 1, Integer::sum);
            }
        }

        for (Map.Entry<Long, List<Song>> e : albums.entrySet()) {
            List<Song> songs = e.getValue();
            String name = songs.get(0).getAlbum();
            List<String> tokens = tokensOf(TagNoise.stripAlbumNoise(name));
            entries.add(named(new Entry(MatchKind.ALBUM, String.valueOf(e.getKey()), name,
                    albumDetail(songs), tokens, songs, Collections.emptySet())));
        }

        for (Map.Entry<String, List<Song>> e : artistSongs.entrySet()) {
            Map<String, Integer> variants = artistVariants.get(e.getKey());
            String display = mostFrequent(variants);
            String mergedKey = mergedGroups.get(e.getKey());
            if (mergedKey != null) {
                String d = resolver.displayName(mergedKey);
                if (!d.equals(mergedKey)) display = d;
            }
            Set<String> initials = new LinkedHashSet<>();
            List<String> tokens = artistTokens(variants.keySet(), initials);
            Entry entry = new Entry(MatchKind.ARTIST, e.getKey(), display,
                    e.getValue().size() + " songs", tokens, e.getValue(), initials);
            if (mergedKey != null) {
                List<List<String>> vts = new ArrayList<>();
                for (String v : variants.keySet()) {
                    List<String> vt = artistTokens(Collections.singleton(v), new LinkedHashSet<>());
                    if (!vt.isEmpty()) vts.add(vt);
                }
                entry.variantTokens = vts;
            }
            entries.add(entry);
        }
        return new LibraryIndex(entries);
    }

    /** Lets a song or album also be asked for by its name without "(feat. ...)" and the like. */
    private static Entry named(Entry e) {
        List<String> spoken = tokensOf(TagNoise.spokenName(e.display));
        if (!spoken.isEmpty() && !spoken.equals(e.tokens)) e.variantTokens = Collections.singletonList(spoken);
        return e;
    }

    /** Group key: initials runs collapse ("a.r." / "a. r." / "AR" -> "ar"); other words keep boundaries. */
    static String groupKey(String name) {
        String k = String.join(" ", ArtistNameTokens.tokenList(name));
        return k.isEmpty() ? name : k;
    }

    /** Significant tokens of an artist group; fills {@code initials} with ignorable initial forms. */
    private static List<String> artistTokens(Set<String> variants, Set<String> initials) {
        List<List<String>> wordLists = new ArrayList<>();
        for (String v : variants) {
            List<String> ws = ArtistNameTokens.words(v);
            wordLists.add(ws);
            StringBuilder run = new StringBuilder();
            for (String w : ws) {
                if (ArtistNameTokens.isInitial(w)) {
                    initials.add(ArtistNameTokens.plain(w));
                    run.append(ArtistNameTokens.plain(w));
                } else {
                    if (run.length() > 1) initials.add(run.toString());
                    run.setLength(0);
                }
            }
            if (run.length() > 1) initials.add(run.toString());
        }
        Set<String> tokens = new LinkedHashSet<>();
        for (List<String> ws : wordLists) {
            for (String w : ws) {
                if (ArtistNameTokens.isInitial(w) || initials.contains(w)) continue;
                String k = PhoneticKey.of(w);
                if (k.length() > 1) tokens.add(k);
            }
        }
        return new ArrayList<>(tokens);
    }

    private static String albumDetail(List<Song> songs) {
        Map<String, Integer> artists = new LinkedHashMap<>();
        Map<Integer, Integer> years = new LinkedHashMap<>();
        for (Song s : songs) {
            List<String> credited = ArtistIdentityHelper.extractArtists(s.getArtist());
            if (!credited.isEmpty()) artists.merge(credited.get(0), 1, Integer::sum);
            if (s.getYear() > 0) years.merge(s.getYear(), 1, Integer::sum);
        }
        String artist = mostFrequent(artists);
        int year = 0, best = 0;
        for (Map.Entry<Integer, Integer> y : years.entrySet()) {
            if (y.getValue() > best) { best = y.getValue(); year = y.getKey(); }
        }
        return year > 0 ? artist + " · " + year : artist;
    }

    private static String mostFrequent(Map<String, Integer> counts) {
        String best = "";
        int n = -1;
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() > n) { n = e.getValue(); best = e.getKey(); }
        }
        return best;
    }
}
