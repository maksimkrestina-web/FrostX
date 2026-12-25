package dev.nitrogenium.far;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.compat.Compat;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.Faults;
import dev.nitrogenium.governor.Phases;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.terrain.Terrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * The remembered world behind the chunks the game has: right after these have been drawn, the rest is drawn into a picture
 * with a depth of its own (the game's reaches from the nose to the horizon and is too coarse out there) and put into the
 * frame together with its depth, so that clouds, water, rain and the mod's shaders treat it like any other land.
 * <p>
 * Where a chunk is really drawn is known from {@link Cover}. Render thread.
 */
public final class FarWorld {
	private static final Cover COVER = new Cover();
	private static final Tiles TILES = new Tiles();
	private static final Nodes.Look LOOK = new Nodes.Look(Nodes.WORLD);
	private static final Matrix4f CAMERA = new Matrix4f(), TURN = new Matrix4f(), PROJECTION = new Matrix4f();

	private static RenderPipeline seed, ground, holes, thin, leaves, model, water, sea, compose, composeLit;
	private static GpuTexture color, depth;
	private static GpuTextureView colorView, depthView;
	private static int width, height;
	private static boolean bright;

	/** Decided once per frame, before the fog. */
	private static boolean on, failed;
	private static float reach;
	/** Whether this frame has been given a camera. */
	private static boolean aimed;
	/** With the mod's light: the land of this frame is drawn, its water is still to come. */
	private static boolean dry;
	private static int turn;
	private static byte[] loaded = new byte[0];

	private FarWorld() {
	}

	// ---------------------------------------------------------------- whether

	/** Chunks one can see, 0: switched off. */
	public static int distance() {
		int d = NitrogeniumConfig.get().farDistance;
		return d >= 0 ? d : Far.android() ? 0 : 64;
	}

	/** Whether the settings and this setup allow it. */
	public static boolean wanted() {
		return !failed && distance() > 0 && NitrogeniumConfig.get().rememberWorld && !Compat.SODIUM && !Compat.IRIS;
	}

	/** Translation key of the reason why it cannot run, or null. */
	public static String obstacle() {
		if (failed) return "nitrogenium.status.far_failed";
		if (Compat.SODIUM || Compat.IRIS) return "nitrogenium.status.far_sodium";
		return NitrogeniumConfig.get().rememberWorld ? null : "nitrogenium.status.far_memory";
	}

	/** Whether this frame shows it. */
	public static boolean on() {
		return on;
	}

	/** Blocks one can see in this frame, at least {@code usual}. */
	public static float reach(float usual) {
		return on ? Math.max(usual, reach) : usual;
	}

	/** Seconds a new chunk needs to appear: none, the land behind it is there already. */
	public static boolean noFade() {
		return on;
	}

	// ---------------------------------------------------------------- air

	/**
	 * The game's fog of this frame: colour is left alone, the distances grow with the land. Order: start and end of the air,
	 * start and end of the edge of the world, where the sky has become air.
	 *
	 * @param open the camera is in the air and sees normally
	 */
	public static void fog(float[] f, boolean open) {
		Minecraft client = Minecraft.getInstance();
		int near = client.options.getEffectiveRenderDistance(), far = distance();
		Far.World w = Far.world();
		on = wanted() && far > near && w != null && w.ready() && client.level == w.level && open && f[1] > near * 16 && f[1] >= 300f;
		aimed = false;
		if (!on) return;
		reach = far * 16f;
		float thick = switch (NitrogeniumConfig.get().farHaze) {
			case OFF -> 0f;
			case LIGHT -> 2.6f;
			case NORMAL -> 1.55f;
			case THICK -> 1.0f;
		};
		// rain and the like bring the game's own end nearer: ours too
		float weather = Math.min(1f, f[1] / 1024f);
		if (thick == 0f) {
			f[0] = f[0] >= 0f ? 1e8f : f[0];
			f[1] = 2e8f;
		} else {
			f[1] = Math.max(f[1], reach * thick * weather);
		}
		f[2] = 1e8f;
		f[3] = 2e8f;
		// the sky as it looks to somebody who sees that far
		if (f.length > 4) f[4] = Math.max(f[4], Math.min(512f, reach));
	}

	// ---------------------------------------------------------------- a frame

	/** The camera of the frame: how the game turns the world, and how it brings it to the screen. */
	public static void aim(Matrix4f turn, Matrix4f projection) {
		TURN.set(turn);
		PROJECTION.set(projection);
		aimed = true;
	}

	private static void pipelines() {
		RenderPipeline.Snippet s = RenderPipeline.builder(Tiles.pipeline("far/world")).withFragmentShader(Tiles.id("far/field")).withUniform("Fog", UniformType.UNIFORM_BUFFER)
				.withSampler("Pictures").withSampler("Light").withShaderDefine("PAINTED").buildSnippet();
		RenderPipeline.Snippet real = RenderPipeline.builder(Tiles.modelPipeline("far/model")).withFragmentShader(Tiles.id("far/field")).withUniform("Fog", UniformType.UNIFORM_BUFFER)
				.withSampler("Atlas").withSampler("Light").withSampler("Near").withShaderDefine("PAINTED").withShaderDefine("HOLES").withShaderDefine("MODEL").buildSnippet();
		ground = RenderPipeline.builder(s).withLocation(Tiles.id("pipeline/field_ground")).withoutBlend().build();
		holes = RenderPipeline.builder(s).withLocation(Tiles.id("pipeline/field_holes")).withSampler("Near").withShaderDefine("HOLES").withoutBlend().build();
		thin = RenderPipeline.builder(s).withLocation(Tiles.id("pipeline/field_thin")).withSampler("Near").withShaderDefine("HOLES").withShaderDefine("THIN").withCull(false).withoutBlend().build();
		leaves = RenderPipeline.builder(s).withLocation(Tiles.id("pipeline/field_leaves")).withSampler("Near").withShaderDefine("HOLES").withShaderDefine("THIN").withoutBlend().build();
		water = RenderPipeline.builder(s).withLocation(Tiles.id("pipeline/field_water")).withSampler("Near").withShaderDefine("HOLES").withShaderDefine("WATER").withBlend(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA).build();
		sea = RenderPipeline.builder(s).withLocation(Tiles.id("pipeline/field_sea")).withSampler("Near").withShaderDefine("HOLES").withShaderDefine("SEA").withShaderDefine("WATER").withoutBlend().build();
		model = RenderPipeline.builder(real).withLocation(Tiles.id("pipeline/field_model")).withoutBlend().build();
		RenderPipeline.Snippet full = RenderPipeline.builder().withVertexShader(Tiles.id("far/finish")).withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
				.withUniform("FarView", UniformType.UNIFORM_BUFFER).withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST).withDepthWrite(true).withCull(false).buildSnippet();
		seed = RenderPipeline.builder(full).withLocation(Tiles.id("pipeline/field_seed")).withFragmentShader(Tiles.id("far/seed")).withSampler("Depth").withSampler("Near").withoutBlend().build();
		compose = RenderPipeline.builder(full).withLocation(Tiles.id("pipeline/field_compose")).withFragmentShader(Tiles.id("far/compose")).withSampler("Color").withSampler("Depth")
				.withBlend(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA).build();
		composeLit = RenderPipeline.builder(full).withLocation(Tiles.id("pipeline/field_compose_lit")).withFragmentShader(Tiles.id("far/compose")).withSampler("Color").withSampler("Depth")
				.withShaderDefine("LIT").withoutBlend().build();
	}

	static final int[] KINDS = {Tiles.SOLID, Tiles.SOLID, Tiles.MODEL, Tiles.LEAVES, Tiles.THIN, Tiles.WATER};
	/** How the game reads the textures of its blocks in this frame. */
	private static GpuSampler sampler;

	public static void sampler(GpuSampler s) {
		sampler = s;
	}

	static GpuTextureView blocks(Minecraft client) {
		return client.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView();
	}

	private static void targets(int w, int h, boolean light) {
		if (width == w && height == h && bright == light && color != null) return;
		release();
		width = w;
		height = h;
		bright = light;
		GpuDevice d = RenderSystem.getDevice();
		int use = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC;
		color = d.createTexture(() -> "nitrogenium field color", use, TextureFormat.RGBA8, w, h, 1, 1);
		if (light) Lighting.makeBright(color, w, h);
		colorView = d.createTextureView(color);
		depth = d.createTexture(() -> "nitrogenium field depth", use, TextureFormat.DEPTH32, w, h, 1, 1);
		depthView = d.createTextureView(depth);
	}

	private static void release() {
		if (color == null) return;
		colorView.close();
		depthView.close();
		color.close();
		depth.close();
		color = depth = null;
		colorView = depthView = null;
	}

	/** The solid blocks of the near world have been drawn. */
	public static void draw(List<SectionRenderDispatcher.RenderSection> visible) {
		dry = false;
		if (!on || !aimed) {
			if (!wanted() && color != null) release();
			return;
		}
		Phases.begin(Phases.DRAW);
		try {
			paint(Minecraft.getInstance(), visible);
		} catch (Throwable t) {
			Nitrogenium.LOGGER.error("[Nitrogenium] The far world is switched off", t);
			Faults.report("far");
			failed = true;
			on = false;
		} finally {
			Phases.end(Phases.DRAW);
		}
	}

	/** What the game really draws: from the engine, or, if the game draws the blocks, from its list of sections. */
	private static void cover(Minecraft client, Vec3 at, List<SectionRenderDispatcher.RenderSection> visible) {
		drawn(client, at, visible);
		COVER.end();
	}

	private static void drawn(Minecraft client, Vec3 at, List<SectionRenderDispatcher.RenderSection> visible) {
		int cx = SectionPos.posToSectionCoord(at.x), cz = SectionPos.posToSectionCoord(at.z), d = client.options.getEffectiveRenderDistance();
		COVER.begin(cx, cz, d);
		if (Terrain.active()) {
			Terrain.engine().columns(COVER::set);
			return;
		}
		int n = d * 2 + 3;
		if (loaded.length < n * n) loaded = new byte[n * n];
		var chunks = client.level.getChunkSource();
		for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) loaded[z * n + x] = (byte) (chunks.hasChunk(cx - d - 1 + x, cz - d - 1 + z) ? 1 : 0);
		for (int z = 1; z < n - 1; z++) {
			for (int x = 1; x < n - 1; x++) {
				int all = 0;
				for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) all += loaded[(z + j) * n + x + i];
				int wx = cx - d - 1 + x, wz = cz - d - 1 + z;
				if (all == 9 && net.minecraft.server.level.ChunkTrackingView.isInViewDistance(cx, cz, d, wx, wz)) COVER.set(wx, wz, true);
			}
		}
		if (visible != null) {
			for (SectionRenderDispatcher.RenderSection s : visible) {
				if (s.getSectionMesh() == CompiledSectionMesh.UNCOMPILED) COVER.set(SectionPos.x(s.getSectionNode()), SectionPos.z(s.getSectionNode()), false);
			}
		}
	}

	private static void paint(Minecraft client, List<SectionRenderDispatcher.RenderSection> visible) {
		Far.World w = Far.world();
		if (w == null || !w.ready()) return;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		boolean light = Lighting.drawing(), phone = Far.android();
		if (seed == null) pipelines();
		RenderTarget main = client.getMainRenderTarget();
		targets(main.width, main.height, light);
		Vec3 at = client.gameRenderer.getMainCamera().position();
		cover(client, at, visible);
		if (w.roof) Nodes.cut(9999);

		// the game's projection with near and far planes of our own; everything else in it (view bobbing, nausea, jitter) stays
		float near = COVER.openHere() ? 0.1f : 2f, far = reach * 1.5f + 512f, a = -(far + near) / (far - near), b = -2f * far * near / (far - near);
		Matrix4f p = new Matrix4f(PROJECTION);
		p.m02(-a * p.m03()).m12(-a * p.m13()).m22(-a * p.m23()).m32(-a * p.m33() + b);
		p.mul(TURN, CAMERA);

		LOOK.x = at.x;
		LOOK.y = at.y;
		LOOK.z = at.z;
		LOOK.focal = main.height / 2f * Math.abs(PROJECTION.m11());
		LOOK.coarse = switch (cfg.farDetail) {
			case LOW -> 6.5f;
			case MEDIUM -> 2.8f;
			case HIGH -> 1.7f;
			case ULTRA -> 1.1f;
		} * main.height / 1080f;
		LOOK.far = reach;
		LOOK.cover = COVER;
		LOOK.around = true;
		LOOK.smooth = cfg.farSmooth;
		LOOK.budget = (long) budget() << 20;
		LOOK.aim(CAMERA);
		LOOK.fine = client.options.getEffectiveRenderDistance() * 16f + 16 * switch (cfg.farDetail) {
			case LOW -> 2;
			case MEDIUM -> 5;
			case HIGH -> 9;
			case ULTRA -> 14;
		};
		int things = (cfg.farPlants != NitrogeniumConfig.FarPlants.OFF ? Shell.PLANTS : 0) | (cfg.farShapes ? Shell.SHAPES : 0);
		float grass = switch (cfg.farPlants) {
			case OFF, NEAR -> 12 * 16f;
			case FAR -> 24 * 16f;
		} + client.options.getEffectiveRenderDistance() * 16f;
		LOOK.things = things;
		LOOK.thin = grass;
		Nodes.choose(w, LOOK);
		if (Nodes.DRAWN.isEmpty()) return;

		float gameFar = client.gameRenderer.getDepthFar();
		ByteBuffer u = TILES.begin();
		CAMERA.get(0, u);
		CAMERA.invert(p).get(64, u);
		u.position(128);
		u.putFloat(0.05f).putFloat(gameFar).putFloat(cfg.farCorners && !light ? 1f : 0f).putFloat(switch (cfg.farBlur) {
			case OFF -> 0f;
			case LIGHT -> main.height / 1080f * 5f;
			case STRONG -> main.height / 1080f * 13f;
		});
		u.putFloat(client.options.getEffectiveRenderDistance() * 16f).putFloat(0f).putFloat(grass).putFloat(reach);
		double around = Cover.SIDE * 16;
		u.putFloat((float) (at.x - Math.floor(at.x / around) * around)).putFloat((float) (at.z - Math.floor(at.z / around) * around)).putFloat(LOOK.fine).putFloat(near);
		u.putFloat(0f).putFloat(0f).putFloat(0f).putFloat(far);
		u.putFloat(1f / Math.abs(PROJECTION.m00())).putFloat(1f / Math.abs(PROJECTION.m11())).putFloat(main.width).putFloat(main.height);
		u.putFloat((System.nanoTime() / 1_000_000L % 3_600_000L) / 1000f)
				// how far the water mirrors the land; with averaged frames every frame takes other points
				.putFloat(client.options.getEffectiveRenderDistance() * 16f + (cfg.farWater ? 400f : 48f)).putFloat(light && Lighting.settings().smoothEdges ? (turn++ & 63) * 0.618034f % 1f : 0f).putFloat(1f);
		TILES.end(at.x, at.y, at.z);

		CommandEncoder c = RenderSystem.getDevice().createCommandEncoder();
		GpuTextureView atlas = Pictures.view(), mask = COVER.view(), lightmap = client.gameRenderer.lightTexture().getTextureView();
		var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
		var small = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, true);
		try (RenderPass pass = c.createRenderPass(() -> "nitrogenium far world", colorView, OptionalInt.of(0), depthView, OptionalDouble.of(1.0))) {
			// where the near world is, nothing far can be seen: the depth there says so at once
			pass.setPipeline(seed);
			pass.setUniform("FarView", TILES.view());
			pass.bindTexture("Depth", main.getDepthTextureView(), nearest);
			pass.bindTexture("Near", mask, nearest);
			pass.draw(0, 3);
			// whole fields, those with parts missing, real models, leaves with holes, simple plants, water
			for (int i = 0; i < 6; i++) {
				if (i == 4 && things == 0 || i == 5 && light) continue;
				pass.setPipeline(i == 0 ? ground : i == 1 ? holes : i == 2 ? model : i == 3 ? leaves : i == 4 ? thin : water);
				TILES.bind(pass);
				pass.setUniform("Fog", RenderSystem.getShaderFog());
				if (i == 2) pass.bindTexture("Atlas", blocks(client), sampler != null ? sampler : small);
				else pass.bindTexture("Pictures", atlas, small);
				pass.bindTexture("Light", lightmap, nearest);
				if (i > 0) pass.bindTexture("Near", mask, nearest);
				TILES.draw(pass, KINDS[i], i < 2 ? i : 2, i == 4 ? grass : 1e9f, true, at.x, at.y, at.z, things | (i == 2 || i == 3 ? Shell.SHAPES : 0));
			}
		}
		try (RenderPass pass = c.createRenderPass(() -> "nitrogenium far world into the frame", main.getColorTextureView(), OptionalInt.empty(), main.getDepthTextureView(), OptionalDouble.empty())) {
			pass.setPipeline(light ? composeLit : compose);
			pass.setUniform("FarView", TILES.view());
			pass.bindTexture("Color", colorView, nearest);
			pass.bindTexture("Depth", depthView, nearest);
			pass.draw(0, 3);
		}
		dry = light;
	}

	/** The fields around a place as the far world shows them, without those the game's chunks cover. */
	static void around(double x, double z, float reach, List<Nodes.Node> to) {
		Nodes.around(LOOK, x, z, Math.min(reach, FarWorld.reach), to);
	}

	/** The solid world is finished with sky and air, the water nearby follows: the far water, which looks into the picture too. */
	public static void water() {
		if (!dry) return;
		dry = false;
		RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
		if (!on || !Lighting.drawing() || main.width != width || main.height != height) return;
		Phases.begin(Phases.DRAW);
		try {
			Vec3 at = Minecraft.getInstance().gameRenderer.getMainCamera().position();
			var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
			try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "nitrogenium far water", main.getColorTextureView(), OptionalInt.empty(), depthView, OptionalDouble.empty())) {
				pass.setPipeline(sea);
				TILES.bind(pass);
				pass.setUniform("Fog", RenderSystem.getShaderFog());
				pass.bindTexture("Pictures", Pictures.view(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, true));
				pass.bindTexture("Light", Minecraft.getInstance().gameRenderer.lightTexture().getTextureView(), nearest);
				pass.bindTexture("Near", COVER.view(), nearest);
				TILES.draw(pass, Tiles.SEA, 2, 1e9f, true, at.x, at.y, at.z);
			}
		} catch (Throwable t) {
			Nitrogenium.LOGGER.error("[Nitrogenium] The far world is switched off", t);
			Faults.report("far");
			failed = true;
			on = false;
		} finally {
			Phases.end(Phases.DRAW);
		}
	}

	/** Megabytes of video memory for shapes. */
	public static int budget() {
		int m = NitrogeniumConfig.get().farMemory;
		return m > 0 ? m : Far.android() ? 96 : distance() > 128 ? 768 : 384;
	}

	// ---------------------------------------------------------------- questions

	/** Blocks from there to the far land in that direction, -1 if there is only sky. */
	public static int range(Vec3 eye, Vec3 way) {
		if (!on) return -1;
		for (double d = 24; d < reach; d += Math.max(1, d * 0.006)) {
			int ground = Nodes.ground(eye.x + way.x * d, eye.z + way.z * d, Integer.MIN_VALUE);
			if (ground != Integer.MIN_VALUE && eye.y + way.y * d <= ground) return (int) Math.round(d);
		}
		return -1;
	}

	/** Everything in view is there as finely as it should be. */
	public static boolean settled() {
		return !on || Nodes.settled(Nodes.WORLD);
	}

	public static String state() {
		return on ? Nodes.state(Nodes.WORLD) + ", " + TILES.calls + " calls, " + COVER.count() + " near chunks" : "off" + (failed ? " (failed)" : "");
	}

	/** How much of the land within that many chunks is known, 0 to 1. */
	public static double known(int chunks) {
		Far.World w = Far.world();
		var player = Minecraft.getInstance().player;
		if (w == null || !w.ready() || player == null) return 0;
		int cx = player.getBlockX() >> 4, cz = player.getBlockZ() >> 4, all = 0, there = 0;
		for (int z = -chunks; z <= chunks; z += 4) {
			for (int x = -chunks; x <= chunks; x += 4) {
				if (x * x + z * z > chunks * chunks) continue;
				all++;
				if (!w.store.get(0, cx + x >> 2, cz + z >> 2).isEmpty()) there++;
			}
		}
		return all == 0 ? 0 : (double) there / all;
	}
}
