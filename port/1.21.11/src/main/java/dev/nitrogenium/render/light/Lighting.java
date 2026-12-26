package dev.nitrogenium.render.light;

import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.compat.Compat;
import dev.nitrogenium.compat.DepthConvention;
import dev.nitrogenium.compat.GamePrograms;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.governor.Pace;
import dev.nitrogenium.render.post.GlState;
import dev.nitrogenium.render.post.Upscaler;
import dev.nitrogenium.render.scale.RenderScaler;
import dev.nitrogenium.render.terrain.BlockLightColors;
import dev.nitrogenium.terrain.Terrain;
import java.io.IOException;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * The built-in shaders. The world is drawn once, as ever, with our light in the game's shaders ({@link WorldShaders}),
 * into a target that holds light instead of screen colours. A frame:
 * <ol>
 *   <li>{@link #beginWorld}: sun and weather, the tables of the sky, the shadow maps;</li>
 *   <li>the solid world is drawn, lit;</li>
 *   <li>{@link #solidDone}: corners, sky, clouds and air are added, a copy is kept for water and glass;</li>
 *   <li>water, glass, particles are drawn, each with its own air;</li>
 *   <li>{@link #worldDone}: beams of light; then the hand is drawn;</li>
 *   <li>{@link #finish}: frames are averaged, the eye adapts, and the light becomes a picture in the window's target.</li>
 * </ol>
 * Whether the shaders run is decided once per frame, before anything is drawn. If anything fails they switch
 * themselves off, the game goes on with its own look, and the reason is shown in the settings.
 */
public final class Lighting {
	private static final LightPasses PASSES = new LightPasses();
	private static final SkyState SKY = new SkyState();
	private static final Matrix4f IDENTITY = new Matrix4f();
	private static final float[] SUN_POWER = {1.0f, 0.985f, 0.95f}, MOON_POWER = {0.50f, 0.68f, 1.0f};

	private static boolean decided, running;
	/** Shaders with our code in them are still in use although the lighting is off. */
	private static boolean stale;
	private static String failure;
	/** What the shaders in use were compiled with. */
	private static String defines = "";
	private static int definesKey = -1;
	private static String created;
	private static int meshKey = -1;
	private static volatile int patched;

	private static boolean prepared, drawing, finished;
	private static int stage;
	private static int color, depth, width, height;
	private static int frame, averaged, turn;
	private static float jitterX, jitterY;
	/** The window, and the size of one of its points as a part of a point that is drawn; 1 if the picture is stretched afterwards. */
	private static int fullWidth, fullHeight;
	private static float fine = 1f;
	private static long lastNanos;
	private static float dt, wet;
	private static int world;
	private static boolean fresh = true;
	private static float skyAngle = Float.NaN, skyRain, skyMoon;
	private static float fogStart = -8f, fogEnd = 96f;

	private static final Matrix4f VIEW_PROJ = new Matrix4f(), INVERSE = new Matrix4f(), STEADY = new Matrix4f(),
			LAST = new Matrix4f(), LAST_FROM_HERE = new Matrix4f();
	private static double lastX, lastY, lastZ;
	private static final float[] SUN = new float[3], MOON = new float[3], SHINE = new float[3], GLEAM = new float[3];
	private static Mood.Now mood = new Mood.Now();
	private static LightSettings.Look skyMood;
	private static final float[] GRADE = new float[4], LENS = new float[4], TONES = new float[4], LIGHTS = new float[4];

	private Lighting() {
	}

	// ---------------------------------------------------------------- on, off, and why

	public static LightSettings settings() {
		return NitrogeniumConfig.get().shaders;
	}

	/** Whether the world's shaders carry our light. Changes only between two frames. */
	public static boolean running() {
		if (!decided) decide();
		return running;
	}

	/** Between {@link #beginWorld} and {@link #finish} of a frame with light: the target holds light. */
	public static boolean drawing() {
		return drawing;
	}

	/** What went wrong, or null. */
	public static String failure() {
		return failure;
	}

	/** Translation key of the reason why the shaders cannot run in this setup, or null. */
	public static String obstacle() {
		if (!Compat.ownTerrain()) return "nitrogenium.status.shader_sodium";
		if (GamePrograms.absent()) return "nitrogenium.status.shader_backend";
		return Terrain.wanted() ? null : "nitrogenium.status.shader_terrain";
	}

	/** Tries again after a failure (the player chose a quality level). */
	public static void retry() {
		failure = null;
	}

	/** Our clouds are drawn this frame instead of the game's. */
	public static boolean ownClouds() {
		return drawing && settings().clouds && SKY.dimension == 0;
	}

	/** Whether the governor's first step on the GPU has something to switch off. */
	public static boolean canReduce() {
		return running() && settings().autoReduce;
	}

	private static boolean reduced() {
		return settings().autoReduce && Pace.gpu() >= 1;
	}

	/** Shader sources changed since the start (diagnostics). */
	public static int patchedCount() {
		return patched;
	}

	private static void decide() {
		decided = true;
		running = settings().enabled && failure == null && obstacle() == null;
		definesKey = running ? settings().compileKey() : -1;
		defines = running ? settings().defines() + GamePrograms.defines() : "";
	}

	/** Every frame, before anything is drawn. */
	public static void onFrame(Minecraft client) {
		drawing = prepared = false;
		frame = (frame + 1) & 63;
		// the smaller the drawn picture, the more frames it takes until every point of the window was met
		turn = (turn + 1) % Math.max(8, Math.min(64, (int) Math.ceil(8f / (fine * fine))));
		jitterX = halton(turn + 1, 2) - 0.5f;
		jitterY = halton(turn + 1, 3) - 0.5f;
		if (GamePrograms.replaced() && running()) stale = true;
		boolean broken = running() && failure != null || stale;
		// compiling takes a moment: not while a menu is open, so dragging a slider does not stutter
		if (client.screen != null && !broken) return;
		boolean before = running;
		int key = definesKey;
		decide();
		if (before != running || key != definesKey || stale) {
			stale = false;
			Nitrogenium.LOGGER.info("[Nitrogenium] Shaders {}", running ? before ? "change" : "on" : "off");
			GamePrograms.forget();
			fresh = true;
		}
		if (!running && created != null) release();
		BlockLightColors.enabled = running && settings().coloredLight;
		int mesh = !running ? 0 : settings().coloredLight ? 2 : 1;
		if (mesh != meshKey) {
			// the blocks carry data for the shaders: build them anew
			boolean first = meshKey == -1;
			meshKey = mesh;
			if (!first || mesh != 0) Terrain.requestReload();
		}
	}

	private static void release() {
		created = null;
		GlState.save(1);
		try {
			PASSES.delete();
		} finally {
			GlState.restore();
		}
	}

	/** Before anything of the frame is drawn: the lighting cannot work, the game's own shaders come back at once. */
	public static void abort(String what, Throwable t) {
		fail(what, t);
		prepared = drawing = false;
		decide();
		GamePrograms.forget();
	}

	private static void fail(String what, Throwable t) {
		failure = what + ": " + (t.getMessage() == null ? t.toString() : t.getMessage());
		Nitrogenium.LOGGER.error("[Nitrogenium] Shaders switched off ({})", what, t);
		dev.nitrogenium.core.Faults.report("shaders");
	}

	// ---------------------------------------------------------------- the game's shaders

	/** Called for each stage of each shader the GPU gets; {@code other} is the other stage of the same shader. */
	public static String patch(String namespace, String path, boolean vertex, String source, String other) {
		if (!running() || source == null) return source;
		WorldShaders.Pair p;
		try {
			p = vertex ? WorldShaders.patch(namespace, path, source, other, defines) : WorldShaders.patch(namespace, path, other, source, defines);
		} catch (IOException e) {
			fail("shader files", e);
			return source;
		}
		if (p == null) {
			// 26.4: the game's own blocks are lists of faces, but the engine draws them with a program of its own
			String blocks = vertex ? source : other;
			boolean faces = blocks != null && blocks.contains("decodeVertex");
			if (!faces && WorldShaders.kind(namespace, path, null) == WorldShaders.Kind.TERRAIN && failure == null) {
				fail("core/terrain", new IllegalStateException("a resource pack replaces the shader of the blocks"));
			}
			return source;
		}
		patched++;
		return vertex ? p.vertex() : p.fragment();
	}

	/**
	 * The driver could not build a shader. True if it had our code in it: from now on every shader is handed out as
	 * the game has it (the ones already built are replaced before the next frame).
	 */
	public static boolean refused(String pipeline) {
		if (!running()) return false;
		fail(pipeline, new IllegalStateException("the graphics driver refuses the shader, its reason is in the log"));
		running = false;
		stale = true;
		return true;
	}

	/** A program of the game was linked: if it has our code in it, it is told where our data is. */
	public static void linked(int program) {
		LightPasses.connect(program, true);
	}

	/** The game's own fog for this frame, in blocks; the shaders draw the air themselves. */
	public static void fog(float start, float end) {
		fogStart = start;
		fogEnd = end;
	}

	// ---------------------------------------------------------------- the frame

	/** Start of the world, before the target is chosen. True if this frame is drawn with light. */
	public static boolean prepare(Minecraft client) {
		if (!running() || failure != null || client.level == null) return false;
		if (!defines.equals(created)) {
			GlState.save(GlState.UNITS);
			try {
				PASSES.create(defines);
				created = defines;
				fresh = true;
			} catch (Throwable t) {
				created = null;
				abort("compile", t);
				return false;
			} finally {
				GlState.restore();
			}
		}
		fullWidth = client.getMainRenderTarget().width;
		fullHeight = client.getMainRenderTarget().height;
		prepared = true;
		return true;
	}

	/** Gives a target a colour texture that holds light: numbers far above 1, and fine steps in the dark. */
	public static void makeBright(RenderTarget target) {
		makeBright(((GlTexture) target.getColorTexture()).glId(), target.width, target.height);
		fresh = true;
	}

	/** @param id number of the picture for OpenGL */
	public static void makeBright(int id, int width, int height) {
		int before = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, width, height, 0, GL11.GL_RGBA, GL11.GL_FLOAT, (ByteBuffer) null);
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, before);
	}

	/** Shift of the picture by a part of a pixel, for the world's projection. */
	public static Matrix4f jitter(Matrix4f m) {
		if (!prepared || !settings().smoothEdges) return m;
		RenderTarget t = RenderScaler.override();
		if (t == null) return m;
		// clip.x += shift * clip.w; the game makes a new matrix for every call
		float x = jitterX * 2f / t.width, y = jitterY * 2f / t.height;
		return m.m00(m.m00() + x * m.m03()).m10(m.m10() + x * m.m13()).m20(m.m20() + x * m.m23()).m30(m.m30() + x * m.m33())
				.m01(m.m01() + y * m.m03()).m11(m.m11() + y * m.m13()).m21(m.m21() + y * m.m23()).m31(m.m31() + y * m.m33());
	}

	/** Right before the world is drawn. {@code matrices}: the ones the game draws it with; {@code fog}: colour of its fog. */
	public static boolean beginWorld(Minecraft client, Matrix4f[] matrices, Vector4f fog) {
		drawing = false;
		RenderTarget target = RenderScaler.override();
		if (!prepared || target == null || target.getDepthTexture() == null) return false;
		Matrix4f rotation = null, projection = null;
		for (Matrix4f m : matrices) {
			if (m == null) continue;
			if (Math.abs(m.m03()) + Math.abs(m.m13()) + Math.abs(m.m23()) < 1e-6f) rotation = rotation == null ? m : rotation;
			else projection = projection == null ? m : projection;
		}
		if (projection == null) return false;

		LightSettings s = settings();
		long now = dev.nitrogenium.film.Clock.nanos();
		dt = lastNanos == 0 ? 0.05f : Math.min(0.25f, (now - lastNanos) / 1e9f);
		lastNanos = now;
		var camera = client.gameRenderer.getMainCamera();
		var at = camera.position();
		SKY.update(client, s, camera.getPartialTickTime(), dt);
		mood = Mood.at(s.mood, SKY.sun.y, SKY.rain, (float) at.y, SKY.eyeSky, SKY.dimension);
		color = ((GlTexture) target.getColorTexture()).glId();
		depth = ((GlTexture) target.getDepthTexture()).glId();
		width = target.width;
		height = target.height;
		boolean whole = s.smoothEdges && s.smartScale && NitrogeniumConfig.get().upscaleFilter != NitrogeniumConfig.UpscaleFilter.NEAREST;
		fine = whole ? Math.min(1f, (float) width / Math.max(1, fullWidth)) : 1f;

		int worldId = System.identityHashCode(client.level);
		double mx = at.x - lastX, my = at.y - lastY, mz = at.z - lastZ;
		if (worldId != world) {
			fresh = true;
			world = worldId;
		} else if (mx * mx + my * my + mz * mz > 64) {
			averaged = 0; // teleported: nothing is where it was
		}
		DepthConvention.classic(projection, VIEW_PROJ);
		if (rotation != null) VIEW_PROJ.mul(rotation);
		VIEW_PROJ.invert(INVERSE);
		boolean smooth = s.smoothEdges;
		if (smooth) STEADY.translation(-2f * jitterX / width, -2f * jitterY / height, 0f).mul(VIEW_PROJ);
		else STEADY.set(VIEW_PROJ);

		GlState.save(GlState.UNITS);
		try {
			if (PASSES.resize(width, height) || fresh) averaged = 0;
			if (averaged == 0) LAST_FROM_HERE.set(STEADY);
			else LAST_FROM_HERE.set(LAST).translate((float) mx, (float) my, (float) mz);
			boolean shadows = s.shadows != LightSettings.Shadows.OFF && SKY.dimension == 0 && SKY.fade > 0f && SunShadows.possible();
			if (shadows) {
				SunShadows.aim(worldId, at.x, at.y, at.z, SKY.light, SkyState.AXIS, s.shadows.size, s.shadows.maps, (float) s.shadowDistance);
			}
			int maps = shadows ? SunShadows.maps() : 0;
			writeFrame(client, s, at.x, at.y, at.z, fog, maps, smooth);
			FrameBlock.upload();
			FrameBlock.stage(FrameBlock.SOLID);
			if (maps > 0) {
				GlState.markCapsChanged();
				PASSES.sharpAtlas(true);
				SunShadows.draw(PASSES.shadowProgram(), PASSES.blockShadowProgram(), PASSES.farShadowProgram(), atlas(client), EntityCapture.OTHERS.data, EntityCapture.OTHERS.vertices(),
						(float) (EntityCapture.camX - at.x), (float) (EntityCapture.camY - at.y), (float) (EntityCapture.camZ - at.z),
						EntityCapture.OWN.data, EntityCapture.OWN.vertices());
				PASSES.sharpAtlas(false);
				GlState.baseline();
			} else if (s.shadows == LightSettings.Shadows.OFF) {
				SunShadows.release();
			}
			PASSES.share();
			float moon = 0.17f * (float) Math.PI * (0.35f + 0.65f * Math.abs(4f - SKY.moonPhase) / 4f), sun = 2.75f * (float) Math.PI * (1f - 0.35f * SKY.thunder);
			for (int i = 0; i < 3; i++) {
				SUN[i] = SUN_POWER[i] * sun;
				MOON[i] = MOON_POWER[i] * moon;
				// what falls on the world is tinted; the sky is painted after its own light
				SHINE[i] = SUN[i] * mood.sun[i];
				GLEAM[i] = MOON[i] * mood.moon[i];
			}
			if (fresh || Math.abs(SKY.angle - skyAngle) > 2e-4f || Math.abs(SKY.rain - skyRain) > 2e-3f || skyMoon != moon + SKY.thunder || skyMood != s.mood) {
				PASSES.sky(SUN, MOON, SKY.rain, mood.top, mood.low);
				skyMood = s.mood;
				skyAngle = SKY.angle;
				skyRain = SKY.rain;
				skyMoon = moon + SKY.thunder;
			}
			PASSES.light(SHINE, GLEAM, SKY.rain, mood.shade);
			if (s.clouds && SKY.dimension == 0) PASSES.cloudShadow();
			LAST.set(STEADY);
			lastX = at.x;
			lastY = at.y;
			lastZ = at.z;
			stage = FrameBlock.SOLID;
			drawing = true;
			finished = false;
		} catch (Throwable t) {
			fail("sky and shadows", t);
			FrameBlock.stage(FrameBlock.GUI);
		} finally {
			GlState.restore();
		}
		return drawing;
	}

	/** The numbers of {@code frame.glsl}, in its order. */
	private static void writeFrame(Minecraft client, LightSettings s, double x, double y, double z, Vector4f fog, int maps, boolean smooth) {
		SkyState k = SKY;
		float rain = k.rain;
		FrameBlock.begin();
		FrameBlock.put(VIEW_PROJ);
		FrameBlock.put(INVERSE);
		FrameBlock.put(LAST_FROM_HERE);
		for (int i = 0; i < 3; i++) FrameBlock.put(i < maps ? SunShadows.matrix(i) : IDENTITY);
		for (int i = 0; i < 3; i++) {
			if (i < maps) FrameBlock.put(SunShadows.texel(i), SunShadows.depth(i), SunShadows.half(i), mood.moon[i] - 1f);
			else FrameBlock.put(1, 1, 0, mood.moon[i] - 1f);
		}
		FrameBlock.put(k.sun.x, k.sun.y, k.sun.z, k.day ? 1 : 0);
		FrameBlock.put(k.light.x, k.light.y, k.light.z, k.fade);
		FrameBlock.put(SkyState.AXIS.x, SkyState.AXIS.y, SkyState.AXIS.z, k.angle);
		FrameBlock.put(wrap(x), (float) y, wrap(z), k.seconds);
		FrameBlock.put(width, height, 1f / width, 1f / height);
		FrameBlock.putState(k.dimension, rain, k.moonPhase);
		float far = dev.nitrogenium.far.FarWorld.reach(Math.max(32f, client.options.getEffectiveRenderDistance() * 16f));
		// haze is thicker at a low sun and in rain; a wide view gets less of it, or it would hide what it shows
		float haze = 0.0011f * (float) s.haze * mood.haze * (1f + 0.9f * (1f - SkyState.smooth(0f, 0.45f, Math.abs(k.sun.y)))) * (1f + 3f * rain)
				* Math.max(0.5f, Math.min(1.2f, 224f / far));
		FrameBlock.put(far, maps > 0 ? SunShadows.half(maps - 1) * 0.97f : 1f, haze, 1f);
		FrameBlock.put(k.medium, fogStart, fogEnd, k.eyeSky);
		FrameBlock.put(linear(fog == null ? 0.7f : fog.x), linear(fog == null ? 0.8f : fog.y), linear(fog == null ? 1f : fog.z), k.nightVision);
		FrameBlock.put(k.heldColor[0], k.heldColor[1], k.heldColor[2], k.held);
		float gamma = client.options.gamma().get().floatValue();
		FrameBlock.put(1.25f * (float) s.lampLight * mood.lamps, 0.012f * (float) s.caveLight * (0.4f + 1.2f * gamma), 0.8f, reduced() ? 0f : (float) s.corners);
		FrameBlock.put((float) s.sunLight, (float) s.skyLight, (float) s.shadowSoftness, s.clouds ? 0.55f : 0f);
		FrameBlock.put((float) s.waves, (float) s.clarity, 1f, 1f);
		float wetNow = !s.wetGround ? 0f : Math.max(mood.wet, rain > 0f && rainsHere(client) ? rain : 0f);
		wet += (wetNow - wet) * (fresh ? 1f : 1f - (float) Math.exp(-dt * 0.4f));
		FrameBlock.put((float) s.windLeaves, (float) s.windPlants, 1f, wet < 0.004f ? 0f : wet);
		FrameBlock.put((float) s.cloudCover + mood.cover + rain * 0.5f, (float) s.cloudHeight, 110f, s.clouds ? 1f : 0f);
		FrameBlock.put(smooth ? jitterX / width : 0f, smooth ? jitterY / height : 0f, frame, smooth ? 1f : 0f);
		FrameBlock.put(fine, fine < 1f ? fullWidth : width, fine < 1f ? fullHeight : height, 0f);
	}

	private static boolean rainsHere(Minecraft client) {
		var at = client.gameRenderer.getMainCamera().blockPosition();
		return client.level.getBiome(at).value().getPrecipitationAt(at, client.level.getSeaLevel())
				== net.minecraft.world.level.biome.Biome.Precipitation.RAIN;
	}

	/** Coordinates in the shaders repeat every 8192 blocks: enough precision for waves, and the clouds' noise fits. */
	private static float wrap(double v) {
		return (float) (v - Math.floor(v / 8192.0 + 0.5) * 8192.0);
	}

	private static float linear(float c) {
		return c <= 0.04045f ? Math.max(0f, c) / 12.92f : (float) Math.pow((c + 0.055) / 1.055, 2.4);
	}

	private static int atlas(Minecraft client) {
		AbstractTexture t = client.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
		return t != null && t.getTexture() instanceof GlTexture gl ? gl.glId() : 0;
	}

	/** Everything solid is drawn; water, glass and particles follow. */
	public static void solidDone() {
		if (!drawing || stage != FrameBlock.SOLID) return;
		stage = FrameBlock.AFTER_AIR;
		GlState.save(GlState.UNITS, GamePrograms.ONE_PASS);
		try {
			LightSettings s = settings();
			PASSES.finishSolid(color, depth, s.corners > 0 && !reduced(), s.clouds && SKY.dimension == 0 && SKY.medium == SkyState.AIR);
			FrameBlock.stage(FrameBlock.AFTER_AIR);
		} catch (Throwable t) {
			fail("solid world", t);
		} finally {
			GlState.restore();
		}
	}

	/** The world is drawn; the hand follows. */
	public static void worldDone() {
		if (!drawing) return;
		solidDone(); // a mod may have drawn the see-through blocks its own way
		stage = FrameBlock.HAND;
		GlState.save(GlState.UNITS);
		try {
			LightSettings s = settings();
			float strength = 0f;
			if (s.beams > 0 && !reduced() && SKY.dimension == 0 && SKY.fade > 0f && SunShadows.maps() > 0
					&& (SKY.medium == SkyState.AIR || SKY.medium == SkyState.WATER)) {
				strength = (float) s.beams * (0.35f + 0.5f * (1f - SkyState.smooth(0.05f, 0.6f, SKY.light.y)));
			}
			PASSES.beams(color, depth, strength);
			FrameBlock.stage(FrameBlock.HAND);
		} catch (Throwable t) {
			fail("beams of light", t);
		} finally {
			GlState.restore();
		}
	}

	/** World and hand are drawn: makes the picture in {@code out}, the window's own target. False if it could not. */
	public static boolean finish(RenderTarget out) {
		if (!drawing) return false;
		drawing = prepared = false;
		// put together from several frames it has the size of the window already
		boolean whole = fine < 1f && out.width == fullWidth && out.height == fullHeight;
		int w = whole ? out.width : width, h = whole ? out.height : height;
		boolean same = whole || out.width == width && out.height == height;
		int window = ((GlTexture) out.getColorTexture()).glId(), picture = window;
		boolean ok = false;
		GlState.save(GlState.UNITS);
		try {
			LightSettings s = settings();
			int light = color;
			if (s.smoothEdges) {
				light = PASSES.average(color, depth, averaged != 0, w, h);
				averaged = 1;
			} else {
				PASSES.dropHistory();
				averaged = 0;
			}
			int glow = PASSES.glow(light, fresh ? 1f : 1f - (float) Math.exp(-dt * 1.7f), (float) s.adaptation * (SKY.dimension == 0 ? 1f : 0.45f));
			set(GRADE, (float) Math.pow(2, s.exposure) * mood.exposure, (float) s.contrast, (float) s.saturation, (float) s.warmth);
			set(LENS, (float) s.glow * mood.glow, (float) s.vignette, (float) s.sharpness, (float) s.grain);
			tint(TONES, s.shadowHue, s.shadowTone);
			tint(LIGHTS, s.highlightHue, s.highlightTone);
			if (!same) picture = PASSES.small();
			PASSES.picture(light, glow, picture, w, h, GRADE, LENS, TONES, LIGHTS, mood.mono, mood.scan);
			PASSES.letGo();
			fresh = false;
			ok = true;
		} catch (Throwable t) {
			fail("picture", t);
		} finally {
			FrameBlock.stage(FrameBlock.GUI);
			GlState.restore();
		}
		finished = ok;
		return ok && (same || Upscaler.upscale(picture, width, height, window, out.width, out.height));
	}

	/** The style on the screen, or null without the shaders. */
	public static LightSettings.Look shown() {
		return finished ? settings().mood : null;
	}

	/** Whether the last frame was drawn with light from start to end (diagnostics). */
	public static boolean finished() {
		return finished;
	}

	private static void set(float[] to, float a, float b, float c, float d) {
		to[0] = a;
		to[1] = b;
		to[2] = c;
		to[3] = d;
	}

	/** Colour of a hue that neither brightens nor darkens (0.5 = unchanged), and how much of it. */
	private static void tint(float[] to, double hue, double strength) {
		float h = (float) (hue / 60.0), r = channel(h + 5), g = channel(h + 3), b = channel(h + 1);
		float k = 0.5f / (0.2126f * r + 0.7152f * g + 0.0722f * b);
		set(to, r * k, g * k, b * k, (float) strength);
	}

	private static float channel(float k) {
		k %= 6f;
		return 1f - 0.6f * Math.max(0f, Math.min(1f, Math.min(k, 4f - k)));
	}

	private static float halton(int i, int base) {
		float f = 1f, r = 0f;
		for (; i > 0; i /= base) {
			f /= base;
			r += f * (i % base);
		}
		return r;
	}
}
