package dev.nitrogenium.far;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.nio.ByteBuffer;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/** Draws the remembered world from any place into a picture of its own: the 3D map, and a small round one for the corner of the screen. Render thread. */
final class FarView {
	/** Points of the screen a block may cover before a finer level is used. */
	private static final float COARSE = 1.7f, COARSE_PHONE = 3f;
	private static final int SHADOW = 2048;
	/** A camera: where it is, where it looks (degrees, as the game counts them), how wide. */
	static final class Eye {
		double x, y, z;
		float yaw, pitch, fov = 50f, far = 4000f;
		/** Nothing nearer than that is drawn: it has to be closer than the ground below. */
		float near = 0.05f;
	}

	private static Boolean phone;

	private static RenderPipeline ground, holes, model, leaves, thin, water, shade, finish, round;
	/** What has been compiled ahead of time. */
	private static int compiled;

	static final FarView MAP = new FarView("far", Nodes.MAP), SMALL = new FarView("far_small", Nodes.SMALL);

	private GpuTexture color, depth, done, shadowColor, shadowDepth;
	private GpuTextureView colorView, depthView, doneView, shadowColorView, shadowDepthView;
	private int width, height;
	private final Tiles tiles = new Tiles();
	private final Nodes.Look look;
	private final boolean disc;

	private final Matrix4f turn = new Matrix4f(), sunView = new Matrix4f();
	/** From places around the camera to the finished picture. */
	final Matrix4f all = new Matrix4f();
	/** The finished picture under a name the interface can draw. */
	final Identifier id;

	private static final class Picture extends AbstractTexture {
		void set(GpuTexture t, GpuTextureView v) {
			texture = t;
			textureView = v;
			sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		}

		@Override
		public void close() { // they belong to this class
			texture = null;
			textureView = null;
		}
	}

	private Picture picture;

	private FarView(String name, int view) {
		id = Identifier.fromNamespaceAndPath(Nitrogenium.MOD_ID, name);
		look = new Nodes.Look(view);
		disc = view == Nodes.SMALL;
	}

	private static boolean phone() {
		if (phone == null) phone = Far.android();
		return phone;
	}

	private static void pipelines() {
		RenderPipeline.Snippet s = Tiles.pipeline("far/world"), lit = RenderPipeline.builder(s).withFragmentShader(Tiles.id("far/world")).withSampler("Pictures").withSampler("Shadows").withSampler("Near").buildSnippet();
		ground = RenderPipeline.builder(lit).withLocation(Tiles.id("pipeline/far_ground")).withoutBlend().build();
		holes = RenderPipeline.builder(lit).withLocation(Tiles.id("pipeline/far_holes")).withShaderDefine("HOLES").withoutBlend().build();
		thin = RenderPipeline.builder(lit).withLocation(Tiles.id("pipeline/far_thin")).withShaderDefine("HOLES").withShaderDefine("THIN").withCull(false).withoutBlend().build();
		leaves = RenderPipeline.builder(lit).withLocation(Tiles.id("pipeline/far_leaves")).withShaderDefine("HOLES").withShaderDefine("THIN").withoutBlend().build();
		model = RenderPipeline.builder(Tiles.modelPipeline("far/model")).withFragmentShader(Tiles.id("far/world")).withSampler("Atlas").withSampler("Shadows").withSampler("Near").withLocation(Tiles.id("pipeline/far_model"))
				.withShaderDefine("HOLES").withShaderDefine("MODEL").withoutBlend().build();
		water = RenderPipeline.builder(lit).withLocation(Tiles.id("pipeline/far_water")).withShaderDefine("HOLES").withShaderDefine("WATER").withBlend(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA).build();
		shade = RenderPipeline.builder(s).withLocation(Tiles.id("pipeline/far_shade")).withFragmentShader(Tiles.id("far/shade")).withShaderDefine("SHADE").withoutBlend().withColorWrite(false).build();
		finish = RenderPipeline.builder().withLocation(Tiles.id("pipeline/far_finish")).withVertexShader(Tiles.id("far/finish")).withFragmentShader(Tiles.id("far/finish"))
				.withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES).withUniform("FarView", UniformType.UNIFORM_BUFFER).withSampler("Color").withSampler("Depth")
				.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST).withDepthWrite(false).withoutBlend().build();
		round = RenderPipeline.builder().withLocation(Tiles.id("pipeline/far_round")).withVertexShader(Tiles.id("far/finish")).withFragmentShader(Tiles.id("far/finish")).withShaderDefine("ROUND")
				.withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES).withUniform("FarView", UniformType.UNIFORM_BUFFER).withSampler("Color").withSampler("Depth")
				.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST).withDepthWrite(false).withoutBlend().build();
	}

	/** Compiles one shader after the other while the world is being loaded, so that the map does not stop the game when it opens. */
	static void prepare() {
		if (compiled >= 7) return;
		if (ground == null) pipelines();
		RenderPipeline p = switch (compiled++) {
			case 0 -> ground;
			case 1 -> holes;
			case 2 -> thin;
			case 3 -> water;
			case 4 -> phone() ? finish : shade;
			case 5 -> finish;
			default -> round;
		};
		RenderSystem.getDevice().precompilePipeline(p);
	}

	private void targets(int w, int h) {
		if (width == w && height == h && color != null) return;
		freeTargets();
		width = w;
		height = h;
		GpuDevice d = RenderSystem.getDevice();
		int use = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC;
		int k = scale(w, h);
		color = d.createTexture(() -> "nitrogenium far color", use, TextureFormat.RGBA8, w * k, h * k, 1, 1);
		colorView = d.createTextureView(color);
		depth = d.createTexture(() -> "nitrogenium far depth", use, TextureFormat.DEPTH32, w * k, h * k, 1, 1);
		depthView = d.createTextureView(depth);
		done = d.createTexture(() -> "nitrogenium far picture", use, TextureFormat.RGBA8, w, h, 1, 1);
		doneView = d.createTextureView(done);
		if (shadowDepth == null && !phone() && !disc) {
			shadowColor = d.createTexture(() -> "nitrogenium far shadow color", use, TextureFormat.RGBA8, SHADOW, SHADOW, 1, 1);
			shadowColorView = d.createTextureView(shadowColor);
			shadowDepth = d.createTexture(() -> "nitrogenium far shadow depth", use, TextureFormat.DEPTH32, SHADOW, SHADOW, 1, 1);
			shadowDepthView = d.createTextureView(shadowDepth);
		}
		if (picture == null) {
			picture = new Picture();
			picture.set(done, doneView);
			net.minecraft.client.Minecraft.getInstance().getTextureManager().register(id, picture);
		}
		picture.set(done, doneView);
	}

	/** Four points for one where there is power for it: the edges of far blocks would crawl otherwise. */
	private int scale(int w, int h) {
		return phone() || disc && w > 300 || (long) w * h > 2560L * 1600L ? 1 : 2;
	}

	private void freeTargets() {
		for (GpuTextureView v : new GpuTextureView[]{colorView, depthView, doneView}) if (v != null) v.close();
		for (GpuTexture t : new GpuTexture[]{color, depth, done}) if (t != null) t.close();
		color = depth = done = null;
		colorView = depthView = doneView = null;
		width = height = 0;
	}

	/** The map has been closed: what it drew with is given back, a part of the meshes too. */
	void close() {
		freeTargets();
		for (GpuTextureView v : new GpuTextureView[]{shadowColorView, shadowDepthView}) if (v != null) v.close();
		for (GpuTexture t : new GpuTexture[]{shadowColor, shadowDepth}) if (t != null) t.close();
		shadowColor = shadowDepth = null;
		shadowColorView = shadowDepthView = null;
		if (picture != null) {
			net.minecraft.client.Minecraft.getInstance().getTextureManager().release(id);
			picture = null;
		}
		if (!disc && !FarWorld.wanted()) Nodes.thin(phone() ? 16L << 20 : 64L << 20);
	}

	// ---------------------------------------------------------------- the picture

	/** The way the camera sees, without its place. */
	static Matrix4f turn(Matrix4f to, Eye e) {
		return to.rotationX((float) Math.toRadians(e.pitch)).rotateY((float) Math.toRadians(e.yaw + 180f));
	}

	/**
	 * Draws what the eye sees; afterwards it can be found under {@link #id}, transparent where there is nothing.
	 *
	 * @param sun  from where it shines, length 1; @param light sun, sky and lamps: red, green, blue of each
	 * @param tx   what is looked at, for the shadows, with {@code reach} blocks around it
	 */
	boolean draw(Far.World w, Eye e, int w0, int h0, Vector3f sun, float[] light, double tx, double ty, double tz, float reach) {
		return draw(w, e, w0, h0, sun, light, tx, ty, tz, reach, false);
	}

	/** @param quiet only gets things ready: what is missing is made, nothing is drawn */
	boolean draw(Far.World w, Eye e, int w0, int h0, Vector3f sun, float[] light, double tx, double ty, double tz, float reach, boolean quiet) {
		if (!w.ready()) return false;
		if (ground == null) pipelines();
		targets(w0, h0);
		int k = scale(w0, h0);
		float tan = (float) Math.tan(Math.toRadians(e.fov) / 2), near = e.near;
		turn(turn, e);
		all.setPerspective((float) Math.toRadians(e.fov), (float) w0 / h0, near, e.far * 1.2f).mul(turn);
		look.x = e.x;
		look.y = e.y;
		look.z = e.z;
		look.focal = h0 / 2f / tan;
		look.coarse = disc ? phone() ? 6f : 3f : phone() ? COARSE_PHONE : COARSE;
		look.things = disc || plants() == 0f ? 0 : Shell.PLANTS | Shell.SHAPES;
		look.thin = plants();
		look.far = e.far;
		look.smooth = !disc && NitrogeniumConfig.get().farSmooth;
		look.budget = phone() ? 96L << 20 : 384L << 20;
		look.aim(all);
		Nodes.choose(w, look);

		if (quiet) return true;

		// the sun's view: a box around what is looked at, moving in whole points so that shadows stand still
		boolean shadows = shadowDepth != null && sun.y > 0.05f;
		float side = Math.min(reach * 1.4f, 3000f);
		sunView.identity();
		if (shadows) {
			sunView.setOrtho(-side, side, -side, side, -side * 2f - 600f, side * 2f + 600f).mul(new Matrix4f().setLookAt(0f, 0f, 0f, -sun.x, -sun.y, -sun.z, 0f, 0f, 1f));
			Vector3f at = sunView.transformPosition(new Vector3f((float) (tx - e.x), (float) (ty - e.y), (float) (tz - e.z)));
			Vector3f zero = new Matrix4f(sunView).transformPosition(new Vector3f((float) (-e.x % 4096), (float) -e.y, (float) (-e.z % 4096)));
			float point = 2f / SHADOW;
			sunView.translateLocal(-at.x, -at.y, -at.z);
			sunView.translateLocal(-rest(zero.x - at.x, point), -rest(zero.y - at.y, point), 0f);
		}

		ByteBuffer u = tiles.begin();
		all.get(0, u);
		sunView.get(64, u);
		u.position(128);
		u.putFloat(sun.x).putFloat(sun.y).putFloat(sun.z).putFloat(shadows ? 1f : 0f);
		for (int i = 0; i < 9; i++) {
			u.putFloat(light[i]);
			if (i % 3 == 2) u.putFloat(i == 2 ? e.far : i == 5 ? near : e.far * 1.2f);
		}
		u.putFloat(tan * w0 / h0).putFloat(tan).putFloat(w0 * k).putFloat(h0 * k);
		u.putFloat((System.nanoTime() / 1_000_000L % 3_600_000L) / 1000f).putFloat(reach).putFloat(side * 2f / SHADOW).putFloat(k);
		tiles.end(e.x, e.y, e.z);
		CommandEncoder c = RenderSystem.getDevice().createCommandEncoder();
		GpuTextureView atlas = Pictures.view();

		if (shadows) {
			try (RenderPass p = c.createRenderPass(() -> "nitrogenium far shadows", shadowColorView, OptionalInt.empty(), shadowDepthView, OptionalDouble.of(1.0))) {
				p.setPipeline(shade);
				tiles.bind(p);
				tiles.draw(p, Tiles.SOLID, 2, 1e9f, false, 0, 0, 0);
			}
		}
		var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
		var small = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, true);
		try (RenderPass p = c.createRenderPass(() -> "nitrogenium far", colorView, OptionalInt.of(0), depthView, OptionalDouble.of(1.0))) {
			for (int i = 0; i < 6; i++) {
				if (i == 4 && look.things == 0) continue;
				p.setPipeline(i == 0 ? ground : i == 1 ? holes : i == 2 ? model : i == 3 ? leaves : i == 4 ? thin : water);
				tiles.bind(p);
				if (i == 2) p.bindTexture("Atlas", FarWorld.blocks(net.minecraft.client.Minecraft.getInstance()), small);
				else p.bindTexture("Pictures", atlas, small);
				p.bindTexture("Shadows", shadowDepthView != null ? shadowDepthView : atlas, nearest);
				p.bindTexture("Near", atlas, small);
				tiles.draw(p, FarWorld.KINDS[i], i < 2 ? i : 2, i == 4 ? look.thin : 1e9f, true, e.x, e.y, e.z, i == 2 || i == 3 ? look.things | Shell.SHAPES : look.things);
			}
		}
		try (RenderPass p = c.createRenderPass(() -> "nitrogenium far finish", doneView, OptionalInt.empty())) {
			p.setPipeline(disc ? round : finish);
			p.setUniform("FarView", tiles.view());
			p.bindTexture("Color", colorView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
			p.bindTexture("Depth", depthView, nearest);
			p.draw(0, 3);
		}
		return true;
	}

	/** How far grass and fences are drawn on the map, in blocks. */
	private static float plants() {
		return switch (NitrogeniumConfig.get().mapPlants) {
			case OFF -> 0f;
			case NEAR -> 320f;
			case FAR -> 800f;
		};
	}

	/** What is left when a number is brought to whole steps. */
	private static float rest(float v, float step) {
		return v - Math.round(v / step) * step;
	}

	// ---------------------------------------------------------------- light

	/** Light of the hour: where from, and sun, sky, lamps. */
	static void light(net.minecraft.client.multiplayer.ClientLevel level, Vector3f sun, float[] l, int[] sky) {
		if (!level.dimensionType().hasSkyLight()) {
			sun.set(0.45f, 0.8f, -0.4f).normalize();
			boolean end = level.dimension() == net.minecraft.world.level.Level.END;
			set(l, end ? new float[]{0.75f, 0.65f, 0.95f, 0.5f, 0.42f, 0.68f, 1.6f, 1.2f, 0.9f} : new float[]{0.95f, 0.6f, 0.42f, 0.72f, 0.5f, 0.42f, 1.8f, 1.1f, 0.5f});
			sky[0] = end ? 0xFF0B0713 : 0xFF1A0605;
			sky[1] = end ? 0xFF1C1430 : 0xFF3A110C;
			return;
		}
		// the sun is up from 23215 to 12786
		double t = (level.getDayTime() + 785) % 24000L, a = t < 13571 ? t / 13571 * Math.PI : Math.PI + (t - 13571) / 10429 * Math.PI;
		float up = (float) Math.sin(a), day = step(-0.08f, 0.28f, up);
		boolean moon = up < -0.04f;
		sun.set((float) Math.cos(a) * (moon ? -1 : 1) + 0.25f, Math.max(0.12f, Math.abs(up)), -0.55f).normalize();
		float warm = 1f - step(0.05f, 0.5f, up), rain = 1f - level.getRainLevel(1f) * 0.6f;
		float s = moon ? 0.3f * step(0.04f, 0.3f, -up) : 1.75f * step(-0.04f, 0.2f, up) * rain;
		set(l, new float[]{s * (moon ? 0.62f : 1.08f), s * (moon ? 0.78f : 1f - warm * 0.32f), s * (moon ? 1.2f : 0.88f - warm * 0.5f),
				0.085f + 0.465f * day, 0.115f + 0.53f * day, 0.2f + 0.6f * day, 2.4f, 1.5f, 0.72f});
		sky[0] = blend(0xFF04060D, 0xFF3F7CC6, day * rain);
		sky[1] = blend(0xFF121A2E, warm > 0f && day > 0f ? blend(0xFFC4DFF3, 0xFFF0A878, warm) : 0xFFC4DFF3, day * rain);
	}

	private static void set(float[] to, float[] from) {
		System.arraycopy(from, 0, to, 0, 9);
	}

	static float step(float a, float b, float v) {
		float t = Math.max(0f, Math.min(1f, (v - a) / (b - a)));
		return t * t * (3 - 2 * t);
	}

	private static int blend(int a, int b, float t) {
		int out = 0xFF;
		for (int s = 16; s >= 0; s -= 8) out = out << 8 | Math.round((a >> s & 255) + ((b >> s & 255) - (a >> s & 255)) * t);
		return out;
	}
}
