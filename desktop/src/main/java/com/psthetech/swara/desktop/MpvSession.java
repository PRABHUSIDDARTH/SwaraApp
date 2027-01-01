package com.psthetech.swara.desktop;

import java.io.BufferedReader;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.Channels;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

final class MpvSession {
    private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
    /** Overwritten by each track, so it always describes the latest playback attempt. */
    static final Path LOG = Path.of(System.getProperty("user.home"), ".cache", "swara", "mpv.log");
    private final String endpoint;
    private final Path socketDirectory;
    final Process process;

    MpvSession(Path audio, int volume, String equalizer, double startSeconds, double playbackSpeed) throws IOException {
        this(audio.toString(), volume, equalizer, startSeconds, playbackSpeed);
    }

    MpvSession(String audio, int volume, String equalizer, double startSeconds, double playbackSpeed) throws IOException {
        socketDirectory = WINDOWS ? null : Files.createTempDirectory("swara-mpv-");
        endpoint = WINDOWS ? "\\\\.\\pipe\\swara-" + UUID.randomUUID()
                : socketDirectory.resolve("player").toString();
        var command = new java.util.ArrayList<>(java.util.List.of("mpv", "--no-config", "--load-scripts=no", "--no-video",
                "--terminal=no", "--no-input-terminal", "--replaygain=track", "--audio-display=no", "--access-references=no",
                "--input-ipc-server=" + endpoint, "--volume=" + volume, "--speed=" + playbackSpeed));
        if (audio.startsWith("http://127.0.0.1:")) {
            // Fetch the whole song at once so a stall on Wi-Fi is not heard and the phone can sleep.
            command.add("--cache=yes");
            command.add("--cache-secs=3600");
            command.add("--demuxer-readahead-secs=3600");
            command.add("--demuxer-max-bytes=256MiB");
            command.add("--ytdl=no");
        }
        if (startSeconds > 0) command.add("--start=" + startSeconds);
        if (!equalizer.isEmpty()) command.add("--af=" + equalizer);
        Files.createDirectories(LOG.getParent());
        command.add("--log-file=" + LOG);
        command.add("--");
        command.add(audio);
        try {
            process = new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException e) {
            removeSocket();
            throw e;
        }
        process.onExit().thenRun(this::removeSocket);
    }

    void stop() { process.destroy(); }

    Object request(Object... args) throws IOException {
        return response(args).opt("data");
    }

    void setSpeed(double value) throws IOException {
        if (!"success".equals(response("set_property", "speed", value).optString("error"))) {
            throw new IOException("mpv did not apply playback speed.");
        }
    }

    private JSONObject response(Object... args) throws IOException {
        String msg = new JSONObject().put("command", new JSONArray(args)).put("request_id", 1) + "\n";
        byte[] request = msg.getBytes(StandardCharsets.UTF_8);
        if (WINDOWS) {
            try (RandomAccessFile pipe = new RandomAccessFile(endpoint, "rw")) {
                pipe.write(request);
                String line;
                while ((line = pipe.readLine()) != null) {
                    JSONObject response = new JSONObject(new String(line.getBytes(StandardCharsets.ISO_8859_1),
                            StandardCharsets.UTF_8));
                    if (response.optInt("request_id") == 1) return response;
                }
            }
        } else {
            try (SocketChannel socket = SocketChannel.open(StandardProtocolFamily.UNIX)) {
                socket.connect(UnixDomainSocketAddress.of(endpoint));
                Channels.newOutputStream(socket).write(request);
                var reader = new BufferedReader(new InputStreamReader(Channels.newInputStream(socket),
                        StandardCharsets.UTF_8));
                String line;
                while ((line = reader.readLine()) != null) {
                    JSONObject response = new JSONObject(line);
                    if (response.optInt("request_id") == 1) return response;
                }
            }
        }
        throw new EOFException("mpv closed the local control connection.");
    }

    private void removeSocket() {
        if (socketDirectory == null) return;
        try {
            Files.deleteIfExists(Path.of(endpoint));
            Files.deleteIfExists(socketDirectory);
        } catch (IOException ignored) { }
    }
}
