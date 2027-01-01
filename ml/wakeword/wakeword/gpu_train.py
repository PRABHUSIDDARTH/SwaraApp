"""Training with all audio on the GPU: enough examples, and hard negatives from the whole stream.

A false-alarm budget of a few per ten hours is about one hop in a hundred thousand, so what counts
is the far tail of the negatives. train.py mixes on the CPU and looks for hard negatives among a few
thousand windows; here every epoch draws from hundreds of thousands, and the checkpoint kept is the
one that detects most at the cascade's false-alarm budget on the val split. Test is never looked at.
"""
from __future__ import annotations

import concurrent.futures as cf
import copy
import math
import os
import time

import numpy as np
import torch
from torch.nn import functional as F

from wakeword.data.mix import END_SLACK, SR, WINDOW, MixConfig, synthetic_rir
from wakeword.evaluate import (CASCADE_VAL_BUDGET, HOP_SAMPLES, count_triggers, fa_per_hour,
                               lowest_threshold, _positive_streams, _probs_of_buffer)
from wakeword.model import WakeNet
from wakeword.train import load_audio


class Bank:
    """Clips end to end in one int16 tensor."""

    def __init__(self, rows, device):
        with cf.ThreadPoolExecutor(8) as pool:
            clips = list(pool.map(lambda r: (load_audio(r.path).clip(-1, 1) * 32767).astype(np.int16), rows))
        self.lengths = torch.tensor([len(c) for c in clips], device=device)
        self.offsets = torch.cumsum(self.lengths, 0) - self.lengths
        self.audio = torch.from_numpy(np.concatenate(clips)).to(device)
        labels = np.array([r.label for r in rows])
        self.ids = {k: torch.from_numpy(np.flatnonzero(labels == k)).to(device)
                    for k in ("positive", "near_miss", "negative", "background")}

    def cut(self, clip, start, speed=None):
        """[B, WINDOW] from sample `start` of each clip on; silence outside it."""
        t = torch.arange(WINDOW, device=self.audio.device)[None]
        pos = start[:, None] + (t if speed is None else t * speed[:, None])
        i = pos.floor().long()
        n, off = self.lengths[clip][:, None], self.offsets[clip][:, None]

        def at(k):
            ok = (k >= 0) & (k < n)
            return self.audio[off + k.clamp(min=0).minimum(n - 1)].float() * ok / 32768

        if speed is None:
            return at(i)
        frac = (pos - i).float()
        return at(i) * (1 - frac) + at(i + 1) * frac


class Mixer:
    """Draws training batches on the device."""

    def __init__(self, bank: Bank, mix: MixConfig, seed: int):
        self.bank, self.mix = bank, mix
        self.device = bank.audio.device
        self.g = torch.Generator(self.device).manual_seed(seed)
        rng = np.random.default_rng(seed)
        n = 2 * WINDOW
        rirs = np.zeros((128, n), np.float32)
        for r in rirs:
            h = synthetic_rir(rng)
            r[:len(h)] = h
        self.rirs = torch.fft.rfft(torch.from_numpy(rirs).to(self.device))
        f = torch.fft.rfftfreq(n, 1 / SR).to(self.device)
        lo, hi = mix.cheap_mic_band_hz
        self.band = 1 / torch.sqrt((1 + (lo / f.clamp(min=1)) ** 8) * (1 + (f / hi) ** 8))
        self.hard = torch.zeros((0, 2), dtype=torch.long, device=self.device)

    def u(self, n, lo=0.0, hi=1.0):
        return torch.rand(n, device=self.device, generator=self.g) * (hi - lo) + lo

    def pick(self, ids, n):
        return ids[torch.randint(len(ids), (n,), device=self.device, generator=self.g)]

    def random_cut(self, kinds, n):
        c = self.pick(kinds, n)
        room = (self.bank.lengths[c] - WINDOW).clamp(min=0)
        return self.bank.cut(c, (self.u(n) * (room + 1)).long())

    def placed(self, ids, n):
        """Short clips ending in the last END_SLACK samples, often with other talk around them."""
        c = self.pick(ids, n)
        speed = self.u(n, 0.88, 1.14)
        length = self.bank.lengths[c] / speed
        end = torch.maximum(WINDOW - self.u(n) * END_SLACK, length.clamp(max=WINDOW))
        x = self.bank.cut(c, -(end - length) * speed, speed)
        t = torch.arange(WINDOW, device=self.device)[None]
        begin, end = (end - length)[:, None], end[:, None]
        span = (t >= begin) & (t < end)
        level = ((x ** 2 * span).sum(1) / span.sum(1).clamp(min=1)).sqrt()
        gap = self.u(n, 0, 0.2 * SR)[:, None]
        talk = self.random_cut(self.bank.ids["negative"], n)
        around = ((t > end + gap) & (self.u(n) < 0.4)[:, None]) | ((t < begin - gap) & (self.u(n) < 0.3)[:, None])
        talk = talk * (level * 10 ** (self.u(n, -8, 4) / 20) / talk.pow(2).mean(1).sqrt().clamp(min=1e-3))[:, None]
        return x + talk * around, span

    def room(self, x):
        """Reverberation and a cheap microphone, each on some examples."""
        n = len(x)
        s = torch.fft.rfft(x, 2 * WINDOW)
        rir = self.rirs[torch.randint(len(self.rirs), (n,), device=self.device, generator=self.g)]
        s = torch.where((self.u(n) < self.mix.reverb_p)[:, None], s * rir, s)
        s = torch.where((self.u(n) < self.mix.cheap_mic_p)[:, None], s * self.band, s)
        return torch.fft.irfft(s, 2 * WINDOW)[:, :WINDOW]

    def over_background(self, x, span, clean):
        n = len(x)
        bg = self.random_cut(self.bank.ids["background"], n)
        snr = self.u(n, self.mix.snr_db[0] - 3, self.mix.snr_db[1] + 5)
        size = span.sum(1).clamp(min=1)
        p, q = (x ** 2 * span).sum(1) / size, (bg ** 2 * span).sum(1) / size
        k = torch.sqrt(p / (q.clamp(min=1e-9) * 10 ** (snr / 10))).clamp(max=30)
        return x + bg * (k * (self.u(n) >= clean))[:, None]

    def finish(self, x):
        x = x * (10 ** (self.u(len(x), -26, 0) / 20))[:, None]  # speakers are near and far
        return x / x.abs().amax(1, keepdim=True).clamp(min=1)

    def batch(self, n):
        ids, every = self.bank.ids, lambda k: torch.ones((k, WINDOW), dtype=torch.bool, device=self.device)
        parts, n_pos = [], n // 4
        x, span = self.placed(ids["positive"], n_pos)
        parts.append(self.over_background(self.room(x), span, 0.1))
        n_hard = 3 * n // 8 if len(self.hard) else 0
        if n_hard:
            h = self.hard[torch.randint(len(self.hard), (n_hard,), device=self.device, generator=self.g)]
            x = self.bank.cut(h[:, 0], h[:, 1] + self.u(n_hard, -HOP_SAMPLES, HOP_SAMPLES).long())
            parts.append(self.over_background(x, every(n_hard), 0.7))
        n_near = n // 8
        x, span = self.placed(ids["near_miss"], n_near)
        parts.append(self.over_background(self.room(x), span, 0.1))
        n_bg = n // 16
        parts.append(self.random_cut(ids["background"], n_bg))
        rest = n - n_pos - n_hard - n_near - n_bg
        parts.append(self.over_background(self.room(self.random_cut(ids["negative"], rest)), every(rest), 0.5))
        y = torch.zeros(n, device=self.device)
        y[:n_pos] = 1
        return self.finish(torch.cat(parts)), y


def hops(bank: Bank):
    """(clip, start) of every hop of everything that is not the phrase."""
    ids = torch.cat([bank.ids[k] for k in ("near_miss", "negative", "background")])
    n = (bank.lengths[ids] - WINDOW).clamp(min=0) // HOP_SAMPLES + 1
    clip = torch.repeat_interleave(ids, n)
    first = torch.repeat_interleave(torch.cumsum(n, 0) - n, n)
    return torch.stack([clip, (torch.arange(len(clip), device=clip.device) - first) * HOP_SAMPLES], 1)


@torch.no_grad()
def score(model, bank, where, chunk=2048):
    model.eval()
    return torch.cat([model.logits(bank.cut(w[:, 0], w[:, 1])) for w in where.split(chunk)])


def mask(mel, g):
    """SpecAugment: blanks a few bands and a moment, so no single cue decides."""
    b, m, t = mel.shape
    fill = mel.mean((1, 2), keepdim=True)
    for size, axis, widest in ((m, 1, 6), (m, 1, 6), (t, 2, 14)):
        w = torch.rand(b, 1, 1, device=mel.device, generator=g) * widest
        s = torch.rand(b, 1, 1, device=mel.device, generator=g) * (size - w)
        k = torch.arange(size, device=mel.device).view((1, -1, 1) if axis == 1 else (1, 1, -1))
        mel = torch.where((k >= s) & (k < s + w), fill, mel)
    return mel


def train(rows, cfg: dict, out_dir: str, size: str, device: str, log=print) -> tuple[str, float]:
    """Returns (best checkpoint, its val detection at the cascade's false-alarm budget)."""
    tc = cfg["gpu_train"]
    mix = MixConfig.from_dict(cfg.get("mix"))
    started = time.time()
    split = {s: [r for r in rows if r.split == s] for s in ("train", "val")}
    bank, val = Bank(split["train"], device), Bank(split["val"], device)
    mixer = Mixer(bank, mix, int(tc["seed"]))
    stream, val_stream = hops(bank), hops(val)
    log(size, f"audio loaded; {len(stream)} train hops, {len(val_stream)} val hops")
    positives = _positive_streams([r for r in split["val"] if r.label == "positive"],
                                  [r for r in split["val"] if r.label == "background"], True,
                                  np.random.default_rng(1), mix)
    model = WakeNet(size).to(device)
    ema = copy.deepcopy(model).eval()
    opt = torch.optim.AdamW(model.parameters(), lr=float(tc["lr"]), weight_decay=0.01)
    epochs, steps = int(tc["epochs"]), int(tc["steps_per_epoch"])
    plan = torch.optim.lr_scheduler.OneCycleLR(opt, float(tc["lr"]), total_steps=epochs * steps, pct_start=0.1)
    os.makedirs(out_dir, exist_ok=True)
    path, best, step = os.path.join(out_dir, f"{size}.pt"), -1.0, 0
    for epoch in range(epochs):
        model.train()
        total = torch.zeros((), device=device)
        for _ in range(steps):
            x, y = mixer.batch(int(tc["batch_size"]))
            with torch.no_grad():
                mel = mask(model.features(x), mixer.g)
            loss = F.binary_cross_entropy_with_logits(model.classify(mel), y)
            opt.zero_grad()
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(), 5.0)
            opt.step()
            plan.step()
            step += 1
            total += loss.detach()
            with torch.no_grad():
                d = min(0.999, step / (step + 10))
                for e, p in zip(ema.parameters(), model.parameters()):
                    e.lerp_(p, 1 - d)
                for e, p in zip(ema.buffers(), model.buffers()):
                    e.copy_(p)
        if epoch % 2 == 1:
            some = stream[torch.randperm(len(stream), device=device)[:int(tc["mine_hops"])]]
            worst = score(ema, bank, some).topk(min(int(tc["mine_keep"]), len(some))).indices
            mixer.hard = torch.cat([mixer.hard, some[worst]])[-4 * int(tc["mine_keep"]):]
        if epoch % 3 != 2 and epoch != epochs - 1:
            continue
        negative = torch.sigmoid(score(ema, val, val_stream)).cpu().numpy()
        threshold = lowest_threshold(negative, CASCADE_VAL_BUDGET)
        found = float(np.mean([count_triggers(_probs_of_buffer(ema, torch.from_numpy(p)), threshold) > 0
                               for p in positives]))
        log(size, f"epoch {epoch}: loss={float(total) / steps:.4f} val detection={found:.4f} at {threshold:.4f} "
                  f"({fa_per_hour(negative, threshold):.2f}/h) hard={len(mixer.hard)} "
                  f"{(time.time() - started) / 60:.0f} min")
        if not math.isfinite(float(total)):
            raise RuntimeError("training diverged")
        if found >= best:
            best = found
            torch.save({"state_dict": {k: v.cpu() for k, v in ema.state_dict().items()}, "size": size,
                        "val_detection": found, "epoch": epoch}, path)
        if (time.time() - started) / 60 > float(tc["max_minutes"]):
            log(size, "out of time")
            break
    return path, best
