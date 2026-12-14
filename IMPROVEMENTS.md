# Geminid — Improvement Roadmap

This document tracks bugs, improvements, experiments and future development priorities for Geminid.

The primary objective is to build a professional mobile meteor photography application.

---

## Priority 1 — Camera Reliability

- [ ] Resolve Camera 0 disconnected warning.
- [ ] Fix camera selection and active controller synchronization.
- [ ] Ensure the selected camera matches the displayed preview.
- [ ] Fix stale callbacks from previously selected cameras.
- [ ] Test switching between Camera 0 and Camera 2.
- [ ] Handle camera disconnection and reconnection.
- [ ] Prevent duplicate camera sessions.
- [ ] Improve camera initialization and error reporting.
- [ ] Verify preview frames are actually arriving before reporting camera readiness.

## Priority 2 — Genuine Long Exposure

Investigate how to access the Samsung Galaxy A35's native long-exposure functionality.

- [ ] Investigate Samsung-specific camera APIs.
- [ ] Investigate documented Samsung vendor extensions.
- [ ] Inspect available Camera2 vendor tags.
- [ ] Investigate supported third-party Pro Mode integration.
- [ ] Investigate camera extension Night mode.
- [ ] Determine whether genuine single-frame 10-second exposure is possible.
- [ ] Investigate manual ISO control.
- [ ] Investigate manual focus control.
- [ ] Investigate manual white balance.
- [ ] Document unsupported capabilities clearly.

**Important:** Do not simulate a 10-second exposure and present it as genuine sensor exposure. Computational stacking must be identified separately.

## Priority 3 — High-Speed Meteor Capture

- [ ] Maximize sustained JPEG capture rate.
- [ ] Benchmark Camera 0 and Camera 2 independently.
- [ ] Investigate suitable capture resolutions.
- [ ] Measure actual sensor timestamp intervals.
- [ ] Reduce unnecessary capture gaps.
- [ ] Improve image acquisition efficiency.
- [ ] Optimize asynchronous image writing.
- [ ] Prevent image loss during high-speed acquisition.
- [ ] Improve backpressure handling.
- [ ] Improve bounded buffer management.
- [ ] Improve pause and resume reliability.
- [ ] Improve stop and drain behavior.
- [ ] Track capture failures accurately.
- [ ] Track buffer loss and missed frames accurately.

## Priority 4 — Image Quality

- [ ] Compare Camera 0 and Camera 2 image quality.
- [ ] Test JPEG resolutions and quality settings.
- [ ] Conduct controlled daylight and night-sky comparisons.
- [ ] Investigate supported focus modes.
- [ ] Investigate supported exposure compensation.
- [ ] Improve low-light capture workflow.
- [ ] Preserve original photographs.
- [ ] Avoid unnecessary image compression.
- [ ] Investigate computational image stacking as a separate feature.
- [ ] Evaluate noise reduction without destroying meteor details.

## Priority 5 — Metadata and Session Management

- [ ] Improve JSON sidecar completeness.
- [ ] Record actual sensor timestamps.
- [ ] Record actual exposure and ISO values when available.
- [ ] Record capture sequence numbers.
- [ ] Record image dimensions.
- [ ] Record capture intervals.
- [ ] Record save failures.
- [ ] Record dropped frames where measurable.
- [ ] Improve session history.
- [ ] Add session export.
- [ ] Improve storage monitoring.
- [ ] Ensure metadata writing never blocks capture acquisition.

## Priority 6 — Memory and Thermal Stability

- [ ] Conduct prolonged meteor capture tests.
- [ ] Monitor memory during acquisition.
- [ ] Detect memory leaks.
- [ ] Monitor CPU and camera processing load.
- [ ] Monitor device temperature.
- [ ] Test thermal throttling.
- [ ] Improve recovery after camera failures.
- [ ] Test background and foreground transitions.
- [ ] Test low-storage conditions.
- [ ] Ensure all acquired image buffers are released.

## Priority 7 — Camera Interface

- [ ] Improve preview stability.
- [ ] Improve camera switching controls.
- [ ] Improve shooting status indicators.
- [ ] Display actual capture FPS.
- [ ] Display elapsed capture time.
- [ ] Display total saved frames.
- [ ] Display missed frames only when measurable.
- [ ] Improve advanced camera controls.
- [ ] Improve gallery access.
- [ ] Improve session history interface.
- [ ] Add clear explanations for unsupported controls.

## Priority 8 — Future Features

These are future development ideas, not currently completed capabilities.

- [ ] Automatic meteor detection.
- [ ] Meteor trail identification.
- [ ] Meteor image classification.
- [ ] Automatic meteor cropping.
- [ ] Meteor event timeline.
- [ ] Star and sky tracking.
- [ ] Computational stacking.
- [ ] Image alignment.
- [ ] Noise reduction.
- [ ] Meteor event statistics.
- [ ] Session performance reports.
- [ ] External professional camera support.
- [ ] Dedicated astrophotography hardware integration.

---

## Testing Checklist

Before every major release:

- [ ] Unit tests pass.
- [ ] Debug build succeeds.
- [ ] APK installs successfully.
- [ ] App launches without crashing.
- [ ] Camera 0 preview verified.
- [ ] Camera 2 preview verified.
- [ ] Camera switching verified.
- [ ] Single capture verified.
- [ ] Burst capture verified.
- [ ] Interval capture verified.
- [ ] Pause/resume verified.
- [ ] Stop/drain verified.
- [ ] Meteor capture verified.
- [ ] JPEG and JSON sidecars verified.
- [ ] Prolonged capture tested.
- [ ] Memory and thermal behavior inspected.

## Release Policy

A feature must not be marked complete until it has been implemented and tested.

Skipped tests must be reported as skipped. Device limitations must be documented rather than hidden.

**Primary development objective: maximize the number of genuine meteor photographs captured without compromising image quality or reliability.**
