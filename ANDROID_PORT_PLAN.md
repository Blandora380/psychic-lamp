# Android port (MVP)

Canvas Editor now builds as an Android app: GLES 3 rendering, ImGui touch input,
SAF file picking, software keyboard. It reuses the proven EGL NativeActivity
shell from the author's earlier MikuMikuWorld Android port.

## Layout

| Piece | Where |
|---|---|
| EGL / lifecycle shell | `MikuMikuWorld/AndroidMain.cpp` |
| Touch, pinch, key mapping | `MikuMikuWorld/AndroidImGuiBackend.{h,cpp}` |
| SAF picker + JNI bridge | `MikuMikuWorld/AndroidFileDialog.{h,cpp}` |
| Java activity (picker, IME) | `android/app/src/main/java/com/mikumikuworld/editor/MainActivity.java` |
| Gradle project | `android/` |
| CI build | `.github/workflows/android-build.yml` |
| CMake Android branch | `CMakeLists.txt` → `if(ANDROID)` builds `main` (SHARED) |

## How it fits together

- `AndroidMain.cpp` owns the NativeActivity: EGL surface, asset extraction
  (`res/` copied from the APK on first launch, index at
  `res/android_asset_index.txt`), and the render loop calling
  `Application::update()` per frame. `Application::run()` is desktop-only.
- GLSL is rewritten at load (`#version 330 core` → `#version 300 es +
  precision highp float;`) in `Rendering/Shader.cpp`.
- ImGui runs without multi-viewport (single EGL surface); touch is translated
  to ImGui mouse events. Gestures: tap = click, long-press = right click,
  one-finger drag on the timeline's empty side areas = pan (in any note mode),
  two-finger spread = zoom the timeline (other windows scroll with it),
  two/three-finger glide = scroll like a wheel, two-finger tap = undo,
  three-finger tap = redo (detected in `AndroidImGuiBackend.cpp`, consumed in
  `ScoreEditor.cpp` / `ScoreEditorTimeline.cpp`).
- Desktop-only seams are guarded with `#ifdef __ANDROID__` in
  `Application.cpp`, `ImGuiManager.cpp`, `OpenGlLoader.cpp`, `File.cpp`,
  `ScoreEditor*.cpp`, `UI.cpp`.
- Saves go through SAF: the picker returns a local copy under the app's files
  dir, and `ScoreEditor::save` pushes the result back with
  `AndroidFileDialog_Commit` (MainActivity `commitDocument`).
- **Export Video (File > Export Video → MP4)** works on Android: the bundled
  FFmpegKit (`android/ffmpeg-kit-video-8.1.7.aar` + `android/app/src/main/jniLibs/*.so`,
  linked by `CMakeLists.txt` against `android/ffmpeg-sdk/`) encodes through
  `MikuMikuWorld/FfmpegEncoder.{h,cpp}` — frames go into a FIFO via a writer
  thread, `MainActivity.startFfmpegExport` runs the session, and the result is
  pushed into the picked SAF document with `AndroidFileDialog_Commit`. The
  build has no libx264, so encoding uses `h264_mediacodec` (hardware). v1
  runs the export in the foreground only (no export service yet), so keep the
  app open and the screen on while it runs.

## Not in the MVP

- 2MV playback (Media Foundation / video background decoding) — desktop only.
- Beat detection (ONNX) — `res/ort` and `res/models` are excluded from the APK.
- Video export as a background/foreground service (the reference port's
  `VideoExportService` is deferred; export runs while the app stays open).

## Building

CI-only (GitHub Actions): the workflow runs on push to `main` and on
`workflow_dispatch`, and uploads `canvas-editor-android-apk` (debug APK,
arm64-v8a + x86_64). Versions: AGP 9.0.1 / Gradle 9.1.0 / compileSdk 35 /
NDK 27.2.12479018 / CMake 3.22.1, minSdk 26.

Install with `adb install -r app-debug.apk`. The app is landscape, fullscreen.
