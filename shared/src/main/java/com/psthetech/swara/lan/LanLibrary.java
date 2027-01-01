package com.psthetech.swara.lan;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

public final class LanLibrary {
    private static final int MAGIC = 0x53575232;
    private static final int PORT = 38671;
    private static final int PAIR = 0;
    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final int CATALOG = 1;
    private static final int AUDIO = 2;
    private static final int SIMILAR = 3;
    private static final int STREAM = 4;
    private static final int ARTWORK = 5;
    private static final int PLAY_HERE = 6;
    private static final int PLAY_FROM_PEER = 7;
    private static final int SYNC_LISTENING = 8;
    private static final int REMOTE_PLAYER = 9;
    private static final int PLAYLISTS = 10;
    private static final int DETAILS = 11;
    /** Remote player actions. STATUS only reads. */
    public static final int STATUS = 0, TOGGLE = 1, NEXT = 2, PREVIOUS = 3, PAUSE = 4, SEEK = 5;
    private static final int MAX_LISTENING = 4 * 1024 * 1024;
    private static final int MAX_ARTWORK = 2 * 1024 * 1024;
    private static final int MAX_TRACKS = 20000;
    private static final long MAX_AUDIO = 256L * 1024 * 1024;

    private LanLibrary() {}

    public static final class Track {
        public final String id;
        public final String title;

        public Track(String id, String title) {
            this.id = id;
            this.title = title;
        }

        @Override public String toString() { return title; }
    }

    public interface Source {
        List<Track> tracks() throws IOException;
        InputStream open(String id) throws IOException;
        default List<Track> similar(String id) throws IOException { return Collections.emptyList(); }
        default long length(String id) throws IOException { return -1; }
        default byte[] artwork(String id) throws IOException { return null; }
        /** Takes the peer's listening history and returns this device's, or null if unsupported. */
        default String syncListening(String fromPeer) throws IOException { return null; }
        /** Applies a player action and describes the player as JSON, or returns null if unsupported. */
        default String player(int action, long value) throws IOException { return null; }
        /** JSON of id to [date added ms, size bytes, duration ms], or null if unsupported. */
        default String details() throws IOException { return null; }
        /** Applies one playlist operation (JSON) and returns all playlists, or null if unsupported. */
        default String playlists(String operation) throws IOException { return null; }
        /** Called when a paired device's request starts; the returned action runs when it ends. */
        default Runnable busy() { return () -> {}; }
        default boolean play(String id, long positionMs) throws IOException { return false; }
        default boolean playFrom(Peer peer, Track track, long positionMs) throws IOException { return false; }
    }

    public static List<String> localAddresses() throws IOException {
        List<String> result = new ArrayList<>();
        for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!network.isUp() || network.isLoopback()) continue;
            for (InetAddress address : Collections.list(network.getInetAddresses())) {
                if (address instanceof Inet4Address && address.isSiteLocalAddress()) {
                    result.add(address.getHostAddress());
                }
            }
        }
        Collections.sort(result);
        return result;
    }

    public static final class Server implements AutoCloseable {
        private final SSLServerSocket server;
        private final byte[] secret = new byte[32];
        private final String code;
        private final String address;
        private final byte[] fingerprint;
        private int failedAttempts;
        private final java.util.LinkedHashMap<String, String> grants = new java.util.LinkedHashMap<>();
        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        private final ExecutorService requests = new java.util.concurrent.ThreadPoolExecutor(0, 6, 30,
                java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.SynchronousQueue<>());
        private final java.util.Set<SSLSocket> active = java.util.concurrent.ConcurrentHashMap.newKeySet();
        private final Object pairingLock = new Object();
        private volatile boolean closed;

        public Server(SSLContext tls, X509Certificate certificate, String address, Source source)
                throws IOException, GeneralSecurityException {
            this(tls, certificate, address, source, null);
        }

        /** A saved 32-byte {@code trusted} secret lets already paired devices reconnect without a code. */
        public Server(SSLContext tls, X509Certificate certificate, String address, Source source, byte[] trusted)
                throws IOException, GeneralSecurityException {
            this.fingerprint = fingerprint(certificate);
            this.address = address;
            SecureRandom random = new SecureRandom();
            if (trusted != null && trusted.length == secret.length) {
                System.arraycopy(trusted, 0, secret, 0, secret.length);
            } else random.nextBytes(secret);
            code = String.format(Locale.ROOT, "%08d", random.nextInt(100_000_000));
            server = (SSLServerSocket) tls.getServerSocketFactory().createServerSocket();
            try {
                server.setReuseAddress(true);
                server.bind(new InetSocketAddress(address, PORT));
            } catch (IOException e) {
                server.close();
                throw e;
            }
            worker.execute(() -> serve(source));
        }

        public String address() { return address; }
        public String code() { return code; }

        public synchronized OutputGrant grant(Track track) {
            byte[] token = new byte[32];
            new SecureRandom().nextBytes(token);
            if (grants.size() >= 32) grants.remove(grants.keySet().iterator().next());
            grants.put(tokenKey(token), track.id);
            return new OutputGrant(address, fingerprint.clone(), token, track);
        }

        private synchronized boolean allows(byte[] token, String id) {
            return id.equals(grants.get(tokenKey(token)));
        }

        private void serve(Source source) {
            while (!closed) {
                try {
                    SSLSocket socket = (SSLSocket) server.accept();
                    active.add(socket);
                    try {
                        if (closed) throw new java.util.concurrent.RejectedExecutionException();
                        requests.execute(() -> handle(socket, source));
                    } catch (java.util.concurrent.RejectedExecutionException e) {
                        active.remove(socket);
                        socket.close();
                    }
                } catch (IOException ignored) {
                    // Closing the listener wakes accept().
                }
            }
        }

        private void handle(SSLSocket socket, Source source) {
            try (SSLSocket remote = socket) {
                // A phone on a dozing radio can stall for several seconds mid-request.
                remote.setSoTimeout(15000);
                DataInputStream in = new DataInputStream(remote.getInputStream());
                DataOutputStream out = new DataOutputStream(remote.getOutputStream());
                if (in.readInt() != MAGIC) return;
                int request = in.readUnsignedByte();
                if (request == PAIR) {
                    synchronized (pairingLock) {
                        if (closed || failedAttempts >= MAX_FAILED_ATTEMPTS) return;
                        try {
                            LanPairing.authenticate(in, out, code, fingerprint, true);
                        } catch (IOException e) {
                            failedAttempts++;
                            return;
                        }
                        failedAttempts = 0;
                        out.write(secret);
                        out.flush();
                    }
                    return;
                }
                byte[] candidate = new byte[secret.length];
                in.readFully(candidate);
                if (!MessageDigest.isEqual(secret, candidate)) {
                    if (request != STREAM && request != ARTWORK) return;
                    String id = in.readUTF();
                    if (!allows(candidate, id)) return;
                    Runnable done = source.busy();
                    try {
                        if (request == STREAM) sendStream(source, id, in.readLong(), in.readLong(), out);
                        else sendArtwork(source, id, out);
                        out.flush();
                    } finally {
                        done.run();
                    }
                    return;
                }
                Runnable done = source.busy();
                try {
                    answer(source, remote, request, in, out);
                } finally {
                    done.run();
                }
            } catch (IOException | GeneralSecurityException | RuntimeException ignored) {
                // An interrupted or invalid peer request ends its connection.
            } finally {
                active.remove(socket);
            }
        }

        private void answer(Source source, SSLSocket remote, int request, DataInputStream in, DataOutputStream out)
                throws IOException, GeneralSecurityException {
            if (request == CATALOG) {
                sendTracks(out, source.tracks());
            } else if (request == SIMILAR) {
                sendTracks(out, source.similar(in.readUTF()));
            } else if (request == AUDIO) {
                sendAudio(source, in.readUTF(), out);
            } else if (request == STREAM) {
                String id = in.readUTF();
                sendStream(source, id, in.readLong(), in.readLong(), out);
            } else if (request == ARTWORK) {
                sendArtwork(source, in.readUTF(), out);
            } else if (request == PLAY_HERE) {
                out.writeBoolean(source.play(in.readUTF(), Math.max(0, in.readLong())));
            } else if (request == SYNC_LISTENING) {
                String reply = source.syncListening(readText(in));
                writeText(out, reply == null ? "" : reply);
            } else if (request == DETAILS) {
                String reply = source.details();
                writeText(out, reply == null ? "" : reply);
            } else if (request == PLAYLISTS) {
                String reply = source.playlists(readText(in));
                writeText(out, reply == null ? "" : reply);
            } else if (request == REMOTE_PLAYER) {
                int action = (int) in.readLong();
                String state = source.player(action, in.readLong());
                writeText(out, state == null ? "" : state);
            } else if (request == PLAY_FROM_PEER) {
                long position = Math.max(0, in.readLong());
                String host = in.readUTF();
                byte[] pin = new byte[32];
                byte[] token = new byte[32];
                in.readFully(pin);
                in.readFully(token);
                Track track = new Track(in.readUTF(), in.readUTF());
                if (!host.equals(remote.getInetAddress().getHostAddress())) {
                    out.writeBoolean(false);
                } else {
                    Peer peer = new Peer(Peer.parseAddress(host), token, pin, true);
                    out.writeBoolean(source.playFrom(peer, track, position));
                }
            }
            out.flush();
        }

        private static void sendStream(Source source, String id, long offset, long count, DataOutputStream out)
                throws IOException {
            if (offset < 0 || count < -1) throw new IOException("Invalid audio range.");
            long size = source.length(id);
            try (InputStream track = source.open(id)) {
                if (track == null || (size >= 0 && offset > size)) {
                    out.writeBoolean(false);
                    return;
                }
                long remainingOffset = offset;
                while (remainingOffset > 0) {
                    long skipped = track.skip(remainingOffset);
                    if (skipped > 0) remainingOffset -= skipped;
                    else if (track.read() == -1) {
                        out.writeBoolean(false);
                        return;
                    } else remainingOffset--;
                }
                out.writeBoolean(true);
                out.writeLong(size);
                out.flush();
                sendChunks(track, count, out);
            }
        }

        private static void sendArtwork(Source source, String id, DataOutputStream out) throws IOException {
            byte[] image = source.artwork(id);
            int size = image == null || image.length > MAX_ARTWORK ? 0 : image.length;
            out.writeInt(size);
            if (size > 0) out.write(image);
        }

        private static void sendTracks(DataOutputStream out, List<Track> tracks) throws IOException {
            int count = Math.min(MAX_TRACKS, tracks.size());
            out.writeInt(count);
            for (int i = 0; i < count; i++) {
                Track track = tracks.get(i);
                out.writeUTF(track.id);
                out.writeUTF(track.title);
            }
        }

        private static void sendAudio(Source source, String id, DataOutputStream out) throws IOException {
            try (InputStream track = source.open(id)) {
                out.writeBoolean(track != null);
                if (track != null) sendChunks(track, -1, out);
            }
        }

        private static void sendChunks(InputStream track, long count, DataOutputStream out) throws IOException {
            byte[] buffer = new byte[32 * 1024];
            long remaining = count < 0 ? MAX_AUDIO : Math.min(count, MAX_AUDIO);
            while (remaining > 0) {
                int size = track.read(buffer, 0, (int) Math.min(remaining, buffer.length));
                if (size < 0) break;
                if (size == 0) continue;
                out.writeInt(size);
                out.write(buffer, 0, size);
                remaining -= size;
            }
            if ((count < 0 || count > MAX_AUDIO) && remaining == 0 && track.read() != -1) {
                throw new IOException("Track exceeds sharing limit.");
            }
            out.writeInt(0);
        }

        @Override public void close() {
            closed = true;
            try { server.close(); } catch (IOException ignored) { }
            for (SSLSocket socket : active) {
                try { socket.close(); } catch (IOException ignored) { }
            }
            requests.shutdownNow();
            worker.shutdownNow();
        }
    }

    public static final class OutputGrant {
        private final String address;
        private final byte[] fingerprint;
        private final byte[] token;
        private final Track track;

        OutputGrant(String address, byte[] fingerprint, byte[] token, Track track) {
            this.address = address;
            this.fingerprint = fingerprint;
            this.token = token;
            this.track = track;
        }
    }

    private static void writeText(DataOutputStream out, String text) throws IOException {
        byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (bytes.length > MAX_LISTENING) throw new IOException("Listening history is too large to sync.");
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readText(DataInputStream in) throws IOException {
        int size = in.readInt();
        if (size < 0 || size > MAX_LISTENING) throw new IOException("Invalid listening history size.");
        byte[] bytes = new byte[size];
        in.readFully(bytes);
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String tokenKey(byte[] token) {
        return java.util.Arrays.toString(token);
    }

    public static final class Audio extends InputStream {
        private final SSLSocket socket;
        private final DataInputStream input;
        public final long totalLength;
        private int chunk;
        private long received;
        private boolean ended;
        private final byte[] one = new byte[1];

        Audio(SSLSocket socket, DataInputStream input, long totalLength) {
            this.socket = socket;
            this.input = input;
            this.totalLength = totalLength;
        }

        @Override public int read() throws IOException {
            return read(one, 0, 1) == -1 ? -1 : one[0] & 0xff;
        }

        @Override public int read(byte[] bytes, int offset, int length) throws IOException {
            if (length == 0) return 0;
            if (ended) return -1;
            if (chunk == 0) {
                chunk = input.readInt();
                if (chunk < 0 || chunk > 32 * 1024 || (received += chunk) > MAX_AUDIO) {
                    throw new IOException("Invalid shared audio block.");
                }
                if (chunk == 0) {
                    ended = true;
                    return -1;
                }
            }
            int count = Math.min(length, chunk);
            input.readFully(bytes, offset, count);
            chunk -= count;
            return count;
        }

        @Override public void close() throws IOException { socket.close(); }
    }

    public static final class Peer {
        private final InetSocketAddress endpoint;
        private final byte[] secret;
        private final byte[] pin;
        private final SSLContext tls;
        private final boolean streamOnly;
        private int connectTimeoutMs = 10000;

        private Peer(InetSocketAddress endpoint, byte[] secret, byte[] expected, boolean streamOnly)
                throws GeneralSecurityException {
            this.endpoint = endpoint;
            this.secret = secret;
            this.streamOnly = streamOnly;
            this.pin = expected.clone();
            tls = tlsFor(expected);
        }

        public static Peer pair(String address, String code) throws IOException, GeneralSecurityException {
            InetSocketAddress endpoint = parseAddress(address.trim());
            String digits = code.replace(" ", "");
            if (!digits.matches("[0-9]{8}")) throw new IOException("Enter an eight-digit pairing code.");
            // This first socket carries only the PAKE until certificate and code are authenticated.
            try (SSLSocket socket = (SSLSocket) tlsFor(null).getSocketFactory().createSocket()) {
                socket.connect(endpoint, 5000);
                socket.setSoTimeout(10000);
                socket.startHandshake();
                byte[] actual = fingerprint((X509Certificate) socket.getSession().getPeerCertificates()[0]);
                DataInputStream in = new DataInputStream(socket.getInputStream());
                DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                out.writeInt(MAGIC);
                out.writeByte(PAIR);
                out.flush();
                LanPairing.authenticate(in, out, digits, actual, false);
                byte[] secret = new byte[32];
                in.readFully(secret);
                return new Peer(endpoint, secret, actual, false);
            }
        }

        /** Checks the address format and local-network range without opening a connection. */
        public static boolean isValidAddress(String address) {
            try {
                parseAddress(address.trim());
                return true;
            } catch (IOException invalid) {
                return false;
            }
        }

        /** Everything needed to reconnect. Contains the secret: store it privately. */
        public String save() {
            if (streamOnly) throw new IllegalStateException("A single-track grant cannot be saved.");
            return endpoint.getAddress().getHostAddress() + " " + hex(secret) + " " + hex(pin);
        }

        /** Public certificate identity for recognizing a freshly paired device. */
        public String recoveryIdentity() {
            return hex(pin);
        }

        /** Restores a saved pairing, optionally at a new address. Only the pinned device is trusted. */
        public static Peer restore(String saved, String address) throws IOException, GeneralSecurityException {
            String[] parts = saved.trim().split(" ");
            if (parts.length != 3) throw new IOException("Saved pairing is unreadable.");
            return new Peer(parseAddress(address == null ? parts[0] : address), unhex(parts[1]), unhex(parts[2]), false);
        }

        /** Shortens the wait for an answer, for scanning many addresses. */
        public Peer connectWithin(int milliseconds) {
            connectTimeoutMs = milliseconds;
            return this;
        }

        private static String hex(byte[] bytes) {
            StringBuilder text = new StringBuilder();
            for (byte b : bytes) text.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return text.toString();
        }

        private static byte[] unhex(String text) throws IOException {
            if (!text.matches("[0-9a-f]{64}")) throw new IOException("Saved pairing is unreadable.");
            byte[] bytes = new byte[32];
            for (int i = 0; i < 32; i++) bytes[i] = (byte) Integer.parseInt(text.substring(2 * i, 2 * i + 2), 16);
            return bytes;
        }

        private static InetSocketAddress parseAddress(String host) throws IOException {
            if (!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
                throw new IOException("Enter the sharing device’s local IPv4 address.");
            }
            String[] octets = host.split("\\.");
            byte[] ip = new byte[4];
            for (int i = 0; i < ip.length; i++) {
                int value = Integer.parseInt(octets[i]);
                if (value > 255) throw new IOException("Invalid local sharing address.");
                ip[i] = (byte) value;
            }
            InetAddress address = InetAddress.getByAddress(ip);
            if (!address.isSiteLocalAddress()) throw new IOException("The sharing address must be on your local network.");
            return new InetSocketAddress(address, PORT);
        }

        private static SSLContext tlsFor(byte[] expected) throws GeneralSecurityException {
            SSLContext tls = SSLContext.getInstance("TLS");
            tls.init(null, new TrustManager[]{new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] chain, String type)
                        throws CertificateException {
                    throw new CertificateException("Unexpected client certificate.");
                }
                @Override public void checkServerTrusted(X509Certificate[] chain, String type)
                        throws CertificateException {
                    try {
                        if (chain.length > 0 && (expected == null
                                || MessageDigest.isEqual(expected, fingerprint(chain[0])))) return;
                    } catch (GeneralSecurityException e) {
                        throw new CertificateException(e);
                    }
                    throw new CertificateException("The sharing device changed. Pair again.");
                }
                @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }}, null);
            return tls;
        }

        public List<Track> list() throws IOException {
            return requestTracks(CATALOG, null);
        }

        public List<Track> similar(Track track) throws IOException {
            return requestTracks(SIMILAR, track.id);
        }

        private List<Track> requestTracks(int kind, String id) throws IOException {
            try (SSLSocket socket = request(kind, id)) {
                DataInputStream in = new DataInputStream(socket.getInputStream());
                int count = in.readInt();
                if (count < 0 || count > MAX_TRACKS) throw new IOException("Invalid track count.");
                List<Track> tracks = new ArrayList<>(count);
                for (int i = 0; i < count; i++) tracks.add(new Track(in.readUTF(), in.readUTF()));
                return tracks;
            }
        }

        public void copy(Track track, OutputStream output) throws IOException {
            try (SSLSocket socket = request(AUDIO, track.id)) {
                DataInputStream in = new DataInputStream(socket.getInputStream());
                if (!in.readBoolean()) throw new IOException("This track is no longer available.");
                byte[] buffer = new byte[32 * 1024];
                long total = 0;
                for (int size; (size = in.readInt()) != 0; ) {
                    total += size;
                    if (size < 0 || size > buffer.length || total > MAX_AUDIO) {
                        throw new IOException("Invalid audio data or track exceeds sharing limit.");
                    }
                    in.readFully(buffer, 0, size);
                    output.write(buffer, 0, size);
                }
            }
        }

        public Audio open(Track track, long offset, long count) throws IOException {
            SSLSocket socket = request(STREAM, track.id, offset, count);
            try {
                DataInputStream in = new DataInputStream(socket.getInputStream());
                if (!in.readBoolean()) throw new IOException("Shared track is unavailable at this position.");
                long length = in.readLong();
                if (length < -1) throw new IOException("Invalid track length.");
                return new Audio(socket, in, length);
            } catch (IOException e) {
                socket.close();
                throw e;
            }
        }

        public byte[] artwork(Track track) throws IOException {
            try (SSLSocket socket = request(ARTWORK, track.id)) {
                DataInputStream in = new DataInputStream(socket.getInputStream());
                int size = in.readInt();
                if (size < 0 || size > MAX_ARTWORK) throw new IOException("Invalid artwork size.");
                if (size == 0) return null;
                byte[] image = new byte[size];
                in.readFully(image);
                return image;
            }
        }

        public boolean supportsOutput() { return !streamOnly; }

        /** Controls the other device's player and returns its state. Needs the pairing secret. */
        public String player(int action, long value) throws IOException {
            if (streamOnly) throw new IOException("This connection cannot control playback.");
            try (SSLSocket socket = request(REMOTE_PLAYER, null, action, value)) {
                String reply = readText(new DataInputStream(socket.getInputStream()));
                if (reply.isEmpty()) throw new IOException("The other device cannot be controlled.");
                return reply;
            }
        }

        /** Dates, sizes and lengths of the shared songs. Needs the pairing secret. */
        public String details() throws IOException {
            if (streamOnly) throw new IOException("This connection cannot read song details.");
            try (SSLSocket socket = request(DETAILS, null)) {
                String reply = readText(new DataInputStream(socket.getInputStream()));
                if (reply.isEmpty()) throw new IOException("The other device cannot describe its songs.");
                return reply;
            }
        }

        /** Reads or changes the other device's playlists. Needs the pairing secret. */
        public String playlists(String operation) throws IOException {
            if (streamOnly) throw new IOException("This connection cannot use playlists.");
            try (SSLSocket socket = request(PLAYLISTS, null)) {
                DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                writeText(out, operation);
                out.flush();
                String reply = readText(new DataInputStream(socket.getInputStream()));
                if (reply.isEmpty()) throw new IOException("The other device cannot share playlists.");
                return reply;
            }
        }

        /** Swaps listening histories. Needs the pairing secret, never a single-track grant. */
        public String syncListening(String mine) throws IOException {
            if (streamOnly) throw new IOException("This connection cannot sync listening history.");
            try (SSLSocket socket = request(SYNC_LISTENING, null)) {
                DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                writeText(out, mine);
                out.flush();
                String reply = readText(new DataInputStream(socket.getInputStream()));
                if (reply.isEmpty()) throw new IOException("The other device cannot sync listening history.");
                return reply;
            }
        }

        public boolean playFrom(OutputGrant grant, long positionMs) throws IOException {
            if (streamOnly) return false;
            InetAddress local = parseAddress(grant.address).getAddress();
            try (SSLSocket socket = request(local, PLAY_FROM_PEER, null, positionMs)) {
                DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                out.writeUTF(grant.address);
                out.write(grant.fingerprint);
                out.write(grant.token);
                out.writeUTF(grant.track.id);
                out.writeUTF(grant.track.title);
                out.flush();
                return new DataInputStream(socket.getInputStream()).readBoolean();
            }
        }

        public boolean playOnSource(Track track, long positionMs) throws IOException {
            try (SSLSocket socket = request(PLAY_HERE, track.id, positionMs)) {
                return new DataInputStream(socket.getInputStream()).readBoolean();
            }
        }

        private SSLSocket request(int kind, String id, long... extra) throws IOException {
            return request(null, kind, id, extra);
        }

        private SSLSocket request(InetAddress local, int kind, String id, long... extra) throws IOException {
            SSLSocket socket = (SSLSocket) tls.getSocketFactory().createSocket();
            try {
                if (local != null) socket.bind(new InetSocketAddress(local, 0));
                socket.connect(endpoint, connectTimeoutMs);
                socket.setSoTimeout(kind == SIMILAR ? 120000 : 20000);
                socket.startHandshake();
                DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                out.writeInt(MAGIC);
                out.writeByte(kind);
                out.write(secret);
                if (id != null) out.writeUTF(id);
                for (long value : extra) out.writeLong(value);
                out.flush();
                return socket;
            } catch (IOException | RuntimeException e) {
                socket.close();
                throw e;
            }
        }
    }

    private static byte[] fingerprint(X509Certificate cert) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
    }

}
