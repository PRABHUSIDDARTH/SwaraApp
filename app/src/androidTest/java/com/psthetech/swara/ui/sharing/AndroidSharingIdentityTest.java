package com.psthetech.swara.ui.sharing;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeFalse;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.psthetech.swara.lan.LanLibrary;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class AndroidSharingIdentityTest {
    @Test public void androidKeystoreSignsTheTlsHandshakeAndAllowsPairing() throws Exception {
        List<String> addresses = LanLibrary.localAddresses();
        assumeFalse("Connect Android to local Wi-Fi to verify sharing.", addresses.isEmpty());
        byte[] expected = {12, 34, 56};
        LanLibrary.Track track = new LanLibrary.Track("demo", "Swara test track");
        LanLibrary.Source source = new LanLibrary.Source() {
            @Override public List<LanLibrary.Track> tracks() { return Collections.singletonList(track); }
            @Override public long length(String id) { return track.id.equals(id) ? expected.length : -1; }
            @Override public ByteArrayInputStream open(String id) {
                return track.id.equals(id) ? new ByteArrayInputStream(expected) : null;
            }
        };
        try (LanLibrary.Server server = AndroidSharingIdentity.serve(
                InstrumentationRegistry.getInstrumentation().getContext(), addresses.get(0), source)) {
            LanLibrary.Peer peer = LanLibrary.Peer.pair(server.address(), server.code());
            assertEquals(track.title, peer.list().get(0).title);
            ByteArrayOutputStream received = new ByteArrayOutputStream();
            peer.copy(track, received);
            assertArrayEquals(expected, received.toByteArray());

            var uri = SharedAudioDataSource.register(peer, track);
            var stream = new SharedAudioDataSource();
            try {
                var spec = new androidx.media3.datasource.DataSpec.Builder()
                        .setUri(uri).setPosition(1).setLength(2).build();
                assertEquals(2, stream.open(spec));
                byte[] range = new byte[2];
                assertEquals(2, stream.read(range, 0, 2));
                assertArrayEquals(new byte[]{34, 56}, range);
                assertEquals(-1, stream.read(range, 0, 2));
            } finally {
                stream.close();
                SharedAudioDataSource.release(uri);
            }
        }
    }
}
