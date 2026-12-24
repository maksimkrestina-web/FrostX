package dev.nitrogenium.render.still;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Takes what a renderer of the game hands in for one thing, and keeps the vertices. Knows models and text; anything else means that the game goes on drawing the thing. */
final class StillCollector implements SubmitNodeCollector {
	private final List<ByteBufferBuilder> memory = new ArrayList<>();
	private final Map<RenderType, BufferBuilder> started = new LinkedHashMap<>();
	private boolean failed;

	private @Nullable VertexConsumer buffer(RenderType type) {
		BufferBuilder b = started.get(type);
		if (b != null) return b;
		VertexFormat f = type.format();
		if (type.primitiveTopology() != PrimitiveTopology.QUADS || f != DefaultVertexFormat.ENTITY && f != DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP) failed = true;
		int i = started.size();
		if (i == memory.size()) memory.add(new ByteBufferBuilder(8192));
		b = new BufferBuilder(memory.get(i), PrimitiveTopology.QUADS, f);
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

	@Override
	public OrderedSubmitNodeCollector order(int order) {
		if (order != 0) failed = true;
		return this;
	}

	@Override
	public <S> void submitModel(Model<? super S> model, S state, PoseStack pose, RenderType type, int light, int overlay, int color, @Nullable UvMapping place, int outline) {
		if (outline != 0) failed = true;
		VertexConsumer out = buffer(type);
		if (failed) return;
		model.setupAnim(state);
		model.renderToBuffer(pose, place == null ? out : place.wrap(out), light, overlay, color);
	}

	@Override
	public void submitText(PoseStack pose, float x, float y, FormattedCharSequence text, boolean shadow, Font.DisplayMode mode, int light, int color, int background, int outline) {
		Font font = Minecraft.getInstance().font;
		if (outline == 0) {
			write(font.prepareText(text, x, y, color, shadow, false, background), pose, mode, light);
		} else {
			write(font.prepare8xTextOutline(text, x, y, outline), pose, Font.DisplayMode.NORMAL, light);
			write(font.prepareText(text, x, y, color, false, false, 0), pose, Font.DisplayMode.POLYGON_OFFSET, light);
		}
	}

	private void write(Font.PreparedText text, PoseStack pose, Font.DisplayMode mode, int light) {
		text.visit(new Font.GlyphVisitor() {
			@Override
			public void acceptRenderable(TextRenderable glyph) {
				glyph.render(pose.last().pose(), buffer(glyph.renderType(mode)), light, false);
			}
		});
	}

	// ---- things of other kinds ----

	@Override
	public <S> void submitCrumblingOverlay(Model<? super S> model, S state, PoseStack pose, RenderType type, int light, int overlay, int color, ModelFeatureRenderer.CrumblingOverlay cracks) {
		failed = true;
	}

	@Override
	public void submitTextBackground(PoseStack pose, float x0, float y0, float x1, float y1, int color, Font.DisplayMode mode, int light) {
		failed = true;
	}

	@Override
	public void submitShadow(PoseStack pose, float radius, List<EntityRenderState.ShadowPiece> pieces) {
		failed = true;
	}

	@Override
	public void submitNameTag(PoseStack pose, @Nullable Vec3 at, int offset, Component name, boolean through, int light, CameraRenderState camera) {
		failed = true;
	}

	@Override
	public void submitFlame(PoseStack pose, EntityRenderState state, Quaternionf rotation) {
		failed = true;
	}

	@Override
	public void submitLeash(PoseStack pose, EntityRenderState.LeashState leash) {
		failed = true;
	}

	@Override
	public void submitMovingBlock(PoseStack pose, MovingBlockRenderState block, int outline) {
		failed = true;
	}

	@Override
	public void submitBlockModel(PoseStack pose, RenderType type, List<BlockStateModelPart> parts, int[] tints, int light, int overlay, int outline) {
		failed = true;
	}

	@Override
	public void submitItem(PoseStack pose, ItemDisplayContext context, int light, int overlay, int outline, int[] tints, ItemQuads quads, ItemStackRenderState.FoilType foil) {
		failed = true;
	}

	@Override
	public void submitBreakingBlockModel(PoseStack pose, List<BlockStateModelPart> parts, int progress, boolean seeThrough) {
		failed = true;
	}

	@Override
	public void submitCustomGeometry(PoseStack pose, RenderType type, CustomGeometryRenderer renderer) {
		failed = true;
	}

	@Override
	public void submitShapeOutline(PoseStack pose, VoxelShape shape, RenderType type, int color, float width, boolean afterTerrain) {
		failed = true;
	}

	@Override
	public void submitQuadParticleGroup(QuadParticleRenderState particles) {
		failed = true;
	}

	@Override
	public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group group, CameraRenderState camera, boolean onTop) {
		failed = true;
	}
}
