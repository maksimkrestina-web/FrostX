package dev.nitrogenium.render.still;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Takes what a renderer of the game writes for one thing, and keeps the vertices. Anything but creature models and text means that the game goes on drawing the thing. */
final class StillCollector implements MultiBufferSource {
	private final List<ByteBufferBuilder> memory = new ArrayList<>();
	private final Map<RenderType, BufferBuilder> started = new LinkedHashMap<>();
	private boolean failed;

	@Override
	public VertexConsumer getBuffer(RenderType type) {
		BufferBuilder b = started.get(type);
		if (b != null) return b;
		VertexFormat f = type.format();
		if (type.mode() != VertexFormat.Mode.QUADS || f != DefaultVertexFormat.NEW_ENTITY && f != DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP) failed = true;
		int i = started.size();
		if (i == memory.size()) memory.add(new ByteBufferBuilder(8192));
		b = new BufferBuilder(memory.get(i), type.mode(), f);
		started.put(type, b);
		return b;
	}

	void begin() {
		started.clear();
		failed = false;
	}

	/** All that was handed in, or {@link Still#NEVER} if some of it was of an unknown kind. */
	Still finish() {
		List<Still.Part> parts = new ArrayList<>();
		for (Map.Entry<RenderType, BufferBuilder> e : started.entrySet()) {
			try (MeshData mesh = e.getValue().build()) {
				if (mesh != null && !failed) parts.add(part(StillModels.bucket(e.getKey()), mesh));
			}
		}
		started.clear();
		return failed ? Still.NEVER : new Still(parts.toArray(new Still.Part[0]));
	}

	private static Still.Part part(Bucket into, MeshData mesh) {
		int n = mesh.drawState().vertexCount(), words = (into.stride - 12) / 8;
		float[] at = new float[n * 3];
		long[] rest = new long[n * words];
		long p = MemoryUtil.memAddress(mesh.vertexBuffer());
		for (int v = 0, w = 0; v < n; v++) {
			for (int k = 0; k < 3; k++, p += 4) at[v * 3 + k] = MemoryUtil.memGetFloat(p);
			for (int k = 0; k < words; k++, p += 8) rest[w++] = MemoryUtil.memGetLong(p);
		}
		return new Still.Part(into, n, at, rest);
	}
}
