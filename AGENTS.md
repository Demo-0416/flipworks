# Flipworks

An original VR incremental bottle-flipping game for PICO (Spatial SDK 6.3.4). The player flips
bottles on a workshop table, buys tiers, bots and skills, casts abilities and goes public. It runs
as one Full Space Stage. `README.md` has the player-facing design and the debug command list.

## Checks

- **Gate:** `./gradlew check` runs the unit tests and Android lint. It must end with
  `BUILD SUCCESSFUL`. Fix the code, never the expectations, when it fails.
- **App:** `./gradlew :app:assembleDebug`, then install with `adb install -r -g` so the
  hand-tracking permission is granted.
- **Drive it:** the debug build accepts `adb shell am broadcast -a dev.flipworks.DEBUG --es cmd
  "'<command>'"`; every result is logged under the `Flipworks` tag with a state summary.
  `AUTO` and `TIMESCALE` play long sessions unattended.
- **See it:** pico-cli screenshots and `pico-cli emulator input tap|drag --source eye_hand` on the
  emulator. The `controller` source does not reach the table's pointer handler.

## Layout

- `sim`: the game itself, pure Kotlin with no Android or SDK types: motion, table, catalog,
  rules, ledger (save format), `Workshop` (the update loop and shop) and `Autoplayer`. Unit
  tested, including a balance test that plays whole runs.
- `render`: GPU resources (`Gpu`, `Assets`), runtime-generated textures, the room and the
  table view. Everything that moves on the table is drawn by two meshes: the solid figures as
  copies in one skinned `Rig`, the effects as quads in one dynamic `Quads` mesh.
- `audio`: sound effects and the music loop, synthesized at startup.
- `game`: `GameSession` ties the sim to rendering, tracking, pointer input, panels, saving and
  the debug bridge. `UiModel` is the immutable snapshot the panels read: one part per panel,
  numbers pre-formatted and gauges rounded, so an unchanged part compares equal and its panel is
  skipped. The frame loop and the panels share the main thread, so keep it that way.
- `ui`: the attachment panels (HUD, shop, abilities, and the title/settings menu) and
  `GameStyle`, the game's own look they are all built from.
- `content`: the Stage composable.

## Rules

- **Full Space is deliberate.** The workshop room replaces the surroundings; the Stage style is
  set in the Manifest.
- **The sim stays pure.** Game rules live in `sim` and are tested there; rendering and input only
  read and poke it.
- **Panels use the game's own style.** Build them from `ui/GameStyle.kt` (wood frame, paper,
  chunky buttons, its color tokens) over SpatialUI `Text` and `PicoTheme` type roles; no Material,
  and no colors outside `GameStyle`. Custom clickable pieces carry `spatialHoverEffect` before
  `clickable`. Attachment panels set `Material.None` because each panel draws its own frame.
- **Screens:** the game opens on the title screen with the run frozen; `GameSession.screen`
  decides which panels show, and the table only takes input while playing.
- **Nothing stands between the player and the table.** The play panels and room props sit behind
  the far edge or off the table's ends, placed relative to the tabletop so a height change keeps
  them clear. Pulling panels toward the middle must not bring them over the table.
- **No art assets ship.** Meshes and textures are generated in code; keep it that way so the
  build stays self-contained. The launcher icon is the exception, regenerated from
  `design/icon-source/make_icon.py`.
- **Coordinates:** table space has its origin at the tabletop center, +Z toward the player.
  `GameSession.toTable`/`toScene` convert from the scene root; avoid `Entity.convertPositionTo`
  between an entity and its ancestor, which logs an SDK error on every call.
- **Renderer calls are the frame budget.** Every SDK call hops to the engine's schedule thread
  and waits there, so a frame's cost is mostly how many calls it makes, and the SDK only
  accepts them on the main thread. The table therefore makes two a frame: one pose for the `Rig`
  (each bottle, bot, cap or cork is a copy bound to its own joint) and one vertex upload for
  `Quads` (shadows, rings, particles, floating numbers). Add anything that moves as a kind of one
  of them, never as an entity, instance or extra mesh; size a kind for the most the table shows
  at once, since running out rebuilds the mesh. A raw mesh gets no defaults: give it normals,
  tangents and a white vertex color, or lit surfaces come out as dark glass. Anything facing the
  player faces a point that only moves when the player really does (the seat for panels, a
  trailing head for billboards), never the live head. The debug `STATE` line reports `fps`,
  per-frame `sim`, `view` and total `busy` time, `long` frames that missed a 90 Hz refresh and the
  `worst` one, and renderer `calls`, which should stay at 2 or fewer however busy the table is.
- **Comments state a durable why.** No history, TODOs or commented-out code.
- Commit only when asked.
