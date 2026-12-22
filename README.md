# Nitrogenium

*Formerly FrostX. Settings from `config/frostx.json` are carried over automatically on first start; remove the old FrostX jar (Fabric refuses to load both).* · [Русская версия](README_RU.md)

**Mobile-first performance engine for Minecraft Java Edition 1.21.11 (Fabric), built as a full Sodium replacement for Android Java launchers.**

> **This branch is the Minecraft 26.3 build** (`Nitrogenium-26.3-<version>.jar`, accepts Minecraft `~26.3`, Fabric API `0.170.0+26.3` or newer).
> Where the driver has multi-draw indirect, vanilla already draws a terrain layer in one GL call and is left alone. Elsewhere, as on most phones, this mod's region renderer merges neighbouring chunk sections into shared draws (154 draw calls became 8 in the CI test scene, with an identical image). Not measured on a phone yet.
> Post-processing shaders, render scale and the light overlay need the OpenGL backend; on Vulkan they stay off and the rest of the mod works.
> The text below describes the 1.21.11 build.

| | |
|---|---|
| Minecraft | 1.21.11 "Mounts of Mayhem" |
| Loader | Fabric Loader ≥ 0.18.4 + Fabric API |
| Java | 21 |
| Launchers | Zalith Launcher · Amethyst Launcher · PojavLauncher · Fold Craft Launcher · MojoLauncher (desktop works too) |
| Mod ID | `nitrogenium` |
| Output | `Nitrogenium-1.21.11-<version>.jar` |

> ⚠️ **Nitrogenium replaces Sodium.** It is declared incompatible with **Embeddium, Rubidium and VulkanMod**; Fabric Loader refuses to start with a clear conflict message if one of them is installed. With **Sodium** (and Iris on top of it) Nitrogenium runs in companion mode: Sodium draws the world and Nitrogenium keeps its utilities, panels, governor and culling (see *Shaders (Iris)*).

Non-renderer optimization mods work alongside Nitrogenium: **Lithium, FerriteCore, ModernFix, ImmediatelyFast, EntityCulling**. When one of them is installed, Nitrogenium automatically skips its own overlapping patches (option *Yield to Other Mods*).

---

## What works now

- **Region renderer (Sodium-style terrain path).** Opaque and cutout chunk meshes of 8×4×8 sections share one GPU buffer per layer, vertices are stored relative to the region, and the whole region uses one uniform block, so neighbouring sections are drawn with a single call. In the CI test scene the image is pixel-identical to vanilla with 24–54 draw calls instead of 284; each remaining draw also skips vanilla's per-section buffer switch and vertex-attribute setup, which is where GLES translators such as MobileGlues spend their time. Vanilla shaders and pipelines are used, so resource-pack core shaders keep working; translucent and tripwire layers stay on vanilla's path. *World → World Rendering* switches between Nitrogenium and Vanilla.
- **Nitrogenium terrain engine, stage 1 — back-face section culling.** When a chunk section is meshed, its quads are grouped by facing direction; at draw time the groups that face away from the camera are not submitted at all (typically 30–50 % fewer terrain triangles). Draws are only split when the saving outweighs the extra draw call.
- **Worker thread budget.** On phones Minecraft's background pool is capped (default: performance cores, leaving 3 cores for render, server and Android) so chunk building and world generation stop starving the render thread.
- **Frame profiler.** The HUD shows time spent in section culling, chunk updates and terrain draw-list building, and every frame spike over 50 ms is logged to `latest.log` with a breakdown.
- **Smooth chunk streaming** — finished chunk meshes are uploaded to the GPU within a per-frame time budget (default 2 ms, tightened by the governor during spikes) instead of all at once, and chunk sections in front of the camera are built first. This removes the hitch when many chunks arrive while moving.
- **CryoGlass Video Settings** — replaces vanilla *Video Settings* everywhere (options menu, pause menu, Mod Menu, other mods) with a hand-drawn, touch-first screen: frosted panels, animated aurora, toggle pills, glowing sliders, kinetic scrolling, impact pills, an inspector card and a live frame-time sparkline:
  - header with detected **launcher, GPU, GL translator, RAM, SoC, worker threads**
  - one-tap presets: **Battery Saver, Balanced, Max FPS, Potato**
  - tabs **Quality · Utilities · World · GPU · Culling · Governor** (unfinished features are not shown)
  - every Nitrogenium option has a tooltip with **FPS impact, what it relieves (GPU/CPU/memory) and battery/heat impact**
  - **Apply / Undo / Reset**, plus a **Vanilla** button that opens the original screen
  - English and Russian translations
- **Less garbage while saving chunks.** Vanilla allocates a new 16 KB array for every chunk section it writes to disk; in a CI profile of singleplayer play that was over half of all memory allocated by background threads. Nitrogenium reuses one buffer per thread (−58 % background allocation), which means fewer and shorter GC pauses.
- **Particle cap** (default 4000 instead of 16384 per type) and **pause menu FPS limit** (default 30) to keep the phone cool.
- **Leaves culling.** Faces between neighbouring leaf blocks are skipped even with see-through leaves (vanilla only does this with opaque leaves).
- **More HUD utilities:** look-at panel (block / mob name and health), equipment durability panel, low-durability warning, death coordinates in chat (click to copy) and in the info panel, light level, FPS and ping in the info panel.
- **Entity Culling.** Entities and block entities (chests, signs, banners, beds, skulls) hidden behind opaque blocks are not rendered. A background thread ray-casts from the camera to each object's box through the block grid; the render thread only reads a flag. Other players are not culled by default (name tags). Also: block entity distance limit and particle distance limit.
- **3D resolution scaling** — the world is rendered at 25–100 % resolution and stretched to the screen (bilinear or sharp), while the HUD, chat and menus stay at native resolution. Optional *dynamic resolution* lets the governor lower it during FPS drops.
- **Utilities** (Utilities tab, keys under *Controls → Nitrogenium*):
  - **Zoom** (`Z`): smooth, hold or tap-to-toggle, mouse wheel adjusts 1.5–50× (the level is shown and can be remembered), slower aiming and hidden hand while zoomed.
  - **Free look** (`Left Alt`): third-person camera you can turn without turning your character; the wheel moves it closer or further away.
  - **Full bright**: night-vision lighting with adjustable strength, no FPS cost.
  - **Hide rain and snow**: precipitation is not drawn; sounds stay.
  - **Info panel**: coordinates, facing, biome, day and time without F3, plus the real clock and the phone's battery.
  - **Compass**: a strip with the sides of the world, the exact heading and your waypoints, also those off screen (off by default).
  - **Pickup log**: "+12 Cobblestone (140)" for what was just picked up.
  - **Flight panel**: speed, height, dive angle, wing time and rockets, only while gliding.
  - **Danger alerts**: glowing screen edges, a message and a sound at low health and low air; a message when too hungry to sprint.
  - **Tool saver**: digging stops before an enchanted, diamond or netherite tool breaks; sneak to dig anyway.
  - **Drop guard**: valuable items are dropped only on a second press.
  - **Auto tool**: the best hotbar tool is selected when digging starts, and the old slot comes back afterwards (off by default; check your server's rules).
  - **Auto-walk** stops before deep drops and lava and when you are hurt. **Auto sprint** holds the game's own sprint key.
  - **Java GC tuning**: tuned G1 flags written into the launcher profile on Pojav-family launchers (active after a restart).
- **Launcher / SoC / GL translator detection** — Zalith, Amethyst, Pojav, FCL, MojoLauncher; GL4ES, MobileGlues, ANGLE, Zink, VirGL, LTW; Adreno, Mali, PowerVR, Xclipse; big.LITTLE core count; device RAM.
- **Automatic driver workarounds** — mipmap cap, anisotropy off on weak GPUs, and a driver profile (no MDI / no persistent buffers on buggy GLES translators) that the render engine uses.
- **Adaptive frame-time governor** — measures average and 1 % low frame time plus GC pauses every 0.5 s, steps particles, entity distance and the requested 3D scale down when the target FPS is missed, and back up after recovery (held while the phone reports high temperature). Your own values are remembered and restored when quality recovers, when any options screen opens, and when the game closes.
- **Telemetry HUD** (`F8` or the Governor tab): big FPS, 1 % low, frame time, active 3D scale, chunk upload/build queues and a 60-frame colour-coded graph.
- **First-launch auto preset** chosen from heap size, core count and GL translator.

### New in 1.1.0 — FPS pass

- **Stall-free built-in shaders.** Saving and restoring GL state around the shader passes used about 60 `glGet` queries per frame, and each one makes GL4ES, MobileGlues or ANGLE flush and wait. The state now comes from Blaze3D's own `GlStateManager` cache (*Mobile GPU → Stall-free Shader State*).
- **Less garbage in every frame.** Block-entity distance checks no longer allocate a `Vec3d` per block entity, the entity frustum test no longer allocates an enlarged `Box` per entity, the HUD lays out text only when it changes, TAA jitters the projection matrix in place, and face-culling data sits on the vertex buffer instead of a `WeakHashMap`.
- **Particle cap that holds within a tick.** The cap check is O(1) per particle and also counts particles queued in the same tick, so a single explosion can no longer exceed it.
- **Occlusion culling v2.** Rays read block states straight from chunk sections (empty sections are skipped without a lookup), and a still scene is re-tested only every 250 ms or when something moves, which leaves the CPU to chunk meshing.
- **Animated texture switches** for water, lava, fire, portals and everything else (*Mobile GPU → Animated Textures*). The *Extreme potato* preset turns off decorative animations.
- **Experimental: reused chunk copies** (*World → Reuse Chunk Copies*, off by default) recycles the arrays of the section copies the game makes before meshing.
- **Better mod compatibility.** No `@Redirect` is left: every hook is a MixinExtras `@WrapOperation`, `@ModifyExpressionValue` or `@WrapWithCondition`, so other mods patching the same calls chain instead of crashing. Animation switches step aside for Sodium Extra.
- **Safe mode.** Start with `-Dnitrogenium.safeMode=true` to leave out every optimization module for one session, or list modules (`cull`, `render.terrain`, `render.shader`, `render.entity`, `render.anim`, `util`, `world`) in `disabledModules` in `config/nitrogenium.json`.

## Built-in shaders

Nitrogenium has its own shaders, no Iris or Sodium needed (tab **Shaders**). One composite pass plus a
half-resolution bloom chain, written for phones first:
tone mapping (ACES, Filmic, Reinhard, AgX), exposure and white point, brightness, contrast, saturation,
vibrance, gamma, white balance and tint, split toning for shadows and highlights, bloom (strength, threshold,
softness, radius), depth fog (density, start, ground fog, sky fog, automatic or custom color), vignette,
contrast-adaptive sharpening, chromatic aberration, film grain and outlines. Styles: Light (phones),
Balanced, Cinematic, Vivid, Warm, Cold, Noir; any change makes it Custom. With *Lighten under load* the
governor drops the expensive parts when FPS falls.
Terrain and sky: waving leaves, vines, grass, flowers and crops (strength per type, wind speed); shader water
(wave height, ripples, sky reflection and glints, transparency, color); sun rays, sun and moon glow and a
better sky. Terrain effects patch the game's own terrain shader in memory, so resource packs keep working.
Sun shadows: a shadow map is drawn from the sun straight out of the game's terrain buffers and applied
from the depth buffer (deferred), with darkness, distance, resolution (512–4096), softness, update rate and
detailed leaf shadows. Not available in Sodium companion mode.
Also: entity and block-entity shadows, screen-space reflections on water, glass and ice, volumetric clouds
(coverage, density, height, thickness, speed, quality; they replace vanilla clouds and thicken in rain) and
volumetric light beams through the shadow map.
Plus: your own shadow in first person, colored block light (torch orange, soul blue, redstone red, amethyst
purple, lichen green; colors blend, walls still block light) and temporal anti-aliasing (TAA).

## Shaders (Iris)

Shader packs on Fabric need Iris, and Iris needs Sodium. Nitrogenium works next to them in **companion mode**:
install Sodium + Iris + Nitrogenium together. Sodium then draws the world, Iris runs the shader pack, and
Nitrogenium keeps the utilities, panels, governor, entity/particle culling, memory and JVM tuning.
Nitrogenium's own terrain options and render scale pause in this mode (the options screen says so), and a
**Shaders** button appears in the Quality tab. Phones with Adreno 650-class GPUs can run light packs
(MakeUp Ultra Fast, Complementary Potato) at reduced render distance.

## Interface and temperatures

The **Interface** tab turns every line of every panel on or off, sets panel size and background, and opens an
editor where panels are dragged with a finger or mouse (double tap resets one). Temperatures: Android reads
`/sys` thermal zones and the battery (some vendors hide them); Linux reads hwmon; NVIDIA GPUs are read through
`nvidia-smi` on Windows and Linux. CPU temperature on Windows and macOS needs admin rights and is not shown.

## Installation (Android)

1. In your launcher create a **Fabric 1.21.11** instance (Fabric Loader 0.18.4 or newer).
2. Put `fabric-api-0.141.6+1.21.11.jar` (or newer for 1.21.11) and `Nitrogenium-1.21.11-1.0.0.jar` into the instance's `mods` folder.
3. Remove Embeddium / Rubidium / VulkanMod if present. Keep Sodium and Iris only if you want companion mode (Sodium draws the world).
4. Start the game → *Options → Video Settings* opens Nitrogenium.

Keys (rebind in *Controls*): **O** – open Nitrogenium settings, **F8** – toggle the telemetry HUD.

## Installation (PC)

Nitrogenium works the same on Windows, Linux and macOS with any Fabric launcher (official launcher with the Fabric installer, Prism, MultiMC, Modrinth App, CurseForge):

1. Install Fabric Loader 0.18.4+ for Minecraft 1.21.11 and put Fabric API (`0.141.6+1.21.11` or newer for 1.21.11) into `mods`.
2. Put `Nitrogenium-1.21.11-<version>.jar` into `mods`. Remove Embeddium / Rubidium / VulkanMod: Nitrogenium replaces the terrain renderer and refuses to load next to them (Sodium is allowed, in companion mode).
3. On high refresh monitors set *Governor → Target FPS* to 144, 165 or 240, or turn the governor off.

The Android-only parts (launcher detection, GL translator workarounds, writing Java GC flags into Pojav-family launcher profiles) stay inactive on PC.

## Getting the jar from GitHub Actions on a phone

Every push builds the mod. Open the repository → **Actions** → latest **Build Nitrogenium** run → **Artifacts** → download `Nitrogenium-1.21.11-<run>` (a zip containing the jar).
Releases: set `mod_version` in `gradle.properties`, then push a matching tag such as `v1.1.0` (or open **Actions → Release Nitrogenium → Run workflow** and enter the tag — it is created on the selected branch if missing); the **Release Nitrogenium** workflow builds it, checks that the tag and version agree, and publishes a **GitHub Release** with the jar (and the sources jar) attached.

## Building locally

```bash
./gradlew build
# -> build/libs/Nitrogenium-1.21.11-1.1.0.jar
```

Requires JDK 21. The Gradle wrapper (9.2.0) downloads everything else.

## Configuration

`config/nitrogenium.json` — written by the settings screen; safe to edit by hand while the game is closed. A corrupt file is renamed to `nitrogenium.json.broken` and defaults are used. `disabledModules` (restart needed) and the `-Dnitrogenium.safeMode=true` JVM argument help to find which part conflicts with another mod.

## Project layout

```
dev.nitrogenium
├── NitrogeniumClient            client entrypoint, keybinds, HUD, lifecycle
├── config                  NitrogeniumConfig (JSON), Preset
├── core/detect             launcher / SoC / GL translator / GPU detection, DriverProfile
├── cpu/threading           thermal-aware worker sizing
├── governor                frame-time tracker, GC + thermal monitors, adaptive governor
├── gui                     NitrogeniumOptionsScreen, tabs, option widgets, telemetry HUD, Mod Menu
├── compat                  NitrogeniumMixinPlugin (non-renderer mod interop)
└── mixin/client            frame hook, Video Settings redirect, accessors
```

## License

MIT
