package com.psthetech.swara.listenbrainz;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class ListenBrainzClientTest {

    @Test
    public void sendsSingleListenWithStartTimeAndOnlyDisclosedMetadata() throws Exception {
        JSONObject body = ListenBrainzClient.payload("Song \"A\"", "Artist", "Album", 1786118400L);
        assertEquals("single", body.getString("listen_type"));
        assertEquals(1, body.getJSONArray("payload").length());
        JSONObject listen = body.getJSONArray("payload").getJSONObject(0);
        assertEquals(1786118400L, listen.getLong("listened_at"));
        assertEquals(2, listen.length());
        JSONObject metadata = listen.getJSONObject("track_metadata");
        assertEquals("Song \"A\"", metadata.getString("track_name"));
        assertEquals("Artist", metadata.getString("artist_name"));
        assertEquals("Album", metadata.getString("release_name"));
        assertEquals(3, metadata.length());
    }

    @Test
    public void releaseNameIsOmittedWhenUnknown() throws Exception {
        JSONObject payload = ListenBrainzClient.payload("Song", "Artist", null, 1786118400L);
        assertFalse(payload.getJSONArray("payload").getJSONObject(0)
                .getJSONObject("track_metadata").has("release_name"));
    }

    @Test
    public void rejectsUnsafeAuthorizationHeaderContent() {
        assertTrue(ListenBrainzSettings.isToken("abc123_-"));
        assertFalse(ListenBrainzSettings.isToken("abc\r\nX-Other: secret"));
        assertFalse(ListenBrainzSettings.isToken(""));
    }
}
