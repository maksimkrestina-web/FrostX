package dev.frostx.compat;

import dev.frostx.FrostX;
import dev.frostx.config.FrostXConfig;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Non-renderer mod interop.
 * <p>
 * Full renderer replacements (Sodium, Embeddium, Rubidium, VulkanMod) are rejected by Fabric
 * Loader through the {@code breaks} block of {@code fabric.mod.json}. Everything else is allowed:
 * when a mod that already optimizes the same code path is installed, the overlapping FrostX
 * mixin package is skipped so both mods never patch the same method.
 * <p>
 * Rules are keyed by mixin package (relative to {@code dev.frostx.mixin}); subsystem packages
 * that ship in later FrostX modules are already listed so the rule set never has to change.
 */
public final class FrostXMixinPlugin implements IMixinConfigPlugin {
	private static final String ROOT = "dev.frostx.mixin.";

	/** package prefix -> mod ids that make the package redundant */
	private static final Map<String, String[]> OVERLAPS = Map.of(
			"world.", new String[]{"lithium", "c2me"},
			"world.tick.", new String[]{"lithium", "servercore"},
			"memory.", new String[]{"ferritecore", "modernfix"},
			"memory.dfu.", new String[]{"modernfix", "lazydfu"},
			"render.gl.batch.", new String[]{"immediatelyfast"},
			"render.culling.entity.", new String[]{"entityculling"},
			"render.culling.blockentity.", new String[]{"entityculling", "enhancedblockentities"});

	/** package prefix -> config switch. Always-on packages are not listed. */
	private static final Map<String, java.util.function.Predicate<FrostXConfig>> TOGGLES = Map.of(
			"render.culling.entity.", cfg -> cfg.asyncOcclusionCulling,
			"render.culling.blockentity.", cfg -> cfg.blockEntityBaking,
			"render.gl.error.", cfg -> cfg.glErrorSuppression,
			"render.texture.", cfg -> cfg.animatedTextureCulling);

	private FrostXConfig config;

	@Override
	public void onLoad(String mixinPackage) {
		try {
			config = FrostXConfig.get();
		} catch (Throwable t) {
			FrostX.LOGGER.warn("[FrostX] Could not read config in mixin plugin, using defaults", t);
			config = new FrostXConfig();
		}
		applyWorkerThreadBudget(config);
		for (Map.Entry<String, String[]> e : OVERLAPS.entrySet()) {
			for (String modId : e.getValue()) {
				if (isLoaded(modId)) {
					FrostX.LOGGER.info("[FrostX] '{}' detected: {} FrostX mixins in '{}'", modId,
							config.yieldToOtherMods ? "disabling" : "keeping (yieldToOtherMods=false)", e.getKey());
				}
			}
		}
	}

	/**
	 * Minecraft sizes its main worker pool (chunk meshing, world generation, IO helpers) from the
	 * {@code max.bg.threads} system property when its Util class initializes, which happens after
	 * mixin plugins load. On phones the default (cores - 1) spreads work over every little core and
	 * starves the render and server threads, which shows up as stutter while chunks load.
	 * A value set by the launcher or the user always wins.
	 */
	private static void applyWorkerThreadBudget(FrostXConfig cfg) {
		try {
			if (!cfg.limitWorkerThreads || System.getProperty("max.bg.threads") != null) return;
			dev.frostx.core.detect.EnvironmentInfo env = dev.frostx.core.detect.EnvironmentDetector.detectEarly();
			if (!env.android()) return;
			int workers = dev.frostx.cpu.threading.ThreadBudget.workerThreads(cfg, env);
			System.setProperty("max.bg.threads", Integer.toString(workers));
			FrostX.LOGGER.info("[FrostX] Worker threads: {} of {} cores ({} performance cores)", workers, env.cpuCores(), env.bigCores());
		} catch (Throwable t) {
			FrostX.LOGGER.warn("[FrostX] Could not apply worker thread budget", t);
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
		for (Map.Entry<String, java.util.function.Predicate<FrostXConfig>> e : TOGGLES.entrySet()) {
			if (rel.startsWith(e.getKey()) && !e.getValue().test(config)) {
				return false;
			}
		}
		return true;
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
