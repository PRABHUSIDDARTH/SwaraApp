package com.psthetech.swara.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.voice.exec.VoiceCommandExecutor;
import com.psthetech.swara.voice.intent.IntentParser;
import com.psthetech.swara.voice.intent.VoiceIntent;
import com.psthetech.swara.voice.intent.VoiceIntent.Type;
import com.psthetech.swara.voice.intent.VoiceLexicon;
import com.psthetech.swara.voice.intent.VoiceLexicon.Answer;
import com.psthetech.swara.voice.match.LibraryIndex;
import com.psthetech.swara.voice.match.PhoneticKey;
import com.psthetech.swara.voice.wake.WakePhrase;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Native-script and romanised Indian-language voice commands, from wake phrase to library. */
public class IndicVoiceTest {
    private static void check(String in, Type type, String query) {
        VoiceIntent v = IntentParser.parse(in);
        assertEquals(in, type, v.getType());
        assertEquals(in, query, v.getQuery());
    }

    private static void sounds(String nativeName, String latin) {
        assertEquals(nativeName, PhoneticKey.of(latin), PhoneticKey.of(nativeName));
    }

    // ---- wake phrase ----

    @Test public void nativeWakePhrases() {
        for (String hey : new String[] {"हे स्वरा", "हे स्वर", "है स्वरा", "ஹே ஸ்வரா", "ஹே சுவரா", "ஹேய் ஸ்வரா",
                "హే స్వర", "హే స్వరా", "ಹೇ ಸ್ವರ", "ഹേ സ്വര", "ഹേയ് സ്വര", "হে স্বরা", "હે સ્વરા", "ਹੇ ਸਵਰਾ",
                "hey ஸ்வரா", "हेस्वरा"}) {
            assertEquals(hey, "", WakePhrase.command(hey));
            assertEquals(hey, "", WakePhrase.commandAfterTrigger(hey));
        }
        assertEquals("केसरिया चलाओ", WakePhrase.command("हे स्वरा, केसरिया चलाओ"));
        assertEquals("പാട്ട് നിർത്തൂ", WakePhrase.command("ഹേ സ്വര പാട്ട് നിർത്തൂ"));
        // ZWNJ, as Telugu and Kannada keyboards and recognisers insert it
        assertEquals("", WakePhrase.command("హే స్\u200Cవర"));
    }

    @Test public void lyricsThatOpenWithHeyDoNotWake() {
        for (String lyric : new String[] {"hey jude don't make it bad", "हे राम हे राम", "ஹே சிங்காரி",
                "ஹே மின்னலே", "హే పిల్లగాడా", "ಹೇ ಗೆಳೆಯ", "ഹേ കൃഷ്ണ", "হে সখা", "हे स्वर की देवी माँ",
                "ஸ்வர ராக சுதா", "हे शारदे माँ"}) {
            assertNull(lyric, WakePhrase.command(lyric));
        }
        assertNull(WakePhrase.commandAfterTrigger("hey jude don't make it bad"));
        assertNull(WakePhrase.commandAfterTrigger("ஹே மின்னலே"));
    }

    @Test public void afterATriggerThePhraseMayFollowOtherWords() {
        assertEquals("play kesariya",
                WakePhrase.commandAfterTrigger("tum hi ho hey swara play Kesariya"));
        assertEquals("next", WakePhrase.commandAfterTrigger("hey swara hey swara next"));
        assertEquals("केसरिया चलाओ", WakePhrase.commandAfterTrigger("तुम ही हो हे स्वरा केसरिया चलाओ"));
        assertNull(WakePhrase.command("tum hi ho hey swara play Kesariya"));
        assertEquals("next", WakePhrase.commandAfterTrigger("tum hi ho hey sweeter next"));
        assertNull(WakePhrase.commandAfterTrigger("I met sarah yesterday"));
        assertNull(WakePhrase.commandAfterTrigger("there is a sarah in my class"));
    }

    @Test public void heyInPartialResults() {
        for (String hey : new String[] {"Hey", "हे", "ஹே", "హే", "ಹೇ", "ഹേ", "হে", "હે", "ਹੇ"}) {
            assertTrue(hey, VoiceLexicon.isHey(hey));
        }
        assertFalse(VoiceLexicon.isHey("hey jude"));
        assertFalse(VoiceLexicon.isHey("है"));
        assertFalse(VoiceLexicon.isHey(null));
    }

    // ---- commands ----

    @Test public void verbFinalPlay() {
        check("காவாலா பாட்டு போடு", Type.PLAY_ANY, "காவாலா");
        check("केसरिया का गाना चलाओ", Type.PLAY_ARTIST, "केसरिया");
        check("केसरिया गाना चलाओ", Type.PLAY_ANY, "केसरिया");
        check("కేసరియా పాట పెట్టు", Type.PLAY_ANY, "కేసరియా");
        check("ಕೇಸರಿಯಾ ಹಾಡು ಹಾಕು", Type.PLAY_ANY, "ಕೇಸರಿಯಾ");
        check("കേസരിയ പാട്ട് ഇടൂ", Type.PLAY_ANY, "കേസരിയ");
        check("কেশরিয়া গান চালাও", Type.PLAY_ANY, VoiceLexicon.clean("কেশরিয়া"));
        check("केसरिया गाणं लावा", Type.PLAY_ANY, "केसरिया");
        check("કેસરિયા ગીત વગાડો", Type.PLAY_ANY, "કેસરિયા");
        check("ਕੇਸਰੀਆ ਗਾਣਾ ਚਲਾਓ", Type.PLAY_ANY, "ਕੇਸਰੀਆ");
    }

    @Test public void borrowedPlay() {
        check("ப்ளே காவாலா", Type.PLAY_ANY, "காவாலா");
        check("ప్లే కేసరియా", Type.PLAY_ANY, "కేసరియా");
        check("கேசரியா பிளே பண்ணு", Type.PLAY_ANY, "கேசரியா");
        check("केसरिया प्ले करो", Type.PLAY_ANY, "केसरिया");
        check("കേസരിയ പ്ലേ ചെയ്യൂ", Type.PLAY_ANY, "കേസരിയ");
        check("कृपया केसरिया चला दो", Type.PLAY_ANY, "केसरिया");
        check("kesariya play karo", Type.PLAY_ANY, "kesariya");
        check("play கேசரியா", Type.PLAY_ANY, "கேசரியா");
    }

    @Test public void artistsAndAlbums() {
        check("अरिजीत सिंह के गाने चलाओ", Type.PLAY_ARTIST, "अरिजीत सिंह");
        check("ரஹ்மானோட பாட்டு போடு", Type.PLAY_ARTIST, "ரஹ்மான்");
        check("ரஹ்மானின் பாடல்கள்", Type.PLAY_ARTIST, "ரஹ்மான்");
        check("అనిరుధ్ పాటలు పెట్టు", Type.PLAY_ARTIST, "అనిరుధ్");
        check("ರೆಹಮಾನ್ ಹಾಡುಗಳನ್ನು ಹಾಕಿ", Type.PLAY_ARTIST, "ರೆಹಮಾನ್");
        check("റഹ്മാന്റെ പാട്ട് വെക്കൂ", Type.PLAY_ARTIST, "റഹ്മാന്");
        check("রহমানের গান চালাও", Type.PLAY_ARTIST, "রহমান");
        check("અરિજીત સિંહના ગીતો વગાડો", Type.PLAY_ARTIST, "અરિજીત સિંહ");
        check("ਅਰਿਜੀਤ ਸਿੰਘ ਦੇ ਗਾਣੇ ਚਲਾਓ", Type.PLAY_ARTIST, "ਅਰਿਜੀਤ ਸਿੰਘ");
        check("play ரஹ்மான் songs", Type.PLAY_ARTIST, "ரஹ்மான்");
        check("songs by रहमान", Type.PLAY_ARTIST, "रहमान");
        check("ஜெயிலர் படத்தின் பாடல்கள் போடு", Type.PLAY_ALBUM, "ஜெயிலர்");
        check("ब्रह्मास्त्र फ़िल्म के गाने चलाओ", Type.PLAY_ALBUM, "ब्रह्मास्त्र");
        check("రోజా సినిమా పాటలు", Type.PLAY_ALBUM, "రోజా");
        check("റോജ സിനിമയിലെ പാട്ടുകൾ", Type.PLAY_ALBUM, "റോജ");
    }

    @Test public void transport() {
        for (String s : new String[] {"रुको", "गाना बंद करो", "बन्द करो", "நிறுத்து", "பாட்டை நிறுத்து", "பாஸ்",
                "ఆపు", "పాట ఆపండి", "ನಿಲ್ಲಿಸು", "ಹಾಡು ನಿಲ್ಲಿಸಿ", "നിർത്തൂ", "പാട്ട് നിർത്തു", "থামাও", "গান বন্ধ করো",
                "थांबवा", "બંધ કરો", "ਬੰਦ ਕਰੋ", "ਰੋਕੋ", "पॉज़ करो", "nillu", "paatu nillu", "roko"}) {
            check(s, Type.PAUSE, "");
        }
        for (String s : new String[] {"चलाओ", "गाना चलाओ", "பாட்டு போடு", "ப்ளே பண்ணு", "పాట పెట్టు", "ಹಾಡು ಹಾಕು",
                "തുടരൂ", "গান চালাও", "फिर से चलाओ", "தொடரு", "play karo"}) {
            check(s, Type.RESUME, "");
        }
        for (String s : new String[] {"अगला गाना", "अगला गाना चलाओ", "அடுத்த பாட்டு", "அடுத்த பாட்டு போடு", "తర్వాత పాట",
                "ಮುಂದಿನ ಹಾಡು", "അടുത്ത പാട്ട്", "পরের গান", "पुढचं गाणं", "આગળનું ગીત", "ਅਗਲਾ ਗਾਣਾ", "நெக்ஸ்ட்",
                "next பாட்டு", "नेक्स्ट सॉन्ग"}) {
            check(s, Type.NEXT, "");
        }
        for (String s : new String[] {"पिछला गाना", "முந்தைய பாட்டு போடு", "మునుపటి పాట", "ಹಿಂದಿನ ಹಾಡು",
                "മുമ്പത്തെ പാട്ട്", "আগের গান", "मागचं गाणं", "પાછલું ગીત", "ਪਿਛਲਾ ਗਾਣਾ"}) {
            check(s, Type.PREVIOUS, "");
        }
    }

    @Test public void titlesThatContainCommandWordsStayTitles() {
        check("நில்லு பாட்டு போடு", Type.PLAY_ANY, "நில்லு");
        check("play நில்லு", Type.PLAY_ANY, "நில்லு");
        check("play nillu", Type.PLAY_ANY, "nillu");
        check("nillu nillu podu", Type.PLAY_ANY, "nillu nillu");
        check("play stop the world", Type.PLAY_ANY, "stop the world");
        check("play the song next", Type.PLAY_ANY, "next");
        check("play a song called next", Type.PLAY_ANY, "next");
        check("நெக்ஸ்ட் என்ற பாட்டு போடு", Type.PLAY_ANY, "நெக்ஸ்ட்");
        check("रुको नाम का गाना चलाओ", Type.PLAY_ANY, "रुको");
        check("play next to me", Type.PLAY_ANY, "next to me");
        check("अगला स्टेशन चलाओ", Type.PLAY_ANY, "अगला स्टेशन");
    }

    @Test public void aSongCalledNextWinsOnlyWhenTheLibraryHasIt() {
        VoiceCommandExecutorTest.Fake fake = new VoiceCommandExecutorTest.Fake();
        VoiceCommandExecutor exec = new VoiceCommandExecutor(fake, new Random(1));
        List<Song> library = VoiceFixtures.library();
        exec.handle("next paatu podu", LibraryIndex.build(library));
        exec.handle("நெக்ஸ்ட் பாட்டு போடு", LibraryIndex.build(library));
        assertEquals(Arrays.asList("next", "next"), fake.calls);
        fake.calls.clear();
        library.add(new Song(77L, "Next", "Somebody", "Some Album", 777L, 1000, 1, 2020, 1L));
        library.add(new Song(78L, "Nillu", "Somebody", "Some Album", 777L, 1000, 2, 2020, 1L));
        exec.handle("next paatu podu", LibraryIndex.build(library));
        assertEquals(77L, fake.song.getId());
        exec.handle("நில்லு பாட்டு போடு", LibraryIndex.build(library));
        assertEquals(78L, fake.song.getId());
        assertEquals(Arrays.asList("song", "song"), fake.calls);
    }

    @Test public void yesAndNo() {
        for (String s : new String[] {"yes", "haan ji", "हाँ", "हां चलाओ", "ஆமா", "சரி", "అవును", "ಹೌದು", "അതെ", "হ্যাঁ",
                "होय", "હા", "ਹਾਂ"}) {
            assertEquals(s, Answer.YES, VoiceLexicon.answer(s));
        }
        for (String s : new String[] {"no", "no don't play that", "नहीं", "வேண்டாம்", "వద్దు", "ಬೇಡ", "വേണ്ട", "না", "नको",
                "ના", "ਨਹੀਂ"}) {
            assertEquals(s, Answer.NO, VoiceLexicon.answer(s));
        }
        assertEquals(Answer.UNCLEAR, VoiceLexicon.answer("shadow"));
        assertEquals(Answer.UNCLEAR, VoiceLexicon.answer(""));
    }

    // ---- sound-alike keys ----

    @Test public void nativeNamesSoundLikeTheirLatinSpelling() {
        sounds("अरिजीत सिंह", "Arijit Singh");
        sounds("రహ్మాన్", "Rahman");
        sounds("రెహమాన్", "Rehaman");
        sounds("കാവാലാ", "Kaavaalaa");
        sounds("రహ్మాన్", "Rehman");
        sounds("കേസരിയ", "Kesariya");
        sounds("కేసరియా", "Kesariya");
        sounds("ಕೇಸರಿಯಾ", "Kesariya");
        sounds("രഹ്മാൻ", "Rahman");
        sounds("रहमान", "Rahman");
        sounds("காவாலா", "Kaavaalaa");
        sounds("அஜித்", "Ajith");
        sounds("ਅਰਿਜੀਤ ਸਿੰਘ", "Arijit Singh");
        sounds("અરિજીત સિંહ", "Arijit Singh");
        sounds("অরিজিৎ সিং", "Arijit Singh");
        sounds("దేవి శ్రీ ప్రసాద్", "Devi Sri Prasad");
        sounds("शाहरुख", "Shahrukh");
        sounds("दोस्त", "Dost");
        sounds("मित्र", "Mitra");
        sounds("சின்ன சின்ன ஆசை", "Sinna Sinna Aasai");
        sounds("வெற்றி", "Vetri");
        sounds("धड़कन", "Dhadkan");
        sounds("ज़िंदगी", "Zindagi");
        sounds("ਕੁੜੀ", "Kudi");
    }

    @Test public void nativeSpeechFindsLatinTagsAndTheReverse() {
        LibraryIndex latin = LibraryIndex.build(VoiceFixtures.library());
        assertPlays(latin, "காவாலா பாட்டு போடு", "Kaavaalaa");
        assertPlays(latin, "केसरिया चलाओ", "Kesariya");
        assertPlays(latin, "కేసరియా పాట పెట్టు", "Kesariya");
        assertPlays(latin, "கேசரியா போடு", "Kesariya");
        assertPlays(latin, "तुम ही हो बजाओ", "Tum Hi Ho");
        assertPlays(latin, "play சின்ன சின்ன ஆசை", "Chinna Chinna Aasai");
        assertQueues(latin, "ரஹ்மான் பாடல்கள் போடு", VoiceFixtures.RAHMAN_SONG_COUNT);
        assertQueues(latin, "ए आर रहमान के गाने चलाओ", VoiceFixtures.RAHMAN_SONG_COUNT);
        assertQueues(latin, "റഹ്മാന്റെ പാട്ട് വെക്കൂ", VoiceFixtures.RAHMAN_SONG_COUNT);

        LibraryIndex nativeTags = LibraryIndex.build(Arrays.asList(
                new Song(1L, "केसरिया", "अरिजीत सिंह", "ब्रह्मास्त्र", 1L, 1000, 1, 2022, 1L),
                new Song(2L, "கண்ணான கண்ணே", "அனிருத்", "மாஸ்டர்", 2L, 1000, 1, 2021, 1L),
                new Song(3L, "നാടൻ പാട്ട്", "റഹ്മാൻ", "ഗാനം", 3L, 1000, 1, 2021, 1L)));
        assertPlays(nativeTags, "play kesariya", "केसरिया");
        assertPlays(nativeTags, "play kannana kanne", "கண்ணான கண்ணே");
        assertQueues(nativeTags, "play anirudh songs", 1);
        assertQueues(nativeTags, "play arijit singh songs", 1);
    }

    /** English words written by ear differ more ("கமிங்" / "Coming"), so Swara asks first. */
    @Test public void englishTitleInNativeScriptIsOffered() {
        VoiceCommandExecutorTest.Fake fake = new VoiceCommandExecutorTest.Fake();
        assertEquals("Did you mean Vaathi Coming?", new VoiceCommandExecutor(fake, new Random(1))
                .handle("வாத்தி கமிங் போடு", LibraryIndex.build(VoiceFixtures.library())).text);
    }

    private static void assertPlays(LibraryIndex index, String said, String title) {
        VoiceCommandExecutorTest.Fake fake = new VoiceCommandExecutorTest.Fake();
        String reply = new VoiceCommandExecutor(fake, new Random(1)).handle(said, index).text;
        assertEquals(said + " -> " + reply, Collections.singletonList("song"), fake.calls);
        assertEquals(said, title, fake.song.getTitle());
    }

    private static void assertQueues(LibraryIndex index, String said, int count) {
        VoiceCommandExecutorTest.Fake fake = new VoiceCommandExecutorTest.Fake();
        String reply = new VoiceCommandExecutor(fake, new Random(1)).handle(said, index).text;
        assertEquals(said + " -> " + reply, Collections.singletonList("queue"), fake.calls);
        assertEquals(said, count, fake.queue.size());
    }
}
