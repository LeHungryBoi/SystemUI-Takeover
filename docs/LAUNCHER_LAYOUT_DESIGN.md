# Launcher layout — design contract

Keep this document concise. Update it when launcher behavior changes.

## Ownership
- `TakeoverHomeActivity` owns the launcher workspace and its wallpaper surface.
- The app-owned multi-page wallpaper stays behind all workspace content.
- Workspace page count follows the wallpaper configuration; the saved home-page index selects the default page.
- Launcher backups store placement, not wallpaper media or wallpaper effects; those remain owned by the wallpaper engine.

## Workspace layout
- Pages render an ordered 3–6-column grid (six by default): app, folder, or reserved empty cell.
- Folders contain ordered app entries and open as an overlay.
- Dock entries are independent of page entries.
- Keep the workspace free of a top search/settings bar; search, settings, and backup live in the app drawer.
- Tapping a page indicator sets that page as Home.
- App identity is the package name; label matching is a fallback for imported layouts.

## Backup and restore
- `LauncherLayoutBackup` is the single versioned JSON codec and persistence format.
- Backups contain page count, home page, ordered page items, folder children, empty slots, and ordered dock apps/folders.
- Export/import use Android's document picker. Restore resolves installed packages, skips missing apps, and reports the missing count.
- Do not create a second preset format or special-case the screenshot layout in launcher runtime code.

## Temporary personal preset
- The personal layout is isolated at `app/src/debug/assets/launcher-personal-layout.json`.
- The `Developer tools → Load my desktop preset` action exists only in debug builds and calls the same restore codec as normal imports.
- Remove the debug asset and its developer-only loader entry to remove the personal setup without changing normal backup support.

## Edge overreach and fit-page motion
- Only pager-unconsumed horizontal movement pulls a wallpaper edge; max pull distance is 55% of viewport width.
- Partial return reduces the pull normally. Crossing the pull origin leaves a residual for fast snap-back while page movement continues; ordinary release uses the slower 350 ms return.
- Fit-style pages keep their small edge slip. Motion-blur sampling includes that visual displacement so the slight judder remains visible instead of being optimized away.

## Current boundary
- App widgets are not hosted by the current workspace. The backup format currently restores app icons, folders, empty cells, and dock apps/folders; widgets such as the weather card still require widget-host support.
