package dev.nitrogenium.mixin.render.vertex;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.nitrogenium.render.vertex.QuadWriter;
import dev.nitrogenium.render.vertex.VertexRoom;
import net.minecraft.client.renderer.block.model.BakedQuad;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Lends room for whole boxes and sides, see {@link VertexRoom}. */
@Mixin(BufferBuilder.class)
public abstract class BufferBuilderMixin implements VertexConsumer, VertexRoom {
	@Shadow
	@Final
	private ByteBufferBuilder buffer;
	@Shadow
	private long vertexPointer;
	@Shadow
	private int vertices;
	@Shadow
	@Final
	private VertexFormat format;
	@Shadow
	@Final
	private int vertexSize;
	@Shadow
	private int elementsToFill;
	@Shadow
	private boolean building;

	@Override
	public boolean nitrogenium$takes(VertexFormat wanted) {
		return format == wanted && building && (vertices == 0 || elementsToFill == 0) && vertices < 0xE00000;
	}

	@Override
	public long nitrogenium$room(int n, VertexFormat wanted) {
		if (!nitrogenium$takes(wanted)) return 0L;
		vertices += n;
		long at = buffer.reserve(n * vertexSize);
		vertexPointer = at + (n - 1) * (long) vertexSize;
		return at;
	}

	@Override
	public void putBulkData(PoseStack.Pose pose, BakedQuad quad, float r, float g, float b, float a, int light, int overlay) {
		if (QuadWriter.write(this, pose, quad, r, g, b, a, light, overlay)) return;
		putBulkData(pose, quad, new float[]{1f, 1f, 1f, 1f}, r, g, b, a, new int[]{light, light, light, light}, overlay, false);
	}
}
