# Geminid Phase 3 — Interval Capture Engine

## Implemented

- Added an Interval screen for available rear camera IDs `0` and `2`, with a live preview, auto-exposure result readout, interval, total-photo and duration limits.
- Added single capture and a five-frame burst option only when Camera2 advertises `BURST_CAPTURE` for the selected camera.
- Added start, pause, resume and stop controls, progress, elapsed time, persistent session history (up to 25 entries), storage free-space display and low-storage stop at 128 MB.
- Kept scheduling in `IntervalCaptureEngine`, camera work in the reusable `CameraPerformanceController`, and UI in `IntervalCaptureScreen`.
- The Camera2 preview/capture session remains configured through the sequence. Each request completes and saves before the next interval trigger is scheduled, preventing overlapping capture requests.
- Each JPEG is saved with a same-basename JSON sidecar under `Documents/GeminidTests`. Sidecars include camera ID, capture timestamp, actual Camera2 ISO and exposure result, AF mode/state, AE state, exposure compensation, image dimensions, sequence number, sensor timestamp and session ID.
- On process recovery, persisted sessions left in RUNNING/PAUSED/STOPPING state are marked INTERRUPTED. Repeated capture failures terminate the session after three consecutive failed batches.

## Hardware behavior

The engine uses Camera2 automatic exposure and records the actual values returned by capture results. It does not request manual ISO or shutter time when `MANUAL_SENSOR` is absent, synthesize long exposures, or capture RAW. Interval spacing schedules separate photographs and does not lengthen exposure. Samsung Pro Mode's reported 10-second shutter remains a separate investigation.

## Build and device verification

- `./gradlew assembleDebug` — **BUILD SUCCESSFUL** after the session-history recovery fix.
- The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.

### Galaxy A35 physical test — 2026-12-14

Installed the latest debug APK on `RZCX90K75GP` (`SM_A356E`, Android screen 1080×2340). `adb install -r` succeeded and `MainActivity` launched. The Interval screen opened without a startup error.

- **Camera IDs:** Camera 0 and Camera 2 each reported `preview ready · JPEG 1920×1080`. Camera 0 displayed actual auto-exposure results (for example ISO 2677 at 120 ms); Camera 2 displayed actual results (for example ISO 216 at 30 ms). Switching 0 → 2 recreated the session successfully. Both are reported Limited hardware.
- **Five-photo interval run:** Camera 2, 5 s interval, 5 photos, 60 s duration, single capture. History recorded session `dce9effb-0ec1-4ed9-9e88-66d447a83233` as `COMPLETED`, 5/5 saved, 5 triggers, no errors, about 20 s elapsed.
- **JPEG/JSON pairs:** Five Camera 2 JPEGs and five same-basename JSON files were present in `/sdcard/Documents/GeminidTests`; image sizes were about 525–536 KB and sidecars were 553 bytes. The sidecars were numbered 1, 2, 3, 4 and 5. Sample sidecar recorded ISO 1250, exposure 120,000,000 ns (120 ms), AE compensation 0, AF mode/state 0/0, AE state 2, 1920×1080, and the matching session ID. No manual exposure was requested.
- **Pause/resume/stop:** On a separate Camera 2 run, Pause was observed enabled while Start/Pause were disabled and Resume/Stop enabled (paused state). Resume was tapped, then Stop. Persisted history recorded session `da2533d6-8c5c-4283-9bb2-e9deace53252` as `STOPPED`, 4/5 saved, 4 triggers, no errors. A previously observed clipped Stop button was fixed by laying out the controls in two rows; the rebuilt APK was reinstalled before this run.
- **Resume completion check:** A further five-photo run (`6616ecfa-8cd8-45a6-8664-fbef34f808f1`) was paused and resumed; history then recorded `COMPLETED`, 5/5 saved, 5 triggers, and no errors in about 23 s.
- **Duration behavior:** An exploratory 60 s run ended on its duration limit with 2/5 saved and `COMPLETED` history. Duration is a wall-clock limit, so photos stop when the elapsed duration is reached even if the configured count has not been reached; a capture already in flight is allowed to finish.
- **History and storage:** Session history survived UI updates and was confirmed in app SharedPreferences. The UI showed about 107.3–107.4 GB free (47% of the volume) during the runs.
- **Stability and camera session:** The current process (PID 9845) had no `AndroidRuntime` error entries after the test. Camera service showed one active Geminid client on Camera 2 (the expected live preview), not duplicate Geminid camera clients. The latest test switched from Camera 0 to Camera 2 and completed captures without a reported session error.
- **Crash history caveat:** Android retained a crash from an earlier process (PID 28442, 15:11:58), before the latest APK install. Its stack shows `CameraAccessException: CAMERA_DISCONNECTED` during `createCaptureSession`. It did not recur in the current run; the source now catches session-configuration exceptions and reports them in the UI. This historical event is recorded rather than counted as a current-run crash.
- **Memory check:** `dumpsys meminfo` after testing showed about 120,022 KB total PSS (~117 MiB), one Activity and 15 Views. A nearby snapshot was about 119,054 KB; the short-run difference was under 1 MiB. This is a spot check, not a long-duration leak test, so it does not prove the absence of memory leaks.

The physical Phase 3 checks requested in this pass are complete. The five-photo capture completed successfully, and the separate pause/resume/stop run ended with the expected STOPPED history status. No Phase 4 work has started.
