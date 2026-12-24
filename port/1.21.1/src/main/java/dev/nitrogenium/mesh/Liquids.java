package dev.nitrogenium.mesh;

import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Water and lava. The shape is the game's; it is worked out on the mesher's cells. */
final class Liquids {
	private static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
	/** The game's order of the four sides. */
	private static final int[] AROUND = {NORTH, EAST, SOUTH, WEST};
	/** A surface lies a little below its block's side, so the two do not flicker. */
	private static final float GAP = 0.001F;

	private final Mesher mesher;
	private final Looks looks;
	private final float[] xyz = new float[12], uv = new float[8];
	private float sum, weight;

	Liquids(Mesher mesher) {
		this.mesher = mesher;
		looks = mesher.looks;
	}

	/** Whether a block hides the side of a liquid of this height that touches it. */
	static boolean hides(BlockState s, int side, float height) {
		VoxelShape shape = Looks.side(s, Looks.DIRECTIONS[side ^ 1]);
		if (shape.isEmpty()) return false;
		if (shape == Shapes.block()) return side != UP || height == 1.0F;
		return Shapes.blockOccudes(Shapes.box(0.0, 0.0, 0.0, 1.0, height, 1.0), s.getOcclusionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO), Looks.DIRECTIONS[side]);
	}

	private Look at(int i) {
		return mesher.look(mesher.cell(i));
	}

	void draw(Look k, int i, int x, int y, int z) {
		int kind = k.liquid;
		Look[] next = around;
		int shown = 0;
		for (int d = 0; d < 6; d++) {
			next[d] = at(i + Mesher.STEP[d]);
			if (next[d].liquid != kind && (d == UP || (k.holds >> d & 1) == 0)) shown |= 1 << d;
		}
		if ((shown & 1) != 0 && hides(next[DOWN].state, DOWN, 0.8888889F)) shown &= ~1;
		if (shown == 0) return;
		float own = height(kind, i, k), ne = 1f, nw = 1f, se = 1f, sw = 1f;
		if (own < 1f) {
			float n = height(kind, i + Mesher.STEP[NORTH], next[NORTH]), s = height(kind, i + Mesher.STEP[SOUTH], next[SOUTH]);
			float e = height(kind, i + Mesher.STEP[EAST], next[EAST]), w = height(kind, i + Mesher.STEP[WEST], next[WEST]);
			ne = corner(kind, own, n, e, i + Mesher.STEP[NORTH] + Mesher.STEP[EAST]);
			nw = corner(kind, own, n, w, i + Mesher.STEP[NORTH] + Mesher.STEP[WEST]);
			se = corner(kind, own, s, e, i + Mesher.STEP[SOUTH] + Mesher.STEP[EAST]);
			sw = corner(kind, own, s, w, i + Mesher.STEP[SOUTH] + Mesher.STEP[WEST]);
		}
		int tint = kind == 2 ? 0xFFFFFF : BiomeColors.getAverageWaterColor(mesher.region, mesher.pos), here = -1;
		float up = looks.shade[UP * 2 + 1], floor = (shown & 1) != 0 ? GAP : 0f;
		TextureAtlasSprite still = looks.still[kind], flowing = looks.flowing[kind];
		if ((shown & 1 << UP) != 0 && !hides(next[UP].state, UP, Math.min(Math.min(nw, sw), Math.min(se, ne)))) {
			nw -= GAP;
			sw -= GAP;
			se -= GAP;
			ne -= GAP;
			here = light(i);
			Vec3 flow = rests(k) ? Vec3.ZERO : k.state.getFluidState().getFlow(mesher.region, mesher.pos);
			float u0, v0, u1, v1, u2, v2, u3, v3;
			long animation;
			if (flow.x == 0.0 && flow.z == 0.0) {
				u0 = u1 = still.getU(0f);
				v0 = v3 = still.getV(0f);
				u2 = u3 = still.getU(1f);
				v1 = v2 = still.getV(1f);
				animation = looks.stillAnimation[kind];
			} else {
				float angle = (float) Mth.atan2(flow.z, flow.x) - (float) (Math.PI / 2);
				float s = Mth.sin(angle) * 0.25F, c = Mth.cos(angle) * 0.25F;
				u0 = flowing.getU(0.5F + (-c - s));
				v0 = flowing.getV(0.5F + (-c + s));
				u1 = flowing.getU(0.5F + (-c + s));
				v1 = flowing.getV(0.5F + (c + s));
				u2 = flowing.getU(0.5F + (c + s));
				v2 = flowing.getV(0.5F + (c - s));
				u3 = flowing.getU(0.5F + (c - s));
				v3 = flowing.getV(0.5F + (-c - s));
				animation = looks.flowingAnimation[kind];
			}
			// a little inside of the picture
			float mu = (u0 + u1 + u2 + u3) / 4f, mv = (v0 + v1 + v2 + v3) / 4f, in = still.uvShrinkRatio();
			u0 = Mth.lerp(in, u0, mu);
			u1 = Mth.lerp(in, u1, mu);
			u2 = Mth.lerp(in, u2, mu);
			u3 = Mth.lerp(in, u3, mu);
			v0 = Mth.lerp(in, v0, mv);
			v1 = Mth.lerp(in, v1, mv);
			v2 = Mth.lerp(in, v2, mv);
			v3 = Mth.lerp(in, v3, mv);
			vertex(0, x, y + nw, z, u0, v0);
			vertex(1, x, y + sw, z + 1f, u1, v1);
			vertex(2, x + 1f, y + se, z + 1f, u2, v2);
			vertex(3, x + 1f, y + ne, z, u3, v3);
			mesher.liquid(k, xyz, uv, tint, up, here, animation);
			if (fromBelow(kind, i + Mesher.PLANE)) {
				vertex(1, x + 1f, y + ne, z, u3, v3);
				vertex(2, x + 1f, y + se, z + 1f, u2, v2);
				vertex(3, x, y + sw, z + 1f, u1, v1);
				mesher.liquid(k, xyz, uv, tint, up, here, animation);
			}
		}
		if ((shown & 1) != 0) {
			float u0 = still.getU0(), u1 = still.getU1(), v0 = still.getV0(), v1 = still.getV1();
			vertex(0, x, y + floor, z + 1f, u0, v1);
			vertex(1, x, y + floor, z, u0, v0);
			vertex(2, x + 1f, y + floor, z, u1, v0);
			vertex(3, x + 1f, y + floor, z + 1f, u1, v1);
			mesher.liquid(k, xyz, uv, tint, looks.shade[1], light(i - Mesher.PLANE), looks.stillAnimation[kind]);
		}
		if ((shown & 0b111100) == 0) return;
		if (here < 0) here = light(i);
		for (int d : AROUND) {
			if ((shown >> d & 1) == 0) continue;
			float h0, h1, x0 = x, x1 = x, z0 = z, z1 = z;
			switch (d) {
				case NORTH -> {
					h0 = nw;
					h1 = ne;
					x1 = x + 1f;
					z0 = z1 = z + GAP;
				}
				case SOUTH -> {
					h0 = se;
					h1 = sw;
					x0 = x + 1f;
					z0 = z1 = z + 1f - GAP;
				}
				case WEST -> {
					h0 = sw;
					h1 = nw;
					x0 = x1 = x + GAP;
					z0 = z + 1f;
				}
				default -> {
					h0 = ne;
					h1 = se;
					x0 = x1 = x + 1f - GAP;
					z1 = z + 1f;
				}
			}
			BlockState beside = next[d].state;
			if (hides(beside, d, Math.max(h0, h1))) continue;
			boolean window = kind == 1 && (beside.getBlock() instanceof HalfTransparentBlock || next[d].leaves);
			TextureAtlasSprite s = window ? looks.overlay : flowing;
			float u0 = s.getU(0f), u1 = s.getU(0.5F), v0 = s.getV((1f - h0) * 0.5F), v1 = s.getV((1f - h1) * 0.5F), low = s.getV(0.5F);
			float shade = up * looks.shade[(d < WEST ? NORTH : WEST) * 2 + 1];
			long animation = window ? 0 : looks.flowingAnimation[kind];
			vertex(0, x0, y + h0, z0, u0, v0);
			vertex(1, x1, y + h1, z1, u1, v1);
			vertex(2, x1, y + floor, z1, u1, low);
			vertex(3, x0, y + floor, z0, u0, low);
			mesher.liquid(k, xyz, uv, tint, shade, here, animation);
			if (window) continue;
			vertex(0, x0, y + floor, z0, u0, low);
			vertex(1, x1, y + floor, z1, u1, low);
			vertex(2, x1, y + h1, z1, u1, v1);
			vertex(3, x0, y + h0, z0, u0, v0);
			mesher.liquid(k, xyz, uv, tint, shade, here, animation);
		}
	}

	private final Look[] around = new Look[6];

	private void vertex(int v, float x, float y, float z, float u, float t) {
		xyz[v * 3] = x;
		xyz[v * 3 + 1] = y;
		xyz[v * 3 + 2] = z;
		uv[v * 2] = u;
		uv[v * 2 + 1] = t;
	}

	/** Nothing around makes it flow: every neighbour is as high as it is, or a wall. */
	private boolean rests(Look k) {
		for (int d : AROUND) {
			Look n = around[d];
			if (n.liquid == k.liquid ? n.height != k.height : n.liquid == 0 && !n.stops) return false;
		}
		return true;
	}

	/** Whether the surface can be seen from below at an angle. */
	private boolean fromBelow(int kind, int above) {
		for (int x = -1; x <= 1; x++) {
			for (int z = -Mesher.ROW; z <= Mesher.ROW; z += Mesher.ROW) {
				int c = mesher.cell(above + x + z);
				if ((c & Look.SOLID) == 0 && mesher.look(c).liquid != kind) return true;
			}
		}
		return false;
	}

	private float height(int kind, int i, Look k) {
		if (k.liquid == kind) return at(i + Mesher.PLANE).liquid == kind ? 1f : k.height;
		return k.wall ? -1f : 0f;
	}

	/** Height at a corner between four blocks. */
	private float corner(int kind, float own, float a, float b, int opposite) {
		if (b >= 1f || a >= 1f) return 1f;
		sum = weight = 0f;
		if (b > 0f || a > 0f) {
			float h = height(kind, opposite, at(opposite));
			if (h >= 1f) return 1f;
			add(h);
		}
		add(own);
		add(b);
		add(a);
		return sum / weight;
	}

	private void add(float h) {
		if (h >= 0.8F) {
			sum += h * 10f;
			weight += 10f;
		} else if (h >= 0f) {
			sum += h;
			weight++;
		}
	}

	/** The brighter one of the block and the one above it. */
	private int light(int i) {
		int a = mesher.light(i), b = mesher.light(i + Mesher.PLANE);
		return Math.max(a & 0xFF, b & 0xFF) | Math.max(a >> 16 & 0xFF, b >> 16 & 0xFF) << 16;
	}
}
