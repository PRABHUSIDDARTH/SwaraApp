package com.psthetech.swara.data.repository;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.AtomicFile;

import androidx.annotation.RequiresApi;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Small, device-local transfer checkpoint. Callers serialize writes for each transfer. */
public final class TransferJournal {
    private final AtomicFile file;

    public TransferJournal(Context context, String name) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), name + ".json"));
    }

    public JSONObject read() throws IOException {
        try {
            return new JSONObject(new String(file.readFully(), StandardCharsets.UTF_8));
        } catch (FileNotFoundException missing) {
            return new JSONObject();
        } catch (JSONException invalid) {
            throw new IOException("Invalid transfer checkpoint", invalid);
        }
    }

    public void write(JSONObject state) throws IOException {
        FileOutputStream output = file.startWrite();
        try {
            output.write(state.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException failure) {
            file.failWrite(output);
            throw failure;
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    public static boolean recoverMedia(ContentResolver resolver, Uri uri) throws IOException {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()) || !MediaStore.AUTHORITY.equals(uri.getAuthority())) {
            throw new IOException("Invalid media checkpoint");
        }
        try (Cursor cursor = resolver.query(uri, new String[]{MediaStore.MediaColumns.IS_PENDING}, null, null, null)) {
            if (cursor == null) throw new IOException("Media checkpoint unavailable");
            if (!cursor.moveToFirst()) return false;
            if (cursor.getInt(0) == 0) return true;
        }
        resolver.delete(uri, MediaStore.MediaColumns.IS_PENDING + " = 1", null);
        return false;
    }
}
