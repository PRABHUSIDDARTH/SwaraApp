package com.psthetech.swara.korokae.v2;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

/** {@code models/korokae_v2.json}: which model is bundled and whether it passed the quality gate. */
final class KorokaeManifest {

    final String version;
    final String sha256;

    private KorokaeManifest(String version, String sha256) {
        this.version = version;
        this.sha256 = sha256;
    }

    /** Null unless the file is complete and says, with a real boolean, that the gate passed. */
    static KorokaeManifest parse(String json) {
        try {
            JSONObject o = new JSONObject(json);
            if (!Boolean.TRUE.equals(o.opt("gatePassed"))) return null;
            String version = o.optString("version", "").trim();
            String sha = o.optString("sha256", "").trim().toLowerCase(Locale.ROOT);
            if (version.isEmpty() || !sha.matches("[0-9a-f]{64}")) return null;
            return new KorokaeManifest(version, sha);
        } catch (JSONException e) {
            return null;
        }
    }

    /** Includes the hash, so retrained weights under an old version name still miss the cache. */
    String cacheVersion() {
        return version + "-" + sha256.substring(0, 8);
    }
}
