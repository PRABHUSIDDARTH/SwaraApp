package com.psthetech.swara.voice.wake;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.psthetech.swara.voice.audio.AudioRing;
import com.psthetech.swara.voice.audio.CommandRecorder;
import com.psthetech.swara.voice.audio.EndpointVad;
import com.psthetech.swara.voice.audio.EnergyVad;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Decides which sound is worth the phone's speech recogniser, cheapest test first:
 * <ol start="0">
 *   <li>{@link WakeVad}: is anything louder than usual? Arithmetic only, every hop.</li>
 *   <li>{@link WakeDetector}: does it sound like "Hey Swara"? A small network, only while open.</li>
 *   <li>The recogniser, which the listener runs on {@link Listener#onUtterance}. It answers with
 *       {@link #accepted} or {@link #rejected}.</li>
 * </ol>
 * Without a detector, and while a reply to Swara is awaited, stages 0 and 1 are skipped and every
 * utterance goes to the recogniser.
 *
 * <p>{@link #push} and {@link #reset} belong to the microphone thread; the rest may be called from
 * anywhere.
 */
public final class WakePipeline {
    public interface Listener {
        /** The phrase was probably just said. Runs on the microphone thread. */
        void onTriggered();

        /**
         * A finished utterance. {@code triggered}: picked out by the detector, starting up to 2 s
         * before the phrase ended. Runs on the microphone thread.
         */
        void onUtterance(@NonNull float[] audio, boolean triggered);

        /** The detector broke; from now on every utterance goes to the recogniser. */
        default void onDetectorLost(@NonNull Exception cause) {}
    }

    private static final int SAMPLE_RATE = 16000;
    private static final int SEED_SAMPLES = 2 * SAMPLE_RATE;
    private static final int PHRASE_HOPS = 12; // about how long "Hey Swara" stays in the level history

    /** The first false wakes in a row are free; then the detector rests, longer each time. */
    static final int FREE_REJECTIONS = 2;
    static final int FIRST_REST_HOPS = 25;    // 2 s
    static final int LONGEST_REST_HOPS = 375; // 30 s
    static final int FORGET_HOPS = 1500;      // 2 min without a false wake starts afresh

    private final Listener listener;
    private final AudioRing ring = new AudioRing(3 * SAMPLE_RATE);
    private final EnergyVad speech;
    private final WakeVad vad = new WakeVad();
    private final float[] levels = new float[PHRASE_HOPS];
    private int hop;

    @Nullable private volatile WakeDetector detector;
    private WakeDetector current; // the one gate and window were made for
    private WakeGate gate;
    private float[] window;

    private CommandRecorder recorder;
    private boolean triggered;
    private volatile boolean recording;
    private volatile boolean followUp;

    private final AtomicInteger rejections = new AtomicInteger();
    private volatile boolean accepted;
    private int rejectedInRow;
    private int restHops;
    private int hopsSinceRejection;
    private volatile long inferences;
    private volatile int falseWakes;

    public WakePipeline(@Nullable WakeDetector detector, int frameSamples, @NonNull Listener listener) {
        this.detector = detector;
        this.listener = listener;
        this.speech = new EnergyVad(frameSamples);
    }

    /** While on, the next utterance is taken as an answer without the wake phrase. */
    public void setFollowUp(boolean on) {
        followUp = on;
    }

    /** Whether someone is in the middle of an utterance. */
    public boolean isRecording() {
        return recording;
    }

    /** The recogniser confirmed the last trigger. */
    public void accepted() {
        accepted = true;
    }

    /** The recogniser did not hear the wake phrase after the last trigger. */
    public void rejected() {
        rejections.incrementAndGet();
    }

    public long inferences() { return inferences; }

    public int falseWakes() { return falseWakes; }

    /** Forgets all sound so far, so a phrase from before a gap cannot wake Swara after it. */
    public void reset() {
        if (ring.available() == 0 && recorder == null) return;
        ring.clear();
        drop();
        vad.close();
        if (gate != null) gate.reset();
    }

    /** One hop of sound. The array is not kept. */
    public void push(@NonNull float[] frame) {
        takeVerdicts();
        ring.write(frame);
        float rms = EnergyVad.rms(frame);
        levels[hop++ % PHRASE_HOPS] = rms;
        if (hop == PHRASE_HOPS) hop = 0;

        if (recorder != null && triggered) {
            finishIfDone(recorder.push(frame));
            return;
        }
        WakeDetector d = detector;
        if (d == null || followUp) {
            if (recorder == null) recorder = new CommandRecorder(speech, SAMPLE_RATE);
            finishIfDone(recorder.push(frame));
            return;
        }
        drop(); // an utterance begun while a reply was awaited; the wait is over
        speech.isSpeech(rms); // keeps its idea of the background fresh for the next reply
        if (listen(d, vad.isOpen(rms))) trigger();
    }

    /** Runs the detector if there is reason to. True when the phrase was just completed. */
    private boolean listen(WakeDetector d, boolean open) {
        if (d != current) {
            current = d;
            gate = d.config().newGate();
            window = new float[d.config().window];
        }
        if (restHops > 0) {
            restHops--;
            open = false;
        }
        // A skipped hop counts as a "no", which also lets the refractory time run on.
        if (!open || ring.available() < window.length) return gate.step(0f);
        ring.copyLatest(window);
        float prob;
        try {
            prob = d.probability(window);
        } catch (Exception broken) {
            detector = null;
            listener.onDetectorLost(broken);
            return false;
        }
        inferences++;
        return gate.step(prob);
    }

    private void trigger() {
        float loudest = 0f;
        for (float level : levels) loudest = Math.max(loudest, level);
        float[] before = new float[Math.min(SEED_SAMPLES, ring.available())];
        ring.copyLatest(before);
        recorder = new CommandRecorder(new EndpointVad(loudest), SAMPLE_RATE, before);
        triggered = true;
        recording = true;
        listener.onTriggered();
    }

    private void finishIfDone(CommandRecorder.State state) {
        recording = state == CommandRecorder.State.RECORDING;
        if (state == CommandRecorder.State.TIMEOUT) {
            drop();
        } else if (state == CommandRecorder.State.DONE) {
            float[] audio = recorder.audio();
            boolean wasTriggered = triggered;
            drop();
            listener.onUtterance(audio, wasTriggered);
        }
    }

    private void drop() {
        recorder = null;
        triggered = false;
        recording = false;
    }

    private void takeVerdicts() {
        hopsSinceRejection++;
        if (accepted) {
            accepted = false;
            rejectedInRow = 0;
            restHops = 0;
        }
        for (int n = rejections.getAndSet(0); n > 0; n--) {
            if (hopsSinceRejection > FORGET_HOPS) rejectedInRow = 0;
            hopsSinceRejection = 0;
            falseWakes++;
            if (++rejectedInRow > FREE_REJECTIONS) {
                int doublings = Math.min(8, rejectedInRow - FREE_REJECTIONS - 1);
                restHops = Math.min(LONGEST_REST_HOPS, FIRST_REST_HOPS << doublings);
            }
        }
    }
}
