package com.psthetech.swara.lan;

import java.util.Locale;

/** Matches the same song across devices, where one may only know its file name. */
public final class ListeningKey {
    private ListeningKey() {}

    public static String of(String title) {
        String value = title == null ? "" : title.toLowerCase(Locale.ROOT)
                .replaceFirst("^\\s*\\d{1,3}\\s*[-._]\\s*", "");
        String key = value.replaceAll("[^\\p{L}\\p{M}\\p{N}]", "");
        return key.isEmpty() ? value.trim() : key;
    }
}
