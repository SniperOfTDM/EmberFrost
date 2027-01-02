# Third-Party Licenses, Provenance & Dependency Policy

EmberFrost (`EmberFrost Camera` and `EmberFrost Studio`) is licensed under the **GNU General Public License v3.0** (`LICENSE`). This document lists pinned third-party libraries bundled into the APKs and the external policy governing optional user-installed local ML models.

---

## 1. Allowed Dependency Policy

- **Core C++20 Native Engine (`core-native/`):** Clean-room C++20 + ARM NEON computational photography, alignment, OKLab LUT, darkroom DSP, and ISOBMFF patcher. Only standard Android NDK libraries (`liblog`, `libandroid`) are linked in Wave 1; optional LibRaw integration in Wave 2 runs sandboxed inside the isolated `:darkroom` process.
- **Android Modules (`gradle/libs.versions.toml`):** All Gradle libraries are explicitly pinned in the version catalog.
- **Zero Cloud Inference / Zero Telemetry:** No analytics SDKs, ad SDKs, crash-reporting clouds, or remote inference APIs are permitted.

---

## 2. Optional User-Installed Local AI Models (`emberfrost-models`)

Machine learning model binaries (`.tflite`, `.task`, `.onnx`, `.litertlm`) are **never bundled** inside `EmberFrost Camera` or `EmberFrost Studio` APKs.

- Users on the `EmberFrost Studio (onlineHub)` flavor may voluntarily download verified models from the companion registry repository.
- Users on the zero-`INTERNET` `EmberFrost Studio (offlinePure)` flavor may manually import local model files via Android Storage Access Framework (SAF) or use EmberFrost Studio with AI completely disabled.
- Every checkpoint's upstream URL, code SPDX license, weight SPDX license, training dataset provenance, and GPL-3.0 compatibility audit live in the external model registry:
  - https://github.com/SniperOfTDM/emberfrost-models/blob/main/WEIGHT_LICENSES.md
  - https://github.com/SniperOfTDM/emberfrost-models/blob/main/DISCLAIMER.md

---

## 3. Pinned Gradle Dependencies

| Dependency | Coordinates / Pin | License |
| :--- | :--- | :--- |
| **AndroidX Core / Lifecycle / Activity / Compose** | `androidx.core:core-ktx:1.16.0`, `androidx.lifecycle:*:2.9.0`, `androidx.activity:activity-compose:1.10.1`, `androidx.compose:compose-bom:2025.05.00` | Apache-2.0 |
| **Kotlin & Kotlinx Coroutines / Serialization** | `kotlin:2.3.20`, `kotlinx-coroutines:1.10.2`, `kotlinx-serialization-json:1.8.1` | Apache-2.0 |
| **Zstd-JNI** | `com.github.luben:zstd-jni:1.5.7-2` | BSD-2-Clause |
| **LZ4-Java** | `org.lz4:lz4-java:1.8.0` | Apache-2.0 |
| **Google AI Edge LiteRT** | `com.google.ai.edge.litert:litert:2.4.1` | Apache-2.0 |
| **Google AI Edge LiteRT-LM** | `com.google.ai.edge.litertlm:litertlm-android:0.20.0` | Apache-2.0 |
| **JUnit 4 / JUnit 5 (Test Only)** | `junit:junit:4.13.2`, `org.junit.jupiter:junit-jupiter:5.12.2` | EPL-1.0 / EPL-2.0 |
