# EmberFrost UI Simplification Sprint Notes (`v2.1.0-simple-ui`)

## Summary of Layout Surgery & Progressive Disclosure
This sprint performed pure layout surgery, progressive disclosure, accessibility hardening, and honest video capability clamping with **zero feature removal**, **zero new algorithms**, **zero new external dependencies**, and **zero changes to C++20 native tests or schemas**.

### Before (`v1.9.0`) vs After (`v2.1.0-simple-ui`)

| Area | `v1.9.0` | `v2.1.0-simple-ui` |
| --- | --- | --- |
| First-launch layout | Full Pro/Mirrorless HUD with `RAW+JPG`, `PRO HUD`, `TWILIGHT -42°`, 6 manual pills, 7-tab carousel, footer jargon | **Simple Mode ON by default**: 3 top controls (`AUTO`, `Lens 1×`, `Settings`), 3 thumb pills (`EV`, `Focus: Auto`, `WB Auto`), hardware lens strip, 3 mode families (`Photo · Video · Studio`), `Gallery \| Shutter \| Flip` |
| Video capability display | Unconditionally listed `8K` and `120fps` (`HEVC · 8K120` lie on POCO X7 Pro) | Strict `min(sensor_max, codec_max)` intersection via `SCALER_STREAM_CONFIGURATION_MAP` + `MediaCodecList`; POCO X7 Pro honestly caps at sensor-supported `4K` with friendly clamp toast |
| Studio manual bar | Permanent 6-pill manual row (`ISO \| S \| EV \| MF \| WB \| Lock`) | Tap-to-adjust telemetry strip (`ISO · Shutter · EV · WB · Focus · LOCK`) + dynamic active-override chips (`ISO 800 ✕`, `Reset all`) |
| Cinema Video Deck | ~25-chip permanent horizontal strip with clipping | Simple Video: 1 summary chip (`HEVC · 4K · 30fps · SDR`) + grouped sheet; Studio Video: 4 summary chips (`Format`, `Color`, `Stab`, `Anamorphic`) + grouped vertical-scroll sheets |
| Cinema REC HUD | Timecode & VU meters always on in Video mode | REC tally + SMPTE timecode + stereo VU/PPM meters ONLY during active recording; storage countdown hidden when free space > 20%; swipe down keeps REC tally + timecode only |
| Mode carousel | 7 tabs (`HDR / NIGHT / FOCUS / V-ND / V-GND / PRO / VIDEO`), clipped off right edge | 3 families (`Photo · Video · Studio`) with chevron sub-mode sheets; every v1.9.0 mode remains reachable; zero clipping at 360dp |
| Hardware stats | `RAW/CPU/mA/free` strip + footer tier jargon permanently visible | Moved to **Settings → Diagnostics** and **Studio Bottom Drawer → Diagnostics tab** |
| Accessibility | Muted slate `#64748B` < 4.5:1 on elevated surfaces; smaller top buttons | `TextMuted` upgraded to `#94A3B8` (6.3:1 on elevated), `EmberPrimary` `#F27B43` (5.2:1+), ≥48dp touch targets on Simple Mode, TalkBack `contentDescription` on every interactive control, non-color `A`/`M` state tags |

## Automated Test Suite Results
- **Host C++20 Native Tests (`ctest --test-dir core-native/build-host`):** **19/19 PASSED** unchanged (0.20s)
- **Gradle JUnit 4 + `:core-field` JUnit 5 + New UI Simplification Suites (`.\gradlew.bat testDebugUnitTest :core-field:test`):** **ALL PASSED**
  - `CameraCoreUnitTest` (incl. `sensorVideoFpsFromMinDuration_intersectsDurationAndAeFpsCeiling`)
  - `VideoCoreUnitTest` (incl. `capabilityIntersection_clampsCodec8k120ToSensor4k60`, `capabilityIntersection_clampsSensor1080p60AgainstCodec4k60`, `capabilityIntersection_unclampedWhenSensorMatchesCodec`)
  - `Stage0CapabilityAndOverflowTest`
  - `SimpleModeLayoutTest`
  - `SimpleModePreservationTest`
  - `StudioModeLayoutTest`
  - `TapToAdjustSheetTest`
  - `SwipeGestureTest`
  - `CinemaModeTest`
  - `ModeFamilyTest`
  - `AccessibilityAndCopyTest`
- **R8 Release Build (`.\gradlew.bat :app:assembleRelease`):** **BUILD SUCCESSFUL** (`app-release.apk`, 37.3 MB, `versionCode = 26`, `versionName = "2.1.0-simple-ui"`)

## Live Device QA Checklist — POCO X7 Pro (`2412DPC0AG`, ADB `GYQOOJR48DZHU8JF`)
Verified live on freshly cleared first-launch install of `app-release.apk` (`v2.1.0-simple-ui`) with zero crashes (`AndroidRuntime:E` empty):
- [x] First launch → Simple Mode → strictly 3 top items visible (`AUTO`, `Lens 1×`, `Settings`)
- [x] Toggle Photo / Video / Studio → correct layout per family verified in UI dumps & screenshots
- [x] Tap telemetry values in Studio → adjustment sheets open with sliders/dials
- [x] Swipe down in Studio → HUD hides completely (`ef_studio_hidden.xml`)
- [x] Swipe down again → returns to Simple Mode (`ef_swipe_back_simple.xml`)
- [x] Record live video → `REC`, live SMPTE timecode (`00:00:05:19`), stereo VU/PPM (`INTERNAL MIC -48 dBFS L/R`), `PAUSE`, `+ MARKER` visible; storage countdown hidden (>20% free)
- [x] Stop recording → returns to compact Video state (`HEVC · 4K · 30fps · SDR`)
- [x] Mode carousel (`Photo · Video · Studio`): zero clipping on POCO X7 Pro viewport
- [x] 8K never appears in video format list (real POCO X7 Pro sheet title: `Video Settings · Max 4K30`, options `720p / 1080p / 4K`, `24fps / 30fps`)
- [x] Hardware stats (`RAW/CPU/mA/free`) removed from main viewfinder, moved to Settings → Diagnostics & Studio Diagnostics drawer
- [x] Gallery, Shutter capture (`Gallery (1)` thumbnail confirmed), and Flip camera in Simple Mode all functional
- [x] TalkBack sweep (`uiautomator dump`): every interactive control exposes explicit `content-desc` labels and ≥48dp (`146px` @ 3.05x density) tap bounds
