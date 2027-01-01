package com.psthetech.swara.voice.exec;

import androidx.annotation.Nullable;

import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.voice.intent.IntentParser;
import com.psthetech.swara.voice.intent.VoiceIntent;
import com.psthetech.swara.voice.intent.VoiceLexicon;
import com.psthetech.swara.voice.match.Candidate;
import com.psthetech.swara.voice.match.Confidence;
import com.psthetech.swara.voice.match.LibraryIndex;
import com.psthetech.swara.voice.match.LibraryVoiceMatcher;
import com.psthetech.swara.voice.match.MatchKind;
import com.psthetech.swara.voice.match.MatchResult;
import com.psthetech.swara.voice.match.PhoneticKey;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/** Parses a transcript, matches it against the library and drives playback. Pure Java. */
public final class VoiceCommandExecutor {
    private static final double AMBIGUOUS_BAND = 0.10;
    private static final int MAX_CHOICES = 4;

    private final VoicePlayback playback;
    private final Random random;

    public VoiceCommandExecutor(VoicePlayback playback, Random random) {
        this.playback = playback;
        this.random = random;
    }

    public VoiceOutcome handle(String transcript, @Nullable LibraryIndex index) {
        if (transcript != null && transcript.indexOf('\n') >= 0) {
            transcript = bestGuess(transcript.split("\n"), index);
        }
        VoiceIntent intent = IntentParser.parse(transcript);
        if (intent.getType() == VoiceIntent.Type.UNKNOWN) return unknownFallback(transcript, index);
        return handle(intent, index);
    }

    /** Whether this is clear enough to act on, so that nobody needs to listen a second time. */
    public static boolean isSure(@Nullable String transcript, @Nullable LibraryIndex index) {
        if (transcript == null || transcript.trim().isEmpty()) return false;
        if (index == null || index.isEmpty()) return true;
        VoiceIntent intent = IntentParser.parse(bestGuess(transcript.split("\n"), index));
        if (intent.getType() == VoiceIntent.Type.UNKNOWN) return false;
        if (intent.getQuery().isEmpty() || IntentParser.borrowedSkip(intent.getQuery()) != null) return true;
        Confidence c = matchTitle(intent, index).confidence;
        return c == Confidence.HIGH || c == Confidence.AMBIGUOUS;
    }

    /** Whether this alone would lead anywhere: a playback command, or a name like one in the library. */
    public static boolean namesSomething(String guess, @Nullable LibraryIndex index) {
        if (index == null || isSure(guess, index)) return true;
        VoiceIntent intent = IntentParser.parse(guess);
        if (intent.getType() == VoiceIntent.Type.UNKNOWN) {
            intent = new VoiceIntent(VoiceIntent.Type.PLAY_ANY, bareQuery(IntentParser.stripLeading(guess)));
            return LibraryVoiceMatcher.match(intent, index).confidence == Confidence.HIGH;
        }
        return !matchTitle(intent, index).ranked.isEmpty();
    }

    /**
     * The guess that names something in the library best. A transport command ("next") is only
     * taken from the recogniser's first choice.
     */
    private static String bestGuess(String[] guesses, @Nullable LibraryIndex index) {
        if (index == null || index.isEmpty()) return guesses[0];
        VoiceIntent first = IntentParser.parse(guesses[0]);
        if (first.getType() != VoiceIntent.Type.UNKNOWN && first.getQuery().isEmpty()) return guesses[0];
        String best = guesses[0];
        double bestScore = 0;
        for (String guess : guesses) {
            VoiceIntent intent = IntentParser.parse(guess);
            MatchResult r = intent.getType() == VoiceIntent.Type.UNKNOWN
                    ? LibraryVoiceMatcher.match(new VoiceIntent(VoiceIntent.Type.PLAY_ANY,
                            bareQuery(IntentParser.stripLeading(guess))), index)
                    : matchTitle(intent, index);
            double score = r.ranked.isEmpty() ? 0 : r.ranked.get(0).score;
            if (score > bestScore + 1e-9) {
                bestScore = score;
                best = guess;
            }
        }
        return best;
    }

    private static String bareQuery(String said) {
        return VoiceLexicon.withoutSongWord(said);
    }

    private static final java.util.Set<String> PLAY_LIKE = new java.util.HashSet<>(java.util.Arrays.asList(
            "player", "played", "plays", "pray", "flay", "plate", "clay", "blay",
            "there", "their", "they", "three", "the"));
    private static final java.util.Set<String> STOP_SINGLES = new java.util.HashSet<>(java.util.Arrays.asList(
            "one", "it", "this", "up", "down", "please", "song", "songs", "music", "that", "you", "me"));

    private static boolean soundsLikePlay(String w) {
        if (PLAY_LIKE.contains(w)) return true;
        String a = PhoneticKey.of(w), b = PhoneticKey.of("play");
        return LibraryVoiceMatcher.levenshtein(a, b) <= 1;
    }

    /**
     * The first word is often a misheard "play" (or noise), so retry the rest as PLAY_ANY
     * (also trying with the first two words dropped). Acts only on a HIGH match; never plays on chatter.
     */
    private VoiceOutcome unknownFallback(String transcript, @Nullable LibraryIndex index) {
        if (transcript == null || index == null || index.isEmpty()) {
            return VoiceOutcome.spoken(VoiceReplies.didntCatch());
        }
        String s = IntentParser.stripLeading(transcript);
        if (s.isEmpty()) return VoiceOutcome.spoken(VoiceReplies.didntCatch());
        String[] words = s.split(" ");
        if (!soundsLikePlay(words[0])) return bareName(s, index);
        for (int drop = 1; drop <= 2 && drop < words.length; drop++) {
            StringBuilder q = new StringBuilder();
            for (int i = drop; i < words.length; i++) {
                if (q.length() > 0) q.append(' ');
                q.append(words[i]);
            }
            String rest = q.toString();
            if (!rest.contains(" ") && STOP_SINGLES.contains(rest)) continue;
            // Intentional: remainders under 5 phonetic chars (short one-word titles) are never played from the fallback.
            if (PhoneticKey.joined(PhoneticKey.of(rest)).length() < 5) continue;
            MatchResult r = LibraryVoiceMatcher.match(new VoiceIntent(VoiceIntent.Type.PLAY_ANY, rest), index);
            if (r.confidence == Confidence.HIGH) return choose(r.ranked.get(0));
        }
        return VoiceOutcome.spoken(VoiceReplies.didntCatch());
    }

    /** The whole phrase as a name: only a strong match plays, a fair one is offered. */
    private VoiceOutcome bareName(String said, LibraryIndex index) {
        String name = bareQuery(said);
        if (PhoneticKey.joined(PhoneticKey.of(name)).length() >= 5 && !STOP_SINGLES.contains(name)) {
            MatchResult r = LibraryVoiceMatcher.match(
                    new VoiceIntent(VoiceIntent.Type.PLAY_ANY, name), index);
            if (r.confidence == Confidence.HIGH) return choose(r.ranked.get(0));
            if (r.confidence == Confidence.MEDIUM || r.confidence == Confidence.AMBIGUOUS) {
                return handle(new VoiceIntent(VoiceIntent.Type.PLAY_ANY, name), index);
            }
        }
        return VoiceOutcome.spoken(VoiceReplies.didntCatch());
    }

    /** Entry point taking an already-parsed intent. Transport commands work without a library. */
    public VoiceOutcome handle(VoiceIntent intent, @Nullable LibraryIndex index) {
        switch (intent.getType()) {
            case PAUSE:
                playback.pause();
                return VoiceOutcome.result(VoiceReplies.PAUSED, false);
            case RESUME:
                playback.resume();
                return VoiceOutcome.result(VoiceReplies.PLAYING, false);
            case NEXT:
                playback.next();
                return VoiceOutcome.result(VoiceReplies.NEXT, false);
            case PREVIOUS:
                playback.previous();
                return VoiceOutcome.result(VoiceReplies.PREVIOUS, false);
            case UNKNOWN:
                return VoiceOutcome.spoken(VoiceReplies.didntCatch());
            default:
                break;
        }
        VoiceIntent.Type skip = intent.getType() == VoiceIntent.Type.PLAY_ANY
                ? IntentParser.borrowedSkip(intent.getQuery()) : null;
        if (skip != null && !hasTitle(intent, index)) return handle(new VoiceIntent(skip, ""), index);
        if (index == null || index.isEmpty()) return VoiceOutcome.spoken(VoiceReplies.libraryLoading());
        if (intent.getType() == VoiceIntent.Type.PLAY_PLAYLIST && intent.getQuery().isEmpty()) {
            List<Candidate> lists = index.lists();
            if (lists.isEmpty()) return VoiceOutcome.spoken(VoiceReplies.noPlaylists());
            return new VoiceOutcome(VoiceOutcome.Kind.CHOOSE, VoiceReplies.whichPlaylist(), true,
                    new ArrayList<>(lists.subList(0, Math.min(MAX_CHOICES, lists.size()))));
        }
        if (intent.getQuery().trim().isEmpty()) return VoiceOutcome.spoken(VoiceReplies.didntCatch());
        MatchResult r = matchTitle(intent, index);
        switch (r.confidence) {
            case HIGH:
                return choose(r.ranked.get(0));
            case MEDIUM: {
                List<Candidate> choices = new ArrayList<>(r.ranked.subList(0, Math.min(MAX_CHOICES, r.ranked.size())));
                return new VoiceOutcome(VoiceOutcome.Kind.CONFIRM, VoiceReplies.didYouMean(r.ranked.get(0).display), true, choices);
            }
            case AMBIGUOUS: {
                double top = r.ranked.get(0).score;
                List<Candidate> choices = new ArrayList<>();
                for (Candidate c : r.ranked) {
                    if (top - c.score <= AMBIGUOUS_BAND + 1e-9) choices.add(c);
                }
                return new VoiceOutcome(VoiceOutcome.Kind.CHOOSE, VoiceReplies.whichOne(), true, choices);
            }
            default:
                return VoiceOutcome.spoken(intent.getType() == VoiceIntent.Type.PLAY_PLAYLIST
                        ? VoiceReplies.noPlaylist(intent.getQuery()) : VoiceReplies.notFound(intent.getQuery()));
        }
    }

    /**
     * "play kadhal paatu" may name the song "Kadhal" or the song "Kadhal Paatu", so both readings
     * are tried and the better one wins.
     */
    private static MatchResult matchTitle(VoiceIntent intent, LibraryIndex index) {
        MatchResult spelled = matchSpelling(intent, index);
        if (spelled.confidence == Confidence.HIGH || spelled.confidence == Confidence.AMBIGUOUS) return spelled;
        MatchResult sound = LibraryVoiceMatcher.soundsLike(new VoiceIntent(intent.getType(),
                VoiceLexicon.withoutSongWord(intent.getQuery())), index);
        if (sound.ranked.isEmpty()) return spelled;
        return spelled.ranked.isEmpty() || sound.ranked.get(0).score > spelled.ranked.get(0).score ? sound : spelled;
    }

    private static MatchResult matchSpelling(VoiceIntent intent, LibraryIndex index) {
        MatchResult whole = LibraryVoiceMatcher.match(intent, index);
        if (intent.getType() != VoiceIntent.Type.PLAY_ANY || whole.confidence == Confidence.HIGH) return whole;
        String shorter = VoiceLexicon.withoutSongWord(intent.getQuery());
        if (shorter.equals(intent.getQuery())) return whole;
        MatchResult other = LibraryVoiceMatcher.match(
                new VoiceIntent(VoiceIntent.Type.PLAY_ANY, shorter), index);
        if (other.ranked.isEmpty()) return whole;
        return whole.ranked.isEmpty() || other.ranked.get(0).score > whole.ranked.get(0).score ? other : whole;
    }

    /** "next paatu podu" skips, unless the library really has a song called "Next". */
    private static boolean hasTitle(VoiceIntent intent, @Nullable LibraryIndex index) {
        String said = PhoneticKey.of(intent.getQuery());
        for (Candidate c : LibraryVoiceMatcher.match(intent, index).ranked) {
            if (PhoneticKey.of(c.display).equals(said)) return true;
        }
        return false;
    }

    public VoiceOutcome choose(Candidate c) {
        if (c.songs.isEmpty()) {
            return VoiceOutcome.spoken(c.kind == MatchKind.PLAYLIST
                    ? VoiceReplies.emptyPlaylist(c.display) : VoiceReplies.didntCatch());
        }
        if (c.kind == MatchKind.SONG) {
            playback.playSong(c.songs.get(0));
            return VoiceOutcome.result(VoiceReplies.playingSong(c.display), true);
        }
        List<Song> songs = new ArrayList<>(c.songs);
        if (c.kind == MatchKind.ARTIST) {
            Collections.shuffle(songs, random);
            playback.playQueue(songs);
            return VoiceOutcome.result(VoiceReplies.playingArtist(songs.size(), c.display), true);
        }
        if (c.kind == MatchKind.PLAYLIST) {
            playback.playQueue(songs);
            return VoiceOutcome.result(VoiceReplies.playingPlaylist(c.display, songs.size()), true);
        }
        Collections.sort(songs, Comparator.comparingInt(Song::getTrackNumber)
                .thenComparing(Song::getTitle, Comparator.nullsFirst(Comparator.naturalOrder())));
        playback.playQueue(songs);
        return VoiceOutcome.result(VoiceReplies.playingAlbum(c.display, songs.size()), true);
    }
}
