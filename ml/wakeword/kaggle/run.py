"""Kaggle notebook (GPU): render data, train WakeNet, run both gates, export. Pushed by push.sh,
which replaces PAYLOAD with this package so uncommitted code can be trained."""
import base64
import concurrent.futures as cf
import glob
import io
import json
import os
import subprocess
import sys
import tarfile
import time

PAYLOAD = ""
SMOKE = False
STAGE = "all"  # or "synth k n", "speech" (data notebooks), "train" (mounts their outputs)
START = time.time()
SRC, OUT = "/kaggle/temp/wakeword", "/kaggle/working"
DATA = "/kaggle/temp/data" if STAGE in ("all", "train") else OUT + "/data"
os.makedirs(SRC, exist_ok=True)
tarfile.open(fileobj=io.BytesIO(base64.b64decode(PAYLOAD))).extractall(SRC, filter="data")
PIP = [sys.executable, "-m", "pip", "install", "-q"]
subprocess.run(PIP + ["soundfile", "onnx", "onnxscript", "onnxruntime", "loguru", "transformers"], check=True)
# Only Kokoro's network is used; its G2P dependency is what rules out Python 3.13.
subprocess.run(PIP + ["--no-deps", "--ignore-requires-python", "kokoro==0.9.4"], check=True)
sys.path.insert(0, SRC)
os.chdir(SRC)

import numpy as np  # noqa: E402
import torch  # noqa: E402
import yaml  # noqa: E402

from wakeword import evaluate, export, gpu_train, train  # noqa: E402
from wakeword.data import accents, indic, noise  # noqa: E402
from wakeword.data.mix import WINDOW, MixConfig, make_example  # noqa: E402


def log(*a):
    print(f"[{(time.time() - START) / 60:5.1f} min]", *a, flush=True)


DEVICE = "cuda" if torch.cuda.is_available() else "cpu"
def retry(fn, *args):
    for wait in (20, 60, 180, None):
        try:
            return fn(*args)
        except Exception as e:
            log(fn.__name__, args[1:], repr(e))
            if wait is None:
                raise
            time.sleep(wait)


cfg = yaml.safe_load(open("configs/indic.yaml"))
if SMOKE:
    cfg["accents"].update(voices=cfg["accents"]["voices"][::6] + ["hm_psi", "hf_beta"], positive_variants=1,
                          blends={"train": 2, "val": 0, "test": 0})
    cfg["fleurs"].update(languages=["ta_in"], limits={"train": 20, "dev": 20, "test": 20})
    cfg["songs"]["counts"] = {"train": 9, "val": 9, "test": 9}
    cfg["librispeech"]["limits"] = {"train": 50, "val": 50, "test": 50}
    cfg["gpu_train"].update(epochs=4, steps_per_epoch=10, mine_hops=2000, mine_keep=200)
    cfg["train"].update(epochs=2, steps_per_epoch=20, hard_neg_candidates=200)

a = cfg["accents"]


def synth(shard=(0, 1)):
    if not torch.cuda.is_available():
        torch.set_num_threads(4)
    clips = accents.render(f"{DATA}/synth", accents.kokoro_say(DEVICE), a["voices"], a["blends"],
                           a["positive_variants"], shard=shard)
    log("synth clips", len(clips))


def speech():
    manifests = glob.glob("/kaggle/input/**/korokae-prep-*/**/manifest.csv", recursive=True)
    log("korokae manifests", manifests)
    ex = f"{DATA}/external"
    os.makedirs(ex, exist_ok=True)
    with cf.ThreadPoolExecutor(6) as pool:
        jobs = [pool.submit(retry, indic.fetch_librispeech, ex, cfg["librispeech"]["limits"])]
        jobs += [pool.submit(retry, indic.fetch_fleurs, ex, lang, cfg["fleurs"]["limits"])
                 for lang in cfg["fleurs"]["languages"]]
        jobs.append(pool.submit(indic.songs_from_korokae, manifests, ex, cfg["songs"]["counts"],
                                cfg["songs"]["seconds"]))
        indic.write([r for j in jobs for r in j.result()], ex)
    log("speech and songs ready")


kind, *shard = STAGE.split()
if kind == "synth":
    synth(tuple(map(int, shard)))
    raise SystemExit
if kind == "speech":
    speech()
    raise SystemExit
if kind == "all":
    with cf.ThreadPoolExecutor(1) as side:
        job = side.submit(speech)
        synth()
        job.result()
    roots = [f"{DATA}/external", f"{DATA}/synth"]
else:
    roots = [os.path.dirname(p) for p in glob.glob("/kaggle/input/**/swara-wakeword-d*/**/manifest.csv", recursive=True)]
    log("mounted data", roots)
noise.render_noise(cfg, f"{DATA}/noise")
cfg["train"]["roots"] = roots + [f"{DATA}/noise"]
rows = train.load_rows(cfg["train"]["roots"])
for split in ("train", "val", "test"):
    log(split, {lab: sum(r.split == split and r.label == lab for r in rows)
                for lab in ("positive", "near_miss", "negative", "background")})

if DEVICE == "cuda":
    sizes = cfg["gpu_train"]["sizes"]
    gpus = torch.cuda.device_count()
    with cf.ThreadPoolExecutor(gpus) as pool:
        jobs = [pool.submit(gpu_train.train, rows, cfg, f"{OUT}/checkpoints", size, f"cuda:{i % gpus}", log)
                for i, size in enumerate(sizes)]
        done = [j.result() for j in jobs]
    best = max(done, key=lambda d: d[1])[0]  # chosen on val, before test is looked at
    log("trained", done, "using", best)
else:
    best = train.train(cfg, f"{OUT}/checkpoints", DEVICE, log=log)
model = evaluate.load_model(best).to(DEVICE)
mix = MixConfig.from_dict(cfg["mix"])
report = {}
for name, val_b, test_b in (("standalone", evaluate.FA_BUDGET_PER_HOUR, evaluate.FA_BUDGET_PER_HOUR),
                            ("cascade", evaluate.CASCADE_VAL_BUDGET, evaluate.CASCADE_TEST_BUDGET)):
    r = evaluate.gate(model, cfg["train"]["roots"], mix=mix, val_budget=val_b, test_budget=test_b)
    report[name] = r.__dict__
    log(name, r)

# Where it misses: detection by background level and by pronunciation, at the cascade threshold.
rng = np.random.default_rng(7)
thr = report["cascade"]["threshold"]
pos = [r for r in rows if r.split == "test" and r.label == "positive"]
songs = [train.load_audio(r.path) for r in rows if r.split == "test" and r.label == "background"][:60]


def hit(row, snr):
    clip, bg = train.load_audio(row.path), songs[int(rng.integers(len(songs)))]
    bg = np.tile(bg, 1 + (32000 + WINDOW) // len(bg))
    s = int(rng.integers(0, len(bg) - 32000 - WINDOW + 1))
    if snr is None:
        win = make_example(clip, np.zeros(WINDOW, np.float32), 0, rng, mix)
        x = np.concatenate([np.zeros(16000, np.float32), win, np.zeros(16000, np.float32)])
    else:
        win = make_example(clip, bg[s + 16000:s + 16000 + WINDOW], snr, rng, mix)
        x = np.concatenate([bg[s:s + 16000], win, bg[s + 16000 + WINDOW:s + 32000 + WINDOW]])
    return evaluate.count_triggers(evaluate.stream_probs(model, x), thr) > 0


pick = [pos[int(i)] for i in rng.permutation(len(pos))[:300]]
report["detection_by_snr_db"] = {str(s): float(np.mean([hit(r, s) for r in pick])) for s in (None, 15, 10, 5, 0, -5)}
by = {}
for r in pos:
    by.setdefault(accents.POSITIVES[int(r.path.rsplit("_", 2)[1])], []).append(hit(r, 10))
report["detection_by_pronunciation_10db"] = {k: float(np.mean(v)) for k, v in by.items()}
hindi = [hit(r, 10) for r in pos if "hf_" in r.speaker or "hm_" in r.speaker]
report["detection_hindi_voices_10db"] = float(np.mean(hindi)) if hindi else None

model = model.cpu()
export.export_onnx(model, f"{OUT}/wakeword.onnx")
export.write_config(f"{OUT}/wakeword.json", evaluate.GateResult(**report["cascade"]))
json.dump(report, open(f"{OUT}/report.json", "w"), indent=2, ensure_ascii=False)
wins = np.stack([make_example(train.load_audio(r.path), songs[0], 10, rng, mix) for r in pick[:8]]
                + [songs[i][:WINDOW] for i in range(8)])
with torch.no_grad():
    probs = model(torch.from_numpy(wins)).numpy()
import onnxruntime as ort  # noqa: E402
onnx_probs = ort.InferenceSession(f"{OUT}/wakeword.onnx").run(None, {"audio": wins})[0]
log("onnx vs torch max diff", float(np.abs(onnx_probs - probs).max()))
np.savez(f"{OUT}/parity.npz", audio=wins, prob=probs)
log(json.dumps(report, indent=2, ensure_ascii=False))
