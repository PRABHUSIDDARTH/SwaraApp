package com.psthetech.swara.listenbrainz;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** The encrypted file exists only in local, non-backed-up app storage. */
public final class ListenBrainzSettings {
    private static final String KEY_ALIAS = "swara.listenbrainz.token";
    private static final int IV_BYTES = 12;
    private static ListenBrainzSettings instance;

    private final AtomicFile file;
    private volatile Credential credential;

    public static synchronized ListenBrainzSettings get(Context context) {
        if (instance == null) instance = new ListenBrainzSettings(context);
        return instance;
    }

    private ListenBrainzSettings(Context context) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), "listenbrainz"));
        try {
            byte[] data = file.readFully();
            if (data.length <= IV_BYTES) return;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, data, 0, IV_BYTES));
            String token = new String(cipher.doFinal(data, IV_BYTES, data.length - IV_BYTES),
                    StandardCharsets.UTF_8);
            if (isToken(token)) credential = new Credential(token);
        } catch (IOException | GeneralSecurityException | RuntimeException ignored) {
            // Missing or unreadable credentials leave scrobbling disabled.
        }
    }

    public Credential credential() {
        return credential;
    }

    public static boolean isToken(String token) {
        return token != null && token.matches("[A-Za-z0-9_-]{1,256}");
    }

    public synchronized boolean save(String token) {
        if (token != null && !isToken(token)) return false;
        FileOutputStream output = null;
        try {
            byte[] data = new byte[0];
            if (token != null) {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, key());
                byte[] encrypted = cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
                byte[] iv = cipher.getIV();
                if (iv.length != IV_BYTES) return false;
                data = Arrays.copyOf(iv, iv.length + encrypted.length);
                System.arraycopy(encrypted, 0, data, iv.length, encrypted.length);
            }
            output = file.startWrite();
            output.write(data);
            file.finishWrite(output);
            credential = token == null ? null : new Credential(token);
            return true;
        } catch (IOException | GeneralSecurityException | RuntimeException ignored) {
            if (output != null) file.failWrite(output);
            return false;
        }
    }

    private static SecretKey key() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey key = (SecretKey) store.getKey(KEY_ALIAS, null);
        if (key != null) return key;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }

    public static final class Credential {
        final String token;

        private Credential(String token) {
            this.token = token;
        }
    }
}
