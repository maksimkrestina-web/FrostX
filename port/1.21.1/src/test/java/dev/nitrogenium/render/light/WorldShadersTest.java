package dev.nitrogenium.render.light;

import java.io.IOException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shapes of the game's shaders (after imports are inlined), reduced to the lines the patcher looks for. */
class WorldShadersTest {
	private static final String TERRAIN_VERTEX = """
			#version 330
			in vec3 Position;
			in vec4 Color;
			in vec2 UV0;
			in ivec2 UV2;
			uniform sampler2D Sampler2;
			out vec4 vertexColor;
			void main() {
			    vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;
			    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
			    vertexColor = Color * minecraft_sample_lightmap(Sampler2, UV2);
			}
			""";
	private static final String TERRAIN_FRAGMENT = """
			#version 330
			in vec4 vertexColor;
			out vec4 fragColor;
			void main() {
			    vec4 color = (UseRgss == 1 ? sampleRGSS(Sampler0, texCoord0, 1.0f / TextureSize) : texture(Sampler0, texCoord0)) * vertexColor;
			    color = mix(FogColor, color, ChunkVisibility);
			    fragColor = color; // { a brace in a comment
			}
			""";
	private static final String ENTITY_VERTEX = """
			#version 330
			in vec3 Position;
			in vec4 Color;
			in ivec2 UV2;
			in vec3 Normal;
			void main() {
			    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
			    vertexColor = minecraft_mix_light(Light0_Direction, max(Light1_Direction, vec3(0.0)), Normal, Color);
			    lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);
			}
			""";
	private static final String ENTITY_FRAGMENT = """
			#version 330
			out vec4 fragColor;
			void main() {
			    fragColor = texture(Sampler0, texCoord0) * vertexColor * lightMapColor;
			}
			""";
	private static final String FOREIGN = "#version 330\nvoid main() {\n    gl_Position = vec4(0.0);\n}\n";

	private static WorldShaders.Pair patch(String path, String v, String f) throws IOException {
		return WorldShaders.patch("minecraft", path, v, f, "#define NITRO_TEST 1\n");
	}

	private static int count(String s, String part) {
		return (s.length() - s.replace(part, "").length()) / part.length();
	}

	@Test
	void terrainGetsItsOwnMain() throws IOException {
		WorldShaders.Pair p = patch("core/rendertype_solid", TERRAIN_VERTEX, TERRAIN_FRAGMENT);
		assertNotNull(p);
		assertTrue(p.vertex().startsWith("#version 330\n#define NITRO_TEST 1\n"));
		assertTrue(p.vertex().contains("#define NITRO_POSITION (Position + (ChunkPosition - CameraBlockPos) + CameraOffset)"));
		assertTrue(p.fragment().contains(
				"#define NITRO_TEXTURE ((UseRgss == 1 ? sampleRGSS(Sampler0, texCoord0, 1.0f / TextureSize) : texture(Sampler0, texCoord0)))"));
		assertTrue(p.fragment().contains("#define NITRO_VISIBILITY ChunkVisibility"));
		for (String s : new String[]{p.vertex(), p.fragment()}) {
			assertEquals(1, count(s, "void main()"));
			assertEquals(1, count(s, "uniform NitroFrame"));
		}
	}

	@Test
	void otherShadersKeepTheirMainUnderAnotherName() throws IOException {
		WorldShaders.Pair p = patch("core/rendertype_entity_solid", ENTITY_VERTEX, ENTITY_FRAGMENT);
		assertNotNull(p);
		assertEquals(1, count(p.vertex(), "void nitroGameMain()"));
		assertEquals(1, count(p.vertex(), "void main()"));
		// the game's light only counts in the interface
		assertTrue(p.vertex().contains("(nfState.x > 0.5 ? vec4(1.0) : texelFetch(Sampler2, UV2 / 16, 0))"));
		assertTrue(p.vertex().contains("(nfState.x > 0.5 ? (Color) : minecraft_mix_light(Light0_Direction, max(Light1_Direction, vec3(0.0)), Normal, Color))"));
		assertTrue(p.fragment().contains("#define NITRO_LIT"));
		assertTrue(p.fragment().contains("#define NITRO_OUT fragColor"));
	}

	@Test
	void oneForeignStageLeavesBothAlone() throws IOException {
		assertNull(patch("core/rendertype_solid", FOREIGN, TERRAIN_FRAGMENT));
		assertNull(patch("core/rendertype_solid", TERRAIN_VERTEX, FOREIGN));
		assertNull(patch("core/rendertype_solid", TERRAIN_VERTEX, null));
	}

	@Test
	void aChangedCreatureShaderAtLeastSpeaksLinearLight() throws IOException {
		String vertex = ENTITY_VERTEX.replace("in ivec2 UV2;\n", "");
		WorldShaders.Pair p = patch("core/rendertype_entity_solid", vertex, ENTITY_FRAGMENT);
		assertNotNull(p);
		assertEquals(vertex, p.vertex());
		assertTrue(p.fragment().contains("#define NITRO_SCREEN"));
		assertFalse(p.fragment().contains("#define NITRO_LIT"));
	}

	@Test
	void interfaceAndPostEffectsStayAsTheyAre() throws IOException {
		assertNull(patch("core/rendertype_gui", ENTITY_VERTEX, ENTITY_FRAGMENT));
		assertNull(patch("post/blur", ENTITY_VERTEX, ENTITY_FRAGMENT));
		assertNull(patch("core/rendertype_outline", ENTITY_VERTEX, ENTITY_FRAGMENT));
	}

	@Test
	void settingsKeepTheirMeaningAcrossVersions() {
		LightSettings s = new LightSettings();
		s.enabled = true;
		s.preset = LightSettings.Preset.ULTRA;
		s.contrast = 1.4; // a value of the old shaders
		s.sanitize();
		assertTrue(s.enabled);
		assertEquals(LightSettings.Shadows.ULTRA, s.shadows);
		assertEquals(1.0, s.contrast, 1e-9);
		s.contrast = 1.2;
		s.sanitize();
		assertEquals(1.2, s.contrast, 1e-9);
		int key = s.compileKey();
		String defines = s.defines();
		s.exposure = 1;
		assertEquals(key, s.compileKey());
		s.mirror = false;
		assertTrue(key != s.compileKey() && !defines.equals(s.defines()));
	}
}
