package com.psthetech.swara.voice.wake;

import android.content.res.AssetManager;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.psthetech.swara.BuildConfig;
import com.psthetech.swara.voice.audio.MicSource;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

/** Swara's own wake-word model on ONNX Runtime, set up to use as little power as it can. */
public final class WakeNetDetector implements WakeDetector {
    private static final String TAG = "SwaraWake";
    public static final String DIR = "voice/wakeword/";

    private final WakeConfig config;
    private final OrtSession session;
    private final FloatBuffer input;
    private final OnnxTensor inputTensor;
    private final Map<String, OnnxTensor> feeds;
    private boolean closed;

    /** Null when this build has no model or it cannot be used; the caller then does without. */
    @Nullable
    public static WakeNetDetector load(@NonNull AssetManager assets) {
        try {
            WakeConfig config = WakeConfig.parse(
                    new String(read(assets, DIR + "wakeword.json"), StandardCharsets.UTF_8));
            if (config.hop != MicSource.FRAME) throw new IOException("hop " + config.hop);
            return new WakeNetDetector(OrtEnvironment.getEnvironment(),
                    read(assets, DIR + "wakeword.onnx"), config);
        } catch (FileNotFoundException absent) {
            return null;
        } catch (Exception | LinkageError failure) {
            if (BuildConfig.DEBUG) Log.w(TAG, "wake-word model unusable", failure);
            return null;
        }
    }

    public WakeNetDetector(OrtEnvironment env, byte[] model, WakeConfig config) throws OrtException {
        this.config = config;
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(1);
            options.setInterOpNumThreads(1);
            options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL);
            // Waiting threads would otherwise burn CPU between hops.
            options.addConfigEntry("session.intra_op.allow_spinning", "0");
            options.setCPUArenaAllocator(false);
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            session = env.createSession(model, options);
        }
        // A direct buffer is shared with the runtime, not copied, so one tensor serves every hop.
        input = ByteBuffer.allocateDirect(config.window * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        try {
            inputTensor = OnnxTensor.createTensor(env, input, new long[]{1, config.window});
        } catch (OrtException | RuntimeException e) {
            session.close();
            throw e;
        }
        feeds = Collections.singletonMap("audio", inputTensor);
        try {
            probability(new float[config.window]); // fail here rather than on the first real sound
        } catch (OrtException | RuntimeException e) {
            close();
            throw e;
        }
    }

    @Override public WakeConfig config() {
        return config;
    }

    /** Locked with {@link #close}: freeing the model under a running inference would crash. */
    @Override public synchronized float probability(float[] window) throws OrtException {
        if (closed) throw new IllegalStateException("closed");
        input.clear();
        input.put(window);
        input.rewind();
        try (OrtSession.Result result = session.run(feeds)) {
            OnnxTensor prob = (OnnxTensor) result.get("prob")
                    .orElseThrow(() -> new IllegalStateException("model has no output \"prob\""));
            return prob.getFloatBuffer().get(0);
        }
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        inputTensor.close();
        try {
            session.close();
        } catch (OrtException ignored) {
            // Nothing left to free.
        }
    }

    private static byte[] read(AssetManager assets, String path) throws IOException {
        try (InputStream in = assets.open(path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(in.available(), 8192));
            byte[] chunk = new byte[8192];
            for (int n; (n = in.read(chunk)) != -1; ) out.write(chunk, 0, n);
            return out.toByteArray();
        }
    }
}
