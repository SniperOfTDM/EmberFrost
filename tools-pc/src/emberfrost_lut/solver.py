"""Section 4: Regularized Least-Squares 33x33x33 OKLab 3D LUT Solver.

Rule: Fit strictly from the user's real Original + Lightroom reference pairs.
Never invent signature L1/L2 preset values.
"""

from __future__ import annotations

import struct
from dataclasses import dataclass
from pathlib import Path
from typing import Tuple

import numpy as np
from PIL import Image
from scipy import sparse
from scipy.sparse.linalg import lsqr

from .oklab import oklab_to_srgb, srgb_to_oklab

EFLUT_MAGIC = b"EFLUT16\x00"


@dataclass
class SolverConfig:
    lut_size: int = 33
    num_samples: int = 100_000
    lambda_smooth: float = 2.0
    lambda_id: float = 0.05
    max_align_shift: int = 16
    seed: int = 42


@dataclass
class FitReport:
    lut_size: int
    samples_used: int
    alignment_shift_xy: Tuple[int, int]
    oklab_rmse_before: float
    oklab_rmse_after: float


def _estimate_translation_shift(
    src_rgb: np.ndarray,
    tgt_rgb: np.ndarray,
    max_shift: int = 16,
) -> Tuple[int, int]:
    """Estimate minor integer translation (dx, dy) via phase correlation on luma."""
    if max_shift <= 0:
        return (0, 0)

    # Downsample to <= 512px wide for fast robust correlation
    h, w, _ = src_rgb.shape
    stride = max(1, max(h, w) // 512)
    y_src = 0.2126 * src_rgb[::stride, ::stride, 0] + 0.7152 * src_rgb[::stride, ::stride, 1] + 0.0722 * src_rgb[::stride, ::stride, 2]
    y_tgt = 0.2126 * tgt_rgb[::stride, ::stride, 0] + 0.7152 * tgt_rgb[::stride, ::stride, 1] + 0.0722 * tgt_rgb[::stride, ::stride, 2]

    y_src = y_src - y_src.mean()
    y_tgt = y_tgt - y_tgt.mean()

    f1 = np.fft.rfft2(y_src)
    f2 = np.fft.rfft2(y_tgt)
    cross = f1 * np.conj(f2)
    mag = np.abs(cross)
    corr = np.fft.irfft2(cross / np.maximum(mag, 1e-12), s=y_src.shape)

    sh, sw = corr.shape
    lim = min(max_shift // stride + 1, sh // 4, sw // 4)
    best_val = -1e9
    best_dy, best_dx = 0, 0
    for dy in range(-lim, lim + 1):
        for dx in range(-lim, lim + 1):
            v = corr[dy % sh, dx % sw]
            if v > best_val:
                best_val = v
                best_dy, best_dx = dy, dx

    return (best_dx * stride, best_dy * stride)


def align_image_pair(
    src_rgb: np.ndarray,
    tgt_rgb: np.ndarray,
    max_shift: int = 16,
) -> Tuple[np.ndarray, np.ndarray, Tuple[int, int]]:
    """Center-crop mismatched dimensions and remove minor integer translation shift."""
    h = min(src_rgb.shape[0], tgt_rgb.shape[0])
    w = min(src_rgb.shape[1], tgt_rgb.shape[1])

    def center_crop(img: np.ndarray) -> np.ndarray:
        y0 = (img.shape[0] - h) // 2
        x0 = (img.shape[1] - w) // 2
        return img[y0 : y0 + h, x0 : x0 + w]

    src_c = center_crop(src_rgb)
    tgt_c = center_crop(tgt_rgb)

    dx, dy = _estimate_translation_shift(src_c, tgt_c, max_shift=max_shift)
    if dx == 0 and dy == 0:
        return src_c, tgt_c, (0, 0)

    x0_s = max(0, dx)
    x0_t = max(0, -dx)
    y0_s = max(0, dy)
    y0_t = max(0, -dy)
    cw = w - abs(dx)
    ch = h - abs(dy)
    if cw <= 16 or ch <= 16:
        return src_c, tgt_c, (0, 0)

    return (
        src_c[y0_s : y0_s + ch, x0_s : x0_s + cw],
        tgt_c[y0_t : y0_t + ch, x0_t : x0_t + cw],
        (dx, dy),
    )


def build_identity_lattice_srgb(size: int) -> np.ndarray:
    """Returns (size^3, 3) sRGB coordinates ordered R fastest, then G, then B."""
    axis = np.linspace(0.0, 1.0, size, dtype=np.float64)
    b_grid, g_grid, r_grid = np.meshgrid(axis, axis, axis, indexing="ij")
    return np.stack([r_grid.ravel(), g_grid.ravel(), b_grid.ravel()], axis=-1)


def build_trilinear_weight_matrix(src_srgb: np.ndarray, size: int) -> sparse.csr_matrix:
    """For K sampled sRGB pixels, build sparse (K, size^3) matrix with 8 trilinear weights/row."""
    k = src_srgb.shape[0]
    n_verts = size ** 3
    scaled = np.clip(src_srgb, 0.0, 1.0) * (size - 1)

    r0 = np.minimum(np.floor(scaled[:, 0]).astype(np.int64), size - 2)
    g0 = np.minimum(np.floor(scaled[:, 1]).astype(np.int64), size - 2)
    b0 = np.minimum(np.floor(scaled[:, 2]).astype(np.int64), size - 2)

    tr = scaled[:, 0] - r0
    tg = scaled[:, 1] - g0
    tb = scaled[:, 2] - b0

    rows = np.repeat(np.arange(k, dtype=np.int64), 8)
    cols = np.empty(k * 8, dtype=np.int64)
    vals = np.empty(k * 8, dtype=np.float64)

    s2 = size * size
    offset = 0
    for db in (0, 1):
        wb = tb if db else (1.0 - tb)
        bi = b0 + db
        for dg in (0, 1):
            wg = tg if dg else (1.0 - tg)
            gi = g0 + dg
            for dr in (0, 1):
                wr = tr if dr else (1.0 - tr)
                ri = r0 + dr
                cols[offset::8] = bi * s2 + gi * size + ri
                vals[offset::8] = wr * wg * wb
                offset += 1

    return sparse.csr_matrix((vals, (rows, cols)), shape=(k, n_verts))


def build_3d_laplacian_matrix(size: int) -> sparse.csr_matrix:
    """Construct 3D discrete second-derivative matrix D2 along R, G, and B lattice axes."""
    n_verts = size ** 3
    s2 = size * size
    idx = np.arange(n_verts, dtype=np.int64).reshape(size, size, size)

    row_blocks = []
    col_blocks = []
    val_blocks = []
    row_offset = 0

    def add_axis(center_ids: np.ndarray, prev_ids: np.ndarray, next_ids: np.ndarray) -> None:
        nonlocal row_offset
        m = center_ids.size
        r_ids = np.arange(row_offset, row_offset + m, dtype=np.int64)
        row_blocks.extend([r_ids, r_ids, r_ids])
        col_blocks.extend([prev_ids.ravel(), center_ids.ravel(), next_ids.ravel()])
        val_blocks.extend([
            np.ones(m, dtype=np.float64),
            np.full(m, -2.0, dtype=np.float64),
            np.ones(m, dtype=np.float64),
        ])
        row_offset += m

    # Second difference along R (axis 2), G (axis 1), B (axis 0)
    add_axis(idx[:, :, 1:-1], idx[:, :, :-2], idx[:, :, 2:])
    add_axis(idx[:, 1:-1, :], idx[:, :-2, :], idx[:, 2:, :])
    add_axis(idx[1:-1, :, :], idx[:-2, :, :], idx[2:, :, :])

    rows = np.concatenate(row_blocks)
    cols = np.concatenate(col_blocks)
    vals = np.concatenate(val_blocks)
    return sparse.csr_matrix((vals, (rows, cols)), shape=(row_offset, n_verts))


def fit_oklab_3d_lut(
    src_srgb_pixels: np.ndarray,
    tgt_srgb_pixels: np.ndarray,
    config: SolverConfig = SolverConfig(),
) -> Tuple[np.ndarray, FitReport]:
    """Solve regularized least-squares 3D LUT in OKLab space.

    Minimizes independently for each channel c in {L, a, b}:
      ||W * X - Y_target||_2^2 + lambda_smooth * ||D2 * X||_2^2 + lambda_id * ||X - X_identity||_2^2

    Returns:
      lut_srgb: float32 array of shape (size^3, 3) in [0, 1] sRGB (R fastest, G, B)
      report: FitReport with pre/post OKLab RMSE
    """
    src_srgb = np.asarray(src_srgb_pixels, dtype=np.float64).reshape(-1, 3)
    tgt_srgb = np.asarray(tgt_srgb_pixels, dtype=np.float64).reshape(-1, 3)
    assert src_srgb.shape == tgt_srgb.shape, "Source and target pixel arrays must have identical shapes"

    total_px = src_srgb.shape[0]
    rng = np.random.default_rng(config.seed)
    if total_px > config.num_samples:
        choice = rng.choice(total_px, size=config.num_samples, replace=False)
        src_sample = src_srgb[choice]
        tgt_sample = tgt_srgb[choice]
    else:
        src_sample = src_srgb
        tgt_sample = tgt_srgb

    src_lab = srgb_to_oklab(src_sample)
    tgt_lab = srgb_to_oklab(tgt_sample)
    rmse_before = float(np.sqrt(np.mean((src_lab - tgt_lab) ** 2)))

    size = config.lut_size
    n_verts = size ** 3
    lattice_srgb = build_identity_lattice_srgb(size)
    x_identity_lab = srgb_to_oklab(lattice_srgb)

    W = build_trilinear_weight_matrix(src_sample, size)
    D2 = build_3d_laplacian_matrix(size)
    I_mat = sparse.eye(n_verts, format="csr", dtype=np.float64)

    # Scale regularizers relative to sample count so lambdas behave consistently across K
    scale_reg = np.sqrt(max(src_sample.shape[0], 1) / float(n_verts))
    w_smooth = np.sqrt(max(config.lambda_smooth, 0.0)) * scale_reg
    w_id = np.sqrt(max(config.lambda_id, 0.0)) * scale_reg

    blocks = [W]
    if w_smooth > 0.0:
        blocks.append(w_smooth * D2)
    if w_id > 0.0:
        blocks.append(w_id * I_mat)
    A = sparse.vstack(blocks, format="csr")

    solved_lab = np.empty((n_verts, 3), dtype=np.float64)
    zeros_d2 = np.zeros(D2.shape[0], dtype=np.float64)

    for ch in range(3):
        rhs_parts = [tgt_lab[:, ch]]
        if w_smooth > 0.0:
            rhs_parts.append(zeros_d2)
        if w_id > 0.0:
            rhs_parts.append(w_id * x_identity_lab[:, ch])
        rhs = np.concatenate(rhs_parts)

        sol = lsqr(A, rhs, atol=1e-7, btol=1e-7, iter_lim=1000)
        solved_lab[:, ch] = sol[0]

    pred_lab = W @ solved_lab
    rmse_after = float(np.sqrt(np.mean((pred_lab - tgt_lab) ** 2)))

    lut_srgb = np.clip(oklab_to_srgb(solved_lab), 0.0, 1.0).astype(np.float32)
    report = FitReport(
        lut_size=size,
        samples_used=int(src_sample.shape[0]),
        alignment_shift_xy=(0, 0),
        oklab_rmse_before=rmse_before,
        oklab_rmse_after=rmse_after,
    )
    return lut_srgb, report


def fit_from_image_files(
    original_path: Path,
    graded_path: Path,
    config: SolverConfig = SolverConfig(),
) -> Tuple[np.ndarray, FitReport]:
    src_img = np.asarray(Image.open(original_path).convert("RGB"), dtype=np.float64) / 255.0
    tgt_img = np.asarray(Image.open(graded_path).convert("RGB"), dtype=np.float64) / 255.0

    src_aligned, tgt_aligned, shift = align_image_pair(src_img, tgt_img, max_shift=config.max_align_shift)
    lut_srgb, report = fit_oklab_3d_lut(src_aligned, tgt_aligned, config=config)
    report.alignment_shift_xy = shift
    return lut_srgb, report


def export_cube_lut(lut_srgb: np.ndarray, lut_size: int, out_path: Path, title: str = "Emberfrost Look") -> None:
    out_path.parent.mkdir(parents=True, exist_ok=True)
    with out_path.open("w", encoding="utf-8", newline="\n") as f:
        f.write(f'TITLE "{title}"\n')
        f.write(f"LUT_3D_SIZE {lut_size}\n")
        f.write("DOMAIN_MIN 0.0 0.0 0.0\n")
        f.write("DOMAIN_MAX 1.0 1.0 1.0\n")
        for r, g, b in lut_srgb:
            f.write(f"{r:.6f} {g:.6f} {b:.6f}\n")


def export_binary_rgba16f_lut(lut_srgb: np.ndarray, lut_size: int, out_path: Path) -> None:
    """Export zero-parse binary float16 RGBA texture for Android GL_TEXTURE_3D upload.

    Binary layout:
      [0..7]   Magic: b"EFLUT16\\x00"
      [8..11]  uint32 little-endian lut_size (e.g., 33)
      [12..15] uint32 little-endian channels (4 = RGBA16F)
      [16..]   lut_size^3 * 4 IEEE-754 little-endian float16 values (R fastest, G, B; A=1.0)
    """
    out_path.parent.mkdir(parents=True, exist_ok=True)
    n = lut_size ** 3
    rgba = np.ones((n, 4), dtype=np.float16)
    rgba[:, :3] = np.clip(lut_srgb, 0.0, 1.0).astype(np.float16)
    with out_path.open("wb") as f:
        f.write(EFLUT_MAGIC)
        f.write(struct.pack("<II", lut_size, 4))
        f.write(rgba.astype("<f2").tobytes())
