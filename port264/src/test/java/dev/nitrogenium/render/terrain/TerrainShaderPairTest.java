package dev.nitrogenium.render.terrain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shape of vanilla core/terrain (after imports are inlined), reduced to the lines the patch looks for. */
class TerrainShaderPairTest {
	private static final String GLOBALS = """
			layout(std140) uniform Globals {
			    ivec3 CameraBlockPos;
			    vec3 CameraOffset;
			    vec2 ScreenSize;
			    float GameTime;
			};
			""";

	private static final String VERTEX = "#version 330\n" + GLOBALS + """
			in vec3 Position;
			in vec4 Color;
			in ivec2 UV2;
			in vec3 Normal;
			out vec4 vertexColor;
			void main() {
			    vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;
			    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
			    vertexColor = Color * minecraft_sample_lightmap(Sampler2, UV2);
			}
			""";

	private static final String FRAGMENT = "#version 330\n" + GLOBALS + """
			in vec4 vertexColor;
			out vec4 fragColor;
			void main() {
			    vec4 color = texture(Sampler0, texCoord0) * vertexColor;
			    fragColor = color;
			}
			""";

	private static final String FOREIGN = "#version 330\nvoid main() {\n    gl_Position = vec4(0.0);\n}\n";

	@Test
	void vanillaPairIsPatchedTogether() {
		TerrainShader.Patched p = TerrainShader.patchPair(VERTEX, FRAGMENT, "#define NITRO_WAVING\n");
		assertNotNull(p);
		assertTrue(p.vertex().contains("out float nitroTag;"));
		assertTrue(p.fragment().contains("in float nitroTag;"));
		assertTrue(p.vertex().startsWith("#version 330\n#define NITRO_WAVING\n"));
		assertTrue(p.fragment().contains("float NitroSunX;") && p.vertex().contains("float NitroSunY;"));
	}

	@Test
	void foreignVertexStageLeavesBothUntouched() {
		assertNull(TerrainShader.patchPair(FOREIGN, FRAGMENT, ""));
	}

	@Test
	void foreignFragmentStageLeavesBothUntouched() {
		assertNull(TerrainShader.patchPair(VERTEX, FOREIGN, ""));
	}

	@Test
	void missingStageOrGlobalsLeavesBothUntouched() {
		assertNull(TerrainShader.patchPair(VERTEX, null, ""));
		assertNull(TerrainShader.patchPair(VERTEX.replace("ivec3 CameraBlockPos;", "ivec3 BlockPos;"), FRAGMENT, ""));
	}

	/** 26.4: faces unpacked in the shader, globals from an include. */
	@Test
	void packedFacesArePatched() {
		String vertex = """
				#version 330
				#extension GL_ARB_separate_shader_objects : require
				void main() {
				    VertexData vertexData = decodeVertex(TerrainVertexBuffer, BufferStartOffsets, gl_VertexIndex);
				    int unused = PER_FACE_INCREMENT;
				    vec3 pos = vertexData.position + (ChunkPosition - CameraBlockPos) + CameraOffset;
				    vertexColor = vertexData.color * sample_lightmap(Sampler2, vertexData.UV2);
				}
				""";
		TerrainShader.Patched p = TerrainShader.patchPair(vertex, FRAGMENT, "");
		assertNotNull(p);
		assertTrue(p.vertex().contains("pos += nitroWave(nitroW, nitroT);"));
		assertTrue(p.vertex().indexOf("ivec2 nitroUV2") == p.vertex().lastIndexOf("ivec2 nitroUV2"));
		assertNull(TerrainShader.patchPair(vertex.replace("CameraBlockPos", "BlockPos"), FRAGMENT, ""));
	}
}
