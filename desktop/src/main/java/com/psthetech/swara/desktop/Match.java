package com.psthetech.swara.desktop;

import java.util.Locale;

/** Search that forgives one typo in a word of four letters or more, two from eight. */
final class Match {
    private Match() {}

    static boolean matches(String text, String query) {
        String haystack = text.toLowerCase(Locale.ROOT);
        String[] words = haystack.split("[^\\p{L}\\p{M}\\p{N}]+");
        for (String term : query.toLowerCase(Locale.ROOT).trim().split("\\s+")) {
            if (haystack.contains(term)) continue;
            int allowed = term.length() >= 8 ? 2 : term.length() >= 4 ? 1 : 0;
            boolean found = false;
            for (String word : words) {
                if (allowed > 0 && distance(term, word) <= allowed) {
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return true;
    }

    /** Edit distance where swapping two neighbouring letters counts as one mistake. */
    private static int distance(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) d[i][0] = i;
        for (int j = 0; j <= b.length(); j++) d[0][j] = j;
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
                }
            }
        }
        return d[a.length()][b.length()];
    }
}
