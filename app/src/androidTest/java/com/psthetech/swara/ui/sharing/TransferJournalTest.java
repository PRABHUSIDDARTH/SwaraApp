package com.psthetech.swara.ui.sharing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.provider.MediaStore;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import com.psthetech.swara.data.repository.TransferJournal;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 29)
public class TransferJournalTest {
    @Test public void reopenedJournalRecoversAndRemovesUnpublishedMedia() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ContentResolver resolver = app.getContentResolver();
        String name = "transfer-test-" + UUID.randomUUID();
        ContentValues row = new ContentValues();
        row.put(MediaStore.Audio.Media.DISPLAY_NAME, name + ".mp3");
        row.put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg");
        row.put(MediaStore.Audio.Media.IS_PENDING, 1);
        Uri pending = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), row);
        assertNotNull(pending);
        boolean removed = false;
        try {
            new TransferJournal(app, name).write(new JSONObject().put("media", pending.toString()));
            Uri restored = Uri.parse(new TransferJournal(app, name).read().getString("media"));
            assertEquals(pending, restored);
            assertFalse(TransferJournal.recoverMedia(resolver, restored));
            try (var cursor = resolver.query(pending, new String[]{MediaStore.Audio.Media._ID}, null, null, null)) {
                assertNotNull(cursor);
                assertFalse(cursor.moveToFirst());
            }
            removed = true;
        } finally {
            if (!removed) resolver.delete(pending, null, null);
            new File(app.getNoBackupFilesDir(), name + ".json").delete();
        }
    }
}
