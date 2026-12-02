package com.psthetech.swara.voice;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.psthetech.swara.voice.stt.WhisperStt;
import ai.onnxruntime.OrtEnvironment;
import java.util.Locale;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class WhisperSttInstrumentedTest {
    @Test public void bundledModelRecognizesSpeechWithoutPlatformModel() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        float[] samples = MoonshineSttInstrumentedTest.readWav("1272-141231-0000");
        try (WhisperStt stt = new WhisperStt(OrtEnvironment.getEnvironment(), app.getAssets()::open, "en-IN",
                value -> android.util.Base64.decode(value, android.util.Base64.DEFAULT))) {
            long started = SystemClock.elapsedRealtime();
            String result = stt.transcribe(samples).toLowerCase(Locale.ROOT);
            Log.i("WhisperSttTest", "Bundled multilingual inference ms=" + (SystemClock.elapsedRealtime() - started));
            assertTrue(result, result.contains("universe") && result.contains("exist"));
        }
    }
}
