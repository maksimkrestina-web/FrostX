package dev.nitrogenium.engine;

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
	public static final String[] ATTRIBUTES = {"nitroAt", "nitroTint", "nitroTexture", "nitroMore", "nitroRegion"};

	/** Bytes of a vertex and of four. */
	public final int stride, quad;

	Format(int stride) {
		this.stride = stride;
		quad = stride * 4;
	}

	/** For the bound vertex array and array buffer. */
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

	/** Unpacks a vertex into the names the game's shaders use. {@code nitroFetch()} must run first in {@code main}. */
	public String shader(boolean fading) {
		return """
				in uvec4 nitroAt;
				in uvec4 nitroTint;
				in uvec2 nitroTexture;
				%sin ivec4 nitroRegion;
				vec3 Position;
				vec4 Color;
				vec2 UV0;
				ivec2 UV2;
				ivec3 nitroOrigin;
				%svoid nitroFetch() {
				    uint s = nitroTint.w;
				    Position = vec3(nitroAt.xyz) * (1.0 / 2048.0) - 8.0;
				    Color = vec4(vec3(nitroTint.xyz) * (1.0 / 255.0), %s);
				    UV0 = vec2(nitroTexture) * (1.0 / 65536.0);
				    UV2 = ivec2(nitroAt.w & 127u, nitroAt.w >> 7u & 127u) * 2%s;
				    nitroOrigin = nitroRegion.xyz + ivec3(s & 7u, s >> 6u, s >> 3u & 7u) * 16;
				%s}
				""".formatted(this == WIDE ? "in uvec4 nitroMore;\n" : "",
				fading ? "uniform uint nitroFade[64];\nflat out float nitroShown;\n" : "",
				this == WIDE ? "float(nitroMore.x) * (1.0 / 255.0)" : "1.0",
				this == WIDE ? " + ivec2(nitroMore.yz) * 256" : "",
				fading ? "    nitroShown = float(nitroFade[s >> 2u] >> ((s & 3u) * 8u) & 255u) * (1.0 / 255.0);\n" : "");
	}
}
