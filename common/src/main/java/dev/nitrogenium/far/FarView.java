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

/** Draws the remembered world from any place into a picture of its own: the 3D map. Render thread. */
final class FarView {
	/** Points of the screen a block may cover before a finer level is used. */
	private static final float COARSE = 1.7f, COARSE_PHONE = 3f;
	private static final int SHADOW = 2048;
	/** Grass and fences are drawn up to here, in blocks. */
	private static final float THIN = 260f;

	/** A camera: where it is, where it looks (degrees, as the game counts them), how wide. */
	static final class Eye {
		double x, y, z;
		float yaw, pitch, fov = 50f, far = 4000f;
	}

	private static Boolean phone;

	private static RenderPipeline ground, holes, thin, water, shade, finish;
	private static GpuTexture color, depth, done, shadowColor, shadowDepth;
	private static GpuTextureView colorView, depthView, doneView, shadowColorView, shadowDepthView;
	private static int width, height;
	private static final Tiles TILES = new Tiles();
	private static final Nodes.Look LOOK = new Nodes.Look();

	private static final Matrix4f TURN = new Matrix4f(), ALL = new Matrix4f(), SUN = new Matrix4f();
	/** The finished picture under a name the interface can draw. */
	static final Identifier ID = Identifier.fromNamespaceAndPath(Nitrogenium.MOD_ID, "far");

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

	private static Picture picture;

	private FarView() {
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
		water = RenderPipeline.builder(lit).withLocation(Tiles.id("pipeline/far_water")).withShaderDefine("HOLES").withShaderDefine("WATER").withBlend(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA).build();
		shade = RenderPipeline.builder(s).withLocation(Tiles.id("pipeline/far_shade")).withFragmentShader(Tiles.id("far/shade")).withShaderDefine("SHADE").withoutBlend().withColorWrite(false).build();
		finish = RenderPipeline.builder().withLocation(Tiles.id("pipeline/far_finish")).withVertexShader(Tiles.id("far/finish")).withFragmentShader(Tiles.id("far/finish"))
				.withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES).withUniform("FarView", UniformType.UNIFORM_BUFFER).withSampler("Color").withSampler("Depth")
				.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST).withDepthWrite(false).withoutBlend().build();
	}

	private static void targets(int w, int h) {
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
		if (shadowDepth == null && !phone()) {
			shadowColor = d.createTexture(() -> "nitrogenium far shadow color", use, TextureFormat.RGBA8, SHADOW, SHADOW, 1, 1);
			shadowColorView = d.createTextureView(shadowColor);
			shadowDepth = d.createTexture(() -> "nitrogenium far shadow depth", use, TextureFormat.DEPTH32, SHADOW, SHADOW, 1, 1);
			shadowDepthView = d.createTextureView(shadowDepth);
		}
		if (picture == null) {
			picture = new Picture();
			picture.set(done, doneView);
			net.minecraft.client.Minecraft.getInstance().getTextureManager().register(ID, picture);
		}
		picture.set(done, doneView);
	}

	/** Four points for one where there is power for it: the edges of far blocks would crawl otherwise. */
	private static int scale(int w, int h) {
		return phone() || (long) w * h > 2560L * 1600L ? 1 : 2;
	}

	private static void freeTargets() {
		for (GpuTextureView v : new GpuTextureView[]{colorView, depthView, doneView}) if (v != null) v.close();
		for (GpuTexture t : new GpuTexture[]{color, depth, done}) if (t != null) t.close();
		color = depth = done = null;
		colorView = depthView = doneView = null;
		width = height = 0;
	}

	/** The map has been closed: what it drew with is given back, a part of the meshes too. */
	static void close() {
		freeTargets();
		for (GpuTextureView v : new GpuTextureView[]{shadowColorView, shadowDepthView}) if (v != null) v.close();
		for (GpuTexture t : new GpuTexture[]{shadowColor, shadowDepth}) if (t != null) t.close();
		shadowColor = shadowDepth = null;
		shadowColorView = shadowDepthView = null;
		if (picture != null) {
			net.minecraft.client.Minecraft.getInstance().getTextureManager().release(ID);
			picture = null;
		}
		if (!FarWorld.wanted()) Nodes.thin(phone() ? 16L << 20 : 64L << 20);
	}

	// ---------------------------------------------------------------- the picture

	/** The way the camera sees, without its place. */
	static Matrix4f turn(Matrix4f to, Eye e) {
		return to.rotationX((float) Math.toRadians(e.pitch)).rotateY((float) Math.toRadians(e.yaw + 180f));
	}

	/**
	 * Draws what the eye sees; afterwards it can be found under {@link #ID}, transparent where there is nothing.
	 *
	 * @param sun  from where it shines, length 1; @param light sun, sky and lamps: red, green, blue of each
	 * @param tx   what is looked at, for the shadows, with {@code reach} blocks around it
	 */
	static boolean draw(Far.World w, Eye e, int w0, int h0, Vector3f sun, float[] light, double tx, double ty, double tz, float reach) {
		if (!w.ready()) return false;
		if (ground == null) pipelines();
		targets(w0, h0);
		int k = scale(w0, h0);
		float tan = (float) Math.tan(Math.toRadians(e.fov) / 2), near = Math.max(0.1f, Math.min(reach * 0.02f, 20f));
		turn(TURN, e);
		ALL.setPerspective((float) Math.toRadians(e.fov), (float) w0 / h0, near, e.far * 1.2f).mul(TURN);
		LOOK.x = e.x;
		LOOK.y = e.y;
		LOOK.z = e.z;
		LOOK.focal = h0 / 2f / tan;
		LOOK.coarse = phone() ? COARSE_PHONE : COARSE;
		LOOK.far = e.far;
		LOOK.smooth = NitrogeniumConfig.get().farSmooth;
		LOOK.budget = phone() ? 96L << 20 : 384L << 20;
		LOOK.cone.set(ALL);
		Nodes.choose(w, LOOK);

		// the sun's view: a box around what is looked at, moving in whole points so that shadows stand still
		boolean shadows = shadowDepth != null && sun.y > 0.05f;
		float side = Math.min(reach * 1.4f, 3000f);
		SUN.identity();
		if (shadows) {
			SUN.setOrtho(-side, side, -side, side, -side * 2f - 600f, side * 2f + 600f).mul(new Matrix4f().setLookAt(0f, 0f, 0f, -sun.x, -sun.y, -sun.z, 0f, 0f, 1f));
			Vector3f at = SUN.transformPosition(new Vector3f((float) (tx - e.x), (float) (ty - e.y), (float) (tz - e.z)));
			Vector3f zero = new Matrix4f(SUN).transformPosition(new Vector3f((float) (-e.x % 4096), (float) -e.y, (float) (-e.z % 4096)));
			float point = 2f / SHADOW;
			SUN.translateLocal(-at.x, -at.y, -at.z);
			SUN.translateLocal(-rest(zero.x - at.x, point), -rest(zero.y - at.y, point), 0f);
		}

		ByteBuffer u = TILES.begin();
		ALL.get(0, u);
		SUN.get(64, u);
		u.position(128);
		u.putFloat(sun.x).putFloat(sun.y).putFloat(sun.z).putFloat(shadows ? 1f : 0f);
		for (int i = 0; i < 9; i++) {
			u.putFloat(light[i]);
			if (i % 3 == 2) u.putFloat(i == 2 ? e.far : i == 5 ? near : e.far * 1.2f);
		}
		u.putFloat(tan * w0 / h0).putFloat(tan).putFloat(w0 * k).putFloat(h0 * k);
		u.putFloat((System.nanoTime() / 1_000_000L % 3_600_000L) / 1000f).putFloat(reach).putFloat(side * 2f / SHADOW).putFloat(k);
		TILES.end(e.x, e.y, e.z);
		CommandEncoder c = RenderSystem.getDevice().createCommandEncoder();
		GpuTextureView atlas = Pictures.view();

		if (shadows) {
			try (RenderPass p = c.createRenderPass(() -> "nitrogenium far shadows", shadowColorView, OptionalInt.empty(), shadowDepthView, OptionalDouble.of(1.0))) {
				p.setPipeline(shade);
				TILES.bind(p);
				TILES.draw(p, Tiles.SOLID, 2, 1e9f, false, 0, 0, 0);
			}
		}
		var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
		var small = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true);
		try (RenderPass p = c.createRenderPass(() -> "nitrogenium far", colorView, OptionalInt.of(0), depthView, OptionalDouble.of(1.0))) {
			for (int i = 0; i < 4; i++) {
				p.setPipeline(i == 0 ? ground : i == 1 ? holes : i == 2 ? thin : water);
				TILES.bind(p);
				p.bindTexture("Pictures", atlas, small);
				p.bindTexture("Shadows", shadowDepthView != null ? shadowDepthView : atlas, nearest);
				p.bindTexture("Near", atlas, small);
				TILES.draw(p, i < 2 ? Tiles.SOLID : i == 2 ? Tiles.THIN : Tiles.WATER, i < 2 ? i : 2, i == 2 ? THIN : 1e9f, true, e.x, e.y, e.z);
			}
		}
		try (RenderPass p = c.createRenderPass(() -> "nitrogenium far finish", doneView, OptionalInt.empty())) {
			p.setPipeline(finish);
			p.setUniform("FarView", TILES.view());
			p.bindTexture("Color", colorView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
			p.bindTexture("Depth", depthView, nearest);
			p.draw(0, 3);
		}
		return true;
	}

	/** What is left when a number is brought to whole steps. */
	private static float rest(float v, float step) {
		return v - Math.round(v / step) * step;
	}
}
