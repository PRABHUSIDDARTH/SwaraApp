package com.psthetech.swara.desktop;

import com.psthetech.swara.lan.LanLibrary;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Gives mpv a private, seekable HTTP URL while peers continue to use authenticated TLS. */
final class DesktopStream implements AutoCloseable {
    private final HttpServer server;
    private final ExecutorService worker = Executors.newFixedThreadPool(3, r -> {
        var thread = new Thread(r, "swara-local-stream");
        thread.setDaemon(true);
        return thread;
    });
    private final String path = "/" + UUID.randomUUID();

    DesktopStream(LanLibrary.Peer peer, LanLibrary.Track track) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 5);
        server.setExecutor(worker);
        server.createContext(path, exchange -> serve(exchange, peer, track));
        server.start();
    }

    String url() { return "http://127.0.0.1:" + server.getAddress().getPort() + path; }

    private void serve(HttpExchange exchange, LanLibrary.Peer peer, LanLibrary.Track track) {
        try (exchange) {
            boolean head = "HEAD".equals(exchange.getRequestMethod());
            if (!head && !"GET".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            if (!path.equals(exchange.getRequestURI().getPath())) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            String range = exchange.getRequestHeaders().getFirst("Range");
            long start = 0;
            long count = -1;
            if (range != null) {
                var match = java.util.regex.Pattern.compile("bytes=([0-9]+)-([0-9]*)").matcher(range);
                if (!match.matches()) {
                    exchange.sendResponseHeaders(416, -1);
                    return;
                }
                start = Long.parseLong(match.group(1));
                if (!match.group(2).isEmpty()) {
                    long end = Long.parseLong(match.group(2));
                    if (end < start || end == Long.MAX_VALUE) {
                        exchange.sendResponseHeaders(416, -1);
                        return;
                    }
                    count = end - start + 1;
                }
            }
            try (LanLibrary.Audio audio = peer.open(track, start, head ? 0 : count)) {
                long size = audio.totalLength;
                if (range != null && size >= 0 && start >= size) {
                    exchange.getResponseHeaders().set("Content-Range", "bytes */" + size);
                    exchange.sendResponseHeaders(416, -1);
                    return;
                }
                long length = size < 0 ? -1 : size - start;
                if (length >= 0 && count >= 0) length = Math.min(length, count);
                var headers = exchange.getResponseHeaders();
                headers.set("Content-Type", "application/octet-stream");
                if (size >= 0) {
                    headers.set("Accept-Ranges", "bytes");
                    headers.set("Content-Length", Long.toString(length));
                    if (range != null) headers.set("Content-Range", "bytes " + start + "-"
                            + (start + length - 1) + "/" + size);
                }
                exchange.sendResponseHeaders(range != null && size >= 0 ? 206 : 200,
                        head || length == 0 ? -1 : length < 0 ? 0 : length);
                if (!head && length != 0) audio.transferTo(exchange.getResponseBody());
            }
        } catch (IOException | IllegalArgumentException ignored) {
            // A seek or stop closes the previous HTTP request while the next request opens.
        }
    }

    @Override public void close() {
        server.stop(0);
        worker.shutdownNow();
    }
}
