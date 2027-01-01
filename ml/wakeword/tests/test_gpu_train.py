import numpy as np
import soundfile as sf
import torch

from wakeword import evaluate, gpu_train
from wakeword.data.manifest import Row
from wakeword.data.mix import END_SLACK, WINDOW, MixConfig


def _rows(tmp_path):
    """The "phrase" is a rising tone, everything else noise or steady tones."""
    rng, rows = np.random.default_rng(0), []

    def add(label, split, k, x):
        p = tmp_path / f"{split}_{label}_{k}.wav"
        sf.write(p, (x * 0.5).astype(np.float32), 16000)
        rows.append(Row(path=str(p), label=label, source="t", source_url="", author="t", licence="own",
                        attribution="", speaker=f"{split}{label}{k}", split=split))
    for split in ("train", "val"):
        for k in range(6):
            t = np.arange(12800 + 800 * k) / 16000
            add("positive", split, k, np.sin(2 * np.pi * (300 + 900 * t) * t))
            add("near_miss", split, k, np.sin(2 * np.pi * (400 + 100 * k) * t))
            add("negative", split, k, rng.standard_normal(16000 * 5) * 0.2)
            add("background", split, k, rng.standard_normal(16000 * 5) * 0.1)
    return rows


def test_cut_matches_the_file_and_is_silent_outside(tmp_path):
    rows = _rows(tmp_path)
    bank = gpu_train.Bank(rows, "cpu")
    x, _ = sf.read(rows[2].path, dtype="float32")
    got = bank.cut(torch.tensor([2, 2]), torch.tensor([1000, -500]))
    np.testing.assert_allclose(got[0], x[1000:1000 + WINDOW], atol=1e-4)
    assert got[1, :500].abs().max() == 0
    np.testing.assert_allclose(got[1, 500:], x[:WINDOW - 500], atol=1e-4)
    same = bank.cut(torch.tensor([2]), torch.tensor([1000.0]), torch.tensor([1.0]))
    np.testing.assert_allclose(same[0], got[0], atol=1e-4)


def test_phrase_is_whole_and_ends_in_the_slack(tmp_path):
    bank = gpu_train.Bank(_rows(tmp_path), "cpu")
    _, span = gpu_train.Mixer(bank, MixConfig(), 0).placed(bank.ids["positive"], 64)
    end = WINDOW - span.flip(1).int().argmax(1)
    assert int(end.min()) >= WINDOW - END_SLACK - 1
    assert int(span.sum(1).min()) >= 12800 / 1.14 - 2


def test_hops_are_those_of_the_stream(tmp_path):
    bank = gpu_train.Bank(_rows(tmp_path), "cpu")
    where = gpu_train.hops(bank)
    clip = int(bank.ids["negative"][0])
    starts = where[where[:, 0] == clip][:, 1]
    assert starts.tolist() == list(range(0, 80000 - WINDOW + 1, evaluate.HOP_SAMPLES))
    assert not set(where[:, 0].tolist()) & set(bank.ids["positive"].tolist())


def test_learns_an_easy_phrase(tmp_path):
    torch.manual_seed(0)
    cfg = {"gpu_train": dict(epochs=6, steps_per_epoch=12, batch_size=48, lr=0.004, mine_hops=200, mine_keep=20,
                             max_minutes=5, seed=0),
           "mix": {"snr_db": [5, 15]}}
    path, found = gpu_train.train(_rows(tmp_path), cfg, str(tmp_path / "out"), "base", "cpu")
    assert found >= 0.5
    assert evaluate.load_model(path).size == "base"
