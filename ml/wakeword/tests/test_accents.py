import csv
import io
import tarfile

import numpy as np
import pytest
import soundfile as sf

from wakeword.data import accents, indic
from wakeword.data.manifest import read_manifest, validate_rows

VOICES = [f"v{i}" for i in range(20)] + list(accents.FORCED)


def test_blends_never_cross_splits(tmp_path):
    rows = accents.render(str(tmp_path), lambda p, s, speed: np.random.default_rng(0).normal(0, .1, 12000),
                          VOICES, {"train": 3, "val": 1, "test": 1}, positive_variants=1)
    splits = accents.voice_splits(VOICES)
    for r in rows:
        for voice in r.speaker.split(":")[1].split(","):
            assert splits[voice] == r.split
    assert {r.split for r in rows if "," in r.speaker} == {"train", "val", "test"}
    assert splits["hm_psi"] == "val" and splits["hf_beta"] == "test"
    assert not set(accents.POSITIVES) & set(accents.NEAR_MISSES)
    assert len(read_manifest(str(tmp_path / "manifest.csv"))) == len(rows)


def test_fleurs_stream_stops_at_limit(tmp_path):
    buf = io.BytesIO()
    with tarfile.open(fileobj=buf, mode="w:gz") as tf:
        for i in range(5):
            b = io.BytesIO()
            sf.write(b, np.zeros(1600), 16000, format="WAV")
            m = tarfile.TarInfo(f"dev/{i}.wav")
            m.size = b.tell()
            b.seek(0)
            tf.addfile(m, b)
    rows = indic.fetch_fleurs(str(tmp_path), "ta_in", {"train": 2, "dev": 1, "test": 3},
                              open_url=lambda url: io.BytesIO(buf.getvalue()))
    assert [r.split for r in rows] == ["train"] * 2 + ["val"] + ["test"] * 3
    assert not validate_rows(rows)


def test_songs_keep_source_splits(tmp_path):
    src = tmp_path / "src"
    src.mkdir()
    with open(src / "manifest.csv", "w", newline="") as f:
        w = csv.writer(f)
        w.writerow("path role source source_url author licence attribution group split".split())
        for split in ("train", "test"):
            for role in ("vocal", "accompaniment"):
                name = f"{split}_{role}.wav"
                sf.write(src / name, np.random.default_rng(1).normal(0, .1, 44100), 44100)
                w.writerow([name, role, "s", "http://x", "a", "CC-BY-4.0", "credit", name, split])
    rows = indic.songs_from_korokae([str(src / "manifest.csv")], str(tmp_path), {"train": 3, "test": 3},
                                    {"train": 1.0, "test": 1.0})
    assert not validate_rows(rows)
    assert [r.label for r in rows] == ["background", "background", "negative"] * 2
    assert all(sf.info(str(tmp_path / r.path)).samplerate == 16000 for r in rows)


def test_librispeech_shards_become_rows(tmp_path):
    pa = pytest.importorskip("pyarrow")
    import pyarrow.parquet as pq

    def download(url, dest, max_bytes):
        k = url.split("/")[-2]
        pq.write_table(pa.table({"id": [f"{k}-{i}" for i in range(4)], "speaker_id": [hash(k) % 999] * 4,
                                 "audio": [{"bytes": b"x", "path": "p"}] * 4}), dest)

    rows = indic.fetch_librispeech(str(tmp_path), {"train": 3, "val": 1, "test": 4}, download)
    assert [r.split for r in rows] == ["train"] * 3 + ["val"] + ["test"] * 4
    assert not validate_rows(rows)
    assert not list(tmp_path.glob("*.parquet"))
