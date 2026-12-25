package dev.nitrogenium.far;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import dev.nitrogenium.Nitrogenium;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/** Hands the chosen fields to the GPU: one block of numbers for the picture, a small one for each field, and the calls. */
final class Tiles {
	/** Bytes of the numbers every shader gets. */
	static final int VIEW = 256;
	private static final int TILE = 32, MOST = Nodes.MOST + 300;

	/** {@link #LEAVES}: the thin part of fields that look as the game draws them. */
	static final int SOLID = 0, WATER = 1, THIN = 2, SEA = 3, MODEL = 4, LEAVES = 5; // SEA: water that nothing shines through, near before far

	private final GpuBuffer[] buffers = new GpuBuffer[3];
	private ByteBuffer bytes;
	private int step, head, one;
	private GpuBuffer indices;
	private VertexFormat.IndexType type;
	private int drawn, going;
	private final int[] parts = new int[12];
	int calls;

	static Identifier id(String name) {
		return Identifier.fromNamespaceAndPath(Nitrogenium.MOD_ID, name);
	}

	/** What all shaders of the far world have in common. */
	static RenderPipeline.Snippet pipeline(String vertex) {
		VertexFormat f = VertexFormat.builder().add("UV1", VertexFormatElement.UV1).add("UV2", VertexFormatElement.UV2).add("Color", VertexFormatElement.COLOR).build();
		return RenderPipeline.builder().withVertexShader(id(vertex)).withVertexFormat(f, VertexFormat.Mode.QUADS)
				.withUniform("FarView", UniformType.UNIFORM_BUFFER).withUniform("FarTile", UniformType.UNIFORM_BUFFER)
				.withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST).buildSnippet();
	}

	/** The same for the quads of real models. */
	static RenderPipeline.Snippet modelPipeline(String vertex) {
		VertexFormat f = VertexFormat.builder().add("UV0", VertexFormatElement.UV0).add("UV1", VertexFormatElement.UV1).add("UV2", VertexFormatElement.UV2).add("Color", VertexFormatElement.COLOR).build();
		return RenderPipeline.builder().withVertexShader(id(vertex)).withVertexFormat(f, VertexFormat.Mode.QUADS)
				.withUniform("FarView", UniformType.UNIFORM_BUFFER).withUniform("FarTile", UniformType.UNIFORM_BUFFER).withCull(false)
				.withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST).buildSnippet();
	}

	private static int up(int v, int to) {
		return (v + to - 1) / to * to;
	}

	/** Room for the numbers of the picture: {@link #VIEW} bytes. */
	ByteBuffer begin() {
		int align = Math.max(16, RenderSystem.getDevice().getUniformOffsetAlignment());
		head = up(VIEW, align);
		one = up(TILE, align);
		if (bytes == null) bytes = MemoryUtil.memAlloc(head + one * MOST);
		return bytes.clear();
	}

	/** Everything on its way to the GPU. */
	void end(double x, double y, double z) {
		GpuDevice device = RenderSystem.getDevice();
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
		if (buffers[step] == null) buffers[step] = device.createBuffer(() -> "nitrogenium far uniforms", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, head + one * MOST);
		CommandEncoder c = device.createCommandEncoder();
		c.writeToBuffer(buffers[step].slice(0, bytes.remaining()), bytes);
		var sequence = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
		indices = sequence.getBuffer(most * 6);
		type = sequence.type();
		calls = 0;
	}

	private Nodes.Node node(int i) {
		return i < drawn ? Nodes.DRAWN.get(i) : Nodes.GOING.get(i - drawn);
	}

	GpuBufferSlice view() {
		return buffers[step].slice(0, VIEW);
	}

	/** A pipeline has been set. */
	void bind(RenderPass p) {
		p.setUniform("FarView", view());
		p.setIndexBuffer(indices, type);
	}

	/**
	 * @param holes 0: only fields that are drawn whole, 1: only those a part of which may be missing, 2: all
	 * @param reach fields farther away are left out
	 */
	void draw(RenderPass p, int kind, int holes, float reach, boolean cull, double x, double y, double z) {
		draw(p, kind, holes, reach, cull, x, y, z, Shell.PLANTS | Shell.SHAPES);
	}

	/** @param things which of the thin things: {@link Shell#PLANTS}, {@link Shell#SHAPES} */
	void draw(RenderPass p, int kind, int holes, float reach, boolean cull, double x, double y, double z, int things) {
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
			p.setUniform("FarTile", buffers[step].slice(head + (long) one * i, TILE));
			p.setVertexBuffer(0, kind == SOLID ? n.solid : kind == WATER ? n.water : kind == MODEL ? n.model : n.thin);
			for (int r = 0; r < ranges; r += 2) {
				p.drawIndexed(0, parts[r] * 6, (parts[r + 1] - parts[r]) * 6, 1);
				calls++;
			}
		}
	}
}
