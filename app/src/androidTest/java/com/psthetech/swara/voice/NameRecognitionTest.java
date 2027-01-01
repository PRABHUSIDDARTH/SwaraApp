package com.psthetech.swara.voice;

import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import com.psthetech.swara.data.repository.MusicRepository;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.voice.exec.VoiceCommandExecutor;
import com.psthetech.swara.voice.exec.VoiceOutcome;
import com.psthetech.swara.voice.exec.VoicePlayback;
import com.psthetech.swara.voice.match.LibraryIndex;
import com.psthetech.swara.voice.stt.SecondListener;
import com.psthetech.swara.voice.stt.SystemStt;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Shows what each recogniser makes of the last commands given with the mic button (debug builds keep
 * ten in the cache) and what Swara would then do. Everything stays on the phone; nothing is played.
 * Logged under "NameBench".
 */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 33)
public class NameRecognitionTest {
    private static final String TAG = "NameBench";
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test public void languages() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() ->
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context).checkRecognitionSupport(
                        new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), Runnable::run,
                        new RecognitionSupportCallback() {
                            @Override public void onSupportResult(@NonNull RecognitionSupport s) {
                                Log.i(TAG, "installed=" + s.getInstalledOnDeviceLanguages());
                                Log.i(TAG, "downloadable=" + s.getSupportedOnDeviceLanguages());
                                done.countDown();
                            }
                            @Override public void onError(int error) {
                                Log.i(TAG, "support error " + error);
                                done.countDown();
                            }
                        }));
        done.await(10, TimeUnit.SECONDS);
    }

    @Test public void recordedCommands() throws Exception {
        File[] clips = new File(context.getCacheDir(), "voice-debug").listFiles();
        assumeTrue(clips != null && clips.length > 0);
        Arrays.sort(clips);
        loadSongs();
        LibraryIndex index = LibraryIndex.build(MusicRepository.getCachedLibrarySongs());
        Log.i(TAG, "songs=" + MusicRepository.getCachedLibrarySongs().size()
                + " hints=" + VoiceModels.libraryHints().size());
        SystemStt english = new SystemStt(context, "", VoiceModels::libraryHints);
        for (File clip : clips) {
            float[] audio = read(clip);
            long start = SystemClock.elapsedRealtime();
            String heard = english.transcribe(audio);
            long firstMs = SystemClock.elapsedRealtime() - start;
            boolean sure = VoiceCommandExecutor.isSure(heard, index);
            String all = sure ? heard : SecondListener.get(context).addTo(heard, audio,
                    guess -> VoiceCommandExecutor.namesSomething(guess, index));
            long ms = SystemClock.elapsedRealtime() - start;
            VoiceOutcome out = new VoiceCommandExecutor(new Silent(), new Random(1))
                    .handle(all, index);
            Log.i(TAG, clip.getName() + " " + firstMs + "/" + ms + " ms sure=" + sure + " "
                    + all.replace('\n', '|') + " -> " + out.text + " " + out.choices);
        }
    }

    /** The app's own lists; needs no recording. */
    @Test public void playlists() throws Exception {
        loadSongs();
        long start = SystemClock.elapsedRealtime();
        LibraryIndex index = VoiceLibrary.get(context).index();
        Thread.sleep(1000); // the artist merges arrive a moment after the first look, once
        VoiceLibrary.get(context).index();
        long built = SystemClock.elapsedRealtime();
        index = VoiceLibrary.get(context).index();
        Log.i(TAG, "index " + (built - start) + " ms, again " + (SystemClock.elapsedRealtime() - built)
                + " ms, lists=" + index.lists().size());
        for (String said : new String[] {"play the feel good playlist", "play my favourite songs", "play my playlist"}) {
            Log.i(TAG, said + " -> " + new VoiceCommandExecutor(new Silent(), new Random(1)).handle(said, index).text);
        }
    }

    private void loadSongs() throws InterruptedException {
        CountDownLatch loaded = new CountDownLatch(1);
        new MusicRepository(context).loadAllSongs(new MusicRepository.Callback<List<Song>>() {
            @Override public void onResult(List<Song> result) { loaded.countDown(); }
            @Override public void onError(String message) { loaded.countDown(); }
        });
        loaded.await(20, TimeUnit.SECONDS);
    }

    private static float[] read(File wav) throws Exception {
        byte[] bytes = Files.readAllBytes(wav.toPath());
        ByteBuffer pcm = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        pcm.position(44);
        float[] audio = new float[pcm.remaining() / 2];
        for (int i = 0; i < audio.length; i++) audio[i] = pcm.getShort() / 32768f;
        return audio;
    }

    private static final class Silent implements VoicePlayback {
        @Override public void playSong(Song s) {}
        @Override public void playQueue(List<Song> songs) {}
        @Override public void pause() {}
        @Override public void resume() {}
        @Override public void next() {}
        @Override public void previous() {}
    }
}
