# Developing Nitrogenium

## One source tree

```
common/             the mod for Minecraft 1.21.11: code, tests, Gradle files
versions/<mc>/      the differences of another version
  layer.json          parent version, rename rules, files it does not have
  patches/            small changes against the parent
  files/              files of its own
tools/mc.py         puts a version together, writes differences back
```

Every version builds on another one: 1.21.11 → 1.21.10 → 1.21.8 → 1.21.1, and 1.21.11 → 26.1 → 26.2 → 26.3 → 26.4.
The rename rules translate the parent's code (`GuiGraphics` → `GuiGraphicsExtractor`), so new code in `common/`
usually needs nothing else.

## A change for all versions

1. Edit `common/`.
2. `python3 tools/mc.py refresh`. If a patch no longer fits, it names the file and shows the change.
3. `python3 tools/mc.py overrides` lists files a version replaces whole: a change in one of those must be made there too.
4. Push to a `dev/…` branch. CI builds every version and plays each of them in a real client.

## A change for one version

```
python3 tools/mc.py assemble 26.2      # build/mc/26.2 is a complete Gradle project
cd build/mc/26.2 && ./gradlew build    # edit and build here
cd ../../.. && python3 tools/mc.py save 26.2
```

A call that was renamed everywhere: `python3 tools/mc.py rule 26.2 '\boldName\(' 'newName('`.

## A new Minecraft version

Create `versions/<mc>/layer.json` with the newest version as `parent`, empty `rules` and `without`, assemble it, change
`gradle.properties` and fix what no longer compiles, then `save`. CI picks the version up by itself.

To look up names and calls inside Minecraft, push a branch `inspect/<mc>` with an `inspect.txt` (see
`.github/workflows/inspect.yml`).

## CI results

Dev branches publish to `ci-results/<branch>-<mc>` (build) and `ci-results/gametest-<branch>-<mc>[-iris|-vulkan]`
(log, screenshots, CPU profile). The machines have no GPU: they prove that things work and look right, never how fast a phone is.

## Release

1. Set `mod_version` in `common/gradle.properties`, write `docs/releases/v<version>.md`, merge to `main`.
2. Actions → *Release Nitrogenium* → *Run workflow* → tag `v<version>`. One release gets the jars of all versions.
