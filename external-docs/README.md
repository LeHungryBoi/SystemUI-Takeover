# External API Reference Library

This directory is the project's curated index of upstream Android/AOSP/Xposed references. It is **not** a copy of upstream documentation.

## How agents must use this directory

1. Read [API_CATALOG.md](./API_CATALOG.md) before implementing or changing Android framework, WindowManager, SystemUI, task-transition, input, notification, or Quick Settings integration.
2. Treat Android SDK reference pages as public contracts. Treat AOSP framework/SystemUI source as implementation evidence, not a stable API.
3. Before relying on hidden APIs or hooks, inspect the source for the target API level and record the exact Android release/API level, class/method signature, permission/UID assumptions, and OEM deviations in the relevant project doc.
4. Do not infer that LSPosed execution grants permissions. Verify Binder calling identity and the service-side permission checks.
5. Prefer links to upstream sources over vendoring entire upstream files. Upstream source is versioned independently and may be copyrighted; this repository records links, findings, and project-specific conclusions.
6. If a link moves or the API changes, update the catalog and the affected implementation notes. Do not silently treat an old source snapshot as current.

## Project baseline

- Current project build baseline documented in `ARCHITECTURE.md`: compile/target SDK 36, min SDK 35.
- Intended runtime research coverage: Android 16 / API 36 and Android 17 / API 37.
- Runtime model: LSPosed/Xposed hooks in `system_server`, app-process Compose UI, Binder/AIDL bridge, and app-owned overlay/window surfaces.

## Existing project-specific research

- [Android 16/17 Notification Shade & Quick Settings API notes](../docs/ANDROID_16_17_NOTIFICATION_SHADE_QS_API.md)
- [Notification Shade & Quick Settings design contract](../docs/NOTIFICATION_SHADE_DESIGN.md)
- [Backend and AIDL contracts](../docs/backend_api.md)
- [System architecture](../ARCHITECTURE.md)

## Scope

This is a living reference index, not a guarantee that every listed API is available to an ordinary application. Each entry is labelled by contract type and must be checked against the target build before implementation.
