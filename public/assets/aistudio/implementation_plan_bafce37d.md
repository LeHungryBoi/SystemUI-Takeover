# Takeover (EdgeX-Based Gesture Launcher)

Migrate EdgeX's full Xposed gesture engine and Jetpack Compose configuration suite into the root application under `com.wide.takeover`, and introduce a full-screen red "Takeover" dummy Activity as a first-class gesture action pre-bound to the bottom swipe-up gesture.

## User Review & Critical Decisions

> [!IMPORTANT]
> All core architectural and UX choices from the clarification phase are locked in below. Review and approve to begin the full migration and implementation.

- **Codebase Migration Scope**: Migrate EdgeX's complete multi-zone gesture interception system, action dispatcher, and Jetpack Compose settings UI into the root application, replacing the minimal CuM prototype.
- **Takeover UI Presentation**: Implement the dummy destination as a full-screen, edge-to-edge Jetpack Compose Activity (`DummyTakeoverActivity`) so you can freely replace its contents with any custom UI later.
- **Package & Module Identity**: Re-namespace the application and Xposed module to `com.wide.takeover` (updating Xposed entry points, AIDL services, cross-process config paths, and broadcast actions to avoid colliding with an upstream EdgeX install).
- **Default Gesture Binding**: Add the "Takeover" action to EdgeX's unified action picker across gestures, hardware keys, Pie menu, custom panels, and multi-actions, and pre-bind the bottom full-edge swipe-up gesture to launch it out of the box.

---

## 1. Overview & Core Concept

- **What It Does**: Provides EdgeX's complete system-level input interception (all 16 edge zones, swipe/tap/long-press/sub-gesture/pie triggers, hardware keys, panels, and multi-action flows) inside `system_server`, paired with a dedicated full-screen Compose "Takeover" screen that can be summoned instantaneously from anywhere in Android.
- **Target Audience / Persona**: Power users and developers who want EdgeX's reliable low-level gesture recognition as the trigger layer for their own custom interactive UI.
- **Key Value**: Eliminates boilerplate Xposed input hooking and gesture tuning while giving you an isolated, full-screen Compose destination ready for rapid custom UI development.

---

## 2. User Experience & Visual Design

- **Key User Flows**:
  1. **Out-of-the-Box Trigger**: After enabling the module in LSPosed (System Framework / `android` scope) and rebooting, the bottom swipe-up gesture is already active and bound to **Takeover**. Swiping up from the bottom edge launches the full-screen red Takeover screen immediately over any foreground app or launcher.
  2. **Customization in EdgeX UI**: Opening **Takeover** launches the full EdgeX Compose dashboard (Home, Gestures visual editor & zone list, Pie, Custom Panels, Side Bars, Keys, Multi-Actions, Theme). Tapping any gesture slot opens the Action Selection Sheet where **Takeover** appears with its own icon and label (localized in English and Simplified Chinese).
  3. **Interacting with the Dummy Takeover Screen**: The triggered screen fills the display edge-to-edge in bold crimson, displays a crisp `"TAKEOVER"` display headline and helper caption, and offers a tactile **Dismiss** action (plus standard system Back dismissal) and a shortcut into gesture settings.
- **Visual Identity & Theme**:
  - *Aesthetic Direction*: EdgeX's crisp Material 3 surface system for configuration screens, contrasted with an unmistakable, high-contrast crimson takeover canvas for the summoned dummy UI.
  - *Color Palette & Mood*:
    - **Configuration App**: Dynamic EdgeX theme engine (`bg`, `surface`, `surface1`, `accent`, `onSurface`) with light/dark mode and user-selectable accent presets.
    - **Dummy Takeover Screen**: Full-bleed deep-to-vibrant crimson radial/linear gradient (`#B71C1C` → `#E53935`), crisp white display typography (`#FFFFFF`), translucent pill surface (`#FFFFFF` at 16% alpha) for controls, and dark-icon/light-icon edge-to-edge bar handling.
  - *Typography & Hierarchy*: Heavy display title (`TAKEOVER`) paired with monospace/clean status metadata and accessible 48dp+ touch targets.
- **Interactive Feedback & Motion**:
  - Inherits EdgeX's configurable haptic feedback (`EFFECT_CLICK`, `TICK`, etc.) on gesture trigger.
  - Smooth fade/scale entrance and clean single-task transition without polluting Android Recents (`excludeFromRecents="true"`).

---

## 3. Key Product Decisions & Trade-Offs

- **Decision 1: Full-Screen Compose Activity vs. System Overlay Window**
  - *Chosen Approach*: Launch a dedicated single-task Compose Activity from `system_server` (relying on EdgeX's existing 1×1 transparent WMS window anchor to satisfy Android 15+ background launch rules).
  - *Why*: Gives full Jetpack Compose lifecycle, state management, keyboard/IME support, and Material 3 tooling so you can build arbitrary custom UIs later without fighting `WindowManager` focus/input flags.
  - *Alternatives Considered*: A `WindowManager` overlay inside `system_server` avoids task switching but cannot easily host modern Jetpack Compose or complex third-party UI libraries inside the system process.
- **Decision 2: Re-namespacing to `com.wide.takeover` & Isolated Snapshot Path**
  - *Chosen Approach*: Refactor the migrated EdgeX codebase package and `applicationId` to `com.wide.takeover` and store its system snapshot under an isolated `/data/system/takeover/` directory.
  - *Why*: Ensures `MainHook.isCalledByUs()` stack filtering, AIDL services, broadcasts, and config files never conflict if upstream EdgeX is installed on the same device.
  - *Alternatives Considered*: Keeping `com.fan.edgex` would cause package collisions and break custom identity requirements.
- **Decision 3: Pre-Seeding Bottom Swipe-Up on First Launch**
  - *Chosen Approach*: Seed `gestures_enabled = true`, `zone_enabled_bottom = true`, and `bottom_swipe_up = dummy_takeover` once via a one-time bootstrap flag when preferences are initialized.
  - *Why*: Guarantees immediate testability on first boot without overwriting user edits if the user later disables or rebinds the bottom edge.
  - *Alternatives Considered*: Leaving gestures off by default requires extra setup taps before verifying the hook works.

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

- **Architecture & Component Diagram**:

```text
┌─────────────────────────────────────────────────────────────────────────┐
│                     App Process (com.wide.takeover)                     │
│                                                                         │
│  ┌───────────────────────┐     ┌─────────────────────────────────────┐  │
│  │ EdgeX Compose UI      │     │ DummyTakeoverActivity (Compose)     │  │
│  │ (Gestures, Panels,    │     │ - Full-screen crimson takeover UI   │  │
│  │  ActionPicker, Theme) │     │ - SingleTask, excluded from Recents │  │
│  └──────────┬────────────┘     └──────────────────▲──────────────────┘  │
│             │ writes prefs &                      │                     │
│             │ broadcasts delta                    │ startActivity       │
│  ┌──────────▼────────────┐                        │ (NEW_TASK)          │
│  │ ConfigStore &         │                        │                     │
│  │ HookConfigSnapshot    │                        │                     │
│  │ (DE storage + sys dir)│                        │                     │
│  └──────────┬────────────┘                        │                     │
└─────────────┼─────────────────────────────────────┼─────────────────────┘
              │ Broadcasts &                        │
              │ readable properties file            │
┌─────────────▼─────────────────────────────────────┼─────────────────────┐
│                 system_server Process (Xposed Hook)                     │
│                                                   │                     │
│  ┌───────────────────────┐     ┌──────────────────┴──────────────────┐  │
│  │ MainHook              │────▶│ GestureManager &                    │  │
│  │ (InputManagerService  │     │ EdgeGestureDetector                 │  │
│  │  filterInputEvent &   │     │ (16 edge zones, swipes, taps, pie)  │  │
│  │  WMS window anchor)   │     └──────────────────┬──────────────────┘  │
│  └───────────────────────┘                        │                     │
│                                                   ▼                     │
│                                ┌─────────────────────────────────────┐  │
│                                │ GestureActionDispatcher             │  │
│                                │ - System actions, panels, shortcuts │  │
│                                │ - "dummy_takeover" -> launches      │  │
│                                │   DummyTakeoverActivity             │  │
│                                └─────────────────────────────────────┘  │
└─────────────────────────────────────────────────────────────────────────┘
```

- **Data Model & State**:
  - **Action Identifier**: Constant `DUMMY_TAKEOVER_ACTION = "dummy_takeover"` registered in `AppConfig`, `ActionSelectionSheet`, `ActionSelectionActivity` (icon/label resolvers), and `ActionVisibilityPolicy` (visible in all scopes).
  - **Cross-Process Sync**: Preferences written in the Compose UI persist to `SharedPreferences` and atomically flush to device-protected storage and broadcast incremental diffs to `HookConfigRepository` in `system_server`.
  - **First-Run Bootstrap**: A guarded one-time initializer writes the default `bottom` edge `swipe_up` → `dummy_takeover` binding and enables global gestures before the initial snapshot broadcast.
- **Interactive Component & State Mapping**:
  - **Action Selection Sheet**: Displays "Takeover" / "红色接管界面 (Dummy)" with a dedicated vector icon; selecting it commits the action code + localized label and immediately notifies `system_server`.
  - **Gesture Dispatcher**: Matches `action == AppConfig.DUMMY_TAKEOVER_ACTION`, triggers configured haptic feedback, and launches `DummyTakeoverActivity` via explicit `ComponentName` with `FLAG_ACTIVITY_NEW_TASK` and `FLAG_ACTIVITY_SINGLE_TOP`.
  - **DummyTakeoverActivity**: Renders the full-bleed crimson Compose UI; handles Back press and Dismiss button to close cleanly, or opens `MainActivity` if the user taps the settings shortcut.
  - **Documentation Maintenance**: Update `ARCHITECTURE.md` and `/docs/` contracts at completion to reflect the migrated `com.wide.takeover` EdgeX architecture without altering `README.md`.
