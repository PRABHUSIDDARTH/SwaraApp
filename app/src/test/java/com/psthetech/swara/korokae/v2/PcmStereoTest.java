package com.psthetech.swara.korokae.v2;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import android.media.AudioFormat;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class PcmStereoTest {

    private static ByteBuffer buffer(int bytes) {
        return ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static float[] convert(ByteBuffer in, int encoding, int channels, int frames) {
        in.flip();
        float[] out = new float[2 * frames];
        PcmStereo.convert(in, encoding, channels, frames, new float[frames * channels], out);
        return out;
    }

    @Test
    public void monoIsDuplicated() {
        ByteBuffer b = buffer(4).putShort((short) 16384).putShort((short) -32768);
        assertArrayEquals(new float[]{0.5f, 0.5f, -1f, -1f},
                convert(b, AudioFormat.ENCODING_PCM_16BIT, 1, 2), 0f);
    }

    @Test
    public void readsEveryEncoding() {
        float[] want = {0.5f, -0.5f};
        assertArrayEquals(want, convert(buffer(8).putFloat(0.5f).putFloat(-0.5f),
                AudioFormat.ENCODING_PCM_FLOAT, 2, 1), 0f);
        assertArrayEquals(want, convert(buffer(2).put((byte) 192).put((byte) 64),
                AudioFormat.ENCODING_PCM_8BIT, 2, 1), 0f);
        assertArrayEquals(want, convert(buffer(6).put(new byte[]{0, 0, 0x40, 0, 0, (byte) 0xC0}),
                21, 2, 1), 0f);
        assertArrayEquals(want, convert(buffer(8).putInt(1 << 30).putInt(-(1 << 30)), 22, 2, 1), 0f);
        assertEquals(0, PcmStereo.bytesPerSample(AudioFormat.ENCODING_AC3));
    }

    @Test
    public void surroundKeepsSidesApartAndNeverClips() {
        ByteBuffer left = buffer(24);
        for (float v : new float[]{1, 0, 0, 0, 1, 0}) left.putFloat(v); // FL and BL
        float[] out = convert(left, AudioFormat.ENCODING_PCM_FLOAT, 6, 1);
        assertEquals(0f, out[1], 0f);
        assertEquals(1.7071f / 2.4142f, out[0], 1e-3f);

        ByteBuffer full = buffer(24);
        for (int i = 0; i < 6; i++) full.putFloat(1f);
        assertEquals(1f, convert(full, AudioFormat.ENCODING_PCM_FLOAT, 6, 1)[0], 1e-6f);
    }
}
