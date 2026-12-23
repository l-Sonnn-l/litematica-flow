# Litematica Flow

**Author:** Son_n_n  
**Target:** Minecraft **26.3** (Fabric) + [Litematica](https://github.com/sakura-ryoko/litematica) (`26.3-0.29.x`) & MaLiLib (`26.3-0.30.x`)

A **100% client-side** companion mod for Litematica focused on lossless large-schematic optimization, multi-overworld server support, safe cleanup mining, a modern Material List HUD, through-wall Chest Finder & Verifier, instant in-memory block replacement, Excel / Google Sheets team export, and Voxy LOD integration.

> **Note:** Sends zero fake/extra packets and does **not** modify or enhance Easy Place mode.

## Features

- **Lossless Large-Schematic Optimization**
  - Smooth frame-budgeted chunk rebuilding (`Smooth Frame-Budgeted Loading`) to eliminate freezes on huge schematics with **zero visual or render-distance loss**.
  - Automatic GPU/VRAM buffer cleanup (`Lossless VRAM Buffer Cleanup`) for empty, completed, or off-layer schematic chunks.
  - Optimization presets (*Lossless Flow*, *Balanced*, *Vanilla*) and live GPU/VRAM telemetry in the config footer.
- **Per-World Schematic Binding (Multi-Overworld Servers)**
  - Distinguishes multiple Overworlds on Velocity / BungeeCord / Multiverse servers via composite world fingerprint (`server + dimension + hashedSeed` + optional Scoreboard hint) and manual profiles (`#1–#5`).
- **Safe Dig / Cleanup Mode**
  - Client-side mining protection: allows breaking extra or misplaced blocks while blocking breaking of correctly placed schematic blocks.
  - **Allow Breaking Foliage & Clutter** (ON by default, toggleable): allows clearing flowers, leaves, grass, ferns, vines, bushes, saplings, snow layers, and moss in MC 26.3 during cleanup.
  - Optional **Protect Below First Visible Layer** (off by default).
- **Modern Layer Materials HUD**
  - Progress bar, block/stack/shulker box breakdown, vertical item color bars (matching chest & slot highlights), and color-coded availability (🟢 enough · 🟡 some · 🔴 none).
  - Flip pages with **`Page Up` / `Page Down`**, including while a chest/container is open.
- **Chest Finder**
  - Remembers contents of opened containers per server & world (async JSON storage), plus scans **item frames** attached to containers (client-side only).
  - Press **`U`** to highlight containers within 96 blocks (configurable up to 256) through walls with the same item palette colors.
  - Highlights matching slots inside open containers, including items inside **shulker boxes & bundles**. Automatically skips items you already have enough of.
- **Through-Wall Verifier**
  - Detects wrong blocks through walls: 🔴 missing · 🟠 wrong block · 🟡 wrong state (stairs facing, repeater delay, door, etc.) · 🔵 extra.
  - Configurable radius and box cap for stable FPS on huge builds.
- **Instant Block Replace**
  - Palette-level replacement directly inside loaded Litematica schematics (preserves facing, slab half, axis, waterlogged, etc.).
  - File on disk remains untouched; replacements persist across restarts; one-click `↺` button restores the original block.
- **Team Export (Excel & Google Sheets only)**
  - **Excel (`.xlsx`):** ready styled sheet with player name selector, `Собираю / Собрал` status dropdown, and live `Кто что собрал` summary table (`COUNTIF` / `SUMIFS`).
  - **Google Sheets:** exports the same Google-Sheets-compatible `.xlsx` workbook and opens `https://sheets.new` (no network data sent by the mod).
- **Voxy LOD Integration (Optional, auto-detected)**
  - Keeps schematics visible inside Voxy LOD chunks beyond server render distance and reads Voxy LOD voxels for distant block checks & material counts.
- **Litematica Menu Integration (RU / EN)**
  - Opens directly via the **`Litematica Flow`** button inside Litematica's own Configs menu (no default menu hotkey; still bindable if desired).

## Default Keybinds

- `F7` — Toggle Safe Dig Mode
- `F10` — Toggle Layer Materials HUD
- `U` — Toggle Chest Finder Highlights
- `Page Up` / `Page Down` — Flip Materials HUD pages (even inside chests)
- *(unbound by default)* — Open Litematica Flow Menu (accessible from Litematica's Configs screen)

## Building

Requires **JDK 25**:

```bash
./gradlew build
```

Output JAR: `build/libs/litematica-flow-2.0.0+mc26.3.jar`

## License

MIT License — Copyright (c) 2026 Son_n_n
