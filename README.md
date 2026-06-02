# Floating Stopwatch

An Android application that provides a persistent, floating stopwatch overlay that stays visible and continues running even when the main application is closed or swiped away from the recent apps history.

## Project Overview
The Floating Stopwatch is designed for users who need to track time while using other apps. It uses a foreground service running in a dedicated process to ensure the timer remains accurate and the UI remains responsive, regardless of the main app's state.

## Key Features
- **Floating UI**: A draggable timer that stays on top of other applications.
- **Interactive Gestures**:
    - **Single Tap**: Pause/Resume the stopwatch.
    - **Double Tap**: Reset the stopwatch to 00:00:00.
    - **Long Press**: Reveal the delete zone to close the overlay.
    - **Drag**: Move the timer anywhere on the screen.
- **Persistent Operation**: Runs in a separate process (`:overlay`) so it survives when the main app is swiped away.
- **State Recovery**: Automatically saves and restores the timer state (time, running status, and position) using `SharedPreferences`.
- **Auto-Restart**: Uses a `BroadcastReceiver` and `AlarmManager` to restart the service if it's killed by the system or after a device reboot.

## Project Structure

```text
app/src/main/java/com/nilesh/floatingstopwatch/
├── MainActivity.java      # Handles permission requests and starts the service.
├── OverlayService.java    # The core logic: handles the UI overlay, timer, and gestures.
├── Restarter.java         # A BroadcastReceiver that ensures service persistence.
```

## Flow of Execution

1. **Initialization (`MainActivity`)**:
    - The user opens the app and clicks "Start".
    - The app checks for `SYSTEM_ALERT_WINDOW` (Overlay) and `POST_NOTIFICATIONS` permissions.
    - Once granted, it starts `OverlayService` as a Foreground Service.

2. **Overlay Management (`OverlayService`)**:
    - The service creates a `TextView` and adds it to the `WindowManager`.
    - It loads any saved state from `SharedPreferences`.
    - A `Handler` updates the timer UI every 200ms.
    - A `WakeLock` is acquired to keep the CPU active for accurate timing.

3. **User Interaction**:
    - `GestureDetector` handles taps and long presses.
    - `OnTouchListener` handles dragging the view.
    - If the user drags the timer onto the "X" zone at the bottom, the service stops intentionally and clears saved state.

4. **Persistence & Resilience**:
    - **Separate Process**: Defined in `AndroidManifest.xml` with `android:process=":overlay"`, isolating the service from the main activity's lifecycle.
    - **Task Removal**: When the main app is swiped away, `onTaskRemoved` in the service schedules an immediate restart via the `Restarter` receiver.
    - **Boot Recovery**: The `Restarter` listens for `BOOT_COMPLETED` to launch the stopwatch automatically if it was previously running.

## Permissions Required
- `SYSTEM_ALERT_WINDOW`: To display the floating timer over other apps.
- `FOREGROUND_SERVICE`: To run the timer in the background.
- `WAKE_LOCK`: To prevent the CPU from sleeping and ensure timing accuracy.
- `POST_NOTIFICATIONS`: To show the mandatory foreground service notification (Android 13+).
- `RECEIVE_BOOT_COMPLETED`: To restart the stopwatch after a device reboot.
