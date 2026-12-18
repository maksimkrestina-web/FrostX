package dev.nitrogenium.mixin.render.terrain;

import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import dev.nitrogenium.render.terrain.BlockLightColors;
import dev.nitrogenium.render.terrain.SectionContext;
import dev.nitrogenium.render.terrain.TerrainMaterial;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.util.BufferAllocator;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Two jobs on the vertex stream:
 * <ul>
 *   <li>chunk meshing: after every quad, find the block it belongs to and write its material tag
 *       (vertex alpha) and colored-light code (high byte of block light) straight into the
 *       buffer. Works no matter which renderer (vanilla, Fabric's Indigo) emitted the quad;</li>
 *   <li>entity shadows: copy entity geometry for the shadow pass.</li>
 * </ul>
 */
@Mixin(BufferBuilder.class)
public abstract class BufferBuilderMaterialMixin {
	@Shadow
	@Final
	private VertexFormat vertexFormat;
	@Shadow
	@Final
	private VertexFormat.DrawMode drawMode;
	@Shadow
	private long vertexPointer;
	@Shadow
	private int vertexCount;
	@Shadow
	@Final
	private int[] offsetsByElementId;

	@Unique
	private SectionContext nitrogenium$ctx;
	@Unique
	private final long[] nitrogenium$ptr = new long[4];
	@Unique
	private final float[] nitrogenium$pos = new float[12];
	@Unique
	private float nitrogenium$nx, nitrogenium$ny, nitrogenium$nz;
	@Unique
	private final BlockPos.Mutable nitrogenium$cell = new BlockPos.Mutable();

	@Inject(method = "<init>", at = @At("RETURN"))
	private void nitrogenium$captureSection(BufferAllocator allocator, VertexFormat.DrawMode mode, VertexFormat format, CallbackInfo ci) {
		SectionContext c = SectionContext.current();
		if (c != null && mode == VertexFormat.DrawMode.QUADS && format.contains(VertexFormatElement.COLOR)
				&& format.contains(VertexFormatElement.UV2)) {
			nitrogenium$ctx = c;
		}
	}

	@ModifyVariable(method = "vertex(FFFIFFIIFFF)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private int nitrogenium$captureEntity(int color, float x, float y, float z) {
		if (dev.nitrogenium.render.post.EntityCapture.capturing() && (color >>> 24) == 255
				&& drawMode == VertexFormat.DrawMode.QUADS && vertexFormat.contains(VertexFormatElement.UV1)) {
			// the own player in first person is drawn far above the camera (see OwnShadow)
			float ry = y > dev.nitrogenium.render.post.OwnShadow.OFFSET * 0.5f ? y - dev.nitrogenium.render.post.OwnShadow.OFFSET : y;
			dev.nitrogenium.render.post.EntityCapture.add(x, ry, z);
		}
		return color;
	}

	@Inject(method = "vertex(FFFIFFIIFFF)V", at = @At("RETURN"))
	private void nitrogenium$quadDone(float x, float y, float z, int color, float u, float v, int overlay, int light,
			float nx, float ny, float nz, CallbackInfo ci) {
		SectionContext ctx = nitrogenium$ctx;
		if (ctx == null) return;
		int slot = (vertexCount - 1) & 3;
		nitrogenium$ptr[slot] = vertexPointer;
		nitrogenium$pos[slot * 3] = x;
		nitrogenium$pos[slot * 3 + 1] = y;
		nitrogenium$pos[slot * 3 + 2] = z;
		if (slot == 0) {
			nitrogenium$nx = nx;
			nitrogenium$ny = ny;
			nitrogenium$nz = nz;
		}
		if (slot == 3) nitrogenium$tagQuad(ctx);
	}

	@Unique
	private void nitrogenium$tagQuad(SectionContext ctx) {
		float[] p = nitrogenium$pos;
		float cx = (p[0] + p[3] + p[6] + p[9]) * 0.25f;
		float cy = (p[1] + p[4] + p[7] + p[10]) * 0.25f;
		float cz = (p[2] + p[5] + p[8] + p[11]) * 0.25f;
		float nx = nitrogenium$nx, ny = nitrogenium$ny, nz = nitrogenium$nz;
		// the centre of a face, nudged against its normal, lies inside the block that owns it
		int bx = ctx.ox + (int) Math.floor(cx - nx * 0.02f);
		int by = ctx.oy + (int) Math.floor(cy - ny * 0.02f);
		int bz = ctx.oz + (int) Math.floor(cz - nz * 0.02f);
		int tag = 0;
		BlockState state;
		try {
			state = ctx.world.getBlockState(nitrogenium$cell.set(bx, by, bz));
		} catch (Throwable t) {
			return;
		}
		if (state.getBlock() instanceof net.minecraft.block.FluidBlock) {
			if (state.getFluidState().isIn(FluidTags.WATER)) tag = TerrainMaterial.WATER;
		} else {
			tag = TerrainMaterial.classify(state);
		}
		int code = 0;
		if (ctx.colors) {
			// light reaching the face comes from in front of it
			code = BlockLightColors.codeAt(ctx.ox + cx + nx * 0.5f, ctx.oy + cy + ny * 0.5f, ctx.oz + cz + nz * 0.5f);
		}
		if (tag == 0 && code == 0) return;
		int colorOff = offsetsByElementId[VertexFormatElement.COLOR.id()];
		int lightOff = offsetsByElementId[VertexFormatElement.UV2.id()];
		for (int i = 0; i < 4; i++) {
			long base = nitrogenium$ptr[i];
			if (tag != 0 && colorOff >= 0) {
				int a = TerrainMaterial.alpha(tag, p[i * 3 + 1] - (by - ctx.oy), 0f);
				MemoryUtil.memPutByte(base + colorOff + 3, (byte) a);
			}
			if (code != 0 && lightOff >= 0) {
				short block = MemoryUtil.memGetShort(base + lightOff);
				if ((block & 0xFF) != 0) {
					MemoryUtil.memPutShort(base + lightOff, (short) ((block & 0xFF) | (code << 8)));
					BlockLightColors.ENCODED.incrementAndGet();
				}
			}
		}
	}
}
