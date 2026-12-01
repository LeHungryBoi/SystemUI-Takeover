# Launcher layout and edit-mode design contract

This document defines the target interaction contract for the Takeover launcher. The repository architecture describes what is currently implemented; this document describes the behavior new launcher work must preserve and converge on.

## Ownership and layering

- `TakeoverHomeActivity` owns the workspace, edit mode, app drawer, folders, page management, and the launcher wallpaper surface.
- The app-owned multi-page wallpaper remains the fixed bottom layer. Launcher controls, icons, pages, folders, and the edit drawer are foreground content.
- The launcher must not request or render Android's system wallpaper.
- Wallpaper media and wallpaper effects remain owned by the wallpaper engine. Launcher layout backups store placements and page mappings, never wallpaper bitmaps or effects.

## Normal workspace

- A page is a grid of explicit cells. Each app or folder has a stable identity and an `x,y` cell coordinate; visual order must not be inferred from insertion order.
- Grid dimensions are user-configurable. The grid snaps to distinct cells; no free-floating icon positions.
- The dock is an independent row and is not part of page coordinates.
- Tapping a folder opens it as an overlay. Opening a folder does not reorder its contents.
- The default folder presentation is a manually arranged grid. It never auto-sorts apps. A conventional launcher-style folder is an optional presentation, not the default.
- Folder cells also use explicit `x,y` coordinates. The data model must support empty cells and a folder grid whose width and height can grow independently.
- Back closes an open folder before leaving the launcher. Tapping the empty area outside a folder also closes it.
- App identity is the package name. Labels are only a fallback for imported legacy layouts.

## Entering edit mode

Edit mode is toggled by either:
- Pinching inward or outward on an unoccupied launcher area.
- Long-pressing an unoccupied launcher area.

The two gestures are alternative entry/exit controls for the same edit state. They must not require a long press on an app icon. Entering edit mode must have an unmistakable visual indicator (for example, an EDIT MODE status chip, a luminous grid, and visible page outlines). Tapping an app or folder while editing must not accidentally launch it.

## Edit-mode composition

Follow the supplied launcher screenshot's spatial hierarchy:

1. The workspace preview occupies the upper area. Pages scale down and move slightly upward so several pages can be seen together; the current page is emphasized and adjacent pages remain partially visible.
2. The app drawer occupies the remaining lower area. It is a live, scrollable source of installed apps, not a modal step that requires exiting edit mode.
3. A grab handle at the top edge of the drawer adjusts the workspace/drawer split. A narrow, thumb-width vertical rail along the side provides the same continuous height control. Both controls drive one split value, so they cannot become inconsistent.
4. The drawer exposes app labels and icons. A tap selects an app for placement; tapping an empty workspace cell places the selected app. Dragging an app from the drawer places it directly at the hovered page/cell. Drag starts immediately from the icon in edit mode—no long-press delay and no separate “hold to pin” gesture.
5. Drag targets show the exact snap cell and the page being targeted. Dropping onto an occupied app cell swaps or places into a clearly indicated valid target; it must never silently overwrite an app.
6. Page navigation is available in the preview area. Edit mode includes explicit Add Page, Remove Page, and Set as Home controls, each with both an icon and a text label. The active home page has a distinct marker.
7. The wallpaper module entry point moves into edit mode and is presented as an icon plus a descriptive text label. Any other edit-mode action follows the same icon-and-text rule; icons alone are not sufficient.

The split position is stored as a normalized fraction of the available vertical area, not a fixed pixel offset. The drawer must remain usable at both extremes and enforce a minimum touchable height for each region.

## Editing and saving

All layout edits are a draft until explicitly confirmed.

- Moving, pinning, unpinning, creating folders, changing folder cells, resizing folders, adding/removing pages, changing the home page, and changing grid dimensions update the edit draft only.
- Exiting edit mode runs layout validation and opens a save decision. It must not silently save.
- The dialog reports unsafe changes with specific reasons (for example: duplicate app assignment, overlapping coordinates, a deleted page that still contains items, invalid folder dimensions, or an invalid home-page index).
- Invalid layouts cannot be confirmed. Safe but destructive changes require a clear warning.
- The primary action is an explicitly labelled **Confirm and Save** button. The other action discards the draft and restores the last committed layout. A separate “keep editing” action returns to edit mode.
- The system Back action follows the same save/discard decision. It must not bypass validation.

## Folder resizing interaction

- In edit mode, a folder shows a draggable resize handle at its lower-right corner.
- Dragging the handle reveals one or more faint rows/columns of preview cells beyond the current boundary.
- Moving the pointer toward the next cell previews the larger grid. Moving back inside the existing boundary retracts the preview.
- Releasing commits the new dimensions. Empty preview cells remain real addressable cells for future placement.
- Folder resize is constrained by the available workspace and configurable grid limits. It cannot overlap another item or create negative coordinates.

## Pages and wallpaper mapping

- Launcher page count is user-managed and is independent of the wallpaper engine's page count.
- Every launcher page has its own cell grid and can be added, removed, and selected as the home page.
- Each launcher page carries an explicit wallpaper-page mapping. By default, new pages map to the nearest valid wallpaper page; users can later expose a per-page mapping control without coupling launcher page creation to wallpaper page creation.
- Removing the home page selects a remaining page deterministically and updates the saved home-page index.
- Keep the existing maximum page limit unless a separate product decision changes it.

## Backup format and migration

- `LauncherLayoutBackup` remains the single versioned JSON codec and persistence format.
- The next schema version stores page grid dimensions, page item coordinates, folder grid dimensions, folder child coordinates, dock order, home page, and per-page wallpaper mapping.
- Decode the existing schema by assigning legacy ordered entries to row-major coordinates using the stored column count. Do not reorder entries during migration.
- Export/import resolve apps by package name first and label aliases second. Missing apps are skipped and reported.
- Validate coordinate uniqueness, bounds, folder occupancy, and package uniqueness before a restored layout can replace the active layout.
- Export/import continue to use Android's document picker. Do not create a second preset format or special-case the screenshot layout in runtime code.

## Existing personal preset

- The personal layout remains isolated at `app/src/debug/assets/launcher-personal-layout.json`.
- The debug-only “Load my desktop preset” action uses the same versioned restore codec as normal imports.
- Removing the debug asset and its developer-only loader must not affect normal backup support.

## Non-goals and boundaries

- App widgets are not part of this layout contract; widget hosting requires a separate widget-host design.
- Do not import or vendor an entire launcher just to copy its UI. If a reference implementation is later needed, vendor its source directly inside this repository under `reference/`; do not add it as a Git submodule.
- Preserve the fixed wallpaper layer and existing icon-bound reporting used by app-window transitions.
