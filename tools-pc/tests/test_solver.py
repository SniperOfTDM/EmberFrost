from __future__ import annotations

import struct
from pathlib import Path

import numpy as np

from emberfrost_lut.oklab import linear_srgb_to_oklab, oklab_to_linear_srgb, oklab_to_srgb, srgb_to_linear, srgb_to_oklab
from emberfrost_lut.solver import (
    EFLUT_MAGIC,
    SolverConfig,
    align_image_pair,
    build_identity_lattice_srgb,
    build_trilinear_weight_matrix,
    export_binary_rgba16f_lut,
    export_cube_lut,
    fit_oklab_3d_lut,
)


def test_oklab_roundtrip_accuracy() -> None:
    rng = np.random.default_rng(7)
    srgb = rng.uniform(0.0, 1.0, size=(5000, 3))
    lin = srgb_to_linear(srgb)
    recovered_lin = oklab_to_linear_srgb(linear_srgb_to_oklab(lin))
    assert float(np.max(np.abs(lin - recovered_lin))) < 1e-6
    recovered_srgb = oklab_to_srgb(srgb_to_oklab(srgb))
    # Near-black sRGB slope 12.92 amplifies 10-digit matrix rounding (~2e-7 linear -> ~2e-6 sRGB)
    assert float(np.max(np.abs(srgb - recovered_srgb))) < 3e-6


def test_regularized_lut_recovers_known_oklab_transform_without_holes() -> None:
    rng = np.random.default_rng(123)
    # Sample only half the gamut (B < 0.7) to verify unobserved corners stay finite & pulled safely to identity
    src = np.column_stack([
        rng.uniform(0.0, 1.0, size=25_000),
        rng.uniform(0.0, 1.0, size=25_000),
        rng.uniform(0.0, 0.7, size=25_000),
    ])

    def analytic_grade(rgb: np.ndarray) -> np.ndarray:
        lab = srgb_to_oklab(rgb)
        # Warm highlights, cool shadows (ember & frost style synthetic test curve)
        lab_out = lab.copy()
        lab_out[:, 0] = np.clip(0.03 + 0.94 * lab[:, 0], 0.0, 1.0)
        lab_out[:, 1] = lab[:, 1] * 1.08 + 0.015 * (lab[:, 0] - 0.5)
        lab_out[:, 2] = lab[:, 2] * 1.05 + 0.025 * (lab[:, 0] - 0.5)
        return np.clip(oklab_to_srgb(lab_out), 0.0, 1.0)

    tgt = analytic_grade(src)
    cfg = SolverConfig(lut_size=17, num_samples=25_000, lambda_smooth=0.5, lambda_id=0.02)
    lut_srgb, report = fit_oklab_3d_lut(src, tgt, config=cfg)

    assert lut_srgb.shape == (17 ** 3, 3)
    assert np.all(np.isfinite(lut_srgb))
    assert np.all((lut_srgb >= 0.0) & (lut_srgb <= 1.0))
    assert report.oklab_rmse_after < report.oklab_rmse_before * 0.15
    assert report.oklab_rmse_after < 0.005

    # Verify unobserved bright-blue corner (0, 0, 1) stayed smooth and close to identity blue
    lattice = build_identity_lattice_srgb(17)
    W_corner = build_trilinear_weight_matrix(np.array([[0.0, 0.0, 1.0]]), 17)
    corner_out = (W_corner @ lut_srgb)[0]
    assert corner_out[2] > 0.85 and corner_out[0] < 0.2


def test_export_cube_and_binary_rgba16f(tmp_path: Path) -> None:
    size = 9
    lut_id = build_identity_lattice_srgb(size).astype(np.float32)

    cube_path = tmp_path / "identity.cube"
    bin_path = tmp_path / "identity.eflut"
    export_cube_lut(lut_id, size, cube_path, title="Identity Test")
    export_binary_rgba16f_lut(lut_id, size, bin_path)

    lines = cube_path.read_text(encoding="utf-8").splitlines()
    assert lines[0] == 'TITLE "Identity Test"'
    assert lines[1] == f"LUT_3D_SIZE {size}"
    assert len(lines) == 4 + size ** 3

    raw = bin_path.read_bytes()
    assert raw[:8] == EFLUT_MAGIC
    sz, ch = struct.unpack("<II", raw[8:16])
    assert sz == size and ch == 4
    arr = np.frombuffer(raw[16:], dtype="<f2").reshape(size ** 3, 4)
    assert np.allclose(arr[:, :3], lut_id, atol=1e-3)
    assert np.allclose(arr[:, 3], 1.0, atol=1e-4)


def test_pair_alignment_recovers_small_shift() -> None:
    rng = np.random.default_rng(99)
    base = rng.uniform(0.0, 1.0, size=(96, 96, 3))
    # Shift target by (+3 px right, -2 px up)
    shifted = np.roll(np.roll(base, shift=3, axis=1), shift=-2, axis=0)
    a, b, shift = align_image_pair(base, shifted, max_shift=8)
    assert a.shape == b.shape
    assert np.allclose(a[4:-4, 4:-4], b[4:-4, 4:-4], atol=1e-6), f"Misaligned with shift={shift}"
