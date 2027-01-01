"""Wake-word clips with Indian and world pronunciations, rendered by Kokoro-82M from phonemes.

synth.py lets an English G2P guess how "swara" sounds, in US/UK voices only. Here the phonemes are
written out, and every Kokoro voice (Hindi included) plus blends of two voices says each of them.
A blend only ever mixes voices of one split, so no held-out voice leaks into training.
Training machine only; kaggle/run.py shows the install.
"""
from __future__ import annotations

import importlib.util
import os
import sys
import types

import numpy as np
import soundfile as sf

from .manifest import Row, assign_splits, write_manifest
from .synth import KOKORO_SR, KOKORO_URL, to_16k, trim_silence

# Kokoro phonemes; "A" is the diphthong in "hey".
POSITIVES = [
    "hˈA swˈɑɹə", "hˈA swˈɑːɹɑː", "hˈA swəɹˈɑː",           # English reading
    "hˈA svˈʌɾə", "hˈA svəɾˈɑː", "hˈA swˈʌɾɑː",             # Indian English
    "heː svˈəɾɑː", "heː svˈəɾ", "heː sʋˈəɾɑː",               # Hindi, Telugu, Kannada
    "heː suʋˈəɾɑː", "hˈA suwˈɑɾɑː",                         # Tamil and Malayalam often add a vowel
]
NEAR_MISSES = [
    "hˈA", "hˈA ðˈɛɹ", "hˈA sˈɪɹi", "hˈA sˈɛɹə", "hˈA sˈɑːɾɑː", "hˈA ʃwˈeːtɑː", "hˈA svˈɑːti",
    "hˈA swˈiːthˌɑɹt", "hˈA sˈɑɹi", "hˈA sˈɜɹ", "hˈA ɡˈuɡəl", "hˈA əlˈɛksə", "hˈA mˈɑːmɑː",
    "hˈA sˈəkʰiː", "hˈA svˈɑːmiː", "hˈA stˈɑɹt", "hˈA smˈɑɹt", "sˈA wˈʌt", "plˈA sˈʌm sˈɔŋz",
    "sˈɑː ɾˈeː ɡˈɑː mˈɑː", "svəɾˈɡəm", "svˈəɾəm", "sˈʌmwˌɛɹ", "swˈɛtəɹ", "ɪʃvˈəɾ",
    "heː bˈəɡvɑːn", "heː ɾˈɑːm", "hˈʌmɑːɾɑː", "tˈumhɑːɾɑː", "kˈəɾnɑː", "wˈA swˈɔɹm",
]
# Held out by hand so val and test each contain a Hindi voice.
FORCED = {"hm_psi": "val", "hf_beta": "test"}


def voice_splits(voices: list[str]) -> dict[str, str]:
    return {**assign_splits(voices), **{v: s for v, s in FORCED.items() if v in voices}}


def speakers(voices: list[str], blends: dict[str, int], rng) -> list[tuple[str, str]]:
    """(speaker, split); a speaker is "voice" or "voiceA,voiceB"."""
    splits = voice_splits(voices)
    out = [(v, splits[v]) for v in voices]
    for split, count in blends.items():
        pool = [v for v in voices if splits[v] == split]
        pairs = [(a, b) for i, a in enumerate(pool) for b in pool[i + 1:]]
        picked = rng.permutation(len(pairs))[:count]
        out += [(",".join(pairs[int(i)]), split) for i in picked]
    return out


def render(out_dir: str, say, voices: list[str], blends: dict[str, int], positive_variants: int,
           seed: int = 0, shard: tuple[int, int] = (0, 1)) -> list[Row]:
    """`say(phonemes, speaker, speed)` returns 24 kHz audio. `shard` (k, n) renders every n-th speaker."""
    chosen = speakers(voices, blends, np.random.default_rng(seed))[shard[0]::shard[1]]
    rng = np.random.default_rng([seed, shard[0]])
    rows: list[Row] = []
    for speaker, split in chosen:
        for label, texts, variants in (("positive", POSITIVES, positive_variants),
                                       ("near_miss", NEAR_MISSES, 1)):
            os.makedirs(os.path.join(out_dir, label), exist_ok=True)
            for t, text in enumerate(texts):
                for k in range(variants):
                    speed = float(rng.uniform(0.8, 1.3))
                    wav = to_16k(say(text, speaker, speed), KOKORO_SR, float(rng.uniform(-2.5, 2.5)))
                    wav = trim_silence(wav)
                    if len(wav) < 1600:
                        continue
                    wav = wav / max(float(np.max(np.abs(wav))), 1.0)
                    rel = f"{label}/{speaker.replace(',', '+')}_{t:02d}_{k}.wav"
                    sf.write(os.path.join(out_dir, rel), wav, 16000, subtype="PCM_16")
                    rows.append(Row(path=rel, label=label, source="kokoro-82m", source_url=KOKORO_URL,
                                    author="Swara (synthetic, Kokoro-82M)", licence="own",
                                    attribution="Synthetic speech generated with Kokoro-82M (Apache-2.0)",
                                    speaker=f"kokoro-82m:{speaker}", split=split))
    write_manifest(rows, os.path.join(out_dir, "manifest.csv"))
    return rows


def kokoro_say(device: str = "cuda"):
    import torch
    from huggingface_hub import hf_hub_download
    # The package's __init__ pulls in a G2P that needs an older Python; the network does not.
    pkg = types.ModuleType("kokoro")
    pkg.__path__ = list(importlib.util.find_spec("kokoro").submodule_search_locations)
    sys.modules["kokoro"] = pkg
    from kokoro.model import KModel
    repo = "hexgrad/Kokoro-82M"
    model = KModel(repo_id=repo).to(device).eval()
    unknown = {c for p in POSITIVES + NEAR_MISSES for c in p if c not in model.vocab}
    if unknown:  # KModel drops these silently, which would change the word
        raise ValueError(f"phonemes Kokoro does not know: {sorted(unknown)}")
    packs: dict = {}

    def pack(name):
        if name not in packs:
            packs[name] = torch.load(hf_hub_download(repo, f"voices/{name}.pt"), weights_only=True)
        return packs[name]

    @torch.no_grad()
    def say(phonemes, speaker, speed):
        style = torch.stack([pack(v) for v in speaker.split(",")]).mean(0)[len(phonemes) - 1]
        return model(phonemes, style.to(device), speed).cpu().numpy().astype(np.float32)

    return say
