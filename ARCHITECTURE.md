# Architecture

CuM is a small LSPosed/Xposed module with a companion Android app.

## Runtime split

- App process: MainActivity requests overlay permission and starts FloatingControlService. The service owns the floating button and its one-item control panel.
- Shared configuration: GestureConfigStore stores intercept_system_gesture in device-protected app storage. It makes the config file readable by system_server; the hook reads it only when a new touch stream begins.
- System process: MainHook loads only in package android. InputFilterInstaller hooks InputManagerService.filterInputEvent, activates the native InputFilter path, and registers a pass-through IInputFilter only when no other filter is present.
- Gesture logic: BottomSwipeRecognizer consumes touch streams that start within 84 dp of the bottom edge. A predominantly upward movement of at least 72 dp opens the dummy screen once.
- Prototype destination: DummyRecentActivity displays static sample cards. It does not query, launch, or manage real recent tasks.

## Build and runtime requirements

- Android 15+ (minSdk 35), compile/target SDK 36.
- Xposed-compatible framework with API 82+, with CuM enabled in the android / System Framework scope.
- Grant the app permission to display over other apps, then start the floating button.
- Enable Intercept system gesture in the floating control panel to consume bottom-edge touch streams and open the dummy Recents screen.

## EdgeX reference

The InputFilter activation and pass-through proxy follow the implementation in references/EdgeX/app/src/main/java/com/fan/edgex/hook/MainHook.kt. EdgeX is GPL-3.0; the reused bootstrap is identified in source comments and the project license is preserved.
