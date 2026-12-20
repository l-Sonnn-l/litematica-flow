# Litematica Flow

**Author:** Son_n_n  
**Target:** Minecraft **26.3** (Fabric) + [Litematica](https://github.com/sakura-ryoko/litematica) (`26.3-0.29.x`) & MaLiLib (`26.3-0.30.x`)

A client-side companion mod for Litematica focused on lossless performance optimization for large schematics, multi-overworld server support, safe cleanup mining, a compact layer material HUD, and Voxy LOD integration.

## Features

- **Lossless Large-Schematic Optimization**
  - Smooth frame-budgeted chunk rebuilding (`Smooth Frame-Budgeted Loading`) to eliminate multi-second freezes when loading huge schematics — with **zero visual or render-distance loss**.
  - Automatic GPU/VRAM buffer cleanup (`Lossless VRAM Buffer Cleanup`) for empty, completed, or off-layer schematic chunks.
  - Optimization presets (*Lossless Flow*, *Balanced*, *Vanilla*) and live GPU/VRAM telemetry in the config screen footer.
- **Per-World Schematic Binding (Multi-Overworld Servers)**
  - Distinguishes multiple Overworlds on Velocity / BungeeCord / Multiverse servers using a composite world fingerprint (`server + dimension + hashedSeed` + optional Scoreboard hint) and manual profiles (`#1–#5`).
  - Automatically hides schematics from other worlds and shows only schematics bound to the current world.
- **Safe Dig / Cleanup Mode**
  - Client-side mining protection (works on multiplayer servers): allows breaking extra or misplaced blocks while blocking breaking of correctly placed schematic blocks.
  - Configurable strict `BlockState` matching, allow-outside-schematic toggle, active-layer restriction, and **Protect Below First Visible Layer** (off by default).
- **Compact Layer Materials HUD**
  - Displays required and missing materials for the active Litematica layer / layer range, with color-coded player inventory availability.
- **Voxy LOD Integration (Optional, auto-detected)**
  - Extends schematic visibility into distant Voxy LOD chunks beyond server render distance and reads Voxy LOD voxels for distant block comparison & layer material tracking.
- **Modern Settings UI (RU / EN)**
  - Clean flat-dark sidebar menu with toggle switches, value pills, category descriptions, hover tooltips, and Mod Menu integration.
  - Optional extra tools (all disabled by default): Layer Progress Bar, Auto-Advance Layer at 100%, Container Slot Highlight, Nearest Missing/Wrong Block Locator.

## Default Keybinds

- `F8` — Open Litematica Flow Menu
- `F7` — Toggle Safe Dig Mode
- `F10` — Toggle Layer Materials HUD

## Building

Requires **JDK 25**:

```bash
./gradlew build
```

Output JAR: `build/libs/litematica-flow-1.0.0+mc26.3.jar`

## License

MIT License — Copyright (c) 2026 Son_n_n
