package dev.nitrogenium.compat;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Decides at startup which Nitrogenium mixin packages load.
 * <p>
 * Renderer replacements that cannot coexist (Embeddium, Rubidium, VulkanMod) are rejected by Fabric
 * Loader through the {@code breaks} block of {@code fabric.mod.json}. Sodium is allowed: Nitrogenium
 * then runs in companion mode and leaves world rendering to Sodium (and Iris) through
 * {@link #HARD_CONFLICTS}. When a mod that already optimizes the same code path is installed, the
 * overlapping package is skipped ({@link #OVERLAPS}, unless {@code yieldToOtherMods} is off).
 * <p>
 * For tracking down a conflict, whole modules can be left out: the {@code disabledModules} config
 * list, or {@code -Dnitrogenium.safeMode=true} for all optimization modules at once (the settings
 * screen, HUD and governor stay).
 */
public final class NitrogeniumMixinPlugin implements IMixinConfigPlugin {
	private static final String ROOT = "dev.nitrogenium.mixin.";

	/** package prefix -> mod ids that make the package redundant */
	private static final Map<String, String[]> OVERLAPS = Map.of(
			"world.", new String[]{"lithium", "c2me"},
			"cull.Entity", new String[]{"entityculling"},
			"cull.BlockEntity", new String[]{"entityculling"},
			"cull.LeavesBlock", new String[]{"moreculling"},
			"cull.Particle", new String[]{"particlecore"},
			"render.draw.Gui", new String[]{"immediatelyfast"},
			"anim.", new String[]{"sodium-extra"});

	/** Everything that changes rendering or game behaviour; safe mode leaves all of these out. */
	static final String[] MODULES = {"cull.", "render.terrain.", "render.shader.", "render.entity.", "render.vertex.", "render.pass.", "render.draw.", "anim.", "util.", "world.", "inv."};

	/**
	 * Packages that must never load next to these mods, whatever yieldToOtherMods says: both would
	 * patch the same render methods. Sodium (and Iris on top of it) draws the world in this mode.
	 */
	private static final Map<String, String[]> HARD_CONFLICTS = Map.of(
			"render.terrain.", new String[]{"sodium"},
			"render.vertex.", new String[]{"sodium"},
			"render.pass.", new String[]{"iris"},
			"render.draw.TextureFilter", new String[]{"iris"},
			"util.FramebufferOverride", new String[]{"iris"});

	private NitrogeniumConfig config;
	private boolean safeMode;

	@Override
	public void onLoad(String mixinPackage) {
		try {
			config = NitrogeniumConfig.get();
		} catch (Throwable t) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Could not read config in mixin plugin, using defaults", t);
			config = new NitrogeniumConfig();
		}
		safeMode = Boolean.getBoolean("nitrogenium.safeMode");
		if (safeMode) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Safe mode: all optimization modules are disabled for this session");
		} else if (!config.disabledModules.isEmpty()) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Modules disabled in the config: {}", config.disabledModules);
		}
		applyWorkerThreadBudget(config);
		if (isLoaded("sodium")) {
			Nitrogenium.LOGGER.info("[Nitrogenium] Sodium detected: companion mode, Sodium{} draws the world", isLoaded("iris") ? " + Iris (shaders)" : "");
		}
		for (Map.Entry<String, String[]> e : OVERLAPS.entrySet()) {
			for (String modId : e.getValue()) {
				if (isLoaded(modId)) {
					Nitrogenium.LOGGER.info("[Nitrogenium] '{}' detected: {} Nitrogenium mixins in '{}'", modId,
							config.yieldToOtherMods ? "disabling" : "keeping (yieldToOtherMods=false)", e.getKey());
				}
			}
		}
	}

	/**
	 * Minecraft sizes its main worker pool (chunk meshing, world generation, IO helpers) from the
	 * {@code max.bg.threads} system property when its Util class initializes, which happens after
	 * mixin plugins load. On phones the default (cores - 1) spreads work over every little core and
	 * starves the render and server threads, which shows up as stutter while chunks load; on PCs
	 * with many SMT threads it leaves only one logical core to the render, server and sound threads.
	 * The pool only ever gets smaller than vanilla's (the property is an upper limit).
	 * A value set by the launcher or the user always wins.
	 */
	private static void applyWorkerThreadBudget(NitrogeniumConfig cfg) {
		try {
			if (!cfg.limitWorkerThreads || System.getProperty("max.bg.threads") != null) return;
			dev.nitrogenium.core.detect.EnvironmentInfo env = dev.nitrogenium.core.detect.EnvironmentDetector.detectEarly();
			int workers = dev.nitrogenium.cpu.threading.ThreadBudget.workerThreads(cfg, env);
			System.setProperty("max.bg.threads", Integer.toString(workers));
			Nitrogenium.LOGGER.info("[Nitrogenium] Worker threads: {} of {} cores ({} performance cores)", workers, env.cpuCores(), env.bigCores());
		} catch (Throwable t) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Could not apply worker thread budget", t);
		}
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		if (!mixinClassName.startsWith(ROOT)) return true;
		String rel = mixinClassName.substring(ROOT.length());
		if (moduleDisabled(rel)) return false;

		for (Map.Entry<String, String[]> e : HARD_CONFLICTS.entrySet()) {
			if (rel.startsWith(e.getKey())) {
				for (String modId : e.getValue()) {
					if (isLoaded(modId)) return false;
				}
			}
		}
		if (config.yieldToOtherMods) {
			for (Map.Entry<String, String[]> e : OVERLAPS.entrySet()) {
				if (rel.startsWith(e.getKey())) {
					for (String modId : e.getValue()) {
						if (isLoaded(modId)) {
							return false;
						}
					}
				}
			}
		}
		return true;
	}

	/** Safe mode or a {@code disabledModules} entry ("render.terrain" or "render.terrain.") covers this mixin. */
	boolean moduleDisabled(String rel) {
		return moduleDisabled(rel, safeMode, config.disabledModules);
	}

	static boolean moduleDisabled(String rel, boolean safeMode, List<String> disabledModules) {
		if (safeMode) {
			for (String m : MODULES) if (rel.startsWith(m)) return true;
			return false;
		}
		for (String entry : disabledModules) {
			if (entry == null || entry.isBlank()) continue;
			String trimmed = entry.trim();
			String prefix = trimmed.endsWith(".") ? trimmed : trimmed + ".";
			if (rel.startsWith(prefix)) return true;
		}
		return false;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	private static boolean isLoaded(String modId) {
		return FabricLoader.getInstance().isModLoaded(modId);
	}
}
