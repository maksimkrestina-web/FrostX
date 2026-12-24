package dev.nitrogenium.terrain;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.opengl.GlBuffer;
import com.mojang.blaze3d.opengl.GlSampler;
import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.nitrogenium.engine.Engine;
import dev.nitrogenium.engine.Format;
import dev.nitrogenium.mixin.render.shader.GlCommandEncoderAccessor;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.render.post.GlProgram;
import dev.nitrogenium.render.post.GlStateCache;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL33;

import java.util.Optional;
import java.util.OptionalDouble;

/** Draws the engine's layers where the game would draw its own: same targets, same states, same shaders. */
final class TerrainPass implements Engine.Programs {
	static final ChunkSectionLayer[] LAYERS = ChunkSectionLayer.values();
	/** Uniform blocks of the game, bound to places its own programs do not use. */
	private static final String[] BLOCKS = {"Projection", "Fog", "Globals", "Lighting"};
	private static final int FIRST_BLOCK = 20;

	private final Format[] formats;
	private final GlProgram[] programs = new GlProgram[LAYERS.length * 2];
	private final float[] matrix = new float[16];
	private int atlasWidth, atlasHeight;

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

	/** Camera of the frame. */
	void view(Matrix4fc modelView) {
		modelView.get(matrix);
	}

	void draw(Engine engine, ChunkSectionLayerGroup group, GpuSampler sampler) {
		boolean any = false;
		for (ChunkSectionLayer l : group.layers()) any |= engine.any(l.ordinal());
		if (!any) return;
		Minecraft client = Minecraft.getInstance();
		RenderTarget target = group.outputTarget();
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		try (RenderPass pass = encoder.createRenderPass(() -> "Terrain " + group.label(), target.getColorTextureView(), Optional.empty(),
				target.getDepthTextureView(), OptionalDouble.empty())) {
			GpuTextureView atlas = client.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView();
			atlasWidth = atlas.getWidth(0);
			atlasHeight = atlas.getHeight(0);
			texture(2, client.gameRenderer.lightmap(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
			texture(0, atlas, sampler);
			block(0, RenderSystem.getProjectionMatrixBuffer());
			block(1, RenderSystem.getShaderFog());
			block(2, slice(RenderSystem.getGlobalSettingsUniform()));
			block(3, RenderSystem.getShaderLights());
			boolean lines = SharedConstants.DEBUG_HOTKEYS && client.wireframe;
			for (ChunkSectionLayer l : group.layers()) {
				if (!engine.any(l.ordinal())) continue;
				((GlCommandEncoderAccessor) encoder).nitrogenium$applyState(lines ? RenderPipelines.WIREFRAME : l.pipeline());
				engine.draw(l.ordinal(), this);
			}
			// the game binds its program again before it draws
			GlStateCache.invalidateProgram();
		} catch (IllegalAccessException e) {
			throw new IllegalStateException(e);
		}
	}

	private static GpuBufferSlice slice(com.mojang.blaze3d.buffers.GpuBuffer b) {
		return b == null ? null : b.slice();
	}

	private static void texture(int unit, GpuTextureView view, GpuSampler sampler) {
		GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
		GlStateManager._bindTexture(((GlTexture) view.texture()).glId());
		GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, view.baseMipLevel());
		GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, view.baseMipLevel() + view.mipLevels() - 1);
		GL33.glBindSampler(unit, ((GlSampler) sampler).getId());
	}

	private static void block(int i, GpuBufferSlice slice) {
		if (slice == null) return;
		GL30.glBindBufferRange(GL31.GL_UNIFORM_BUFFER, FIRST_BLOCK + i, ((GlBuffer) slice.buffer()).handle, slice.offset(), slice.length());
	}

	@Override
	public int use(int layer, boolean fading) {
		GlProgram p = program(layer, fading);
		GL20.glUseProgram(p.id);
		p.set("ModelViewMat", matrix);
		p.set("TextureSize", atlasWidth, atlasHeight);
		return fading ? p.loc("nitroFade") : -1;
	}

	private GlProgram program(int layer, boolean fading) {
		int i = layer * 2 + (fading ? 1 : 0);
		GlProgram p = programs[i];
		if (p != null) return p;
		RenderPipeline pipeline = LAYERS[layer].pipeline();
		String vertex = source(pipeline.getVertexShader(), pipeline.getFragmentShader(), true), fragment = source(pipeline.getFragmentShader(), pipeline.getVertexShader(), false);
		vertex = vertex == null ? null : TerrainShaders.vertex(GlslPreprocessor.injectDefines(vertex, pipeline.getShaderDefines()), formats[layer], fading);
		if (vertex == null || fragment == null) throw new IllegalStateException("the shader of " + LAYERS[layer].label() + " blocks has an unknown form");
		fragment = TerrainShaders.fragment(GlslPreprocessor.injectDefines(fragment, pipeline.getShaderDefines()), fading);
		p = programs[i] = GlProgram.create("terrain " + LAYERS[layer].label() + (fading ? " fading" : ""), vertex, fragment, Format.ATTRIBUTES);
		for (int b = 0; b < BLOCKS.length; b++) {
			int at = GL31.glGetUniformBlockIndex(p.id, BLOCKS[b]);
			if (at != GL31.GL_INVALID_INDEX) GL31.glUniformBlockBinding(p.id, at, FIRST_BLOCK + b);
		}
		GL20.glUseProgram(p.id);
		p.set("Sampler0", 0);
		p.set("Sampler2", 2);
		Lighting.linked(p.id);
		return p;
	}

	/** The shader as the game would hand it to the driver, with the mod's light in it if that is on. */
	private static String source(Identifier id, Identifier other, boolean vertex) {
		ShaderManager shaders = Minecraft.getInstance().getShaderManager();
		String s = shaders.getShader(id, vertex ? ShaderType.VERTEX : ShaderType.FRAGMENT);
		if (s == null || !Lighting.running()) return s;
		return Lighting.patch(id.getNamespace(), id.getPath(), vertex, s, shaders.getShader(other, vertex ? ShaderType.FRAGMENT : ShaderType.VERTEX));
	}
}
