package dev.nitrogenium.compat;

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.renderpearl.api.vertex.VertexFormatElement;

/**
 * Vertex layout queries used by the mesh readers (material tags, face sorting, animated textures,
 * entity capture). Minecraft 26.2 builds vertex formats from named attributes with a {@code GpuFormat}
 * instead of the fixed {@code VertexFormatElement} constants, so this is the version-specific part.
 */
public final class VertexLayout {
	/** The vertex attributes Nitrogenium reads, with the data layout it expects. */
	public enum Attr {
		POSITION(DefaultVertexFormat.POSITION_SEMANTIC_NAME),
		COLOR(DefaultVertexFormat.COLOR_SEMANTIC_NAME),
		UV0(DefaultVertexFormat.UV0_SEMANTIC_NAME),
		UV1(DefaultVertexFormat.UV1_SEMANTIC_NAME),
		UV2(DefaultVertexFormat.UV2_SEMANTIC_NAME),
		NORMAL(DefaultVertexFormat.NORMAL_SEMANTIC_NAME);

		final String name;

		Attr(String name) {
			this.name = name;
		}
	}

	private VertexLayout() {
	}

	public static boolean isQuads(MeshData.DrawState state) {
		return state.primitiveTopology() == PrimitiveTopology.QUADS;
	}

	public static boolean isQuads(PrimitiveTopology topology) {
		return topology == PrimitiveTopology.QUADS;
	}

	public static boolean has(VertexFormat format, Attr attr) {
		return format.contains(attr.name);
	}

	/**
	 * Byte offset of the attribute, or -1 if the format lacks it or stores it differently from vanilla's
	 * own block/entity layout (float position and UV0, byte normal), which the readers rely on.
	 */
	public static int offset(VertexFormat format, Attr attr) {
		if (!format.contains(attr.name)) return -1;
		VertexFormatElement e = format.getElement(attr.name);
		if (e == null) return -1;
		switch (attr) {
			case POSITION:
				if (e.format() != DefaultVertexFormat.POSITION_FORMAT) return -1;
				break;
			case UV0:
				if (e.format() != DefaultVertexFormat.UV0_FORMAT) return -1;
				break;
			case NORMAL:
				if (e.format() != DefaultVertexFormat.NORMAL_FORMAT) return -1;
				break;
			default:
				break;
		}
		return e.offset();
	}
}
