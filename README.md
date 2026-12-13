<p align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_launcher_foreground.png" width="140" alt="NiiView Droid logo">
</p>

<h1 align="center">NiiView Droid</h1>

<p align="center">
  <strong>A touch-first NIfTI and DICOM viewer for Android.</strong><br>
  MPR, native-orientation slices, 3D rendering, ROI statistics, and on-device DICOM conversion.
</p>

<p align="center">
  <img alt="Android 8+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Kotlin 2.0" src="https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white">
  <img alt="Niivue 0.65" src="https://img.shields.io/badge/Niivue-0.65.0-1E88E5">
  <img alt="arm64-v8a" src="https://img.shields.io/badge/ABI-arm64--v8a-lightgrey">
</p>

> **Research and educational use only.** NiiView Droid is not a medical device and must not be used for clinical diagnosis, treatment planning, or patient care.

---

## Overview

**NiiView Droid** is a native Android shell around the [Niivue](https://github.com/niivue/niivue) WebGL viewer, with a Kotlin/Jetpack Compose UI and a JNI build of [dcm2niix](https://github.com/rordenlab/dcm2niix). It is designed for quick, local review of MRI volumes on a phone or tablet.

- Open DICOM folders, ZIP studies, or existing NIfTI volumes.
- Convert DICOM to NIfTI **on-device** with dcm2niix.
- Review volumes in multiplanar, native-orientation, single-plane, and 3D views.
- Inspect voxel values and draw ellipse ROIs with summary statistics.
- Export converted NIfTI and JSON sidecars to `Downloads/MRIcroGL`.
- Optionally send anonymized 3D T1w, T2w, or FLAIR volumes to [volBrain](https://volbrain.net) from an in-app browser.

The Android application ID remains `com.mricrogl.android`, and the Gradle root project name remains `mricrogl-android`; the user-facing app name is **NiiView Droid**.

---

## Features

### Viewing modes

The bottom **View** row provides:

| Mode | Description |
| --- | --- |
| **Native** | Shows the volume's dominant acquisition plane using `permRAS`, with world-coordinate slice mode enabled. |
| **MPR** | Multiplanar reconstruction with axial, coronal, and sagittal panes. |
| **AX** | Single axial plane. |
| **COR** | Single coronal plane. |
| **SAG** | Single sagittal plane. |
| **3D** | Volume rendering with an adjustable clip plane. |

### Interaction

- **Double-tap** a pane in MPR to fill the view with that plane.
- **Double-tap again** in a single-plane view to return to MPR.
- **Pinch** to zoom, anchored at the gesture midpoint.
- **Two-finger drag** to pan, anchored at the gesture midpoint.
- **One-finger drag** in ROI mode to draw an ellipse.
- The slim scrollbar on the right scrubs the active plane and stays in sync with the crosshair.
- Toggle **Crosshair** and **ROI stats** from the strip below the voxel readout.
- The crosshair is automatically hidden in 2D single-plane and 3D views when disabled.

### Image controls

- **Window / Level** presets: Auto, CT Brain, CT Lung, CT Bone, CT Soft.
- Manual window/level range slider.
- Colormaps: `gray`, `bone`, `hot`, `viridis`, `plasma`, `warm`, `nih`, `actc`.
- **3D clip plane** controls: depth, azimuth, and elevation.
- Live voxel readout in millimetres and intensity value.
- 4D frame navigation and b-value buttons when a `.bval` sidecar is present.
- Reset view action.

### ROI statistics

Draw an ellipse on a slice in ROI mode. Statistics are computed from the underlying volume data:

- voxel count
- mean
- standard deviation
- minimum / maximum
- skewness
- kurtosis
- 10th, 75th, and 90th percentiles

The ROI outline remains visible after the finger is lifted, and the stats panel can be dismissed independently.

### Import and export

- **Open DICOM Folder** — recursively stages a folder and scans for series.
- **Open ZIP Study** — extracts a ZIP safely, including Zip Slip protection.
- **Open NIfTI** — accepts `.nii` and `.nii.gz`.
- **Open NIfTI Folder** — imports every `.nii` / `.nii.gz` in the selected folder and its subfolders, along with matching `.json`, `.bval`, and `.bvec` sidecars.
- Series selection dialog before conversion.
- Scout/localizer series are filtered out of the import prompt and NIfTI list.
- **Export** opens a menu:
  - **Save to Downloads** writes the active NIfTI and its JSON sidecar to `Downloads/MRIcroGL`.
  - **Send to volBrain…** prepares one or more selected volumes for upload.

### volBrain export

[volBrain](https://volbrain.net) is an optional, user-initiated research service. NiiView Droid is not affiliated with volBrain, and its reports are not medical diagnoses.

- Choose **Export → Send to volBrain…** and select the volumes to make available.
- Use **3D T1w, FLAIR, or T2w** volumes. Some pipelines accept two inputs, such as T1w + FLAIR or T1w + T2w; the website decides which slot is which. DWI and other series are not needed.
- The app copies each selected volume to private app storage and renames it `vbl_TAG_xxxx.nii.gz`. Only the image volume is copied — no DICOM, sidecars, or local file labels.
- The first upload shows a one-time consent dialog covering research-only use, anonymization, volBrain's 10-cases-per-day limit, and its 30-day retention policy.
- An in-app WebView opens `volbrain.net`, where you log in normally. Login cookies persist between sessions; **the app never stores your volBrain password**.
- When the site opens a file input, a chooser lists the prepared volumes. Single-file and multi-file inputs are both supported, as are repeated file requests during one submission.
- **Results** opens `/user/results`; report downloads are saved to `Downloads/NiiView/volBrain`.
- Prepared copies are deleted automatically after 24 hours.

> Renaming files does **not** guarantee that the NIfTI header is free of identifying information. De-identify studies before import, and review any header fields before uploading.

The volBrain web form remains authoritative. Service input requirements can change independently of this app.

### First-run tutorial

A bundled sample volume loads automatically and displays a short tutorial hint:

> Sample volume — double-tap a plane to fill view • drag an ellipse for ROI stats • pinch to zoom / two-finger to pan

The hint can be dismissed, and the sample is replaced as soon as another volume is loaded.

---

## Screens and controls

- **Top bar** — Import menu, active volume selector, Export menu (Save to Downloads / Send to volBrain).
- **Voxel strip** — X/Y/Z in millimetres and current value.
- **Toggle row** — Crosshair and ROI stats.
- **ROI panel** — summary statistics with a close button.
- **Right scrollbar** — slice scrubbing for 2D views.
- **Bottom drawer** — View modes, window/level, colormaps, 3D clip controls, log, and About.
- **Floating action button** — shows or hides the bottom drawer.

The bottom drawer is intentionally compact: its height is capped at **240 dp**, under one third of a typical phone screen.

---

## Getting started

### Requirements

| Requirement | Version / note |
| --- | --- |
| Android | 8.0 (API 26) or newer |
| ABI | `arm64-v8a` only |
| Android SDK | compile/target SDK 35 |
| NDK | `26.1.10909125` |
| CMake | `3.22.1` |
| JDK | 17 |
| Gradle | 8.11.1 (included wrapper) |

The native dcm2niix/OpenJPEG build currently supports **arm64-v8a** devices. Use a physical arm64 phone/tablet or an arm64 emulator image.

### Build from source

```bash
git clone https://github.com/lippisch2/niiview-droid.git
cd niiview-droid

# Point Gradle at your Android SDK
printf 'sdk.dir=%s\n' "$HOME/Android/Sdk" > local.properties

# Compile the app and native libraries
./gradlew assembleDebug

# Install on a connected device
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

If your SDK is elsewhere, replace the path in `local.properties`. The file is intentionally ignored by Git.

**Android Studio:** open the repository root, let Gradle sync, then run the `app` configuration on an arm64 device. The first build takes longer because it compiles dcm2niix and OpenJPEG.

---

## Usage

1. **Launch the app.** The bundled sample volume loads and the tutorial hint appears.
2. **Import a study** from the top bar:
   - DICOM folder
   - ZIP study
   - NIfTI `.nii` / `.nii.gz`
   - A NIfTI folder containing one or more volumes
3. **Select series** when prompted. Scout/localizer series are hidden.
4. **Choose a view** from the bottom drawer: Native, MPR, AX, COR, SAG, or 3D.
5. **Adjust the image** with window/level presets, the range slider, or a colormap.
6. **Inspect anatomy** with the crosshair, voxel readout, and slice scrollbar.
7. **Measure a region** by enabling ROI stats and dragging an ellipse on a slice.
8. **Navigate 4D data** with the frame controls and b-value buttons when sidecars are available.
9. **Export** the active volume:
   - **Save to Downloads** writes it to `Downloads/MRIcroGL`.
   - **Send to volBrain…** prepares selected 3D T1w/T2w/FLAIR volumes and opens volbrain.net in the in-app browser.

---

## How it works

NiiView Droid uses a hybrid UI:

- **Kotlin + Jetpack Compose** provides the top bar, readouts, toggles, ROI panel, scrollbar, and compact bottom drawer.
- A full-screen **Android WebView** hosts Niivue via `WebViewAssetLoader`.
- **`bridge.js`** exposes `window.MRIcroGLBridge` and receives commands from Kotlin.
- JavaScript callbacks are sent back through the `AndroidHost` interface.
- **dcm2niix** is compiled as a native shared library and called through JNI for DICOM conversion.
- **OpenJPEG** and **CharLS** provide JPEG 2000 and JPEG-LS support.
- **VolBrainActivity** hosts a separate WebView for `volbrain.net`, persists login cookies, and hands prepared volumes to the site through `onShowFileChooser`.
- **VolBrainSessionStore** copies selected volumes into `filesDir/volbrain_upload/`, renames them as `vbl_TAG_xxxx.nii.gz`, and writes a local manifest.
- ROI statistics are computed in JavaScript from the raw volume data because Niivue does not expose all required measures.
- Native orientation is selected from the volume's `permRAS` mapping:
  - index `0` → sagittal
  - index `1` → coronal
  - index `2` → axial
- Imported files are staged in `cacheDir/dcm_in` and converted into `cacheDir/nii_out`.

### Data flow

```text
DICOM folder / ZIP ──► StorageManager ──► dcm2niix (JNI) ──► NIfTI + JSON
                                                               │
                                                               ▼
NIfTI file ──────────────────────────────────────────────► WebView / Niivue
                                                               │
                                                               ▼
                                                     Compose overlays + stats

Active volume ──► VolBrainSessionStore ──► vbl_TAG_xxxx.nii.gz ──► volBrain WebView
```

---

## Project layout

```text
.
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/viewer/
│       │   ├── index.html
│       │   ├── bridge.js
│       │   ├── niivue.umd.js
│       │   └── sample.nii.gz
│       ├── cpp/
│       │   ├── CMakeLists.txt
│       │   ├── jni_bridge.cpp
│       │   ├── dcm2niix/
│       │   └── openjpeg/
│       ├── java/com/mricrogl/android/
│       │   ├── MainActivity.kt
│       │   ├── ViewerWebView.kt
│       │   ├── VolBrainActivity.kt
│       │   ├── VolBrainSession.kt
│       │   ├── StorageManager.kt
│       │   ├── Dcm2NiixBridge.kt
│       │   └── ui/
│       │       ├── ViewerScreen.kt
│       │       ├── VolBrainSheets.kt
│       │       └── ControlDrawer.kt
│       └── res/
│           ├── drawable-nodpi/
│           ├── mipmap-*/
│           ├── values/
│           └── xml/
├── build.gradle.kts
├── gradle/
├── gradle.properties
├── gradlew
├── gradlew.bat
├── settings.gradle.kts
└── README.md
```

---

## Limitations and roadmap

Current limitations:

- `arm64-v8a` only; x86 emulators are not supported.
- No PACS or DICOMweb import.
- No cine playback or persistent annotation storage.
- No external-display/casting mode yet.
- The UI manages one primary volume at a time; overlay management is not exposed.
- volBrain export renames files but does not scrub identifying fields from the NIfTI header.
- No automated test suite; verification is currently manual on a device.

Possible future work:

- NIfTI header de-identification before volBrain upload.
- External display / casting support.
- Overlay volumes and blending controls.
- Cine playback for 4D and dynamic studies.
- DICOMweb/PACS import.
- More ROI tools and exportable measurements.
- Automated UI and native smoke tests.

---

## Privacy

NiiView Droid is local-first. Viewing, conversion, and ROI analysis run on the device, and nothing is uploaded unless you explicitly start a volBrain export.

- The manifest requests `INTERNET` **only** for the optional volBrain browser. DICOM/NIfTI import and local export do not use the network.
- No analytics, crash reporting, advertising, or background upload is included.
- Imported studies are staged in the app cache and converted locally.
- Exported files are written to `Downloads/MRIcroGL` through MediaStore.
- **Send to volBrain…** copies only the selected image volumes into private app storage, renames them `vbl_TAG_xxxx.nii.gz`, and uploads them only after you confirm the consent dialog and submit the form on volbrain.net.
- Original file labels and tags are kept in a local manifest, not sent to volBrain.
- volBrain login cookies are kept by the in-app WebView; passwords are never stored by NiiView Droid.
- Prepared upload copies are deleted after 24 hours. volBrain states that it deletes uploads and results after 30 days.

De-identification is your responsibility. Renaming and copying image data does not remove identifying fields that may already exist in a NIfTI header. volBrain is an external research service and is not affiliated with this project.

The Android system may clear cached imports at any time; keep original studies in your own storage.

---

## Third-party components

This project builds on and vendors several open-source components. Their original licenses remain in effect.

| Component | Purpose | License |
| --- | --- | --- |
| [Niivue](https://github.com/niivue/niivue) | WebGL NIfTI rendering | MIT |
| [dcm2niix](https://github.com/rordenlab/dcm2niix) | DICOM to NIfTI conversion | BSD-2-Clause |
| [OpenJPEG](https://github.com/uclouvain/openjpeg) | JPEG 2000 decoding | BSD-2-Clause |
| [CharLS](https://github.com/team-charls/charls) | JPEG-LS decoding | BSD-2-Clause |
| [zlib](https://www.zlib.net/) | Compression | zlib license |
| [AndroidX / Jetpack Compose](https://developer.android.com/jetpack) | Android UI | Apache-2.0 |

volBrain is an optional external service accessed through its public website. No volBrain code is bundled, and NiiView Droid has no affiliation with the service.

The dcm2niix license notes that it was developed for research purposes and is not a clinical tool. See `app/src/main/cpp/dcm2niix/license.txt` and `app/src/main/cpp/openjpeg/LICENSE` for the full texts.

### Project license

No top-level license has been added for the NiiView Droid application code yet. Add a `LICENSE` file before distributing the app or accepting outside contributions. The vendored third-party components remain under their upstream licenses.

---

## Contributing

Contributions and bug reports are welcome.

- Keep UI changes consistent with the existing Compose + `bridge.js` structure.
- Test touch interactions on a real arm64 device when possible.
- Do not commit `local.properties`, signing keys, build outputs, or patient data.
- Keep medical disclaimers and third-party license notices intact.

---

## Acknowledgements

NiiView Droid is built for the neuroimaging and MRI community and is inspired by the [MRIcroGL](https://www.nitrc.org/projects/mricrogl/) ecosystem. Thanks to the Niivue, dcm2niix, OpenJPEG, and CharLS maintainers for their open-source work.
