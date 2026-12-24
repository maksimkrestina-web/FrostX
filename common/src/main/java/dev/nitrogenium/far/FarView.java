package dev.nitrogenium.far;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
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
import com.mojang.blaze3d.vertex.VertexFormatElement;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.mesh.Swatch;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Draws the remembered world from any place into a picture of its own. The world is a tree: a field that would look too
 * coarse is replaced by its four finer ones as soon as all of them are there, so there is never a hole. Render thread.
 */
final class FarView {
	/** A block of the drawn world covers about that many points of the screen before a finer level is used. */
	private static final float COARSE = 1.7f, COARSE_PHONE = 3f;
	private static final int TILES = 1500, SHADOW = 2048;

	static final class Node {
		final int level, x, z;
		GpuBuffer solid, water;
		int solidCount, waterCount, bytes;
		int low, high;
		/** Null until it is there for the first time. */
		short[] heights;
		boolean stale = true, waiting;
		long used, again;

		Node(int level, int x, int z) {
			this.level = level;
			this.x = x;
			this.z = z;
		}

		boolean ready() {
			return heights != null;
		}

		void free() {
			if (solid != null) solid.close();
			if (water != null) water.close();
			solid = water = null;
		}
	}

	private record Made(Node node, Shell.Mesh mesh, int session) {
	}

	/** A camera: where it is, where it looks (degrees, as the game counts them), how wide. */
	static final class Eye {
		double x, y, z;
		float yaw, pitch, fov = 50f, far = 4000f;
	}

	private static final Map<Long, Node> NODES = new HashMap<>();
	private static final ConcurrentLinkedQueue<Made> MADE = new ConcurrentLinkedQueue<>();
	private static final AtomicInteger MAKING = new AtomicInteger();
	private static final List<Node> DRAWN = new ArrayList<>(), WANTED = new ArrayList<>();
	private static ExecutorService makers;
	private static int session, pictures, cut = 9999;
	private static long frame, held;
	private static Boolean phone;

	private static RenderPipeline ground, water, shade, finish;
	private static GpuTexture color, depth, done, shadowColor, shadowDepth;
	private static GpuTextureView colorView, depthView, doneView, shadowColorView, shadowDepthView;
	private static int width, height;
	private static final GpuBuffer[] UNIFORMS = new GpuBuffer[3];
	private static ByteBuffer uniforms;
	private static int step;

	private static final Matrix4f TURN = new Matrix4f(), ALL = new Matrix4f(), SUN = new Matrix4f();
	private static final FrustumIntersection SEEN = new FrustumIntersection();
	private static double ex, ey, ez;
	private static float focal, coarse;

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

	private static Identifier id(String name) {
		return Identifier.fromNamespaceAndPath(Nitrogenium.MOD_ID, name);
	}

	private static void pipelines() {
		VertexFormat f = VertexFormat.builder().add("UV1", VertexFormatElement.UV1).add("UV2", VertexFormatElement.UV2).add("Color", VertexFormatElement.COLOR).build();
		RenderPipeline.Snippet s = RenderPipeline.builder().withVertexShader(id("far/world")).withVertexFormat(f, VertexFormat.Mode.QUADS)
				.withUniform("FarView", UniformType.UNIFORM_BUFFER).withUniform("FarTile", UniformType.UNIFORM_BUFFER)
				.withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST).buildSnippet();
		ground = RenderPipeline.builder(s).withLocation(id("pipeline/far_ground")).withFragmentShader(id("far/world")).withSampler("Pictures").withSampler("Shadows").withoutBlend().build();
		water = RenderPipeline.builder(s).withLocation(id("pipeline/far_water")).withFragmentShader(id("far/world")).withSampler("Pictures").withSampler("Shadows").withShaderDefine("WATER").withBlend(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA).build();
		shade = RenderPipeline.builder(s).withLocation(id("pipeline/far_shade")).withFragmentShader(id("far/shade")).withShaderDefine("SHADE").withoutBlend().withColorWrite(false).build();
		finish = RenderPipeline.builder().withLocation(id("pipeline/far_finish")).withVertexShader(id("far/finish")).withFragmentShader(id("far/finish"))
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
		thin(phone() ? 16L << 20 : 64L << 20);
	}

	/** Another world, other textures. */
	static void forget() {
		session++;
		for (Node n : NODES.values()) n.free();
		NODES.clear();
		DRAWN.clear();
		held = 0;
	}

	/** Under a roof of bedrock: what is above that height is taken off. */
	static void cut(int y) {
		if (cut == y) return;
		cut = y;
		for (Node n : NODES.values()) n.stale = true;
	}

	// ---------------------------------------------------------------- which fields

	private static Node node(int level, int x, int z) {
		long k = Store.key(level, x, z);
		Node n = NODES.get(k);
		if (n == null) NODES.put(k, n = new Node(level, x, z));
		n.used = frame;
		if (n.stale) WANTED.add(n);
		return n;
	}

	/** How far the nearest point of a field is, and whether any of it can be seen. */
	private static float away(int level, int x, int z, int low, int high) {
		double s = Field.N << level, x0 = x * s - ex, z0 = z * s - ez, y0 = low - ey, y1 = high - ey;
		if (!SEEN.testAab((float) x0, (float) y0, (float) z0, (float) (x0 + s), (float) y1, (float) (z0 + s))) return -1f;
		double dx = Math.max(0, Math.max(x0, -x0 - s)), dy = Math.max(0, Math.max(y0, -y1)), dz = Math.max(0, Math.max(z0, -z0 - s));
		return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	/** Heights nobody knows yet. */
	private static float away(Node n) {
		return n.ready() && n.solidCount + n.waterCount > 0 ? away(n.level, n.x, n.z, n.low, n.high) : away(n.level, n.x, n.z, -64, 320);
	}

	private static void visit(Node n, float distance) {
		if (n.level > 0 && (1 << n.level) * focal > coarse * Math.max(distance, 1f)) {
			Node[] finer = new Node[4];
			float[] far = new float[4];
			boolean all = true;
			for (int i = 0; i < 4; i++) {
				int x = n.x * 2 + (i & 1), z = n.z * 2 + (i >> 1);
				Node known = NODES.get(Store.key(n.level - 1, x, z));
				far[i] = known != null ? away(known) : away(n.level - 1, x, z, -64, 320);
				if (far[i] < 0f) continue;
				finer[i] = node(n.level - 1, x, z);
				all &= finer[i].ready();
			}
			if (all) {
				for (int i = 0; i < 4; i++) if (finer[i] != null) visit(finer[i], far[i]);
				return;
			}
		}
		if (n.ready() && n.solidCount + n.waterCount > 0 && DRAWN.size() < TILES) DRAWN.add(n);
	}

	private static void choose(float far) {
		DRAWN.clear();
		WANTED.clear();
		int top = Store.LEVELS - 1, s = Field.N << top;
		for (int z = (int) Math.floor((ez - far) / s); z <= (int) Math.floor((ez + far) / s); z++) {
			for (int x = (int) Math.floor((ex - far) / s); x <= (int) Math.floor((ex + far) / s); x++) {
				float d = away(top, x, z, -64, 320);
				if (d < 0f || d > far) continue;
				Node n = node(top, x, z);
				visit(n, d);
			}
		}
	}

	private static void make(Far.World w) {
		int threads = phone() ? 1 : 2;
		if (makers == null) {
			makers = Executors.newFixedThreadPool(threads, r -> {
				Thread t = new Thread(r, "Nitrogenium far shapes");
				t.setDaemon(true);
				t.setPriority(Thread.MIN_PRIORITY + 2);
				return t;
			});
		}
		// what is missing before what has changed, coarse before fine
		WANTED.sort((a, b) -> a.ready() != b.ready() ? a.ready() ? 1 : -1 : b.level - a.level);
		long now = System.currentTimeMillis();
		for (Node n : WANTED) {
			if (MAKING.get() >= threads * 4) break;
			if (n.waiting || now < n.again) continue;
			n.waiting = true;
			n.stale = false;
			MAKING.incrementAndGet();
			int session = FarView.session, cut = FarView.cut;
			Store store = w.store;
			Palette palette = w.palette;
			makers.execute(() -> {
				Shell.Mesh m = null;
				try {
					Field f = store.get(n.level, n.x, n.z);
					if (n.level > 0 || palette.known(f)) {
						Field[] around = {store.get(n.level, n.x, n.z - 1), store.get(n.level, n.x, n.z + 1), store.get(n.level, n.x - 1, n.z), store.get(n.level, n.x + 1, n.z)};
						for (int i = 0; i < 4; i++) if (around[i].isEmpty()) around[i] = null;
						m = SHELL.get().make(f, around, n.level, n.level == 0 ? palette : null, w.floor, cut);
					}
				} catch (RuntimeException e) {
					Nitrogenium.LOGGER.warn("[Nitrogenium] A piece of the 3D map is missing", e);
				} finally {
					MAKING.decrementAndGet();
					MADE.add(new Made(n, m, session));
				}
			});
		}
	}

	private static final ThreadLocal<Shell> SHELL = ThreadLocal.withInitial(Shell::new);

	private static void take(long nanos) {
		long end = System.nanoTime() + nanos;
		for (Made m; System.nanoTime() < end && (m = MADE.poll()) != null; ) {
			if (m.session != session) continue;
			Node n = m.node;
			n.waiting = false;
			if (m.mesh == null) { // the colours of some block are not known yet
				n.stale = true;
				n.again = System.currentTimeMillis() + 150;
				continue;
			}
			n.free();
			held -= n.bytes;
			n.solid = buffer(m.mesh.solid);
			n.water = buffer(m.mesh.water);
			n.solidCount = m.mesh.solid.length / Shell.INTS;
			n.waterCount = m.mesh.water.length / Shell.INTS;
			n.bytes = (m.mesh.solid.length + m.mesh.water.length) * 4;
			n.low = m.mesh.low;
			n.high = m.mesh.high;
			n.heights = m.mesh.heights;
			held += n.bytes;
		}
	}

	private static GpuBuffer buffer(int[] data) {
		if (data.length == 0) return null;
		ByteBuffer b = MemoryUtil.memAlloc(data.length * 4);
		try {
			b.asIntBuffer().put(data);
			return RenderSystem.getDevice().createBuffer(() -> "nitrogenium far", GpuBuffer.USAGE_VERTEX, b);
		} finally {
			MemoryUtil.memFree(b);
		}
	}

	/** What has not been used for longest goes first. */
	private static void thin(long most) {
		if (held <= most) return;
		List<Node> old = new ArrayList<>();
		for (Node n : NODES.values()) if (n.used < frame && !n.waiting) old.add(n);
		old.sort((a, b) -> Long.compare(a.used, b.used));
		for (Node n : old) {
			if (held <= most * 3 / 4) break;
			n.free();
			held -= n.bytes;
			NODES.remove(Store.key(n.level, n.x, n.z));
		}
	}

	private static void news(Store store) {
		for (Long k; (k = store.changed.poll()) != null; ) {
			int l = Store.level(k), x = Store.x(k), z = Store.z(k);
			stale(l, x, z);
			// where it was empty until now its neighbours showed their sides
			stale(l, x - 1, z);
			stale(l, x + 1, z);
			stale(l, x, z - 1);
			stale(l, x, z + 1);
		}
	}

	private static void stale(int level, int x, int z) {
		Node n = NODES.get(Store.key(level, x, z));
		if (n != null) n.stale = true;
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
		frame++;
		if (pictures != Swatch.generation()) {
			pictures = Swatch.generation();
			forget();
		}
		if (ground == null) pipelines();
		targets(w0, h0);
		news(w.store);
		take(4_000_000L);
		int k = scale(w0, h0);
		ex = e.x;
		ey = e.y;
		ez = e.z;
		float tan = (float) Math.tan(Math.toRadians(e.fov) / 2), near = Math.max(0.1f, Math.min(reach * 0.02f, 20f));
		focal = h0 / 2f / tan;
		coarse = phone() ? COARSE_PHONE : COARSE;
		turn(TURN, e);
		ALL.setPerspective((float) Math.toRadians(e.fov), (float) w0 / h0, near, e.far * 1.2f).mul(TURN);
		SEEN.set(ALL);
		choose(e.far);
		make(w);
		thin(phone() ? 96L << 20 : 384L << 20);

		// the sun's view: a box around what is looked at, moving in whole points so that shadows stand still
		boolean shadows = shadowDepth != null && sun.y > 0.05f;
		float side = Math.min(reach * 1.4f, 3000f);
		SUN.identity();
		if (shadows) {
			SUN.setOrtho(-side, side, -side, side, -side * 2f - 600f, side * 2f + 600f).mul(new Matrix4f().setLookAt(0f, 0f, 0f, -sun.x, -sun.y, -sun.z, 0f, 0f, 1f));
			Vector3f at = SUN.transformPosition(new Vector3f((float) (tx - ex), (float) (ty - ey), (float) (tz - ez)));
			Vector3f zero = new Matrix4f(SUN).transformPosition(new Vector3f((float) (-ex % 4096), (float) -ey, (float) (-ez % 4096)));
			float point = 2f / SHADOW;
			SUN.translateLocal(-at.x, -at.y, -at.z);
			SUN.translateLocal(-rest(zero.x - at.x, point), -rest(zero.y - at.y, point), 0f);
		}

		GpuDevice device = RenderSystem.getDevice();
		int align = Math.max(16, device.getUniformOffsetAlignment()), head = up(256 + 64, align), one = up(32, align);
		int size = head + one * (TILES + 1);
		if (uniforms == null) uniforms = MemoryUtil.memAlloc(size);
		step = (step + 1) % UNIFORMS.length;
		if (UNIFORMS[step] == null) UNIFORMS[step] = device.createBuffer(() -> "nitrogenium far uniforms", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, size);
		ByteBuffer u = uniforms.clear();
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
		for (int i = 0; i < DRAWN.size(); i++) {
			Node n = DRAWN.get(i);
			double s = Field.N << n.level;
			u.position(head + one * i);
			u.putFloat((float) (n.x * s - ex)).putFloat((float) -ey).putFloat((float) (n.z * s - ez)).putFloat(1 << n.level);
			u.putFloat(n.x * 64 % 4096).putFloat(n.z * 64 % 4096).putFloat(n.level).putFloat(0f);
		}
		u.position(0).limit(head + one * Math.max(1, DRAWN.size()));
		CommandEncoder c = device.createCommandEncoder();
		GpuBuffer buffer = UNIFORMS[step];
		c.writeToBuffer(buffer.slice(0, u.remaining()), u);
		GpuTextureView atlas = Pictures.view();
		GpuBufferSlice view = buffer.slice(0, head);
		int most = 0;
		for (Node n : DRAWN) most = Math.max(most, Math.max(n.solidCount, n.waterCount));
		var sequence = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
		GpuBuffer indices = sequence.getBuffer(Math.max(6, most * 6));

		if (shadows) {
			try (RenderPass p = c.createRenderPass(() -> "nitrogenium far shadows", shadowColorView, OptionalInt.empty(), shadowDepthView, OptionalDouble.of(1.0))) {
				p.setPipeline(shade);
				p.setUniform("FarView", view);
				p.setIndexBuffer(indices, sequence.type());
				tiles(p, buffer, head, one, false);
			}
		}
		var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
		var small = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true);
		try (RenderPass p = c.createRenderPass(() -> "nitrogenium far", colorView, OptionalInt.of(0), depthView, OptionalDouble.of(1.0))) {
			for (int wet = 0; wet < 2; wet++) {
				p.setPipeline(wet == 0 ? ground : water);
				p.setUniform("FarView", view);
				p.bindTexture("Pictures", atlas, small);
				p.bindTexture("Shadows", shadowDepthView != null ? shadowDepthView : atlas, nearest);
				p.setIndexBuffer(indices, sequence.type());
				tiles(p, buffer, head, one, wet == 1);
			}
		}
		try (RenderPass p = c.createRenderPass(() -> "nitrogenium far finish", doneView, OptionalInt.empty())) {
			p.setPipeline(finish);
			p.setUniform("FarView", view);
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

	private static int up(int v, int to) {
		return (v + to - 1) / to * to;
	}

	private static void tiles(RenderPass p, GpuBuffer uniforms, int head, int one, boolean wet) {
		for (int i = 0; i < DRAWN.size(); i++) {
			Node n = DRAWN.get(i);
			int count = wet ? n.waterCount : n.solidCount;
			if (count == 0) continue;
			p.setUniform("FarTile", uniforms.slice(head + (long) one * i, 32));
			p.setVertexBuffer(0, wet ? n.water : n.solid);
			p.drawIndexed(0, 0, count * 6, 1);
		}
	}

	// ---------------------------------------------------------------- questions

	/** Height of the ground at a place as finely as it is known, {@code none} if it is not. */
	static int ground(double x, double z, int none) {
		int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
		for (int l = 0; l < Store.LEVELS; l++) {
			Node n = NODES.get(Store.key(l, bx >> l + Field.BITS, bz >> l + Field.BITS));
			if (n == null || !n.ready()) continue;
			short h = n.heights[(bz >> l & Field.N - 1) * Field.N + (bx >> l & Field.N - 1)];
			if (h != Short.MIN_VALUE) return h;
			if (l == 0) return none;
		}
		return none;
	}

	static String state() {
		int[] levels = new int[Store.LEVELS];
		long quads = 0;
		for (Node n : DRAWN) {
			levels[n.level]++;
			quads += n.solidCount + n.waterCount;
		}
		return DRAWN.size() + " drawn " + Arrays.toString(levels) + ", " + quads / 1000 + "k quads, " + NODES.size() + " known, " + (held >> 20) + " MB, " + WANTED.size() + " wanted";
	}

	/** Everything that could be seen better is there (tests). */
	static boolean settled() {
		if (MAKING.get() > 0 || !MADE.isEmpty()) return false;
		for (Node n : WANTED) if (n.stale || n.waiting) return false;
		return true;
	}
}
