# Nitrogenium

*[Русская версия](README_RU.md) · formerly FrostX; remove the old jar, its settings are carried over*

A Fabric mod for Minecraft Java Edition that makes the game faster, shows the world dozens of chunks beyond the usual distance and tidies up the interface. It runs on PCs and in the Android launchers (Zalith, Amethyst, PojavLauncher, Fold Craft Launcher, MojoLauncher).

It draws the world with an engine of its own, builds chunks faster than the game, remembers everything you have seen and shows it in the distance. **How many FPS that is worth on your device, the mod measures itself** (see below).

## Versions

| Minecraft | Java |
|---|---|
| 1.21.1 · 1.21.8 · 1.21.10 · 1.21.11 | 21 |
| 26.1.2 · 26.2 · 26.3 · 26.4.1 | 25 |

Every version has the same features. Since 26.2 the game can also draw with Vulkan: the world engine, the far chunks and the map work there too; the built-in shaders, the marks of dark places and a lower render scale need OpenGL. Minecraft 26.4 picks Vulkan by itself; the switch is in the mod's settings, on the Shaders page.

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

**Far chunks.** The mod remembers the land you have walked and draws it far beyond the usual distance: 8 real chunks and 64 far ones are a normal setup. Next to the border these are the same block models, with light, shaded corners and plants; further away they get simpler step by step. Switch them on in *Advanced → Far chunks*.

**3D map (M) and 3D minimap.** The same land from above: turn it, zoom in, set waypoints. The map also has a flat view.

**The whole game in one style.** One switch, and menus, inventory, chests and furnaces, chat, bars and tooltips look like the menu of the mod. Seven colours, see-through windows, and every part can stay as in the game. Resource packs keep working.

**Speed**
- A world engine of its own: everything in sight goes to the graphics card in a few commands. Chunks and faces that cannot be seen are not drawn.
- On phones the mod can measure who draws the world faster there, the engine or the game, and keeps the better one.
- A chunk builder of its own: blocks, light and water look exactly as the game draws them and are ready several times sooner.
- Chests, signs, beds and heads are put together once instead of in every frame. What is behind a wall is not drawn.
- Less needless work in every frame: the picture is not written out and read back between passes, which matters to the graphics cores of phones.
- The world can be rendered at a lower resolution while the interface stays sharp.
- A governor holds the frame rate you ask for: it finds the resolution that fits at once, thins out particles, and gives everything back as soon as there is room. It never touches your game settings.
- On Pojav-family launchers the mod writes Java memory settings into the profile (can be switched off).

**Shaders without Iris:** a real sun with shadows of blocks and creatures, sky and air, volumetric clouds, water with waves and reflections, coloured light, moving leaves and grass, beams of light, soft edges. The same on every version. Made for PCs with a graphics card. Off by default, and not tuned for phones.

**Handy:** zoom with a range finder (Z), free look (left Alt), full brightness, waypoints with a way to the target (J, B), chest sorting and search, locked slots, chat with search, history and player faces, a screenshot viewer inside the game, reconnecting once the server is back, dark places where mobs will appear, panels with an editor of their own.

**Switched on separately**, because they change how the game behaves: compass, auto tool, auto sprint, tool saver, drop guard.

## With other mods

- **Sodium and Iris:** companion mode. Sodium draws the world; Nitrogenium keeps its panels, governor, culling and utilities.
- **Lithium, FerriteCore, ModernFix, ImmediatelyFast, EntityCulling:** work together; Nitrogenium skips its own overlapping parts.

## When something is wrong

- A part of the mod that hits an error switches itself off, and a chat message says which one.
- *Bug Report → Copy* on the settings' first page puts device, settings, mods and the end of the log into the clipboard, without names and addresses.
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
