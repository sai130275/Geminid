# Geminid — Release & Verification Report (SM-A356E)

**Device:** Samsung Galaxy A35 5G (`SM-A356E`), Android 17 (API 37)  
**Package:** `com.sai.geminid`  
**Build:** `app/build/outputs/apk/debug/app-debug.apk`

---

## 1. Issues Identified & Fixed

1. **Intentional backpressure pause vs. unexpected Camera2 sequence termination:**
   - `MeteorCaptureController.pauseForBackpressure()` called `session.stopRepeating()` while `state` remained `RUNNING`, causing `onCaptureSequenceCompleted` (or `onCaptureSequenceAborted`) to trigger `UNEXPECTED_SEQUENCE_END` / `STOPPED_WITH_ERRORS`.
   - Extracted [MeteorLifecycleTracker](file:///Users/prathapagirisaisathwik/AndroidStudioProjects/Geminid/app/src/main/java/com/sai/geminid/camera/MeteorLifecycleTracker.kt) to track `activeRunId`, per-repeating-sequence `sequenceGeneration`, and `intentionallyPausedSequences`. Intentional pause completions/aborts leave `state == "RUNNING"`, while unexpected terminations still flush and stop cleanly.
2. **Stale sequence & run callbacks, premature stop, and timeout accounting:**
   - `maybeResumeRepeating()` increments `sequenceGeneration` and resets `captureSequenceDrained` to `false`; older sequence callbacks are ignored (`IGNORE_STALE`).
   - `onCaptureCompleted` decrements `pendingCaptureFrames` inside `imageHandler.post` after updating `pendingImages` / `metadataByTimestamp` / `submitToWriter`.
   - `sequenceByFrameNumber` preserves frame-to-sequence mapping after `frameStarts.remove` so `onCaptureFailed` and `onCaptureBufferLost` attribute to the exact sequence without double-counting `bufferLosses` as `saveFailures`.
   - `handleDrainTimeout` checks `expectedRunId`, is cancelled on `startCapture()` / `finishStop()`, separates `"queued"` from `"image_received_waiting_writer"`, and extends writer grace checks while `framesSaved + saveFailures` is advancing.
   - `MeteorMetrics.repeatingRequestsSubmitted` is tracked separately from `captureStarted` (`onCaptureStarted`).
3. **Camera selection & stale `Camera 0 disconnected` UI bug:**
   - Added `token != generation` / `generation != openGeneration` guards to `onDisconnected`, `onError`, and `onConfigureFailed` in `MeteorCaptureController` and `CameraPerformanceController`.
   - Cleared `lastError = null` on `openPreview()` and preview readiness.
   - Updated both controllers to transition to `READY` / `"preview ready"` only after the first preview `TotalCaptureResult` arrives (confirming preview frames are flowing, rather than merely `OPEN`/`ACTIVE` device state), and added live AE `liveIso` / `liveExposureNs` telemetry to `MeteorMetrics`.
   - Added `ON_RESUME` lifecycle recovery in `CameraScreen` when returning from background in an error/waiting state.
4. **Native dark camera UI redesign:**
   - Redesigned `MainActivity`, `CameraScreen`, `GalleryScreen`, `SettingsScreen`, `Color`, and `Theme` into a dark edge-to-edge camera interface with `Meteor` (primary), `Interval`, `Burst`, and `Photo` modes, expandable `Stats` and `Advanced controls` sheets, `GalleryScreen` (MediaStore `.jpg` + `.json` sidecars + Interval session history), and `SettingsScreen`.

---

## 2. Genuine Long-Exposure Investigation (SM-A356E)

- Verified against `docs/camera-report-sm-a356e.json` and `docs/samsung-pro-mode-camera2-investigation.md`:
  - Both Camera 0 and Camera 2 report `LIMITED` hardware level, `manualSensor = false`, `rawSensor = false`, `SENSOR_INFO_EXPOSURE_TIME_RANGE` upper bound `100.000 ms`, `SENSOR_INFO_MAX_FRAME_DURATION = 142.857 ms`, and no `android.sensor.exposureTime` or `android.sensor.sensitivity` request keys.
  - Camera2 extensions on Camera 0 only list `FACE_RETOUCH` and `BOKEH` (no `NIGHT` extension and no manual sensor keys).
- **Result:** No third-party Camera2 API or extension on `SM-A356E` supports genuine single-frame manual long exposure (e.g., 1 s–10 s). Geminid does not fake shutter controls or label frame stacking as single-frame exposure, and displays this hardware limitation directly in the UI.

---

## 3. Automated Quality Checks

- `./gradlew test`: **PASSED** (including 9/9 debug unit tests: `ExampleUnitTest` + 8 lifecycle/sequence-generation/pause/stop tests in `MeteorLifecycleTrackerTest`).
- `./gradlew :app:assembleDebug`: **BUILD SUCCESSFUL**.
- `./gradlew :app:installDebug`: **Installed on 1 device** (`SM-A356E`, `RZCX90K75GP`).

---

## 4. Physical Device Verification Status

- **Verified on `SM-A356E` (prior to final preview-frame confirmation edit):**
  - Cold launch on Camera 0 (`Cam 0 · Main · 4080×3060 JPEG`, `READY`, `CAMERA_STATE_ACTIVE`, 0 `AndroidRuntime` crashes).
  - Switching `Cam 0 -> Cam 2` (`Cam 2 · Secondary · 3264×2448 JPEG`, `READY`, `CAMERA_STATE_ACTIVE`, no `Camera 0 disconnected` error).
  - Switching `Cam 2 -> Cam 0` (`Cam 0 · Main · 4080×3060 JPEG`, `READY`, `CAMERA_STATE_ACTIVE`).
- **Earlier baseline physical runs (preserved in `docs/phase4-performance-sm-a356e.md` and `docs/phase3-interval-capture.md`):**
  - Camera 0 Meteor lifecycle regression: 244/244 frames saved, 0 dropped/missed, 120.55 ms avg sensor interval, 7.78 fps UI saved average.
  - Interval capture on Camera 2: 5/5 saved (`COMPLETED`), pause/resume/stop verified.
- **Pending interactive physical tests after the latest preview-frame confirmation edit:**
  - The device screen locked (`mDreamingLockscreen=true`) before the post-edit interactive tap-through tests could run. Sustained Meteor runs on Camera 0 and Camera 2 (including backpressure pause/resume, YUV_420_888, Photo/Burst/Interval, Gallery, and background/foreground transitions) remain to be executed with the device unlocked.

---

## 5. GitHub Release Status

- Local directory `/Users/prathapagirisaisathwik/AndroidStudioProjects/Geminid` is **not a Git repository** (`fatal: not a git repository`), and `gh repo view sai130275/Geminid` returned `Could not resolve to a Repository with the name 'sai130275/Geminid'`.
- Because no local `.git` repository or remote GitHub repository is configured, code could not be committed or pushed without creating a new repository unprompted. All verified local changes remain intact on disk.
