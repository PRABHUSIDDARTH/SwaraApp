package com.psthetech.swara.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.net.URI;

public class HttpsAudioUrlTest {
    @Test
    public void acceptsDirectHttpsAndPreservesSignedQueryAndEscapes() {
        URI parsed = HttpsAudioUrl.parse("  https://audio.example:8443/a%20b.flac?q=a%2Fb&v=3  ");
        assertEquals("audio.example", parsed.getHost());
        assertEquals(8443, parsed.getPort());
        assertEquals("/a%20b.flac", parsed.getRawPath());
        assertEquals("q=a%2Fb&v=3", parsed.getRawQuery());
        assertNull(parsed.getRawUserInfo());
    }

    @Test
    public void acceptsIpv6AndCaseInsensitiveHttps() {
        assertEquals("[2001:db8::1]", HttpsAudioUrl.parse("HTTPS://[2001:db8::1]/audio").getHost());
    }

    @Test
    public void rejectsCleartextAndLocalSchemes() {
        rejects("http://audio.example/a.mp3", HttpsAudioUrl.Problem.HTTPS_REQUIRED);
        rejects("file:///data/audio.mp3", HttpsAudioUrl.Problem.HTTPS_REQUIRED);
        rejects("swara-lan://track", HttpsAudioUrl.Problem.HTTPS_REQUIRED);
    }

    @Test
    public void rejectsUserInfoAndFragments() {
        rejects("https://user:secret@audio.example/a.mp3", HttpsAudioUrl.Problem.USER_INFO);
        rejects("https://user%40other@audio.example/a.mp3", HttpsAudioUrl.Problem.USER_INFO);
        rejects("https://audio.example/a.mp3#position", HttpsAudioUrl.Problem.FRAGMENT);
        rejects("https://audio.example/a.mp3#", HttpsAudioUrl.Problem.FRAGMENT);
    }

    @Test
    public void rejectsMalformedHostsPortsAndPaths() {
        rejects("", HttpsAudioUrl.Problem.INVALID);
        rejects("https:///a.mp3", HttpsAudioUrl.Problem.INVALID);
        rejects("https://audio.example:0/a.mp3", HttpsAudioUrl.Problem.INVALID);
        rejects("https://audio.example:70000/a.mp3", HttpsAudioUrl.Problem.INVALID);
        rejects("https://audio.example/a b.mp3", HttpsAudioUrl.Problem.INVALID);
        rejects("https://audio.example/a%XY.mp3", HttpsAudioUrl.Problem.INVALID);
    }

    private static void rejects(String address, HttpsAudioUrl.Problem expected) {
        try {
            HttpsAudioUrl.parse(address);
            fail("Expected validation to reject the address");
        } catch (HttpsAudioUrl.InvalidUrl e) {
            assertEquals(expected, e.problem);
            assertEquals(expected.name(), e.getMessage());
            assertNull(e.getCause());
        }
    }
}
