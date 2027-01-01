package com.psthetech.swara.korokae.v2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class KorokaeManifestTest {

    private static final String SHA = new String(new char[32]).replace("\0", "ab");

    private static String json(String version, String gate, String sha) {
        return "{\"version\":\"" + version + "\",\"gatePassed\":" + gate + ",\"sha256\":\"" + sha + "\"}";
    }

    @Test
    public void acceptsOnlyACompleteApprovedManifest() {
        assertEquals("2.0-abababab", KorokaeManifest.parse(json("2.0", "true", SHA)).cacheVersion());
        assertNull(KorokaeManifest.parse(json("2.0", "false", SHA)));
        assertNull(KorokaeManifest.parse(json("2.0", "\"true\"", SHA)));
        assertNull(KorokaeManifest.parse(json("", "true", SHA)));
        assertNull(KorokaeManifest.parse(json("2.0", "true", "abc")));
        assertNull(KorokaeManifest.parse("{\"version\":\"2.0\"}"));
        assertNull(KorokaeManifest.parse("not json"));
    }
}
