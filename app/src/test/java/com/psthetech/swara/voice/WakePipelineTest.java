package com.psthetech.swara.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.psthetech.swara.voice.audio.AudioRing;
import com.psthetech.swara.voice.wake.WakeConfig;
import com.psthetech.swara.voice.wake.WakeDetector;
import com.psthetech.swara.voice.wake.WakeGate;
import com.psthetech.swara.voice.wake.WakePipeline;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class WakePipelineTest {
    private static final int HOP = 1280;
    private static final float PHRASE = 0.21f; // sample value the fake detector knows
    private static final WakeConfig CONFIG = new WakeConfig(0.5, 2, 2000, 16000, HOP);

    /** Fires while the window holds at least 0.5 s of the marker value. */
    private static final class FakeDetector implements WakeDetector {
        int calls;
        boolean broken, closed;

        @Override public WakeConfig config() { return CONFIG; }

        @Override public float probability(float[] window) throws Exception {
            calls++;
            if (broken) throw new Exception("broken");
            int marked = 0;
            for (float v : window) if (Math.abs(v) == PHRASE) marked++;
            return marked >= 8000 ? 0.9f : 0.1f;
        }

        @Override public void close() { closed = true; }
    }

    private static final class Heard implements WakePipeline.Listener {
        int triggers, lost;
        final List<float[]> triggered = new ArrayList<>(), plain = new ArrayList<>();

        @Override public void onTriggered() { triggers++; }

        @Override public void onUtterance(float[] audio, boolean wasTriggered) {
            (wasTriggered ? triggered : plain).add(audio);
        }

        @Override public void onDetectorLost(Exception cause) { lost++; }
    }

    private final FakeDetector detector = new FakeDetector();
    private final Heard heard = new Heard();
    private final WakePipeline pipeline = new WakePipeline(detector, HOP, heard);
    private final float[] frame = new float[HOP]; // one array for every hop, as MicSource does

    private void hops(WakePipeline p, int n, float level) {
        for (int k = 0; k < n; k++) {
            for (int i = 0; i < HOP; i++) frame[i] = i % 2 == 0 ? level : -level;
            p.push(frame);
        }
    }

    private void wake() {
        hops(pipeline, 9, PHRASE);
    }

    private static int count(float[] audio, float level) {
        int n = 0;
        for (float v : audio) if (Math.abs(v) == level) n++;
        return n;
    }

    @Test public void gateMatchesThePythonRules() {
        WakeGate gate = new WakeGate(0.5, 2, 25);
        assertFalse(gate.step(0.9f));
        assertFalse("a low hop resets the run", gate.step(0.4f));
        assertFalse(gate.step(0.5f));
        assertTrue("the threshold itself counts", gate.step(0.5f));
        for (int i = 0; i < 25; i++) assertFalse("refractory hop " + i, gate.step(1f));
        assertFalse("two fresh hops are needed", gate.step(1f));
        assertTrue(gate.step(1f));
    }

    @Test public void gateMatchesAReferenceOnRandomStreams() {
        Random r = new Random(7);
        for (int trial = 0; trial < 50; trial++) {
            float[] p = new float[600];
            for (int i = 0; i < p.length; i++) p[i] = r.nextFloat();
            // count_triggers in evaluate.py: next adjacent pair wholly after the last refractory time
            List<Integer> expected = new ArrayList<>(), actual = new ArrayList<>();
            for (int pos = 0, i = 1; i < p.length; i++) {
                if (i - 1 >= pos && p[i] >= 0.6f && p[i - 1] >= 0.6f) {
                    expected.add(i);
                    pos = i + 1 + 25;
                }
            }
            WakeGate gate = CONFIG_06.newGate();
            for (int i = 0; i < p.length; i++) if (gate.step(p[i])) actual.add(i);
            assertEquals(expected, actual);
        }
    }

    private static final WakeConfig CONFIG_06 = new WakeConfig(0.6f, 2, 2000, 16000, HOP);

    @Test public void readsTheExportedSettings() throws Exception {
        WakeConfig c = WakeConfig.parse("{\"threshold\": 0.73, \"consecutive_hops\": 2, \"refractory_ms\": 2000,"
                + " \"window\": 16000, \"hop\": 1280, \"detection_rate\": 0.97, \"negative_hours\": 12.0}");
        assertEquals(0.73, c.threshold, 1e-9);
        assertEquals(2, c.consecutiveHops);
        assertEquals(16000, c.window);
    }

    @Test public void ringReturnsTheNewestSamplesInOrder() {
        AudioRing ring = new AudioRing(10);
        float next = 0;
        for (int k = 0; k < 7; k++) {
            float[] f = new float[4];
            for (int i = 0; i < 4; i++) f[i] = next++;
            ring.write(f);
        }
        float[] out = new float[7];
        ring.copyLatest(out);
        for (int i = 0; i < 7; i++) assertEquals(21 + i, out[i], 0);
    }

    @Test public void silenceCostsNothing() {
        hops(pipeline, 750, 0.001f);
        assertEquals(0, detector.calls);
        assertTrue(heard.plain.isEmpty() && heard.triggered.isEmpty());
    }

    @Test public void steadyLoudBackgroundIsLearned() {
        hops(pipeline, 100, 0.1f);
        int settled = detector.calls;
        hops(pipeline, 750, 0.1f);
        assertEquals(settled, detector.calls);
        wake();
        assertEquals("still wakes over it", 1, heard.triggers);
    }

    @Test public void aVoiceUnderTheMusicStillOpensTheDetector() {
        hops(pipeline, 200, PHRASE / 1.147f); // -5 dB signal to noise, the limit used in training
        int before = detector.calls;
        wake();
        assertTrue(detector.calls > before);
        assertEquals(1, heard.triggers);
    }

    @Test public void speechWithoutThePhraseNeverReachesTheRecogniser() {
        for (int i = 0; i < 40; i++) {
            hops(pipeline, 12, 0.1f + 0.002f * i);
            hops(pipeline, 12, 0.001f);
        }
        assertTrue(detector.calls > 0);
        assertEquals(0, heard.triggers);
        assertTrue(heard.plain.isEmpty() && heard.triggered.isEmpty());
    }

    @Test public void commandInTheSameBreathIsWhole() {
        hops(pipeline, 30, 0.001f);
        wake();
        assertEquals(1, heard.triggers);
        assertTrue(pipeline.isRecording());
        hops(pipeline, 20, 0.1f);
        hops(pipeline, 10, 0.001f);
        assertEquals(1, heard.triggered.size());
        float[] audio = heard.triggered.get(0);
        assertEquals("phrase", 9 * HOP, count(audio, PHRASE));
        assertEquals("command", 20 * HOP, count(audio, 0.1f));
        assertFalse(pipeline.isRecording());
        assertTrue(heard.plain.isEmpty());
    }

    @Test public void duckedMusicDoesNotHideOrProlongTheCommand() {
        hops(pipeline, 100, 0.15f); // loud music
        wake();
        assertEquals(1, heard.triggers);
        hops(pipeline, 10, 0.08f);  // music ducked: the command is quieter than the music was
        hops(pipeline, 9, 0.02f);   // only ducked music left
        assertTrue(heard.triggered.isEmpty());
        hops(pipeline, 1, 0.02f);
        assertEquals(1, heard.triggered.size());
        assertEquals(10 * HOP, count(heard.triggered.get(0), 0.08f));
    }

    @Test public void leadInDoesNotUseUpTheSixSeconds() {
        hops(pipeline, 30, 0.001f);
        wake();
        for (int i = 0; heard.triggered.isEmpty() && i < 200; i++) hops(pipeline, 1, 0.1f);
        assertEquals(75 * HOP, count(heard.triggered.get(0), 0.1f), 2 * HOP);
    }

    @Test public void replyNeedsNoWakePhrase() {
        pipeline.setFollowUp(true);
        hops(pipeline, 5, 0.001f);
        hops(pipeline, 8, 0.1f);
        hops(pipeline, 10, 0.001f);
        assertEquals(1, heard.plain.size());
        assertEquals(0, detector.calls);
        pipeline.setFollowUp(false);
        hops(pipeline, 20, 0.1f);
        hops(pipeline, 12, 0.001f);
        assertEquals(1, heard.plain.size());
    }

    @Test public void withoutAModelEveryUtteranceIsHeardAndNothingIsPenalised() {
        Heard all = new Heard();
        WakePipeline p = new WakePipeline(null, HOP, all);
        for (int i = 0; i < 10; i++) {
            hops(p, 8, 0.1f);
            hops(p, 12, 0.001f);
        }
        assertEquals(10, all.plain.size());
        assertEquals(0, all.triggers);
    }

    @Test public void aBrokenModelFallsBack() {
        detector.broken = true;
        hops(pipeline, 20, 0.001f);
        hops(pipeline, 8, 0.1f);
        assertEquals(1, heard.lost);
        hops(pipeline, 12, 0.001f);
        assertEquals(1, heard.plain.size());
    }

    @Test public void aGapForgetsThePhrase() {
        hops(pipeline, 30, 0.001f);
        hops(pipeline, 6, PHRASE); // not yet enough to trigger
        pipeline.reset();
        hops(pipeline, 5, PHRASE);
        hops(pipeline, 30, 0.001f);
        assertEquals(0, heard.triggers);
    }

    /** Hops the detector stays silent for after {@code n} false wakes in a row. */
    private int restAfter(int n) {
        for (int i = 0; i < n; i++) pipeline.rejected();
        int before = detector.calls, hops = 0;
        while (detector.calls == before && hops < 1000) {
            hops(pipeline, 1, hops % 4 < 2 ? 0.1f : 0.001f);
            hops++;
        }
        return hops - 1;
    }

    @Test public void falseWakesMakeItRestLongerUpToALimit() {
        hops(pipeline, 30, 0.001f);
        assertEquals(0, restAfter(2));
        assertEquals(25, restAfter(1));
        assertEquals(50, restAfter(1));
        assertEquals(375, restAfter(10));
        assertEquals(14, pipeline.falseWakes());
        pipeline.accepted();
        assertEquals("a real wake clears the record", 0, restAfter(1));
    }

    @Test public void hangoverLooksAtEveryWindowThatHoldsThePhrase() {
        hops(pipeline, 30, 0.001f);
        hops(pipeline, 3, 0.1f);
        int before = detector.calls;
        hops(pipeline, 40, 0.001f);
        assertTrue(detector.calls - before >= 19);
        assertTrue(detector.calls - before <= 22);
    }
}
