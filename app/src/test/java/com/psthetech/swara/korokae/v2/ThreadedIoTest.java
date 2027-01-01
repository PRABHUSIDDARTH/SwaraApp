package com.psthetech.swara.korokae.v2;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

public class ThreadedIoTest {

    private static KorokaeV2Engine.Source counting(int frames) {
        int[] at = {0};
        return (dst, max) -> {
            int n = Math.min(max, Math.min(700, frames - at[0]));
            for (int i = 0; i < n; i++) dst[2 * i] = dst[2 * i + 1] = at[0]++;
            return n;
        };
    }

    @Test
    public void everyFrameArrivesInOrder() throws Exception {
        for (int frames : new int[]{0, 1, 1000, 3000, 3001}) {
            float[] got = new float[2 * frames];
            int[] at = {0};
            float[] block = new float[2 * 333];
            try (ReadAhead in = new ReadAhead(counting(frames), 1000, Thread::new);
                 WriteBehind out = new WriteBehind((s, n) -> {
                     System.arraycopy(s, 0, got, 2 * at[0], 2 * n);
                     at[0] += n;
                 }, Thread::new)) {
                for (int n; (n = in.read(block, 333)) > 0; ) out.write(block, n);
                assertTrue("stays at the end", in.read(block, 333) <= 0);
                out.flush();
            }
            assertEquals(frames, at[0]);
            float[] want = new float[2 * frames];
            for (int i = 0; i < want.length; i++) want[i] = i / 2;
            assertArrayEquals(want, got, 0f);
        }
    }

    @Test
    public void failuresReachTheCallerUnwrapped() throws Exception {
        try (ReadAhead in = new ReadAhead((d, m) -> { throw new CancellationException(); }, 10, Thread::new)) {
            in.read(new float[20], 10);
            fail();
        } catch (CancellationException expected) { }
        try (WriteBehind out = new WriteBehind((s, n) -> { throw new IOException("full"); }, Thread::new)) {
            out.write(new float[2], 1);
            out.flush();
            fail();
        } catch (IOException expected) {
            assertEquals("full", expected.getMessage());
        }
    }

    @Test
    public void closeWaitsForTheThreadToLeaveTheSource() {
        AtomicBoolean inside = new AtomicBoolean();
        ReadAhead in = new ReadAhead((d, m) -> {
            inside.set(true);
            Thread.sleep(50);
            inside.set(false);
            return -1;
        }, 10, Thread::new);
        in.close();
        assertTrue(!inside.get());
    }
}
