package com.psthetech.swara.desktop;

import ai.onnxruntime.OrtEnvironment;
import com.psthetech.swara.voice.audio.CommandRecorder;
import com.psthetech.swara.voice.audio.EnergyVad;
import com.psthetech.swara.voice.stt.WhisperStt;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Base64;
import java.util.function.BooleanSupplier;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.TargetDataLine;

final class DesktopVoice {
    private static final int RATE = 16000;
    private static final int FRAME = 1280;
    private WhisperStt model;
    private String modelLanguage;

    String listen(String language, BooleanSupplier canceled, Runnable ready, Runnable transcribing) throws Exception {
        WhisperStt engine = model(language);
        if (canceled.getAsBoolean()) return "";
        AudioFormat format = new AudioFormat(RATE, 16, 1, true, false);
        CommandRecorder recorder = new CommandRecorder(new EnergyVad(FRAME), RATE);
        byte[] pcm = new byte[FRAME * 2];
        float[] frame = new float[FRAME];
        try (TargetDataLine microphone = AudioSystem.getTargetDataLine(format)) {
            microphone.open(format, pcm.length * 4);
            microphone.start();
            ready.run();
            while (!canceled.getAsBoolean()) {
                int count = microphone.read(pcm, 0, pcm.length);
                if (count <= 0) break;
                for (int i = 0; i < frame.length; i++) frame[i] = 0;
                var audio = ByteBuffer.wrap(pcm, 0, count).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                for (int i = 0; audio.hasRemaining(); i++) frame[i] = audio.get() / 32768f;
                CommandRecorder.State state = recorder.push(frame);
                if (state == CommandRecorder.State.TIMEOUT) return "";
                if (state == CommandRecorder.State.DONE) break;
            }
        }
        if (canceled.getAsBoolean() || recorder.debugRecordedSamples() == 0) return "";
        transcribing.run();
        synchronized (this) {
            return engine.transcribe(recorder.audio());
        }
    }

    private synchronized WhisperStt model(String language) throws Exception {
        if (model != null && language.equals(modelLanguage)) return model;
        if (model != null) {
            model.close();
            model = null;
        }
        OrtEnvironment env = OrtEnvironment.getEnvironment();
        env.setTelemetry(false);
        model = new WhisperStt(env, this::asset, language, Base64.getDecoder()::decode);
        modelLanguage = language;
        return model;
    }

    private InputStream asset(String path) throws IOException {
        InputStream stream = getClass().getResourceAsStream("/" + path);
        if (stream == null) throw new IOException("No bundled voice model.");
        return stream;
    }
}
