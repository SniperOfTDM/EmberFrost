# EmberFrost — Code-Verified System Description (`DESCRIBER.md`)

Audit type: read-only static inspection + automated host/JVM test execution. No application code was modified. Every claim below cites an exact file path and symbol.

---

## 0. Header

- **Repo:** `https://github.com/SniperOfTDM/EmberFrost.git` (measured via `git remote get-url origin`)
- **Current branch / commit SHA (`HEAD`):** `main` / `ee519848992b47acb2161d2c11e4fe2e5b6b8d70` (measured via `git rev-parse --abbrev-ref HEAD` and `git rev-parse HEAD`)
- **Date of audit:** `2026-12-30`
- **Version (`app/build.gradle.kts:16-17`):** `versionCode = 26`, `versionName = "2.1.0-simple-ui"`
- **Module count:** 9 Gradle modules declared in `settings.gradle.kts:16-26` (`:app`, `:core-camera`, `:core-video`, `:core-native`, `:core-gl`, `:core-ml`, `:core-storage`, `:core-field`, `:core-root`) + 1 standalone Python package (`tools-pc/`).
- **Signed APK(s) on disk** (measured via PowerShell `Get-Item` + `Get-FileHash -Algorithm SHA256` and ZIP `lib/` inspection):

| Path | Size (bytes / MiB) | SHA-256 | Signing & Packaged ABIs |
| --- | --- | --- | --- |
| `app/build/outputs/apk/release/app-release.apk` | `37,305,610` bytes (35.58 MiB / 37.31 MB) | `F1FE3E343B7D675477A502344F5F48905F4F16176DFA183AEC5B17EA711838F5` | Signed with **debug** keystore (`app/build.gradle.kts:32`: `signingConfig = signingConfigs.getByName("debug")`); contains **`arm64-v8a` only** (8 `.so` files, zero `x86_64`) |
| `app/build/outputs/apk/debug/app-debug.apk` | `67,596,808` bytes (64.47 MiB / 67.60 MB) | `1E2840C6856CFA54D139402444C1A90035B584C4C75989286DE5489D2A2CE20B` | Debug keystore; `arm64-v8a` only |

- **Tag list** (24 tags, ordered by `git tag --sort=creatordate`):
  1. `v0.1.0-phase1` (`2026-12-28`, `08000c8`)
  2. `v0.2.0-phase2` (`2026-12-28`, `29f3b66`)
  3. `v0.3.0-phase3` (`2026-12-28`, `32c85a4`)
  4. `v0.3.1-hardening` (`2026-12-28`, `41c0d34`)
  5. `v0.4.0-phase4` (`2026-12-29`, `dd52334`)
  6. `v0.5.0-camera-storage` (`2026-12-29`, `dba6ad6`)
  7. `v0.6.0-gl-darkroom` (`2026-12-29`, `2179034`)
  8. `v0.7.0-viewfinder-ui` (`2026-12-29`, `17d3623`)
  9. `v0.8.0-smart-vault-gallery` (`2026-12-29`, `fd5db3b`)
  10. `v0.9.0-darkroom-studio` (`2026-12-29`, `6f4c229`)
  11. `v0.10.0-astro-radar` (`2026-12-29`, `8214465`)
  12. `v1.0.0-overhaul` (`2026-12-29`, `dab5136`)
  13. `v1.0.1-qa-fixes` (`2026-12-29`, `f150bbc`)
  14. `v1.1.0` (`2026-12-29`, `8aeafb4`)
  15. `v1.2.0` (`2026-12-29`, `267ce13`)
  16. `v1.3.0` (`2026-12-29`, `c29b607`)
  17. `v1.4.0` (`2026-12-29`, `ab330a7`)
  18. `v1.5.0` (`2026-12-29`, `ed3d6f9`)
  19. `v1.6.0` (`2026-12-29`, `6e21d23`)
  20. `v1.7.0` (`2026-12-29`, `318a978`)
  21. `v1.8.0` (`2026-12-29`, `e18385c`)
  22. `v1.9.0` (`2026-12-29`, `2c068e6`)
  23. `simple-ui-green` (`2026-12-30`, `ce24848`)
  24. `v2.1.0-simple-ui` (`2026-12-30`, `c459b78`)
- **Latest GitHub Release** (queried via `gh release view v2.1.0-simple-ui`): `EmberFrost v2.1.0-simple-ui` (`v2.1.0-simple-ui`, published `2026-12-30T02:09:38Z`), URL: `https://github.com/SniperOfTDM/EmberFrost/releases/tag/v2.1.0-simple-ui`.

---

## 1. Target device ground truth

**Repository artifact check:** Zero raw ADB probe logs, zero `dumpsys media.camera` captures, zero `uiautomator` XML files (despite `ef_studio_hidden.xml` and `ef_swipe_back_simple.xml` being named in `docs/UI_SIMPLIFY_NOTES.md:40-41`), zero device screenshots, and zero instrumented `androidTest` reports exist in the repository. All device claims below are cross-checked between docs and code:

- **Device model, codename, SoC, Android build, ABI:**
  - Not found in code or raw probe logs — `docs/CAPABILITY_AUDIT.md:22` and `docs/UI_SIMPLIFY_NOTES.md:35` cite `POCO X7 Pro` (`2412DPC0AG`, `MediaTek Dimensity 8400-Ultra`, ADB serial `GYQOOJR48DZHU8JF`).
  - Codename: not found in code or docs.
  - Android build fingerprint / OS version: not found in code or docs.
  - ABI: `arm64-v8a` is the sole ABI packaged in `app/build/outputs/apk/release/app-release.apk` (`app/build.gradle.kts:19-22`).
- **Confirmed camera lenses (physical IDs + focal lengths):**
  - Not found in code or logs — no raw `CameraCharacteristics` dump is stored. Discovery code exists at `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/MultiLensRegistry.kt::MultiLensRegistry.discoverLenses` and `CameraCapabilitiesProbe.kt::CameraCapabilitiesProbe.probeCamera`, which enumerate `CameraManager.cameraIdList` and `physicalCameraIds` at runtime.
- **Confirmed max video resolution / FPS through actual code path:**
  - Code path: `core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoCapabilitiesProber.kt::VideoCapabilitiesProber.probeCameraVideoCapabilities` intersects `SCALER_STREAM_CONFIGURATION_MAP.getOutputSizes(MediaRecorder::class.java)` + `getOutputMinFrameDuration(MediaRecorder::class.java, sz)` + `CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES` against `MediaCodecList(REGULAR_CODECS)`. It does **not** query `getHighSpeedVideoSizes()` or `getHighSpeedVideoFpsRangesFor()`.
  - Target device output: not verified by any saved log in repo. `docs/CAPABILITY_AUDIT.md:24-28` reports `sensor_max = 4K30`, `codec_max = 8K120`, `effective_max = 4K30`, `reason_if_clamped = "Sensor stream config caps at 4K30 (HEVC codec advertises 8K120)"`. By contrast, `README.md:15` and the `v2.1.0-simple-ui` GitHub Release body state `4K60` sensors / `4K60 max on POCO X7 Pro`.
- **Confirmed codecs actually exercised by the app:**
  - `VideoCodecOption` (`core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoRecordingModels.kt:23-27`): `H264` (`video/avc`), `HEVC` (`video/hevc`), `AV1` (`video/av01`).
  - Default in UI (`app/src/main/java/com/sniperoftdm/emberfrost/ui/camera/ViewfinderUiStateModels.kt::ViewfinderFriendlyLabels.defaultSimpleVideoConfig`): `HEVC`, `4K`, `30fps`, `SDR_8BIT`.
  - Encoder implementation (`core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoEncoderSession.kt::VideoEncoderSession.start`): creates `MediaCodec.createEncoderByType(config.codec.mimeType)` for video track only; no audio encoder/track exists.
  - On-device confirmation of `H264` or `AV1` recording: not found in code or logs.
- **On-device evidence (ADB installs, command + date):**
  - **No raw ADB command log, timestamp, or installation transcript exists in the repository.** `docs/UI_SIMPLIFY_NOTES.md:35-48` claims a manual QA run on `v2.1.0-simple-ui` (`app-release.apk`) on ADB serial `GYQOOJR48DZHU8JF` without recording the install command, date, or raw `logcat`/`uiautomator` output.

---

## 2. Build & stack

- **Gradle wrapper (`gradle/wrapper/gradle-wrapper.properties`):** Gradle `8.14.3` (`gradle-8.14.3-bin.zip`).
- **Gradle plugins (`gradle/libs.versions.toml:1-40`, `build.gradle.kts:1-9`):**
  - Android Gradle Plugin (`com.android.application`, `com.android.library`): `8.13.2`
  - Kotlin (`org.jetbrains.kotlin.android`, `org.jetbrains.kotlin.jvm`, `org.jetbrains.kotlin.plugin.compose`, `org.jetbrains.kotlin.plugin.serialization`): `2.3.20`
  - Compose BOM: `2025.05.00`
- **Android SDK & JVM targets:**
  - `compileSdk = 36`, `targetSdk = 35` (`app/build.gradle.kts:12,15`), `minSdk = 29` across `:app` and all 7 Android library modules (`core-camera`, `core-video`, `core-native`, `core-gl`, `core-ml`, `core-storage`, `core-root`).
  - JVM bytecode target: `JavaVersion.VERSION_17` / `JvmTarget.JVM_17` across all modules (`core-field/build.gradle.kts:9-13` sets `jvmToolchain(21)` while emitting `JVM_17`).
  - `:core-field` is a pure Kotlin JVM module (`org.jetbrains.kotlin.jvm`, no Android plugin).
- **JNI / NDK / CMake (`core-native/build.gradle.kts`, `app/build.gradle.kts`, `core-native/CMakeLists.txt`):**
  - `ndkVersion = "28.2.13676358"` (`app/build.gradle.kts:13`, `core-native/build.gradle.kts:9`)
  - `cmakeVersion = "3.22.1"` (`core-native/build.gradle.kts:28`)
  - C++ standard & compiler flags (`core-native/CMakeLists.txt:4-9, 55-68`):
    - `CMAKE_CXX_STANDARD 20`, `CMAKE_CXX_STANDARD_REQUIRED ON`, `CMAKE_CXX_EXTENSIONS OFF`
    - Android Gradle passes `-DEMBERFROST_BUILD_ANDROID=ON -DEMBERFROST_BUILD_TESTS=OFF -DANDROID_STL=c++_shared` and `cppFlags += "-std=c++20 -O3 -fno-exceptions -fno-rtti"` (`core-native/build.gradle.kts:11-14`)
    - On `aarch64|arm64`, CMake adds `-O3 -ffast-math -fno-finite-math-only` (`core-native/CMakeLists.txt:57-59`). No explicit `-mfpu=neon` flag is set (AArch64 enables NEON unconditionally). Only **2** C++ source files include `<arm_neon.h>`: `core-native/src/main/cpp/alignment/tile_aligner.cpp` and `core-native/src/main/cpp/bayer/dark_frame_sub.cpp`.
    - On `x86_64|AMD64` (non-MSVC), CMake adds `-O3` (`core-native/CMakeLists.txt:60-61`).
    - CMake options: `EMBERFROST_BUILD_TESTS` (default `ON`), `EMBERFROST_BUILD_ANDROID` (default `OFF`).
    - Android links `log` and `android` into `SHARED` library `emberfrost_native` (`core-native/CMakeLists.txt:71-79`).
- **ABI split setup (`app/build.gradle.kts:19-22`, `core-native/build.gradle.kts:15-18`):**
  - No `splits { abi { ... } }` block exists. Instead `defaultConfig.ndk.abiFilters` defaults to **`arm64-v8a` only** (`val dualAbi = providers.gradleProperty("emberfrost.dualAbi").orNull == "true"`). `x86_64` is added **only** when `-Pemberfrost.dualAbi=true` is explicitly passed.
- **ProGuard / R8 rules:**
  - `app/build.gradle.kts:26-33`: release enables `isMinifyEnabled = true`, `isShrinkResources = true`, uses `proguard-android-optimize.txt` + `app/proguard-rules.pro` (keeps `EmberfrostNative`, `kotlinx.serialization`, `com.github.luben.zstd.**`, `net.jpountz.**`, `com.google.ai.edge.**`, `EditRecipe`, `ScenePacketManifest`, `CaptureIntegrityRecord`, `VideoClipEntry`, `VaultIndexEntry`, `HardwareTier`).
  - Library `consumer-rules.pro` files exist in all 7 Android library modules: `core-native/consumer-rules.pro` (keeps `EmberfrostNative`) and `core-video/consumer-rules.pro` (keeps `VideoCapabilitiesProber`, `VideoEncoderSession`, `ProAudioCaptureEngine`) contain active rules; `core-camera`, `core-gl`, `core-ml`, `core-storage`, and `core-root` `consumer-rules.pro` files are comment-only.
- **Third-party dependencies declared & actually used in code (`gradle/libs.versions.toml`):**

| Dependency | Version | Modules | Actual Usage in Code |
| --- | --- | --- | --- |
| `androidx.core:core-ktx` | `1.16.0` | `app`, `core-camera`, `core-video`, `core-gl`, `core-ml`, `core-storage`, `core-root` | AndroidX Core helpers (`ContextCompat`, `NotificationCompat`, `FileProvider`, `WindowCompat`) |
| `androidx.lifecycle:lifecycle-runtime-ktx` / `runtime-compose` / `viewmodel-compose` | `2.9.0` | `app` | Lifecycle-aware Compose state & coroutines (`MainActivity.kt`, `EmberfrostViewfinderScreen.kt`) |
| `androidx.activity:activity-compose` | `1.10.1` | `app` | `setContent`, `enableEdgeToEdge`, permission launchers (`MainActivity.kt`) |
| `androidx.compose:compose-bom` (`ui`, `ui-graphics`, `ui-tooling-preview`, `material3`, `material-icons-extended`) | `2025.05.00` | `app` | All Compose UI screens, `ColorMatrix`, Material3 components, icons |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core` / `android` | `1.10.2` | `app`, `core-camera`, `core-video`, `core-ml`, `core-storage`, `core-root` | Async capture/recording/darkroom FSM/vault scanning/mentor `Flow` |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` | `1.8.1` | `app`, `core-video`, `core-ml`, `core-storage`, `core-root` | JSON serialization for `EditRecipe`, `ScenePacketManifest`, `VaultIndexEntry`, `VideoClipEntry`, `CaptureIntegrityRecord`, `DarkroomCheckpoint`, `OfflineModelRegistry` |
| `com.github.luben:zstd-jni` (`@aar`) | `1.5.7-2` | `core-storage` | `ZstdLevel1Compressor.kt` for `.efhdr` tile compression |
| `org.lz4:lz4-java` | `1.8.0` | `core-storage` | `Lz4FastCompressor.kt` for `.efhdr` tile compression |
| `com.google.ai.edge.litert:litert` | `2.4.1` | `core-ml` | `LiteRtModelSession.kt` (`CompiledModel`, `Accelerator.GPU`/`CPU`) — runtime vision runners exist but have zero app call sites |
| `com.google.ai.edge.litertlm:litertlm-android` | `0.20.0` | `core-ml` | `LiteRtLmGemmaMentor.kt` (`Engine`, `Conversation`, `Message`, `Backend.GPU`/`CPU`) — wired in `DarkroomExportAndMentorSheets.kt`, falls back to deterministic telemetry when `.litertlm` asset is absent |
| `junit:junit` | `4.13.2` | All Android modules (test) | 54 JUnit 4 JVM unit test suites |
| `org.junit.jupiter:junit-jupiter` | `5.12.2` | `core-field` (test) | 3 JUnit 5 JVM unit test suites |
| `androidx.test.ext:junit` | `1.2.1` | `app` (`androidTestImplementation`) | **Unused** — no `androidTest` source directory exists |
| Python (`tools-pc/pyproject.toml`): `numpy>=1.26`, `scipy>=1.11`, `Pillow>=10.0`, `pytest>=8.0` | venv installed | `tools-pc` | Pair-fitted 33³ OKLab 3D LUT least-squares solver (`solver.py`, `oklab.py`, `cli.py`) |

---

## 3. Module architecture

| Module | Path | One-line responsibility | Key public classes/files | Cross-module dependencies | `@Deprecated` / Experimental annotations |
| --- | --- | --- | --- | --- | --- |
| `:app` | `app/` | Jetpack Compose UI (Simple/Studio/Cinema viewfinder, Vault gallery, Darkroom Studio, Astro radar, Settings/Lab) and Quick Settings tile | `MainActivity.kt::MainActivity`, `tile/EmberfrostQuickSettingsTile.kt`, `ui/EmberfrostPreferencesStore.kt`, `ui/camera/EmberfrostViewfinderScreen.kt`, `ui/camera/ViewfinderUiStateModels.kt`, `ui/camera/SimpleModeViewfinderUi.kt`, `ui/camera/StudioModeTelemetryUi.kt`, `ui/camera/StudioBottomDrawerUi.kt`, `ui/camera/StudioVideoGroupedSheetsUi.kt`, `ui/camera/CinemaVideoModeUi.kt`, `ui/camera/CinemaScopesAndMonitoringUi.kt`, `ui/camera/BurstCapturePersistenceManager.kt`, `ui/darkroom/DarkroomStudioScreen.kt`, `ui/darkroom/DarkroomExportAndMentorSheets.kt`, `ui/library/VaultGalleryScreen.kt`, `ui/library/VaultPhotoDetailScreen.kt`, `ui/library/VideoClipVaultPanel.kt`, `ui/astro/AstroSunCompassScreen.kt`, `ui/settings/SettingsAndLabScreen.kt` | `:core-camera`, `:core-video`, `:core-native`, `:core-gl`, `:core-ml`, `:core-storage`, `:core-field`, `:core-root` | Zero `@Deprecated`. `@OptIn(ExperimentalLayoutApi::class)` in 7 camera/settings files; `@OptIn(ExperimentalFoundationApi::class)` in `SimpleModeViewfinderUi.kt:452`, `VaultGalleryScreen.kt:94,570` |
| `:core-camera` | `core-camera/` | Camera2 session controller, lens/capability probing, RAW16 request factory, IMU sync, ZSL buffer, burst planning, video exposure/focus helpers | `EmberfrostCameraController.kt`, `CameraCapabilitiesProbe.kt`, `MultiLensRegistry.kt`, `MaxQualityCaptureRequestFactory.kt`, `CaptureModeOrchestrator.kt`, `PreShutterBracketPlanner.kt`, `ZslRingBuffer.kt`, `ImuSyncBuffer.kt`, `NightStackerGate.kt`, `CinemaExposureAndFocusEngine.kt`, `VideoExposureAndFocusParity.kt`, `VideoSurfaceHandoff.kt` | `:core-native`, `:core-field` | None |
| `:core-video` | `core-video/` | Video capability intersection, `MediaCodec` + `MediaMuxer` recording session, AudioRecord VU/PPM capture, pause/resume PTS math | `VideoCapabilitiesProber.kt`, `VideoRecordingModels.kt`, `VideoEncoderSession.kt`, `ProAudioCaptureEngine.kt`, `VideoPauseResumeController.kt` | `:core-camera`, `:core-native`, `:core-storage` | None |
| `:core-native` | `core-native/` | C++20 (+ selective ARM NEON) computational photography, OKLab LUT, darkroom ops, ISOBMFF `tmcd`/marker patcher, audio DSP, and JNI bridge | `EmberfrostNative.kt`, `cpp/jni/emberfrost_jni.cpp`, `cpp/alignment/{gyro_integrator,intrinsics,rolling_shutter,tile_aligner}.cpp`, `cpp/bayer/{bayer_kernel_merge,dark_frame_sub,hot_pixel_filter,malvar_demosaic}.cpp`, `cpp/color/{color_calibration,lateral_ca,oklab_lut}.cpp`, `cpp/darkroom/{darkroom_color_ops,patchmatch_heal}.cpp`, `cpp/hdr/{radiance_merge,raw_linearize}.cpp`, `cpp/math/guided_filter.cpp`, `cpp/nature/{focus_stack,virtual_gnd,virtual_nd}.cpp`, `cpp/video/{audio_dsp,isobmff_muxer_patcher,smpte_timecode}.cpp` | None | None |
| `:core-gl` | `core-gl/` | GLES 3.2 live LUT/monitoring preview renderer, offscreen tiled `DarkroomGlGraph`, 7 fragment shaders + 1 vertex shader, CPU scope analyzer | `EglCore.kt`, `PreviewLutRenderer.kt`, `PreviewMonitorConfig.kt`, `DarkroomGlGraph.kt`, `TiledGlExecutor.kt`, `OpticalPipelineParams.kt`, `AgxReferenceMath.kt`, `CinemaScopeAnalyzer.kt`, `VideoMonitoringMath.kt`, `assets/shaders/*.{vert,frag}` | `:core-native` | None |
| `:core-ml` | `core-ml/` | Hardware tier gating, SPDX/SHA-256 offline model registry, LiteRT vision runners, LiteRT-LM Gemma 4 E2B mentor | `HardwareTier.kt`, `registry/{OfflineModelRegistry,ModelLicenseGuard,ModelRole,ModelManifestEntry}.kt`, `vision/{LiteRtModelSession,DepthAnythingV2Runner,SemanticSegmenterRunner,VisionEmbeddingRunner,VisionEmbeddingMath}.kt`, `mentor/{LiteRtLmGemmaMentor,LocalMultimodalMentor,MentorPromptBuilder,MentorTelemetryPayload,ProcessMemoryReader}.kt` | None | `@OptIn(ExperimentalApi::class)` on `LiteRtLmGemmaMentor.kt:64` (LiteRT-LM API) |
| `:core-storage` | `core-storage/` | `.efhdr` float16 tiled codec (Zstd-L1/LZ4), atomic `ScenePacket` store, `EditRecipe` history & CPU analytical math, isolated `:darkroom` service FSM, ECDSA P-256 + JUMBF APP11 integrity proofs, MediaStore export, offline vault index/collections/video clip store | `efhdr/{EfhdrEncoder,EfhdrDecoder,EfhdrTileSlicer,Float16ByteShuffler,ZstdLevel1Compressor,Lz4FastCompressor,EfhdrBenchmarkRunner}.kt`, `packet/{ScenePacketStore,ScenePacketManifest,AtomicFileWriter,Depth16BinaryCodec,Masks8BinaryCodec,StorageQuotaGuard,RawStagingManager,StaleTempCleaner}.kt`, `editor/{EditRecipe,EditRecipeHistory,DarkroomAnalyticalProcessor}.kt`, `darkroom/{DarkroomForegroundService,DarkroomStateMachine,DarkroomQueueStore,DarkroomTierPolicy,DarkroomStageHandlers,TiledDarkroomStageHandlers}.kt`, `export/HybridPhotoExporter.kt`, `integrity/{CaptureIntegrityProofService,C2paJumbfBoxCodec,JpegApp11Embedder,AndroidKeystoreIntegrityKeyProvider,SoftwareJcaIntegrityKeyProvider,TrustEnvironmentChecker}.kt`, `vault/{OfflineVaultIndexer,OklabColorAnalyzer,VaultSearchEngine,VaultCollectionsAndTrashStore,DuplicateAndBestShotAnalyzer,VideoClipVaultStore}.kt` | `:core-native`, `:core-gl`, `:core-ml`, `:core-field` | None |
| `:core-field` | `core-field/` | Offline NOAA solar ephemeris, 24h light planner, Meeus lunar + Galactic Core calculator, AR sky projector, optical DOF/NPF/ND calculators, horizon tilt & depth composition math | `NoaaSolarCalculator.kt`, `SolarDayPlanner.kt`, `LunarAndMilkyWayCalculator.kt`, `ArSkyProjector.kt`, `OpticalFieldCalculators.kt`, `FieldDirector.kt` (`HorizonTiltCalculator`, `DepthCompositionAnalyzer`) | None | None |
| `:core-root` | `core-root/` | Non-root read-only hardware/thermal telemetry and strictly opt-in allowlisted root helpers (DDR frequency pin, aux lens whitelist, capture thread RT priority) | `ReadOnlyTelemetryCollector.kt`, `RootSafetyPolicy.kt`, `RootTurboControllers.kt` | None | None |
| `tools-pc` | `tools-pc/` | Offline Python 3.12 pair-fitted 33³ OKLab 3D LUT least-squares solver and CLI | `src/emberfrost_lut/{oklab.py,solver.py,cli.py}` | None (standalone Python) | None |

---

## 4. Feature inventory (verified)

Format: **Feature** — `path/to/file::Symbol` — what the implementation actually does (plus test status).

### 4.1 Photo capture (modes, priorities, manual controls)
- **3-surface Camera2 controller & lens switching** — `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/EmberfrostCameraController.kt::EmberfrostCameraController` — opens Camera2 device, binds preview `Surface`, 640×480 `YUV_420_888` analyzer `ImageReader`, and `JPEG` + optional `RAW_SENSOR` `ImageReader`s, with lens switching via `MultiLensRegistry.kt::MultiLensRegistry.discoverLenses` (no device/controller test coverage found; `MultiLensRegistry` pure logic tested in `CameraCoreUnitTest`).
- **Max-quality RAW16 capture request builder** — `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/MaxQualityCaptureRequestFactory.kt::MaxQualityCaptureRequestFactory.configureMaxQualityRawRequest` — sets `STATISTICS_LENS_SHADING_MAP_MODE_ON`, `STATISTICS_HOT_PIXEL_MAP_MODE_ON`, OIS ON / video EIS OFF, `NOISE_REDUCTION_MODE_OFF`, `EDGE_MODE_OFF`, `HOT_PIXEL_MODE_HIGH_QUALITY`, manual ISO/shutter/focus/WB gains when overridden (no direct unit test coverage found).
- **Manual exposure / focus / WB / AE-lock controls** — `app/src/main/java/com/sniperoftdm/emberfrost/ui/camera/EmberfrostViewfinderScreen.kt::EmberfrostViewfinderScreen` + `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/EmberfrostCameraController.kt::updateManualControls` — drives manual ISO, shutter (`ns`), EV compensation, manual focus diopters, infinity lock (`0.0f` diopters), Kelvin WB (converted to RGGB `RggbChannelVector`), and AE/AWB lock on repeating & capture requests (state transitions tested in `TapToAdjustSheetTest`; Camera2 request wiring has no test coverage found).
- **Single-frame JPEG + first-frame DNG persistence** — `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/EmberfrostCameraController.kt::handleCapturedRawImage` (`L893-L919`) + `app/src/main/java/com/sniperoftdm/emberfrost/ui/camera/BurstCapturePersistenceManager.kt::BurstCapturePersistenceManager.persistCapture` — saves captured JPEG to `DCIM/EmberFrost`, writes a `ScenePacketManifest` + `EditRecipe` + `SceneTelemetryRecord`, embeds P1 integrity proof into JPEG APP11, and saves only the **first** RAW frame via Android `DngCreator` (closes and discards all remaining RAW burst frames). No test coverage found for `BurstCapturePersistenceManager`.
- **WB Eyedropper** — `app/src/main/java/com/sniperoftdm/emberfrost/ui/camera/EmberfrostViewfinderScreen.kt:577-588` — **STUB**: tapping preview passes hardcoded RGB `(0.62f, 0.56f, 0.52f)` to `CinemaExposureAndFocusEngine.estimateKelvinAndTintFromGreySample` instead of sampling the tapped preview pixel.
- **Intervalometer & self-timer** — `app/src/main/java/com/sniperoftdm/emberfrost/ui/camera/EmberfrostViewfinderScreen.kt:330-377` — coroutine countdown loops calling `triggerCapture()` at configured intervals/shot counts (no test coverage found).
- **Quick Settings Tile** — `app/src/main/java/com/sniperoftdm/emberfrost/tile/EmberfrostQuickSettingsTile.kt::EmberfrostQuickSettingsTile` — launches `MainActivity` with `EXTRA_QUICK_LAUNCH_MODE` (`extra_quick_launch_mode` handled in `MainActivity.kt:120-128`, no test coverage found).

### 4.2 Brackets / stacks / night / super-res
- **6-mode capture burst request planner** — `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/CaptureModeOrchestrator.kt::CaptureModeOrchestrator.planBurst` — generates Camera2 capture plans for `AUTO_HDR` (3-frame EV bracket), `NIGHT_STACK` (12-frame exposure stack), `FOCUS_STACK` (stepped diopter sweep), `VIRTUAL_ND` (fixed exposure multi-frame), `VIRTUAL_GND` (3-frame bracket), and `PRO_BAYER` (8-frame burst). Unit-tested in `CaptureOrchestrationUnitTest`.
- **Pre-shutter bracket planner** — `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/PreShutterBracketPlanner.kt::PreShutterBracketPlanner` — computes 640×480 luma histogram stats, subject ROI motion, and shake-capped short/long EV offsets (`CameraCoreUnitTest`).
- **RAM-capped ZSL ring buffer** — `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/ZslRingBuffer.kt::ZslRingBuffer` — bounds capacity to 8–12 frames and scores Laplacian variance × stillness (`CameraCoreUnitTest`). **Unwired** in `EmberfrostCameraController.kt` (no ZSL RAW capture ring instantiated).
- **Gyro-gated night stacker gate** — `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/NightStackerGate.kt::NightStackerGate.evaluateFrame` — pure blur-threshold check (`fxPx * thetaFrameRad <= 1.5px`), tested in `CameraCoreUnitTest`. **Unwired**: zero production call sites in `app/` or `core-camera/`.
- **C++20 computational photo algorithms** — `core-native/src/main/cpp/{alignment,bayer,hdr,nature}/*.cpp` — implemented and host-tested in `core-native/tests/test_main.cpp` (19 tests), including `radiance_merge`, `tile_aligner`, `rolling_shutter`, `bayer_kernel_merge`, `focus_stack`, `virtual_nd`, `virtual_gnd`, `dark_frame_sub`, `hot_pixel_filter`, `malvar_demosaic`, `color_calibration`, `lateral_ca`. **NOT wired to camera capture:** `EmberfrostNative.kt` exposes zero JNI entry points for `radiance_merge`, `tile_aligner`, `rolling_shutter`, `focus_stack`, `virtual_nd`, or `bayer_kernel_merge`, and `EmberfrostCameraController.handleCapturedRawImage` discards frames 2..N of every burst.
- **Light-trail composite accumulator** — `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/CinemaExposureAndFocusEngine.kt::LightTrailCompositeAccumulator` — CPU max-brighten / linear-mean accumulator tested in `CinemaExposureAndFocusEngineTest`. **Unwired**: `EmberfrostViewfinderScreen.kt:220,842-849` cycles `lightTrailMode` UI state without invoking `LightTrailCompositeAccumulator` or passing it to `cameraController`.

### 4.3 Video capture (codecs, HDR modes, resolutions, FPS from code)
- **Codec / HDR / Resolution / FPS models** — `core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoRecordingModels.kt`:
  - Codecs (`VideoCodecOption`): `H264` (`video/avc`), `HEVC` (`video/hevc`), `AV1` (`video/av01`).
  - HDR modes (`VideoHdrMode`): `SDR_8BIT` (`COLOR_STANDARD_BT709`), `HLG10` (`COLOR_TRANSFER_HLG` + `COLOR_STANDARD_BT2020`, requires HEVC/AV1), `HDR10` (`COLOR_TRANSFER_ST2084` + `COLOR_STANDARD_BT2020`, requires HEVC/AV1).
  - Resolutions (`VideoResolutionPreset`): `HD_720P` (1280×720), `FHD_1080P` (1920×1080), `UHD_4K` (3840×2160), `UHD_8K` (7680×4320).
  - FPS (`STANDARD_FPS_OPTIONS` in `VideoCapabilitiesProber.kt:40`): `24, 30, 60, 120`.
  - Containers (`VideoContainerOption`): `MP4`, `MOV`, `FRAGMENTED_MP4` — **STUB for `MOV`/`FRAGMENTED_MP4`**: `VideoEncoderSession.kt:129` hardcodes `MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4` for all options.
  - Bitrate presets (`BitratePreset`): `LOW`, `MEDIUM`, `HIGH`, `EXTREME` (`computeTargetBitrateBps`, tested in `VideoCoreUnitTest`).
- **Capability probing & clamping** — `core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoCapabilitiesProber.kt::VideoCapabilitiesProber.{probeHardwareCodecs,probeCameraVideoCapabilities,intersectCapabilities,clampConfig}` — intersects Camera2 `MediaRecorder` stream sizes & minFrameDuration with `MediaCodecList` (tested in `VideoCoreUnitTest`, `Stage0CapabilityAndOverflowTest`, `SimpleModeLayoutTest`).
- **Hardware video encoder session** — `core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoEncoderSession.kt::VideoEncoderSession` — creates persistent `MediaCodec` input `Surface`, configures SDR or 10-bit HLG/HDR10 profile, drains video frames to `MediaMuxer`, optionally runs C++ `patchMp4WithTmcdAndMarkers` on stop (files ≤ 256 MB only, `L235`), publishes MP4 to `MediaStore.Video.Media` (`Movies/EmberFrost`). **Video-only (silent):** no audio encoder or audio track exists in `VideoEncoderSession`. No device/runtime test coverage found.
- **Camera2 video surface handoff** — `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/VideoSurfaceHandoff.kt::VideoSurfaceHandoff` + `EmberfrostCameraController.kt::startVideoSession` — attaches encoder `Surface` to Camera2 capture session with `TEMPLATE_RECORD`, selects `SessionConfiguration.SESSION_HIGH_SPEED` only if `targetFps >= 120` (no `createConstrainedHighSpeedCaptureSession` call exists). No runtime test coverage found.
- **1080p proxy recording flag** — `VideoRecordingConfig.recordProxy1080p` (`VideoRecordingModels.kt:107`) — **STUB**: `VideoEncoderSession.kt:80,261` only returns `proxyDeferredToPostRecord = config.recordProxy1080p`; no proxy encoder or post-record transcode exists.

### 4.4 Cinema controls (timecode, markers, pause/resume, anamorphic, VU/PPM, log preview)
- **SMPTE timecode formatting & ISOBMFF `tmcd`/marker patching** — `core-native/src/main/cpp/video/{smpte_timecode.cpp,isobmff_muxer_patcher.cpp}` + `core-native/src/main/java/com/sniperoftdm/emberfrost/nativecore/EmberfrostNative.kt::patchMp4WithTmcdAndMarkers` + `core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoPauseResumeController.kt::formatSimpleTimecode` — formats `HH:MM:SS:FF` / `HH:MM:SS;FF` (drop-frame), and injects `tmcd` track + `udta`/`chpl` markers into MP4 ≤ 256 MB (host-tested in `test_smpte_timecode`, `test_isobmff_tmcd_patcher`, `AudioAndPauseResumeTest`).
- **Live timeline markers** — `app/src/main/java/com/sniperoftdm/emberfrost/ui/camera/EmberfrostViewfinderScreen.kt:234,768` + `VideoEncoderSession.kt::addMarker` — records frame index + label during recording and passes markers to `patchMp4WithTmcdAndMarkers` on stop (no integration test coverage found).
- **Pause / Resume video recording** — `core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoPauseResumeController.kt::VideoPauseResumeController` — **STUB in encoder**: unit-tested state/PTS controller (`AudioAndPauseResumeTest`), and UI calls `pauseResumeController.pause()`/`resume()` (`EmberfrostViewfinderScreen.kt:758-765`), which pauses the UI timecode ticker only; `VideoEncoderSession.kt` never holds a `VideoPauseResumeController` reference, never drops frames, and never adjusts PTS.
- **Anamorphic desqueeze** — `core-gl/src/main/java/com/sniperoftdm/emberfrost/gl/PreviewLutRenderer.kt` + `core-gl/src/main/assets/shaders/preview_lut.frag` + `core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoRecordingModels.kt::AnamorphicDesqueezeOption` (`NONE`, `X1_33`, `X1_55`, `X1_80`) — scales UV coordinates horizontally in GLES preview shader (`uAnamorphicRatio`); recorded MP4 pixels remain unsqueezed (math tested in `VideoMonitoringMathTest`).
- **Audio capture & VU/PPM metering** — `core-video/src/main/java/com/sniperoftdm/emberfrost/video/ProAudioCaptureEngine.kt::ProAudioCaptureEngine` + `core-native/src/main/cpp/video/audio_dsp.cpp` (`measurePcm16VuPpm`, `applyPcm16ClipGuardInPlace`) — captures 48 kHz PCM16 via `AudioRecord`, selects internal/BT/USB device, computes stereo VU/PPM dBFS + limiter gain reduction for the viewfinder meter UI (C++ DSP host-tested in `test_audio_vu_ppm_metering`, `test_audio_clip_guard_limiter`; `ProAudioCaptureEngine` audio callback `onPcmBlockCaptured` is never assigned, so captured audio is **never encoded or muxed** into video files).
- **Log preview / LUT / Exposure monitors / Scopes** — `core-gl/src/main/java/com/sniperoftdm/emberfrost/gl/PreviewLutRenderer.kt` + `core-gl/src/main/assets/shaders/preview_lut.frag` + `core-gl/src/main/java/com/sniperoftdm/emberfrost/gl/CinemaScopeAnalyzer.kt`:
  - GLES 3.2 `preview_lut.frag` implements 33³ 3D LUT sampling, shutter-angle/log/anomorphic transforms, Zebra stripes, 11-zone False Color IRE, 3-color Sobel Focus Peaking, and 4× Focus Loupe (`GlMathUnitTest`, `VideoMonitoringMathTest`).
  - `CinemaScopeAnalyzer.kt::analyzeLumaPlane` / `analyzeYuv420` computes waveform, RGB parade, and vectorscope (`CinemaScopeAnalyzerTest`). **Partial stub in UI:** `StudioBottomDrawerUi.kt:189-206` calls luma-only `analyzeLumaPlane`, so RGB Parade renders luma-duplicated fallback and Vectorscope renders empty graticules with zero chroma points.
- **Shutter angle & Rack Focus A→B** — `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/CinemaExposureAndFocusEngine.kt` + `VideoExposureAndFocusParity.kt` — computes shutter-angle exposure times (`90°/180°/270°/360°`) and eased diopter ramp A→B (`CinemaExposureAndFocusEngineTest`, `VideoExposureAndFocusParityTest`); wired in `EmberfrostViewfinderScreen.kt:381-403` and `StudioVideoGroupedSheetsUi.kt`.

### 4.5 Darkroom pipeline (actual passes in order)
Defined in `core-gl/src/main/java/com/sniperoftdm/emberfrost/gl/DarkroomGlGraph.kt::DarkroomGlGraph.renderOffscreenToRgba8` (`L165-L343`) and `DarkroomNodeStage` (`L14-L22`), executed in `256×256` tiles via `core-gl/src/main/java/com/sniperoftdm/emberfrost/gl/TiledGlExecutor.kt::TiledGlExecutor`:

1. **Pass 0 — Linear Radiance Input (`GL_RGBA16F`):** uploads linear RGB16F tile expanded to RGBA16F (`TiledDarkroomStageHandlers.kt::expandRgb16fToRgba16f`).
2. **Pass 1 — N4 Depth-Scaled Dehaze & Software Glare Suppression (`GL_RGBA16F`):** `core-gl/src/main/assets/shaders/n4_dehaze_glare.frag` (bypassed when `dehazeBeta <= 1e-4 && softwareGlareSuppression <= 1e-4`).
3. **Pass 2 — M4 Material Anti-Slop DSP (`GL_RGBA16F`):** `core-gl/src/main/assets/shaders/m4_material_dsp.frag` (skin pore preservation, clamped micro-contrast, sky smoothing, luminance-zoned grain; bypassed when all defaults).
4. **Pass 3 — M3 Virtual Glass Bokeh & 3D Relighting (`GL_RGBA16F`):** `core-gl/src/main/assets/shaders/m3_virtual_glass_relight.frag` (depth-driven CoC + key/rim lighting; bypassed when bokeh/key/rim inactive).
5. **Pass 4 — M3 Dual-Kawase Film Halation (`GL_RGBA16F`):** `core-gl/src/main/assets/shaders/m3_film_halation.frag` (thresholded bright red/orange bleed; bypassed when `halationStrength <= 1e-4`).
6. **Pass 5 — N5 AgX Highlight Roll-Off (`Linear → sRGB`):** `core-gl/src/main/assets/shaders/agx_tonemap.frag` (always active; EV gain + AgX inset/sigmoid/outset + sRGB transfer).
7. **Pass 6 — M2 33³ OKLab 3D LUT & Soft Proofing (`sRGB RGBA8`):** `core-gl/src/main/assets/shaders/darkroom_lut_output.frag` (applies 33³ `GL_TEXTURE_3D` LUT and sRGB/P3 out-of-gamut overlay when active).

**CRITICAL WIRING FACT:**
- `DarkroomGlGraph.renderOffscreenToRgba8` is called ONLY from `core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/darkroom/TiledDarkroomStageHandlers.kt::runTiledGlRender` (`L64`).
- `DarkroomForegroundService.enqueue()` (`core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/darkroom/DarkroomForegroundService.kt:94`) has **ZERO call sites** anywhere in `:app`.
- `app/src/main/java/com/sniperoftdm/emberfrost/ui/darkroom/DarkroomStudioScreen.kt` (`L199, L366-L372, L871-L893`) previews edits using a **Compose `ColorMatrix` approximation** (`buildLivePreviewColorFilter`), NOT `DarkroomGlGraph` or `DarkroomAnalyticalProcessor`.
- `app/src/main/java/com/sniperoftdm/emberfrost/ui/darkroom/DarkroomExportAndMentorSheets.kt::DarkroomHybridExportPanel` (`L200, L437-L455`) exports the **unmodified source JPEG bytes** (`loadOrEncodeJpeg`), never executing `DarkroomGlGraph` or baking `EditRecipe` edits into exported pixels.
- `DarkroomStudioScreen.kt:183-188` invokes `EmberfrostNative.bakeReinhardLutRgba16f` and **discards** the returned `ShortArray`.
- `DarkroomTab` (`DarkroomStudioScreen.kt:85-93`) defines **7** tabs: `TONE`, `PRO_COLOR`, `LOOK_DNA`, `OPTICS`, `MATERIAL`, `ATMOSPHERE`, `MENTOR`.
- `DarkroomAnalyticalProcessor` (`core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/editor/DarkroomAnalyticalProcessor.kt`) implements Fritsch-Carlson curves, 3-way wheels, 8-bin OKLab HSL, U-Point masks, soft-proof gamut check, and double-exposure blending (unit-tested in `DarkroomAnalyticalProcessorTest`), but in `:app` only `buildMonotoneCurveLut` is called (to draw the curve widget in `DarkroomProToolPanels.kt:126`), never to process pixels.

### 4.6 Library / vault (data models & functionality)
- **ScenePacket bundle & manifest** — `core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/packet/{ScenePacketManifest.kt,ScenePacketStore.kt,ScenePacketPaths.kt,AtomicFileWriter.kt,Depth16BinaryCodec.kt,Masks8BinaryCodec.kt,SceneTelemetryRecord.kt,StorageQuotaGuard.kt}` — atomic directory layout containing `manifest.json`, `radiance.efhdr`, `depth16.bin`, `masks8.bin`, `recipe.json`, `telemetry.json`, optional `source.dng` and `preview.jpg`, with SHA-256 verification and quota guard (`ScenePacketStoreTest`, `AtomicFileWriterTest`, `Depth16BinaryCodecTest`, `Masks8BinaryCodecTest`, `StorageQuotaGuardTest`).
- **Tiled `.efhdr` Float16 format** — `core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/efhdr/{EfhdrEncoder.kt,EfhdrDecoder.kt,Float16ByteShuffler.kt,ZstdLevel1Compressor.kt,Lz4FastCompressor.kt,EfhdrBenchmarkRunner.kt}` — 64×64 tiled RGB16F container with byte shuffling, CRC32 validation, and Zstd-L1/LZ4/Raw compression (`EfhdrCodecRoundTripTest`, `EfhdrHeaderValidationTest`, `Float16ByteShufflerTest`, `TileCompressorTest`, `EfhdrBenchmarkRunnerTest`). Exercised live in Settings Benchmark Lab (`SettingsAndLabScreen.kt:381`); not produced during camera photo capture (`BurstCapturePersistenceManager.kt` writes manifest + recipe + telemetry + JPEG + optional DNG, no `.efhdr`).
- **Non-destructive EditRecipe & Undo/Redo** — `core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/editor/{EditRecipe.kt,EditRecipeHistory.kt}` — serializable JSON sidecar storing exposure, contrast, GND, crop, LUT, lens DNA, bokeh, halation, relighting, material DSP, dehaze/glare, curves, 3-way wheels, 8-bin HSL, U-Points, heal strokes, double exposure, soft proof (`EditRecipeHistoryTest`).
- **Offline Vault Indexer & OKLab Search** — `core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/vault/{OfflineVaultIndexer.kt,VaultIndexModels.kt,OklabColorAnalyzer.kt,VaultSearchEngine.kt}` — indexes `ScenePacket` and `MediaStore` photos (`DeviceMediaVaultScanner.kt`), extracts OKLab dominant palette & heuristic auto-tags (`OfflineVaultIndexerTest`).
- **Collections, Trash, Duplicate/Best-Shot, Video Clip Vault** — `core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/vault/{VaultCollectionsAndTrashStore.kt,DuplicateAndBestShotAnalyzer.kt,VideoClipVaultStore.kt}` — JSON-persisted albums/trash/ratings, dHash Hamming clustering, and clip metadata catalog (`VaultCollectionsTrashAndDuplicatesTest`, `VideoClipVaultStoreTest`).
  - **UI stubs in Vault:**
    - `VaultProManagerPanels.kt:181-184` synthesizes fake `dHash64 = (widthPx shl 32) xor meanL.toRawBits()` and hardcodes `sizeBytes = 4_000_000L` instead of hashing image pixels or reading file sizes.
    - `VaultTrashStore` only edits JSON metadata; `emptyTrash()` never deletes files on disk (`VaultCollectionsAndTrashStore.kt:99-105`).
    - `VaultProManagerPanels.kt:306-339` (`SLIDESHOW_360` mode) renders 3 lines of text only (no slideshow playback or 360° image renderer).
    - `VideoClipVaultPanel.kt` shows clip metadata cards + delete button only (**no video playback**).
    - `VaultPhotoDetailScreen.kt:122-139` Before/After curtain renders the **same** JPEG with a hardcoded saturation `ColorMatrix` (`1.18f` / `1.08f`) on one side.

### 4.7 Astro / field tools
- **NOAA Solar Ephemeris & 24h Planner** — `core-field/src/main/kotlin/com/sniperoftdm/emberfrost/field/{NoaaSolarCalculator.kt,SolarDayPlanner.kt}` — analytical solar azimuth/elevation, golden/blue hour/twilight bands, sunrise/noon/sunset (`SolarDayPlannerTest`).
- **Meeus Lunar & Galactic Core (Sgr A*)** — `core-field/src/main/java/com/sniperoftdm/emberfrost/field/LunarAndMilkyWayCalculator.kt` — offline moon phase/position and Milky Way core prime dark window (`FieldAstroAndOpticalTest`).
- **AR Sky Projector & Viewfinder Overlay** — `core-field/src/main/java/com/sniperoftdm/emberfrost/field/ArSkyProjector.kt` + `app/src/main/java/com/sniperoftdm/emberfrost/ui/camera/ArSkyViewfinderOverlay.kt` — projects Sun/Moon/Galactic Core into normalized viewfinder coordinates using device orientation sensors (`FieldAstroAndOpticalTest`; Compose overlay has no UI test).
- **Optical Field Calculators (DOF, Hyperfocal, NPF, ND Filter)** — `core-field/src/main/java/com/sniperoftdm/emberfrost/field/OpticalFieldCalculators.kt` + `app/src/main/java/com/sniperoftdm/emberfrost/ui/astro/OpticalCalculatorsCard.kt` — analytical formulas tested in `FieldAstroAndOpticalTest`. **Partial stub in UI:** `AstroSunCompassScreen.kt:426-430` invokes `OfflineOpticalAndNightCalculatorsCard()` with no Camera2 lens arguments, so it always uses hardcoded defaults (`6.4 mm`, `f/1.6`, `8×6 mm`, `1.6 µm`).
- **Horizon Tilt & 3-Layer Depth Composition** — `core-field/src/main/kotlin/com/sniperoftdm/emberfrost/field/FieldDirector.kt::{HorizonTiltCalculator,DepthCompositionAnalyzer}` — tested in `FieldDirectorTest`. `HorizonTiltCalculator` drives the viewfinder horizon indicator; `DepthCompositionAnalyzer` has **zero production call sites** in `:app`.
- **Offline Device Location** — `app/src/main/java/com/sniperoftdm/emberfrost/ui/astro/OfflineDeviceLocationHelper.kt` — reads Android GPS/passive `LocationManager` last-known coordinates without network (no test coverage found).

### 4.8 Integrity / C2PA
- **Capture Integrity Proof Service** — `core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/integrity/CaptureIntegrityProofService.kt::CaptureIntegrityProofService` — computes SHA-256 over stripped JPEG pixels + canonical `EditRecipe` JSON, signs with ECDSA P-256 (`SHA256withECDSA`) via `AndroidKeystoreIntegrityKeyProvider.kt` (StrongBox/TEE preferred) or `SoftwareJcaIntegrityKeyProvider.kt`, embeds into JPEG APP11 (`0xFFEB`) via `JpegApp11Embedder.kt` + `C2paJumbfBoxCodec.kt`, and verifies round-trip (`CaptureIntegrityProofTest`, `C2paJumbfBoxCodecTest`, `JpegApp11EmbedderTest`).
- **Trust Environment Checker** — `core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/integrity/TrustEnvironmentChecker.kt::TrustEnvironmentChecker` — detects root (`su` paths / `test-keys`) and unlocked bootloader (`ro.boot.verifiedbootstate`, `ro.boot.flash.locked`) and marks `TrustLevel.LOWER_TRUST` (`TrustEnvironmentCheckerTest`).
- **Format caveat:** `C2paJumbfBoxCodec.kt` wraps EmberFrost's custom UTF-8 JSON `SignedCaptureIntegrityProof` inside a `jumb`/`jumd`/`json` JUMBF box (`C2paJumbfConstants.kt`). It does **not** emit a C2PA 2.x CBOR `c2pa.manifest` store, `COSE_Sign1` envelope, or X.509 certificate trust chain, so third-party C2PA verifiers (e.g. `c2patool`, Content Credentials Verify) will not recognize it as a standard C2PA credential.
- **Hybrid Photo Exporter** — `core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/export/HybridPhotoExporter.kt` — embeds P1 integrity proof into JPEG bytes, copies optional DNG, and writes to `MediaStore.Images.Media` (`DCIM/EmberFrost`) (`HybridPhotoExporterTest`).

### 4.9 Simple Mode / Studio Mode routing
- **State machine & reducer** — `app/src/main/java/com/sniperoftdm/emberfrost/ui/camera/ViewfinderUiStateModels.kt::ViewfinderStateReducer` — first-launch defaults to `ViewfinderExperienceMode.SIMPLE` + `CaptureModeFamily.PHOTO` (`initialFirstLaunchState`), routes `Photo · Video · Studio` families, toggles Simple/Studio, implements 2-stage swipe-down (`studioHudHidden = true`, then return to `SIMPLE`) and swipe-up (`SIMPLE → STUDIO → drawer open`), and opens tap-to-adjust sheets (`ISO`, `Shutter`, `EV`, `WB`, `Focus`) + dynamic active-override chips with `Reset all`. Unit-tested across 9 JVM suites in `app/src/test/`.
- **Compose layout shells** — `SimpleModeViewfinderUi.kt` (3 top controls, 3 thumb pills or 1 video summary chip, lens strip, 3 mode families, Gallery/Shutter/Flip), `StudioModeTelemetryUi.kt` (tappable telemetry strip + active override chips), `StudioBottomDrawerUi.kt` (3-tab `Monitor`/`Format`/`Diagnostics` drawer), `StudioVideoGroupedSheetsUi.kt` (4 grouped video summary chips + modal sheets). Pure state/descriptor logic tested in JVM JUnit 4; zero Compose UI rendering tests.

### 4.10 Plain-language label registry
- **Exists:** `app/src/main/java/com/sniperoftdm/emberfrost/ui/camera/ViewfinderUiStateModels.kt::ViewfinderFriendlyLabels` (`L199-L287`).
- **Coverage:** Covers mode family titles, Photo/Video/Studio sub-mode labels & descriptions, `whiteBalanceLabel`, `focusLabel`, `shortFocusChip`, `evLabel`, `shutterLabel`, `autoSceneLabel`, `simpleVideoSummaryLabel`, and `defaultSimpleVideoConfig`. Used in `SimpleModeViewfinderUi.kt`, `EmberfrostViewfinderScreen.kt`, `StudioModeTelemetryUi.kt`, `ProCaptureToolsPanels.kt`, and tested in `AccessibilityAndCopyTest` (`L35-L49`). Does **not** cover Darkroom, Vault, Astro, or Settings copy (those screens still use inline technical strings like `M1`/`M2`/`M3`/`M4`/`N1`/`N4`/`N5`/`P1`/`A1`/`A4`).

### 4.11 Accessibility (WCAG contrast tokens, `contentDescription`, target sizes)
- **Color contrast tokens** — `app/src/main/java/com/sniperoftdm/emberfrost/ui/theme/EmberfrostTheme.kt::EmberfrostColors`: `ObsidianBg` (`#06080D`), `SurfaceDark` (`#0E131F`), `SurfaceElevated` (`#161E2E`), `TextPrimary` (`#F8FAFC`), `TextSecondary` (`#CBD5E1`), `TextMuted` (`#94A3B8`), `EmberPrimary` (`#F27B43`), `FrostCyan` (`#38BDF8`). Contrast math helper `ViewfinderAccessibilitySpec.contrastRatio` (`ViewfinderUiStateModels.kt:710-726`) verified ≥ 4.5:1 in `AccessibilityAndCopyTest`.
- **`contentDescription`:** Applied across `SimpleModeViewfinderUi.kt`, `StudioModeTelemetryUi.kt`, `CinemaVideoModeUi.kt`, `ProCaptureToolsPanels.kt`, `DarkroomStudioScreen.kt`, `VaultGalleryScreen.kt`, `VaultPhotoDetailScreen.kt`, `AstroSunCompassScreen.kt`, `SettingsAndLabScreen.kt`. Some icon-only/decorative icons use `contentDescription = null`; Studio drawer & some darkroom sliders rely on adjacent text rather than explicit merged semantics.
- **Target sizes:** `ViewfinderAccessibilitySpec.MIN_SIMPLE_TAP_TARGET_DP = 48` (`ViewfinderUiStateModels.kt:680`). Simple Mode top bar, thumb pills, mode pills, and shutter controls set `.sizeIn(minWidth = 48.dp, minHeight = 48.dp)` or `>= 48.dp` in `SimpleModeViewfinderUi.kt`; verified only by pure numeric descriptor checks in `AccessibilityAndCopyTest` (no Compose UI / Espresso bounds tests).

### 4.12 Root / diagnostics (what is actually opt-in)
- **Non-root read-only telemetry** — `core-root/src/main/java/com/sniperoftdm/emberfrost/root/ReadOnlyTelemetryCollector.kt::ReadOnlyTelemetryCollector` — reads `PowerManager.currentThermalStatus`, `ActivityManager.MemoryInfo`, `BatteryManager`, and readable `/sys/class/thermal`, `cpufreq`, `devfreq` nodes without `su`. Wired in `SettingsAndLabScreen.kt:107` and `StudioBottomDrawerUi.kt:290`. **Thermal pause gap:** `classifyThermalStatus` returns `DarkroomThermalAction.PAUSE_QUEUE` on `SEVERE`+, but `DarkroomForegroundService` and `DarkroomStateMachine` never read `ReadOnlyTelemetryCollector` or pause the queue.
- **Opt-in root policy & controllers** — `core-root/src/main/java/com/sniperoftdm/emberfrost/root/{RootSafetyPolicy.kt,RootTurboControllers.kt}` — `RootTurboSettings` defaults all flags (`masterOptInEnabled`, `ddrGovernorPinEnabled`, `auxLensWhitelistEnabled`, `captureThreadRtPriorityEnabled`) to `false`. `RootPathAllowlist` blocks thermal paths and path traversal. `DdrFrequencyGovernor`, `AuxLensWhitelistHelper`, and `CaptureThreadPriorityBridge` are unit-tested with a fake shell in `RootModuleUnitTest`.
- **Wiring in `:app`:** Only `DdrFrequencyGovernor.discoverReadOnly()` is called (`SettingsAndLabScreen.kt:105`) to display sysfs nodes. **`DdrFrequencyGovernor.pinToFactoryFrequency()`, `AuxLensWhitelistHelper`, and `CaptureThreadPriorityBridge` have ZERO production call sites** in `:app` or `:core-camera` — toggling Root Turbo switches in `SettingsAndLabScreen.kt` only persists booleans in `EmberfrostPreferencesStore`.

---

## 5. Test inventory

All automated tests were executed during this audit on `2026-12-30` against HEAD `ee519848992b47acb2161d2c11e4fe2e5b6b8d70`.

### 5.1 Host C++20 tests (`ctest --test-dir core-native/build-host --output-on-failure -V`)
- **Result:** `1/1` CTest target (`emberfrost_native_tests`) PASSED in `0.26s`; **19/19** test functions inside `core-native/tests/test_main.cpp`:
  1. `test_intrinsics` (`L58`) — camera intrinsics matrix math
  2. `test_gyro_integration` (`L77`) — gyroscope quaternion integration
  3. `test_rolling_shutter_strips` (`L111`) — rolling-shutter strip homographies
  4. `test_tile_pyramid_alignment` (`L145`) — multi-scale tile pyramid alignment
  5. `test_m1_hdr_radiance_merge` (`L200`) — linear RAW16 noise-weighted radiance merge
  6. `test_m2_oklab_and_lut` (`L304`) — OKLab round-trip & 33³ LUT baking
  7. `test_p4_bayer_kernel_merge` (`L362`) — anisotropic Bayer kernel regression merge
  8. `test_guided_filter_and_virtual_gnd` (`L438`) — guided filter + virtual GND
  9. `test_n2_focus_stacking` (`L486`) — focus stack sharpness fusion
  10. `test_n3_virtual_nd_and_peak_splash` (`L527`) — virtual ND average + peak splash
  11. `test_bayer_hot_pixel_filter` (`L588`) — Bayer hot-pixel median rejection
  12. `test_color_calibration_and_lateral_ca` (`L613`) — CIE D-series/Planckian WB & lateral CA warp
  13. `test_dark_frame_subtraction_and_matching` (`L658`) — dark-frame temperature matching & subtraction
  14. `test_patchmatch_tiled_healing` (`L703`) — PatchMatch inpainting
  15. `test_darkroom_color_ops` (`L743`) — C++ darkroom color curve/wheel ops
  16. `test_smpte_timecode` (`L787`) — SMPTE drop/non-drop timecode formatting
  17. `test_isobmff_tmcd_patcher` (`L808`) — ISOBMFF `tmcd` + chapter marker injection
  18. `test_audio_vu_ppm_metering` (`L851`) — PCM16 stereo VU/PPM dBFS metering
  19. `test_audio_clip_guard_limiter` (`L880`) — PCM16 brickwall clip-guard limiter
- **Note:** Host build compiles on x86_64 Windows (`clang++`); the `#if defined(__ARM_NEON)` SIMD paths in `tile_aligner.cpp` and `dark_frame_sub.cpp` are **not** executed by host CTest.

### 5.2 PC Python tests (`tools-pc\.venv\Scripts\pytest.exe tools-pc/tests -v`)
- **Result:** **4/4 PASSED** in `3.52s` (`tools-pc/tests/test_solver.py`): covers OKLab transforms, regularized least-squares 33³ LUT solve, identity stability, and `.cube`/`.bin` export.

### 5.3 Gradle JUnit 4 / JUnit 5 JVM tests (`.\gradlew.bat testDebugUnitTest :core-field:test --console=plain`)
- **Result:** **57 suites, 137 tests, 0 failures, 0 errors, 0 skipped** (parsed from all 57 `*/build/test-results/**/TEST-*.xml` files).

| Module | Runner | Suite | Tests | File Path | Mock / Scope Notes |
| --- | --- | --- | ---: | --- | --- |
| `:app` | JUnit 4 | `AccessibilityAndCopyTest` | 3 | `app/src/test/java/com/sniperoftdm/emberfrost/ui/camera/AccessibilityAndCopyTest.kt` | Pure JVM math on `ViewfinderAccessibilitySpec` & `ViewfinderFriendlyLabels` (no Compose tree) |
| `:app` | JUnit 4 | `CinemaModeTest` | 3 | `app/src/test/java/com/sniperoftdm/emberfrost/ui/camera/CinemaModeTest.kt` | Pure JVM reducer (`ViewfinderStateReducer.buildCinemaHudDescriptor`) |
| `:app` | JUnit 4 | `ModeFamilyTest` | 2 | `app/src/test/java/com/sniperoftdm/emberfrost/ui/camera/ModeFamilyTest.kt` | Pure JVM reducer (`selectFamily`, `buildModeFamilyDescriptor`) |
| `:app` | JUnit 4 | `SimpleModeLayoutTest` | 3 | `app/src/test/java/com/sniperoftdm/emberfrost/ui/camera/SimpleModeLayoutTest.kt` | Pure JVM descriptor + synthetic capability inputs |
| `:app` | JUnit 4 | `SimpleModePreservationTest` | 2 | `app/src/test/java/com/sniperoftdm/emberfrost/ui/camera/SimpleModePreservationTest.kt` | Pure JVM reducer checks for mode reachability |
| `:app` | JUnit 4 | `Stage0CapabilityAndOverflowTest` | 2 | `app/src/test/java/com/sniperoftdm/emberfrost/ui/camera/Stage0CapabilityAndOverflowTest.kt` | Pure JVM `VideoCapabilitiesProber.intersectCapabilities` + `rowFitsWithinWidth` |
| `:app` | JUnit 4 | `StudioModeLayoutTest` | 2 | `app/src/test/java/com/sniperoftdm/emberfrost/ui/camera/StudioModeLayoutTest.kt` | Pure JVM descriptor (`buildStudioLayoutDescriptor`) |
| `:app` | JUnit 4 | `SwipeGestureTest` | 1 | `app/src/test/java/com/sniperoftdm/emberfrost/ui/camera/SwipeGestureTest.kt` | Pure JVM reducer (`onVerticalSwipe`) |
| `:app` | JUnit 4 | `TapToAdjustSheetTest` | 1 | `app/src/test/java/com/sniperoftdm/emberfrost/ui/camera/TapToAdjustSheetTest.kt` | Pure JVM reducer (`onTapTelemetryField`, `buildActiveOverrideChips`) |
| `:core-camera` | JUnit 4 | `CameraCoreUnitTest` | 5 | `core-camera/src/test/java/com/sniperoftdm/emberfrost/camera/CameraCoreUnitTest.kt` | Pure JVM (`PreShutterBracketPlanner`, `ZslRingBuffer`, `NightStackerGate`, `computeMaxFpsFromMinDurationNs`) |
| `:core-camera` | JUnit 4 | `CaptureOrchestrationUnitTest` | 6 | `core-camera/src/test/java/com/sniperoftdm/emberfrost/camera/CaptureOrchestrationUnitTest.kt` | Pure JVM (`CaptureModeOrchestrator`, `ImuSyncBuffer`, `MultiLensRegistry`) |
| `:core-camera` | JUnit 4 | `CinemaExposureAndFocusEngineTest` | 7 | `core-camera/src/test/java/com/sniperoftdm/emberfrost/camera/CinemaExposureAndFocusEngineTest.kt` | Pure JVM shutter angle, WB grey sample, rack focus, `LightTrailCompositeAccumulator` |
| `:core-camera` | JUnit 4 | `VideoExposureAndFocusParityTest` | 5 | `core-camera/src/test/java/com/sniperoftdm/emberfrost/camera/VideoExposureAndFocusParityTest.kt` | Pure JVM (`VideoExposureAndFocusParity`) |
| `:core-field` | JUnit 5 | `FieldAstroAndOpticalTest` | 3 | `core-field/src/test/java/com/sniperoftdm/emberfrost/field/FieldAstroAndOpticalTest.kt` | Pure JVM Meeus Moon, Galactic Core, AR projection, DOF/NPF/ND |
| `:core-field` | JUnit 5 | `FieldDirectorTest` | 5 | `core-field/src/test/kotlin/com/sniperoftdm/emberfrost/field/FieldDirectorTest.kt` | Pure JVM `HorizonTiltCalculator`, `DepthCompositionAnalyzer` |
| `:core-field` | JUnit 5 | `SolarDayPlannerTest` | 2 | `core-field/src/test/kotlin/com/sniperoftdm/emberfrost/field/SolarDayPlannerTest.kt` | Pure JVM `NoaaSolarCalculator`, `SolarDayPlanner` |
| `:core-gl` | JUnit 4 | `CinemaScopeAnalyzerTest` | 3 | `core-gl/src/test/java/com/sniperoftdm/emberfrost/gl/CinemaScopeAnalyzerTest.kt` | Pure JVM waveform, RGB parade, vectorscope |
| `:core-gl` | JUnit 4 | `GlMathUnitTest` | 5 | `core-gl/src/test/java/com/sniperoftdm/emberfrost/gl/GlMathUnitTest.kt` | Pure JVM `AgxReferenceMath`, `TiledGlExecutor`, `OpticalPipelineParams` (no GL context) |
| `:core-gl` | JUnit 4 | `GlOverhaulUnitTest` | 3 | `core-gl/src/test/java/com/sniperoftdm/emberfrost/gl/GlOverhaulUnitTest.kt` | Pure JVM `DarkroomRenderConfig.describePipelineNodes`, `PreviewMonitorConfig` (no GL context) |
| `:core-gl` | JUnit 4 | `VideoMonitoringMathTest` | 3 | `core-gl/src/test/java/com/sniperoftdm/emberfrost/gl/VideoMonitoringMathTest.kt` | Pure JVM IRE false color, zebra, anamorphic math |
| `:core-ml` | JUnit 4 | `HardwareTierTest` | 1 | `core-ml/src/test/java/com/sniperoftdm/emberfrost/ml/HardwareTierTest.kt` | Pure JVM RAM/tier classification |
| `:core-ml` | JUnit 4 | `LocalMultimodalMentorLifecycleTest` | 1 | `core-ml/src/test/java/com/sniperoftdm/emberfrost/ml/mentor/LocalMultimodalMentorLifecycleTest.kt` | **Exercises in-memory mock/fake** `LocalMultimodalMentor` implementation, NOT `LiteRtLmGemmaMentor` |
| `:core-ml` | JUnit 4 | `MentorTelemetryPayloadTest` | 2 | `core-ml/src/test/java/com/sniperoftdm/emberfrost/ml/mentor/MentorTelemetryPayloadTest.kt` | Pure JVM prompt/payload builder |
| `:core-ml` | JUnit 4 | `ModelLicenseGuardTest` | 2 | `core-ml/src/test/java/com/sniperoftdm/emberfrost/ml/registry/ModelLicenseGuardTest.kt` | Pure JVM SPDX allowlist & MobileCLIP2 block |
| `:core-ml` | JUnit 4 | `OfflineModelRegistryTest` | 1 | `core-ml/src/test/java/com/sniperoftdm/emberfrost/ml/registry/OfflineModelRegistryTest.kt` | Pure JVM SHA-256 verification against temp file |
| `:core-ml` | JUnit 4 | `DepthAndMaskNormalizationTest` | 2 | `core-ml/src/test/java/com/sniperoftdm/emberfrost/ml/vision/DepthAndMaskNormalizationTest.kt` | Pure JVM math (no LiteRT `CompiledModel` execution) |
| `:core-ml` | JUnit 4 | `VisionEmbeddingMathTest` | 1 | `core-ml/src/test/java/com/sniperoftdm/emberfrost/ml/vision/VisionEmbeddingMathTest.kt` | Pure JVM cosine similarity (no LiteRT model) |
| `:core-root` | JUnit 4 | `RootModuleUnitTest` | 4 | `core-root/src/test/java/com/sniperoftdm/emberfrost/root/RootModuleUnitTest.kt` | **Exercises fake `RootShellExecutor`** + `RootPathAllowlist` + `classifyThermalStatus` |
| `:core-storage` | JUnit 4 | `DarkroomQueueStoreTest` | 1 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/darkroom/DarkroomQueueStoreTest.kt` | Real temp-dir JSON persistence |
| `:core-storage` | JUnit 4 | `DarkroomResourceReleaseOrderTest` | 1 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/darkroom/DarkroomResourceReleaseOrderTest.kt` | **Exercises recording fake `DarkroomStageHandlers`** |
| `:core-storage` | JUnit 4 | `DarkroomStageTransitionTest` | 1 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/darkroom/DarkroomStageTransitionTest.kt` | Pure FSM transition table |
| `:core-storage` | JUnit 4 | `DarkroomStateMachineHappyPathTest` | 1 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/darkroom/DarkroomStateMachineHappyPathTest.kt` | **Exercises fake `DarkroomStageHandlers`** |
| `:core-storage` | JUnit 4 | `DarkroomStateMachineResumeTest` | 1 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/darkroom/DarkroomStateMachineResumeTest.kt` | **Exercises fake `DarkroomStageHandlers`** with crash/resume simulation |
| `:core-storage` | JUnit 4 | `DarkroomTierPolicyTest` | 2 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/darkroom/DarkroomTierPolicyTest.kt` | Pure JVM tier policy |
| `:core-storage` | JUnit 4 | `TiledDarkroomStageHandlersTest` | 3 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/darkroom/TiledDarkroomStageHandlersTest.kt` | Pure JVM helpers (`expandRgb16fToRgba16f`, `packMasksForGl`, `buildRenderConfig` with `fakeLut`); does **not** run `DarkroomGlGraph` |
| `:core-storage` | JUnit 4 | `DarkroomAnalyticalProcessorTest` | 3 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/editor/DarkroomAnalyticalProcessorTest.kt` | Pure JVM curves, wheels, HSL, U-Point, soft proof, double exposure |
| `:core-storage` | JUnit 4 | `EditRecipeHistoryTest` | 3 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/editor/EditRecipeHistoryTest.kt` | Pure JVM undo/redo + JSON serialization |
| `:core-storage` | JUnit 4 | `EfhdrBenchmarkRunnerTest` | 1 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/efhdr/EfhdrBenchmarkRunnerTest.kt` | Runs real `ZstdLevel1Compressor` & `Lz4FastCompressor` on synthetic frame |
| `:core-storage` | JUnit 4 | `EfhdrCodecRoundTripTest` | 2 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/efhdr/EfhdrCodecRoundTripTest.kt` | Real encode/decode round-trip (Zstd-L1, LZ4, Raw) |
| `:core-storage` | JUnit 4 | `EfhdrHeaderValidationTest` | 4 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/efhdr/EfhdrHeaderValidationTest.kt` | Real header/CRC validation & corruption rejection |
| `:core-storage` | JUnit 4 | `Float16ByteShufflerTest` | 3 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/efhdr/Float16ByteShufflerTest.kt` | Real byte-shuffle round-trip |
| `:core-storage` | JUnit 4 | `TileCompressorTest` | 1 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/efhdr/TileCompressorTest.kt` | Real compressor round-trip |
| `:core-storage` | JUnit 4 | `HybridPhotoExporterTest` | 2 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/export/HybridPhotoExporterTest.kt` | Real file export + P1 APP11 verification using `SoftwareJcaIntegrityKeyProvider` (no `MediaStore`) |
| `:core-storage` | JUnit 4 | `C2paJumbfBoxCodecTest` | 1 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/integrity/C2paJumbfBoxCodecTest.kt` | Real JUMBF `jumb`/`jumd`/`json` box encode/decode |
| `:core-storage` | JUnit 4 | `CaptureIntegrityProofTest` | 2 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/integrity/CaptureIntegrityProofTest.kt` | Real ECDSA P-256 sign/verify/tamper detection using `SoftwareJcaIntegrityKeyProvider` (not Android Keystore) |
| `:core-storage` | JUnit 4 | `JpegApp11EmbedderTest` | 1 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/integrity/JpegApp11EmbedderTest.kt` | Real JPEG APP11 segment insert/extract/strip |
| `:core-storage` | JUnit 4 | `TrustEnvironmentCheckerTest` | 2 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/integrity/TrustEnvironmentCheckerTest.kt` | Pure JVM snapshot classification |
| `:core-storage` | JUnit 4 | `AtomicFileWriterTest` | 2 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/packet/AtomicFileWriterTest.kt` | Real temp-dir atomic write/fsync |
| `:core-storage` | JUnit 4 | `Depth16BinaryCodecTest` | 2 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/packet/Depth16BinaryCodecTest.kt` | Real binary codec round-trip |
| `:core-storage` | JUnit 4 | `Masks8BinaryCodecTest` | 1 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/packet/Masks8BinaryCodecTest.kt` | Real binary codec round-trip |
| `:core-storage` | JUnit 4 | `ScenePacketStoreTest` | 1 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/packet/ScenePacketStoreTest.kt` | Real temp-dir bundle write & SHA-256 verify |
| `:core-storage` | JUnit 4 | `StorageQuotaGuardTest` | 2 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/packet/StorageQuotaGuardTest.kt` | Pure JVM quota decision logic |
| `:core-storage` | JUnit 4 | `OfflineVaultIndexerTest` | 2 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/vault/OfflineVaultIndexerTest.kt` | Real OKLab color ranking & search |
| `:core-storage` | JUnit 4 | `VaultCollectionsTrashAndDuplicatesTest` | 3 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/vault/VaultCollectionsTrashAndDuplicatesTest.kt` | Real JSON collections/trash/dHash clustering |
| `:core-storage` | JUnit 4 | `VideoClipVaultStoreTest` | 1 | `core-storage/src/test/java/com/sniperoftdm/emberfrost/storage/vault/VideoClipVaultStoreTest.kt` | Real JSON clip catalog round-trip |
| `:core-video` | JUnit 4 | `AudioAndPauseResumeTest` | 2 | `core-video/src/test/java/com/sniperoftdm/emberfrost/video/AudioAndPauseResumeTest.kt` | Pure JVM `VideoPauseResumeController` & audio gain/route math (no `AudioRecord` or `MediaMuxer`) |
| `:core-video` | JUnit 4 | `VideoCoreUnitTest` | 6 | `core-video/src/test/java/com/sniperoftdm/emberfrost/video/VideoCoreUnitTest.kt` | Pure JVM bitrate, SDR/HDR profile selection, `intersectCapabilities`, `clampConfig` (no `MediaCodec` or `CameraManager`) |

### 5.4 UI / Compose tests
- **None.** All 9 test classes in `app/src/test/java/com/sniperoftdm/emberfrost/ui/camera/` are pure JVM JUnit 4 unit tests against `ViewfinderStateReducer`, `ViewfinderAccessibilitySpec`, and `ViewfinderFriendlyLabels`. Neither `compose-ui-test-junit4` nor Robolectric is in `gradle/libs.versions.toml` or `app/build.gradle.kts`.

### 5.5 Instrumented tests (`androidTest`)
- **None.** Zero `src/androidTest` directories exist in any module (`androidx.test.ext:junit:1.2.1` is declared in `app/build.gradle.kts:89` but unused).

### 5.6 Manual QA items from docs (claimed vs verifiable)
- `docs/UI_SIMPLIFY_NOTES.md:35-48` lists 12 checked (`[x]`) manual QA items on POCO X7 Pro (`GYQOOJR48DZHU8JF`) for `v2.1.0-simple-ui`, referencing `ef_studio_hidden.xml` and `ef_swipe_back_simple.xml`.
- **Verifiable in repo:** **0 / 12.** No XML dumps, screenshots, logcat files, or recorded videos exist in the repository to substantiate those checkboxes.

### 5.7 `@Ignore` / `@Disabled` / skipped tests
- **None found** (`git grep -n -E '@Ignore|@Disabled'` across all test directories returned 0 matches; JUnit XML `skipped=0` across all 57 suites).

---

## 6. Capability clamp truth

### 6.1 Exact code path computing effective video capabilities
`VideoCapabilitiesProber.probeCameraVideoCapabilities` (`core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoCapabilitiesProber.kt:96-119`) delegates FPS conversion to `CameraCapabilitiesProbe.computeMaxFpsFromMinDurationNs` (`core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/CameraCapabilitiesProbe.kt:225-230`):

```kotlin
// core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoCapabilitiesProber.kt:96-119
fun probeCameraVideoCapabilities(
    cameraManager: CameraManager,
    cameraId: String,
    codec: VideoCodecOption = VideoCodecOption.HEVC,
    probedCodecs: List<ProbedVideoCodecInfo> = probeHardwareCodecs()
): EffectiveVideoCapabilities {
    val chars = runCatching { cameraManager.getCameraCharacteristics(cameraId) }.getOrNull()
    val map = chars?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
    val aeMaxFps = chars?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
        ?.maxOfOrNull { it.upper } ?: 60

    val sensorStreams = map?.getOutputSizes(MediaRecorder::class.java)
        ?.map { sz ->
            val minDurNs = runCatching {
                map.getOutputMinFrameDuration(MediaRecorder::class.java, sz)
            }.getOrDefault(0L)
            val maxFps = CameraCapabilitiesProbe.computeMaxFpsFromMinDurationNs(minDurNs, aeMaxFps)
            SensorVideoStreamCapability(sz.width, sz.height, maxFps, minDurNs)
        }
        .orEmpty()

    val codecInfo = probedCodecs.firstOrNull { it.codec == codec }
    return intersectFromProbed(codec, sensorStreams, codecInfo)
}
```

```kotlin
// core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/CameraCapabilitiesProbe.kt:225-230
fun computeMaxFpsFromMinDurationNs(minDurationNs: Long, maxAeTargetFps: Int): Int {
    val safeAeMax = maxAeTargetFps.coerceIn(15, 240)
    if (minDurationNs <= 0L) return safeAeMax.coerceAtMost(30)
    val rawFps = (1_000_000_000.0 / minDurationNs.toDouble()).roundToInt().coerceIn(1, 240)
    return minOf(rawFps, safeAeMax)
}
```

Note also `intersectFromProbed` (`VideoCapabilitiesProber.kt:135-143`): before Camera2 finishes probing (when `sensorStreams` is empty), it falls back to a synthetic `720p60 / 1080p60 / 4K60` list; once `CameraCapabilitiesProbe.probeCamera` populates `telemetry.activeLens.videoOutputCapabilities`, `EmberfrostViewfinderScreen.kt:236-243` calls `intersectFromProbed` with the real `sensorStreams`.

### 6.2 Is 8K reachable anywhere in UI now?
- **No (on any sensor not reporting >= 7680×4320 in `SCALER_STREAM_CONFIGURATION_MAP.getOutputSizes(MediaRecorder::class.java)`).**
- Proof:
  - `SimpleModeViewfinderUi.kt:671-676`, `StudioVideoGroupedSheetsUi.kt:152-157`, and `CinemaVideoModeUi.kt:393-398` iterate strictly over `effectiveCapabilities.supportedResolutions`, never `VideoResolutionPreset.entries`.
  - `EmberfrostViewfinderScreen.kt:244-252` (`LaunchedEffect(effectiveVideoCapabilities)`) and `EmberfrostViewfinderScreen.kt:441` (`toggleVideoRecording`) both clamp `videoConfig` through `VideoCapabilitiesProber.clampConfig`.
  - `UHD_8K` is only included in `supportedResolutions` (`VideoCapabilitiesProber.kt:179-186`) if **both** `sensorStreams` contains a `>= 7680×4320` MediaRecorder output size AND `MediaCodecList` reports `isSizeSupported(7680, 4320) == true`.

### 6.3 Is 4K60 reachable?
- **Conditionally yes in code, NOT verified reachable on POCO X7 Pro.**
- In `VideoCapabilitiesProber.kt:179-186`, `4K60` appears in `supportedFpsByResolution[UHD_4K]` if and only if:
  1. `map.getOutputSizes(MediaRecorder::class.java)` includes a size `>= 3840×2160` whose `getOutputMinFrameDuration(MediaRecorder::class.java, sz)` is `<= ~16,806,722 ns` (`roundToInt(1e9 / minDurNs) >= 60`), **and**
  2. `CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES` contains an upper bound `>= 60`, **and**
  3. `MediaCodecList` reports `getSupportedFrameRatesFor(3840, 2160).upper >= 60`.
- On POCO X7 Pro, `docs/CAPABILITY_AUDIT.md:24-26` states that standard `MediaRecorder` `getOutputMinFrameDuration` reported `4K30` (`effective_max = 4K30`), so `4K60` was **not** reachable in the UI on that device.

### 6.4 Is 4K30 the true effective max, or was it over-clamped?
- **Potentially over-clamped if the device exposes 4K60 only via high-speed / vendor Camera2 streams or `EncoderProfiles`/`CamcorderProfile`, because the code never queries them.**
- Specifically:
  - Neither `VideoCapabilitiesProber.kt` nor `CameraCapabilitiesProbe.kt` calls `map.getHighSpeedVideoSizes()`, `map.getHighSpeedVideoFpsRangesFor(...)`, `CamcorderProfile`, or `MediaRecorder`/`EncoderProfiles`.
  - Furthermore, `computeMaxFpsFromMinDurationNs` (`L227`) returns `safeAeMax.coerceAtMost(30)` whenever a vendor HAL reports `minDurationNs == 0L` for `3840×2160` (a common Camera2 HAL quirk), hard-capping `4K` to `30fps` even if the sensor supports `4K60`.
  - Because no raw `dumpsys media.camera` log from POCO X7 Pro is checked into the repo, it is **unproven** whether `4K30` was caused by a true 33.3 ms `minFrameDuration`, a `minDurationNs == 0L` HAL fallback, or omitted `getHighSpeedVideoSizes()` probing (see §11).

---

## 7. Docs vs code disagreements

| Doc claim | Actual in code | File path | Verdict |
| --- | --- | --- | --- |
| `README.md:55-58` claims `.\gradlew.bat testDebugUnitTest :app:assembleRelease` produces a Dual-ABI (`arm64-v8a` + `x86_64`) APK | `abiFilters` defaults to `arm64-v8a` only unless `-Pemberfrost.dualAbi=true` is passed; `app-release.apk` on disk contains `arm64-v8a` only | `app/build.gradle.kts:19-22`, `core-native/build.gradle.kts:15-18` | **False / Outdated** |
| `README.md:33-42` `## Module Map` lists 8 Gradle modules + `tools-pc` | Repo has **9** Gradle modules; `core-video` is omitted from `README.md` | `settings.gradle.kts:16-26` | **Incomplete** |
| `README.md:15` and GitHub Release `v2.1.0-simple-ui` state `"4K60 sensors like POCO X7 Pro"` / `"4K60 max on POCO X7 Pro"` | `docs/CAPABILITY_AUDIT.md:24-28` and `docs/UI_SIMPLIFY_NOTES.md:45` report live POCO X7 Pro `effective_max = 4K30` (`24fps / 30fps` only) | `docs/CAPABILITY_AUDIT.md:24-28`, `core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoCapabilitiesProber.kt:107-115` | **Contradictory** |
| `README.md:7,17` claims live 6-mode computational RAW16 capture (noise-weighted HDR merge, N6 gyro-gated night stack, N2 focus stack, N3 virtual ND, N1 virtual GND, P4 Bayer kernel merge) | `EmberfrostCameraController.handleCapturedRawImage` saves only the first RAW frame via `DngCreator` and closes/discards all other burst RAW frames; `EmberfrostNative` has no JNI methods for `radiance_merge`, `focus_stack`, `virtual_nd`, `bayer_kernel_merge`, `tile_aligner`, or `rolling_shutter`; `NightStackerGate` is never called in production | `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/EmberfrostCameraController.kt:893-919`, `core-native/src/main/java/com/sniperoftdm/emberfrost/nativecore/EmberfrostNative.kt:1-125` | **False (unwired)** |
| `README.md:25` claims `"6-Tab Tool Dock"` in Darkroom Studio | `DarkroomTab` has **7** tabs (`TONE`, `PRO_COLOR`, `LOOK_DNA`, `OPTICS`, `MATERIAL`, `ATMOSPHERE`, `MENTOR`) | `app/src/main/java/com/sniperoftdm/emberfrost/ui/darkroom/DarkroomStudioScreen.kt:85-93` | **Inaccurate** |
| `README.md:25-27` claims Darkroom Studio renders Linear-to-AgX GLES 3.2 passes (M2 LUT, M3 bokeh/halation/3D relight, M4 anti-slop, N4 dehaze/glare) and exports edited JPEG+C2PA | Live preview uses a Compose `ColorMatrix` approximation (`buildLivePreviewColorFilter`); `DarkroomHybridExportPanel` exports unmodified original JPEG bytes without running `DarkroomGlGraph` or `DarkroomAnalyticalProcessor`; `DarkroomForegroundService.enqueue()` is never called | `app/src/main/java/com/sniperoftdm/emberfrost/ui/darkroom/DarkroomStudioScreen.kt:199,871-893`, `app/src/main/java/com/sniperoftdm/emberfrost/ui/darkroom/DarkroomExportAndMentorSheets.kt:200,437-455`, `core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/darkroom/DarkroomForegroundService.kt:94` | **False (unwired)** |
| `README.md:15` and `docs/UI_SIMPLIFY_NOTES.md:42` imply Cinema Video records with Pause/Resume and stereo audio metering | `VideoEncoderSession` muxes video track **only** (silent MP4 — `ProAudioCaptureEngine.onPcmBlockCaptured` is never assigned) and never consults `VideoPauseResumeController` to pause frame encoding or adjust PTS | `core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoEncoderSession.kt:34-148`, `core-video/src/main/java/com/sniperoftdm/emberfrost/video/ProAudioCaptureEngine.kt:152` | **Misleading / Unwired** |
| `README.md:22` claims Vault Before/After split curtain compares edited vs original photo | `VaultPhotoDetailScreen` draws the same JPEG on both sides with a hardcoded saturation `ColorMatrix` (`1.18f` / `1.08f`) on the "after" side | `app/src/main/java/com/sniperoftdm/emberfrost/ui/library/VaultPhotoDetailScreen.kt:122-139` | **False (placeholder)** |
| `README.md:22,27` describes embedded APP11 payload as `"C2PA JUMBF APP11"` | `C2paJumbfBoxCodec` embeds a custom UTF-8 JSON `SignedCaptureIntegrityProof` inside a `jumb`/`jumd`/`json` box, not a C2PA 2.x CBOR/COSE_Sign1/X.509 manifest | `core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/integrity/C2paJumbfBoxCodec.kt:1-95` | **Overstated** |
| `ROOT_TRANSPARENCY.md:16` claims `ReadOnlyTelemetryCollector` `"pauses :darkroom safely at THERMAL_STATUS_SEVERE+"` | `ReadOnlyTelemetryCollector.classifyThermalStatus` returns `PAUSE_QUEUE`, but neither `DarkroomForegroundService` nor `DarkroomStateMachine` calls it or pauses execution | `core-root/src/main/java/com/sniperoftdm/emberfrost/root/ReadOnlyTelemetryCollector.kt:49-59`, `core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/darkroom/DarkroomForegroundService.kt:1-110` | **False (unwired)** |
| `ROOT_TRANSPARENCY.md:14-18,36-38` describes R1 DDR pin, R2 Aux Lens whitelist, and R3 RT thread priority as active opt-in features | None of `pinToFactoryFrequency()`, `AuxLensWhitelistHelper`, or `CaptureThreadPriorityBridge` are ever invoked by `:app` or `:core-camera`; settings toggles only write `SharedPreferences` | `app/src/main/java/com/sniperoftdm/emberfrost/ui/settings/SettingsAndLabScreen.kt:105,400-510` | **Unwired** |
| `README.md:26,39` implies offline Depth/Segmentation/Embedding LiteRT models and Gemma 4 E2B mentor run locally | Zero `.tflite` or `.litertlm` model weights exist in the repo; `DepthAnythingV2Runner`, `SemanticSegmenterRunner`, and `VisionEmbeddingRunner` have zero call sites outside `core-ml`; Gemma mentor falls back to static telemetry text without a sideloaded `.litertlm` file | `core-ml/src/main/java/com/sniperoftdm/emberfrost/ml/vision/*.kt`, `core-ml/src/main/java/com/sniperoftdm/emberfrost/ml/mentor/LiteRtLmGemmaMentor.kt:55-95` | **Unwired / Missing assets** |
| `README.md:13` and `docs/UI_SIMPLIFY_NOTES.md:17` state every Simple Mode control meets `>= 48dp` and `>= 4.5:1` WCAG contrast, verified by tests | `app/src/test/` only runs pure JVM numeric math checks on `ViewfinderAccessibilitySpec`, with zero Compose UI layout or instrumented TalkBack tests; no `uiautomator` dumps exist in repo | `app/src/test/java/com/sniperoftdm/emberfrost/ui/camera/AccessibilityAndCopyTest.kt` | **Partially unproven** |

---

## 8. TODO / FIXME / stub list

Explicit text-marker scan (`git grep -n -E 'TODO\b|FIXME\b|HACK\b|NotImplementedError|TODO\(|error\("not implemented"'`) across all source files returned **0** matches. Below is the verified inventory of **code stubs, no-op implementations, and hardcoded placeholders** found by reading implementations:

| Path | Line | Marker / Type | What's unfinished | Blocks what |
| --- | ---: | --- | --- | --- |
| `core-native/src/main/cpp/jni/emberfrost_jni.cpp` | 504–515 | Dead JNI stub (`return nullptr`) | `Java_com_sniperoftdm_emberfrost_nativecore_EmberfrostNative_floatRgbToHalfPacked` always returns `nullptr` (also not declared in `EmberfrostNative.kt`) | Float-to-half JNI packing |
| `core-camera/src/main/java/com/sniperoftdm/emberfrost/camera/EmberfrostCameraController.kt` | 893–919 | Burst discard stub | `handleCapturedRawImage` encodes only the first RAW frame via `DngCreator` and closes/discards frames 2..N; `onRawBurstFrameCaptured` has zero listeners | All multi-frame computational RAW modes (M1 HDR, N6 Night, N2 Focus Stack, N3 V-ND, N1 V-GND, P4 Bayer) |
| `core-native/src/main/java/com/sniperoftdm/emberfrost/nativecore/EmberfrostNative.kt` | 1–125 | Missing JNI bindings | Exposes 22 external methods (only 5 called in prod); omits JNI bindings for `radiance_merge`, `tile_aligner`, `rolling_shutter`, `focus_stack`, `virtual_nd`, `bayer_kernel_merge` | Calling C++20 computational photo pipeline from Kotlin |
| `core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoEncoderSession.kt` | 34–148 | Missing audio track + hardcoded MP4 | No `MediaCodec` audio encoder or muxer audio track (`ProAudioCaptureEngine.onPcmBlockCaptured` unused); `MediaMuxer` hardcodes `MUXER_OUTPUT_MPEG_4` ignoring `MOV`/`FRAGMENTED_MP4` | Audio recording in videos; MOV / fragmented MP4 output |
| `core-video/src/main/java/com/sniperoftdm/emberfrost/video/VideoEncoderSession.kt` | 149–268 | Unwired pause/resume + proxy stub | Never consults `VideoPauseResumeController.shouldDropIncomingFrame()` / `adjustPtsUs()`; `proxyDeferredToPostRecord` triggers no proxy transcode; `tmcd` patcher skipped for MP4s > 256 MB (`L235`) | Working video Pause/Resume; 1080p proxy recording; timecode on long 4K clips |
| `app/src/main/java/com/sniperoftdm/emberfrost/ui/darkroom/DarkroomStudioScreen.kt` | 183–188, 199, 871–893 | Discarded LUT + `ColorMatrix` placeholder | Calls `bakeReinhardLutRgba16f` and discards result; live preview uses Compose `ColorMatrix` instead of `DarkroomGlGraph` or `DarkroomAnalyticalProcessor` | Real WYSIWYG darkroom preview (bokeh, halation, relight, dehaze, curves, wheels, HSL, LUT, U-Points, heal) |
| `app/src/main/java/com/sniperoftdm/emberfrost/ui/darkroom/DarkroomExportAndMentorSheets.kt` | 200, 437–455 | Unedited export stub | `DarkroomHybridExportPanel` loads raw source JPEG bytes (`loadOrEncodeJpeg`) and exports them without executing `DarkroomGlGraph` or applying `EditRecipe` | Exporting darkroom edits |
| `core-storage/src/main/java/com/sniperoftdm/emberfrost/storage/darkroom/DarkroomStageHandlers.kt` | 14–48 | 8 empty default no-op hooks | `TiledDarkroomStageHandlers` only overrides `runTiledGlRender`; the other 8 stage hooks (including `runDepthAndSegmentation`, `runLlmMentor`, `runCaptureIngest`) are empty no-ops, and `DarkroomForegroundService.enqueue()` is never called | Background `:darkroom` pipeline execution |
| `app/src/main/java/com/sniperoftdm/emberfrost/ui/camera/EmberfrostViewfinderScreen.kt` | 577–588 | Hardcoded placeholder sample | WB Eyedropper passes constant RGB `(0.62f, 0.56f, 0.52f)` instead of reading preview pixel at tap point | Real tap-to-sample white balance |
| `app/src/main/java/com/sniperoftdm/emberfrost/ui/camera/EmberfrostViewfinderScreen.kt` | 152, 220, 842–849 | Unwired UI controls | `leftHandedErgonomics` parameter unused; `lightTrailMode` UI toggle never connected to `LightTrailCompositeAccumulator` or camera controller | Left-handed layout flip; light-trail capture |
| `app/src/main/java/com/sniperoftdm/emberfrost/ui/camera/StudioBottomDrawerUi.kt` | 189–206 | Luma-only scope stub | Passes luma plane only (`CinemaScopeAnalyzer.analyzeLumaPlane`), causing RGB Parade fallback and empty Vectorscope chroma plot | Real RGB Parade & Vectorscope chroma monitoring |
| `app/src/main/java/com/sniperoftdm/emberfrost/ui/camera/BurstCapturePersistenceManager.kt` | 64–68, 117 | Hardcoded telemetry constants | Hardcodes `gyroVarianceRad2PerSec2 = 0.0002`, `backlightEv = 0.0`, `clippedPct = 0.0`, `lookMatchPct = 100.0` | Accurate per-shot scene telemetry & mentor inputs |
| `app/src/main/java/com/sniperoftdm/emberfrost/ui/library/VaultPhotoDetailScreen.kt` | 122–139 | Hardcoded `ColorMatrix` curtain | Before/After curtain applies hardcoded saturation boost (`1.18f` / `1.08f`) to the same JPEG | Real original-vs-edited comparison |
| `app/src/main/java/com/sniperoftdm/emberfrost/ui/library/VaultProManagerPanels.kt` | 181–184, 306–339 | Fake dHash + placeholder 360°/slideshow | Synthesizes `dHash64` from width & meanL, hardcodes `sizeBytes = 4_000_000L`; `SLIDESHOW_360` renders 3 text lines only; `VaultTrashStore.emptyTrash` never deletes files on disk (`VaultCollectionsAndTrashStore.kt:99-105`) | Duplicate detection, trash disk reclamation, slideshow/360° viewing |
| `app/src/main/java/com/sniperoftdm/emberfrost/ui/library/VideoClipVaultPanel.kt` | 1–240 | Missing player | Lists video clip metadata cards with no media player / playback intent | In-app video clip playback |
| `app/src/main/java/com/sniperoftdm/emberfrost/ui/astro/AstroSunCompassScreen.kt` | 426–430 | Hardcoded optical defaults | Calls `OfflineOpticalAndNightCalculatorsCard()` without passing active Camera2 focal length/aperture/sensor size | Device-accurate DOF / NPF calculations |
| `app/src/main/java/com/sniperoftdm/emberfrost/ui/settings/SettingsAndLabScreen.kt` | 400–510 | Preference-only root toggles | Root Turbo switches persist booleans in `EmberfrostPreferencesStore` without calling `DdrFrequencyGovernor.pinToFactoryFrequency`, `AuxLensWhitelistHelper`, or `CaptureThreadPriorityBridge` | Optional root turbo actions (R1/R2/R3) |

---

## 9. Honest limits (what the app cannot do right now)

- **Silent video recording:** Recorded MP4 files have no audio track (`VideoEncoderSession` has no audio encoder/muxer track; `ProAudioCaptureEngine` only drives the live VU meter).
- **Video Pause/Resume is visual only:** Pressing Pause freezes the UI timecode display, not the hardware `MediaCodec`/`MediaMuxer` frame stream.
- **No MOV, fragmented MP4, or 1080p proxy video output:** Only standard MP4 is muxed; proxy files are never created.
- **No `tmcd`/marker injection on videos > 256 MB:** `VideoEncoderSession.kt:235` skips patching above 256 MB because the patcher reads the full MP4 into heap memory.
- **Effective video ceiling on POCO X7 Pro is unverified beyond `4K30`:** Standard `MediaRecorder` `minFrameDuration` probing caps at `4K30` in `docs/CAPABILITY_AUDIT.md`; high-speed Camera2 sessions (`getHighSpeedVideoSizes` / `createConstrainedHighSpeedCaptureSession`) are not implemented.
- **No real multi-frame computational photo fusion in camera captures:** HDR merge, gyro-gated night stacking, focus stacking, virtual ND/GND, and Bayer kernel merge exist as host-tested C++20 libraries only; camera capture saves single JPEG + first-frame DNG and discards burst frames 2..N.
- **Darkroom edits are neither GPU-previewed nor baked on export:** Studio preview is a Compose `ColorMatrix` approximation, and Export writes unmodified original JPEG bytes (with P1 APP11 signature) rather than executing `DarkroomGlGraph`.
- **No bundled ML weights and unwired vision ML:** Zero `.tflite`/`.litertlm` files ship in the APK; depth estimation, semantic segmentation, and visual embeddings are never invoked; Gemma 4 E2B requires manual sideloading of `files/models/gemma-4-E2B-it.litertlm` and otherwise returns a deterministic telemetry string.
- **C2PA APP11 is a custom JSON-in-JUMBF proof, not standard C2PA 2.x CBOR/COSE:** Verifiable by EmberFrost's own `CaptureIntegrityProofService`, not by external C2PA 2.x validators.
- **No in-app video playback, no real Vault Before/After edit diff, no real Slideshow/360° viewer, no disk deletion in Vault Trash, and no pixel-sampling WB Eyedropper.**
- **No release signing key configured:** `app-release.apk` is signed with the Android debug keystore (`app/build.gradle.kts:32`).
- **Zero automated on-device/instrumented tests or Compose UI tests:** All 137 Gradle tests are pure JVM unit tests; zero tests execute Camera2, GLES 3.2 shaders, `MediaCodec`, Android Keystore, LiteRT, or ARM NEON code paths on Android hardware.

---

## 10. Verification evidence summary

| Evaluation Criterion | Real on-device proof in repo? | Host / JVM test proof? | Status |
| --- | --- | --- | --- |
| 100% offline (`INTERNET` permission absent) | No (inspectable statically in `app/src/main/AndroidManifest.xml` — zero `INTERNET` permission) | Static manifest inspection only | **Statically verified; no runtime network audit** |
| C++20 computational imaging & audio/MP4 DSP math | No (no ARM64 device test run; NEON paths untested on x86_64 host) | Yes — `core-native/tests/test_main.cpp` (19/19 CTest passed) | **Host-tested only (unwired to camera)** |
| Python 33³ OKLab LUT solver | N/A (PC tool) | Yes — `tools-pc/tests/test_solver.py` (4/4 pytest passed) | **Host-tested** |
| `.efhdr` Float16 tiled Zstd-L1 / LZ4 codec & `ScenePacket` atomic storage | No | Yes — 10 JUnit 4 suites in `core-storage/src/test/.../{efhdr,packet}` (19 tests passed) | **JVM-tested only** |
| P1 ECDSA P-256 + JUMBF APP11 signing/verification | No (Android Keystore StrongBox/TEE never tested on device) | Yes — `CaptureIntegrityProofTest`, `C2paJumbfBoxCodecTest`, `JpegApp11EmbedderTest`, `HybridPhotoExporterTest`, `TrustEnvironmentCheckerTest` (8 tests, using `SoftwareJcaIntegrityKeyProvider`) | **JVM-tested (software key only)** |
| Camera2 capture & multi-lens RAW16 pipeline | No (no raw probe logs or `androidTest`) | Partial — pure math/planning only (`CameraCoreUnitTest`, `CaptureOrchestrationUnitTest`, `CinemaExposureAndFocusEngineTest`, `VideoExposureAndFocusParityTest`, 23 tests) | **Unproven on device** |
| Video capability intersection & honest clamp | No raw ADB dump in repo (`docs/CAPABILITY_AUDIT.md` prose only) | Yes — `VideoCoreUnitTest`, `Stage0CapabilityAndOverflowTest`, `SimpleModeLayoutTest` (pure JVM intersection logic) | **JVM-tested; on-device log missing** |
| Video recording (`MediaCodec` + `MediaMuxer` + `tmcd` + audio) | No | Partial — `AudioAndPauseResumeTest` (2 pure JVM tests), `test_isobmff_tmcd_patcher` (host C++); zero encoder/muxer tests | **Unproven on device (silent video)** |
| GLES 3.2 live preview & `DarkroomGlGraph` 7-pass shader pipeline | No | Partial — CPU math/descriptor tests only (`GlMathUnitTest`, `GlOverhaulUnitTest`, `VideoMonitoringMathTest`, `CinemaScopeAnalyzerTest`, `TiledDarkroomStageHandlersTest`, 17 tests); zero GL shader compile/render tests | **Unproven on device (darkroom bypassed in UI)** |
| Simple / Studio / Cinema UI layout, gestures, accessibility | No (`uiautomator` XMLs cited in docs are not in repo) | Partial — 9 pure JVM reducer/math suites in `app/src/test/` (19 tests); zero Compose UI tests | **JVM reducer-tested only; UI unproven** |
| Offline ML (`LiteRT` vision + `Gemma 4 E2B` mentor) | No | Partial — `HardwareTierTest`, `ModelLicenseGuardTest`, `OfflineModelRegistryTest`, `MentorTelemetryPayloadTest`, `DepthAndMaskNormalizationTest`, `VisionEmbeddingMathTest`, plus fake-based `LocalMultimodalMentorLifecycleTest` (10 tests) | **Unproven on device (no weights, vision unwired)** |
| Offline Astro / NOAA Solar / Meeus Lunar / Optical calculators | No | Yes — `FieldAstroAndOpticalTest`, `FieldDirectorTest`, `SolarDayPlannerTest` (10 JUnit 5 tests) | **JVM-tested** |
| Root safety policy & read-only telemetry | No | Yes — `RootModuleUnitTest` (4 tests using fake shell) | **JVM-tested (fake shell; R1–R3 unwired)** |
| Dual-ABI R8 release build | No | `app-release.apk` exists on disk (single-ABI `arm64-v8a`, debug-signed) | **Single-ABI debug-signed APK only** |

---

## 11. Open questions for review

1. **POCO X7 Pro raw Camera2 capability dump:** Can we capture and commit raw `dumpsys media.camera` / `CameraCharacteristics` output for `2412DPC0AG` (physical IDs, focal lengths, `MediaRecorder` `minFrameDuration`, `getHighSpeedVideoSizes()`, `CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES`) to settle whether `4K30` is hardware-true or over-clamped vs `4K60`?
2. **Priority of wiring computational photo capture:** Should the next sprint add JNI bindings in `EmberfrostNative` + burst collection in `EmberfrostCameraController` to actually run `radiance_merge` / `focus_stack` / `virtual_nd` / `bayer_kernel_merge` on captured RAW16 bursts, or narrow scope to specific modes?
3. **Darkroom export & preview correctness:** Should `DarkroomStudioScreen` and `DarkroomHybridExportPanel` be wired to execute `DarkroomGlGraph` (or `DarkroomForegroundService`) so edits actually render and export, replacing the `ColorMatrix` preview and unedited JPEG export?
4. **Video audio muxing & real Pause/Resume:** Should `VideoEncoderSession` add an AAC `MediaCodec` audio track fed by `ProAudioCaptureEngine.onPcmBlockCaptured`, wire `VideoPauseResumeController` into frame dropping/PTS rebasing, and remove or implement `MOV`/`FRAGMENTED_MP4`/1080p proxy options?
5. **Streaming `tmcd` patcher:** For 4K recordings exceeding 256 MB, should `isobmff_muxer_patcher.cpp` be refactored to stream-copy instead of loading the entire MP4 into RAM?
6. **C2PA specification target:** Is EmberFrost's custom JSON-in-JUMBF proof acceptable if relabeled accurately (not "C2PA"), or is standards-compliant C2PA 2.x CBOR/COSE_Sign1/X.509 required?
7. **Unwired subsystems (cleanup vs finish):** What is the decision for currently unwired features — `DepthAnythingV2Runner` / `SemanticSegmenterRunner` / `VisionEmbeddingRunner`, `NightStackerGate`, `ZslRingBuffer`, `LightTrailCompositeAccumulator`, `DepthCompositionAnalyzer`, Root Turbo R1–R3 controllers, thermal darkroom queue pausing, WB Eyedropper pixel sampling, Vault Trash disk deletion, `SLIDESHOW_360`, and `VideoClipVaultPanel` playback?
8. **Testing gap:** Should we add at least minimal `androidTest` instrumentation suites (Compose UI smoke + Camera2 capability probe + GLES 3.2 shader compilation + Keystore signing) and store reproducible on-device QA evidence artifacts?
9. **Release packaging & signing:** Should `README.md` be updated to match the single-ABI default (`-Pemberfrost.dualAbi=true` opt-in), and will a real release keystore replace `signingConfigs.getByName("debug")` in `app/build.gradle.kts:32`?
10. **Hackathon submission metadata:** `README.md:62` still has `Hackathon Submission ID: _TBD_` — what final identifier and exact judging rubric should §10 be mapped against?
