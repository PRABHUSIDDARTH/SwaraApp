package com.psthetech.swara.service;

import java.net.URI;
import java.net.URISyntaxException;

/** Validates a pasted direct audio link before it is passed to the player. */
public final class HttpsAudioUrl {
    public enum Problem { INVALID, HTTPS_REQUIRED, USER_INFO, FRAGMENT }

    public static final class InvalidUrl extends IllegalArgumentException {
        public final Problem problem;

        private InvalidUrl(Problem problem) {
            super(problem.name());
            this.problem = problem;
        }
    }

    private HttpsAudioUrl() {}

    public static URI parse(String text) {
        URI uri;
        try {
            if (text == null || text.trim().isEmpty()) throw new InvalidUrl(Problem.INVALID);
            uri = new URI(text.trim());
        } catch (URISyntaxException e) {
            throw new InvalidUrl(Problem.INVALID);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) throw new InvalidUrl(Problem.HTTPS_REQUIRED);
        if (uri.getRawAuthority() != null && uri.getRawAuthority().contains("@")) {
            throw new InvalidUrl(Problem.USER_INFO);
        }
        if (uri.getRawFragment() != null) throw new InvalidUrl(Problem.FRAGMENT);
        if (uri.getHost() == null || uri.getPort() == 0 || uri.getPort() > 65_535) {
            throw new InvalidUrl(Problem.INVALID);
        }
        return uri;
    }
}
