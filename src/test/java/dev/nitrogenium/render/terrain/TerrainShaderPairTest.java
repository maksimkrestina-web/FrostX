package dev.nitrogenium.render.terrain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shape of vanilla core/terrain (after imports are inlined), reduced to the lines the patch looks for. */
class TerrainShaderPairTest {
	/** 1.21.10: terrain imports DynamicTransforms (no Globals); the patch reads its texture matrix. */
	private static final String GLOBALS = """
			layout(std140) uniform DynamicTransforms {
			    mat4 ModelViewMat;
			    vec4 ColorModulator;
			    vec3 ModelOffset;
			    mat4 TextureMat;
			    float LineWidth;
			};
			""";

	private static final String VERTEX = "#version 330\n" + GLOBALS + """
			in vec3 Position;
			in vec4 Color;
			in ivec2 UV2;
			in vec3 Normal;
			out vec4 vertexColor;
			void main() {
			    vec3 pos = Position + ModelOffset;
			    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
			    vertexColor = Color * minecraft_sample_lightmap(Sampler2, UV2);
			}
			""";

	private static final String FRAGMENT = "#version 330\n" + GLOBALS + """
			in vec4 vertexColor;
			out vec4 fragColor;
			void main() {
			    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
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
		assertTrue(p.fragment().contains("#define NITRO_SUN_X TextureMat[1].w") && p.vertex().contains("#define NITRO_CAMERA TextureMat[3].xyz"));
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
	void missingStageOrTransformsLeavesBothUntouched() {
		assertNull(TerrainShader.patchPair(VERTEX, null, ""));
		assertNull(TerrainShader.patchPair(VERTEX.replace("mat4 TextureMat;", "mat4 OtherMat;"), FRAGMENT, ""));
	}
}
