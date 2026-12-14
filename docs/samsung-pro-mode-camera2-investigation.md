# Samsung Pro Mode vs standard Camera2

## Device and method

- Device reported by Android: Samsung SM-A356E (Galaxy A35 5G)
- Android: 17, API 37
- Build: `CP2A.260605.016.A356EXXUBEZJ2`
- Camera tested: ID `0`, rear main candidate
- Method: Android `CameraManager` characteristics, standard capture request key list, Camera2 extensions metadata, independent single-frame request probes, and converged auto-exposure requests. No frame stacking or synthetic long exposures were used.
- Full device output: [`camera-report-sm-a356e.json`](camera-report-sm-a356e.json)

## Findings

| Item | Rear main camera (ID 0) |
| --- | --- |
| Hardware level | LIMITED |
| Available capabilities | `CONSTRAINED_HIGH_SPEED_VIDEO`, `BACKWARD_COMPATIBLE`, `BURST_CAPTURE`, `STREAM_USE_CASE` |
| `MANUAL_SENSOR` | Not advertised |
| `RAW` | Not advertised |
| `SENSOR_INFO_EXPOSURE_TIME_RANGE` | 30,000 ns–100,000,000 ns (30 μs–100 ms) |
| `SENSOR_INFO_MAX_FRAME_DURATION` | 142.857 ms |
| Standard manual exposure request key | `android.sensor.exposureTime` absent |
| Standard manual ISO request key | `android.sensor.sensitivity` absent |
| Standard AE compensation | −3.00 to +2.00 EV, 0.100 EV/step |
| Manual white balance | Not advertised by the manual post-processing/AWB-off checks |
| Camera2 extensions | FACE_RETOUCH and BOKEH; neither reports manual sensor exposure or ISO request keys |

The request-key list includes `android.control.aeExposureCompensation`, but does not include the two sensor request keys needed to directly request shutter time and ISO. Consequently, none of the six direct sensor exposure requests (100 ms, 500 ms, 1 s, 2 s, 5 s, 10 s) was submitted: each is marked **SKIPPED** because `MANUAL_SENSOR` and the required request keys are unavailable. In particular, the phone was not asked to perform a request the advertised Camera2 contract says it cannot perform.

## Auto-exposure compensation probe

The app set AE on, issued repeated requests until Camera2 reported AE converged, and read the actual `CaptureResult` fields. The device echoed each requested compensation step. Results in this test scene were:

| Requested EV | Applied step | AE state | `SENSOR_EXPOSURE_TIME` | `SENSOR_SENSITIVITY` |
| ---: | ---: | --- | ---: | ---: |
| 0.0 EV | 0 | CONVERGED | 120 ms | ISO 2052 |
| −3.0 EV | −30 | CONVERGED | 120 ms | ISO 2677 |
| +2.0 EV | +20 | CONVERGED | 120 ms | ISO 2677 |

These observations confirm that AE compensation requests are accepted and the result metadata reports their applied steps. They do **not** show a clean monotonic shutter/ISO response across the endpoints in this run, so they are not evidence that compensation gives a third-party app manual shutter control. The reported 120 ms AE result also exceeds the characteristic’s advertised 100 ms upper bound. That mismatch is recorded as observed HAL metadata; it does not create a requestable 120 ms manual exposure range because the manual sensor request capability and keys are absent.

## Why Samsung Pro Mode differs

The supplied stock-app observations are 10 s maximum shutter and 2500 K–10000 K white balance. On this same device, standard Camera2 reports a 100 ms exposure upper range, no `MANUAL_SENSOR`, no `android.sensor.exposureTime` or `android.sensor.sensitivity` request keys, and no manual white-balance support from the standard AWB/manual post-processing metadata. The extension request-key lists also omit those sensor controls.

This establishes a difference between Samsung’s bundled Pro Mode and the standard third-party Camera2 contract on this handset. The exact internal Samsung implementation cannot be established from public Camera2 metadata alone; it may use Samsung-specific or privileged camera controls. Third-party apps can use the standard AE compensation range and the advertised extensions, but cannot assume they can submit Samsung Pro Mode’s 10-second shutter or Kelvin white-balance settings. The stock Pro Mode’s `+2.0 EV` meter display is an exposure-meter reading; it is not a `SENSOR_EXPOSURE_TIME` result and does not prove that standard Camera2 can request 10 seconds.

**Conclusion:** Samsung Pro Mode’s 10 s and Kelvin controls are not accessible through the standard Camera2 contract advertised to this app on SM-A356E. Geminid reports this limitation directly and does not synthesize long exposures by combining frames.
