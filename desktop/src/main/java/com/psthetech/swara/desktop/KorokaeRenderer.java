package com.psthetech.swara.desktop;

import com.psthetech.swara.korokae.KorokaeEngine;
import com.psthetech.swara.korokae.KorokaeModel;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

final class KorokaeRenderer {
    private static final int RATE = 44100;
    private static final int FRAMES = 2048;
    private KorokaeModel model;

    Path render(Path source, BooleanSupplier canceled) throws IOException, InterruptedException {
        KorokaeEngine engine = new KorokaeEngine(model());
        Path output = Files.createTempFile("swara-korokae-", ".wav");
        Process decoder = null;
        boolean complete = false;
        try (RandomAccessFile wav = new RandomAccessFile(output.toFile(), "rw")) {
            decoder = new ProcessBuilder("ffmpeg", "-nostdin", "-v", "error", "-protocol_whitelist",
                    "file,pipe", "-i", source.toString(), "-vn", "-ac", "2", "-ar", Integer.toString(RATE),
                    "-f", "f32le", "pipe:1").redirectError(ProcessBuilder.Redirect.DISCARD).start();
            byte[] pcm = new byte[FRAMES * 2 * Float.BYTES];
            float[] input = new float[FRAMES * 2];
            float[] processed = new float[FRAMES * 2];
            ByteBuffer packed = ByteBuffer.allocate(FRAMES * 4).order(ByteOrder.LITTLE_ENDIAN);
            int preroll = engine.getLatencyFrames();
            long dataBytes = 0;
            wav.seek(44);
            try (InputStream decoded = decoder.getInputStream()) {
                while (!canceled.getAsBoolean()) {
                    int bytes = decoded.readNBytes(pcm, 0, pcm.length);
                    if (bytes == 0) break;
                    int frames = bytes / (2 * Float.BYTES);
                    ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(input, 0, frames * 2);
                    engine.process(input, 0, processed, 0, frames);
                    int dropped = Math.min(preroll, frames);
                    preroll -= dropped;
                    dataBytes += write(wav, packed, processed, dropped, frames);
                    if (dataBytes > 1_000_000_000) throw new IOException("The track is too long to render.");
                }
            }
            if (canceled.getAsBoolean()) throw new InterruptedException("Rendering cancelled.");
            if (!decoder.waitFor(5, TimeUnit.SECONDS) || decoder.exitValue() != 0) {
                throw new IOException("FFmpeg could not decode this track.");
            }
            Arrays.fill(input, 0);
            int tail = engine.getLatencyFrames();
            engine.process(input, 0, processed, 0, tail);
            dataBytes += write(wav, packed, processed, preroll, tail);
            if (dataBytes == 0) throw new IOException("The track contains no audio.");
            wav.seek(0);
            wav.write(header((int) dataBytes));
            complete = true;
            return output;
        } finally {
            if (decoder != null && decoder.isAlive()) decoder.destroyForcibly();
            if (!complete) Files.deleteIfExists(output);
        }
    }

    private synchronized KorokaeModel model() throws IOException {
        if (model != null) return model;
        try (InputStream stream = getClass().getResourceAsStream("/" + KorokaeModel.ASSET_PATH)) {
            if (stream == null) throw new IOException("The Korokae model is unavailable.");
            model = KorokaeModel.load(stream);
        }
        return model;
    }

    private static int write(RandomAccessFile wav, ByteBuffer bytes, float[] samples, int start, int end)
            throws IOException {
        bytes.clear();
        for (int i = start * 2; i < end * 2; i++) {
            float sample = Math.max(-1, Math.min(1, samples[i]));
            bytes.putShort((short) Math.round(sample * 32767));
        }
        wav.write(bytes.array(), 0, bytes.position());
        return bytes.position();
    }

    private static byte[] header(int data) {
        ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        h.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(36 + data)
                .put(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '}).putInt(16)
                .putShort((short) 1).putShort((short) 2).putInt(RATE).putInt(RATE * 4)
                .putShort((short) 4).putShort((short) 16).put(new byte[]{'d', 'a', 't', 'a'}).putInt(data);
        return h.array();
    }
}
