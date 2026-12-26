package dev.nitrogenium.far;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gfx.Paint;
import dev.nitrogenium.gfx.Pass;
import dev.nitrogenium.gfx.Pic;
import dev.nitrogenium.util.Ui;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.nio.ByteBuffer;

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

	private static Paint ground, holes, model, leaves, thin, water, shade, finish, round;
	/** What has been compiled ahead of time. */
	private static int compiled;

	static final FarView MAP = new FarView("far", Nodes.MAP), SMALL = new FarView("far_small", Nodes.SMALL);

	private Pic color, depth, done, shadowColor, shadowDepth;
	private int width, height;
	private final Tiles tiles = new Tiles();
	private final Nodes.Look look;
	private final boolean disc;

	private final Matrix4f turn = new Matrix4f(), sunView = new Matrix4f();
	/** From places around the camera to the finished picture. */
	final Matrix4f all = new Matrix4f();
	/** The finished picture under a name the interface can draw. */
	final ResourceLocation id;

	private FarView(String name, int view) {
		id = ResourceLocation.fromNamespaceAndPath(Nitrogenium.MOD_ID, name);
		look = new Nodes.Look(view);
		disc = view == Nodes.SMALL;
	}

	private static boolean phone() {
		if (phone == null) phone = Far.android();
		return phone;
	}

	private static Paint.Maker lit(String name, String... with) {
		return Tiles.fields(name, "far/world").pictures("Pictures", "Shadows", "Near").with(with);
	}

	private static void paints() {
		ground = lit("far_ground").make();
		holes = lit("far_holes", "HOLES").make();
		thin = lit("far_thin", "HOLES", "THIN").bothSides().make();
		leaves = lit("far_leaves", "HOLES", "THIN").make();
		water = lit("far_water", "HOLES", "WATER").over().make();
		model = Tiles.models("far_model", "far/world").pictures("Atlas", "Shadows", "Near").with("HOLES", "MODEL").make();
		shade = Tiles.fields("far_shade", "far/shade").with("SHADE").noColor().make();
		finish = Paint.of("far_finish", Paint.Form.ALL, "far/finish", "far/finish").numbers("FarView").pictures("Color", "Depth").flat().make();
		round = Paint.of("far_round", Paint.Form.ALL, "far/finish", "far/finish").numbers("FarView").pictures("Color", "Depth").with("ROUND").flat().make();
	}

	/** Compiles one shader after the other while the world is being loaded, so that the map does not stop the game when it opens. */
	static void prepare() {
		if (compiled >= 7) return;
		if (ground == null) paints();
		Paint p = switch (compiled++) {
			case 0 -> ground;
			case 1 -> holes;
			case 2 -> thin;
			case 3 -> water;
			case 4 -> phone() ? finish : shade;
			case 5 -> finish;
			default -> round;
		};
		p.prepare();
	}

	private void targets(int w, int h) {
		if (width == w && height == h && color != null) return;
		freeTargets();
		width = w;
		height = h;
		int k = scale(w, h);
		color = Pic.color("far color", w * k, h * k, 1);
		depth = Pic.depth("far depth", w * k, h * k);
		done = Pic.color("far picture", w, h, 1);
		done.show(id);
		if (shadowDepth == null && !phone() && !disc) {
			shadowColor = Pic.color("far shadow color", SHADOW, SHADOW, 1);
			shadowDepth = Pic.depth("far shadow depth", SHADOW, SHADOW);
		}
	}

	/** Four points for one where there is power for it: the edges of far blocks would crawl otherwise. */
	private int scale(int w, int h) {
		return phone() || disc && w > 300 || (long) w * h > 2560L * 1600L ? 1 : 2;
	}

	private void freeTargets() {
		for (Pic p : new Pic[]{color, depth, done}) if (p != null) p.close();
		color = depth = done = null;
		width = height = 0;
	}

	/** The map has been closed: what it drew with is given back, a part of the meshes too. */
	void close() {
		freeTargets();
		for (Pic p : new Pic[]{shadowColor, shadowDepth}) if (p != null) p.close();
		shadowColor = shadowDepth = null;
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
		if (ground == null) paints();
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
		Pic atlas = Pictures.view();

		if (shadows) {
			try (Pass p = Pass.into("far shadows", shadowColor, false, shadowDepth, true)) {
				p.paint(shade);
				tiles.view(p);
				tiles.draw(p, Tiles.SOLID, 2, 1e9f, false, 0, 0, 0);
			}
		}
		try (Pass p = Pass.into("far", color, true, depth, true)) {
			for (int i = 0; i < 6; i++) {
				if (i == 4 && look.things == 0) continue;
				p.paint(i == 0 ? ground : i == 1 ? holes : i == 2 ? model : i == 3 ? leaves : i == 4 ? thin : water);
				tiles.view(p);
				p.picture(i == 2 ? "Atlas" : "Pictures", i == 2 ? Pic.blocks() : atlas, Pass.Read.SMALL);
				p.picture("Shadows", shadowDepth != null ? shadowDepth : atlas, Pass.Read.POINT);
				p.picture("Near", atlas, Pass.Read.SMALL);
				tiles.draw(p, FarWorld.KINDS[i], i < 2 ? i : 2, i == 4 ? look.thin : 1e9f, true, e.x, e.y, e.z, i == 2 || i == 3 ? look.things | Shell.SHAPES : look.things);
			}
		}
		try (Pass p = Pass.into("far finish", done, false, null, false)) {
			p.paint(disc ? round : finish);
			tiles.view(p);
			p.picture("Color", color, Pass.Read.SOFT);
			p.picture("Depth", depth, Pass.Read.POINT);
			p.all();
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
		double t = (Ui.dayTime(level) + 785) % 24000L, a = t < 13571 ? t / 13571 * Math.PI : Math.PI + (t - 13571) / 10429 * Math.PI;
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
