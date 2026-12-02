package com.psthetech.swara.voice.stt;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class WhisperStt implements SpeechToText {
    public static final String DIR = "voice/whisper/";
    private static final int END = 50257;
    private static final long START = 50258;
    private static final long TRANSCRIBE = 50359;
    private static final long NO_TIMESTAMPS = 50363;
    private static final int MAX_TOKENS = 48;
    private static final int HEADS = 6;
    private static final int HEAD_DIM = 64;
    private static final String[] DECODER_CACHE = cacheNames("decoder");
    private static final String[] ENCODER_CACHE = cacheNames("encoder");
    private final OrtEnvironment env;
    private final OrtSession encoder;
    private final OrtSession decoder;
    private final byte[][] tokens = new byte[END][];
    private final boolean[] suppress = new boolean[END + 1];
    private final long[] prompt;

    public interface AssetReader {
        InputStream open(String path) throws IOException;
    }

    public WhisperStt(OrtEnvironment env, AssetReader assets, String language,
                      Function<String, byte[]> decodeBase64)
            throws IOException, JSONException, OrtException {
        this.env = env;
        try (InputStream config = assets.open(DIR + "generation_config.json"); BufferedReader tokenizer =
                new BufferedReader(new InputStreamReader(assets.open(DIR + "multilingual.tiktoken"), StandardCharsets.UTF_8))) {
            JSONObject generation = new JSONObject(new String(read(config), StandardCharsets.UTF_8));
            long languageId = generation.getJSONObject("lang_to_id")
                    .getInt("<|" + Locale.forLanguageTag(language).getLanguage() + "|>");
            prompt = new long[]{START, languageId, TRANSCRIBE, NO_TIMESTAMPS};
            JSONArray blocked = generation.getJSONArray("suppress_tokens");
            for (int i = 0; i < blocked.length(); i++) {
                int id = blocked.getInt(i);
                if (id >= 0 && id < END) suppress[id] = true;
            }
            for (String line; (line = tokenizer.readLine()) != null; ) {
                int split = line.indexOf(' ');
                int id = Integer.parseInt(line.substring(split + 1));
                String encoded = line.substring(0, split);
                tokens[id] = encoded.equals("=") ? new byte[0] : decodeBase64.apply(encoded);
            }
        }
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(2);
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            encoder = load(env, assets, DIR + "encoder.onnx", options);
            try {
                decoder = load(env, assets, DIR + "decoder.onnx", options);
            } catch (IOException | OrtException | RuntimeException e) {
                encoder.close();
                throw e;
            }
        }
    }

    @Override
    public String transcribe(float[] audio) throws OrtException {
        if (audio.length < 1600) return "";
        float[] features = WhisperFeatures.extract(audio);
        ByteArrayOutputStream transcript = new ByteArrayOutputStream();
        try (OnnxTensor input = OnnxTensor.createTensor(env, FloatBuffer.wrap(features),
                     new long[]{1, WhisperFeatures.MEL_BINS, WhisperFeatures.FRAMES});
             OrtSession.Result encoded = encoder.run(java.util.Collections.singletonMap("input_features", input));
             OnnxTensor empty = OnnxTensor.createTensor(env, FloatBuffer.allocate(0), new long[]{1, HEADS, 0, HEAD_DIM});
             OnnxTensor noCache = OnnxTensor.createTensor(env, new boolean[]{false});
             OnnxTensor hasCache = OnnxTensor.createTensor(env, new boolean[]{true})) {
            OnnxTensor hidden = tensor(encoded, "last_hidden_state");
            OrtSession.Result first = null;
            OrtSession.Result previous = null;
            long[] inputIds = prompt;
            try {
                for (int step = 0; step < Math.min(MAX_TOKENS, 12 + audio.length / 2000); step++) {
                    Map<String, OnnxTensor> feeds = new HashMap<>();
                    addCache(feeds, DECODER_CACHE, previous, empty);
                    addCache(feeds, ENCODER_CACHE, first, empty);
                    feeds.put("encoder_hidden_states", hidden);
                    feeds.put("use_cache_branch", first == null ? noCache : hasCache);
                    OrtSession.Result result;
                    try (OnnxTensor ids = OnnxTensor.createTensor(env, LongBuffer.wrap(inputIds),
                            new long[]{1, inputIds.length})) {
                        feeds.put("input_ids", ids);
                        result = decoder.run(feeds);
                    }
                    if (previous != null && previous != first) previous.close();
                    previous = result;
                    if (first == null) first = result;
                    int token = nextToken(tensor(result, "logits"), step == 0);
                    if (token == END) break;
                    byte[] word = tokens[token];
                    if (word != null) transcript.write(word, 0, word.length);
                    inputIds = new long[]{token};
                }
            } finally {
                if (previous != null && previous != first) previous.close();
                if (first != null) first.close();
            }
        }
        return new String(transcript.toByteArray(), StandardCharsets.UTF_8).trim();
    }

    private int nextToken(OnnxTensor tensor, boolean beginning) {
        FloatBuffer logits = tensor.getFloatBuffer();
        int offset = logits.limit() - (int) tensor.getInfo().getShape()[2];
        float max = Float.NEGATIVE_INFINITY;
        int selected = END;
        for (int id = 0; id <= END; id++) {
            if (suppress[id] || (beginning && (id == END || id == 220))) continue;
            float value = logits.get(offset + id);
            if (value > max) {
                max = value;
                selected = id;
            }
        }
        return selected;
    }

    private static void addCache(Map<String, OnnxTensor> feeds, String[] keys,
                                 OrtSession.Result result, OnnxTensor empty) {
        for (String key : keys) {
            feeds.put("past_key_values." + key, result == null ? empty : tensor(result, "present." + key));
        }
    }

    private static String[] cacheNames(String source) {
        String[] names = new String[8];
        for (int layer = 0; layer < 4; layer++) {
            names[2 * layer] = layer + "." + source + ".key";
            names[2 * layer + 1] = layer + "." + source + ".value";
        }
        return names;
    }

    private static OnnxTensor tensor(OrtSession.Result result, String name) {
        return (OnnxTensor) result.get(name).orElseThrow(() -> new IllegalStateException("Missing model output " + name));
    }

    private static OrtSession load(OrtEnvironment env, AssetReader assets, String path, OrtSession.SessionOptions options)
            throws IOException, OrtException {
        try (InputStream input = assets.open(path)) {
            return env.createSession(read(input), options);
        }
    }

    private static byte[] read(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(Math.max(input.available(), 8192));
        byte[] buffer = new byte[8192];
        for (int n; (n = input.read(buffer)) != -1; ) output.write(buffer, 0, n);
        return output.toByteArray();
    }

    @Override public void close() throws OrtException {
        try {
            encoder.close();
        } finally {
            decoder.close();
        }
    }
}
