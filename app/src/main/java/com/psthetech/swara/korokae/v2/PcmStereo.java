package com.psthetech.swara.korokae.v2;

import android.media.AudioFormat;

import java.nio.ByteBuffer;

/** Converts decoder output of any common PCM encoding and channel count to stereo floats. */
final class PcmStereo {

    private static final int ENCODING_24BIT_PACKED = 21; // AudioFormat constants from API 31
    private static final int ENCODING_32BIT = 22;
    private static final float CENTRE = 0.70710677f;

    private PcmStereo() {
    }

    /** Bytes per sample, or 0 for an encoding this class cannot read. */
    static int bytesPerSample(int encoding) {
        switch (encoding) {
            case AudioFormat.ENCODING_PCM_8BIT: return 1;
            case AudioFormat.ENCODING_PCM_16BIT: return 2;
            case ENCODING_24BIT_PACKED: return 3;
            case AudioFormat.ENCODING_PCM_FLOAT:
            case ENCODING_32BIT: return 4;
            default: return 0;
        }
    }

    /**
     * Reads whole frames from {@code in} (native byte order already set) into {@code out}, which
     * must hold {@code 2 * frames}. {@code scratch} needs {@code frames * channels} entries.
     */
    static void convert(ByteBuffer in, int encoding, int channels, int frames, float[] scratch,
                        float[] out) {
        int samples = frames * channels;
        float[] s = channels == 2 ? out : scratch;
        switch (encoding) {
            case AudioFormat.ENCODING_PCM_FLOAT:
                in.asFloatBuffer().get(s, 0, samples);
                break;
            case AudioFormat.ENCODING_PCM_8BIT:
                for (int i = 0; i < samples; i++) s[i] = ((in.get() & 0xFF) - 128) / 128f;
                break;
            case ENCODING_24BIT_PACKED:
                for (int i = 0; i < samples; i++) {
                    int low = in.get() & 0xFF;
                    int mid = in.get() & 0xFF;
                    s[i] = (in.get() << 16 | mid << 8 | low) / 8388608f;
                }
                break;
            case ENCODING_32BIT:
                for (int i = 0; i < samples; i++) s[i] = in.getInt() / 2147483648f;
                break;
            default:
                for (int i = 0; i < samples; i++) s[i] = in.getShort() / 32768f;
                break;
        }
        if (channels == 1) {
            for (int f = 0; f < frames; f++) out[2 * f] = out[2 * f + 1] = s[f];
        } else if (channels > 2) {
            downmix(s, channels, frames, out);
        }
    }

    /** Android channel order: FL FR, then FC (3, 5+), LFE (6+), then left/right pairs. */
    private static void downmix(float[] s, int channels, int frames, float[] out) {
        boolean centre = channels == 3 || channels >= 5;
        int pairs = 2 + (centre ? 1 : 0) + (channels >= 6 ? 1 : 0); // LFE is dropped
        int rears = (channels - pairs) / 2;
        // Scaled so a full-scale signal in every channel cannot clip.
        float gain = 1f / (1f + (centre ? CENTRE : 0f) + rears * CENTRE);
        for (int f = 0; f < frames; f++) {
            int o = f * channels;
            float left = s[o];
            float right = s[o + 1];
            if (centre) {
                left += CENTRE * s[o + 2];
                right += CENTRE * s[o + 2];
            }
            for (int r = 0; r < rears; r++) {
                left += CENTRE * s[o + pairs + 2 * r];
                right += CENTRE * s[o + pairs + 2 * r + 1];
            }
            out[2 * f] = left * gain;
            out[2 * f + 1] = right * gain;
        }
    }
}
