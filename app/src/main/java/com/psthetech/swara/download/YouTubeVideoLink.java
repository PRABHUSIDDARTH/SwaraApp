package com.psthetech.swara.download;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Reduces a supported video link to a single video ID before passing it to yt-dlp. */
public final class YouTubeVideoLink {
    private static final List<String> YOUTUBE = Arrays.asList("youtube.com", "www.youtube.com",
            "m.youtube.com", "music.youtube.com");
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");

    private YouTubeVideoLink() {}

    public static String canonicalize(String text) {
        URI link = URI.create(text.trim());
        if (!"https".equalsIgnoreCase(link.getScheme()) || link.getHost() == null
                || link.getRawUserInfo() != null || link.getPort() != -1) {
            throw new IllegalArgumentException("Expected a YouTube HTTPS URL");
        }

        String host = link.getHost().toLowerCase(Locale.ROOT);
        String path = link.getRawPath();
        String id = "";
        if (host.equals("youtu.be")) {
            id = path.substring(Math.min(1, path.length()));
        } else if (YOUTUBE.contains(host)) {
            if (path.equals("/watch") && link.getRawQuery() != null) {
                for (String parameter : link.getRawQuery().split("&")) {
                    if (parameter.startsWith("v=")) {
                        id = parameter.substring(2);
                        break;
                    }
                }
            } else if (path.startsWith("/shorts/")) {
                id = path.substring("/shorts/".length());
            }
        }
        if (!VIDEO_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Expected a single YouTube video ID");
        }
        return "https://www.youtube.com/watch?v=" + id;
    }
}
