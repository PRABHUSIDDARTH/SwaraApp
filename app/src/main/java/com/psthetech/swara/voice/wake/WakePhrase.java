package com.psthetech.swara.voice.wake;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.psthetech.swara.voice.intent.IntentParser;
import com.psthetech.swara.voice.intent.VoiceIntent;
import com.psthetech.swara.voice.intent.VoiceLexicon;

/** Finds "Hey Swara" in what was heard, however the recogniser spells the name. */
public final class WakePhrase {
    private WakePhrase() {}

    /**
     * The command that follows the wake phrase ("" for none), or null when it was not said. The
     * phrase must come first: this is the only check when no wake-word model has listened.
     */
    @Nullable
    public static String command(@NonNull String heard) {
        String clean = VoiceLexicon.clean(heard);
        String[] raw = VoiceLexicon.split(clean), w = VoiceLexicon.split(VoiceLexicon.fold(clean));
        if (w.length == 0) return null;
        int k = VoiceLexicon.wakeEnd(w, 0, VoiceLexicon.Name.ANY);
        if (k > 0) {
            String rest = VoiceLexicon.join(raw, k, raw.length);
            // Hymns open with "हे स्वर ..." (O note ...), so there a real command has to follow.
            return VoiceLexicon.isNote(w[k - 1]) && !rest.isEmpty() && !understood(rest) ? null : rest;
        }
        if (!VoiceLexicon.isName(w[0])) return null;
        String rest = VoiceLexicon.join(raw, 1, raw.length);
        return w[0].equals("swara") || rest.isEmpty() || understood(rest) ? rest : null;
    }

    /**
     * Same, for audio the wake-word model has already picked out. The clip starts before the
     * phrase, so a few words of song or talk may come first; the last mention counts.
     */
    @Nullable
    public static String commandAfterTrigger(@NonNull String heard) {
        String clean = VoiceLexicon.clean(heard);
        String[] raw = VoiceLexicon.split(clean), w = VoiceLexicon.split(VoiceLexicon.fold(clean));
        for (int i = w.length - 1; i >= 0; i--) {
            // A plain "hey" makes a misheard name believable; "a sarah" in mid-sentence does not.
            boolean sure = i == 0 || VoiceLexicon.isHey(w[i]);
            int k = VoiceLexicon.wakeEnd(w, i, sure ? VoiceLexicon.Name.ANY : VoiceLexicon.Name.LIKELY);
            if (k > 0) return VoiceLexicon.join(raw, i + k, raw.length);
        }
        for (int i = w.length - 1; i >= 0; i--) {
            if (VoiceLexicon.isName(w[i])) return VoiceLexicon.join(raw, i + 1, raw.length);
        }
        return null;
    }

    private static boolean understood(String command) {
        return IntentParser.parse(command).getType() != VoiceIntent.Type.UNKNOWN;
    }
}
