# Karaoke architecture research and recommendation

Date: 2026-12-22. Numbers in [n] are cited (see Sources). "Inference" marks my own judgement. "Unknown" means not found in this pass; "—" means not found or not checked. Much of this was read through search summaries, so check a figure at its source before quoting it outside the project.

## 1. How products make the backing track

| Product | Backing track | Where | Lyrics | Scoring / vocal level |
|---|---|---|---|---|
| Apple Music Sing | ML vocal attenuation of the catalogue song [1] | On device, real time [1] | Syllable-level, duet and backing-vocal lines [1][2] | Vocal slider, does not fully remove [2]; scoring unknown |
| Spotify | Unknown. Vocal lowering reported; availability accounts conflict [3][4] | Unknown | Real-time highlighting [3] | Score reported by press [4]; no official source found |
| Smule | Licensed or re-recorded tracks (third-party reports only) [5] | Unknown | Unknown | Pitch guidance; pitch correction after recording [5] |
| StarMaker | Same, weak evidence [5] | Unknown | Unknown | Real-time pitch feedback [5] |
| WeSing (Tencent) | Unknown | Unknown | Unknown | Multi-dimensional scoring, pitch correction [6] |
| DAM / JOYSOUND | MIDI made per song by production firms, not the recording [7] | Karaoke machine [7] | Unknown | JOYSOUND scores against a vocal guide track [8]; DAM unknown |
| KaraFun | Re-recorded by musicians [9] | n/a | Unknown | Unknown |
| Moises | AI stem separation [10] | Mobile: appears to be cloud (inference). Desktop "Moises Live": on device, real time [10] | Unknown | Stem levels; scoring unknown |

Inference: karaoke companies with budgets **produce** backing tracks (MIDI or re-recording). Only separation works for a user's own offline files, so it is the right route for Swara.

## 2. Separation models

Vocals SDR on MUSDB18-HQ test, not the 4-stem average. Papers use median-of-chunk SDR (cSDR/museval) [13][14]; some tables do not label the metric.

| Model | Vocals SDR, dB (extra data?) | Params | Speed as published | Code licence | Weights licence; training data | Use for Swara |
|---|---|---|---|---|---|---|
| Centre cancel | — | 0 | trivial | own | none | Fails: removes centred bass and drums, keeps stereo reverb (inference) |
| Spleeter | 6.86 (yes, non-HQ test) [11] | — | 4 stems 100× real time, GPU [12] | MIT [12] | Not stated separately; data not stated [12] | No |
| Open-Unmix | umxhq 6.25; umxl 7.21 [15] | — | — | MIT [15] | umxl CC BY-NC-SA; umxhq trained on MUSDB18-HQ [15] | No |
| Demucs v4 / HTDemucs | 7.93 (no) [16]; sparse 9.37 (yes) [11] | 41.4M [16] | about 1.5× track length, hardware unclear [17] | MIT [17] | No separate statement; MUSDB-HQ + 800 songs [17] | No; repo archived [17] |
| KUIELab MDX-Net | — | — | — | — | — | Idea: TFC-TDF blocks |
| TFC-TDF v3 (MDX23C family) | 9.59 (no) [16] | 70.0M [16] | — | — | — | Too large |
| BSRNN | 10.01 (no); 10.47 (yes) [11] | 37.6M per stem [16] | — | — | — | RNN form failed our speed gate [L] |
| BS-RoFormer | 11.02 (no) [16]; 12.72 (yes) [11] | 82.8M [16]; 93.4M [11] | — | — | 12.72 uses in-house data [11] | Idea source (v2 uses it) |
| Mel-RoFormer | 11.60 (no) [13][16] | 94.8M [16] | — | — | — | Idea: mel bands |
| SCNet / large | 9.89 / 10.86 (no) [16] | 10.1M / 41.2M [16] | — | — | — | Idea: sparse band compression |
| Moises-Light / S | 10.92 / 9.87 (no); 11.10 (yes) [14] | 5M / 2M per stem [14] | — | paper releases no code [18] | none found; MUSDB-HQ, MoisesDB [14] | **Closest size to us** |
| SubRoFormer S / B (2026) | 11.72 / 12.10 (no) [16] | 22.6M / 97.2M [16] | — | repo exists, licence not checked [16] | — | Too large; idea: cheap band front end |
| RT-STT (real-time) | — | 383K [19] | real-time design [20] | — | — | Reported SDR 5.17, not confirmed as vocal [19] |
| DSP real-time (2026) | — | — | 10.4 ms per 11.6 ms hop, audio DSP [19] | — | — | Reported cSDR 4.70, not confirmed as vocal [19] |

No third-party weights can ship, whatever their licence, so these are ideas to reimplement. MUSDB18 is excluded by our data rule [L].

## 3. What else makes karaoke good

| Topic | Finding and what it means for Swara |
|---|---|
| Guide vocal | Inference: our vocals are `original − instrumental`, so `instrumental + g·vocals = (1−g)·instrumental + g·original`. **No vocal stem needs caching**, only sample-aligned playback of two files (AAC priming delay must be trimmed). The v2 spec assumes otherwise. |
| Key change | Background knowledge: Media3 playback parameters can shift pitch without changing speed. Artifacts grow with the shift; offer ±4 semitones. |
| Word-level lyrics | Apple syncs by syllable [2]. Lyric aligners with pretrained weights are ruled out. Inference: accept word-timed LRC, offer tap-to-sync, and otherwise spread line time over akshara counts. Highlight whole words or grapheme clusters so Devanagari, Tamil and other vowel signs never split. |
| Indic alignment | I found no validated open aligner for Indian film singing. A vendor claims Indic word timing [21], unverified. |
| Pitch scoring | CREPE (22M) and SwiftF0 (96K) are pretrained networks [22], and so is RMVPE, so all are out. pYIN is pure DSP (YIN plus HMM) [23]; write our own to avoid copyleft libraries. Take the reference curve from the estimated vocals **during separation** and cache only the curve. Score pitch class so any octave counts. |
| Mic latency | Oboe/AAudio with low-latency, exclusive mode is Android's recommended path [24]. Older devices and minSdk 24 fall back to OpenSL ES [24]. |
| Bluetooth | No figure verified. Inference: it adds enough delay to spoil live monitoring. Do no live monitoring over Bluetooth; calibrate the offset before scoring. |
| Backing vocals | Apple animates them separately [2]. Inference: v2 removes all voices. Keeping harmonies needs lead-versus-backing training data we do not have. |

## 4. Recommendation

### Keep the v2 architecture

Inference, on these grounds. Band split plus RoPE attention is the family behind the best results above [11][13][16]. Split once and cache avoids repeating inference on replays; battery use is unmeasured. The phone, not the research, fixes the size: BS-RNN took 186 s and 595 s against a 60 s limit, v2 takes 48.2 s [L]. Small size alone does not rule out good separation: Moises-Light-S reports 9.87 dB vocals with 2M params per stem [14], though its MACs are unpublished, so it may not fit our compute budget.

**Where v2 will be weaker.** It has 3.2M parameters against 83–97M for large RoFormers. It also trains on unrelated vocals mixed with mostly MIDI-rendered accompaniment, with no Indian film singing [L], a realism gap. Expect more vocal residue, dulled instruments and worse dense mixes. I have no trained v2 score, so I do not predict an SDR. Our synthetic instrumental SDR gate cannot be compared with MUSDB vocal SDR.

**Open risk: memory and time.** The last whole-process figure is 613 MB against 500 MB. That harness held the song twice, and the limit moved to the streaming pipeline [L]. I found no streaming result in the files searched, so treat the gate as unproven. The 48.2 s run used untrained weights and in-memory audio, without decode or AAC encode, so the 60 s end-to-end gate is unproven too.

### Change in the next training round (data first)

Inference, in order:
1. **Data is the main weakness** (status per README, 2026-11-10). ccMixter contributed nothing (403). Accompaniment is mostly MIDI-rendered Slakh, Swara-Synth is deferred to fine-tuning, and no listed source is Indian film singing [L]. Build Swara-Synth before fine-tuning, with harmonium, sitar, bansuri, violin sections and percussion. Lead instruments in the vocal range teach the model not to erase melody.
2. Add CC BY / CC0 or own-recorded Indian-language singing, male and female, with consent notes. Check each licence; many research corpora are non-commercial.
3. Augment vocals with doubling, harmony stacks and slap echo. `augment.py` already adds reverb (RT60 0.2–2 s, tail in the vocal target) but none of these.
4. Run one small ablation: add a complex-spectrogram L1 term. `losses.py` has only waveform and magnitude L1.
5. Do not grow the network. If a later round misses the listening test, trial Moises-Light-style band grouping [14] at equal compute. Do not restart the main run for it.

### Follow-up features, ranked

Cost is relative (S, M, L), an estimate.

| Rank | Feature | Cost | Note |
|---|---|---|---|
| 1 | Prove streaming memory and end-to-end time, measure battery, on S21+ | S | Release gate |
| 2 | Guide-vocal slider | S–M | Two synced players, no new model |
| 3 | Key change | S | Playback pitch parameter |
| 4 | Separate queued favourites while charging | S | Hides the wait, saves battery |
| 5 | Word-level lyric highlight with Indic-safe rendering and tap-to-sync | M | |
| 6 | Own pYIN scoring with cached reference curve | L | Includes latency calibration |
| 7 | Live mic monitoring, wired only | L | Device-dependent |
| 8 | Backing-vocal retention | L | Needs new data and retraining |

## Sources

- [L] Local: `2026-11-09-korokae-v2-design.md`, `ml/korokae_v2/README.md`, `configs/base.yaml`, plans of 2026-11-09 and 2026-11-10.
- [1] https://techcrunch.com/2022/12/06/apple-music-is-getting-a-new-karaoke-like-feature-apple-sing/
- [2] https://www.apple.com/newsroom/2022/12/apple-introduces-apple-music-sing/
- [3] https://www.ibtimes.com.au/spotify-unveils-major-lyrics-update-karaoke-mode-translations-ai-features-now-live-1861359
- [4] https://www.tomsguide.com/how-to/how-to-use-spotify-karaoke
- [5] https://tomus.app/resources/best-karaoke-apps
- [6] https://baike.baidu.com/en/item/WeSing/15270
- [7] https://www.tokyodev.com/articles/how-dam-and-joysound-came-to-dominate-karaoke-in-japan
- [8] https://soranews24.com/2016/03/31/want-your-songs-available-at-karaoke-all-across-japan-theres-a-way-and-its-absolutely-free/
- [9] https://karafun.co.uk/blog/1498-how-karafun-adds-new-karaoke-songs-every-day-behind-the-scenes.html
- [10] https://moises.ai/products/live/
- [11] https://arxiv.org/html/2309.02612 (BS-RoFormer)
- [12] https://github.com/deezer/spleeter
- [13] https://arxiv.org/html/2310.01809v1 (Mel-RoFormer)
- [14] https://arxiv.org/html/2510.06785v1 (Moises-Light)
- [15] https://github.com/sigsep/open-unmix-pytorch
- [16] https://arxiv.org/pdf/2611.08130 (SubRoFormer, Table II)
- [17] https://github.com/facebookresearch/demucs
- [18] https://pypi.org/project/moises-light/
- [19] https://www.alphaxiv.org/abs/2609.12201 (real-time DSP)
- [20] https://arxiv.org/pdf/2511.13146 (RT-STT)
- [21] https://lyrcs.ai/how-it-works
- [22] https://arxiv.org/html/2508.18440v1 (SwiftF0)
- [23] https://arxiv.org/pdf/1802.06182 (CREPE paper, describes pYIN)
- [24] https://developer.android.com/games/sdk/oboe/low-latency-audio
