package dev.nitrogenium.terrain;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.textures.GpuSampler;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.anim.Animations;
import dev.nitrogenium.compat.Compat;
import dev.nitrogenium.compat.GamePrograms;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.Faults;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.core.detect.EnvironmentInfo;
import dev.nitrogenium.cpu.threading.SmartThreads;
import dev.nitrogenium.engine.Engine;
import dev.nitrogenium.engine.Format;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.governor.Phases;
import dev.nitrogenium.mixin.render.terrain.FrustumAccessor;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.render.still.Still;
import dev.nitrogenium.render.still.StillModels;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Util;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;

import java.util.EnumMap;
import java.util.function.Consumer;

/**
 * The blocks of the world, drawn by the mod's own engine ({@link Engine}) instead of the game. Everything the game says to
 * its world renderer about blocks comes here. Render thread only.
 * <p>
 * If anything fails the game draws the world itself again, for the rest of the session.
 */
public final class Terrain {
	private static Engine engine;
	private static LevelHost host;
	private static TerrainPass pass;
	private static ClientLevel level;
	private static boolean failed, reload;
	/** What the running engine was made with. */
	private static int distance;
	private static String made = "";
	private static float fog = 1e6f;

	/** Handed to the game in place of its own list of sections to draw. */
	public static final ChunkSectionsToRender SECTIONS = new ChunkSectionsToRender(null, new EnumMap<>(ChunkSectionLayer.class), 0, new GpuBufferSlice[0]);

	/** Layers that throw shadows, the solid one first: the others have holes. */
	public static final int[] SHADOWS = {ChunkSectionLayer.SOLID.ordinal(), ChunkSectionLayer.CUTOUT.ordinal()};

	private Terrain() {
	}

	/** Whether the engine draws the world. */
	public static boolean active() {
		return engine != null;
	}

	/** Whether it should. */
	public static boolean wanted() {
		return !failed && Compat.ownTerrain() && DrawChoice.way() != NitrogeniumConfig.DrawWay.GAME && !GamePrograms.absent();
	}

	/** Everything that an engine keeps for its whole life. */
	private static String recipe(Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		return Lighting.running() + " " + DrawChoice.way() + " " + cfg.chunkUpdateThreads + " " + fade(client);
	}

	private static int fade(Minecraft client) {
		// with land behind it a new chunk needs no time to appear
		return FarWorld.wanted() ? 0 : (int) (client.options.chunkSectionFadeInTime().get() * 1000.0);
	}

	/** Before the world is looked at: whether all of it has to be built again, because of a setting or after a failure. */
	public static boolean outdated(boolean ours) {
		if (reload) {
			reload = false;
			return true;
		}
		return ours != wanted() || ours && !made.equals(recipe(Minecraft.getInstance()));
	}

	/** All chunks are built anew. False if the game has to do it. */
	public static boolean restart(ClientLevel level, int distance) {
		if (!wanted()) {
			leave();
			return false;
		}
		reload = false;
		Minecraft client = Minecraft.getInstance();
		String recipe = recipe(client);
		try {
			StillModels.clear();
			Animations.restart();
			if (engine != null && Terrain.level == level && Terrain.distance == distance && made.equals(recipe)) {
				host.renew();
				engine.clear();
				return true;
			}
			leave();
			Engine.Options o = options(client);
			engine = new Engine(slots -> host = new LevelHost(level, slots, o.formats, o.sorted), o, distance, level.getMinSectionY(), level.getSectionsCount());
			pass = new TerrainPass(o.formats);
			Terrain.level = level;
			Terrain.distance = distance;
			made = recipe;
			return true;
		} catch (Throwable t) {
			fail("start", t);
			reload = false; // the caller goes on with the game's own
			return false;
		}
	}

	private static Engine.Options options(Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		EnvironmentInfo env = EnvironmentDetector.get();
		Engine.Options o = new Engine.Options();
		int n = TerrainPass.LAYERS.length;
		boolean light = Lighting.running();
		o.sorted = new boolean[n];
		o.formats = new Format[n];
		for (int i = 0; i < n; i++) {
			o.sorted[i] = TerrainPass.LAYERS[i] == ChunkSectionLayer.TRANSLUCENT;
			o.formats[i] = light || o.sorted[i] ? Format.WIDE : Format.NARROW;
		}
		o.threads = SmartThreads.builders(cfg, env);
		NitrogeniumConfig.DrawWay way = DrawChoice.way();
		o.indirect = way == NitrogeniumConfig.DrawWay.ALL;
		o.single = way == NitrogeniumConfig.DrawWay.SINGLE;
		// a command costs a phone as much as a few hundred corners
		if (env.android()) o.gap = 96;
		if (env.android()) {
			o.firstHeap = 8 << 20;
			o.biggestHeap = 32 << 20;
			o.stream = 8 << 20;
		}
		o.fade = fade(client);
		return o;
	}

	/** The world is gone. */
	public static void leave() {
		Engine e = engine;
		engine = null;
		host = null;
		level = null;
		if (pass != null) pass.forget();
		pass = null;
		if (e != null) e.close();
		Animations.unknown();
	}

	private static void fail(String what, Throwable t) {
		Nitrogenium.LOGGER.error("[Nitrogenium] The world's renderer stopped ({}), the game draws the blocks itself now", what, t);
		Faults.report("terrain");
		failed = reload = true;
		try {
			leave();
		} catch (Throwable again) {
			Nitrogenium.LOGGER.error("[Nitrogenium] and could not clean up", again);
		}
	}

	/** Shaders were compiled again. */
	public static void shadersChanged() {
		if (pass != null) pass.forget();
	}

	// ---- what the game tells ----

	/** Distances in blocks where the fog of this frame hides everything: of the air, and at the edge of the world. */
	public static void fog(float air, float edge) {
		fog = Math.min(air, edge);
	}

	public static void dirty(int x, int y, int z, boolean byPlayer) {
		if (engine != null) engine.dirty(x, y, z, byPlayer);
	}

	/** The sections a changed block can be seen in: its own, and those it touches. */
	public static void dirty(BlockPos pos, boolean byPlayer) {
		if (engine == null) return;
		int x0 = pos.getX() - 1 >> 4, x1 = pos.getX() + 1 >> 4, y0 = pos.getY() - 1 >> 4, y1 = pos.getY() + 1 >> 4, z0 = pos.getZ() - 1 >> 4, z1 = pos.getZ() + 1 >> 4;
		for (int z = z0; z <= z1; z++) for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) engine.dirty(x, y, z, byPlayer);
	}

	public static void chunkArrived(int x, int z) {
		if (engine != null) engine.arrived(x, z);
	}

	public static void chunkLeft(int x, int z) {
		if (engine != null) engine.left(x, z);
	}

	// ---- a frame ----

	/** The camera is known: takes in finished chunks, asks what can be seen, hands out work. */
	public static void look(Camera camera, Frustum frustum, boolean insideBlock) {
		if (engine == null) return;
		Phases.begin(Phases.CHUNKS);
		try {
			Engine.View v = engine.view();
			Vec3 at = camera.position();
			v.x = at.x;
			v.y = at.y;
			v.z = at.z;
			((FrustumAccessor) frustum).nitrogenium$matrix().get(v.matrix);
			v.open = insideBlock;
			v.far = Lighting.running() ? 1e6f : fog;
			v.now = dev.nitrogenium.film.Clock.millis();
			engine.begin();
		} catch (Throwable t) {
			fail("chunks", t);
		} finally {
			Phases.end(Phases.CHUNKS);
		}
	}

	/** Right before the first layer. {@code modelView}: turns positions relative to the camera. */
	public static void arrange(Matrix4fc modelView) {
		if (engine == null) return;
		Phases.begin(Phases.DRAW);
		try {
			pass.view(modelView);
			engine.arrange();
			Animations.shown(engine.animations());
		} catch (Throwable t) {
			fail("draw lists", t);
		} finally {
			Phases.end(Phases.DRAW);
		}
	}

	public static void draw(ChunkSectionLayerGroup group, GpuSampler sampler) {
		if (engine == null) return;
		Phases.begin(Phases.DRAW);
		try {
			pass.draw(engine, group, sampler);
		} catch (Throwable t) {
			fail("drawing", t);
		} finally {
			Phases.end(Phases.DRAW);
		}
	}

	/**
	 * Every block entity in the picture that the game has to draw. The others stand still: they are drawn by
	 * {@link StillModels}.
	 *
	 * @param broken places of blocks that somebody is breaking
	 */
	public static void blockEntities(Vec3 camera, float partial, Long2ObjectMap<?> broken, Consumer<BlockEntity> each) {
		if (engine == null) return;
		BlockEntity[][] all = host.entities;
		Still[][] stills = host.stills;
		StillModels.begin(camera, partial);
		boolean cracks = !broken.isEmpty();
		engine.entities(slot -> {
			BlockEntity[] list = all[slot];
			if (list == null) return;
			Still[] still = stills[slot];
			for (int i = 0; i < list.length; i++) {
				BlockEntity e = list[i];
				if (cracks && broken.containsKey(e.getBlockPos().asLong()) || !StillModels.show(e, still, i)) each.accept(e);
			}
		});
	}

	// ---- questions ----

	public static boolean shows(BlockPos pos) {
		return engine != null && engine.shows(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getY()), SectionPos.blockToSectionCoord(pos.getZ()));
	}

	public static boolean finished() {
		return engine == null || engine.idle();
	}

	/** For shadows and statistics; null while the game draws the world. */
	public static Engine engine() {
		return engine;
	}

	public static int slots() {
		return engine == null ? 0 : engine.grid.slots;
	}

	/** The line of the F3 screen. */
	public static String statistics() {
		if (engine == null) return null;
		long[] bytes = engine.bytes();
		return String.format(java.util.Locale.ROOT, "C: %d/%d D: %d, %dk quads, %d+%d calls, %d/%d MB, +%d", engine.sections(), engine.visibleSections(), distance, engine.quads() / 1000,
				engine.calls(), engine.commands(), bytes[1] >> 20, bytes[0] >> 20, engine.working());
	}

	/** Builds all chunks again. */
	public static void requestReload() {
		reload = true;
	}
}
