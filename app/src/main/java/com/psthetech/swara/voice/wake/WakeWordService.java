package com.psthetech.swara.voice.wake;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.psthetech.swara.BuildConfig;
import com.psthetech.swara.R;
import com.psthetech.swara.ui.MainActivity;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;
import com.psthetech.swara.voice.VoiceLibrary;
import com.psthetech.swara.voice.VoiceModels;
import com.psthetech.swara.voice.audio.EnergyVad;
import com.psthetech.swara.voice.audio.MicSource;
import com.psthetech.swara.voice.exec.ViewModelVoicePlayback;
import com.psthetech.swara.voice.exec.VoiceCommandExecutor;
import com.psthetech.swara.voice.exec.VoiceOutcome;
import com.psthetech.swara.voice.intent.IntentParser;
import com.psthetech.swara.voice.intent.VoiceIntent;
import com.psthetech.swara.voice.intent.VoiceLexicon;
import com.psthetech.swara.voice.match.Candidate;
import com.psthetech.swara.voice.match.LibraryIndex;
import com.psthetech.swara.voice.session.VoiceState;
import com.psthetech.swara.voice.stt.SecondListener;
import com.psthetech.swara.voice.stt.SystemStt;
import com.psthetech.swara.voice.tts.SystemTtsVoice;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Hands-free "Hey Swara", also with the screen off. {@link WakePipeline} picks out what may be the
 * wake phrase, the phone's on-device recogniser reads it, and only a confirmed one is acted on.
 * Nothing is stored or sent. Runs only while the user has it switched on, behind a visible
 * notification, and lets go of the microphone during calls and while another app records.
 */
@RequiresApi(33)
public final class WakeWordService extends Service {
    private static final String TAG = "SwaraWake";
    private static final String CHANNEL = "swara_wake_word";
    private static final String ENABLED = "hey_swara";
    private static final String STOP = "com.psthetech.swara.STOP_HEY_SWARA";
    private static final int NOTIFICATION = 4231;
    private static final long FOLLOW_UP_MS = 8000;
    private static final long SPEECH_BASE_MS = 4000;
    private static final long SPEECH_PER_CHAR_MS = 120;
    private static final long FIRST_MIC_RETRY_MS = 2000;
    private static final long LONGEST_MIC_RETRY_MS = 60_000;
    private static final int MAX_MIC_RETRIES = 10;
    /** Samsung's system apps record in bursts of about a second; those are not worth a pause. */
    private static final long MIC_TAKEN_AFTER_MS = 2000;
    private static final int SOURCE_HOTWORD = 1999; // MediaRecorder.AudioSource.HOTWORD, hidden in the SDK

    // Reasons to leave the microphone alone; several can hold at once.
    private static final int IN_CALL = 1, MIC_TAKEN = 2, SAVING_BATTERY = 4;

    /** What the user should see. {@code choose} and {@code cancel} act on it from the main thread. */
    public static final class Status {
        static final Status IDLE = new Status(VoiceState.IDLE, null, 0f, c -> {}, () -> {});

        @NonNull public final VoiceState state;
        @Nullable public final VoiceOutcome outcome;
        public final float level;
        @NonNull public final Consumer<Candidate> choose;
        @NonNull public final Runnable cancel;

        Status(@NonNull VoiceState state, @Nullable VoiceOutcome outcome, float level,
               @NonNull Consumer<Candidate> choose, @NonNull Runnable cancel) {
            this.state = state;
            this.outcome = outcome;
            this.level = level;
            this.choose = choose;
            this.cancel = cancel;
        }
    }

    private static final MutableLiveData<Status> STATUS = new MutableLiveData<>(Status.IDLE);

    private static volatile boolean running;
    private static volatile boolean held;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    @Nullable private volatile WakePipeline pipeline; // null until the model has been looked for
    @Nullable private volatile WakeDetector detector;
    private volatile boolean detectorLost;
    private volatile boolean busy;
    private volatile VoiceState shown = VoiceState.IDLE;
    /** Goes up when a reply ends or the user cancels; results from an older turn are dropped. */
    private volatile int turn;
    /** The microphone was off, so what the pipeline remembers is old. */
    private volatile boolean stale;
    private int paused;
    private int micRetries;
    private long micStartedAt;

    private MicSource mic;
    private volatile SystemStt stt;
    private PlaybackViewModel playback;
    private VoiceCommandExecutor executor;
    private SystemTtsVoice voice;
    private ToneGenerator tone;
    private volatile boolean awaitingCommand;
    private long followUpEnds; // 0 when no reply is awaited
    @Nullable private Candidate awaitingYes;
    private final Runnable giveUp = this::endFollowUp;
    private final Runnable startMic = this::startMic;

    private AudioManager audio;
    private final AudioManager.OnModeChangedListener onMode =
            mode -> pause(IN_CALL, mode != AudioManager.MODE_NORMAL);
    private final AudioManager.AudioRecordingCallback onRecording = new AudioManager.AudioRecordingCallback() {
        @Override public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
            main.removeCallbacks(micTaken);
            if (!isMicTaken(configs)) pause(MIC_TAKEN, false);
            else main.postDelayed(micTaken, MIC_TAKEN_AFTER_MS);
        }
    };
    private final Runnable micTaken = () -> pause(MIC_TAKEN, isMicTaken(audio.getActiveRecordingConfigurations()));
    private final BroadcastReceiver onPowerSave = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            pause(SAVING_BATTERY, isSavingBattery());
        }
    };
    /** Kept in a field: preferences hold their listeners weakly. */
    private final SharedPreferences.OnSharedPreferenceChangeListener onPreference = (prefs, key) -> {
        if (VoiceModels.SPEECH_LANGUAGE.equals(key)) stt = newStt();
    };

    @NonNull public static LiveData<Status> status() {
        return STATUS;
    }

    public static boolean isSupported(@NonNull Context context) {
        return SystemStt.isAvailable(context);
    }

    public static boolean isEnabled(@NonNull Context context) {
        return preferences(context).getBoolean(ENABLED, false);
    }

    public static void setEnabled(@NonNull Context context, boolean enabled) {
        preferences(context).edit().putBoolean(ENABLED, enabled).apply();
        if (enabled) startIfEnabled(context);
        else context.stopService(new Intent(context, WakeWordService.class));
    }

    /** Call while the app is on screen: Android forbids starting a microphone service otherwise. */
    public static void startIfEnabled(@NonNull Context context) {
        if (!canListen(context)) {
            if (running) context.stopService(new Intent(context, WakeWordService.class));
            return;
        }
        if (running || !isEnabled(context) || !isSupported(context)) return;
        ContextCompat.startForegroundService(context, new Intent(context, WakeWordService.class));
    }

    private static boolean canListen(Context context) {
        return context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    /** Set while the mic button is in use, so one command is not handled twice. */
    public static void hold(boolean hold) {
        held = hold;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(VoiceModels.PREFERENCES, Context.MODE_PRIVATE);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            preferences(this).edit().putBoolean(ENABLED, false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!canListen(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        try {
            ServiceCompat.startForeground(this, NOTIFICATION, notification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } catch (RuntimeException refused) {
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        stt = newStt();
        preferences(this).registerOnSharedPreferenceChangeListener(onPreference);
        playback = new PlaybackViewModel(getApplication());
        executor = new VoiceCommandExecutor(new ViewModelVoicePlayback(playback), new Random());
        voice = new SystemTtsVoice(this);
        try {
            tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 70);
        } catch (RuntimeException unavailable) {
            tone = null;
        }
        mic = new MicSource(this);
        worker.execute(this::loadDetector);

        audio = getSystemService(AudioManager.class);
        audio.addOnModeChangedListener(getMainExecutor(), onMode);
        audio.registerAudioRecordingCallback(onRecording, main);
        ContextCompat.registerReceiver(this, onPowerSave,
                new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED);
        paused = (audio.getMode() != AudioManager.MODE_NORMAL ? IN_CALL : 0)
                | (isMicTaken(audio.getActiveRecordingConfigurations()) ? MIC_TAKEN : 0);
        if (paused == 0) startMic();
        else showNotification();
        return START_NOT_STICKY;
    }

    private SystemStt newStt() {
        String language = preferences(this).getString(VoiceModels.SPEECH_LANGUAGE, "");
        return new SystemStt(this, language, () -> hints(language));
    }

    private void loadDetector() {
        WakeDetector loaded = WakeNetDetector.load(getAssets());
        detector = loaded;
        if (!running) {
            if (loaded != null) loaded.close();
            return;
        }
        if (BuildConfig.DEBUG) Log.d(TAG, "wake-word model: " + (loaded != null));
        pipeline = new WakePipeline(loaded, MicSource.FRAME, new WakePipeline.Listener() {
            @Override public void onTriggered() {
                main.post(() -> {
                    if (!running || paused != 0 || held) return;
                    playback.duckForVoice();
                    show(VoiceState.LISTENING, null, 0f);
                });
            }

            @Override public void onUtterance(@NonNull float[] audio, boolean triggered) {
                busy = true;
                int now = turn;
                main.post(() -> {
                    if (shown == VoiceState.LISTENING) show(VoiceState.THINKING, null, 0f);
                });
                worker.execute(() -> transcribe(audio, triggered, now));
            }

            @Override public void onDetectorLost(@NonNull Exception cause) {
                Log.w(TAG, "wake-word model failed", cause);
                detectorLost = true;
                main.post(() -> pause(SAVING_BATTERY, isSavingBattery()));
            }
        });
        main.post(() -> pause(SAVING_BATTERY, isSavingBattery()));
    }

    // --- microphone ---

    private void onFrame(float[] frame) {
        WakePipeline p = pipeline;
        if (p == null) return;
        if (stale || busy || held) {
            stale = false;
            p.reset();
            if (busy || held) return;
        }
        p.push(frame);
        if (shown == VoiceState.LISTENING) {
            float level = EnergyVad.rms(frame);
            main.post(() -> {
                if (shown == VoiceState.LISTENING) show(VoiceState.LISTENING, null, level);
            });
        }
    }

    // --- what the user sees ---

    private void show(VoiceState state, @Nullable VoiceOutcome outcome, float level) {
        boolean changed = state != shown || state == VoiceState.REPLY;
        shown = state;
        STATUS.setValue(state == VoiceState.IDLE ? Status.IDLE
                : new Status(state, outcome, level, this::choose, this::cancel));
        if (changed && running) showNotification();
    }

    private void choose(Candidate candidate) {
        if (!running || paused != 0) return;
        voice.stop();
        clearFollowUp();
        reply(executor.choose(candidate));
    }

    private void cancel() {
        if (!running) return;
        turn++;
        stale = true; // whatever is being recorded is not wanted either
        busy = false;
        voice.stop();
        clearFollowUp();
        unduck();
    }

    private void startMic() {
        main.removeCallbacks(startMic);
        if (!running || paused != 0) return;
        stale = true;
        micStartedAt = SystemClock.elapsedRealtime();
        if (!mic.start(new MicSource.Listener() {
            @Override public void onFrame(float[] frame) { WakeWordService.this.onFrame(frame); }
            @Override public void onError(Exception e) { main.post(WakeWordService.this::retryMic); }
        })) retryMic();
    }

    /**
     * Waits and tries again rather than stopping: a microphone service cannot be started again
     * until the user next opens the app.
     */
    private void retryMic() {
        if (!running || paused != 0) return;
        if (SystemClock.elapsedRealtime() - micStartedAt > LONGEST_MIC_RETRY_MS) micRetries = 0;
        if (micRetries >= MAX_MIC_RETRIES) {
            stopSelf();
            return;
        }
        mic.stop();
        long wait = Math.min(LONGEST_MIC_RETRY_MS, FIRST_MIC_RETRY_MS << micRetries++);
        main.removeCallbacks(startMic);
        main.postDelayed(startMic, wait);
    }

    private void pause(int reason, boolean on) {
        int now = on ? paused | reason : paused & ~reason;
        if (!running || now == paused) return;
        boolean wasListening = paused == 0;
        paused = now;
        if (now == 0) {
            micRetries = 0;
            startMic();
        } else if (wasListening) {
            main.removeCallbacks(startMic);
            mic.stop();
            clearFollowUp();
            unduck();
        }
        showNotification();
    }

    /** Without the wake-word model every sound costs a recognition, too much for battery saver. */
    private boolean isSavingBattery() {
        return (detector == null || detectorLost) && getSystemService(PowerManager.class).isPowerSaveMode();
    }

    @android.annotation.SuppressLint("WrongConstant") // System recording configurations can report the hidden HOTWORD source.
    private boolean isMicTaken(List<AudioRecordingConfiguration> configs) {
        if (held) return false; // Swara's own mic button
        int own = mic.audioSessionId();
        for (AudioRecordingConfiguration c : configs) {
            // The phone's own always-on hotword is not somebody using the microphone.
            if (c.getClientAudioSessionId() != own && !c.isClientSilenced()
                    && c.getClientAudioSource() != SOURCE_HOTWORD) return true;
        }
        return false;
    }

    // --- one utterance ---

    private void transcribe(float[] audio, boolean triggered, int now) {
        SystemStt recognizer = stt;
        String heard = null;
        try {
            heard = recognizer.transcribe(audio);
            if (heard.isEmpty() && awaitingCommand && now == turn) heard = listenAgain("", audio);
        } catch (Exception failed) {
            if (BuildConfig.DEBUG) Log.d(TAG, "recogniser failed", failed);
            // The phone may not have the chosen language offline; English still knows the wake phrase.
            if (recognizer == stt) stt = new SystemStt(this, "", () -> hints(""));
        }
        String result = heard;
        boolean hey = recognizer.openedWithHey();
        main.post(() -> {
            if (now == turn) onHeard(result, hey, triggered, audio);
        });
    }

    /** @param heard one guess per line, or null when the recogniser failed. */
    private void onHeard(@Nullable String heard, boolean openedWithHey, boolean triggered, float[] audio) {
        if (!running) return;
        busy = false;
        if (BuildConfig.DEBUG && heard != null) {
            Log.d(TAG, "heard='" + heard.replace('\n', '|') + "' hey=" + openedWithHey
                    + " triggered=" + triggered);
        }
        if (heard == null || held || paused != 0) {
            // Says nothing about whether the phrase was spoken, so the detector is not blamed.
            if (triggered) unduck();
            else stopWaitingIfLate();
            return;
        }
        List<String> commands = commands(heard, openedWithHey, triggered);
        boolean woken = !commands.isEmpty();
        WakePipeline p = pipeline;
        if (triggered && p != null) {
            if (woken) p.accepted();
            else p.rejected();
            if (BuildConfig.DEBUG) {
                Log.d(TAG, "woken=" + woken + " false=" + p.falseWakes() + " inferences=" + p.inferences());
            }
        }
        if (!woken) {
            if (triggered) unduck();
            else if (heard.isEmpty()) stopWaitingIfLate();
            else if (awaitingYes != null) confirm(heard);
            else if (awaitingCommand) run(heard, audio);
            return;
        }
        commands.removeIf(String::isEmpty);
        if (commands.isEmpty()) {
            // Only the name was said: chirp and take the next utterance as the command.
            awaitFollowUp();
            awaitingCommand = true;
            show(VoiceState.LISTENING, null, 0f);
            if (tone != null) tone.startTone(ToneGenerator.TONE_PROP_ACK, 150);
        } else {
            run(String.join("\n", commands), audio);
        }
    }

    /** What was asked in each guess that has the wake phrase ("" for the phrase alone). */
    private static List<String> commands(String heard, boolean openedWithHey, boolean triggered) {
        List<String> commands = new ArrayList<>();
        if (heard.isEmpty()) return commands;
        String[] guesses = heard.split("\n");
        for (String guess : guesses) {
            String command = triggered ? WakePhrase.commandAfterTrigger(guess) : WakePhrase.command(guess);
            if (command != null) commands.add(command);
        }
        // Short commands lose the name in the final text: "Hey Swara pause" arrives as "pause".
        // Then act only on playback controls, because lyrics often open with "hey" too.
        if (commands.isEmpty() && (openedWithHey || triggered) && isPlaybackControl(guesses[0])) {
            commands.add(heard);
        }
        return commands;
    }

    private static boolean isPlaybackControl(String heard) {
        VoiceIntent intent = IntentParser.parse(heard);
        return intent.getType() != VoiceIntent.Type.UNKNOWN && intent.getQuery().isEmpty();
    }

    private void run(String command, float[] audio) {
        clearFollowUp();
        busy = true;
        int now = turn;
        show(VoiceState.THINKING, null, 0f);
        playback.duckForVoice();
        worker.execute(() -> {
            LibraryIndex index = libraryIndex();
            String guesses = VoiceCommandExecutor.isSure(command, index) ? command : listenAgain(command, audio);
            main.post(() -> {
                if (!running || now != turn) return;
                if (paused != 0) { // a call came in meanwhile
                    busy = false;
                    return;
                }
                reply(executor.handle(guesses, index));
            });
        });
    }

    /** Worker thread only. */
    private String listenAgain(String heard, float[] audio) {
        LibraryIndex index = libraryIndex();
        return SecondListener.get(this).addTo(heard, audio, guess -> VoiceCommandExecutor.namesSomething(guess, index));
    }

    private void confirm(String heard) {
        Candidate candidate = awaitingYes;
        clearFollowUp();
        if (candidate != null
                && VoiceLexicon.answer(heard.split("\n")[0]) == VoiceLexicon.Answer.YES) {
            reply(executor.choose(candidate));
        } else {
            unduck();
        }
    }

    private void reply(VoiceOutcome outcome) {
        busy = true;
        int now = ++turn;
        show(VoiceState.REPLY, outcome, 0f);
        Runnable done = () -> {
            if (!running || now != turn) return;
            turn++;
            busy = false;
            if (outcome.choices.isEmpty() || paused != 0) {
                unduck();
                return;
            }
            awaitFollowUp();
            awaitingYes = outcome.choices.get(0);
        };
        String text = outcome.choices.size() > 1
                ? "Did you mean " + outcome.choices.get(0).display + "?" : outcome.text;
        if (voice.isAvailable() && (outcome.speak || !outcome.choices.isEmpty())) {
            voice.speak(text, done);
            // A speech engine that never reports back must not leave Swara deaf.
            main.postDelayed(done, SPEECH_BASE_MS + SPEECH_PER_CHAR_MS * text.length());
        } else {
            done.run();
        }
    }

    /** The mic button ducks for itself, so while it is in use the volume is not ours to restore. */
    private void unduck() {
        if (!held) playback.unduckForVoice();
        show(VoiceState.IDLE, null, 0f);
    }

    private void awaitFollowUp() {
        clearFollowUp();
        WakePipeline p = pipeline;
        if (p != null) p.setFollowUp(true);
        playback.duckForVoice();
        followUpEnds = SystemClock.elapsedRealtime() + FOLLOW_UP_MS;
        main.postDelayed(giveUp, FOLLOW_UP_MS);
    }

    private void clearFollowUp() {
        main.removeCallbacks(giveUp);
        WakePipeline p = pipeline;
        if (p != null) p.setFollowUp(false);
        awaitingCommand = false;
        followUpEnds = 0;
        awaitingYes = null;
    }

    /**
     * Once time is up an answer already begun may finish, but another may not start: background
     * music would otherwise keep the recogniser busy without end.
     */
    private void stopWaitingIfLate() {
        if (followUpEnds == 0) return;
        if (SystemClock.elapsedRealtime() < followUpEnds) {
            if (awaitingCommand) show(VoiceState.LISTENING, null, 0f);
            return;
        }
        clearFollowUp();
        unduck();
    }

    private void endFollowUp() {
        WakePipeline p = pipeline;
        if (busy || p != null && p.isRecording()) { // the answer is still being given
            main.postDelayed(giveUp, 500);
            return;
        }
        clearFollowUp();
        unduck();
    }

    /** Worker thread only. */
    @Nullable private LibraryIndex libraryIndex() {
        return VoiceLibrary.get(this).index();
    }

    private static List<String> hints(String language) {
        List<String> hints = new ArrayList<>(Arrays.asList("Hey Swara", "Swara"));
        String nativePhrase = VoiceLexicon.wakeHint(language);
        if (nativePhrase != null) hints.add(nativePhrase);
        hints.addAll(VoiceModels.libraryHints());
        return hints;
    }

    private void showNotification() {
        getSystemService(NotificationManager.class).notify(NOTIFICATION, notification());
    }

    private int notificationDetail() {
        if ((paused & IN_CALL) != 0) return R.string.hey_swara_paused_call;
        if ((paused & MIC_TAKEN) != 0) return R.string.hey_swara_paused_mic;
        if ((paused & SAVING_BATTERY) != 0) return R.string.hey_swara_paused_battery;
        return R.string.hey_swara_listening_detail;
    }

    private String notificationTitle() {
        if (paused != 0) return getString(R.string.hey_swara_paused);
        Status now = STATUS.getValue();
        if (shown == VoiceState.LISTENING) return getString(R.string.voice_listening);
        if (shown == VoiceState.THINKING) return getString(R.string.voice_thinking);
        if (shown == VoiceState.REPLY && now != null && now.outcome != null) return now.outcome.text;
        return getString(R.string.hey_swara_listening);
    }

    private Notification notification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                getString(R.string.hey_swara), NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent off = PendingIntent.getService(this, 1,
                new Intent(this, WakeWordService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle(notificationTitle())
                .setContentText(getString(notificationDetail()))
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(0, getString(R.string.hey_swara_off), off)
                .build();
    }

    @Override public void onDestroy() {
        boolean started = running;
        running = false;
        main.removeCallbacksAndMessages(null);
        if (mic != null) mic.stop();
        worker.shutdownNow();
        WakeDetector d = detector;
        if (d != null) d.close();
        if (started) {
            audio.removeOnModeChangedListener(onMode);
            audio.unregisterAudioRecordingCallback(onRecording);
            unregisterReceiver(onPowerSave);
            preferences(this).unregisterOnSharedPreferenceChangeListener(onPreference);
            voice.shutdown();
            if (tone != null) tone.release();
            unduck();
            playback.release();
        }
        super.onDestroy();
    }

    @Nullable @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
