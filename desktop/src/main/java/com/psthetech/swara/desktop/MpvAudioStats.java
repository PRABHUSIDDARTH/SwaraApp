package com.psthetech.swara.desktop;

import java.io.IOException;
import java.text.NumberFormat;
import org.json.JSONObject;

final class MpvAudioStats {
    private static final String UNKNOWN = "Unknown";
    private static final String SOURCE = "current-tracks/audio/";

    private MpvAudioStats() {}

    static String read(MpvSession session, boolean processed) throws IOException {
        Object codec = session.request("get_property", SOURCE + "codec");
        Object bitsPerSecond = session.request("get_property", "audio-bitrate");
        double bitrate = positiveNumber(bitsPerSecond);
        if (bitrate == 0) {
            bitrate = positiveNumber(session.request("get_property", SOURCE + "demux-bitrate"));
        }
        Object sourceRate = session.request("get_property", SOURCE + "demux-samplerate");
        Object sourceChannels = session.request("get_property", SOURCE + "demux-channel-count");
        Object driver = session.request("get_property", "current-ao");
        Object parameters = session.request("get_property", "audio-out-params");
        var output = parameters instanceof JSONObject node ? node : new JSONObject();
        Object speed = session.request("get_property", "speed");

        String source = processed ? "Source to mpv (processed by Korokae)" : "Source to mpv";
        return String.join("\n",
                source,
                "Codec: " + label(codec),
                "Bitrate: " + units(bitrate / 1000, " kb/s"),
                "Sample rate: " + units(sourceRate, " Hz"),
                "Channels: " + units(sourceChannels, ""),
                "",
                "mpv output to the audio API",
                "Driver: " + label(driver),
                "Sample format: " + label(output.opt("format")),
                "Sample rate: " + units(output.opt("samplerate"), " Hz"),
                "Channels: " + units(output.opt("channel-count"), ""),
                "Playback speed: " + units(speed, "×"));
    }

    private static String label(Object value) {
        return value instanceof String text && !text.isBlank() ? text : UNKNOWN;
    }

    private static double positiveNumber(Object value) {
        if (!(value instanceof Number number)) return 0;
        double decimal = number.doubleValue();
        return Double.isFinite(decimal) && decimal > 0 ? decimal : 0;
    }

    private static String units(Object value, String unit) {
        double decimal = positiveNumber(value);
        if (decimal == 0) return UNKNOWN;
        var formatter = NumberFormat.getNumberInstance();
        formatter.setMaximumFractionDigits(2);
        return formatter.format(decimal) + unit;
    }
}
