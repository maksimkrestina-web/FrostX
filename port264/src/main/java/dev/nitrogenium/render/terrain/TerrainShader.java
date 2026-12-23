package dev.nitrogenium.render.terrain;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.compat.Compat;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.post.ShaderSettings;
import java.util.Locale;
import net.minecraft.client.Minecraft;

/**
 * Built-in terrain effects (waving leaves and plants, animated water). The game's own
 * {@code core/terrain} shader source is patched when it is handed to the GPU device, so resource
 * packs that do not touch that shader keep working and nothing is overwritten on disk. Settings
 * become {@code #define}s; when they change the pipeline cache is cleared and the shaders recompile.
 */
public final class TerrainShader {
	private static volatile String applied;
	private static boolean taggedBuild;
	private static boolean warned;
	private static volatile int patched;

	/** How many shader sources were patched since start (diagnostics). */
	public static int patchedCount() {
		return patched;
	}

	private TerrainShader() {
	}

	private static ShaderSettings s() {
		return NitrogeniumConfig.get().shaders;
	}

	/** Whether chunk meshing should write material tags. */
	public static boolean tagging() {
		ShaderSettings s = s();
		return patchOk && s.enabled && (s.waving || s.water || s.coloredLight) && !Compat.shadersActive();
	}

	private static volatile boolean patchOk;
	private static int builtSignature = -1;

	private static int signature() {
		ShaderSettings s = s();
		boolean t = tagging();
		return (t ? 1 : 0) | (t && s.coloredLight ? 2 : 0);
	}

	private static String fmt(double v) {
		return String.format(Locale.ROOT, "%.4f", v);
	}

	/** The #define block for the current settings (empty = vanilla look). */
	public static String defines() {
		ShaderSettings s = s();
		if (!s.enabled) return "";
		StringBuilder b = new StringBuilder();
		if (s.waving) {
			b.append("#define NITRO_WAVING\n");
			b.append("#define NITRO_LEAVES ").append(fmt(s.wavingLeaves)).append('\n');
			b.append("#define NITRO_PLANTS ").append(fmt(s.wavingPlants)).append('\n');
			b.append("#define NITRO_WIND ").append(fmt(s.windSpeed)).append('\n');
		}
		if (s.sunLighting > 0 || s.torchWarmth > 0) {
			b.append("#define NITRO_LIGHTING\n");
			b.append("#define NITRO_SUNLIGHT ").append(fmt(s.sunLighting)).append('\n');
			b.append("#define NITRO_TORCH ").append(fmt(s.torchWarmth)).append('\n');
		}
		// sky light in alpha: shadows use it, and the fog keeps caves and interiors clear with it
		if ((s.shadows || s.fog) && !dev.nitrogenium.compat.GlContext.absent()) b.append("#define NITRO_SKYALPHA\n");
		if (s.coloredLight) b.append("#define NITRO_COLORED_LIGHT\n");
		if (s.water) {
			float[] tint = dev.nitrogenium.render.post.PostProcessor.tintMultiplier(s.waterTintHue, s.waterTintStrength);
			b.append("#define NITRO_WATER\n");
			b.append("#define NITRO_WATER_WAVES ").append(fmt(s.waterWaves)).append('\n');
			b.append("#define NITRO_WATER_RIPPLES ").append(fmt(s.waterRipples)).append('\n');
			b.append("#define NITRO_WATER_REFLECT ").append(fmt(s.waterReflection)).append('\n');
			b.append("#define NITRO_WATER_CLARITY ").append(fmt(s.waterClarity)).append('\n');
			b.append("#define NITRO_WATER_TINT vec3(").append(fmt(tint[0])).append(", ").append(fmt(tint[1])).append(", ")
					.append(fmt(tint[2])).append(")\n");
		}
		return b.toString();
	}

	/** Values the #define block depends on, as of the last {@link #defines()} built for {@link #onFrame}. */
	private static final double[] DEFINE_INPUTS = new double[16];
	private static final double[] DEFINE_SCRATCH = new double[16];
	private static String cachedDefines;

	/** Fills {@code out} with every setting {@link #defines()} reads; no allocation. */
	private static void defineInputs(ShaderSettings s, double[] out) {
		out[0] = s.enabled ? 1 : 0;
		out[1] = s.waving ? 1 : 0;
		out[2] = s.wavingLeaves;
		out[3] = s.wavingPlants;
		out[4] = s.windSpeed;
		out[5] = s.sunLighting;
		out[6] = s.torchWarmth;
		out[7] = (s.shadows ? 1 : 0) + (s.fog ? 2 : 0) + (dev.nitrogenium.compat.GlContext.absent() ? 4 : 0);
		out[8] = s.coloredLight ? 1 : 0;
		out[9] = s.water ? 1 : 0;
		out[10] = s.waterTintHue;
		out[11] = s.waterTintStrength;
		out[12] = s.waterWaves;
		out[13] = s.waterRipples;
		out[14] = s.waterReflection;
		out[15] = s.waterClarity;
	}

	/**
	 * {@link #defines()} for the per-frame check: the string is rebuilt only when one of its inputs
	 * changed, so an unchanged frame allocates nothing (it used to run ~15 String.format calls).
	 */
	private static String currentDefines() {
		defineInputs(s(), DEFINE_SCRATCH);
		if (cachedDefines == null || !java.util.Arrays.equals(DEFINE_SCRATCH, DEFINE_INPUTS)) {
			System.arraycopy(DEFINE_SCRATCH, 0, DEFINE_INPUTS, 0, DEFINE_INPUTS.length);
			cachedDefines = defines();
		}
		return cachedDefines;
	}

	/** Called every frame on the render thread: recompiles and re-meshes when settings changed. */
	public static void onFrame(Minecraft client) {
		// recompiling (and re-meshing) costs a noticeable hitch on phones: never while a menu is open,
		// so dragging a slider does not stutter; it happens once, when the player returns to the game
		if (client.gui.screen() != null) return;
		String want = currentDefines();
		if (applied != null && !want.equals(applied)) {
			applied = want;
			try {
				// 26.3: compiled pipelines live in the current PipelineCache
				if (RenderSystem.currentPipelineCache != null) RenderSystem.currentPipelineCache.clear();
				Nitrogenium.LOGGER.info("[Nitrogenium] Terrain shader settings changed, recompiling");
			} catch (Throwable t) {
				Nitrogenium.LOGGER.warn("[Nitrogenium] Could not clear the pipeline cache", t);
			}
		}
		BlockLightColors.enabled = tagging() && s().coloredLight;
		int sig = signature();
		if (sig != builtSignature) {
			boolean first = builtSignature == -1;
			builtSignature = sig;
			if (!first || sig != 0) {
				dev.nitrogenium.compat.Terrain.rebuildAll(client);
			}
		}
	}

	// ---------------------------------------------------------------- source patching

	private static final String VSH_HELPERS = """
			out float nitroTag;
			out vec3 nitroRel;
			out vec3 nitroWorld;
			out float nitroSkyLight;
			out vec3 nitroNormal;
			out vec2 nitroLight;
			out vec3 nitroBlockTint;

			vec3 nitroHsv(float h, float s) {
			    vec3 k = mod(vec3(5.0, 3.0, 1.0) + h / 60.0, 6.0);
			    return vec3(1.0) - s * clamp(min(k, 4.0 - k), 0.0, 1.0);
			}

			vec3 nitroWave(vec3 world, float tag) {
			    vec3 d = vec3(0.0);
			#ifdef NITRO_WAVING
			    float t = GameTime * 1200.0 * NITRO_WIND;
			    if (tag > 253.5 && tag < 254.5) {
			        float ph = world.x * 0.7 + world.z * 0.5 + world.y * 0.3;
			        d.x = sin(t * 1.7 + ph) * 0.6 + sin(t * 2.9 + ph * 1.3) * 0.4;
			        d.y = sin(t * 2.3 + ph * 0.8) * 0.3;
			        d.z = cos(t * 1.9 + ph * 1.1) * 0.6;
			        d *= NITRO_LEAVES * 0.06;
			    } else if (tag > 229.5 && tag < 250.5) {
			        float h = (tag - 230.0) / 10.0;
			        float ph = world.x * 0.9 + world.z * 0.7;
			        float gust = 0.6 + 0.4 * sin(t * 0.37 + world.x * 0.05 + world.z * 0.04);
			        d.x = (sin(t * 2.1 + ph) * 0.7 + sin(t * 3.7 + ph * 1.7) * 0.3) * gust;
			        d.z = cos(t * 1.8 + ph * 1.2) * 0.5 * gust;
			        d *= NITRO_PLANTS * 0.12 * h * h;
			    }
			#endif
			    return d;
			}

			""";

	private static final String VSH_AFTER_POS = """

			    float nitroT = floor(Color.a * 255.0 + 0.5);
			    vec3 nitroW = vec3(ChunkPosition) + Position;
			    pos += nitroWave(nitroW, nitroT);
			#ifdef NITRO_WATER
			    if (abs(nitroT - 252.0) < 0.5 && fract(nitroW.y) > 0.01) {
			        float wt = GameTime * 1200.0;
			        float w = sin(nitroW.x * 0.8 + wt * 1.6) * 0.5 + sin(nitroW.z * 0.6 + wt * 1.3 + nitroW.x * 0.3) * 0.5;
			        pos.y += (w - 1.0) * 0.04 * NITRO_WATER_WAVES;
			    }
			#endif
			    nitroTag = nitroT;
			    nitroRel = pos;
			    nitroWorld = nitroW;
			""";

	private static final String VSH_AFTER_COLOR = """

			    if (nitroT > 229.5 && nitroT < 254.5) vertexColor.a = 1.0;
			    vec4 nitroLm = NITRO_SAMPLE_LIGHTMAP(Sampler2, UV2);
			    nitroSkyLight = max(nitroLm.r, max(nitroLm.g, nitroLm.b));
			#ifdef NITRO_DERIVED_NORMAL
			    nitroNormal = vec3(0.0, 1.0, 0.0);
			#else
			    nitroNormal = Normal;
			#endif
			    nitroLight = clamp(vec2(nitroUV2) / 240.0, 0.0, 1.0);
			    if (nitroCode > 0) {
			        float hue = float(nitroCode >> 3) * 22.5;
			        float sat = float(nitroCode & 7) / 7.0;
			        vec3 c = nitroHsv(hue, sat * 0.7);
			        nitroBlockTint = c / max(dot(c, vec3(0.2126, 0.7152, 0.0722)), 0.25);
			    } else {
			        // torches, lanterns, glowstone: soft orange-amber (luma ~1)
			        nitroBlockTint = vec3(1.17, 0.97, 0.72);
			    }
			""";

	private static final String FSH_HELPERS = """
			// ---------------- LOOK: terrain art-direction constants (post-process ones: nitroshaders/common.glsl)
			#define NITRO_ART_SSS        0.6   // foliage glow when the sun is behind it (subsurface scattering)
			#define NITRO_ART_SSS_TINT   vec3(1.0, 0.88, 0.5) // warm light through leaves, keeps green from going acid
			#define NITRO_ART_TORCH_TINT 0.85  // how strongly block light takes its warm colour
			#define NITRO_ART_TORCH_CORE 0.35  // near a light source the colour washes to a hotter white
			#define NITRO_ART_WATER_TEAL vec3(0.82, 0.97, 1.04) // body colour of water, before depth absorption
			// ----------------
			in float nitroTag;
			in vec3 nitroRel;
			in vec3 nitroWorld;
			in float nitroSkyLight;
			in vec3 nitroNormal;
			// 26.1+ terrain vertices carry no normal: rebuild the face normal from screen-space derivatives
			#ifdef NITRO_DERIVED_NORMAL
			#define NITRO_N normalize(cross(dFdx(nitroRel), dFdy(nitroRel)))
			#else
			#define NITRO_N normalize(nitroNormal)
			#endif
			in vec2 nitroLight;
			in vec3 nitroBlockTint;

			// sun from the spare Globals bytes: xyz = direction to the light, w = strength; moon flag
			vec4 nitroSun(out bool moon) {
			    float x = NitroSunX;
			    moon = x > 2.0;
			    if (moon) x -= 4.0;
			    vec2 p = vec2(x, NitroSunY);
			    float s = length(p);
			    if (s < 1e-4) return vec4(0.0, 1.0, 0.0, 0.0);
			    return vec4(normalize(vec3(p / s, 0.08)), s);
			}

			vec3 nitroSunColor(vec3 L, bool moon) {
			    if (moon) return vec3(0.75, 0.82, 1.0);
			    return mix(vec3(1.0, 0.7, 0.45), vec3(1.0, 0.97, 0.92), smoothstep(0.0, 0.45, L.y));
			}

			float nitroWaterHeight(vec2 p, float t) {
			    return sin(dot(p, vec2(0.96, 0.29)) * 1.3 + t * 1.1) * 0.5 + sin(dot(p, vec2(-0.51, 0.86)) * 2.1 - t * 1.4) * 0.35
			         + sin(dot(p, vec2(0.66, -0.75)) * 3.7 + t * 1.9) * 0.22 + sin(dot(p, vec2(0.2, 0.98)) * 5.9 - t * 2.3) * 0.13
			         + sin(dot(p, vec2(-0.93, -0.37)) * 8.3 + t * 2.9) * 0.08;
			}

			""";

	private static final String FSH_AFTER_COLOR = """

			    vec3 nitroN = NITRO_N;
			    bool nitroMoon;
			    vec4 nitroS = nitroSun(nitroMoon);
			    vec3 nitroL = nitroS.xyz;
			    vec3 nitroSunCol = nitroSunColor(nitroL, nitroMoon);
			#ifdef NITRO_LIGHTING
			    if (abs(nitroTag - 252.0) > 0.5) {
			        float sky = nitroLight.y;
			        float blk = nitroLight.x;
			        vec3 N = nitroN;
			        float ndl = dot(N, nitroL);
			        bool nitroPlant = nitroTag > 229.5 && nitroTag < 254.5;
			        // foliage and plants have no single face direction: light them softly
			        if (nitroPlant) ndl = ndl * 0.3 + 0.45;
			        float direct = clamp(ndl * 1.5, 0.0, 1.0);
			        float w = sky * sky * nitroS.w * NITRO_SUNLIGHT;
			        // the mesher bakes vanilla's fixed face shade into the colour (top 1.0, bottom 0.5,
			        // north/south 0.8, east/west 0.6): east stays dark even with the sun in the east, and
			        // stacked on the sun term it made blocks look flat and dirty. Under the open sky it is
			        // taken out and replaced by the sun direction plus a soft sky fill from above
			        if (!nitroPlant) {
			            vec3 an = abs(N);
			            float vShade = an.y >= an.x && an.y >= an.z ? (N.y > 0.0 ? 1.0 : 0.5) : (an.z >= an.x ? 0.8 : 0.6);
			            color.rgb *= mix(1.0, 1.0 / vShade, w);
			        }
			        // sky fill: full from above, less on walls, least from below
			        float skyFill = nitroPlant ? 0.9 : 0.62 + 0.38 * (N.y * 0.5 + 0.5);
			        // faces in the sun get warm direct light, the rest only the cooler, dimmer sky fill
			        vec3 ambient = nitroMoon ? vec3(0.66, 0.72, 0.95) : mix(vec3(0.72, 0.68, 0.8), vec3(0.68, 0.77, 1.0), smoothstep(0.0, 0.4, nitroL.y));
			        vec3 lit = mix(ambient * skyFill, nitroSunCol * 1.24, direct);
			        vec3 tint = mix(vec3(1.0), lit, w);
			        float warm = clamp(blk * (1.0 - sky * nitroS.w * 0.8), 0.0, 1.0) * NITRO_TORCH;
			        float blk4 = blk * blk * blk * blk;
			        tint *= mix(vec3(1.0), nitroBlockTint, warm * NITRO_ART_TORCH_TINT * (1.0 - NITRO_ART_TORCH_CORE * blk4));
			        color.rgb *= tint;
			        // foliage: sunlight shining through leaves and grass towards the viewer
			        if (nitroTag > 229.5 && nitroTag < 254.5 && nitroS.w > 0.0) {
			            float back = clamp(dot(normalize(nitroRel), nitroL), 0.0, 1.0);
			            float back2 = back * back;
			            float sss = back2 * back2 * sky * sky * nitroS.w * NITRO_SUNLIGHT * NITRO_ART_SSS;
			            color.rgb += color.rgb * nitroSunCol * NITRO_ART_SSS_TINT * sss;
			        }
			    }
			#endif

			#ifdef NITRO_WATER
			    if (abs(nitroTag - 252.0) < 0.5) {
			        float t = GameTime * 1200.0;
			        vec2 p = nitroWorld.xz;
			        float e = 0.04;
			        float h0 = nitroWaterHeight(p, t);
			        float hx = (nitroWaterHeight(p + vec2(e, 0.0), t) - h0) / e;
			        float hz = (nitroWaterHeight(p + vec2(0.0, e), t) - h0) / e;
			        vec3 n = normalize(vec3(-hx * NITRO_WATER_RIPPLES * 0.06, 1.0, -hz * NITRO_WATER_RIPPLES * 0.06));
			        vec3 v = normalize(nitroRel);
			        float cosT = clamp(dot(-v, n), 0.0, 1.0);
			        float fres = 0.04 + 0.96 * pow(1.0 - cosT, 5.0);
			        vec3 r = reflect(v, n);
			        vec3 horizon = FogColor.rgb;
			        vec3 zenith = horizon * vec3(0.5, 0.68, 1.05) * (0.75 + 0.25 * nitroS.w);
			        vec3 sky = mix(horizon, zenith, sqrt(clamp(r.y, 0.0, 1.0)));
			        sky += nitroSunCol * nitroS.w * 0.35 * pow(max(dot(r, nitroL), 0.0), 6.0);
			        sky *= 0.35 + 0.65 * nitroLight.y;
			        vec3 base = color.rgb * NITRO_WATER_TINT * NITRO_ART_WATER_TEAL * 0.85;
			        color.rgb = mix(base, sky, clamp(fres * NITRO_WATER_REFLECT * 1.1, 0.0, 0.8));
			        float spec = pow(max(dot(r, nitroL), 0.0), 220.0) * 6.0 + pow(max(dot(r, nitroL), 0.0), 24.0) * 0.25;
			        color.rgb += nitroSunCol * spec * nitroS.w * NITRO_WATER_REFLECT * nitroLight.y;
			        color.a = clamp(mix(color.a, color.a * 0.55, NITRO_WATER_CLARITY) + fres * 0.35, 0.0, 1.0);
			    }
			#endif
			""";

	private static final String FSH_END = """

			#ifdef NITRO_SKYALPHA
			    // for the post chain, opaque texels only: alpha = 128 + face * 16 + sky light (0..15).
			    // face 0..5 = +X -X +Y -Y +Z -Z (the exact block face, so shadows need no normals rebuilt
			    // from depth), 6 = foliage and plants (no single face). 255 stays "not terrain"
			    if (fragColor.a >= 0.999 && abs(nitroTag - 252.0) > 0.5) {
			        vec3 an = abs(nitroN);
			        float face;
			        if (nitroTag > 229.5 && nitroTag < 254.5) face = 6.0;
			        else if (an.x >= an.y && an.x >= an.z) face = nitroN.x >= 0.0 ? 0.0 : 1.0;
			        else if (an.y >= an.z) face = nitroN.y >= 0.0 ? 2.0 : 3.0;
			        else face = nitroN.z >= 0.0 ? 4.0 : 5.0;
			        fragColor.a = (128.0 + face * 16.0 + floor(clamp(nitroLight.y, 0.0, 1.0) * 15.0 + 0.5)) / 255.0;
			    }
			#endif
			""";

	/** Declares the two spare Globals floats that carry the sun (see GlobalSettingsMixin); null if absent. */
	/** Varying locations for shaderc (vanilla terrain uses 0..4); same order in both stages. */
	private static final String[] VARYINGS = {"nitroTag", "nitroRel", "nitroWorld", "nitroSkyLight", "nitroNormal", "nitroLight", "nitroBlockTint"};

	private static String withLocations(String helpers) {
		String out = helpers;
		for (int i = 0; i < VARYINGS.length; i++) {
			out = out.replaceAll("(?m)^(\\s*)(in|out) (\\w+) " + VARYINGS[i] + ";", "$1layout(location = " + (8 + i) + ") $2 $3 " + VARYINGS[i] + ";");
		}
		return out;
	}

	/** Minecraft 26.3+: the sun position slots go into the shared globals include (std140 padding, layout unchanged). */
	public static String patchGlobalsInclude(String src) {
		return src == null ? null : globals(src);
	}

	private static String globals(String src) {
		java.util.regex.Matcher m = java.util.regex.Pattern
				.compile("ivec3 CameraBlockPos;(\\s*)vec3 CameraOffset;").matcher(src);
		if (!m.find()) return null;
		String ws = m.group(1);
		return src.substring(0, m.start()) + "ivec3 CameraBlockPos;" + ws + "float NitroSunX;" + ws + "vec3 CameraOffset;" + ws
				+ "float NitroSunY;" + src.substring(m.end());
	}

	/**
	 * Minecraft 26.3+: replaces the include of the Globals block with the same block plus the sun
	 * (GlobalSettingsMixin fills it). The include guard keeps the original out. Null if there is no include.
	 */
	private static String globalsWithSun(String src) {
		String include = "#include <minecraft:globals.glsl>";
		if (!src.contains(include)) return null;
		return src.replace(include, """
				#ifndef MINECRAFT_GLOBALS_GLSL
				#define MINECRAFT_GLOBALS_GLSL
				layout(std140) uniform Globals {
				    ivec3 CameraBlockPos;
				    float GlintAlpha;
				    vec3 CameraOffset;
				    float GameTime;
				    vec2 ScreenSize;
				    int MenuBlurRadius;
				    int UseRgss;
				    float NitroSunX;
				    float NitroSunY;
				    float NitroPad0;
				    float NitroPad1;
				};
				#endif""");
	}

	private static String insertDefines(String src, String defs) {
		if (defs.isEmpty()) return src;
		int nl = src.indexOf('\n');
		if (nl < 0 || !src.startsWith("#version")) return defs + src;
		return src.substring(0, nl + 1) + defs + src.substring(nl + 1);
	}

	/** Unpatched core/terrain sources last handed to {@link #patch} (two strings, for the game test). */
	private static volatile String lastVertexSource, lastFragmentSource;

	public static String lastVertexSource() {
		return lastVertexSource;
	}

	public static String lastFragmentSource() {
		return lastFragmentSource;
	}


	/** Patched vertex and fragment source of core/terrain. */
	public record Patched(String vertex, String fragment) {
	}

	/**
	 * Patches both stages of core/terrain together, or neither. The patched fragment stage reads
	 * {@code nitroTag}, {@code nitroBlockTint}... that only the patched vertex stage writes, so a pair with
	 * one patched stage does not link (e.g. a resource pack that replaces only {@code terrain.vsh}).
	 * Pure: no state is read or written. Returns null if either source is not the expected shader.
	 */
	public static Patched patchPair(String vertexSrc, String fragmentSrc, String defs) {
		if (vertexSrc == null || fragmentSrc == null) return null;
		if (!vertexSrc.contains("in vec3 Normal;")) {
			// Minecraft 26.1+: the terrain vertex format has no normal
			defs = defs + "#define NITRO_DERIVED_NORMAL\n";
		}
		// 26.3+: shaderc/SPIR-V (explicit varying locations, Globals comes from an #include patched separately)
		boolean spirv = vertexSrc.contains("GL_ARB_separate_shader_objects");
		if (spirv) {
			// the sun rides at the end of the Globals block: both stages declare the longer block themselves
			String vs = globalsWithSun(vertexSrc), fs = globalsWithSun(fragmentSrc);
			if (vs != null && fs != null) {
				vertexSrc = vs;
				fragmentSrc = fs;
			} else {
				defs = defs + "#define NitroSunX 0.0\n#define NitroSunY 0.0\n";
			}
		}
		String v = patchVertex(vertexSrc, defs, spirv);
		String f = v == null ? null : patchFragment(fragmentSrc, defs, spirv);
		return f == null ? null : new Patched(v, f);
	}

	/**
	 * 26.4 stores faces instead of vertices and unpacks them in the shader. Puts the names the patch works
	 * with (Position, Color with the material tag in alpha, UV2) in front of the usual lines; the tag and the
	 * colored-light code come from the two free bytes FaceTagger fills. Plants get their height above the
	 * ground from the corner's place in the block. Null if the source is not the expected one.
	 */
	private static String unpackFaces(String src) {
		String pos = "vec3 pos = vertexData.position + (ChunkPosition - CameraBlockPos) + CameraOffset;";
		String color = "vertexColor = vertexData.color * sample_lightmap(Sampler2, vertexData.UV2);";
		if (!src.contains(pos) || !src.contains(color) || !src.contains("PER_FACE_INCREMENT")) return null;
		return src.replace(pos, """
				uvec4 nitroFace = texelFetch(TerrainVertexBuffer, BufferStartOffsets.x + (gl_VertexIndex >> 2) * PER_FACE_INCREMENT);
				    int nitroCode = int(nitroFace.x >> 24u) & 127;
				    int nitroMat = int(nitroFace.y & 255u);
				    vec3 Position = vertexData.position;
				    if (nitroMat >= 230 && nitroMat <= 240) {
				        float nitroH = Position.y - unpackPosition(int(nitroFace.x)).y;
				        nitroMat += int(clamp(nitroH, 0.0, 1.0) * 10.0 + 0.5);
				    }
				    vec4 Color = vec4(vertexData.color.rgb, nitroMat == 0 ? 1.0 : float(nitroMat) / 255.0);
				    vec2 UV2 = vertexData.UV2;
				    ivec2 nitroUV2 = ivec2(UV2 * 255.0 + 0.5);
				    vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;""")
				.replace(color, "vertexColor = Color * sample_lightmap(Sampler2, UV2);");
	}

	private static String patchVertex(String src, String defs, boolean spirv) {
		boolean faces = src.contains("decodeVertex(TerrainVertexBuffer");
		if (faces) {
			src = unpackFaces(src);
			if (src == null) return null;
		}
		String posLine = "vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;";
		// 1.21.x calls it minecraft_sample_lightmap, 26.1+ sample_lightmap
		String sampler = src.contains("minecraft_sample_lightmap(Sampler2, UV2)") ? "minecraft_sample_lightmap" : "sample_lightmap";
		String colorLine = "vertexColor = Color * " + sampler + "(Sampler2, UV2);";
		// block light carries a colored-light code in its high byte: decode before the lightmap lookup
		String decodedLine = "ivec2 nitroUV2 = ivec2(UV2.x & 255, UV2.y); int nitroCode = (UV2.x >> 8) & 127;\n"
				+ "    vertexColor = Color * " + sampler + "(Sampler2, nitroUV2);";
		if (faces) decodedLine = colorLine; // unpackFaces declared nitroUV2 and nitroCode already
		int main = src.lastIndexOf("void main()");
		int pos = src.indexOf(posLine);
		int col = src.indexOf(colorLine);
		if (main < 0 || pos < main || col < main) return null;
		String out = src.substring(0, main) + (spirv ? withLocations(VSH_HELPERS) : VSH_HELPERS) + src.substring(main, pos + posLine.length()) + VSH_AFTER_POS
				+ src.substring(pos + posLine.length(), col) + decodedLine + VSH_AFTER_COLOR.replace("NITRO_SAMPLE_LIGHTMAP", sampler)
				+ src.substring(col + colorLine.length());
		String withGlobals = spirv ? out : globals(out);
		return withGlobals == null ? null : insertDefines(withGlobals, defs);
	}

	private static String patchFragment(String src, String defs, boolean spirv) {
		int main = src.lastIndexOf("void main()");
		if (main < 0) return null;
		int colorEnd = src.indexOf("* vertexColor;", main);
		if (colorEnd < 0) return null;
		colorEnd += "* vertexColor;".length();
		String out = src.substring(0, main) + (spirv ? withLocations(FSH_HELPERS) : FSH_HELPERS) + src.substring(main, colorEnd) + FSH_AFTER_COLOR
				+ src.substring(colorEnd);
		int end = out.lastIndexOf('}');
		if (end < colorEnd) return null;
		// 26.3+: the OIT alpha-only variant has no fragColor
		out = out.substring(0, end) + (spirv ? "\n#ifndef OIT_ALPHA_ONLY" + FSH_END + "#endif\n" : FSH_END) + out.substring(end);
		String withGlobals = spirv ? out : globals(out);
		return withGlobals == null ? null : insertDefines(withGlobals, defs);
	}

	/**
	 * Called for each stage of core/terrain the GPU backend compiles. {@code otherStage} is the other
	 * stage's source from the same loader. Both stages are judged together on every call, so
	 * {@link #patchOk} (and with it the material tags and colored-light codes written into meshes)
	 * follows the shader that is actually in use, also after a resource pack change.
	 */
	public static String patch(String src, boolean vertex, String otherStage) {
		lastVertexSource = vertex ? src : otherStage;
		lastFragmentSource = vertex ? otherStage : src;
		Patched p;
		String defs;
		try {
			defs = defines();
			p = vertex ? patchPair(src, otherStage, defs) : patchPair(otherStage, src, defs);
		} catch (Throwable t) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Could not patch the terrain shader", t);
			dev.nitrogenium.core.Faults.report("terrain_shader");
			p = null;
			defs = "";
		}
		patchOk = p != null;
		if (p == null) return unexpected(src);
		warned = false; // a later incompatible pack (after a resource reload) is reported again
		patched++;
		applied = defs;
		return vertex ? p.vertex() : p.fragment();
	}

	private static String unexpected(String src) {
		if (!warned) {
			warned = true;
			Nitrogenium.LOGGER.warn("[Nitrogenium] core/terrain shader (vertex or fragment) is not the vanilla one (resource pack?), terrain effects are off");
		}
		return src;
	}
}
