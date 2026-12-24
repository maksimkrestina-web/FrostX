package dev.nitrogenium.terrain;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.nitrogenium.engine.Engine;
import dev.nitrogenium.engine.Format;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.render.post.GlProgram;
import dev.nitrogenium.render.post.GlStateCache;
import net.minecraft.FileUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.GsonHelper;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

import java.io.IOException;
import java.io.Reader;
import java.util.HashSet;
import java.util.Set;

/** Draws the engine's layers where the game would draw its own: same targets, same states, same shaders. */
public final class TerrainPass implements Engine.Programs {
	static final RenderType[] LAYERS = RenderType.chunkBufferLayers().toArray(new RenderType[0]);
	private static final String[] NAMES = {"solid", "cutout_mipped", "cutout", "translucent", "tripwire"};

	private final Format[] formats;
	private final GlProgram[] programs = new GlProgram[LAYERS.length * 2];
	private final float[] matrix = new float[16], projection = new float[16], textures = new float[16];
	private int cameraX, cameraY, cameraZ;
	private float partX, partY, partZ;

	TerrainPass(Format[] formats) {
		this.formats = formats;
	}

	/** The game's shaders were loaded again. */
	void forget() {
		for (int i = 0; i < programs.length; i++) {
			if (programs[i] != null) programs[i].delete();
			programs[i] = null;
		}
	}

	void close() {
		forget();
	}

	/** Camera of the frame. */
	void view(Matrix4fc modelView, double x, double y, double z) {
		modelView.get(matrix);
		cameraX = (int) Math.floor(x);
		cameraY = (int) Math.floor(y);
		cameraZ = (int) Math.floor(z);
		partX = (float) (cameraX - x);
		partY = (float) (cameraY - y);
		partZ = (float) (cameraZ - z);
	}

	public static int index(RenderType layer) {
		for (int i = 0; i < LAYERS.length; i++) if (LAYERS[i] == layer) return i;
		return -1;
	}

	void draw(Engine engine, RenderType layer, Matrix4fc projection) {
		int i = index(layer);
		if (i < 0 || !engine.any(i)) return;
		projection.get(this.projection);
		RenderSystem.getTextureMatrix().get(textures);
		layer.setupRenderState();
		try {
			texture(2);
			texture(0);
			engine.draw(i, this);
		} finally {
			GlStateCache.afterPasses();
			layer.clearRenderState();
		}
	}

	private static void texture(int unit) {
		GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
		GlStateManager._bindTexture(RenderSystem.getShaderTexture(unit));
	}

	@Override
	public int use(int layer, boolean fading) {
		GlProgram p = program(layer, fading);
		GL20.glUseProgram(p.id);
		p.set("ModelViewMat", matrix);
		p.set("ProjMat", projection);
		p.set("TextureMat", textures);
		p.set("neCamera", cameraX, cameraY, cameraZ);
		p.set("neCameraPart", partX, partY, partZ);
		float[] fog = RenderSystem.getShaderFogColor();
		p.set("FogStart", RenderSystem.getShaderFogStart());
		p.set("FogEnd", RenderSystem.getShaderFogEnd());
		p.set("FogColor", fog[0], fog[1], fog[2], fog[3]);
		p.set("FogShape", RenderSystem.getShaderFogShape().getIndex());
		p.set("GameTime", RenderSystem.getShaderGameTime());
		var window = Minecraft.getInstance().getWindow();
		p.set("ScreenSize", (float) window.getWidth(), (float) window.getHeight());
		return fading ? p.loc("neFade") : -1;
	}

	private GlProgram program(int layer, boolean fading) {
		int i = layer * 2 + (fading ? 1 : 0);
		GlProgram p = programs[i];
		if (p != null) return p;
		String[] stages = sources(NAMES[layer]);
		String vertex = TerrainShaders.vertex(stages[0], formats[layer], fading), fragment = TerrainShaders.fragment(stages[1], fading);
		if (vertex == null) throw new IllegalStateException("the shader of " + NAMES[layer] + " blocks has an unknown form");
		p = programs[i] = GlProgram.create("terrain " + NAMES[layer] + (fading ? " fading" : ""), vertex, fragment, Format.ATTRIBUTES);
		GL20.glUseProgram(p.id);
		p.set("Sampler0", 0);
		p.set("Sampler2", 2);
		Lighting.linked(p.id);
		return p;
	}

	/** Both stages as the game would hand them to the driver, with the mod's light in them if that is on. */
	private static String[] sources(String layer) {
		try {
			ResourceManager files = Minecraft.getInstance().getResourceManager();
			String vertex, fragment;
			try (Reader r = files.openAsReader(ResourceLocation.withDefaultNamespace("shaders/core/rendertype_" + layer + ".json"))) {
				var json = GsonHelper.parse(r);
				vertex = GsonHelper.getAsString(json, "vertex");
				fragment = GsonHelper.getAsString(json, "fragment");
			}
			String v = read(files, vertex, ".vsh"), f = read(files, fragment, ".fsh");
			ResourceLocation a = ResourceLocation.parse(vertex), b = ResourceLocation.parse(fragment);
			return new String[]{Lighting.patch(a.getNamespace(), "core/" + a.getPath(), true, v, f), Lighting.patch(b.getNamespace(), "core/" + b.getPath(), false, f, v)};
		} catch (IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

	private static String read(ResourceManager files, String name, String extension) throws IOException {
		ResourceLocation id = ResourceLocation.parse("shaders/core/" + name + extension);
		String folder = FileUtil.getFullResourcePath(id.getPath());
		Set<String> had = new HashSet<>();
		GlslPreprocessor imports = new GlslPreprocessor() {
			@Override
			public String applyImport(boolean relative, String path) {
				path = FileUtil.normalizeResourcePath((relative ? folder : "shaders/include/") + path);
				if (!had.add(path)) return null;
				try {
					return text(files, ResourceLocation.parse(path));
				} catch (IOException e) {
					return "#error " + e.getMessage();
				}
			}
		};
		return String.join("", imports.process(text(files, id)));
	}

	private static String text(ResourceManager files, ResourceLocation id) throws IOException {
		try (Reader r = files.openAsReader(id)) {
			return org.apache.commons.io.IOUtils.toString(r);
		}
	}
}
