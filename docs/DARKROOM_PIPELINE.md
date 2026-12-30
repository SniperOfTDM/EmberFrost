# EmberFrost Darkroom GPU Preview & Baked Export Pipeline (`v2.2.0-wire`)

## Architecture Summary (Stage 2 Wiring)

1. **Real GPU Preview (`DarkroomStudioScreen` → `DarkroomRenderEngine` → `DarkroomGlGraph`)**
   - Replaced the `Compose ColorMatrix` approximation (`buildLivePreviewColorFilter`) with offscreen tiled GLES 3.2 rendering via `DarkroomGlGraph` + `TiledGlExecutor` (`256×256` scissored sub-tiles + `glFenceSync` watchdog guard) on a downscaled preview (`maxLongEdgePx = 1024`).
   - **Fast 33³ LUT Path (`DarkroomRecipeLutBaker`):** Exposure, contrast, highlights/shadows, WB Kelvin/Tint, Fritsch-Carlson curves, 3-way OKLab wheels, 8-band OKLab HSL, and custom Look DNA LUTs are baked once per slider edit into a 33³ (`35,937 × 4`) RGBA16F 3D LUT and applied in a single pass.
   - **Conditional Heavy Passes:** Spatial passes (Virtual Glass bokeh, Dual-Kawase halation, N4 dehaze/glare, M4 anti-slop, 3D key/rim relight, PatchMatch heal) execute ONLY when their parameters are non-default (`DarkroomPixelPipeline.hasHeavySpatialPasses`, `DarkroomRenderConfig.hasHeavySpatialPasses`).
   - **Reinhard Look DNA LUT Persistence (`CustomLutStore`):** `EmberfrostNative.bakeReinhardLutRgba16f` output is now cached in memory and persisted atomically as `custom_look_lut.eflut` inside the ScenePacket instead of being discarded.

2. **Full-Resolution Baked Export (`DarkroomHybridExportPanel` + `DarkroomForegroundService`)**
   - Exporting runs `DarkroomRenderEngine` at full resolution (preferring `linear_hdr.efhdr` when present, else linearizing `source_original.jpg`), enqueues `DarkroomForegroundService.enqueue(context, sceneId)` (which enforces thermal pausing at `THERMAL_STATUS_SEVERE+`), writes `export_final.jpg` + `export_rendered.jpg`, and embeds the P1 ECDSA P-256 JUMBF APP11 proof over the **edited** pixels.
   - Retains an explicit **"Copy original (untouched)"** toggle for exporting raw source bytes.
   - Marks rendered exports with a visible **`RENDERED`** badge in Darkroom Export and Vault Detail.

3. **Real Vault Before/After Curtain (`VaultPhotoDetailScreen`)**
   - Removed the hardcoded saturation `ColorMatrix` (`1.18f` / `1.08f`).
   - "Before" displays `source_original.jpg` (preserved at capture time by `BurstCapturePersistenceManager`); "After" displays the baked `export_rendered.jpg` or renders the current `EditRecipe` live through `DarkroomRenderEngine`.

4. **Optional Ultra HDR (API 34+ Gainmap `JPEG_R`)**
   - Implemented in `UltraHdrExportSupport`: checks `Build.VERSION.SDK_INT >= 34` (`android.graphics.Gainmap`), constructs a luminance gainmap when linear HDR radiance is present, and logs honestly when skipped on API < 34 or SDR-only sources.

## Verification
- `DarkroomRecipeLutBakerTest`: 33³ LUT baking determinism & warm/exposure/curve shift checks.
- `DarkroomPixelPipelineTest`: heavy-pass detection + bit-identical SHA-256 determinism across repeated runs + non-identity hash diff vs source.
- `Stage2DarkroomPreviewConfigTest`: 1024px preview scaling & heavy-pass bypass.
- `CustomLutStoreTest`: atomic `.eflut` save/load round-trip.
- `Stage2BakedExportDeterminismTest`: edited JPEG hash differs from source, bit-identical determinism, and P1 C2PA APP11 verification succeeds on edited pixels.
