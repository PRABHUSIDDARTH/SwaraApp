package com.psthetech.swara.ui.sharing;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeFalse;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import com.psthetech.swara.lan.LanLibrary;
import com.psthetech.swara.data.repository.TransferJournal;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 29)
public class LanOfflineDownloadTest {
    @Test public void completedCopyPublishesOriginalBytesAndCancelledOrBrokenCopyDoesNot() throws Exception {
        List<String> addresses = LanLibrary.localAddresses();
        assumeFalse("Connect Android to local Wi-Fi to verify sharing.", addresses.isEmpty());
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ContentResolver resolver = context.getContentResolver();
        byte[] original = wave();
        LanLibrary.Track track = new LanLibrary.Track("track", "Swara LAN test " + UUID.randomUUID());
        LanLibrary.Track broken = new LanLibrary.Track("broken", "Swara LAN test " + UUID.randomUUID());
        LanLibrary.Source source = new LanLibrary.Source() {
            @Override public List<LanLibrary.Track> tracks() { return Arrays.asList(track, broken); }

            @Override public InputStream open(String id) {
                if (track.id.equals(id)) return new ByteArrayInputStream(original);
                return new InputStream() {
                    @Override public int read() throws IOException {
                        throw new IOException("Simulated upstream read failure.");
                    }
                };
            }
        };

        try (LanLibrary.Server server = AndroidSharingIdentity.serve(context, addresses.get(0), source)) {
            LanLibrary.Peer peer = LanLibrary.Peer.pair(server.address(), server.code());
            LanOfflineDownload cancelled = new LanOfflineDownload();
            try {
                cancelled.save(context, peer, track, null, bytes -> cancelled.cancel());
                fail("A cancelled download returned a published URI.");
            } catch (InterruptedIOException expected) {
                assertTrue(cancelled.isCancelled());
            }
            assertEquals(0, matchingDownloads(resolver, track));

            try {
                new LanOfflineDownload().save(context, peer, broken, null, bytes -> { });
                fail("An interrupted download returned a published URI.");
            } catch (IOException expected) {
                assertEquals(0, matchingDownloads(resolver, broken));
            }

            String journalName = "lan-transfer-test-" + UUID.randomUUID();
            TransferJournal journal = new TransferJournal(context, journalName);
            LanTransferRecovery recovery = LanTransferRecovery.begin(journal, peer, Arrays.asList(track, broken));
            Uri result = new LanOfflineDownload().save(context, peer, track, null, bytes -> { },
                    uri -> recovery.recordMedia(track, uri));
            try {
                LanTransferRecovery restored = LanTransferRecovery.restore(context, peer, journal);
                assertNotNull(restored);
                assertEquals(Arrays.asList(broken), restored.match(Arrays.asList(track, broken)));
                restored.discard();
                assertNull(LanTransferRecovery.restore(context, peer, journal));
                assertEquals(1, matchingDownloads(resolver, track));
                try (InputStream input = resolver.openInputStream(result)) {
                    assertNotNull(input);
                    ByteArrayOutputStream copied = new ByteArrayOutputStream();
                    byte[] buffer = new byte[4096];
                    int size;
                    while ((size = input.read(buffer)) != -1) copied.write(buffer, 0, size);
                    assertArrayEquals(original, copied.toByteArray());
                }
            } finally {
                resolver.delete(result, null, null);
                new File(context.getNoBackupFilesDir(), journalName + ".json").delete();
            }
        }
    }

    private static int matchingDownloads(ContentResolver resolver, LanLibrary.Track track) {
        Uri audio = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        try (Cursor rows = resolver.query(audio, new String[]{MediaStore.Audio.Media._ID},
                MediaStore.Audio.Media.DISPLAY_NAME + " = ?",
                new String[]{LanOfflineDownload.fileName(track.title, "wav")}, null)) {
            assertNotNull(rows);
            return rows.getCount();
        }
    }

    private static byte[] wave() {
        int sampleRate = 16000;
        int sampleBytes = sampleRate * 2 * 2;
        return ByteBuffer.allocate(44 + sampleBytes).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + sampleBytes)
                .put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(sampleRate).putInt(sampleRate * 2)
                .putShort((short) 2).putShort((short) 16)
                .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(sampleBytes).array();
    }
}
