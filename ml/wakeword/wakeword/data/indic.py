"""Indic speech negatives (FLEURS) and song-like audio from the audited Korokae v2 data."""
from __future__ import annotations

import csv
import io
import os
import tarfile
import urllib.request

import numpy as np
import soundfile as sf
from scipy.signal import resample_poly

from .fetch import LIBRISPEECH_ATTRIBUTION, _download, _gate
from .manifest import Row, normalise_licence, write_manifest

LANGUAGES = ("hi_in", "ta_in", "te_in", "kn_in", "ml_in", "bn_in", "mr_in", "gu_in", "pa_in")
FLEURS_PAGE = "https://huggingface.co/datasets/google/fleurs"
FLEURS_URL = FLEURS_PAGE + "/resolve/main/data/{lang}/audio/{part}.tar.gz"
PARTS = {"train": "train", "dev": "val", "test": "test"}


def fetch_fleurs(root: str, lang: str, limits: dict[str, int], open_url=urllib.request.urlopen) -> list[Row]:
    """Streams each archive and stops at the limit, so the 1.2 GB train sets are never fetched whole."""
    licence = _gate("fleurs", "CC BY 4.0")
    rows = []
    for part, split in PARTS.items():
        out = os.path.join(root, "fleurs", lang, part)
        os.makedirs(out, exist_ok=True)
        n = 0
        with open_url(FLEURS_URL.format(lang=lang, part=part)) as r, tarfile.open(fileobj=r, mode="r|gz") as tf:
            for m in tf:
                name = os.path.basename(m.name)
                if not m.isfile() or not name.endswith(".wav"):
                    continue
                x, sr = sf.read(io.BytesIO(tf.extractfile(m).read()), dtype="float32", always_2d=True)
                if sr != 16000:
                    continue
                sf.write(os.path.join(out, name), x.mean(axis=1), sr, subtype="PCM_16")
                rows.append(Row(path=f"fleurs/{lang}/{part}/{name}", label="negative", source="fleurs",
                                source_url=FLEURS_PAGE, author="FLEURS (Conneau et al., Google)", licence=licence,
                                attribution="FLEURS speech corpus (Conneau et al., 2022), CC BY 4.0",
                                speaker=f"fleurs:{lang}:{part}", split=split))
                n += 1
                if n >= limits[part]:
                    break
    return rows


LIBRISPEECH_PAGE = "https://huggingface.co/datasets/openslr/librispeech_asr"
LIBRISPEECH_PARTS = {"train": "train.100", "val": "validation", "test": "test"}


def fetch_librispeech(root: str, limits: dict[str, int], download=_download) -> list[Row]:
    """English negatives from OpenSLR's own Hugging Face copy; openslr.org is often down."""
    import pyarrow.parquet as pq
    licence = _gate("librispeech", "CC BY 4.0")
    rows = []
    for split, part in LIBRISPEECH_PARTS.items():
        shard = os.path.join(root, f"librispeech-{split}.parquet")
        download(f"{LIBRISPEECH_PAGE}/resolve/main/clean/{part}/0000.parquet", shard, max_bytes=2 << 30)
        out = os.path.join(root, "librispeech", split)
        os.makedirs(out, exist_ok=True)
        n = 0
        for batch in pq.ParquetFile(shard).iter_batches(batch_size=64, columns=["id", "speaker_id", "audio"]):
            for rec in batch.to_pylist():
                if n >= limits[split]:
                    break
                name = os.path.basename(rec["id"]) + ".flac"
                with open(os.path.join(out, name), "wb") as f:
                    f.write(rec["audio"]["bytes"])
                rows.append(Row(path=f"librispeech/{split}/{name}", label="negative", source="librispeech",
                                source_url=LIBRISPEECH_PAGE, author=f"LibriVox reader {rec['speaker_id']}",
                                licence=licence, attribution=LIBRISPEECH_ATTRIBUTION,
                                speaker=f"librispeech:{rec['speaker_id']}", split=split))
                n += 1
        os.remove(shard)
    return rows


def _crop(path: str, seconds: float, rng) -> np.ndarray:
    info = sf.info(path)
    n = min(info.frames, int(seconds * info.samplerate))
    x, sr = sf.read(path, start=int(rng.integers(0, info.frames - n + 1)), frames=n, dtype="float32",
                    always_2d=True)
    g = int(np.gcd(sr, 16000))
    return resample_poly(x.mean(axis=1), 16000 // g, sr // g).astype(np.float32)


def songs_from_korokae(manifests: list[str], root: str, counts: dict[str, int], seconds: dict[str, float],
                       seed: int = 0) -> list[Row]:
    """Per split: instrumentals and voice-over-instrumental mixes (backgrounds), plus solo singing
    (negatives). Mixes stand in for a song playing on the phone's own speaker."""
    rng = np.random.default_rng(seed)
    pools: dict[tuple[str, str], list[tuple[str, dict]]] = {}
    for path in manifests:
        with open(path, newline="", encoding="utf-8") as f:
            for rec in csv.DictReader(f):
                lic = normalise_licence(rec["licence"])
                if lic is not None and lic != "own":
                    pools.setdefault((rec["split"], rec["role"]), []).append(
                        (os.path.join(os.path.dirname(path), rec["path"]), {**rec, "licence": lic}))
    os.makedirs(os.path.join(root, "songs"), exist_ok=True)
    rows = []
    for split, count in counts.items():
        for i in range(count):
            kind = ("instrumental", "mix", "singing")[i % 3]
            role = "vocal" if kind == "singing" else "accompaniment"
            pool = pools[(split, role)]
            src, rec = pool[int(rng.integers(len(pool)))]
            x = _crop(src, seconds[split], rng)
            credits = [rec["attribution"]]
            if kind == "mix":
                voices = pools[(split, "vocal")]
                filled = 0
                while filled < len(x):
                    vsrc, vrec = voices[int(rng.integers(len(voices)))]
                    v = _crop(vsrc, seconds[split], rng)[:len(x) - filled]
                    if not len(v):
                        break
                    gain = np.sqrt((np.mean(x ** 2) + 1e-9) / (np.mean(v ** 2) + 1e-9)) * 10 ** (rng.uniform(-3, 6) / 20)
                    x[filled:filled + len(v)] += v * gain
                    filled += len(v)
                    credits.append(vrec["attribution"])
            x = x / max(float(np.max(np.abs(x))), 1.0)
            rel = f"songs/{split}_{i:05d}_{kind}.wav"
            sf.write(os.path.join(root, rel), x, 16000, subtype="PCM_16")
            rows.append(Row(path=rel, label="negative" if kind == "singing" else "background",
                            source="korokae-v2", source_url=rec["source_url"], author=rec["author"],
                            licence=rec["licence"], attribution="; ".join(dict.fromkeys(credits)),
                            speaker=f"korokae-v2:{split}", split=split))
    return rows


def write(rows: list[Row], root: str) -> None:
    write_manifest(rows, os.path.join(root, "manifest.csv"))
