# Geminid Phase 4 — Meteor Capture Performance Report

**Device:** Samsung Galaxy A35 5G, model SM-A356E  
**Report status:** Camera 0 lifecycle regression passed on device; broader Phase 4 performance verification is still incomplete (Camera 2 and YUV remain untested).  
**Build:** `app/build/outputs/apk/debug/app-debug.apk`

## Phase 4 implementation

- Meteor Mode has separate Camera2, image-acquisition, and bounded storage-worker responsibilities. It submits repeating still requests in one configured Camera2 session and keeps preview on the session.
- JPEG and YUV_420_888 output sizes are read from the selected camera's `StreamConfigurationMap`, including advertised minimum frame and stall durations. The largest output is the default; actual preview+capture session configuration may reject combinations, and the UI reports that failure instead of silently selecting a smaller output.
- JPEG defaults to requested quality 100. Quality 95 is an explicit user choice. Resolution is separately selectable. Noise-reduction request modes are shown only from the camera's advertised modes; Device default remains available.
- JPEG frames are saved byte-for-byte; YUV_420_888 planes are saved byte-for-byte with row/pixel strides and plane offsets in the sidecar. No RAW output, manual exposure, synthetic long exposure, or frame stacking is used.
- Every saved frame gets a same-basename JSON sidecar with camera ID, callback timestamp, sensor timestamp, actual exposure/ISO, AF/AE state, dimensions, sequence, frame number, sensor-timestamp interval, request/result latency, image-processing and image-delivery timing, requested JPEG quality, and requested noise-reduction mode.
- Image acquisition is on its own handler thread. Two background storage workers use a bounded queue; the number of outstanding image buffers is capped at 3 for YUV, 4 for JPEG above 16 MP, and up to 8 for smaller JPEG outputs. ImageReader's acquired-image limit is 12. The repeating request pauses at a queue high-water mark and resumes as the queue drains. Storage failures stop capture and are counted rather than silently ignored.
- The UI reports live and saved FPS, frame intervals, capture request/result latency, result-to-image processing latency, image delivery latency, disk save latency and throughput, capture/result/image/save counters, measurable dropped/missed frames, queue backlog, backpressure pauses, free storage, and Android thermal status. Thermal status is a system severity level, not a sensor temperature.
- Added empty extension contracts for trail detection, bright-object detection, frame classification, event extraction and background-star preservation. No detector or optimizer is implemented.

## Previously measured Camera2 capability baseline

From the existing Phase 1 Camera2 report (`docs/camera-report-sm-a356e.json`):

| Camera ID | Facing | Hardware | MANUAL_SENSOR | RAW_SENSOR | Max frame duration | High-speed video capability |
| --- | --- | --- | --- | --- | --- | --- |
| 0 | Back | Limited | No | No | 142.857 ms | Advertised |
| 2 | Back | Limited | No | No | 142.857 ms | Not advertised |

Camera 0's constrained high-speed video capability is for supported high-speed video sessions; it does not guarantee high-speed still JPEG capture. Phase 4 uses Camera2 repeating still requests and must be measured as such. These static characteristics are not throughput measurements.

## Lifecycle defect investigation and fix

The original DRAINING failure was traced to the image-first timestamp match in `onCaptureCompleted`: the result metadata was inserted into `metadataByTimestamp`, then the pending image was removed and submitted, but the now-matched metadata entry was never removed. Successfully saved frames therefore remained counted as pending metadata. Those stale entries consumed the bounded acquisition allowance, preventing later ImageReader buffers from being acquired; at stop, the same stale entries prevented the drain completion condition from becoming true. This accounts for the original observation of 10 results but only 8 acquired/saved frames and the persistent DRAINING state.

The matching branch now consumes metadata directly when an image is already pending. Metadata is retained in the timestamp map only when the image has not arrived yet. Capture sequence IDs are assigned at `onCaptureStarted` and carried through result/image/queue/save logs and sidecars, with a run ID to reject stale callbacks. An `OwnedMeteorImage` uses an atomic close-once guard for worker, rejection, timeout, and cleanup paths. During stop, the reader may drain to its full bounded capacity; the controller waits for capture sequence completion and all capture callbacks. A five-second reconciliation timeout reports unmatched/missing frames, followed by one five-second writer grace period; unresolved writer sequences are reported as failures and stop reaches a terminal error state instead of waiting indefinitely. The UI now shows requested, queued, saved, failed, outstanding and drain-timeout counts.

The post-fix build compiled with Android Studio JDK 21, installed, and launched on the SM-A356E. The first post-fix run was inadvertently allowed to continue beyond ten frames while collecting live sequence logs; it was stopped at 244 frames. That larger run passed the lifecycle acceptance criteria: 244 requested, 244 results, 244 images acquired, 244 saved; zero misses, capture failures, save failures, unmatched frames, failures, outstanding frames, or drain timeouts. UI reached STOPPED within the first status check after the stop tap (under about six seconds). The newest 244 JSON sidecars each had a matching JPEG, and the newest 244 JPEGs each had a matching sidecar. No buffer-loss, reader-acquisition, save-failure, drain-timeout, or AndroidRuntime crash was present in the retained test logs. This verifies the corrected Camera 0 lifecycle path; it does not complete the broader Camera 2/YUV performance investigation.

## Build and physical verification

- `./gradlew assembleDebug` — **BUILD SUCCESSFUL** for the lifecycle fix.
- ADB identified `RZCX90K75GP`, model `SM_A356E`, online. The fixed APK was installed successfully.
- Geminid startup was verified without an AndroidRuntime crash. Camera 0 opened 4080×3060 JPEG at requested quality 100 and completed the post-fix capture/flush run on device.
- The lifecycle acceptance criteria passed on Camera 0 with 244 frames. Camera 2, YUV, and broader sustained performance measurements remain pending.

## Backpressure pause, sequence-generation, and timeout-accounting audit and fixes (pending physical verification)

A subsequent code audit identified and fixed the following lifecycle and accounting defects in `MeteorCaptureController` (delegated via `MeteorLifecycleTracker`) and `MeteorModels`:

- **Intentional backpressure pause vs. unexpected sequence termination:** `pauseForBackpressure()` calls `session.stopRepeating()` while `state` remains `RUNNING`, which causes Camera2 to invoke `onCaptureSequenceCompleted()`. Previously, any `onCaptureSequenceCompleted()` while `state == "RUNNING"` was treated as an unexpected termination (`UNEXPECTED_SEQUENCE_END`), setting `lastError` and transitioning to `STOPPED_WITH_ERRORS`. `MeteorLifecycleTracker` now tracks per-repeating-sequence generations (`sequenceGeneration`) and `intentionallyPausedSequences`, so intentional pause completions keep `state == "RUNNING"` without error, while unexpected sequence completions or aborts still flush and stop cleanly.
- **Sequence generation isolation on resume and stop:** `maybeResumeRepeating()` increments `sequenceGeneration` and resets `captureSequenceDrained` to `false` before starting the new repeating request. Stale `onCaptureSequenceCompleted` / `onCaptureSequenceAborted` callbacks from an earlier sequence generation or earlier `runId` are ignored, and `stopCapture()` cannot finish until the current sequence generation has drained and all `onCaptureCompleted` metadata posts have been processed on `imageHandler` before `pendingCaptureFrames` is decremented.
- **Metrics and failure attribution:** `MeteorMetrics.repeatingRequestsSubmitted` is now tracked separately from `captureStarted` (`onCaptureStarted` callbacks). `sequenceByFrameNumber` preserves frame-to-sequence mapping even after `onCaptureCompleted` removes `frameStarts`, so `onCaptureFailed` and `onCaptureBufferLost` attribute to the exact frame sequence and `bufferLosses` are not double-counted as `saveFailures` on drain timeout. `deliveryLatenciesMs` is recorded only when `MeteorStorageWriter.submit()` accepts a frame.
- **Drain timeout cancellation and progress-aware writer grace:** `handleDrainTimeout` now checks `expectedRunId`, is cancelled in `startCapture()` and `finishStop()`, preserves `pendingImageCount` / `pendingMetadataCount` during grace waits, separates in-writer `"queued"` frames from `"image_received_waiting_writer"` pairs so `saveFailures` is never double-counted, and extends the writer grace check while `framesSaved + saveFailures` is actively progressing so active writer tasks are not marked failed while they can still complete.

**Host verification for these latest changes:**
- `app:testDebugUnitTest --tests com.sai.geminid.camera.MeteorLifecycleTrackerTest` — **5 passed, 0 skipped, 0 failed**.
- `app:assembleDebug` — **BUILD SUCCESSFUL**.
- **Physical device verification of these latest changes (Camera 0, Camera 2, backpressure pause/resume, and YUV) remains pending.**

## Physical measurement results

| Camera | Format | Resolution | JPEG quality / noise reduction | Run | Started / results / acquired / saved | UI saved FPS* | Sensor interval avg/min/max | Request result latency | Result-to-image latency | Save latency | Write MiB/s* | Drops / missed | Queue pauses | Thermal observed | PSS observed |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 0 | JPEG | 4080×3060 | 100 / device default | Before fix: stuck DRAINING. After fix: stopped at 244 frames; status checked within ~6s of stop tap | Before: 10 / 10 / 8 / 8. After: 244 / 244 / 244 / 244 | 7.78 fps saved average (UI); 8.29 fps from sensor cadence | After: 120.55 / 120.51 / 120.58 ms | First/last sidecar: 92.02 / 80.71 ms; mean not captured | First/last image delivery: 89.32 / 75.64 ms; processing 0.00 ms | Mean not captured | Mean throughput not captured in retained log | After: 0 dropped, 0 missed, 0 capture/save failures, 0 unmatched; queue and outstanding 0; drain timeouts 0 | After: not reported in final UI snapshot; no buffer-loss callback | Post-run thermal status 0, AP 39.1°C; no peak measurement | Post-run PSS 146,177 KB; no during-run peak |
| 2 | JPEG | Not tested | — | Pending | — | — | — | — | — | — | — | — | — | — | — |
| 0 or 2 | YUV_420_888 | Not tested | N/A / device default | Pending | — | — | — | — | — | — | — | — | — | — | — |

The pre-fix Camera 0 run created eight JPEG/JSON pairs under `Documents/GeminidMeteor`; the post-fix run produced 244 JPEG/JSON pairs. The JPEGs were each about 7.25 MB. The first sidecar records an actual exposure of 120 ms and ISO 2677, AF mode 4/state 6, AE state 2, frame number 606, and request latency 96.14 ms; this confirms the sensor was operating in automatic exposure, not under requested manual shutter control. Pre-fix sensor timestamps for the eight-frame set show approximately 120.54–120.56 ms between adjacent saved frames. The post-fix 244-frame run measured 120.55 ms average sensor interval (120.51–120.58 ms) and 7.78 fps saved average. The interval implies about 8.29 sensor frames/s during capture; this is a full-resolution JPEG result on Camera 0, not a result for Camera 2 or YUV. The live UI's later saved-rate and throughput fields fell to 0.02 fps and 0.16 MiB/s because the run elapsed timer continued through the stuck drain, so those values are not valid storage-throughput measurements. The UI reported one backpressure pause, zero drops/misses/failures/unmatched frames at the observed point, remaining storage of 107.34 GB, and a writer backlog of 10. `dumpsys meminfo` reported PSS 171,343 KB during the stuck drain versus 114,447 KB before capture; graphics memory was the largest increase. Thermal status stayed at 0 in snapshots, with AP temperature 41.1°C before/early and 36.4°C later (not a controlled thermal test).

The pre-fix run failed the 10-frame accounting and stop criteria; the post-fix 244-frame run passes them. The latest sidecar records actual 120 ms exposure and ISO 2677 under automatic exposure. The A35 remains without `MANUAL_SENSOR` and `RAW_SENSOR`; no manual shutter or RAW result is implied. Camera 2, YUV, controlled sustained write throughput, and during-run memory/thermal measurements remain outstanding, so broader Phase 4 performance verification is incomplete.

## Interpretation limits

`SENSOR_INFO_*` durations and stream minimum/stall durations are advertised characteristics, not a promise of achieved capture speed. Repeating Camera2 still requests can be limited by AE exposure, JPEG encoding, denoise processing, stream combination, storage, thermal throttling and queue backpressure. The report must use observed callbacks and saved files from the physical device. The A35's lack of standard `MANUAL_SENSOR` and `RAW_SENSOR` support remains unchanged; no Samsung Pro Mode shutter behavior is claimed here.
