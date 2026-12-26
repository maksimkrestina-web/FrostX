package dev.nitrogenium.mesh;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.compat.Mixed;
import dev.nitrogenium.engine.Format;
import dev.nitrogenium.engine.Mesh;
import dev.nitrogenium.engine.Packer;
import dev.nitrogenium.engine.Quads;
import dev.nitrogenium.render.terrain.BlockLightColors;
import dev.nitrogenium.render.terrain.TerrainMaterial;
import dev.nitrogenium.terrain.LiveRegion;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockModelLighter;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.util.BitStorage;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Makes the mesh of a section. The game asks objects for every block, every neighbour and every corner, writes vertices
 * number by number and turns them into the form for the GPU at the end. Here the blocks of the section are read into one
 * array first, all that is known about a block state stands in its {@link Look}, a model is a list of prepared quads, and
 * a vertex is written once, in the engine's format. The picture is the game's: same quads, same light, same shade.
 * <p>
 * One per worker thread. Sections with blocks that another mod draws in its own way are left to the game.
 */
public final class Mesher implements AutoCloseable {
	/** The section with two blocks around it. */
	static final int ROW = 20, PLANE = ROW * ROW, SIZE = PLANE * ROW, INSIDE = 2 * PLANE + 2 * ROW + 2;
	/** From a cell to its neighbour: down, up, north, south, west, east. */
	static final int[] STEP = {-PLANE, PLANE, -ROW, ROW, -1, 1};
	private static final int[] STEP0 = new int[6], STEP1 = new int[6], STEP2 = new int[6], STEP3 = new int[6];
	/** For each cell: which of the 27 sections, and the place in it (y, z, x: four bits each). */
	private static final int[] PLACE = new int[SIZE];
	/** The flags of a cell above {@link Look#SOLID}, one in every sixteenth bit. */
	private static final long[] LANES = new long[64];

	static {
		for (int f = 0; f < 64; f++) LANES[f] = f & 1L | (f & Look.COVERS / Look.SOLID) << 15 | (long) (f & Look.SHOWN / Look.SOLID) << 28 | (long) (f & Look.HIDES / Look.SOLID) << 43;
		for (int d = 0; d < 6; d++) {
			STEP0[d] = STEP[Side.AROUND[d][0]];
			STEP1[d] = STEP[Side.AROUND[d][1]];
			STEP2[d] = STEP[Side.AROUND[d][2]];
			STEP3[d] = STEP[Side.AROUND[d][3]];
		}
		for (int i = 0, y = -2; y < 18; y++) {
			for (int z = -2; z < 18; z++) {
				for (int x = -2; x < 18; x++, i++) PLACE[i] = (((y + 16 >> 4) * 3 + (z + 16 >> 4)) * 3 + (x + 16 >> 4)) << 12 | (y & 15) << 8 | (z & 15) << 4 | x & 15;
			}
		}
	}

	final Looks looks;
	/** The shaders are on: they want to know more about a vertex. */
	private final boolean wide, lampColors;
	/** Bytes of a vertex in each layer. */
	private final int[] stride;
	private final Quads quads;
	private final Packer packer = new Packer();
	private final Flood flood = new Flood();
	private final Light light;
	private final Liquids liquids;

	/** Number of the {@link Look} and its flags; 0: not read yet. */
	final int[] cells = new int[SIZE];
	/** Light as a vertex carries it (-1: not read yet) and how bright a corner next to the cell is. */
	private final int[] lit = new int[SIZE];
	private final float[] open = new float[SIZE];
	private Look[] known = new Look[1024];
	private final Store[] stores = new Store[27];
	private final int[] raw = new int[4096];
	/** A bit for each block of the section: nothing can be seen through it. */
	private final long[] solid = new long[64];
	/** The same for each row of sixteen (y * 16 + z): it fills its whole block, has something to draw, disappears behind such blocks. */
	private final int[] covers = new int[256], shown = new int[256], hides = new int[256];

	LiveRegion region;
	int ox, oy, oz;
	final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
	private final BlockPos.MutableBlockPos other = new BlockPos.MutableBlockPos();
	private final RandomSource random = RandomSource.create();
	private final List<BlockStateModelPart> asked = new ArrayList<>();
	private final Reference2ObjectOpenHashMap<BlockStateModelPart, Part> parts = new Reference2ObjectOpenHashMap<>();
	private Part[] list = new Part[8];
	private final List<BlockEntity> entities = new ArrayList<>();
	private int section;
	private long animated;
	private BlockLightColors.Lamps lamps;

	// the block at hand
	private Look look;
	private int at, shiftXY, shiftZ, tintIndex, tint;
	private float lift;
	// the four corners of a side: openness and light
	private int cornersOf = -1;
	private float a0, a1, a2, a3;
	private int l0, l1, l2, l3;

	/** Blocks of one of the 27 sections: the game keeps a list of the states there are and a number for every block. */
	private static final class Store {
		BitStorage storage;
		Palette<BlockState> palette;
		/** For each number of the list the cell, 0: not known yet. Null: the numbers are those of the game's own list. */
		int[] cells;
		int size;
		boolean ready;
	}

	/** For tests: all sections are made by the game. */
	private static final boolean OFF = Boolean.getBoolean("nitrogenium.gameMeshes");

	/** Whether nobody else has changed how the game makes them. */
	public static boolean possible() {
		if (OFF) return false;
		for (Class<?> c : new Class<?>[]{SectionCompiler.class, ModelBlockRenderer.class, BlockModelLighter.class, FluidRenderer.class}) {
			String other = Mixed.other(c, null);
			if (other == null) continue;
			Nitrogenium.LOGGER.info("[Nitrogenium] Sections are made by the game itself: {} changes how", other);
			return false;
		}
		return true;
	}

	public Mesher(Looks looks, Format[] formats, boolean[] sorted) {
		this.looks = looks;
		quads = new Quads(formats, sorted);
		wide = formats[0] == Format.WIDE;
		stride = new int[formats.length];
		for (int i = 0; i < stride.length; i++) stride[i] = formats[i].stride;
		lampColors = wide && BlockLightColors.enabled;
		light = new Light(looks.level);
		liquids = new Liquids(this);
		for (int i = 0; i < 27; i++) stores[i] = new Store();
	}

	/** Whether it works with this knowledge about the blocks. */
	public boolean knows(Looks l) {
		return looks == l;
	}

	/**
	 * Makes the mesh of a section.
	 *
	 * @return false if there is something in it that the game has to draw; nothing was done then
	 */
	public boolean build(Mesh mesh, LiveRegion region, float cameraX, float cameraY, float cameraZ) {
		this.region = region;
		ox = mesh.x << 4;
		oy = mesh.y << 4;
		oz = mesh.z << 4;
		try {
			Arrays.fill(cells, 0);
			for (Store s : stores) s.ready = false;
			if (!read()) return false;
			Arrays.fill(lit, -1);
			light.begin(mesh.x, mesh.y, mesh.z);
			quads.clear();
			animated = 0;
			cornersOf = -1;
			section = mesh.local() << 24;
			lamps = lampColors ? BlockLightColors.lamps() : null;
			draw();
			quads.finish(mesh, packer, cameraX, cameraY, cameraZ);
			mesh.animations |= animated;
			mesh.links = flood.links(solid);
			if (!entities.isEmpty()) mesh.payload = entities.toArray(new BlockEntity[0]);
			return true;
		} finally {
			entities.clear();
			this.region = null;
			look = null;
		}
	}

	// ---- blocks ----

	private Store store(int section) {
		Store s = stores[section];
		if (s.ready) return s;
		s.ready = true;
		PalettedContainer<BlockState> from = region.blocks(section);
		if (from == null) {
			s.storage = null;
			return s;
		}
		PalettedContainer.Data<BlockState> data = from.data;
		s.storage = data.storage();
		s.palette = data.palette();
		int size = s.size = s.palette.getSize();
		if (size > 4096) {
			s.cells = null;
		} else {
			// it can grow while it is read
			size = Math.max(16, Integer.highestOneBit(Math.max(1, size)) * 4);
			if (s.cells == null || s.cells.length < size) s.cells = new int[size];
			else Arrays.fill(s.cells, 0);
		}
		return s;
	}

	private int cell(Store s, int number) {
		int[] cells = s.cells;
		if (cells != null && number < cells.length) {
			int c = cells[number];
			return c != 0 ? c : (cells[number] = remember(looks.of(s.palette.valueFor(number))));
		}
		return remember(looks.of(s.palette.valueFor(number)));
	}

	private int remember(Look l) {
		int id = l.cell & Look.ID;
		if (id >= known.length) known = Arrays.copyOf(known, Math.max(id + 1, known.length * 2));
		known[id] = l;
		return l.cell;
	}

	private int air() {
		return remember(looks.of(LiveRegion.AIR));
	}

	/** The section itself. False if the game has to draw it. */
	private boolean read() {
		Store s = store(13);
		int[] cells = this.cells;
		long[] solid = this.solid;
		Arrays.fill(solid, 0L);
		if (s.storage == null) {
			int air = air();
			for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) Arrays.fill(cells, INSIDE + y * PLANE + z * ROW, INSIDE + y * PLANE + z * ROW + 16, air);
			Arrays.fill(shown, 0);
			return true;
		}
		int[] raw = this.raw;
		s.storage.unpack(raw);
		int all = 0;
		for (int n = 0, r = 0; n < 4096; n += 16, r++) {
			int to = INSIDE + (r >> 4) * PLANE + (r & 15) * ROW;
			long bits = 0;
			for (int x = 0; x < 16; x++) {
				int c = cell(s, raw[n + x]);
				cells[to + x] = c;
				all |= c;
				bits |= LANES[c >>> 20 & 63] << x;
			}
			solid[r >> 2] |= (bits & 0xFFFF) << ((r & 3) << 4);
			covers[r] = (int) (bits >>> 16) & 0xFFFF;
			shown[r] = (int) (bits >>> 32) & 0xFFFF;
			hides[r] = (int) (bits >>> 48);
		}
		return (all & Look.FOREIGN) == 0;
	}

	/** What is in a cell. */
	int cell(int i) {
		int c = cells[i];
		return c != 0 ? c : load(i);
	}

	private int load(int i) {
		int p = PLACE[i];
		Store s = store(p >> 12);
		return cells[i] = s.storage == null ? air() : cell(s, s.storage.get(p & 4095));
	}

	Look look(int cell) {
		return known[cell & Look.ID];
	}

	/** Moves {@link #other} to a cell. */
	BlockPos.MutableBlockPos place(int i) {
		return other.set(ox + i % ROW - 2, oy + i / PLANE - 2, oz + i % PLANE / ROW - 2);
	}

	/** Whether light gets around the corner past this block. */
	private boolean passes(int i) {
		int c = cell(i);
		if ((c & Look.ASK) == 0) return (c & Look.PASSES) != 0;
		BlockState s = look(c).state;
		return !s.isViewBlocking(region, place(i)) || s.getLightDampening() == 0;
	}

	// ---- light ----

	/** Light of a cell as the block in it lets it be seen. */
	int light(int i) {
		int l = lit[i];
		return l >= 0 ? l : lighten(i);
	}

	private int lighten(int i) {
		Look k = look(cell(i));
		if ((k.cell & Look.ASK) != 0) open[i] = k.state.getShadeBrightness(region, place(i));
		else open[i] = k.open;
		return lit[i] = light(k, i);
	}

	/** Light of a cell as if this block were in it. */
	private int light(Look k, int i) {
		if (light.byGame) return LevelRenderer.getLightCoords(LevelRenderer.BrightnessGetter.DEFAULT, region, k.state, place(i));
		if ((k.cell & Look.ASK) != 0 ? k.state.emissiveRendering(region, place(i)) : k.glows) return 0xF000F0;
		int p = PLACE[i], l = light.at(p >> 12, p & 15, p >> 8 & 15, p >> 4 & 15);
		return (l & 0xF0) < k.emission << 4 ? l & 0xF00000 | k.emission << 4 : l;
	}

	/** The four corners of the side of a cell; {@code out}: seen from the cell in front of it. */
	private void corners(int i, int d, boolean out) {
		int key = i * 16 + d * 2 + (out ? 1 : 0);
		if (key == cornersOf) return;
		cornersOf = key;
		int step = STEP[d], front = i + step, base = out ? front : i;
		int s0 = base + STEP0[d], s1 = base + STEP1[d], s2 = base + STEP2[d], s3 = base + STEP3[d];
		int m0 = light(s0), m1 = light(s1), m2 = light(s2), m3 = light(s3);
		float[] open = this.open;
		float o0 = open[s0], o1 = open[s1], o2 = open[s2], o3 = open[s3];
		boolean p0 = passes(s0 + step), p1 = passes(s1 + step), p2 = passes(s2 + step), p3 = passes(s3 + step);
		float o02 = o0, o03 = o0, o12 = o0, o13 = o0;
		int m02 = m0, m03 = m0, m12 = m0, m13 = m0;
		if (p2 | p0) {
			int c = s0 + STEP2[d];
			m02 = light(c);
			o02 = open[c];
		}
		if (p3 | p0) {
			int c = s0 + STEP3[d];
			m03 = light(c);
			o03 = open[c];
		}
		if (p2 | p1) {
			int c = s1 + STEP2[d];
			m12 = light(c);
			o12 = open[c];
		}
		if (p3 | p1) {
			int c = s1 + STEP3[d];
			m13 = light(c);
			o13 = open[c];
		}
		int own = light(i);
		float w = open[i];
		if (out) {
			own = light(front);
			w = open[front];
		} else if ((cell(front) & Look.SOLID) == 0) {
			own = light(front);
		}
		a0 = (o3 + o0 + o03 + w) * 0.25f;
		a1 = (o2 + o0 + o02 + w) * 0.25f;
		a2 = (o2 + o1 + o12 + w) * 0.25f;
		a3 = (o3 + o1 + o13 + w) * 0.25f;
		l0 = blend(m3, m0, m03, own);
		l1 = blend(m2, m0, m02, own);
		l2 = blend(m2, m1, m12, own);
		l3 = blend(m3, m1, m13, own);
	}

	/** Where none comes from a neighbour the block's own light counts, for lamps and the sky apart. Not in the dark. */
	private static int blend(int a, int b, int c, int own) {
		if ((own >> 20 & 15) > 2 || (own >> 4 & 15) > 2) {
			int sky = own & 0xFF0000, lamp = own & 0xFF;
			if ((a & 0xF00000) == 0) a |= sky;
			if ((a & 0xF0) == 0) a |= lamp;
			if ((b & 0xF00000) == 0) b |= sky;
			if ((b & 0xF0) == 0) b |= lamp;
			if ((c & 0xF00000) == 0) c |= sky;
			if ((c & 0xF0) == 0) c |= lamp;
		}
		return a + b + c + own >> 2 & 0xFF00FF;
	}

	// ---- blocks to quads ----

	private void draw() {
		int[] cells = this.cells, covers = this.covers;
		for (int r = 0; r < 256; r++) {
			int todo = shown[r];
			if (todo == 0) continue;
			int y = r >> 4, z = r & 15, i = INSIDE + y * PLANE + z * ROW, c = covers[r];
			// blocks in the middle of others; what is outside of the section is looked at only where it matters
			int inside = hides[r] & (c << 1 | 1) & (c >> 1 | 0x8000) & (y == 0 ? 0xFFFF : covers[r - 16]) & (y == 15 ? 0xFFFF : covers[r + 16]) & (z == 0 ? 0xFFFF : covers[r - 1]) & (z == 15 ? 0xFFFF : covers[r + 1]);
			todo &= ~inside;
			if ((inside & 1) != 0 && (cell(i - 1) & Look.COVERS) == 0) todo |= 1;
			if ((inside & 0x8000) != 0 && (cell(i + 16) & Look.COVERS) == 0) todo |= 0x8000;
			if (y == 0) todo |= bare(inside, i - PLANE);
			if (y == 15) todo |= bare(inside, i + PLANE);
			if (z == 0) todo |= bare(inside, i - ROW);
			if (z == 15) todo |= bare(inside, i + ROW);
			while (todo != 0) {
				int x = Integer.numberOfTrailingZeros(todo);
				todo &= todo - 1;
				block(look(cells[i + x]), i + x, x, y, z);
			}
		}
	}

	/** Which of these blocks are not covered by the row beginning there. */
	private int bare(int blocks, int row) {
		int bare = 0;
		for (int b = blocks; b != 0; b &= b - 1) {
			int x = Integer.numberOfTrailingZeros(b);
			if ((cell(row + x) & Look.COVERS) == 0) bare |= 1 << x;
		}
		return bare;
	}

	private void block(Look k, int i, int x, int y, int z) {
		pos.set(ox + x, oy + y, oz + z);
		if (k.entity) {
			BlockEntity e = region.getBlockEntity(pos);
			if (e != null && looks.renders(e)) entities.add(e);
		}
		look = k;
		at = i;
		tintIndex = -1;
		if (k.liquid != 0) liquids.draw(k, i, x, y, z);
		Part[] parts;
		int n;
		if (k.parts != null) {
			parts = k.parts[k.upTo == null ? 0 : pick(k, pos)];
			n = parts.length;
		} else if (k.model != null) {
			n = ask(k);
			parts = list;
		} else {
			return;
		}
		if (n == 0) return;
		int dx = x << 11, dy = y << 11, dz = z << 11;
		lift = 0f;
		if (k.moved) {
			Vec3 by = k.state.getOffset(pos);
			dx += Math.round((float) by.x * 2048f);
			dy += Math.round((float) by.y * 2048f);
			dz += Math.round((float) by.z * 2048f);
			lift = (float) by.y;
		}
		shiftXY = dx + (dy << 16);
		shiftZ = dz;
		boolean smooth = looks.smooth && k.emission == 0 && parts[0].smooth;
		int asked = 0, seen = 0;
		for (int p = 0; p < n; p++) {
			Side[][] sides = parts[p].sides;
			for (int d = 0; d < 6; d++) {
				Side[] list = sides[d];
				if (list.length == 0) continue;
				if ((asked >> d & 1) == 0) {
					asked |= 1 << d;
					if (seen(k, i, d)) seen |= 1 << d;
				}
				if ((seen >> d & 1) == 0) continue;
				int own = smooth ? 0 : light(k, i + STEP[d]);
				for (Side q : list) {
					if (smooth) smooth(q);
					else flat(q, own);
				}
			}
			for (Side q : sides[Part.ALWAYS]) {
				if (smooth) smooth(q);
				else flat(q, light(k, out(q) ? i + STEP[q.looks] : i));
			}
		}
	}

	/** The variant of a model that belongs to this place. */
	static int pick(Look k, BlockPos pos) {
		int total = k.upTo[k.upTo.length - 1];
		long seed = (k.state.getSeed(pos) ^ 0x5DEECE66DL) & (1L << 48) - 1;
		int n;
		if ((total & total - 1) == 0) {
			seed = seed * 0x5DEECE66DL + 11 & (1L << 48) - 1;
			n = (int) (total * (seed >>> 17) >> 31);
		} else {
			int bits;
			do {
				seed = seed * 0x5DEECE66DL + 11 & (1L << 48) - 1;
				bits = (int) (seed >>> 17);
				n = bits % total;
			} while (bits - n + (total - 1) < 0);
		}
		int i = 0;
		while (n >= k.upTo[i]) i++;
		return i;
	}

	/** Asks a model for the parts that belong to this place. */
	private int ask(Look k) {
		random.setSeed(k.state.getSeed(pos));
		asked.clear();
		k.model.collectParts(random, asked);
		int n = asked.size();
		if (list.length < n) list = new Part[n * 2];
		for (int i = 0; i < n; i++) {
			BlockStateModelPart from = asked.get(i);
			Part p = parts.get(from);
			if (p == null) parts.put(from, p = looks.part(from));
			list[i] = p;
		}
		return n;
	}

	/** Whether the neighbour there leaves something of this side to be seen. */
	private boolean seen(Look k, int i, int d) {
		int n = cell(i + STEP[d]);
		if ((n & (Look.COVERS | Look.AIR)) != 0) return (n & Look.AIR) != 0;
		Look next = look(n);
		if (looks.askSides) return Block.shouldRenderFace(k.state, next.state, Looks.DIRECTIONS[d]);
		int back = d ^ 1;
		if ((next.covers >> back & 1) != 0) return false;
		if (k.leaves && next.leaves && k.layer != 0 && looks.leavesJoined) return !leaf(i + 2 * STEP[d]) || !leaf(i - STEP[d]);
		if (k.state.skipRendering(next.state, Looks.DIRECTIONS[d])) return false;
		if (((next.bare >> back | k.bare >> d) & 1) != 0) return true;
		return Block.shouldRenderFace(k.state, next.state, Looks.DIRECTIONS[d]);
	}

	/**
	 * Between two blocks of leaves a side is drawn where one looks at it through a single block, and where the crown ends behind it:
	 * so there are always leaves behind the holes, and what lies deep inside is left out.
	 */
	private boolean leaf(int i) {
		int c = cell(i);
		return (c & Look.AIR) == 0 && look(c).leaves;
	}

	/** Whether a quad gets its light from in front of the block rather than from inside. */
	private boolean out(Side q) {
		if (!q.flat) return false;
		if (q.edge) return true;
		return (look.cell & Look.ASK) != 0 ? look.state.isCollisionShapeFullBlock(region, pos) : look.whole;
	}

	// ---- quads to vertices ----

	/** One light for the whole quad. */
	private void flat(Side q, int light) {
		if (wide) {
			write(q, 1f, 1f, 1f, 1f, light, light, light, light);
			return;
		}
		float s = looks.shade[q.shade];
		int t = q.tint < 0 ? -1 : tint(q.tint), c = tinted((int) (s * 255f), t), l = Packer.light(glow(light, q.emission));
		put(q, c, c, c, c, l, l, l, l);
	}

	/** Shaded by the blocks around. */
	private void smooth(Side q) {
		corners(at, q.looks, out(q));
		float o0, o1, o2, o3;
		int m0, m1, m2, m3;
		float[] w = q.shares;
		if (w == null) {
			switch (Side.TURN[q.looks]) {
				case 0 -> {
					o0 = a0;
					o1 = a1;
					o2 = a2;
					o3 = a3;
					m0 = l0;
					m1 = l1;
					m2 = l2;
					m3 = l3;
				}
				case 1 -> {
					o0 = a1;
					o1 = a2;
					o2 = a3;
					o3 = a0;
					m0 = l1;
					m1 = l2;
					m2 = l3;
					m3 = l0;
				}
				case 2 -> {
					o0 = a2;
					o1 = a3;
					o2 = a0;
					o3 = a1;
					m0 = l2;
					m1 = l3;
					m2 = l0;
					m3 = l1;
				}
				default -> {
					o0 = a3;
					o1 = a0;
					o2 = a1;
					o3 = a2;
					m0 = l3;
					m1 = l0;
					m2 = l1;
					m3 = l2;
				}
			}
		} else {
			o0 = share(w, 0);
			o1 = share(w, 4);
			o2 = share(w, 8);
			o3 = share(w, 12);
			m0 = shareLight(w, 0);
			m1 = shareLight(w, 4);
			m2 = shareLight(w, 8);
			m3 = shareLight(w, 12);
		}
		if (wide) {
			write(q, o0, o1, o2, o3, m0, m1, m2, m3);
			return;
		}
		float s = looks.shade[q.shade];
		int t = q.tint < 0 ? -1 : tint(q.tint), e = q.emission;
		if (e != 0) {
			m0 = glow(m0, e);
			m1 = glow(m1, e);
			m2 = glow(m2, e);
			m3 = glow(m3, e);
		}
		put(q, tinted(grey(o0, s), t), tinted(grey(o1, s), t), tinted(grey(o2, s), t), tinted(grey(o3, s), t), Packer.light(m0), Packer.light(m1), Packer.light(m2), Packer.light(m3));
	}

	private float share(float[] w, int v) {
		float o = a0 * w[v] + a1 * w[v + 1] + a2 * w[v + 2] + a3 * w[v + 3];
		return o < 0f ? 0f : Math.min(o, 1f);
	}

	private int shareLight(float[] w, int v) {
		float a = w[v], b = w[v + 1], c = w[v + 2], d = w[v + 3];
		int sky = (int) ((l0 >> 16 & 0xFF) * a + (l1 >> 16 & 0xFF) * b + (l2 >> 16 & 0xFF) * c + (l3 >> 16 & 0xFF) * d) & 0xFF;
		int lamp = (int) ((l0 & 0xFF) * a + (l1 & 0xFF) * b + (l2 & 0xFF) * c + (l3 & 0xFF) * d) & 0xFF;
		return sky << 16 | lamp;
	}

	private static int glow(int light, int emission) {
		if (emission == 0) return light;
		return Math.max(light >>> 4 & 15, emission) << 4 | Math.max(light >>> 20 & 15, emission) << 20;
	}

	private int tint(int index) {
		if (index != tintIndex) {
			tintIndex = index;
			BlockTintSource[] t = look.tints;
			tint = index < t.length && t[index] != null ? t[index].colorInWorld(look.state, region, pos) : -1;
		}
		return tint;
	}

	/** Openness of a corner and shade of the side together, 0 to 255. */
	private static int grey(float open, float shade) {
		return (int) ((int) (open * 255f) * shade);
	}

	/** Red in the lowest byte. */
	private static int tinted(int grey, int tint) {
		if (tint == -1) return grey * 0x010101;
		return grey * (tint >> 16 & 255) / 255 | grey * (tint >> 8 & 255) / 255 << 8 | grey * (tint & 255) / 255 << 16;
	}

	private void put(Side q, int c0, int c1, int c2, int c3, int m0, int m1, int m2, int m3) {
		animated |= q.animated;
		int layer = look.layer < 0 ? q.layer : look.layer;
		long p = quads.next(layer, look.moved ? Quads.NONE : q.group);
		int xy = shiftXY, z = shiftZ, s = section, step = stride[layer];
		if (step == Format.WIDE.stride) full(p, step);
		MemoryUtil.memPutLong(p, q.xy0 + xy & 0xFFFFFFFFL | (long) (q.z0 + z | m0) << 32);
		MemoryUtil.memPutLong(p + 8, c0 | s & 0xFFFFFFFFL | (long) q.uv0 << 32);
		p += step;
		MemoryUtil.memPutLong(p, q.xy1 + xy & 0xFFFFFFFFL | (long) (q.z1 + z | m1) << 32);
		MemoryUtil.memPutLong(p + 8, c1 | s & 0xFFFFFFFFL | (long) q.uv1 << 32);
		p += step;
		MemoryUtil.memPutLong(p, q.xy2 + xy & 0xFFFFFFFFL | (long) (q.z2 + z | m2) << 32);
		MemoryUtil.memPutLong(p + 8, c2 | s & 0xFFFFFFFFL | (long) q.uv2 << 32);
		p += step;
		MemoryUtil.memPutLong(p, q.xy3 + xy & 0xFFFFFFFFL | (long) (q.z3 + z | m3) << 32);
		MemoryUtil.memPutLong(p + 8, c3 | s & 0xFFFFFFFFL | (long) q.uv3 << 32);
	}

	/** What a wide vertex has besides: nothing here but a full alpha. */
	private static void full(long p, int step) {
		for (int v = 0; v < 4; v++) MemoryUtil.memPutInt(p + v * step + 16, 255);
	}

	// ---- with what the shaders want to know ----

	/** The tint alone, the openness of the corner, the material and the colour of lamp light apart from it. */
	private void write(Side q, float o0, float o1, float o2, float o3, int m0, int m1, int m2, int m3) {
		animated |= q.animated;
		int t = q.tint < 0 ? -1 : tint(q.tint), e = q.emission, material = look.material, xy = shiftXY, z = shiftZ;
		int color = (t >> 16 & 255 | t & 0xFF00 | (t & 255) << 16) | section;
		long p = quads.next(look.layer < 0 ? q.layer : look.layer, look.moved ? Quads.NONE : q.group);
		vertex(p, q.xy0 + xy, q.z0 + z, color, q.uv0, glow(m0, e), o0, material, q.y0 + lift, q.nx, q.ny, q.nz);
		vertex(p + 20, q.xy1 + xy, q.z1 + z, color, q.uv1, glow(m1, e), o1, material, q.y1 + lift, q.nx, q.ny, q.nz);
		vertex(p + 40, q.xy2 + xy, q.z2 + z, color, q.uv2, glow(m2, e), o2, material, q.y2 + lift, q.nx, q.ny, q.nz);
		vertex(p + 60, q.xy3 + xy, q.z3 + z, color, q.uv3, glow(m3, e), o3, material, q.y3 + lift, q.nx, q.ny, q.nz);
	}

	private void vertex(long p, int xy, int z, int color, int uv, int light, float open, int material, float height, float nx, float ny, float nz) {
		MemoryUtil.memPutLong(p, xy & 0xFFFFFFFFL | (long) (z | Packer.light(light)) << 32);
		MemoryUtil.memPutLong(p + 8, color & 0xFFFFFFFFL | (long) uv << 32);
		int more = (material == 0 ? 255 : TerrainMaterial.alpha(material, height, 0f)) | TerrainMaterial.openness(open) << 20;
		if (lamps != null && (light & 0xFF) != 0) {
			// light that reaches the corner comes from in front of the side
			int c = lamps.at(ox + (xy & 0xFFFF) / 2048f - 8f + nx * 0.5f, oy + (xy >>> 16) / 2048f - 8f + ny * 0.5f, oz + z / 2048f - 8f + nz * 0.5f);
			more |= (c & 0xFF) << 8 | (c >> 8 & 15) << 16;
		}
		MemoryUtil.memPutInt(p + 16, more);
	}

	/**
	 * A quad of a liquid.
	 *
	 * @param xyz   four vertices in the section
	 * @param tint  its colour, {@code shade}: how much of it is left on this side
	 * @param group side it faces for the engine, -1: to be found out
	 */
	void liquid(Look k, float[] xyz, float[] uv, int tint, float shade, int light, long animation) {
		animated |= animation;
		int g = Packer.side(xyz[0], xyz[1], xyz[2], xyz[3], xyz[4], xyz[5], xyz[6], xyz[7], xyz[8], xyz[9], xyz[10], xyz[11]);
		long p = quads.next(k.liquidLayer, g);
		if (!wide) {
			int c = (int) ((tint >> 16 & 255) * shade) | (int) ((tint >> 8 & 255) * shade) << 8 | (int) ((tint & 255) * shade) << 16;
			int l = Packer.light(light), step = stride[k.liquidLayer];
			if (step == Format.WIDE.stride) full(p, step);
			for (int v = 0; v < 4; v++, p += step) {
				MemoryUtil.memPutLong(p, (Packer.place(xyz[v * 3]) | Packer.place(xyz[v * 3 + 1]) << 16) & 0xFFFFFFFFL | (long) (Packer.place(xyz[v * 3 + 2]) | l) << 32);
				MemoryUtil.memPutLong(p + 8, (c | section) & 0xFFFFFFFFL | (long) (Packer.texture(uv[v * 2]) | Packer.texture(uv[v * 2 + 1]) << 16) << 32);
			}
			return;
		}
		float ax = xyz[3] - xyz[0], ay = xyz[4] - xyz[1], az = xyz[5] - xyz[2], bx = xyz[6] - xyz[0], by = xyz[7] - xyz[1], bz = xyz[8] - xyz[2];
		float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx, l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
		l = l > 1e-6f ? 1f / l : 0f;
		int color = (tint >> 16 & 255 | tint & 0xFF00 | (tint & 255) << 16) | section, material = k.liquid == 1 ? TerrainMaterial.WATER : TerrainMaterial.EMISSIVE + 15;
		for (int v = 0; v < 4; v++, p += 20) {
			vertex(p, Packer.place(xyz[v * 3]) | Packer.place(xyz[v * 3 + 1]) << 16, Packer.place(xyz[v * 3 + 2]), color, Packer.texture(uv[v * 2]) | Packer.texture(uv[v * 2 + 1]) << 16, light, 1f, material, 0f,
					nx * l, ny * l, nz * l);
		}
	}

	@Override
	public void close() {
		quads.close();
	}
}
