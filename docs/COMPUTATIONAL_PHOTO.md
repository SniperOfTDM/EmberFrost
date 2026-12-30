# EmberFrost Computational Photography Wiring (`v2.2.0-wire`)

## JNI Bindings Wired & Host-Tested (27/27 CTest Passing)

| Native Function (`EmberfrostNative.kt`) | C++ Implementation | Host CTest | Live Camera/Darkroom Call Site |
| --- | --- | --- | --- |
| `radianceMerge` | `bridge_radiance_merge` → `merge_linear_radiance_hdr` + majority ghost rejection | `test_m1_hdr_radiance_merge`, `test_jni_radiance_merge` | `ComputationalBurstFusionEngine` (M1 HDR, N6 Night) |
| `tileAlign` | `bridge_tile_align` → `align_tile_pyramid` (NEON/scalar SAD + motion rejection) | `test_tile_pyramid_alignment`, `test_jni_tile_align` | `ComputationalBurstFusionEngine` (all multi-frame bursts) |
| `rollingShutterStrips` | `bridge_rolling_shutter_strips` → `compute_rolling_shutter_strips` | `test_rolling_shutter_strips`, `test_jni_rolling_shutter_strips` | Exposed via `EmberfrostNative` for gyro-seeded alignment |
| `focusStack` | `bridge_focus_stack` → `fuse_focus_stack_laplacian` | `test_n2_focus_stacking`, `test_jni_focus_stack` | `ComputationalBurstFusionEngine` (N2 Focus Stack) |
| `virtualNd` | `bridge_virtual_nd` → `merge_motion_selective_virtual_nd` + peak splash | `test_n3_virtual_nd_and_peak_splash`, `test_jni_virtual_nd` | `ComputationalBurstFusionEngine` (N3 Virtual ND) |
| `bayerKernelMerge` | `bridge_bayer_kernel_merge` → `merge_bayer_anisotropic_kernel` | `test_p4_bayer_kernel_merge`, `test_jni_bayer_kernel_merge` | `ComputationalBurstFusionEngine` (P4 Pro Bayer) |
| `superResolve2x` | `bridge_super_res_2x` (2× sub-pixel splat grid + honest Lanczos-3 fallback) | `test_jni_super_res_and_fallback` | `ComputationalBurstFusionEngine` (P4 Super-Res) |
| `guidedFilter` | `bridge_guided_filter` → `guided_filter_refine_mask` | `test_guided_filter_and_virtual_gnd`, `test_jni_guided_filter` | `ComputationalBurstFusionEngine` (N1 Virtual GND) |
| `subtractMatchedDarkFrame` | `subtract_dark_frame_bayer` | `test_dark_frame_subtraction_and_matching` | `ComputationalBurstFusionEngine` (N6 Night) |
| `suppressBayerHotPixels` | `suppress_bayer_hot_pixels` | `test_bayer_hot_pixel_filter` | `ComputationalBurstFusionEngine` (M1 HDR, N6 Night) |
| `demosaicMalvarHeCutler` | `demosaic_malvar_he_cutler` | `test_p4_bayer_kernel_merge` | `ComputationalBurstFusionEngine` (all modes) |

## Burst Collection & ScenePacket Persistence
- `RawBurstCollector` keeps all burst RAW16 frames in pre-allocated, reused `ShortArray` buffers (verified **0 allocations** in steady-state 5×3-frame burst loop in `Stage1BurstCollectorAndFusionTest`).
- Single-frame AUTO/non-RAW captures keep the existing JPEG + DNG path unchanged.
- Multi-frame RAW captures write `linear_hdr.efhdr` (Float16 Zstd-L1 tiled container) into the atomic `ScenePacket` via `ScenePacketStore.writeLinearHdrAtomic(...)`, render a dithered AgX tone-mapped preview JPEG, and display `"MERGED X/Y"` in the viewfinder.
- WB Eyedropper samples a real 9×9 YUV block at the user's tap point via `EmberfrostCameraController.sampleWbPatchAt(nx, ny)`.

## Host / Synthetic SNR & Radiance Diff Numbers
- **M1 3-frame HDR Radiance Merge (`test_m1_hdr_radiance_merge`):**
  - Single mid-frame linear MSE vs ground truth: `0.05524`
  - Merged 3-frame HDR linear MSE vs ground truth: `0.00805` (**6.86× MSE reduction / +8.36 dB SNR gain**)
- **Tile Alignment (`test_jni_tile_align`):**
  - True shift `(3.00, -2.00)` px → estimated `(3.001, -1.989)` px (error `< 0.012 px`).
- **On-device ADB capture comparison (POCO X7 Pro):** Pending physical device connection (`adb devices` empty during host sprint build).
