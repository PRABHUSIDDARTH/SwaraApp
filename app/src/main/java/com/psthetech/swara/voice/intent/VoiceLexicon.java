package com.psthetech.swara.voice.intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Every word Swara listens for, in one place: English, romanised Indian languages, and the
 * native scripts the phone's recogniser writes when it is set to an Indian language. Each group
 * below has one row per language. A phrase may be several words.
 *
 * <p>Commands are compared word by word after {@link #fold}, never with {@code \b} or
 * {@code [a-z]}, which do not understand Indic vowel signs on every Android version.
 */
public final class VoiceLexicon {
    private static final Pattern WORD_SEPARATORS = Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");
    private static final int MAX_PHRASE_WORDS = 4;

    // ---- "Hey Swara" ----

    /** Also what a partial result is checked against, so only words that mean nothing but "hey". */
    static final Set<String> HEY = phrases(
            "hey",
            "हे, हेय, हेइ",
            "ஹே, ஹேய், ஹெய்",
            "హే, హేయ్",
            "ಹೇ, ಹೇಯ್",
            "ഹേ, ഹേയ്, ഹെയ്",
            "হে, হেই, হেয়",
            "હે, હેય",
            "ਹੇ, ਹੇਅ");
    /** What a recogniser may write for "hey" when the name follows. */
    private static final Set<String> HEY_BEFORE_NAME = with(HEY,
            "hay, hi, ey, a",
            "है, ए, हाय",
            "ஏ, ஹாய்",
            "ఏ, హాయ్", "ಏ, ಹಾಯ್", "ഏ, ഹായ്", "এ, হাই", "એ, હાય", "ਹੈ, ਏ, ਹਾਏ");
    /** Spellings that are hardly ever anything but the name. */
    private static final Set<String> NAME = phrases(
            "swara, swaraa, svara, swera, swarah, swora, swa ra",
            "स्वरा, स्वारा, स्वेरा, सवरा, श्वरा, स्वराह",
            "ஸ்வரா, ஸ்வர, சுவரா, ஸ்வாரா, ஸுவரா, ஸ்வேரா, சுவாரா",
            "స్వరా, స్వారా, సువరా, శ్వరా, స్వెరా",
            "ಸ್ವರಾ, ಸ್ವಾರಾ, ಸುವರಾ, ಶ್ವರಾ",
            "സ്വരാ, സ്വാരാ, സ്വറ, സ്വറാ, സുവരാ",
            "স্বরা, সোয়ারা, স্বারা, সরা, শ্বরা, সোয়রা",
            "સ્વરા, સ્વારા, સવરા",
            "ਸਵਰਾ, ਸਵਾਰਾ, ਸ੍ਵਰਾ, ਸੁਆਰਾ");
    /** "Swara" without its long a is also the everyday word for a musical note. */
    private static final Set<String> NOTE = phrases(
            "स्वर", "స్వర", "ಸ್ವರ", "സ്വര", "স্বর", "સ્વર", "ਸਵਰ, ਸ੍ਵਰ", "சுவர");
    /** Names and words English recognition writes instead. Only believed right after "hey". */
    private static final Set<String> MISHEARD_NAME = phrases(
            "sawra, suara, sura, sara, sarah, swar, swarna, sweta, swetha, shweta, shwetha,"
                    + " sweeter, sweater, swello, ishwar");

    // ---- Answers to "Did you mean ...?" ----

    private static final Set<String> YES = phrases(
            "yes, yeah, yep, ok, okay, sure, play",
            "haan, ha, aama, ama, aamaa, sari, seri, avunu, sare, howdu, haudu, athe, hyan, ho, hoy",
            "हाँ, हा, जी, ठीक, ओके, यस, सही, बिल्कुल, हो, होय, बरोबर, चालेल",
            "ஆமா, ஆமாம், ஆம், சரி, ஓகே, எஸ், யெஸ்",
            "అవును, ఔను, సరే, ఓకే, ఎస్, యస్",
            "ಹೌದು, ಸರಿ, ಓಕೆ, ಎಸ್, ಯೆಸ್, ಹೂಂ",
            "അതെ, അതേ, ശരി, ഓക്കെ, ഓകെ, യെസ്, ഉവ്വ്",
            "হ্যাঁ, হ্যা, হাঁ, ঠিক, ওকে, আচ্ছা, ইয়েস",
            "હા, ઓકે, બરાબર, સારું, યસ",
            "ਹਾਂ, ਹਾਂਜੀ, ਜੀ, ਠੀਕ, ਓਕੇ, ਯੈੱਸ");
    private static final Set<String> NO = phrases(
            "no, nope, nah, not, cancel, dont, don t",
            "nahi, nahin, mat, illa, illai, vendam, venda, kaadu, kadu, vaddu, beda, alla, nako",
            "नहीं, नही, ना, मत, नो, नको, नाही, कैंसल",
            "இல்லை, இல்ல, வேண்டாம், வேணாம், நோ",
            "కాదు, వద్దు, లేదు, నో",
            "ಇಲ್ಲ, ಬೇಡ, ಅಲ್ಲ, ನೋ",
            "അല്ല, വേണ്ട, ഇല്ല, നോ",
            "না, নয়, নো",
            "ના, નહીં, નહિ, નથી, નો",
            "ਨਹੀਂ, ਨਾ, ਨੋ");

    // ---- Things that can be played ----

    static final Set<String> SONGS = phrases(
            "paatugal, paattukal, paadalgal, gaane, gane, geeton, patalu, paatalu, hadugalu, haadugalu, gaani",
            "गाने, गानों, गीतों, सॉन्ग्स, सॉंग्स, गाणी",
            "பாட்டுகள், பாட்டுக்கள், பாடல்கள், பாடல்களை, சாங்ஸ்",
            "పాటలు, పాటల్ని, పాటలను, సాంగ్స్",
            "ಹಾಡುಗಳು, ಹಾಡುಗಳನ್ನು, ಸಾಂಗ್ಸ್",
            "പാട്ടുകൾ, ഗാനങ്ങൾ, സോങ്സ്, സോങ്ങ്സ്",
            "গানগুলো, গানগুলি, সংস",
            "ગીતો, સોંગ્સ",
            "ਗਾਣੇ, ਗੀਤਾਂ, ਗਾਣਿਆਂ, ਸੌਂਗਸ");
    /** One song, or a word that may be either; includes "play the song" object forms. */
    static final Set<String> SONG = phrases(
            "song, paatu, pattu, paattu, paadal, padal, paata, gaana, gana, gaan, geet, haadu",
            "गाना, गाने को, गीत, सॉन्ग, सॉंग, सोंग, गाणं, गाणे",
            "பாட்டு, பாட்டை, பாடல், பாடலை, சாங்",
            "పాట, పాటను, పాటని, సాంగ్, గీతం",
            "ಹಾಡು, ಹಾಡನ್ನು, ಸಾಂಗ್, ಗೀತೆ",
            "പാട്ട്, പാട്ടു, ഗാനം, സോങ്, സോങ്ങ്",
            "গান, গানটা, গানটি, সং",
            "ગીત, સોંગ, ગાયન, ગાણું",
            "ਗਾਣਾ, ਗੀਤ, ਸੌਂਗ, ਗਾਣੇ ਨੂੰ");
    static final Set<String> MUSIC = phrases(
            "music", "म्यूजिक, संगीत", "மியூசிக், இசை", "మ్యూజిక్, సంగీతం", "ಮ್ಯೂಸಿಕ್, ಸಂಗೀತ",
            "മ്യൂസിക്, സംഗീതം", "মিউজিক", "મ્યુઝિક, સંગીત", "ਮਿਊਜ਼ਿਕ, ਸੰਗੀਤ");
    /** With the "of" endings, as in "X படத்தின் பாடல்". */
    static final Set<String> MOVIE = phrases(
            "movie, film, padam, padathu, cinema, chitram, album",
            "मूवी, फिल्म, पिक्चर, एल्बम, अल्बम, सिनेमा, चित्रपट",
            "படம், படத்து, படத்தின், படத்தோட, படத்தில், திரைப்படம், மூவி, சினிமா, ஆல்பம்",
            "సినిమా, మూవీ, మూవి, చిత్రం, ఆల్బమ్, ఫిల్మ్",
            "ಸಿನಿಮಾ, ಸಿನಿಮಾದ, ಚಿತ್ರ, ಚಿತ್ರದ, ಮೂವಿ, ಆಲ್ಬಮ್, ಫಿಲ್ಮ್",
            "സിനിമ, സിനിമയിലെ, സിനിമയുടെ, ചിത്രം, ചിത്രത്തിലെ, മൂവി, ആൽബം, പടം, പടത്തിലെ",
            "ছবি, ছবির, সিনেমা, সিনেমার, মুভি, মুভির, অ্যালবাম, অ্যালবামের, ফিল্ম",
            "ફિલ્મ, મૂવી, આલ્બમ, પિક્ચર",
            "ਫਿਲਮ, ਮੂਵੀ, ਐਲਬਮ");
    static final Set<String> PLAYLIST = phrases(
            "playlist, play list, playlists",
            "प्लेलिस्ट, प्ले लिस्ट", "பிளேலிஸ்ட், ப்ளேலிஸ்ட், பிளே லிஸ்ட், ப்ளே லிஸ்ட்", "ప్లేలిస్ట్, ప్లే లిస్ట్",
            "ಪ್ಲೇಲಿಸ್ಟ್, ಪ್ಲೇ ಲಿಸ್ಟ್", "പ്ലേലിസ്റ്റ്, പ്ലേ ലിസ്റ്റ്", "প্লেলিস্ট, প্লে লিস্ট", "પ્લેલિસ્ટ, પ્લે લિસ્ટ",
            "ਪਲੇਲਿਸਟ, ਪਲੇ ਲਿਸਟ");
    /** Words between an artist or film and "songs". */
    static final Set<String> OF = phrases(
            "oda, ka, ke, ki, gari, garu, avara, yude",
            "का, के, की, यांची, यांचे, यांचं, चं, चे, ची",
            "ஓட, உடைய", "గారి, యొక్క", "ಅವರ", "ഉടെ, ഇന്റെ",
            "এর, এঁর", "ના, નું, ની, નો, નાં", "ਦਾ, ਦੇ, ਦੀ, ਦੀਆਂ");
    /** The same sense as an ending of the name itself, and what the bare name then ends with. */
    static final Map<String, String> OF_ENDINGS = new LinkedHashMap<>();
    static {
        ending("oda", "");
        ending("வோட", ""); ending("யோட", ""); ending("ோட", "்");
        ending("வினுடைய", ""); ending("வுடைய", ""); ending("யுடைய", ""); ending("ுடைய", "்");
        ending("வின்", ""); ending("யின்", ""); ending("ின்", "்");
        ending("ന്റെ", "ന്"); ending("ൻ്റെ", "ന്"); ending("യുടെ", ""); ending("ുടെ", "്");
        ending("য়ের", ""); ending("ের", ""); ending("এর", "");
        ending("च्या", ""); ending("चं", ""); ending("चे", ""); ending("ची", "");
        ending("ના", ""); ending("નું", ""); ending("ની", ""); ending("નાં", "");
    }
    /** "X called song": the way to ask for a title that is itself a command, such as "Next". */
    static final Set<String> CALLED = phrases(
            "naam ka, naam ki, naam wala, enra, engira",
            "नाम का, नाम की, नाम वाला, नावाचं, नावाचे",
            "என்ற, என்கிற, என்னும், ங்கிற", "అనే, అన్న", "ಎಂಬ, ಅನ್ನೋ, ಎನ್ನುವ", "എന്ന",
            "নামের", "નામનું, નામ નું", "ਨਾਮ ਦਾ, ਨਾਂ ਦਾ");

    // ---- Commands ----

    /** "Do", which Indian languages add to a borrowed English verb: "play pannu", "pause karo". */
    private static final Set<String> DO = phrases(
            "karo, kar do, kara, koro, pannu, pannunga, cheyyi, chey, cheyandi, maadu, maadi, cheyyu, cheyyoo",
            "करो, कर दो, कर, करें, कीजिए, कीजिये, करिए, करा",
            "பண்ணு, பண்ணுங்க, பண்ணுங்கள், பண்ணவும், செய், செய்யவும், செய்யுங்கள்",
            "చేయి, చెయ్యి, చెయ్, చేయండి, చెయ్యండి",
            "ಮಾಡು, ಮಾಡಿ",
            "ചെയ്യൂ, ചെയ്യുക, ചെയ്യ്, ചെയ്യു, ചെയ്യാമോ",
            "করো, কর, করুন, করে দাও",
            "કરો, કર, કરી દો",
            "ਕਰੋ, ਕਰ, ਕਰ ਦਿਓ, ਕਰ ਦੋ");
    static final Set<String> PLAY_LOAN = phrases(
            "play", "प्ले", "பிளே, ப்ளே, ப்லே", "ప్లే", "ಪ್ಲೇ", "പ്ലേ", "প্লে", "પ્લે", "ਪਲੇ, ਪਲੇਅ");
    /** Closes a request: "X podu", "X चलाओ". */
    static final Set<String> PLAY_VERB = with(doing(PLAY_LOAN),
            "podu, poadu, podunga, podungo, pottu vidu, chalao, chala do, bajao, baja do, lagao, laga do,"
                    + " sunao, suna do, pettu, pettandi, haaku, haki, haaki, vekku, vekkoo, iduu, idoo,"
                    + " chalaao, vajao, vagado, chalavo, vaajva, laava",
            "प्ले, चलाओ, चला दो, चलाइए, चलाइये, चलाएं, चलाना, बजाओ, बजा दो, बजाइए, बजाइये, बजाएं, बजाना,"
                    + " लगाओ, लगा दो, लगाइए, सुनाओ, सुना दो, सुनाइए, लावा, लाव, वाजवा, वाजव, चालवा, ऐकवा",
            "பிளே, ப்ளே, போடு, போடுங்க, போடுங்கள், போடவும், போட்டு விடு, ஒலிக்கவிடு, இயக்கு",
            "ప్లే, పెట్టు, పెట్టండి, వినిపించు, వినిపించండి, వేయి, వెయ్యి",
            "ಪ್ಲೇ, ಹಾಕು, ಹಾಕಿ, ನುಡಿಸು, ನುಡಿಸಿ, ಕೇಳಿಸು, ಬಾರಿಸು",
            "പ്ലേ, ഇടു, ഇടൂ, ഇട്, വെക്കൂ, വെക്കു, വെക്ക്, വയ്ക്കൂ, വെയ്ക്കൂ, കേൾപ്പിക്കൂ",
            "প্লে, চালাও, চালান, চালিয়ে দাও, বাজাও, বাজান, বাজিয়ে দাও, শোনাও, লাগাও",
            "પ્લે, વગાડો, વગાડ, ચલાવો, ચલાવ, સંભળાવો, લગાવો",
            "ਪਲੇ, ਪਲੇਅ, ਚਲਾਓ, ਚਲਾ ਦਿਓ, ਵਜਾਓ, ਵਜਾ ਦਿਓ, ਲਗਾਓ, ਲਾਓ, ਸੁਣਾਓ");
    static final Set<String> PAUSE = with(doing(phrases(
            "pause, stop", "पॉज, पॉस, स्टॉप", "பாஸ், ஸ்டாப்", "పాజ్, స్టాప్", "ಪಾಸ್, ಪಾಜ್, ಸ್ಟಾಪ್",
            "പോസ്, സ്റ്റോപ്പ്", "পজ, স্টপ", "પોઝ, સ્ટોપ", "ਪੌਜ਼, ਸਟਾਪ")),
            "niruthu, niruthunga, niruthi, nillu, ruko, roko, rok do, band karo, bandh karo, bondho koro,"
                    + " band kara, thamo, thamao, thamba, aapu, aapandi, nillisu, nirthu, nirthoo",
            "पॉज, पॉस, स्टॉप, रुको, रुक जाओ, रोको, रोक दो, रोकिए, बंद करो, बंद कर दो, बंद करें, बंद करा,"
                    + " बंद कर, बस करो, ठहरो, थांबा, थांबव, थांबवा",
            "பாஸ், ஸ்டாப், நிறுத்து, நிறுத்துங்க, நிறுத்துங்கள், நிறுத்தவும், நில்லு, நில், போதும்",
            "పాజ్, స్టాప్, ఆపు, ఆపండి, ఆపేయ్, ఆపేయి, ఆపేయండి, ఆగు",
            "ಪಾಸ್, ಪಾಜ್, ಸ್ಟಾಪ್, ನಿಲ್ಲಿಸು, ನಿಲ್ಲಿಸಿ, ನಿಲ್ಲು, ಸಾಕು",
            "പോസ്, സ്റ്റോപ്പ്, നിർത്തു, നിർത്തൂ, നിർത്ത്, നിർത്തുക, നിൽക്കൂ, നിൽക്ക്, മതി",
            "পজ, স্টপ, থামো, থামাও, থামান, বন্ধ করো, বন্ধ কর, বন্ধ করুন, বন্ধ করে দাও",
            "પોઝ, સ્ટોપ, બંધ કરો, બંધ કર, બંધ કરી દો, રોકો, થોભો, અટકાવો",
            "ਪੌਜ਼, ਸਟਾਪ, ਰੋਕੋ, ਰੋਕ ਦਿਓ, ਰੁਕੋ, ਬੰਦ ਕਰੋ, ਬੰਦ ਕਰ ਦਿਓ");
    static final Set<String> RESUME = with(doing(phrases(
            "resume, continue", "रिज्यूम", "ரெஸ்யூம்", "రెస్యూమ్", "ರೆಸ್ಯೂಮ್", "റെസ്യൂം", "রিজিউম",
            "રિઝ્યુમ", "ਰਿਜ਼ਿਊਮ")),
            "phir se chalao, thodaru, thodarndhu podu",
            "रिज्यूम, फिर से चलाओ, जारी रखो, चालू करो, चालू रखो, सुरू ठेवा, चालू ठेवा",
            "ரெஸ்யூம், தொடரு, தொடரவும், தொடர்ந்து போடு, திரும்ப போடு",
            "రెస్యూమ్, కొనసాగించు, మళ్ళీ పెట్టు, మళ్లీ పెట్టు",
            "ರೆಸ್ಯೂಮ್, ಮುಂದುವರಿಸು, ಮುಂದುವರಿಸಿ, ಮತ್ತೆ ಹಾಕು",
            "റെസ്യൂം, തുടരൂ, തുടരുക, തുടരു",
            "রিজিউম, চালিয়ে যাও, আবার চালাও, চালু করো",
            "રિઝ્યુમ, ચાલુ રાખો, ચાલુ કરો, ફરી વગાડો",
            "ਰਿਜ਼ਿਊਮ, ਜਾਰੀ ਰੱਖੋ, ਫਿਰ ਚਲਾਓ, ਚਾਲੂ ਕਰੋ");
    static final Set<String> NEXT = phrases(
            "adutha, agla, agli, tarvata, tarvati, mundina, adutta, porer, pudhcha, pudhchi, pudcha",
            "अगला, अगली, अगले, अगला वाला, पुढचं, पुढचे, पुढचा, पुढील",
            "அடுத்த, அடுத்து, அடுத்தது",
            "తర్వాత, తర్వాతి, తరువాత, తరువాతి, తదుపరి",
            "ಮುಂದಿನ, ಮುಂದೆ",
            "അടുത്ത, അടുത്തത്",
            "পরের, পরবর্তী",
            "આગળનું, આગલું, પછીનું, પછીનો",
            "ਅਗਲਾ, ਅਗਲੀ, ਅਗਲੇ");
    static final Set<String> PREVIOUS = phrases(
            "munthaya, mundhina, munnadi, pichla, pichhla, pichli, mundu, hindina, ager, magcha, magchi",
            "पिछला, पिछली, पिछले, मागचं, मागचे, मागचा, मागील",
            "முந்தைய, முந்தின, முன்னாடி, முந்தையது",
            "మునుపటి, ముందు, ముందటి, గత, వెనుకటి",
            "ಹಿಂದಿನ, ಹಿಂದೆ",
            "മുമ്പത്തെ, മുൻപത്തെ, മുൻപിലത്തെ, കഴിഞ്ഞ",
            "আগের, পূর্ববর্তী",
            "પાછલું, પાછળનું, અગાઉનું, આગલું વાળું",
            "ਪਿਛਲਾ, ਪਿਛਲੀ, ਪਿਛਲੇ");
    /**
     * Borrowed words. Unlike the native ones these are also song titles ("Next"), so with a play
     * verb the library is asked first; see VoiceCommandExecutor.
     */
    static final Set<String> NEXT_LOAN = phrases(
            "next, skip", "नेक्स्ट, स्किप", "நெக்ஸ்ட், ஸ்கிப்", "నెక్స్ట్, స్కిప్", "ನೆಕ್ಸ್ಟ್, ಸ್ಕಿಪ್",
            "നെക്സ്റ്റ്, നെക്സ്റ്, സ്കിപ്പ്", "নেক্সট, স্কিপ", "નેક્સ્ટ, સ્કિપ", "ਨੈਕਸਟ, ਸਕਿੱਪ");
    static final Set<String> PREVIOUS_LOAN = phrases(
            "previous", "प्रीवियस, प्रिवियस", "பிரீவியஸ், ப்ரீவியஸ்", "ప్రీవియస్", "ಪ್ರೀವಿಯಸ್", "പ്രീവിയസ്",
            "প্রিভিয়াস", "પ્રીવિયસ", "ਪ੍ਰੀਵੀਅਸ");
    /** Politeness around a command. */
    static final Set<String> PLEASE = phrases(
            "please", "प्लीज, कृपया, प्लीझ", "ப்ளீஸ், பிளீஸ், தயவுசெய்து, தயவு செய்து", "ప్లీజ్, దయచేసి",
            "ಪ್ಲೀಸ್, ದಯವಿಟ್ಟು", "പ്ലീസ്, ദയവായി", "প্লিজ, দয়া করে", "પ્લીઝ, કૃપા કરીને", "ਪਲੀਜ਼, ਕਿਰਪਾ ਕਰਕੇ");

    private VoiceLexicon() {}

    // ---- Reading text ----

    /** Lower-cased words separated by single spaces, in composed form, without invisible joiners. */
    @NonNull
    public static String clean(@Nullable String text) {
        if (text == null) return "";
        String s = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFC)
                // Joiners only change how a cluster is drawn, yet would otherwise split the word.
                .replace("\u200C", "").replace("\u200D", "");
        return WORD_SEPARATORS.matcher(s).replaceAll(" ").trim();
    }

    /**
     * One spelling for words that recognisers write several ways: without nukta (ज़/ज), with the
     * dot for a nasal (हिन्दी/हिंदी), and with Malayalam's vowel-less letters spelled out. For
     * comparing only; names keep their own spelling.
     */
    @NonNull
    public static String fold(@NonNull String clean) {
        StringBuilder out = null;
        int n = clean.length();
        for (int i = 0; i < n; i++) {
            char c = clean.charAt(i);
            if (c < 0x0900 || c > 0x0D7F) {
                if (out != null) out.append(c);
                continue;
            }
            if (out == null) out = new StringBuilder(n + 2).append(clean, 0, i);
            int block = c & ~0x7F, o = c & 0x7F;
            boolean tamil = block == 0x0B80, malayalam = block == 0x0D00;
            if (o == 0x3C && !tamil && !malayalam) continue;
            if (block == 0x0A00 && (o == 0x70 || o == 0x71)) {
                if (o == 0x70) out.append((char) (block | 0x02));
            } else if (block == 0x0900 && (o == 0x29 || o == 0x31 || o == 0x34)) {
                out.append((char) (c - 1));
            } else if (o == 0x01 && !tamil) {
                out.append((char) (block | 0x02));
            } else if (malayalam && o >= 0x7A) {
                out.append((char) (block | new int[]{0x23, 0x28, 0x30, 0x32, 0x33, 0x15}[o - 0x7A]))
                        .append((char) (block | 0x4D));
            } else if (!tamil && !malayalam && (o == 0x19 || o == 0x1E || o == 0x23 || o == 0x28 || o == 0x2E)
                    && i + 2 < n && (clean.charAt(i + 1) & 0x7F) == 0x4D
                    && clean.charAt(i + 2) != c && isStop(clean.charAt(i + 2), block)) {
                out.append((char) (block | 0x02));
                i++;
            } else {
                out.append(c);
            }
        }
        return out == null ? clean : out.toString();
    }

    private static boolean isStop(char c, int block) {
        int o = c & 0x7F;
        return (c & ~0x7F) == block && o >= 0x15 && o <= 0x2D && o != 0x19 && o != 0x1E && o != 0x23 && o != 0x28;
    }

    /** Whether the text is nothing but "hey", as a partial result is when an utterance opens so. */
    public static boolean isHey(@Nullable String text) {
        return HEY.contains(fold(clean(text)));
    }

    // ---- Wake phrase ----

    /** How surely {@link #wakeEnd} must know the name before it counts. */
    public enum Name { STRICT, LIKELY, ANY }

    /**
     * The number of words taken by "hey" and the name from {@code start}, or 0. STRICT takes only
     * spellings of the name itself, LIKELY also the word for a note, ANY also mishearings.
     */
    public static int wakeEnd(@NonNull String[] folded, int start, Name name) {
        if (start >= folded.length) return 0;
        String first = folded[start];
        for (String hey : HEY) { // run together: "heyswara"
            if (first.length() > hey.length() && first.startsWith(hey)
                    && isName(first.substring(hey.length()), name)) return 1;
        }
        if (!HEY_BEFORE_NAME.contains(first)) return 0;
        if (start + 2 < folded.length && NAME.contains(folded[start + 1] + " " + folded[start + 2])) return 3;
        return start + 1 < folded.length && isName(folded[start + 1], name) ? 2 : 0;
    }

    private static boolean isName(String word, Name how) {
        return NAME.contains(word) || how != Name.STRICT && NOTE.contains(word)
                || how == Name.ANY && MISHEARD_NAME.contains(word);
    }

    /** Whether the wake phrase at {@code start} used the everyday word for a note as the name. */
    public static boolean isNote(@NonNull String word) {
        return NOTE.contains(word);
    }

    /** The name itself, wherever it stands. */
    public static boolean isName(@NonNull String word) {
        return NAME.contains(word);
    }

    /** Native spelling of the wake phrase, to tell the recogniser what to expect. */
    @Nullable
    public static String wakeHint(@NonNull String languageTag) {
        switch (languageTag.length() < 2 ? "" : languageTag.substring(0, 2)) {
            case "hi": case "mr": return "हे स्वरा";
            case "ta": return "ஹே ஸ்வரா";
            case "te": return "హే స్వర";
            case "kn": return "ಹೇ ಸ್ವರ";
            case "ml": return "ഹേ സ്വര";
            case "bn": return "হে স্বরা";
            case "gu": return "હે સ્વરા";
            case "pa": return "ਹੇ ਸਵਰਾ";
            default: return null;
        }
    }

    // ---- Yes or no ----

    public enum Answer { YES, NO, UNCLEAR }

    /** "No" wins when both are heard: "no, don't play that". */
    @NonNull
    public static Answer answer(@Nullable String text) {
        String[] words = split(fold(clean(text)));
        if (mentions(NO, words)) return Answer.NO;
        return mentions(YES, words) ? Answer.YES : Answer.UNCLEAR;
    }

    private static boolean mentions(Set<String> group, String[] words) {
        for (int i = 0; i < words.length; i++) if (opens(group, words, i, words.length) > 0) return true;
        return false;
    }

    // ---- Matching groups ----

    @NonNull
    public static String[] split(@NonNull String clean) {
        return clean.isEmpty() ? new String[0] : clean.split(" ");
    }

    @NonNull
    public static String join(@NonNull String[] words, int from, int to) {
        return from >= to ? "" : String.join(" ", Arrays.copyOfRange(words, from, to));
    }

    static boolean is(@NonNull Set<String> group, @NonNull String[] words, int from, int to) {
        return from < to && to - from <= MAX_PHRASE_WORDS && group.contains(join(words, from, to));
    }

    /** Words taken by the longest phrase of the group that starts at {@code from}, or 0. */
    static int opens(@NonNull Set<String> group, @NonNull String[] words, int from, int to) {
        for (int n = Math.min(MAX_PHRASE_WORDS, to - from); n > 0; n--) {
            if (is(group, words, from, from + n)) return n;
        }
        return 0;
    }

    /** Words taken by the longest phrase of the group that ends at {@code to}, or 0. */
    static int closes(@NonNull Set<String> group, @NonNull String[] words, int from, int to) {
        for (int n = Math.min(MAX_PHRASE_WORDS, to - from); n > 0; n--) {
            if (is(group, words, to - n, to)) return n;
        }
        return 0;
    }

    /** The name without an "of" ending ("ரஹ்மானோட" -> "ரஹ்மான்"), or null when it has none. */
    @Nullable
    static String withoutOfEnding(@NonNull String word) {
        for (Map.Entry<String, String> e : OF_ENDINGS.entrySet()) {
            if (word.endsWith(e.getKey()) && word.length() - e.getKey().length() >= 3) {
                return word.substring(0, word.length() - e.getKey().length()) + e.getValue();
            }
        }
        return null;
    }

    /** The phrase without a closing word for "song" or "music", in any language. */
    @NonNull
    public static String withoutSongWord(@NonNull String clean) {
        String[] raw = split(clean), folded = split(fold(clean));
        int n = folded.length;
        int k = Math.max(closes(SONG, folded, 0, n), Math.max(closes(SONGS, folded, 0, n),
                Math.max(closes(MUSIC, folded, 0, n), n > 0 && folded[n - 1].equals("songs") ? 1 : 0)));
        return k == 0 || k == n ? clean : join(raw, 0, n - k);
    }

    // ---- Building the groups ----

    private static Set<String> phrases(String... rows) {
        return with(new HashSet<>(), rows);
    }

    private static Set<String> with(Set<String> base, String... rows) {
        Set<String> out = new LinkedHashSet<>(base);
        for (String row : rows) {
            for (String phrase : row.split(",")) out.add(fold(clean(phrase)));
        }
        return out;
    }

    private static Set<String> doing(Set<String> verbs) {
        Set<String> out = new HashSet<>();
        for (String verb : verbs) for (String helper : DO) out.add(verb + " " + helper);
        return out;
    }

    private static void ending(String of, String bare) {
        OF_ENDINGS.put(Normalizer.normalize(of, Normalizer.Form.NFC),
                Normalizer.normalize(bare, Normalizer.Form.NFC));
    }
}
