"""CLI for fitting Emberfrost signature 3D OKLab LUTs from Original + Lightroom pairs."""

from __future__ import annotations

import argparse
from pathlib import Path

from .solver import SolverConfig, export_binary_rgba16f_lut, export_cube_lut, fit_from_image_files


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Fit a 33x33x33 OKLab regularized 3D LUT from an Original + Lightroom reference pair."
    )
    parser.add_argument("--original", required=True, type=Path, help="Path to Original reference image")
    parser.add_argument("--graded", required=True, type=Path, help="Path to Lightroom graded reference image")
    parser.add_argument("--out-cube", required=True, type=Path, help="Output .cube file path")
    parser.add_argument("--out-f16", type=Path, default=None, help="Optional binary RGBA16F (.eflut) output path")
    parser.add_argument("--title", default="Emberfrost Pair-Fitted Look", help="LUT title in .cube header")
    parser.add_argument("--size", type=int, default=33, help="3D LUT grid size (default: 33)")
    parser.add_argument("--samples", type=int, default=100_000, help="Number of sampled pixels (default: 100000)")
    parser.add_argument("--lambda-smooth", type=float, default=2.0, help="3D Laplacian smoothness regularization")
    parser.add_argument("--lambda-id", type=float, default=0.05, help="Identity prior regularization")
    args = parser.parse_args()

    cfg = SolverConfig(
        lut_size=args.size,
        num_samples=args.samples,
        lambda_smooth=args.lambda_smooth,
        lambda_id=args.lambda_id,
    )
    lut_srgb, report = fit_from_image_files(args.original, args.graded, config=cfg)
    export_cube_lut(lut_srgb, args.size, args.out_cube, title=args.title)
    if args.out_f16 is not None:
        export_binary_rgba16f_lut(lut_srgb, args.size, args.out_f16)

    print(
        f"Fitted {report.lut_size}^3 LUT using {report.samples_used} samples "
        f"(shift={report.alignment_shift_xy}): "
        f"OKLab RMSE {report.oklab_rmse_before:.5f} -> {report.oklab_rmse_after:.5f}"
    )


if __name__ == "__main__":
    main()
