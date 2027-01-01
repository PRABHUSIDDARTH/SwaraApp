package com.psthetech.swara.ui.sharing;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.psthetech.swara.R;
import com.psthetech.swara.SwaraApplication;
import com.psthetech.swara.data.repository.ArtworkRepository;
import com.psthetech.swara.data.repository.MusicRepository;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.lan.LanLibrary;
import com.psthetech.swara.ui.MainActivity;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A user-started sharing session that outlives individual screens and the activity. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class PhoneSharingService extends Service {
    private static final String CHANNEL = "swara_library_sharing";
    private static final int NOTIFICATION = 4230;
    private static final String START = "com.psthetech.swara.SHARE_LIBRARY";
    private static final String STOP = "com.psthetech.swara.STOP_SHARING_LIBRARY";
    private static final String ADDRESS = "address";

    enum Phase { IDLE, STARTING, SHARING, FAILED }

    static final class State {
        final Phase phase;
        final String address;
        final String code;

        State(Phase phase, String address, String code) {
            this.phase = phase;
            this.address = address;
            this.code = code;
        }
    }

    private static final MutableLiveData<State> STATE =
            new MutableLiveData<>(new State(Phase.IDLE, null, null));
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private static volatile LanLibrary.Server serving;
    private LanLibrary.Server server;
    private com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.MediaController> player;
    private volatile Map<String, Song> sharedSongs = java.util.Collections.emptyMap();

    @androidx.annotation.Nullable static LanLibrary.OutputGrant outputGrant(long songId, String title) {
        LanLibrary.Server active = serving;
        return active == null ? null : active.grant(new LanLibrary.Track(Long.toString(songId), title));
    }

    static boolean isSharing() { return serving != null; }
    private boolean starting;
    private boolean stopped;
    /** Longer than the computer's slowest status interval. */
    private static final long LINGER_MS = 20_000;
    private static final long LONGEST_REQUEST_MS = 10 * 60_000;
    private android.os.PowerManager.WakeLock cpuAwake;
    private int requestsRunning;

    static LiveData<State> state() { return STATE; }

    static void start(Context context, String address) {
        ContextCompat.startForegroundService(context,
                new Intent(context, PhoneSharingService.class).setAction(START).putExtra(ADDRESS, address));
    }

    static void stop(Context context) {
        context.stopService(new Intent(context, PhoneSharingService.class));
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (server != null || starting) return START_NOT_STICKY;
        String address = intent.getStringExtra(ADDRESS);
        if (address == null || !START.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        ServiceCompat.startForeground(this, NOTIFICATION, notification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        starting = true;
        var token = new androidx.media3.session.SessionToken(this,
                new android.content.ComponentName(this, com.psthetech.swara.service.SwaraPlaybackService.class));
        player = new androidx.media3.session.MediaController.Builder(this, token).buildAsync();
        STATE.setValue(new State(Phase.STARTING, null, null));
        SwaraApplication.getInstance().getIoExecutor().execute(() -> {
            try {
                LanLibrary.Server launched = createServer(address);
                main.post(() -> {
                    if (stopped) {
                        launched.close();
                        return;
                    }
                    starting = false;
                    server = launched;
                    serving = launched;
                    STATE.setValue(new State(Phase.SHARING, server.address(), server.code()));
                });
            } catch (Exception e) {
                Log.w("PhoneSharing", "Could not start library sharing", e);
                main.post(() -> {
                    if (stopped) return;
                    STATE.setValue(new State(Phase.FAILED, null, null));
                    stopSelf();
                });
            }
        });
        return START_NOT_STICKY;
    }

    /**
     * Holds the CPU awake while a paired computer is using this phone, and for a moment after, so the
     * phone can sleep once the computer stops asking. Every acquire has a timeout.
     */
    private synchronized Runnable stayReachable() {
        if (cpuAwake == null) {
            cpuAwake = getSystemService(android.os.PowerManager.class)
                    .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "swara:sharing");
            cpuAwake.setReferenceCounted(false);
        }
        requestsRunning++;
        cpuAwake.acquire(LONGEST_REQUEST_MS);
        return () -> {
            synchronized (PhoneSharingService.this) {
                // Acquiring again replaces the long timeout with the short one.
                if (--requestsRunning == 0 && !stopped) cpuAwake.acquire(LINGER_MS);
            }
        };
    }

    private LanLibrary.Server createServer(String address) throws Exception {
        Context app = getApplicationContext();
        List<LanLibrary.Track> catalog = new ArrayList<>();
        Map<String, Uri> sources = new HashMap<>();
        Map<String, Song> songs = new HashMap<>();
        for (Song song : new MusicRepository(app).loadAllSongsBlocking()) {
            String id = Long.toString(song.getId());
            String label = song.getTitle() + " · " + song.getArtist();
            if (song.getAlbum() != null && !song.getAlbum().trim().isEmpty()
                    && !song.getAlbum().equalsIgnoreCase("unknown")) {
                label += " · " + song.getAlbum().trim();
            }
            catalog.add(new LanLibrary.Track(id, label));
            sources.put(id, ArtworkRepository.getSongUri(song.getId()));
            songs.put(id, song);
        }
        sharedSongs = songs;
        return AndroidSharingIdentity.serve(app, address, new LanLibrary.Source() {
            @Override public List<LanLibrary.Track> tracks() { return catalog; }
            @Override public Runnable busy() { return stayReachable(); }
            @Override public String player(int action, long value) throws IOException {
                return remotePlayer(action, value);
            }
            @Override public String details() throws IOException {
                return songDetails(app, sharedSongs);
            }
            @Override public String playlists(String operation) throws IOException {
                return PeerPlaylists.apply(operation, sharedSongs);
            }
            @Override public String syncListening(String fromPc) throws IOException {
                return com.psthetech.swara.wrapped.PeerListening.exchange(app, fromPc);
            }
            @Override public InputStream open(String id) throws IOException {
                Uri uri = sources.get(id);
                return uri == null ? null : app.getContentResolver().openInputStream(uri);
            }
            @Override public long length(String id) throws IOException {
                Uri uri = sources.get(id);
                if (uri == null) return -1;
                try (var cursor = app.getContentResolver().query(uri,
                        new String[]{android.provider.OpenableColumns.SIZE}, null, null, null)) {
                    if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getLong(0);
                } catch (IllegalArgumentException ignored) { }
                try (var descriptor = app.getContentResolver().openAssetFileDescriptor(uri, "r")) {
                    return descriptor == null ? -1 : descriptor.getLength();
                }
            }

            @Override public byte[] artwork(String id) throws IOException {
                Song song = sharedSongs.get(id);
                if (song == null) return null;
                var custom = new ArtworkRepository(app).getCustomArtworkStore().getArtworkFile(song.getId());
                android.graphics.Bitmap thumbnail = null;
                if (custom != null && custom.isFile()) {
                    android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    android.graphics.BitmapFactory.decodeFile(custom.getAbsolutePath(), bounds);
                    android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
                    options.inSampleSize = Math.max(1, Math.max(bounds.outWidth, bounds.outHeight) / 400);
                    thumbnail = android.graphics.BitmapFactory.decodeFile(custom.getAbsolutePath(), options);
                } else if (Build.VERSION.SDK_INT >= 29) {
                    try {
                        thumbnail = app.getContentResolver().loadThumbnail(sources.get(id), new android.util.Size(400, 400), null);
                    } catch (IOException | RuntimeException ignored) { }
                }
                if (thumbnail == null) {
                    var metadata = new android.media.MediaMetadataRetriever();
                    try {
                        metadata.setDataSource(app, sources.get(id));
                        byte[] image = metadata.getEmbeddedPicture();
                        if (image != null && image.length > 0 && image.length <= 12 * 1024 * 1024) {
                            var bounds = new android.graphics.BitmapFactory.Options();
                            bounds.inJustDecodeBounds = true;
                            android.graphics.BitmapFactory.decodeByteArray(image, 0, image.length, bounds);
                            var options = new android.graphics.BitmapFactory.Options();
                            options.inSampleSize = Math.max(1, Math.max(bounds.outWidth, bounds.outHeight) / 400);
                            thumbnail = android.graphics.BitmapFactory.decodeByteArray(image, 0, image.length, options);
                        }
                    } catch (RuntimeException ignored) {
                    } finally {
                        metadata.release();
                    }
                }
                if (thumbnail == null) return null;
                try (var output = new java.io.ByteArrayOutputStream()) {
                    return thumbnail.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, output)
                            ? output.toByteArray() : null;
                } finally {
                    thumbnail.recycle();
                }
            }

            @Override public boolean play(String id, long positionMs) {
                Song song = sharedSongs.get(id);
                return song != null && withPlayer(controller -> {
                    controller.setMediaItem(com.psthetech.swara.service.MediaItemFactory.toMediaItem(app, song), positionMs);
                    controller.prepare();
                    controller.play();
                });
            }

            @Override public boolean playFrom(LanLibrary.Peer peer, LanLibrary.Track track, long positionMs) {
                return withPlayer(controller -> {
                    android.net.Uri uri = SharedAudioDataSource.register(peer, track);
                    android.os.Bundle args = new android.os.Bundle();
                    args.putString(com.psthetech.swara.service.SwaraPlaybackService.EXTRA_SHARED_FILE, uri.toString());
                    args.putString(com.psthetech.swara.service.SwaraPlaybackService.EXTRA_SHARED_TITLE, track.title);
                    args.putLong(com.psthetech.swara.service.SwaraPlaybackService.EXTRA_SHARED_POSITION, positionMs);
                    var result = controller.sendCustomCommand(new androidx.media3.session.SessionCommand(
                            com.psthetech.swara.service.SwaraPlaybackService.COMMAND_PLAY_SHARED_TRACK,
                            android.os.Bundle.EMPTY), args);
                    result.addListener(() -> {
                        try {
                            if (result.get().resultCode == androidx.media3.session.SessionResult.RESULT_SUCCESS) return;
                        } catch (Exception ignored) { }
                        SharedAudioDataSource.release(uri);
                    }, androidx.core.content.ContextCompat.getMainExecutor(app));
                });
            }
        });
    }

    private static String songDetails(Context app, Map<String, Song> songs) throws IOException {
        Map<String, Long> sizes = new HashMap<>();
        try (var cursor = app.getContentResolver().query(
                android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                new String[]{android.provider.MediaStore.Audio.Media._ID,
                        android.provider.MediaStore.Audio.Media.SIZE}, null, null, null)) {
            while (cursor != null && cursor.moveToNext()) {
                sizes.put(Long.toString(cursor.getLong(0)), cursor.getLong(1));
            }
        }
        try {
            var result = new org.json.JSONObject();
            for (Map.Entry<String, Song> entry : songs.entrySet()) {
                Song song = entry.getValue();
                Long size = sizes.get(entry.getKey());
                result.put(entry.getKey(), new org.json.JSONArray()
                        .put(song.getDateAdded() * 1000)
                        .put(size == null ? 0 : size.longValue())
                        .put(song.getDuration()));
            }
            return result.toString();
        } catch (org.json.JSONException e) {
            throw new IOException("Could not describe songs.", e);
        }
    }

    /** Runs on a sharing thread; the controller itself is only touched on the main thread. */
    private String remotePlayer(int action, long value) throws IOException {
        String[] state = new String[1];
        boolean done = withPlayer(controller -> {
            if (action == LanLibrary.TOGGLE) {
                if (controller.isPlaying()) controller.pause();
                else controller.play();
            } else if (action == LanLibrary.NEXT) {
                controller.seekToNext();
            } else if (action == LanLibrary.PREVIOUS) {
                controller.seekToPrevious();
            } else if (action == LanLibrary.PAUSE) {
                controller.pause();
            } else if (action == LanLibrary.SEEK) {
                controller.seekTo(Math.max(0, value));
            }
            var metadata = controller.getMediaMetadata();
            try {
                state[0] = new org.json.JSONObject()
                        .put("title", metadata.title == null ? "" : metadata.title.toString())
                        .put("artist", metadata.artist == null ? "" : metadata.artist.toString())
                        .put("playing", controller.isPlaying())
                        .put("positionMs", Math.max(0, controller.getCurrentPosition()))
                        .put("durationMs", Math.max(0, controller.getDuration()))
                        .toString();
            } catch (org.json.JSONException e) {
                throw new IllegalStateException(e);
            }
        });
        if (!done || state[0] == null) throw new IOException("The phone player is unavailable.");
        return state[0];
    }

    private boolean withPlayer(java.util.function.Consumer<androidx.media3.session.MediaController> action) {
        try {
            var controller = player.get(3, java.util.concurrent.TimeUnit.SECONDS);
            java.util.concurrent.FutureTask<Boolean> task = new java.util.concurrent.FutureTask<>(() -> {
                if (stopped || !controller.isConnected()) return false;
                action.accept(controller);
                return true;
            });
            main.post(task);
            try { return task.get(3, java.util.concurrent.TimeUnit.SECONDS); }
            finally { task.cancel(false); }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private Notification notification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL, getString(R.string.lan_title), NotificationManager.IMPORTANCE_LOW));
        }
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, PhoneSharingService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_queue_music)
                .setContentTitle(getString(R.string.lan_notification))
                .setContentText(getString(R.string.lan_sharing))
                .setContentIntent(open)
                .addAction(0, getString(R.string.lan_stop_sharing), stop)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .build();
    }

    @Override public void onDestroy() {
        stopped = true;
        if (serving == server) serving = null;
        if (server != null) server.close();
        synchronized (this) {
            if (cpuAwake != null && cpuAwake.isHeld()) cpuAwake.release();
        }
        if (player != null) androidx.media3.session.MediaController.releaseFuture(player);
        State state = STATE.getValue();
        if (state != null && state.phase != Phase.FAILED) {
            STATE.setValue(new State(Phase.IDLE, null, null));
        }
        super.onDestroy();
    }
}
