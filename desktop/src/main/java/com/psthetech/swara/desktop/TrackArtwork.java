package com.psthetech.swara.desktop;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

final class TrackArtwork {
    private TrackArtwork() {}

    static BufferedImage readLocal(Path audio) throws IOException, InterruptedException {
        BufferedImage embedded = readEmbedded(audio.toString());
        if (embedded != null) return embedded;
        Path album = audio.getParent();
        if (album == null) return null;
        try (var files = Files.list(album)) {
            for (Path image : files.filter(Files::isRegularFile).filter(TrackArtwork::isFolderCover).toList()) {
                BufferedImage art = ImageIO.read(image.toFile());
                if (art != null) return art;
            }
        }
        return null;
    }

    private static boolean isFolderCover(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return List.of("cover", "folder", "front", "album").stream().anyMatch(prefix ->
                name.equals(prefix + ".jpg") || name.equals(prefix + ".jpeg") || name.equals(prefix + ".png"));
    }

    static BufferedImage readEmbedded(String audio) throws IOException, InterruptedException {
        Path output = Files.createTempFile("swara-cover-", ".jpg");
        Process reader = null;
        try {
            boolean stream = audio.startsWith("http://127.0.0.1:");
            reader = new ProcessBuilder("ffmpeg", "-nostdin", "-v", "error", "-threads", "1",
                    "-protocol_whitelist", stream ? "http,tcp" : "file,pipe",
                    "-format_whitelist", "mp3,flac,ogg,mov,wav,aac,asf,aiff,matroska,ape,tta",
                    "-i", audio, "-map", "0:v:0", "-frames:v", "1",
                    "-vf", "scale=560:560:force_original_aspect_ratio=decrease", "-threads", "1", "-y",
                    output.toString()).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!reader.waitFor(8, TimeUnit.SECONDS) || reader.exitValue() != 0) return null;
            return ImageIO.read(output.toFile());
        } finally {
            if (reader != null && reader.isAlive()) {
                reader.destroyForcibly();
                reader.waitFor(1, TimeUnit.SECONDS);
            }
            Files.deleteIfExists(output);
        }
    }
}
