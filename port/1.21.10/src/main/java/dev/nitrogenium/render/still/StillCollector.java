package dev.nitrogenium.render.still;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.HitboxesRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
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
		if (type.mode() != VertexFormat.Mode.QUADS || f != DefaultVertexFormat.NEW_ENTITY && f != DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP) failed = true;
		int i = started.size();
		if (i == memory.size()) memory.add(new ByteBufferBuilder(8192));
		b = new BufferBuilder(memory.get(i), type.mode(), f);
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
	public <S> void submitModel(Model<? super S> model, S state, PoseStack pose, RenderType type, int light, int overlay, int color, @Nullable TextureAtlasSprite sprite, int outline,
			ModelFeatureRenderer.@Nullable CrumblingOverlay cracks) {
		if (outline != 0 || cracks != null) failed = true;
		VertexConsumer out = buffer(type);
		if (failed) return;
		model.setupAnim(state);
		model.renderToBuffer(pose, sprite == null ? out : sprite.wrap(out), light, overlay, color);
	}

	@Override
	public void submitModelPart(ModelPart part, PoseStack pose, RenderType type, int light, int overlay, @Nullable TextureAtlasSprite sprite, boolean sheeted, boolean foil, int color,
			ModelFeatureRenderer.@Nullable CrumblingOverlay cracks, int outline) {
		if (outline != 0 || cracks != null || sheeted || foil) failed = true;
		VertexConsumer out = buffer(type);
		if (!failed) part.render(pose, sprite == null ? out : sprite.wrap(out), light, overlay, color);
	}

	@Override
	public void submitText(PoseStack pose, float x, float y, FormattedCharSequence text, boolean shadow, Font.DisplayMode mode, int light, int color, int background, int outline) {
		Font font = Minecraft.getInstance().font;
		if (outline == 0) font.drawInBatch(text, x, y, color, shadow, pose.last().pose(), this::buffer, mode, background, light);
		else font.drawInBatch8xOutline(text, x, y, color, outline, pose.last().pose(), this::buffer, light);
	}

	// ---- things of other kinds ----

	@Override
	public void submitHitbox(PoseStack pose, EntityRenderState state, HitboxesRenderState boxes) {
		failed = true;
	}

	@Override
	public void submitShadow(PoseStack pose, float radius, List<EntityRenderState.ShadowPiece> pieces) {
		failed = true;
	}

	@Override
	public void submitNameTag(PoseStack pose, @Nullable Vec3 at, int offset, Component name, boolean through, int light, double distance, CameraRenderState camera) {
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
	public void submitBlock(PoseStack pose, BlockState block, int light, int overlay, int outline) {
		failed = true;
	}

	@Override
	public void submitMovingBlock(PoseStack pose, MovingBlockRenderState block) {
		failed = true;
	}

	@Override
	public void submitBlockModel(PoseStack pose, RenderType type, BlockStateModel model, float r, float g, float b, int light, int overlay, int outline) {
		failed = true;
	}

	@Override
	public void submitItem(PoseStack pose, ItemDisplayContext context, int light, int overlay, int outline, int[] tints, List<BakedQuad> quads, RenderType type,
			ItemStackRenderState.FoilType foil) {
		failed = true;
	}

	@Override
	public void submitCustomGeometry(PoseStack pose, RenderType type, CustomGeometryRenderer renderer) {
		failed = true;
	}

	@Override
	public void submitParticleGroup(ParticleGroupRenderer renderer) {
		failed = true;
	}
}
