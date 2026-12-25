package dev.nitrogenium.far;

import dev.nitrogenium.gfx.Buf;
import dev.nitrogenium.gfx.Gfx;
import dev.nitrogenium.gfx.Paint;
import dev.nitrogenium.gfx.Pass;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/** Hands the chosen fields to the GPU: one block of numbers for the picture, a small one for each field, and the calls. */
final class Tiles {
	/** Bytes of the numbers every shader gets. */
	static final int VIEW = 256;
	private static final int TILE = 32, MOST = Nodes.MOST + 300;

	/** {@link #LEAVES}: the thin part of fields that look as the game draws them. */
	static final int SOLID = 0, WATER = 1, THIN = 2, SEA = 3, MODEL = 4, LEAVES = 5; // SEA: water that nothing shines through, near before far

	private final Buf[] buffers = new Buf[3];
	private ByteBuffer bytes;
	private int step, head, one;
	private int drawn, going;
	private final int[] parts = new int[12];
	int calls;

	/** What all shaders of the far world have in common; the second is for the quads of real models. */
	static Paint.Maker fields(String name, String fragment) {
		return Paint.of(name, Paint.Form.FIELD, "far/world", fragment).numbers("FarView", "FarTile");
	}

	static Paint.Maker models(String name, String fragment) {
		return Paint.of(name, Paint.Form.MODEL, "far/model", fragment).numbers("FarView", "FarTile").bothSides();
	}

	private static int up(int v, int to) {
		return (v + to - 1) / to * to;
	}

	/** Room for the numbers of the picture: {@link #VIEW} bytes. */
	ByteBuffer begin() {
		int align = Gfx.align();
		head = up(VIEW, align);
		one = up(TILE, align);
		if (bytes == null) bytes = MemoryUtil.memAlloc(head + one * MOST);
		return bytes.clear();
	}

	/** Everything on its way to the GPU. */
	void end(double x, double y, double z) {
		drawn = Nodes.DRAWN.size();
		going = Math.min(Nodes.GOING.size(), MOST - drawn);
		int most = 1;
		for (int i = 0; i < drawn + going; i++) {
			Nodes.Node n = node(i);
			double s = Field.N << n.level;
			bytes.position(head + one * i);
			bytes.putFloat((float) (n.x * s - x)).putFloat((float) -y).putFloat((float) (n.z * s - z)).putFloat(1 << n.level);
			bytes.putFloat((float) ((long) n.x * (long) s & Cover.SIDE * 16 - 1)).putFloat((float) ((long) n.z * (long) s & Cover.SIDE * 16 - 1)).putFloat(n.in().partly ? 1f : 0f).putFloat(Nodes.fade(n));
			most = Math.max(most, Math.max(Math.max(n.solidCount, n.modelCount), Math.max(n.waterCount, n.thinCount)));
		}
		bytes.position(0).limit(head + one * Math.max(1, drawn + going));
		step = (step + 1) % buffers.length;
		if (buffers[step] == null) buffers[step] = Buf.numbers("far uniforms", head + one * MOST);
		buffers[step].write(bytes);
		Pass.quads(most);
		calls = 0;
	}

	private Nodes.Node node(int i) {
		return i < drawn ? Nodes.DRAWN.get(i) : Nodes.GOING.get(i - drawn);
	}

	/** The numbers of the picture. */
	void view(Pass p) {
		p.numbers("FarView", buffers[step], 0, VIEW);
	}

	/**
	 * @param holes 0: only fields that are drawn whole, 1: only those a part of which may be missing, 2: all
	 * @param reach fields farther away are left out
	 */
	void draw(Pass p, int kind, int holes, float reach, boolean cull, double x, double y, double z) {
		draw(p, kind, holes, reach, cull, x, y, z, Shell.PLANTS | Shell.SHAPES);
	}

	/** @param things which of the thin things: {@link Shell#PLANTS}, {@link Shell#SHAPES} */
	void draw(Pass p, int kind, int holes, float reach, boolean cull, double x, double y, double z, int things) {
		int count = drawn + going;
		boolean back = kind == WATER;
		if (kind == SEA) kind = WATER;
		for (int k = 0; k < count; k++) {
			int i = back ? count - 1 - k : k; // water far before near, the rest near before far
			Nodes.Node n = node(i);
			int quads = kind == SOLID ? n.solidCount : kind == WATER ? n.waterCount : kind == MODEL ? n.modelCount : n.thinCount;
			Nodes.Seat in = n.in();
			if (quads == 0 || in.distance > reach || kind == THIN && (n.made & Shell.FINE) != 0 || kind == LEAVES && (n.made & Shell.FINE) == 0) continue;
			boolean missing = in.partly || in.comes != 0 || in.goes != 0;
			if (holes != 2 && missing != (holes == 1)) continue;
			int ranges = 2;
			parts[0] = 0;
			parts[1] = quads;
			if (kind == THIN || kind == MODEL) {
				int plants = kind == THIN ? n.plantCount : n.modelPlants;
				if ((things & Shell.PLANTS) == 0) parts[0] = plants;
				if ((things & Shell.SHAPES) == 0) parts[1] = plants;
				if (parts[0] == parts[1]) continue;
			}
			if (kind == SOLID && cull) ranges = Nodes.facing(n, x, y, z, parts);
			if (ranges == 0) continue;
			p.numbers("FarTile", buffers[step], head + (long) one * i, TILE);
			p.shapes(kind == SOLID ? n.solid : kind == WATER ? n.water : kind == MODEL ? n.model : n.thin);
			for (int r = 0; r < ranges; r += 2) {
				p.draw(parts[r], parts[r + 1] - parts[r]);
				calls++;
			}
		}
	}
}
