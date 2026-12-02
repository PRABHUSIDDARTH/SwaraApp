package com.psthetech.swara.desktop;

import com.psthetech.swara.vibe.dsp.AudioFeatures;
import com.psthetech.swara.vibe.dsp.FeatureExtractor;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

final class AudioSimilarity {
    private static final int SAMPLE_RATE = 22050;
    private static final int WINDOW_SECONDS = 8;
    private static final int[] OFFSETS_SECONDS = {0, 35};
    private final Map<Path, Analysis> analyses = new HashMap<>();

    synchronized double distance(Path first, Path second) throws IOException, InterruptedException {
        List<AudioFeatures> a = analyze(first);
        List<AudioFeatures> b = analyze(second);
        if (a.isEmpty() || b.isEmpty()) return Double.POSITIVE_INFINITY;
        return (nearestWindows(a, b) + nearestWindows(b, a)) / 2;
    }

    synchronized List<AudioFeatures> remote(String source) throws IOException, InterruptedException {
        AudioFeatures features = extract(source, 0, true);
        return features == null ? List.of() : List.of(features);
    }

    static double distance(List<AudioFeatures> first, List<AudioFeatures> second) {
        if (first.isEmpty() || second.isEmpty()) return Double.POSITIVE_INFINITY;
        return (nearestWindows(first, second) + nearestWindows(second, first)) / 2;
    }

    synchronized List<AudioFeatures> analyze(Path file) throws IOException, InterruptedException {
        BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
        Analysis cached = analyses.get(file);
        if (cached != null && cached.size == attributes.size()
                && cached.modified.equals(attributes.lastModifiedTime())) return cached.windows;
        List<AudioFeatures> windows = new ArrayList<>();
        for (int offset : OFFSETS_SECONDS) {
            AudioFeatures features = extract(file.toString(), offset, false);
            if (features != null) windows.add(features);
        }
        List<AudioFeatures> result = List.copyOf(windows);
        analyses.put(file, new Analysis(attributes.size(), attributes.lastModifiedTime(), result));
        return result;
    }

    private static AudioFeatures extract(String file, int offset, boolean remote) throws IOException, InterruptedException {
        Path pcm = Files.createTempFile("swara-analysis-", ".pcm");
        Process process = null;
        try {
            process = new ProcessBuilder("ffmpeg", "-nostdin", "-v", "error", "-threads", "1",
                    "-protocol_whitelist", remote ? "http,tcp,pipe" : "file,pipe",
                    "-format_whitelist", "mp3,flac,ogg,mov,wav,aac,asf,aiff,matroska,ape,tta",
                    "-ss", String.valueOf(offset), "-i", file, "-t", String.valueOf(WINDOW_SECONDS), "-vn",
                    "-ac", "1", "-ar", String.valueOf(SAMPLE_RATE), "-f", "f32le", "pipe:1")
                    .redirectOutput(pcm.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(8, TimeUnit.SECONDS) || process.exitValue() != 0) return null;
            ByteBuffer bytes = ByteBuffer.wrap(Files.readAllBytes(pcm)).order(ByteOrder.LITTLE_ENDIAN);
            float[] samples = new float[bytes.remaining() / Float.BYTES];
            bytes.asFloatBuffer().get(samples);
            return FeatureExtractor.extract(samples, SAMPLE_RATE);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(1, TimeUnit.SECONDS);
            }
            Files.deleteIfExists(pcm);
        }
    }

    private static double nearestWindows(List<AudioFeatures> source, List<AudioFeatures> target) {
        return source.stream().mapToDouble(a -> target.stream().mapToDouble(b -> windowDistance(a, b))
                .min().orElseThrow()).average().orElseThrow();
    }

    private static double windowDistance(AudioFeatures a, AudioFeatures b) {
        double tempo = 0;
        if (a.tempoBpm > 0 && b.tempoBpm > 0) {
            tempo = Math.abs(Math.log(a.tempoBpm / b.tempoBpm));
        } else if (a.tempoBpm > 0 || b.tempoBpm > 0) {
            tempo = 0.25;
        }
        return 0.30 * tempo
                + 0.25 * Math.abs(a.rms - b.rms)
                + 0.20 * Math.abs(a.onsetRate - b.onsetRate) / 8
                + 0.15 * Math.abs(a.centroidHz - b.centroidHz) / 4000
                + 0.10 * Math.abs(a.majorness - b.majorness) / 2;
    }

    private record Analysis(long size, java.nio.file.attribute.FileTime modified, List<AudioFeatures> windows) {}
}
