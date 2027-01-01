package com.psthetech.swara.listenbrainz;

import android.content.Context;
import android.os.SystemClock;
import android.provider.MediaStore;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;

/** Observes the service player on its application thread. Wrapped uses its own tracker. */
public final class ListenBrainzScrobbler {
    private final ListenBrainzSettings settings;
    private ListenBrainzSettings.Credential credential;
    private ListenOccurrence occurrence = new ListenOccurrence();
    private long startedAtSeconds;
    private long durationMs;
    private String title;
    private String artist;
    private String album;

    public ListenBrainzScrobbler(Context context) {
        settings = ListenBrainzSettings.get(context);
    }

    public void update(Player player, boolean itemTransition) {
        long now = SystemClock.elapsedRealtime();
        ListenBrainzSettings.Credential current = settings.credential();
        if (itemTransition) {
            if (current != null && current == credential) checkpoint(now, false);
            newOccurrence();
        } else if (current != credential && !occurrence.submitted()) {
            newOccurrence();
        }
        credential = current;
        if (credential == null || occurrence.submitted() || !isLibraryTrack(player.getCurrentMediaItem())) {
            return;
        }

        long duration = player.getDuration();
        if (duration > 0) durationMs = duration;
        MediaMetadata metadata = player.getMediaMetadata();
        title = tag(metadata.title);
        artist = tag(metadata.artist);
        album = tag(metadata.albumTitle);
        if ("Unknown Song".equals(title)) title = null;
        if ("Unknown Artist".equals(artist)) artist = null;
        if ("Unknown Album".equals(album)) album = null;

        boolean playing = player.isPlaying();
        if (playing && startedAtSeconds == 0) startedAtSeconds = System.currentTimeMillis() / 1000;
        checkpoint(now, playing);
    }

    private void newOccurrence() {
        occurrence = new ListenOccurrence();
        startedAtSeconds = 0;
        durationMs = 0;
        title = null;
        artist = null;
        album = null;
    }

    private void checkpoint(long now, boolean playing) {
        occurrence.update(now, playing);
        if (title != null && artist != null && startedAtSeconds > 0
                && occurrence.submitIfQualified(durationMs)) {
            ListenBrainzClient.submit(settings, credential, title, artist, album, startedAtSeconds);
        }
    }

    private static boolean isLibraryTrack(@Nullable MediaItem item) {
        if (item == null) return false;
        try {
            return Long.parseLong(item.mediaId) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    @Nullable
    private static String tag(@Nullable CharSequence value) {
        if (value == null) return null;
        String text = value.toString().trim();
        return text.isEmpty() || MediaStore.UNKNOWN_STRING.equals(text) ? null : text;
    }
}
