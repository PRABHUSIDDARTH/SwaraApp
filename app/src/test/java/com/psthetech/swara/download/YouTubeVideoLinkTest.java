package com.psthetech.swara.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.util.List;

public class YouTubeVideoLinkTest {
    private static final String VIDEO_ID = "aB3dEf6hI_9";
    private static final String VIDEO = "https://www.youtube.com/watch?v=" + VIDEO_ID;

    @Test
    public void classifiesDownloaderFailuresWithoutReturningPrivateDiagnostics() {
        assertEquals(LinkAudioDownload.Failure.LIMIT,
                LinkAudioDownload.Failure.fromDiagnostic("clip does not pass filter (!is_live)"));
        assertEquals(LinkAudioDownload.Failure.NETWORK,
                LinkAudioDownload.Failure.fromDiagnostic("Connection timed out"));
        assertEquals(LinkAudioDownload.Failure.STORAGE,
                LinkAudioDownload.Failure.fromDiagnostic("Postprocessing: No space left on device"));
        assertEquals(LinkAudioDownload.Failure.CONVERSION,
                LinkAudioDownload.Failure.fromDiagnostic("Postprocessing: failed to transcode"));
    }

    @Test
    public void canonicalizesSingleVideoAndDropsPlaylistAndTrackingParameters() {
        for (String link : new String[]{
                "  " + VIDEO + "&list=playlist#t=90  ",
                "https://music.youtube.com/watch?si=tracking&v=" + VIDEO_ID,
                "https://m.youtube.com/watch?v=" + VIDEO_ID,
                "https://youtu.be/" + VIDEO_ID + "?si=tracking",
                "https://www.youtube.com/shorts/" + VIDEO_ID
        }) {
            assertEquals(link, VIDEO, YouTubeVideoLink.canonicalize(link));
        }
    }

    @Test
    public void rejectsNonVideoAndLookalikeUrls() {
        for (String link : new String[]{
                "", "--help", "http://youtu.be/" + VIDEO_ID,
                "https://youtube.com.evil.example/watch?v=" + VIDEO_ID,
                "https://youtube.com@evil.example/watch?v=" + VIDEO_ID,
                "https://user@youtube.com/watch?v=" + VIDEO_ID,
                "https://youtu.be:8443/" + VIDEO_ID,
                "https://www.youtube.com/playlist?list=" + VIDEO_ID,
                "https://www.youtube.com/watch?v=" + VIDEO_ID + "%0A",
                "https://youtu.be/" + VIDEO_ID + "/extra",
                "file:///etc/passwd"
        }) {
            assertThrows(link, IllegalArgumentException.class, () -> YouTubeVideoLink.canonicalize(link));
        }
    }

    @Test
    public void requestsOneMp3InThePrivateStagingDirectory() {
        File staging = new File("/staging/download");
        List<String> arguments = LinkAudioDownload.request(VIDEO, staging).buildCommand();
        assertEquals(VIDEO, arguments.get(arguments.size() - 1));
        assertEquals("mp3", arguments.get(arguments.indexOf("--audio-format") + 1));
        assertEquals("bestaudio", arguments.get(arguments.indexOf("--format") + 1));
        assertTrue(arguments.contains("--no-playlist"));
        assertEquals(new File(staging, "%(title).100B [%(id)s].%(ext)s").getAbsolutePath(),
                arguments.get(arguments.indexOf("--output") + 1));
    }
}
