# Phase 2 Camera Performance Verification — SM-A356E

## Device run

- Device: Samsung Galaxy A35 5G, `SM-A356E`
- Android: 17 / API 37
- Build: `CP2A.260605.016.A356EXXUBEZJ2`
- App build: `assembleDebug` succeeded and the APK was installed on the physical device.
- Camera IDs 0, 1, 2 and 3 were enumerated and each opened a `1920×1080` live preview. Switching between IDs 0, 1, 2 and 3 was exercised without an app crash.
- The ID 0 stream panel reported 21 JPEG sizes and 22 `YUV_420_888` sizes. It lists all sizes from Camera2 stream configuration metadata.
- ID 0 advertised autofocus modes OFF/fixed (0), AUTO (1), CONTINUOUS_VIDEO (3) and CONTINUOUS_PICTURE (4). AUTO selection was exercised and stored in capture metadata.
- AE lock was available and exercised; the resulting still reported `aeState=3` (LOCKED).
- ID 0 advertised burst capture. A five-frame `captureBurst` completed and produced five JPEGs and five matching JSON sidecars.
- ID 2 was separately opened and captured. The ID 0 / ID 2 comparison displayed each latest saved image and its capture metadata.
- No manual ISO or shutter control was offered; the A35 Camera2 contract does not advertise `MANUAL_SENSOR`. Captures used AE, and recorded sensor values are capture results only. No synthetic long exposure, RAW capture or image stacking was used.

## On-device metadata samples

All listed captures were made with condition label `Unspecified`; no daylight or low-light classification is claimed.

| Camera | Capture | ISO | `SENSOR_EXPOSURE_TIME` | AF mode/state | AE state |
| --- | --- | ---: | ---: | --- | --- |
| ID 0 | Single JPEG | 1024 | 120 ms | 4 / 2 | 2 (converged) |
| ID 0 | Burst frame 1 | 995 | 120 ms | 4 / 2 | 2 (converged) |
| ID 0 | Burst frames 2–5 | 995 each | 120 ms each | 4 / 2 | 2 (converged) |
| ID 0 | Single JPEG after selecting AF AUTO and enabling AE lock | 1001 | 110 ms | 1 / 0 | 3 (locked) |
| ID 0 | Single JPEG at +1.9 EV compensation (step 19) | 1989 | 120 ms | 4 / 2 | 2 (converged) |
| ID 2 | Single JPEG | 992 | 120 ms | 0 / 0 | 2 (converged) |

The phone’s earlier static Camera2 report gives ID 0 a `SENSOR_INFO_EXPOSURE_TIME_RANGE` upper value of 100 ms, while these AE capture results report 110–120 ms. These are observed result values from this firmware; they do not enable manual requests because `MANUAL_SENSOR` and the manual exposure request key are absent.

## Saved output

The phone stores each photograph and same-basename JSON sidecar together in `Documents/GeminidTests`, due to Android 17 scoped-storage restrictions for JSON in `Pictures`. Sidecars contain camera ID, ISO, exposure time in ns and ms, AE compensation step, AF mode/state, AE state, sensor timestamp, operator condition label and save time.

## Lighting test status

The physical-device run was made in the ambient scene present during testing. Lighting was not independently measured, and the operator label remained `Unspecified`; therefore separate daylight and low-light comparisons remain to be run by selecting those labels under the corresponding real conditions. The label is metadata only and Geminid does not claim to detect illuminance.
