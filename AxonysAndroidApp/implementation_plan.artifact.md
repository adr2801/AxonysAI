# Implementation Plan - Fixing Proactive Intelligence & Context Collection

This plan addresses several bugs and lacunae identified in `AnticipationEngine.kt` and `AnticipationWorker.kt`, focusing on correct context collection and resource management.

## Proposed Changes

### [Android App]

#### [MODIFY] [AnticipationEngine.kt](file:///home/adr28/AndroidStudioProjects/AxonysAI/AxonysAndroidApp/app/src/main/java/com/axonys/ai/AnticipationEngine.kt)
- **Fix dead code / empty block**: Implement a proactive action when `consecutiveAnticipations >= 3`. We will trigger an immediate notification check to see if there's something relevant to show the user when the model is very confident.
- **Clarify features**: Introduce a constant for the light level feature index (19) to improve readability.
- **Improve logging**: Add logs for stealth mode activation.

#### [MODIFY] [AnticipationWorker.kt](file:///home/adr28/AndroidStudioProjects/AxonysAI/AxonysAndroidApp/app/src/main/java/com/axonys/ai/AnticipationWorker.kt)
- **Fix context collection**: Integrate `LocationServices` to fetch the real current location and pass it to `collector.collect()`.
- **Fix settings collection**: Fetch user settings (home/work location, last action success, etc.) from `PrefsManager` and pass them to `collector.collect()`.
- **Prevent sensor leaks**: Ensure `collector.unregister()` is called in a `finally` block to release sensor listeners after the worker finishes.
- **Optimize model loading**: Move `AxonysMlpInference` and `AxonysContextCollector` instances to be initialized inside `doWork` or use a shared instance if appropriate, but primarily ensure `unregister()` is called.

#### [MODIFY] [AxonysContextCollector.kt](file:///home/adr28/AndroidStudioProjects/AxonysAI/AxonysAndroidApp/app/src/main/java/com/axonys/ai/AxonysContextCollector.kt)
- **Add constants**: Define constants for feature indices (e.g., `FEATURE_LIGHT_LEVEL = 19`) to avoid magic numbers in other files.

## Verification Plan

### Automated Tests
- Since I cannot run full UI tests easily without a device, I will focus on unit tests if they exist.
- Run `./gradlew :app:assembleDebug` to ensure compilation.

### Manual Verification
- Verify logs in `logcat` to see if `AnticipationWorker` now collects real data (not 0,0).
- Check if `AxonysIsland` correctly reflects the `isStealth` state when light levels change (if testing on device is possible).
