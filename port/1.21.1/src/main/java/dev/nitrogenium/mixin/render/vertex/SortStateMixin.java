package dev.nitrogenium.mixin.render.vertex;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import dev.nitrogenium.render.vertex.QuadOrder;
import org.joml.Vector3f;
import org.joml.Vector3f;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.ByteOrder;

/** See-through sides (items, slimes, text) are put in order by {@link QuadOrder}. */
@Mixin(MeshData.SortState.class)
public abstract class SortStateMixin {
	@Shadow
	@Final
	private Vector3f[] centroids;
	@Shadow
	@Final
	private VertexFormat.IndexType indexType;

	@Inject(method = "buildSortedIndexBuffer", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$order(ByteBufferBuilder memory, VertexSorting by, CallbackInfoReturnable<ByteBufferBuilder.Result> cir) {
		boolean flat = by == VertexSorting.ORTHOGRAPHIC_Z;
		if (!flat && by != VertexSorting.DISTANCE_TO_ORIGIN || ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN) return;
		int n = centroids.length;
		float[] distance = QuadOrder.distances(n);
		for (int i = 0; i < n; i++) {
			Vector3f v = centroids[i];
			distance[i] = flat ? -v.z : v.x * v.x + (v.y * v.y + v.z * v.z);
		}
		int[] order = QuadOrder.farthestFirst(distance, n);
		QuadOrder.write(memory.reserve(n * 6 * indexType.bytes), order, n, indexType == VertexFormat.IndexType.SHORT);
		cir.setReturnValue(memory.build());
	}
}
