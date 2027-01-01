package com.psthetech.swara.voice.stt;

import android.util.Log;

import com.psthetech.swara.BuildConfig;

import java.util.concurrent.Callable;

/** Uses {@code primary}; loads the bundled model only if the primary fails. */
public final class FallbackStt implements SpeechToText {
    private final SpeechToText primary;
    private final Callable<SpeechToText> backupFactory;
    private SpeechToText backup;

    public FallbackStt(SpeechToText primary, Callable<SpeechToText> backupFactory) {
        this.primary = primary;
        this.backupFactory = backupFactory;
    }

    @Override
    public synchronized String transcribe(float[] audio16k) throws Exception {
        try {
            return primary.transcribe(audio16k);
        } catch (Exception failure) {
            if (BuildConfig.DEBUG) Log.w("SystemStt", "falling back to the bundled model", failure);
            if (backup == null) backup = backupFactory.call();
            return backup.transcribe(audio16k);
        }
    }

    @Override
    public synchronized void close() throws Exception {
        primary.close();
        if (backup != null) backup.close();
    }
}
