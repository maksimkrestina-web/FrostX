package dev.nitrogenium.engine;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * How a vertex of the terrain is stored. 16 bytes, half of what the game uses:
 * <pre>
 * x y z   16 bits each, 1/2048 block, from 8 blocks below the section to 24 above
 * light   16 bits: lamps 7, sky 7, two free
 * r g b   8 bits each: the block's tint and shade
 * section 8 bits: which of its region
 * u v     16 bits each, 1/65536 of the atlas
 * </pre>
 * {@link #WIDE} adds four bytes: the vertex colour's alpha and the high bytes of both light levels, in which the
 * mod's shaders keep the material, the occlusion and the colour of lamp light.
 */
public enum Format {
	NARROW(16), WIDE(20);

	/** The attributes in a shader, by their place. */
	public static final String[] ATTRIBUTES = {"neAt", "neTint", "neTexture", "neMore", "neRegion"};
	/** Where a region is, once per draw. */
	public static final VertexFormat REGION = VertexFormat.builder(1).addAttribute("neRegion", GpuFormat.RGBA32_SINT).build();

	/** Bytes of a vertex and of four. */
	public final int stride, quad;
	/** For the game's pipelines. */
	public final VertexFormat binding;

	Format(int stride) {
		this.stride = stride;
		quad = stride * 4;
		VertexFormat.Builder b = VertexFormat.builder(0).addAttribute("neAt", GpuFormat.RGBA16_UINT).addAttribute("neTint", GpuFormat.RGBA8_UINT).addAttribute("neTexture", GpuFormat.RG16_UINT);
		if (stride > 16) b.addAttribute("neMore", GpuFormat.RGBA8_UINT);
		binding = b.build();
	}

	/** For the bound vertex array and array buffer: shadow maps in OpenGL. */
	void attributes() {
		for (int i = Heaps.POSITION; i <= Heaps.TEXTURE; i++) GL20.glEnableVertexAttribArray(i);
		GL30.glVertexAttribIPointer(Heaps.POSITION, 4, GL11.GL_UNSIGNED_SHORT, stride, 0L);
		GL30.glVertexAttribIPointer(Heaps.TINT, 4, GL11.GL_UNSIGNED_BYTE, stride, 8L);
		GL30.glVertexAttribIPointer(Heaps.TEXTURE, 2, GL11.GL_UNSIGNED_SHORT, stride, 12L);
		if (this == WIDE) {
			GL20.glEnableVertexAttribArray(Heaps.MORE);
			GL30.glVertexAttribIPointer(Heaps.MORE, 4, GL11.GL_UNSIGNED_BYTE, stride, 16L);
		}
	}

	/** Unpacks a vertex into the names the game's shaders use. {@code neFetch()} must run first in {@code main}. */
	public String shader(boolean fading) {
		return """
				layout(location = 0) in uvec4 neAt;
				layout(location = 1) in uvec4 neTint;
				layout(location = 2) in uvec2 neTexture;
				%slayout(location = 4) in ivec4 neRegion;
				vec3 Position;
				vec4 Color;
				vec2 UV0;
				ivec2 UV2;
				ivec3 neOrigin;
				float neShown = 1.0;
				%svoid neFetch() {
				    uint s = neTint.w;
				    Position = vec3(neAt.xyz) * (1.0 / 2048.0) - 8.0;
				    Color = vec4(vec3(neTint.xyz) * (1.0 / 255.0), %s);
				    UV0 = vec2(neTexture) * (1.0 / 65536.0);
				    UV2 = ivec2(neAt.w & 127u, neAt.w >> 7u & 127u) * 2%s;
				    neOrigin = neRegion.xyz + ivec3(s & 7u, s >> 6u, s >> 3u & 7u) * 16;
				%s}
				""".formatted(this == WIDE ? "layout(location = 3) in uvec4 neMore;\n" : "",
				fading ? "layout(std140) uniform NeFade {\n    uvec4 neFade[16];\n};\n" : "",
				this == WIDE ? "float(neMore.x) * (1.0 / 255.0)" : "1.0",
				this == WIDE ? " + ivec2(neMore.yz) * 256" : "",
				fading ? "    neShown = float(neFade[s >> 4u][s >> 2u & 3u] >> ((s & 3u) * 8u) & 255u) * (1.0 / 255.0);\n" : "");
	}
}
