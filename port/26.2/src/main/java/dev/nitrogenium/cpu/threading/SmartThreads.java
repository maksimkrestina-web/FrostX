package dev.nitrogenium.cpu.threading;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.Faults;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.core.detect.EnvironmentInfo;
import dev.nitrogenium.engine.Engine;
import dev.nitrogenium.governor.Pace;
import dev.nitrogenium.governor.ThermalProbe;
import dev.nitrogenium.terrain.Terrain;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

/** Sees what the player does and hands out the threads accordingly, see {@link Share}. Client thread. */
public final class SmartThreads {
	private static Share share;
	private static Crew crew;
	private static boolean failed, began, held;
	private static int ticks, chunks, waiting;
	private static double x, z;
	private static Object level;

	private SmartThreads() {
	}

	/** A number the player has chosen stays what it is. */
	public static boolean wanted(NitrogeniumConfig cfg) {
		return cfg.smartThreads && cfg.limitWorkerThreads && cfg.chunkUpdateThreads == 0;
	}

	/** Threads the game's pool is made with: some of them rest most of the time. */
	public static int pool(NitrogeniumConfig cfg, EnvironmentInfo env) {
		int base = ThreadBudget.workerThreads(cfg, env);
		return wanted(cfg) ? Math.max(base, env.cpuCores() - 1) : base;
	}

	/** Threads the engine is made with. */
	public static int builders(NitrogeniumConfig cfg, EnvironmentInfo env) {
		int base = ThreadBudget.workerThreads(cfg, env);
		return wanted(cfg) ? new Share(env.cpuCores(), base, env.android()).most : base;
	}

	public static void onTick(Minecraft client) {
		if (failed) return;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (!wanted(cfg)) {
			if (held) letGo(cfg);
			return;
		}
		if (++ticks % 5 != 0) return;
		try {
			if (!began) {
				began = true;
				// C2ME has a system of its own for this
				if (!FabricLoader.getInstance().isModLoaded("c2me")) crew = Crew.of(Util.backgroundExecutor().service());
			}
			EnvironmentInfo env = EnvironmentDetector.get();
			int base = ThreadBudget.workerThreads(cfg, env);
			if (share == null || share.base != base) share = new Share(env.cpuCores(), base, env.android());
			look(client, share);
			hand(share.making, share.building);
			held = true;
		} catch (Throwable t) {
			failed = true;
			Nitrogenium.LOGGER.error("[Nitrogenium] Threads are no longer handed out by need", t);
			Faults.report("threads");
			letGo(cfg);
		}
	}

	private static void look(Minecraft client, Share s) {
		boolean loading = client.level == null || client.player == null || client.gui.overlay() != null;
		if (loading) {
			level = null;
			s.next(true, 0, false, false, false, true, 0, true);
			return;
		}
		var p = client.player;
		double px = p.getX(), pz = p.getZ(), speed = Math.hypot(px - x, pz - z) * 4;
		boolean fresh = level != client.level;
		if (fresh || speed > 200) speed = 0; // another place: what is missing there says enough
		level = client.level;
		x = px;
		z = pz;
		boolean own = client.getSingleplayerServer() != null;
		// how much of the circle is there; if it does not grow there is nothing to hurry for
		int r = client.options.getEffectiveRenderDistance(), have = client.level.getChunkSource().getLoadedChunksCount();
		waiting = have > chunks || fresh ? 0 : waiting + 1;
		chunks = have;
		boolean behind = own && have < Math.PI * r * r * 0.75 && waiting < 12;
		Engine e = Terrain.engine();
		s.next(false, speed, behind, Pace.late(client), ThermalProbe.isHot(), crew == null || crew.busy(), e == null ? 0 : e.missing(), own);
	}

	private static void hand(int making, int building) {
		if (crew != null) crew.limit(making);
		Engine e = Terrain.engine();
		if (e != null) e.builders(building);
	}

	/** Back to fixed numbers. */
	private static void letGo(NitrogeniumConfig cfg) {
		held = false;
		int base = ThreadBudget.workerThreads(cfg, EnvironmentDetector.get());
		try {
			hand(base, base);
		} catch (Throwable t) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Threads", t);
		}
	}

	/** What is going on, for the settings; null if it is off. */
	public static int[] now() {
		return !held || share == null ? null : new int[]{share.mode().ordinal(), share.making, share.building};
	}

	public static String state() {
		if (!held || share == null) return failed ? "failed" : "off";
		return share.mode() + ", making " + share.making + " of " + (crew == null ? "?" : crew.size() + " (" + crew.resting() + " rest)") + ", building " + share.building + ", base " + share.base + ", most " + share.most + ", cores " + share.cores;
	}
}
