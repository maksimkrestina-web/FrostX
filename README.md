# Nitrogenium

*[Русская версия](README_RU.md) · formerly FrostX; remove the old jar, its settings are carried over*

A Fabric mod for Minecraft Java Edition made for phones first: Zalith, Amethyst, PojavLauncher, Fold Craft Launcher, MojoLauncher. It works on PC too.

It draws the world with fewer commands, removes hitches while chunks load, watches the phone's temperature and adds useful small things. **How many FPS that is worth on your device, the mod measures itself** (see below).

## Versions

| Minecraft | Java | World rendering |
|---|---|---|
| 1.21.1 · 1.21.8 · 1.21.10 · 1.21.11 | 21 | neighbouring chunks are drawn together |
| 26.1.2 · 26.2 · 26.3 | 25 | the same; on 26.3 only where the driver cannot do it itself |
| 26.4.1 | 25 | vanilla with face culling; shaders and shadows need OpenGL |

The built-in shaders do not run on Vulkan.

## Installation

1. Create a Fabric instance for your Minecraft version.
2. Put Fabric API and `Nitrogenium-<minecraft>-<mod version>.jar` from [Releases](../../releases) into `mods`.
3. Remove Embeddium, Rubidium and VulkanMod: the mod refuses to start next to them.
4. In the game open *Options → Video Settings* or press **O**.

## Benchmark

*Video Settings → Benchmark*. Stand where you usually play and press Start. For about a minute and a half the view turns by itself: without the optimizations, with them, with them, without them. That order keeps a phone that heats up from favouring one side.

You get a table and a plain verdict. If the difference is smaller than the scatter between repeated runs, it says so. *Copy* turns the result into text for a message or a bug report.

What it does not show: "without the optimizations" is not a game without the mod, whose hooks stay loaded. The built-in shaders are off on both sides during the test.

## Settings

The **Main** page opens first: profile, render distance, FPS, world resolution, shaders, panels. Everything else is behind **Advanced**; the search finds every option.

## What it does

**Speed**
- Neighbouring chunks share one draw command; faces and chunks that cannot be seen are skipped.
- Mobs, chests and signs behind walls are not drawn.
- Chunks are uploaded a little at a time, those in front of you first.
- The world can be rendered at a lower resolution while the interface stays sharp.
- A governor lowers heavy effects when FPS drops or the phone gets hot, and brings them back later.
- On Pojav-family launchers the mod writes Java memory settings into the profile (can be switched off).

**Shaders without Iris:** a real sun with shadows of blocks and creatures, sky and air, volumetric clouds, water with waves and reflections, coloured light, moving leaves and grass, beams of light, soft edges. The same on every version. Made for PCs with a graphics card. Off by default: on phones they cost most of the FPS.

**Handy:** zoom (Z), free look (left Alt), full brightness, minimap and waypoints (M, J, B), chest sorting, chat search and copying, info panel, flight panel, pickup log, low-health alert.

**Switched on separately**, because they change how the game behaves: compass, auto tool, auto sprint, tool saver, drop guard.

## With other mods

- **Sodium and Iris:** companion mode. Sodium draws the world; Nitrogenium keeps its panels, governor, culling and utilities.
- **Lithium, FerriteCore, ModernFix, ImmediatelyFast, EntityCulling:** work together; Nitrogenium skips its own overlapping parts.

## When something is wrong

- A part of the mod that hits an error switches itself off, and a chat message says which one.
- Holes or flickering in the world: *Advanced → World → Terrain Renderer → Vanilla*.
- Start without the optimizations: Java argument `-Dnitrogenium.safeMode=true`.
- Attach `latest.log` and the benchmark result to a report.

## For developers

All versions are built from one source tree: `common/` is the mod for 1.21.11, `versions/<minecraft>/` holds only the differences.

```
python3 tools/mc.py assemble 26.2
cd build/mc/26.2 && ./gradlew build
```

More in [docs/DEVELOPING.md](docs/DEVELOPING.md). MIT license.
