#!/usr/bin/env python3
"""Clean-room procedural audio generator for Neon Breaker.

Synthesizes 14 Neon Synthwave / Retro Arcade SFX and 1 seamlessly looping
8-bar BGM track in 22050 Hz, 16-bit signed mono PCM WAV format.

Usage:
    uv run --no-project --with numpy --with scipy python3 scripts/generate_audio.py
"""

from __future__ import annotations

import math
import wave
from pathlib import Path

import numpy as np
from scipy import signal

SR = 22050
NYQUIST = SR * 0.5
SEED = 20261208

SFX_TARGET_DB = -0.7
BGM_TARGET_DB = -6.0

ROOT_DIR = Path(__file__).resolve().parent.parent
SFX_DIR = ROOT_DIR / "app" / "src" / "main" / "assets" / "sfx"
MUSIC_DIR = ROOT_DIR / "app" / "src" / "main" / "assets" / "music"


# ---------------------------------------------------------------------------
# Core DSP utilities
# ---------------------------------------------------------------------------


def midi_to_hz(midi: float) -> float:
    return 440.0 * (2.0 ** ((midi - 69.0) / 12.0))


def phase_from_freq(freq: np.ndarray | float, n: int) -> np.ndarray:
    if np.isscalar(freq):
        f = np.full(n, float(freq), dtype=np.float64)
    else:
        f = np.asarray(freq, dtype=np.float64)
    return 2.0 * np.pi * np.cumsum(f) / SR


def bandlimited_saw(phase: np.ndarray, max_freq_hz: float, max_harmonics: int = 16) -> np.ndarray:
    n_harm = min(max_harmonics, max(1, int((NYQUIST * 0.88) / max(max_freq_hz, 20.0))))
    out = np.zeros_like(phase, dtype=np.float64)
    for k in range(1, n_harm + 1):
        out += ((-1.0) ** (k + 1)) * np.sin(k * phase) / k
    return out * (2.0 / np.pi)


def bandlimited_pulse(
    phase: np.ndarray,
    max_freq_hz: float,
    duty: float = 0.5,
    max_harmonics: int = 14,
) -> np.ndarray:
    n_harm = min(max_harmonics, max(1, int((NYQUIST * 0.88) / max(max_freq_hz, 20.0))))
    out = np.zeros_like(phase, dtype=np.float64)
    for k in range(1, n_harm + 1):
        amp = (2.0 / (k * np.pi)) * math.sin(k * np.pi * duty)
        if abs(amp) > 1e-6:
            out += amp * np.cos(k * phase)
    return out


def bandlimited_tri(phase: np.ndarray, max_freq_hz: float, max_harmonics: int = 9) -> np.ndarray:
    n_harm = min(max_harmonics, max(1, int((NYQUIST * 0.88) / max(max_freq_hz, 20.0))))
    out = np.zeros_like(phase, dtype=np.float64)
    for k in range(1, n_harm + 1, 2):
        sign = 1.0 if ((k - 1) // 2) % 2 == 0 else -1.0
        out += sign * np.sin(k * phase) / (k * k)
    return out * (8.0 / (np.pi * np.pi))


def butter_filter(x: np.ndarray, cutoff_hz: float | tuple[float, float], btype: str, order: int = 4) -> np.ndarray:
    if isinstance(cutoff_hz, tuple):
        wn = [max(20.0, min(c, NYQUIST * 0.95)) / NYQUIST for c in cutoff_hz]
    else:
        wn = max(20.0, min(cutoff_hz, NYQUIST * 0.95)) / NYQUIST
    sos = signal.butter(order, wn, btype=btype, output="sos")
    return signal.sosfilt(sos, x)


def soft_clip(x: np.ndarray, drive: float = 1.6) -> np.ndarray:
    if drive <= 0.0:
        return x
    return np.tanh(x * drive) / math.tanh(drive)


def edge_fade(x: np.ndarray, fade_in_ms: float = 2.0, fade_out_ms: float = 8.0) -> np.ndarray:
    out = x.copy()
    n = len(out)
    n_in = min(n // 2, max(1, int(round(SR * fade_in_ms / 1000.0))))
    n_out = min(n // 2, max(1, int(round(SR * fade_out_ms / 1000.0))))
    if n_in > 1:
        out[:n_in] *= 0.5 * (1.0 - np.cos(np.pi * np.linspace(0.0, 1.0, n_in)))
    if n_out > 1:
        out[-n_out:] *= 0.5 * (1.0 + np.cos(np.pi * np.linspace(0.0, 1.0, n_out)))
    out[0] = 0.0
    out[-1] = 0.0
    return out


def normalize_peak_db(x: np.ndarray, target_db: float, remove_dc: bool = True) -> np.ndarray:
    y = x.astype(np.float64, copy=True)
    if remove_dc:
        y -= np.mean(y)
    peak = float(np.max(np.abs(y)))
    if peak < 1e-12:
        return np.zeros_like(y)
    target_linear = 10.0 ** (target_db / 20.0)
    return y * (target_linear / peak)


def finalize_sfx(
    x: np.ndarray,
    drive: float = 1.9,
    fade_in_ms: float = 1.5,
    fade_out_ms: float = 10.0,
) -> np.ndarray:
    y = x.astype(np.float64, copy=True)
    y -= np.mean(y)
    y = soft_clip(y, drive=drive)
    y -= np.mean(y)
    y = edge_fade(y, fade_in_ms=fade_in_ms, fade_out_ms=fade_out_ms)
    return normalize_peak_db(y, SFX_TARGET_DB, remove_dc=False)


def write_wav_mono16(path: Path, samples: np.ndarray) -> int:
    path.parent.mkdir(parents=True, exist_ok=True)
    pcm = np.round(np.clip(samples, -1.0, 1.0) * 32767.0).astype("<i2")
    with wave.open(str(path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(SR)
        wf.writeframes(pcm.tobytes())
    return path.stat().st_size


def add_at(buf: np.ndarray, src: np.ndarray, start_idx: int, gain: float = 1.0) -> None:
    if start_idx >= len(buf):
        return
    end_idx = min(len(buf), start_idx + len(src))
    if end_idx <= start_idx:
        return
    buf[start_idx:end_idx] += src[: end_idx - start_idx] * gain


# ---------------------------------------------------------------------------
# 9 Neon Synthwave / Retro Arcade SFX
# ---------------------------------------------------------------------------


def synth_paddle_hit(rng: np.random.Generator) -> np.ndarray:
    """~90 ms: Punchy cyan synth pluck + subtle rubbery low thump."""
    dur = 0.090
    n = int(round(dur * SR))
    t = np.arange(n, dtype=np.float64) / SR

    # Upward cyan synth chirp 250 -> 430 Hz
    chirp_f = 250.0 + (430.0 - 250.0) * (1.0 - np.exp(-t / 0.016))
    chirp_p = phase_from_freq(chirp_f, n)
    pluck = (
        0.58 * bandlimited_tri(chirp_p, 430.0)
        + 0.30 * np.sin(chirp_p * 2.0)
        + 0.22 * bandlimited_saw(chirp_p, 430.0, max_harmonics=6)
    )
    pluck = butter_filter(pluck, 3400.0, "lowpass", order=3)
    pluck *= np.exp(-t / 0.032)

    # Subtle rubbery low thump around 140 Hz -> 95 Hz
    thump_f = 95.0 + 48.0 * np.exp(-t / 0.014)
    thump_p = phase_from_freq(thump_f, n)
    thump = np.sin(thump_p) * np.exp(-t / 0.026)

    # Tiny tactile surface click
    click = butter_filter(rng.standard_normal(n), (1800.0, 5200.0), "bandpass", order=2)
    click *= np.exp(-t / 0.004)

    mix = 0.85 * pluck + 0.52 * thump + 0.22 * click
    return finalize_sfx(mix, drive=1.9, fade_in_ms=1.5, fade_out_ms=10.0)


def synth_brick_hit(rng: np.random.Generator) -> np.ndarray:
    """~75 ms: Crisp glassy neon melodic ping (clean harmonic bell ~540 + 1080 Hz)."""
    dur = 0.075
    n = int(round(dur * SR))
    t = np.arange(n, dtype=np.float64) / SR

    # Slight initial pitch settle for glassy strike liveliness
    f0 = 540.0 * (1.0 + 0.025 * np.exp(-t / 0.006))
    p0 = phase_from_freq(f0, n)

    bell = (
        0.72 * np.sin(p0) * np.exp(-t / 0.036)
        + 0.44 * np.sin(2.0 * p0) * np.exp(-t / 0.024)
        + 0.20 * np.sin(3.0 * p0) * np.exp(-t / 0.016)
        + 0.10 * np.sin(4.0 * p0) * np.exp(-t / 0.010)
    )

    # Glassy strike transient
    strike = butter_filter(rng.standard_normal(n), (2600.0, 6800.0), "bandpass", order=2)
    strike *= np.exp(-t / 0.0035)

    mix = 0.92 * bell + 0.26 * strike
    return finalize_sfx(mix, drive=1.7, fade_in_ms=1.2, fade_out_ms=9.0)


def synth_armored_brick_hit(rng: np.random.Generator) -> np.ndarray:
    """~135 ms: Metallic neon shield clang (inharmonic modes + tight HP impact click)."""
    dur = 0.135
    n = int(round(dur * SR))
    t = np.arange(n, dtype=np.float64) / SR

    modes = [
        (960.0, 0.50, 0.055),
        (1510.0, 0.42, 0.044),
        (2390.0, 0.34, 0.034),
        (3620.0, 0.24, 0.024),
        (430.0, 0.28, 0.028),  # low shield plate body
    ]
    clang = np.zeros(n, dtype=np.float64)
    # Subtle FM metallic bite at impact
    fm_mod = 0.45 * np.sin(2.0 * np.pi * 610.0 * t) * np.exp(-t / 0.016)
    for freq, amp, tau in modes:
        clang += amp * np.sin(2.0 * np.pi * freq * t + fm_mod) * np.exp(-t / tau)

    # Tight high-pass impact click
    click = butter_filter(rng.standard_normal(n), 2800.0, "highpass", order=3)
    click *= np.exp(-t / 0.006)

    mix = 0.85 * clang + 0.55 * click
    return finalize_sfx(mix, drive=2.2, fade_in_ms=1.2, fade_out_ms=14.0)


def synth_brick_break(rng: np.random.Generator) -> np.ndarray:
    """~165 ms: Crystalline neon shatter + energetic burst."""
    dur = 0.165
    n = int(round(dur * SR))
    t = np.arange(n, dtype=np.float64) / SR

    # Quick descending synth crunch for energetic pop
    crunch_f = 155.0 + 540.0 * np.exp(-t / 0.024)
    crunch_p = phase_from_freq(crunch_f, n)
    crunch = (
        0.55 * bandlimited_pulse(crunch_p, 695.0, duty=0.35, max_harmonics=8)
        + 0.45 * bandlimited_saw(crunch_p, 695.0, max_harmonics=8)
    )
    crunch = butter_filter(crunch, 2600.0, "lowpass", order=3)
    crunch *= np.exp(-t / 0.036)

    # Bright filtered shatter burst
    noise = rng.standard_normal(n)
    shatter = butter_filter(noise, (1600.0, 7800.0), "bandpass", order=3)
    shatter *= (0.75 * np.exp(-t / 0.032) + 0.35 * np.exp(-t / 0.068))

    # Staggered crystalline sparkle shards
    shards = np.zeros(n, dtype=np.float64)
    shard_specs = [
        (0.000, 1980.0, 0.38, 0.030),
        (0.014, 2740.0, 0.34, 0.028),
        (0.030, 3560.0, 0.30, 0.026),
        (0.048, 4280.0, 0.26, 0.024),
        (0.068, 5120.0, 0.22, 0.022),
    ]
    for onset_s, freq, amp, tau in shard_specs:
        idx = int(round(onset_s * SR))
        rem = n - idx
        if rem <= 4:
            continue
        ts = np.arange(rem, dtype=np.float64) / SR
        ping = (np.sin(2.0 * np.pi * freq * ts) + 0.35 * np.sin(2.0 * np.pi * freq * 1.5 * ts))
        ping *= np.exp(-ts / tau) * (1.0 - np.exp(-ts / 0.0012))
        add_at(shards, ping, idx, gain=amp)

    mix = 0.72 * crunch + 0.70 * shatter + 0.78 * shards
    return finalize_sfx(mix, drive=2.1, fade_in_ms=1.2, fade_out_ms=16.0)


def synth_multiball(rng: np.random.Generator) -> np.ndarray:
    """~420 ms: Golden power-up rising synth arpeggio (C5-E5-G5-C6-E6)."""
    del rng
    dur = 0.420
    n = int(round(dur * SR))
    buf = np.zeros(n, dtype=np.float64)

    # C5, E5, G5, C6, E6
    notes = [
        (0.000, 72, 0.130, 0.55),
        (0.058, 76, 0.140, 0.62),
        (0.116, 79, 0.160, 0.68),
        (0.174, 84, 0.210, 0.76),
        (0.232, 88, 0.185, 0.85),
    ]
    for onset_s, midi, note_dur, amp in notes:
        idx = int(round(onset_s * SR))
        m = min(n - idx, int(round(note_dur * SR)))
        if m <= 4:
            continue
        t = np.arange(m, dtype=np.float64) / SR
        f = midi_to_hz(midi)
        p1 = phase_from_freq(f, m)
        p2 = phase_from_freq(f * 1.0055, m)  # shimmering chorus detune
        osc = (
            0.46 * bandlimited_pulse(p1, f, duty=0.35, max_harmonics=10)
            + 0.34 * bandlimited_tri(p2, f * 1.0055, max_harmonics=7)
            + 0.25 * np.sin(2.0 * p1) * np.exp(-t / 0.055)
        )
        env = (1.0 - np.exp(-t / 0.003)) * np.exp(-t / (note_dur * 0.62))
        add_at(buf, osc * env, idx, gain=amp)

    # Warm golden sub-chord bed (C4 + G4) rising smoothly
    t_all = np.arange(n, dtype=np.float64) / SR
    bed = (
        0.22 * np.sin(2.0 * np.pi * midi_to_hz(60) * t_all)
        + 0.16 * np.sin(2.0 * np.pi * midi_to_hz(67) * t_all)
    )
    bed *= (1.0 - np.exp(-t_all / 0.04)) * np.exp(-np.maximum(0.0, t_all - 0.24) / 0.09)
    buf += bed

    buf = butter_filter(buf, 6800.0, "lowpass", order=3)
    return finalize_sfx(buf, drive=1.9, fade_in_ms=2.0, fade_out_ms=24.0)


def synth_life_lost(rng: np.random.Generator) -> np.ndarray:
    """~460 ms: Descending retro power-down sweep (two-step falling bass drop + soft sub thud)."""
    del rng
    dur = 0.460
    n = int(round(dur * SR))
    t = np.arange(n, dtype=np.float64) / SR

    # Two-step falling synth frequency contour
    split_s = 0.155
    freq = np.empty(n, dtype=np.float64)
    m1 = t < split_s
    t1 = t[m1] / split_s
    t2 = (t[~m1] - split_s) / (dur - split_s)
    freq[m1] = 330.0 * ((205.0 / 330.0) ** (t1 ** 1.15))
    freq[~m1] = 220.0 * ((66.0 / 220.0) ** (t2 ** 1.25))

    p = phase_from_freq(freq, n)
    p_det = phase_from_freq(freq * 0.994, n)
    raw = (
        0.52 * bandlimited_saw(p, 330.0, max_harmonics=12)
        + 0.40 * bandlimited_pulse(p_det, 330.0, duty=0.40, max_harmonics=10)
        + 0.30 * np.sin(0.5 * p)  # sub-octave power-down body
    )

    # Filter sweep from bright -> dark as power drops
    bright = butter_filter(raw, 2200.0, "lowpass", order=3)
    dark = butter_filter(raw, 520.0, "lowpass", order=3)
    morph = np.exp(-t / 0.18)
    sweep = morph * bright + (1.0 - morph) * dark

    # Envelope with natural power-down decay and subtle step articulation at split_s
    env = (1.0 - np.exp(-t / 0.006)) * np.exp(-t / 0.34)
    dip = 1.0 - 0.35 * np.exp(-((t - split_s) / 0.012) ** 2)
    sweep *= env * dip

    # Soft sub thud at the second drop impact
    thud = np.zeros(n, dtype=np.float64)
    idx_thud = int(round(split_s * SR))
    nt = n - idx_thud
    tt = np.arange(nt, dtype=np.float64) / SR
    tf = 52.0 + 78.0 * np.exp(-tt / 0.025)
    thud_wave = np.sin(phase_from_freq(tf, nt)) * np.exp(-tt / 0.075)
    add_at(thud, thud_wave, idx_thud, gain=0.65)

    mix = 0.85 * sweep + 0.55 * thud
    return finalize_sfx(mix, drive=1.9, fade_in_ms=2.5, fade_out_ms=34.0)


def synth_wave_clear(rng: np.random.Generator) -> np.ndarray:
    """~680 ms: Uplifting 4-note neon arcade victory fanfare (C5-E5-G5-C6 + fifth harmony)."""
    del rng
    dur = 0.680
    n = int(round(dur * SR))
    buf = np.zeros(n, dtype=np.float64)

    # Lead: C5 -> E5 -> G5 -> C6, Harmony: G4 -> B4 -> D5 -> G5 (warm fifths)
    steps = [
        (0.000, 72, 67, 0.105, 0.72),
        (0.095, 76, 71, 0.105, 0.76),
        (0.190, 79, 74, 0.115, 0.82),
        (0.295, 84, 79, 0.380, 0.92),
    ]
    for idx_step, (onset_s, lead_m, harm_m, ndur, amp) in enumerate(steps):
        idx = int(round(onset_s * SR))
        m = min(n - idx, int(round(ndur * SR)))
        t = np.arange(m, dtype=np.float64) / SR

        f_lead = midi_to_hz(lead_m)
        f_harm = midi_to_hz(harm_m)
        if idx_step == 3:
            # Gentle celebratory vibrato on sustained final C6
            vib = 1.0 + 0.0055 * np.sin(2.0 * np.pi * 6.5 * t) * (1.0 - np.exp(-t / 0.08))
            p_l1 = phase_from_freq(f_lead * vib, m)
            p_l2 = phase_from_freq(f_lead * 1.004 * vib, m)
        else:
            p_l1 = phase_from_freq(f_lead, m)
            p_l2 = phase_from_freq(f_lead * 1.004, m)

        lead = (
            0.48 * bandlimited_pulse(p_l1, f_lead, duty=0.38, max_harmonics=10)
            + 0.34 * bandlimited_saw(p_l2, f_lead, max_harmonics=8)
            + 0.24 * bandlimited_tri(p_l1, f_lead, max_harmonics=6)
        )
        p_h = phase_from_freq(f_harm, m)
        harm = 0.55 * bandlimited_tri(p_h, f_harm, max_harmonics=6) + 0.35 * bandlimited_pulse(
            p_h, f_harm, duty=0.5, max_harmonics=6
        )

        attack = 1.0 - np.exp(-t / 0.004)
        decay_tau = 0.26 if idx_step == 3 else 0.095
        env = attack * np.exp(-t / decay_tau)
        note_mix = (0.76 * lead + 0.40 * harm) * env
        add_at(buf, note_mix, idx, gain=amp)

        # Add warm C4 bass anchor + sparkle on the final resolution chord
        if idx_step == 3:
            f_bass = midi_to_hz(60)
            bass = (0.55 * np.sin(2.0 * np.pi * f_bass * t) + 0.35 * bandlimited_tri(phase_from_freq(f_bass, m), f_bass))
            bass *= attack * np.exp(-t / 0.28)
            sparkle = np.sin(2.0 * np.pi * midi_to_hz(91) * t) * np.exp(-t / 0.11)  # G6 shimmer
            add_at(buf, 0.42 * bass + 0.18 * sparkle, idx, gain=1.0)

    buf = butter_filter(buf, 6200.0, "lowpass", order=3)
    return finalize_sfx(buf, drive=1.9, fade_in_ms=2.0, fade_out_ms=36.0)


def synth_game_over(rng: np.random.Generator) -> np.ndarray:
    """~820 ms: Dramatic retro synth cadence (A4-G4-F4-E4 descending minor resolution)."""
    del rng
    dur = 0.820
    n = int(round(dur * SR))
    buf = np.zeros(n, dtype=np.float64)

    # A4 -> G4 -> F4 -> E4 with bass roots A2 -> G2 -> F2 -> E2
    cadence = [
        (0.000, 69, 45, 0.175, 0.82),
        (0.165, 67, 43, 0.175, 0.78),
        (0.330, 65, 41, 0.175, 0.75),
        (0.495, 64, 40, 0.320, 0.88),
    ]
    for step_idx, (onset_s, lead_m, bass_m, ndur, amp) in enumerate(cadence):
        idx = int(round(onset_s * SR))
        m = min(n - idx, int(round(ndur * SR)))
        t = np.arange(m, dtype=np.float64) / SR

        f_l = midi_to_hz(lead_m)
        f_b = midi_to_hz(bass_m)
        # Slight dramatic downward pitch sag on the final E4
        if step_idx == 3:
            bend = 1.0 - 0.008 * (t / ndur) ** 1.6
            p_l1 = phase_from_freq(f_l * bend, m)
            p_l2 = phase_from_freq(f_l * 1.005 * bend, m)
        else:
            p_l1 = phase_from_freq(f_l, m)
            p_l2 = phase_from_freq(f_l * 1.005, m)

        lead_raw = (
            0.52 * bandlimited_saw(p_l1, f_l, max_harmonics=12)
            + 0.42 * bandlimited_saw(p_l2, f_l, max_harmonics=12)
            + 0.26 * bandlimited_pulse(p_l1, f_l, duty=0.45, max_harmonics=8)
        )
        lead_bright = butter_filter(lead_raw, 2900.0, "lowpass", order=3)
        lead_dark = butter_filter(lead_raw, 880.0, "lowpass", order=3)
        f_env = np.exp(-t / 0.085)
        lead = f_env * lead_bright + (1.0 - f_env) * lead_dark

        p_b = phase_from_freq(f_b, m)
        bass = 0.65 * bandlimited_saw(p_b, f_b, max_harmonics=8) + 0.55 * np.sin(p_b)
        bass = butter_filter(bass, 480.0, "lowpass", order=3)

        attack = 1.0 - np.exp(-t / 0.008)
        tau = 0.24 if step_idx == 3 else 0.145
        env = attack * np.exp(-t / tau)
        # Add minor-third inner voice on final resolution (B3 + G#3? Keep dark E-minor / power fifth B3)
        inner = 0.0
        if step_idx == 3:
            p_in = phase_from_freq(midi_to_hz(59), m)  # B3 fifth over E2
            inner = 0.25 * bandlimited_tri(p_in, midi_to_hz(59)) * env

        add_at(buf, (0.72 * lead + 0.56 * bass) * env + inner, idx, gain=amp)

    return finalize_sfx(buf, drive=1.9, fade_in_ms=3.0, fade_out_ms=48.0)


def synth_ui_tap(rng: np.random.Generator) -> np.ndarray:
    """~48 ms: Crisp, short, tactile UI blip/click (1050->1580 Hz micro-chirp)."""
    del rng
    dur = 0.048
    n = int(round(dur * SR))
    t = np.arange(n, dtype=np.float64) / SR

    f = 1050.0 + (1580.0 - 1050.0) * (1.0 - np.exp(-t / 0.009))
    p = phase_from_freq(f, n)
    blip = (
        0.78 * np.sin(p) * np.exp(-t / 0.014)
        + 0.24 * np.sin(2.0 * p) * np.exp(-t / 0.007)
        + 0.18 * np.sin(0.5 * p) * np.exp(-t / 0.011)
    )
    blip = butter_filter(blip, 4200.0, "lowpass", order=2)
    return finalize_sfx(blip, drive=1.5, fade_in_ms=1.5, fade_out_ms=8.0)


def synth_laser_fire(rng: np.random.Generator) -> np.ndarray:
    """~85 ms: Crisp neon twin-turret synth laser pew (1680 -> 340 Hz sweep)."""
    dur = 0.085
    n = int(round(dur * SR))
    t = np.arange(n, dtype=np.float64) / SR

    f = 340.0 + 1340.0 * np.exp(-t / 0.022)
    p = phase_from_freq(f, n)
    beam = (
        0.58 * bandlimited_pulse(p, 1680.0, duty=0.30, max_harmonics=8)
        + 0.42 * bandlimited_saw(p, 1680.0, max_harmonics=8)
        + 0.28 * np.sin(p * 2.0) * np.exp(-t / 0.018)
    )
    beam = butter_filter(beam, 4800.0, "lowpass", order=3)
    beam *= (1.0 - np.exp(-t / 0.0018)) * np.exp(-t / 0.028)

    snap = butter_filter(rng.standard_normal(n), (2200.0, 6200.0), "bandpass", order=2)
    snap *= np.exp(-t / 0.004)

    mix = 0.90 * beam + 0.26 * snap
    return finalize_sfx(mix, drive=2.0, fade_in_ms=1.0, fade_out_ms=10.0)


def synth_explosion(rng: np.random.Generator) -> np.ndarray:
    """~310 ms: Punchy neon arcade detonation (sub boom + crackle burst + crunch)."""
    dur = 0.310
    n = int(round(dur * SR))
    t = np.arange(n, dtype=np.float64) / SR

    # Deep sub-bass pitch drop 155 -> 38 Hz
    sub_f = 38.0 + 117.0 * np.exp(-t / 0.036)
    sub_p = phase_from_freq(sub_f, n)
    sub = (0.85 * np.sin(sub_p) + 0.35 * bandlimited_tri(sub_p, 160.0)) * np.exp(-t / 0.115)

    # Mid-band synth crunch
    mid_f = 92.0 + 260.0 * np.exp(-t / 0.028)
    mid_p = phase_from_freq(mid_f, n)
    crunch = bandlimited_saw(mid_p, 360.0, max_harmonics=10)
    crunch = butter_filter(crunch, 1400.0, "lowpass", order=3) * np.exp(-t / 0.068)

    # Filtered detonation noise roar + bright debris crackle
    noise = rng.standard_normal(n)
    roar = butter_filter(noise, (160.0, 2600.0), "bandpass", order=3)
    roar *= (0.70 * np.exp(-t / 0.055) + 0.45 * np.exp(-t / 0.125))
    crackle = butter_filter(rng.standard_normal(n), (2800.0, 7200.0), "bandpass", order=2)
    crackle *= np.exp(-t / 0.030)

    mix = 0.95 * sub + 0.60 * crunch + 0.85 * roar + 0.42 * crackle
    return finalize_sfx(mix, drive=2.4, fade_in_ms=1.5, fade_out_ms=34.0)


def synth_powerup_pickup(rng: np.random.Generator) -> np.ndarray:
    """~230 ms: Bright ascending arcade synth shimmer (G5-B5-D6-G6)."""
    del rng
    dur = 0.230
    n = int(round(dur * SR))
    buf = np.zeros(n, dtype=np.float64)

    notes = [
        (0.000, 79, 0.080, 0.65),
        (0.042, 83, 0.085, 0.72),
        (0.084, 86, 0.095, 0.80),
        (0.126, 91, 0.105, 0.92),
    ]
    for onset_s, midi, ndur, amp in notes:
        idx = int(round(onset_s * SR))
        m = min(n - idx, int(round(ndur * SR)))
        if m <= 4:
            continue
        t = np.arange(m, dtype=np.float64) / SR
        f = midi_to_hz(midi)
        p1 = phase_from_freq(f, m)
        p2 = phase_from_freq(f * 1.005, m)
        osc = (
            0.52 * bandlimited_tri(p1, f, max_harmonics=6)
            + 0.36 * bandlimited_pulse(p2, f * 1.005, duty=0.35, max_harmonics=8)
            + 0.24 * np.sin(2.0 * p1) * np.exp(-t / 0.032)
        )
        env = (1.0 - np.exp(-t / 0.0025)) * np.exp(-t / (ndur * 0.62))
        add_at(buf, osc * env, idx, gain=amp)

    buf = butter_filter(buf, 7200.0, "lowpass", order=3)
    return finalize_sfx(buf, drive=1.8, fade_in_ms=1.5, fade_out_ms=18.0)


def synth_shield_bounce(rng: np.random.Generator) -> np.ndarray:
    """~175 ms: Resonant energy-barrier deflection (upward harmonic swell + ping)."""
    dur = 0.175
    n = int(round(dur * SR))
    t = np.arange(n, dtype=np.float64) / SR

    f_main = 280.0 + 360.0 * (1.0 - np.exp(-t / 0.034))
    p_main = phase_from_freq(f_main, n)
    p_fifth = phase_from_freq(f_main * 1.5, n)
    barrier = (
        0.64 * np.sin(p_main)
        + 0.36 * bandlimited_tri(p_fifth, 960.0, max_harmonics=6)
        + 0.22 * np.sin(p_main * 3.0) * np.exp(-t / 0.040)
    )
    barrier *= (1.0 - np.exp(-t / 0.003)) * np.exp(-t / 0.068)

    # Crystalline force-field spark transient
    spark = butter_filter(rng.standard_normal(n), (2600.0, 6800.0), "bandpass", order=3)
    spark *= np.exp(-t / 0.012)

    mix = 0.90 * barrier + 0.30 * spark
    return finalize_sfx(mix, drive=1.8, fade_in_ms=1.5, fade_out_ms=20.0)


def synth_extra_life(rng: np.random.Generator) -> np.ndarray:
    """~480 ms: Celebratory 1-UP arcade chime (E5-G5-E6-C6-D6-G6)."""
    del rng
    dur = 0.480
    n = int(round(dur * SR))
    buf = np.zeros(n, dtype=np.float64)

    notes = [
        (0.000, 76, 0.075, 0.68),
        (0.065, 79, 0.075, 0.72),
        (0.130, 88, 0.080, 0.80),
        (0.195, 84, 0.080, 0.78),
        (0.260, 86, 0.085, 0.82),
        (0.325, 91, 0.155, 0.95),
    ]
    for onset_s, midi, ndur, amp in notes:
        idx = int(round(onset_s * SR))
        m = min(n - idx, int(round(ndur * SR)))
        if m <= 4:
            continue
        t = np.arange(m, dtype=np.float64) / SR
        f = midi_to_hz(midi)
        p1 = phase_from_freq(f, m)
        p2 = phase_from_freq(f * 1.004, m)
        osc = (
            0.50 * bandlimited_pulse(p1, f, duty=0.38, max_harmonics=9)
            + 0.36 * bandlimited_tri(p2, f, max_harmonics=6)
            + 0.22 * np.sin(2.0 * p1) * np.exp(-t / 0.045)
        )
        env = (1.0 - np.exp(-t / 0.0025)) * np.exp(-t / (ndur * 0.70))
        add_at(buf, osc * env, idx, gain=amp)

    buf = butter_filter(buf, 7000.0, "lowpass", order=3)
    return finalize_sfx(buf, drive=1.8, fade_in_ms=1.8, fade_out_ms=26.0)


# ---------------------------------------------------------------------------
# Seamlessly Looping 8-Bar Synthwave BGM (144 BPM, 294000 samples)
# ---------------------------------------------------------------------------


def synth_neon_pulse_bgm(rng: np.random.Generator) -> tuple[np.ndarray, dict[str, float]]:
    """8 bars at 144 BPM (32 beats = 13.3333 s, exact 294000 samples).

    Progression: Am - F - C - G | Am - F - Dm - E.
    Renders 2 full cycles + small crossfade tail so all filter states,
    delay echoes, and note tails wrap seamlessly from bar 8 into bar 1.
    """
    bpm = 144.0
    beats_per_cycle = 32
    cycle_samples = int(round(beats_per_cycle * 60.0 / bpm * SR))
    assert cycle_samples == 294000, f"Unexpected cycle_samples={cycle_samples}"

    # Render 2 cycles + 64-sample wrap lookahead for mathematically seamless splice
    xfade = 64
    total_samples = 2 * cycle_samples + xfade
    sec_per_beat = 60.0 / bpm
    sec_per_step = sec_per_beat / 4.0  # 16th note
    steps_per_cycle = beats_per_cycle * 4  # 128 16th-note steps

    # 8-bar progression: Am - F - C - G | Am - F - Dm - E
    chords = [
        # (bass_midi, pad_triad, arp_notes)
        (45, (57, 60, 64), (69, 72, 76, 81)),  # Am
        (41, (53, 57, 60), (65, 69, 72, 77)),  # F
        (48, (55, 60, 64), (67, 72, 76, 79)),  # C
        (43, (55, 59, 62), (67, 71, 74, 79)),  # G
        (45, (57, 60, 64), (69, 72, 76, 81)),  # Am
        (41, (53, 57, 60), (65, 69, 72, 77)),  # F
        (38, (53, 57, 62), (65, 69, 74, 77)),  # Dm
        (40, (56, 59, 64), (68, 71, 76, 80)),  # E
    ]

    # Catchy 8-bar synthwave lead hook (step_in_cycle, midi, length_in_16ths)
    lead_phrase = [
        # Bar 1 (Am)
        (0, 76, 3), (3, 72, 3), (6, 76, 2), (8, 81, 4), (12, 79, 4),
        # Bar 2 (F)
        (16, 77, 3), (19, 76, 3), (22, 72, 2), (24, 69, 6), (30, 72, 2),
        # Bar 3 (C)
        (32, 76, 3), (35, 79, 3), (38, 76, 2), (40, 72, 4), (44, 74, 4),
        # Bar 4 (G)
        (48, 74, 6), (54, 71, 2), (56, 74, 4), (60, 79, 4),
        # Bar 5 (Am)
        (64, 81, 3), (67, 79, 3), (70, 76, 2), (72, 81, 4), (76, 84, 4),
        # Bar 6 (F)
        (80, 81, 3), (83, 77, 3), (86, 76, 2), (88, 72, 6), (94, 74, 2),
        # Bar 7 (Dm)
        (96, 77, 3), (99, 74, 3), (102, 77, 2), (104, 81, 4), (108, 77, 4),
        # Bar 8 (E) -> leads smoothly back into Bar 1 (Am)
        (112, 76, 6), (118, 74, 2), (120, 71, 4), (124, 76, 4),
    ]

    bass_bus = np.zeros(total_samples, dtype=np.float64)
    arp_bus = np.zeros(total_samples, dtype=np.float64)
    lead_bus = np.zeros(total_samples, dtype=np.float64)
    pad_bus = np.zeros(total_samples, dtype=np.float64)
    drum_bus = np.zeros(total_samples, dtype=np.float64)

    # Pre-synthesize deterministic drum one-shots (reused across all cycles so
    # cycle 1 and cycle 2 match identically at the seam!)
    kick_n = int(round(0.16 * SR))
    tk = np.arange(kick_n, dtype=np.float64) / SR
    kf = 48.0 + 108.0 * np.exp(-tk / 0.018)
    kick_os = np.sin(phase_from_freq(kf, kick_n)) * np.exp(-tk / 0.055)
    kick_click = butter_filter(rng.standard_normal(kick_n), (900.0, 3200.0), "bandpass", order=2) * np.exp(-tk / 0.004)
    kick_shot = edge_fade(0.92 * kick_os + 0.16 * kick_click, fade_in_ms=0.8, fade_out_ms=10.0)

    snare_n = int(round(0.15 * SR))
    ts = np.arange(snare_n, dtype=np.float64) / SR
    snare_body = np.sin(phase_from_freq(155.0 + 65.0 * np.exp(-ts / 0.015), snare_n)) * np.exp(-ts / 0.036)
    snare_noise = butter_filter(rng.standard_normal(snare_n), (1100.0, 6200.0), "bandpass", order=2) * np.exp(-ts / 0.048)
    snare_shot = edge_fade(0.48 * snare_body + 0.58 * snare_noise, fade_in_ms=0.8, fade_out_ms=12.0)

    hat_n = int(round(0.055 * SR))
    th = np.arange(hat_n, dtype=np.float64) / SR
    hat_noise = butter_filter(rng.standard_normal(hat_n), (5200.0, 9600.0), "bandpass", order=3)
    hat_shot = edge_fade(hat_noise * np.exp(-th / 0.015), fade_in_ms=0.5, fade_out_ms=6.0)

    # Render 2 full cycles + 1 bar margin (clamped into total_samples)
    total_cycles_to_schedule = 3
    for cyc in range(total_cycles_to_schedule):
        cyc_offset = cyc * cycle_samples
        if cyc_offset >= total_samples:
            break

        # 1. Warm pad per bar (1 bar = 16 steps)
        for bar_idx, (_, pad_notes, _) in enumerate(chords):
            bar_start = cyc_offset + int(round(bar_idx * 16 * sec_per_step * SR))
            if bar_start >= total_samples:
                break
            bar_len = int(round((16 * sec_per_step + 0.06) * SR))
            t = np.arange(bar_len, dtype=np.float64) / SR
            pad_wave = np.zeros(bar_len, dtype=np.float64)
            for pm in pad_notes:
                f = midi_to_hz(pm)
                pad_wave += 0.35 * bandlimited_saw(phase_from_freq(f, bar_len), f, max_harmonics=6)
                pad_wave += 0.30 * bandlimited_tri(phase_from_freq(f * 1.003, bar_len), f, max_harmonics=5)
            # Gentle quarter-note sidechain pump so the groove breathes
            pump = 0.72 + 0.28 * (0.5 - 0.5 * np.cos(2.0 * np.pi * t / sec_per_beat))
            env = (1.0 - np.exp(-t / 0.045)) * np.minimum(1.0, np.exp(-np.maximum(0.0, t - 16 * sec_per_step) / 0.025))
            add_at(pad_bus, pad_wave * pump * env, bar_start, gain=0.22)

        # 2. Driving 8th-note synthwave bassline + 16th-note arpeggio + drum groove
        arp_pattern = (0, 1, 2, 3, 2, 1, 2, 3)
        for step in range(steps_per_cycle):
            pos = cyc_offset + int(round(step * sec_per_step * SR))
            if pos >= total_samples:
                break
            bar_idx = step // 16
            step_in_bar = step % 16
            bass_root, _, arp_notes = chords[bar_idx]

            # Bass on every 8th note (even 16th steps), octave pop on offbeat 8ths
            if step_in_bar % 2 == 0:
                is_octave = (step_in_bar % 4 == 2)
                bm = bass_root + (12 if is_octave else 0)
                fb = midi_to_hz(bm)
                blen = int(round(sec_per_step * 1.90 * SR))
                tb = np.arange(blen, dtype=np.float64) / SR
                pb1 = phase_from_freq(fb, blen)
                pb2 = phase_from_freq(fb * 0.996, blen)
                b_raw = (
                    0.50 * bandlimited_saw(pb1, fb, max_harmonics=10)
                    + 0.38 * bandlimited_pulse(pb2, fb, duty=0.38, max_harmonics=8)
                    + 0.34 * np.sin(pb1)
                )
                b_env = (1.0 - np.exp(-tb / 0.004)) * np.exp(-tb / 0.14)
                b_gain = 0.52 if not is_octave else 0.38
                add_at(bass_bus, b_raw * b_env, pos, gain=b_gain)

            # Sparkling 16th-note neon arpeggio (gentle and rhythmic)
            arp_m = arp_notes[arp_pattern[step_in_bar % len(arp_pattern)]]
            fa = midi_to_hz(arp_m)
            alen = int(round(sec_per_step * 1.25 * SR))
            ta = np.arange(alen, dtype=np.float64) / SR
            pa = phase_from_freq(fa, alen)
            a_raw = (
                0.55 * bandlimited_tri(pa, fa, max_harmonics=6)
                + 0.45 * bandlimited_pulse(pa, fa, duty=0.28, max_harmonics=8)
            )
            accent = 1.0 if (step_in_bar % 4 == 0) else (0.72 if step_in_bar % 2 == 0 else 0.52)
            a_env = (1.0 - np.exp(-ta / 0.0025)) * np.exp(-ta / 0.062)
            add_at(arp_bus, a_raw * a_env, pos, gain=0.22 * accent)

            # Drums: soft punchy kick on beats 1 & 3 (plus bar 4/8 pickup), snare on 2 & 4, crisp hi-hat groove
            if step_in_bar in (0, 8) or (bar_idx in (3, 7) and step_in_bar == 14):
                k_gain = 0.78 if step_in_bar in (0, 8) else 0.55
                add_at(drum_bus, kick_shot, pos, gain=k_gain)
            if step_in_bar in (4, 12):
                add_at(drum_bus, snare_shot, pos, gain=0.42)
            if step_in_bar % 2 == 0:
                h_gain = 0.19 if step_in_bar % 4 == 2 else 0.11
                add_at(drum_bus, hat_shot, pos, gain=h_gain)

        # 3. Catchy neon synthwave lead melody
        for onset_step, lm, len_steps in lead_phrase:
            pos = cyc_offset + int(round(onset_step * sec_per_step * SR))
            if pos >= total_samples:
                break
            fl = midi_to_hz(lm)
            llen = int(round((len_steps * sec_per_step + 0.03) * SR))
            tl = np.arange(llen, dtype=np.float64) / SR
            vib = 1.0 + 0.004 * np.sin(2.0 * np.pi * 5.8 * tl) * (1.0 - np.exp(-tl / 0.10))
            pl1 = phase_from_freq(fl * vib, llen)
            pl2 = phase_from_freq(fl * 1.0038 * vib, llen)
            l_raw = (
                0.48 * bandlimited_pulse(pl1, fl, duty=0.35, max_harmonics=9)
                + 0.36 * bandlimited_tri(pl2, fl, max_harmonics=6)
                + 0.22 * bandlimited_saw(pl1, fl, max_harmonics=7)
            )
            gate_end = len_steps * sec_per_step * 0.88
            release = np.exp(-np.maximum(0.0, tl - gate_end) / 0.028)
            l_env = (1.0 - np.exp(-tl / 0.006)) * (0.65 + 0.35 * np.exp(-tl / 0.12)) * release
            add_at(lead_bus, l_raw * l_env, pos, gain=0.36)

    # Bus filtering for a clean, cohesive, non-fatiguing neon mix
    bass_bus = butter_filter(bass_bus, 620.0, "lowpass", order=3)
    pad_bus = butter_filter(pad_bus, (180.0, 1450.0), "bandpass", order=2)
    arp_bus = butter_filter(arp_bus, (300.0, 4400.0), "bandpass", order=2)
    lead_bus = butter_filter(lead_bus, 4600.0, "lowpass", order=3)

    # Tempo-synced dotted-8th (3-step) subtle synthwave echo on lead + arp
    delay_samples = int(round(3.0 * sec_per_step * SR))
    echo_src = 0.55 * lead_bus + 0.35 * arp_bus
    echo_1 = np.zeros_like(echo_src)
    echo_1[delay_samples:] = echo_src[:-delay_samples] * 0.26
    echo_2 = np.zeros_like(echo_src)
    echo_2[2 * delay_samples :] = echo_src[: -2 * delay_samples] * 0.10
    echo_bus = butter_filter(echo_1 + echo_2, 2600.0, "lowpass", order=2)

    # Combine buses and apply gentle glue saturation across the full 2-cycle buffer
    full_mix = (
        0.92 * bass_bus
        + 0.78 * drum_bus
        + 0.72 * pad_bus
        + 0.70 * arp_bus
        + 0.90 * lead_bus
        + 0.65 * echo_bus
    )
    full_mix = butter_filter(full_mix, 34.0, "highpass", order=2)
    full_mix = soft_clip(full_mix, drive=2.3)

    # Slice the 2nd full cycle [cycle_samples : 2 * cycle_samples]
    loop = full_mix[cycle_samples : 2 * cycle_samples].copy()
    lookahead = full_mix[2 * cycle_samples : 2 * cycle_samples + xfade]

    # Measure raw seam discontinuity before tiny lookahead blend
    raw_seam_delta = float(abs(loop[-1] - loop[0]))

    # Smooth 64-sample (~2.9 ms) wrap blend using exact cycle-3 continuation
    w = 0.5 * (1.0 - np.cos(np.pi * np.linspace(0.0, 1.0, xfade)))
    loop[:xfade] = (1.0 - w) * lookahead + w * loop[:xfade]

    loop = normalize_peak_db(loop, BGM_TARGET_DB, remove_dc=True)

    # Measure final seam metrics on the exact int16 quantized loop
    pcm = np.round(np.clip(loop, -1.0, 1.0) * 32767.0).astype(np.int16)
    seam_delta_norm = float(abs(loop[-1] - loop[0]))
    seam_delta_int16 = int(abs(int(pcm[-1]) - int(pcm[0])))
    typical_step_int16 = float(np.median(np.abs(np.diff(pcm.astype(np.int32)))))

    seam_info = {
        "raw_seam_delta_float": raw_seam_delta,
        "final_seam_delta_float": seam_delta_norm,
        "final_seam_delta_int16": float(seam_delta_int16),
        "median_step_int16": typical_step_int16,
    }
    return loop, seam_info


def main() -> None:
    rng = np.random.default_rng(SEED)
    powerup_rng = np.random.default_rng(SEED + 143)

    sfx_generators = [
        ("paddle_hit.wav", synth_paddle_hit, rng),
        ("brick_hit.wav", synth_brick_hit, rng),
        ("armored_brick_hit.wav", synth_armored_brick_hit, rng),
        ("brick_break.wav", synth_brick_break, rng),
        ("multiball.wav", synth_multiball, rng),
        ("life_lost.wav", synth_life_lost, rng),
        ("wave_clear.wav", synth_wave_clear, rng),
        ("game_over.wav", synth_game_over, rng),
        ("ui_tap.wav", synth_ui_tap, rng),
        ("laser_fire.wav", synth_laser_fire, powerup_rng),
        ("explosion.wav", synth_explosion, powerup_rng),
        ("powerup_pickup.wav", synth_powerup_pickup, powerup_rng),
        ("shield_bounce.wav", synth_shield_bounce, powerup_rng),
        ("extra_life.wav", synth_extra_life, powerup_rng),
    ]

    print(f"Generating Neon Breaker audio ({SR} Hz, 16-bit mono PCM)...")
    for filename, fn, gen_rng in sfx_generators:
        samples = fn(gen_rng)
        out_path = SFX_DIR / filename
        nbytes = write_wav_mono16(out_path, samples)
        dur_ms = len(samples) / SR * 1000.0
        rms_db = 20.0 * math.log10(max(1e-12, float(np.sqrt(np.mean(samples * samples)))))
        peak_db = 20.0 * math.log10(max(1e-12, float(np.max(np.abs(samples)))))
        print(
            f"  SFX  {filename:24s} {nbytes:7d} B  {dur_ms:6.1f} ms  "
            f"peak={peak_db:6.2f} dB  rms={rms_db:6.2f} dB"
        )

    bgm_samples, seam = synth_neon_pulse_bgm(rng)
    bgm_path = MUSIC_DIR / "neon_pulse.wav"
    bgm_bytes = write_wav_mono16(bgm_path, bgm_samples)
    bgm_dur_s = len(bgm_samples) / SR
    bgm_rms_db = 20.0 * math.log10(max(1e-12, float(np.sqrt(np.mean(bgm_samples * bgm_samples)))))
    bgm_peak_db = 20.0 * math.log10(max(1e-12, float(np.max(np.abs(bgm_samples)))))
    print(
        f"  BGM  {'neon_pulse.wav':24s} {bgm_bytes:7d} B  {bgm_dur_s:6.4f} s   "
        f"peak={bgm_peak_db:6.2f} dB  rms={bgm_rms_db:6.2f} dB"
    )
    print(
        f"  SEAM raw_delta={seam['raw_seam_delta_float']:.6f}  "
        f"final_delta={seam['final_seam_delta_float']:.6f}  "
        f"int16_delta={int(seam['final_seam_delta_int16'])}  "
        f"(median_step={seam['median_step_int16']:.1f})"
    )


if __name__ == "__main__":
    main()
